# Session 6 — Senior Reviewer Guide & Solutions (Spoilers)

> Attempt the exercises and interview questions in [README.md](../README.md) before reading this guide.

---

## Task A — Reference Testing Matrix

See the complete traceable table in [inventory-testing-strategy.md](testing/inventory-testing-strategy.md). Core reasoning:
- **Unit (`:core:domain`, `:feature:inventory`):** Fast microsecond feedback for value-class invariants (`CT-05b`), raw input validation (`CT-05` / `VM-04`), query normalization, and ViewModel state transitions (`VM-01`–`VM-12`).
- **Contract (`:testing:contract`):** Proves behavioral parity between `FakeInventoryRepository` and real Room-backed `OfflineFirstInventoryRepository` (`CT-01`–`CT-04`, `CT-06`–`CT-12`).
- **Integration (`:testing:integration`):** Real SQLite transactions, rollback, strict FIFO, concurrent claiming, lost-ACK deduplication, stale/overlapping refresh reconciliation, recovery, and connectivity-triggered scheduling (`IT-01`–`IT-28`, `RES-01`–`RES-03`, `SCHED-01`).
- **Migration (`MIG-01`, `MIG-02`, `androidTest`):** Schema validation against exported `1.json` & `2.json` via `MigrationTestHelper`.
- **Why UI tests missed sync bugs:** UI tests typically inject an in-memory fake repository, bypassing Room transactions, outbox queues, retry logic, and reconciliation guards entirely.

## Task B — Repository Contract Design

The original `Result<Unit>` contract cannot distinguish local persistence acceptance from server confirmation, retryable failure, permanent rejection, or conflict. The refined contract (`InventoryContracts.kt`) returns:
- `StockUpdateResult.AcceptedLocally(operationId, sequenceNumber)` strictly after atomic local commit.
- `StockUpdateResult.Rejected(StockUpdateError)` (`ProductNotFound` or `PersistenceFailed`).
- Separate `observeSyncOperations()` and `observeBlockedQueueStatus()` flows for async lifecycle.
- Invalid negative quantities are rejected **before** reaching the repository via `validateQuantityInput(raw: Int)` so `Quantity` preserves its invariant (`P1-005`, `P2-006`).
- All `suspend` functions rethrow `CancellationException`.

## Task C — Offline Synchronization Reference Solution

Key engineering pillars (implemented in `:data:inventory` and verified in `:testing:integration`):
1. **Atomic outbox (`IT-04`, `IT-05`):** `products` update + `pending_stock_operations` insert run in one `database.withTransaction`.
2. **Deterministic strict FIFO (`IT-13`, `IT-20`, `IT-21`):** `sequence_number` (`AUTOINCREMENT`), never `created_at_epoch_ms`; head blocking isolates failures per product.
3. **Atomic claim + conditional transitions (`IT-18`, `IT-19`, `IT-28`):** `tryClaimOperation` checks eligibility, backoff, FIFO head, and `claim_token IS NULL` in one SQLite transaction. All exit transitions match `(operation_id, claim_token)` and clear ownership columns.
4. **Older ACK protection (`IT-23`):** ACKs update `pending_stock_operations` and monotonic `server_revision` / `last_synced_operation_seq`; they **never** write `products.quantity`.
5. **Stale & overlapping refresh reconciliation (`IT-14`, `IT-16`, `IT-17`, `IT-25`, `IT-26`):** Combines unresolved-op protection with `serverRevision`, `localMutationSeq`, `reconciliationGeneration`, and `refreshOrder`.
6. **Lost ACK + simulated idempotency (`IT-11`):** Retries reuse identical `operationId`; simulated server deduplicates. End-to-end safety requires an equivalent real backend contract.
7. **Conflict & permanent failure resolution (`RES-01`–`RES-03`):** Explicit `AcceptServerState`, `RetryWithCorrectedQuantity` (new `operationId`), and `DiscardLocalIntent`.
8. **Storage durability vs OS process death (`IT-12`, `IT-22`):** File-backed SQLite close/reopen verifies durable persistence and owner-aware recovery — **not** full OS process-kill or `WorkManager` execution.

## Task D — Flaky Test Diagnosis & Deterministic Rewrite

Flaws in the original `runBlocking { viewModel.updateStock(...); Thread.sleep(1000); assertEquals(10, viewModel.uiState.value.products.first().quantity) }`:
1. **`runBlocking`** uses real wall-clock event loops instead of `TestCoroutineScheduler`.
2. **`Thread.sleep(1000)`** blocks the thread, flakes under CI load, and wastes 1 s per run.
3. **Missing `MainDispatcherRule`** — `viewModelScope` requires `Dispatchers.setMain` on JVM.
4. **No active `StateFlow` collector** — `SharingStarted.WhileSubscribed(5_000)` never activates upstream without a collector.
5. **Fragile assertion** — `products.first().quantity` depends on ordering and compares `Int` `10` to `Quantity(10)`.
6. **Missing isolation & failure checks** — does not verify persistence outcome, pending sync status, or intermediate loading/error states.

Corrected version: `VM-12` in `feature/inventory/src/test/kotlin/com/practice/feature/inventory/InventoryViewModelTest.kt`:
- Uses `@get:Rule val mainDispatcherRule = MainDispatcherRule()`, `runTest(mainDispatcherRule.testDispatcher)`, `backgroundScope.launch { viewModel.uiState.collect() }`, `runCurrent()`, `advanceUntilIdle()`, lookup by `ProductId("P001")`, and asserts `Quantity(10)` + `SyncStatus.PENDING`.

## Task E — Automated Architecture Checks & Limitations

Implemented in `gradle/architecture-rules.gradle.kts` (`verifyArchitectureBoundaries`):
- **`ARCH-01`:** Fails if `:core:domain` applies Android/Hilt/Room plugins or depends (directly or transitively) on framework/data/feature artifacts.
- **`ARCH-02`:** Fails if `:feature:*` depends on `:data:*`, Room, Retrofit, or OkHttp across **JVM and Android debug/release** variants.
- **`ARCH-03`:** Fails if any production module depends (directly or transitively) on `:core:testing` or `:testing:*`.
- **Negative verification (`ARCH-NEG-01`–`03`):** Gradle TestKit runs the exact rule script against synthetic violating builds (including a `releaseImplementation` leak on an Android feature module).
- **Limitations:** Source-text heuristics (`Thread.sleep`, `GlobalScope`, `System.currentTimeMillis()`) are supplementary only and do **not** prove runtime correctness or catch dynamic reflection/alias tricks.

---

## Senior Interview Assessment — 3-Month Strategy (35-Module Team)

1. **Month 1 — Baseline, Stop the Bleeding, Protect Boundaries:**
   - Stop judging quality solely by line coverage; map escaped bugs to boundary crossings.
   - Quarantine flaky instrumentation tests with owner + SLA to restore CI trust.
   - Add Gradle boundary checks (`ARCH-01`–`03`) using a shrinking allowlist baseline so **zero new** `:feature -> :network` violations land.
   - Require `exportSchema = true` + `MigrationTestHelper` on every new Room schema change.
2. **Month 2 — Contracts, Integration Depth & CI Tiers:**
   - Introduce reusable repository contract tests for the top 3 defect-prone repositories (Fake + real Room).
   - Move business-logic UI tests down the pyramid to JVM unit + screenshot tests.
   - Split CI into Fast PR Gate (< 5–8 min), Pre-Merge/Release Gate (migrations + critical smoke), and Nightly (full device matrix + chaos sync).
3. **Month 3 — Reliability Culture & Measurement:**
   - Backfill migrations from the oldest supported production DB version.
   - Track **escaped defects per boundary**, **flaky rate**, **PR feedback p50/p95**, **crash-free upgrade rate**, and **refactor cost**.
   - Coach teams away from mocking every repository toward stateful fakes verified by contract suites.

### Additional Challenge: 72% → 90% Line Coverage in One Month

**Decision:** Do **not** accept 90% line coverage as the primary objective.
- **Why:** Coverage measures execution, not assertion quality. A +18% mandate in 4 weeks drives low-value tests on trivial getters/DTOs and heavy mocking — worsening the exact defects the team suffers from (integration failures slipping past green unit tests, brittle refactors, slower CI).
- **Balanced alternative:** Keep coverage as a **diagnostic signal on newly changed critical logic** (diff coverage), while committing to measurable outcome targets: 100% contract-test parity on top 3 repositories, 100% migration tests for schema changes, zero new module-boundary violations, and 50% reduction in flaky PR failures.

---

## Rubric Scoring Guidance (80% Pass Target)

| Area | Weight | Strong Senior Signal (90–100%) |
| :--- | :---: | :--- |
| Testing-level selection & coverage strategy | 15% | Places each guarantee at lowest sufficient level; explains why UI tests missed sync bugs |
| Repository contract design | 20% | Identifies `Result<Unit>` limits, preserves invariants, tests Fake + Room parity |
| Integration & offline sync testing | 20% | Atomic outbox, strict FIFO, lost-ACK dedup, stale refresh, older ACK, explicit limitations |
| Deterministic async testing | 15% | Shared `TestCoroutineScheduler`, active collector, cancellation rethrow, zero sleeps |
| Architecture enforcement | 10% | Real Gradle graph inspection across variants + negative verification tests |
| CI strategy & test performance | 10% | Practical tiered pipeline distinguishing PR vs release vs nightly |
| Engineering judgment & metrics | 10% | Nuanced response to 72%→90% mandate backed by reliability outcomes |
