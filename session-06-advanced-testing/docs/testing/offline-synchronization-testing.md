# Offline Synchronization Testing Guide

## 1. Transactional Outbox Flow

```text
User updates stock (raw Int)
  -> validateQuantityInput (rejects negative before repository)
  -> Room withTransaction:
       1. Bump sync_metadata.local_mutation_counter & reconciliation_generation
       2. UPDATE products SET quantity = :q, local_mutation_seq = :seq
       3. INSERT pending_stock_operations (sequence_number AUTOINCREMENT, operation_id, status='PENDING')
  -> Emit committed local state via Flow
  -> ConnectivityTriggeredSyncScheduler triggers InventorySyncCoordinator
  -> Atomic Room claim (status + expired backoff + no earlier unresolved op + claim_token IS NULL)
  -> Remote API (simulated idempotency & revision check)
  -> Conditional claim-token state transition (clears claim_token & owner_instance_id)
```

If either write inside the local transaction fails, Room rolls back **both** (`IT-05`).

## 2. Synchronization States & Transitions

- `PENDING` → `IN_PROGRESS` (atomic claim with `claim_token` + `owner_instance_id`)
- `FAILED_RETRYABLE` → `IN_PROGRESS` (after exponential backoff elapses; **reuses identical `operation_id`**)
- `IN_PROGRESS` → `SYNCED` (ACK matching `claim_token`, clears token/owner, advances `last_synced_operation_seq` & `server_revision`, rebases unsubmitted later `PENDING` ops, **never** overwrites `products.quantity`)
- `IN_PROGRESS` → `FAILED_RETRYABLE` (`IOException`, timeout, HTTP 429/5xx, lost ACK, or `CancellationException`/unexpected error cleanup)
- `IN_PROGRESS` → `FAILED_PERMANENT` (HTTP 4xx non-conflict rejection; blocks subsequent ops for that product)
- `IN_PROGRESS` → `CONFLICT` (HTTP 409 from optimistic concurrency revision mismatch or scripted fault; stores authoritative `conflict_server_quantity` / `conflict_server_revision`)
- `FAILED_PERMANENT` / `CONFLICT` → `DISCARDED` (explicit `DiscardLocalIntent` or `AcceptServerState`; **never** falsely marked `SYNCED`)
- `IN_PROGRESS` → `PENDING` (startup/owner-aware recovery for abandoned non-active owners only)

## 3. Deterministic FIFO & Concurrency Guarantees

- **Strict per-product FIFO (`P1-003`):** `pending_stock_operations.sequence_number` (`INTEGER PRIMARY KEY AUTOINCREMENT`) is the **sole** ordering key — never `created_at_epoch_ms` (`IT-20`). An unresolved/retryable/blocked head operation holds back later operations for the **same** `product_id`, while other products continue syncing (`IT-21`).
- **Atomic FIFO + claim (`P1-002`, `P1-009`):** `tryClaimOperation` checks status, expired backoff, `claim_token IS NULL`, and `NOT EXISTS` earlier unresolved op **inside the same SQLite transaction**. Independently constructed coordinators competing for the same product claim the op at most once (`IT-28`).
- **Conditional ACK & duplicate rejection (`P1-004`):** ACKs require matching `(operation_id, claim_token)` (`IT-19`) and never touch `products.quantity` (`IT-23`: `100 → A(80) → B(60) → ACK(A)` keeps local `60`).

## 4. Stale Remote Refresh & Overlapping Refreshes (`P1-001`, `P1-008`)

Every remote refresh checks **all** four guards inside `database.withTransaction`:
1. Skip if `product_id` has **any** unresolved local op (`PENDING`, `IN_PROGRESS`, `FAILED_RETRYABLE`, `FAILED_PERMANENT`, `CONFLICT`) (`IT-14`, `IT-16`).
2. Skip if `snapshot.serverRevision < existing.serverRevision` (`IT-25`, `IT-26`).
3. Skip if `existing.localMutationSeq > startMeta.localMutationCounter` (`IT-17`).
4. Skip if `existing.lastReconciliationGen > startMeta.reconciliationGeneration && snapshot.serverRevision <= existing.serverRevision` (`IT-25`), or if a newer overlapping refresh already committed (`refreshOrder < lastRefreshOrder`, `IT-26`).

## 5. Lost Acknowledgement & Idempotency Caveat (`IT-11`)

A successful HTTP response is **not** required for a server mutation to commit. In `IT-11`:
1. Client persists `op-1` locally and sends it.
2. Simulated server commits `op-1` (`appliedMutationCount = 1`) and drops the connection before responding.
3. Client marks `FAILED_RETRYABLE` and retries with the **same `operation_id`**.
4. Simulated server detects `op-1` in its idempotency ledger and returns `Acknowledged(duplicateOfPriorOperation = true)`.
5. Client marks `SYNCED` with `appliedMutationCount = 1` (no duplicate mutation).

*Caveat:* Exactly-once network delivery does not exist. Production safety requires the real backend to implement an equivalent idempotency key ledger and revision check.

## 6. Explicit Conflict & Permanent Failure Resolution (`P1-010`, `P1-017`)

`InventorySyncCoordinator.resolveOperation(operationId, action)` supports:
- `AcceptServerState` (`RES-01`): marks the blocked op `DISCARDED` (never `SYNCED`), applies authoritative server quantity/revision when no later unresolved ops exist, and rebases unsubmitted later ops when server revision is known.
- `RetryWithCorrectedQuantity(qty)` (`RES-02`): keeps FIFO position, assigns a **new** `operation_id` (avoiding idempotency collision with the rejected payload), updates `base_server_revision` to `COALESCE(conflict_server_revision, base_server_revision)`, clears error/attempt count, and unblocks later ops.
- `DiscardLocalIntent` (`RES-03`, `REG-P1-017`): marks the blocked op `DISCARDED` (never `SYNCED`), reconciles authoritative server state when available and no later unresolved ops exist, or returns `requiresRefresh = true` when authoritative server quantity is unavailable locally.

*Limitation:* A full conflict-resolution UI is out of scope; `observeBlockedQueueStatus()` exposes blocked state to presentation.

## 7. In-Process Scheduling vs Deferred Infrastructure (`P1-006`, `P1-011`, `P1-014`, `P1-019`, `P2-002`, `P2-009`)

| Capability | Status | Details |
| :--- | :---: | :--- |
| Startup while already online | **Implemented & tested** (`SCHED-01`) | `ConnectivityTriggeredSyncScheduler.start()` |
| Newly persisted local mutation while online | **Implemented & tested** (`SCHED-01`) | `notifyLocalMutation()` |
| Connectivity restored (`false → true`) | **Implemented & tested** (`IT-06`, `REG-P1-012`) | Drains all eligible FIFO ops in one pass |
| Retry backoff expiration | **Implemented & tested** (`SCHED-01`, `REG-P1-019`) | Unowned `FAILED_RETRYABLE` FIFO heads only; no zero-delay loops |
| Scheduler exception recovery & lifecycle | **Implemented & tested** (`REG-P1-014`, `REG-P2-009`) | Generation-scoped ownership; `triggerManualSync()` permitted while stopped |
| Trigger coalescing during active sync | **Implemented & tested** | Single coalesced follow-up pass |
| Durable pending-operation storage | **Implemented & tested** (`IT-12`) | File-backed SQLite close & reopen |
| Owner-safe interrupted op recovery | **Implemented & tested** (`IT-22`, `REG-P1-015`) | Explicitly shared single-process `ActiveSyncOwnerRegistry` |
| Optimistic concurrency (simulated) | **Implemented & tested** (`REG-P1-018`) | `FakeInventoryRemoteDataSource` enforces `baseServerRevision == serverRevision` |
| `WorkManager` background scheduling | **Deferred** | Not implemented in Session 6 |
| Multi-process locking | **Out of scope** | `Mutex` + registry protect single-process only |
| Android OS process-death recovery | **Not claimed** | File-backed DB reopen proves storage durability only |

## 8. PR #1 Review Findings Resolution Matrix

| Finding | Correction | Regression Test |
| :---: | :--- | :--- |
| `P1-012` | `while (true)` drain loop in `InventorySyncCoordinator.runSynchronizationPass()` | `IT-13`, `REG-P1-012` |
| `P1-013` | Persistent refresh sequence in `sync_metadata` row `id = 2` (committed in `id = 1`) | `REG-P1-013` |
| `P1-014` | Exception cleanup in `ConnectivityTriggeredSyncScheduler.drainTriggers()` + `onSyncError` | `REG-P1-014` |
| `P1-015` | Removed unsafe default `ActiveSyncOwnerRegistry()` from `InventorySyncCoordinator` | `REG-P1-015` |
| `P1-016` | Full claim-to-persistence `try/catch` + `NonCancellable` conditional release preserving `operationId` | `REG-P1-016` |
| `P1-017` | Added `SyncStatus.DISCARDED`, excluded from unresolved queries, added `requiresRefresh` | `RES-01`, `RES-03`, `REG-P1-017` |
| `P1-018` | Enforced optimistic concurrency in `FakeInventoryRemoteDataSource`; rebase unsubmitted ops on ACK | `REG-P1-018` |
| `P1-019` | `earliestFutureRetryAt(now)` scoped strictly to unowned `FAILED_RETRYABLE` FIFO heads | `REG-P1-019` |
| `P2-008` | Isolated `onLocalMutationCommitted` callback errors after DB commit | `REG-P2-008` |
| `P2-009` | Monotonic generation token across `start`/`stop`/`restart`; documented manual sync when stopped | `REG-P2-009` |
| `P2-010` | Entire out-of-order stale refresh rejected before inserts or updates | `REG-P2-010` |
