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
- `IN_PROGRESS` → `SYNCED` (ACK matching `claim_token`, clears token/owner, advances `last_synced_operation_seq` & `server_revision`, **never** overwrites `products.quantity`)
- `IN_PROGRESS` → `FAILED_RETRYABLE` (`IOException`, timeout, HTTP 429/5xx, lost ACK, or `CancellationException` cleanup)
- `IN_PROGRESS` → `FAILED_PERMANENT` (HTTP 4xx non-conflict rejection; blocks subsequent ops for that product)
- `IN_PROGRESS` → `CONFLICT` (HTTP 409; stores authoritative `conflict_server_quantity` / `conflict_server_revision`)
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

## 6. Explicit Conflict & Permanent Failure Resolution (`P1-010`)

`InventorySyncCoordinator.resolveOperation(operationId, action)` supports:
- `AcceptServerState` (`RES-01`): resolves the blocked op and applies authoritative server quantity/revision when no later local ops exist.
- `RetryWithCorrectedQuantity(qty)` (`RES-02`): keeps FIFO position, assigns a **new** `operation_id` (avoiding idempotency collision with the rejected payload), clears error/attempt count, and unblocks later ops.
- `DiscardLocalIntent` (`RES-03`): marks the blocked op resolved and unblocks subsequent pending ops.

*Limitation:* A full conflict-resolution UI is out of scope; `observeBlockedQueueStatus()` exposes blocked state to presentation.

## 7. In-Process Scheduling vs Deferred Infrastructure (`P1-006`, `P1-011`, `P2-002`)

| Capability | Status | Details |
| :--- | :---: | :--- |
| Startup while already online | **Implemented & tested** (`SCHED-01`) | `ConnectivityTriggeredSyncScheduler.start()` |
| Newly persisted local mutation while online | **Implemented & tested** (`SCHED-01`) | `notifyLocalMutation()` |
| Connectivity restored (`false → true`) | **Implemented & tested** (`IT-06`) | Connectivity treated strictly as scheduling hint |
| Retry backoff expiration | **Implemented & tested** (`SCHED-01`) | Virtual-time `delay` using injected `Clock` |
| Trigger coalescing during active sync | **Implemented & tested** | Single coalesced follow-up pass |
| Durable pending-operation storage | **Implemented & tested** (`IT-12`) | File-backed SQLite close & reopen |
| Owner-safe interrupted op recovery | **Implemented & tested** (`IT-22`) | Single-process `ActiveSyncOwnerRegistry` |
| `WorkManager` background scheduling | **Deferred** | Not implemented in Session 6 |
| Multi-process locking | **Out of scope** | `Mutex` + registry protect single-process only |
| Android OS process-death recovery | **Not claimed** | File-backed DB reopen proves storage durability only |
