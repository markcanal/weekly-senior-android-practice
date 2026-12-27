# Inventory Feature Testing Strategy

**Deliverable:** Session 6 — Advanced Android Testing  
**Scope:** Multi-module Inventory feature (view, search, stock updates, low-stock warnings, offline access, background sync)

---

## 1. Corrected Module Dependency Graph

The brief shows `:feature:inventory -> :core:domain -> :domain:inventory` and notes that the dependency direction should be corrected. Feature-specific domain contracts should not force `:core:domain` to depend on every feature domain module (which creates a hub-and-spoke recompilation bottleneck).

```mermaid
flowchart TD
    app[":app (Composition Root)"]
    feature[":feature:inventory"]
    domainInv[":domain:inventory (Pure Kotlin)"]
    coreDomain[":core:domain (Pure Kotlin)"]
    dataInv[":data:inventory"]
    coreNet[":core:network"]
    coreDb[":core:database"]

    app --> feature
    app --> dataInv
    feature --> domainInv
    feature --> coreDomain
    domainInv --> coreDomain
    dataInv --> domainInv
    dataInv --> coreDomain
    dataInv --> coreNet
    dataInv --> coreDb
```

Key boundary rules:
- `:domain:inventory` owns `Product`, `ProductId`, `Quantity`, `InventoryRepository`, and inventory use cases — **zero Android SDK, Retrofit, or Room imports**.
- `:feature:inventory` never depends on `:data:inventory`, `:core:network`, or `:core:database`.
- `:data:inventory` implements `InventoryRepository`, coordinates Room + remote API + sync queue, and binds via Hilt in `:app`.

---

## 2. Task A — Inventory Testing Matrix

Goal: place every test at the **lowest level that meaningfully verifies the guarantee**, explicitly targeting the five reported production defects (stale quantities, online/offline search divergence, dropped stock updates, hidden sync failures, order-dependent tests).

| # | Behavior | Unit Tests (JVM, fast) | Integration Tests (Repository / DB / Fake API) | UI Tests (Compose / Roborazzi) | Critical Negative Scenarios |
| :-: | :--- | :--- | :--- | :--- | :--- |
| 1 | **Viewing products** | `InventoryViewModel` state transitions (Loading → Content / Empty / Error); mapping DTO → domain `Product` | Repository reads from Room SSOT, refreshes from fake API, updates DB transactionally so quantities never go stale | Renders product list, prices, stock badges, pull-to-refresh error banner | Empty catalog; HTTP 500 preserves cached products; malformed DTO rejected without corrupting DB; coroutine cancellation propagates |
| 2 | **Searching products** | Query normalization (trim, case-folding, diacritics) shared by local and remote search; debounce + `flatMapLatest` cancellation in ViewModel | **Parity test**: execute the *same* search query set against Room FTS/LIKE DAO and fake remote search endpoint to assert identical matching/ordering rules | Typing rapidly updates TextField immediately; shows "No matches" state | Blank/whitespace query; SQL wildcard characters (`%`, `_`); slow older query completes after newer query; offline vs online filter divergence |
| 3 | **Updating stock quantities** | `Quantity` invariant validation (non-negative, upper bound); optimistic UI update vs rollback when repo fails | Repository writes new quantity **and** `PendingSync` record inside a single Room transaction (`withTransaction`); verifies persisted state by re-querying DB | Stock editor validation error; disabled submit while saving; pending-sync chip visible | Negative quantity; concurrent updates to the same `ProductId`; DB write failure must **not** report success |
| 4 | **Low-stock warnings** | Threshold rule (`quantity <= threshold`), boundary values (`threshold - 1`, `threshold`, `threshold + 1`) | `observeLowStockProducts()` emits reactively when a stock update crosses the threshold in either direction | Warning badge / accessibility label (`contentDescription`) rendered for low-stock items | Item starts low-stock, gets restocked → must disappear from flow; duplicate emissions suppressed when unrelated columns change |
| 5 | **Offline access** | Use case / ViewModel handles cached-result + stale indicator state without crashing | Cold repository read with simulated `IOException` / offline mode returns previously synchronized Room rows and marks staleness metadata | Offline banner appears while cached list stays usable | First launch offline with empty DB returns explicit offline error (not empty list pretending "no inventory"); corrupt cache triggers controlled recovery |
| 6 | **Automatic synchronization** | Sync policy logic: retry eligibility, exponential backoff calculation (injected `Clock`), terminal vs transient error classification | Full offline-write → reconnect → sync → server ACK → `Synced` state transition; **contract test** verifying idempotency key is sent on retry | Usually unnecessary beyond showing pending/sync-failed indicator | Server timeout after committing (retry must be idempotent); HTTP 409 conflict; HTTP 400 validation failure must quarantine/surface rather than retry forever; process death mid-sync |

> **Why UI tests missed the sync defects:** UI tests typically run against a `FakeInventoryRepository` that mutates an in-memory list and never exercises SQL transactions, serialization, offline queues, or retry state machines. Those guarantees belong in **integration** and **contract** tests.

---

## 3. Task B — Repository Contract Guarantees

Target interface:

```kotlin
interface InventoryRepository {
    suspend fun getProducts(): Result<List<Product>>
    suspend fun updateStock(productId: ProductId, quantity: Quantity): Result<Unit>
    fun observeLowStockProducts(): Flow<List<Product>>
}
```

Every implementation (`InMemoryFakeInventoryRepository`, `OfflineFirstInventoryRepository`, future `GraphQlInventoryRepository`, etc.) **must** pass the shared `InventoryRepositoryContractTest` enforcing these guarantees:

1. **Consistent retrieval & domain mapping:** `getProducts()` returns all persisted/synchronized domain `Product` objects without leaking DTOs, nulls, or duplicate `ProductId` entries.
2. **Read-after-write persistence:** After `updateStock(id, newQty)` returns `Result.success`, a subsequent `getProducts()` immediately reflects `newQty` — never stale cached data.
3. **Unknown-product & invalid-transition rejection:** Updating stock for a nonexistent `ProductId` returns `Result.failure` (typed domain error) and leaves existing records untouched.
4. **Failure preservation (no silent fake success):** When persistence fails, `updateStock` returns `Result.failure` and does **not** mutate observable state or falsely emit the rejected quantity on `observeLowStockProducts()`.
5. **Reactive low-stock semantics:** `observeLowStockProducts()` emits immediately on collection, includes items where `quantity <= lowStockThreshold`, updates when stock crosses the threshold down *or* up, and excludes items restocked above the threshold.
6. **Cancellation transparency:** If a caller's coroutine is cancelled while `getProducts()` or `updateStock()` is suspended, `CancellationException` is **rethrown**, never wrapped in `Result.failure(CancellationException)`.
7. **Deterministic isolation:** Each test starts with clean state; no shared singletons, static caches, or execution-order dependencies.

---

## 4. Task C — Offline Synchronization Integration Test

See executable Kotlin reference: [OfflineSyncIntegrationTest.kt](../../test/integration/OfflineSyncIntegrationTest.kt).

### Scenario Flow

1. **Seed:** Remote and local store both contain `P001` with `quantity = 20`, `syncStatus = SYNCED`.
2. **Disconnect:** Switch `FakeRemoteInventoryDataSource` to offline mode (`IOException`).
3. **Offline write:** Call `repository.updateStock(ProductId("P001"), Quantity(5))`.
4. **Assert durable pending state:** Local store persists `quantity = 5`, `syncStatus = PENDING_SYNC`, and records a pending mutation with a stable `idempotencyKey`.
5. **Reconnect:** Restore `FakeRemoteInventoryDataSource` to online mode.
6. **Run sync:** Invoke `repository.syncPendingUpdates()`.
7. **Verify server receipt & ACK:** Remote server received the mutation containing `idempotencyKey`, updated `P001` to `quantity = 5`, and returned ACK.
8. **Verify local transition:** Local store transitions `P001` to `syncStatus = SYNCED` and removes the entry from the pending queue.

### What Happens If the Server Request Fails Halfway Through?

| Failure Mode | Expected Behavior |
| :--- | :--- |
| **Connection dropped before server commits** | Mutation stays `PENDING_SYNC` with `retryCount` incremented and `nextRetryAt` computed via injected `Clock` (exponential backoff + jitter). Next sync retries safely. |
| **Server commits, but ACK is lost in transit** | Retry sends the **same `idempotencyKey`**. Server recognizes the duplicate key and returns the prior ACK instead of applying the mutation twice. |
| **Permanent 4xx rejection (e.g., 409 Conflict / 422 Invalid)** | Do **not** retry infinitely and do **not** silently drop the user's change. Mark `SYNC_FAILED` with server reason, emit actionable state to UI, and allow explicit user resolution (accept server value or retry). |
| **Process death mid-sync** | Because pending mutations live in a durable DB table (and `SYNCING` rows are reclaimed on startup via lease timeout), WorkManager resumes cleanly without losing the update. |
| **Coroutine cancelled mid-sync** | Rethrow `CancellationException`; leave the row un-acknowledged so the next worker run picks it up. |

---

## 5. Task D — Diagnosing and Fixing the Flaky Test

Original test:

```kotlin
@Test
fun `updates inventory`() = runBlocking {
    viewModel.updateStock(ProductId("P001"), Quantity(10))
    Thread.sleep(1000)
    assertEquals(10, viewModel.uiState.value.products.first().quantity)
}
```

### Problems Identified

1. **`runBlocking` uses a real event loop and wall-clock time:** It does not integrate with `TestCoroutineScheduler`, cannot advance virtual time, and ignores `runTest`'s structured cleanup and uncaught-exception handling.
2. **`Thread.sleep(1000)` is nondeterministic and slow:** On a loaded CI runner, work may take >1000 ms (false failure); on fast machines, it wastes 1 full second per test.
3. **No `MainDispatcherRule` / `Dispatchers.setMain`:** `viewModelScope` launches on `Dispatchers.Main.immediate`, which fails on JVM unit tests without replacing Main.
4. **No active `StateFlow` collector:** If `uiState` uses `SharingStarted.WhileSubscribed(5_000)`, reading `uiState.value` without collecting may never start the upstream flow and will keep returning `initialValue`.
5. **Fragile assertion (`products.first().quantity`):** Depends on list ordering (and throws `NoSuchElementException` on empty list) instead of matching `ProductId("P001")`. Also ignores whether `updateStock` actually persisted or only mutated in-memory state.
6. **No test isolation / shared mutable state:** Does not show fresh fakes/ViewModel setup, making execution-order flakes likely.

See deterministic rewrite: [InventoryViewModelTest.kt](../../test/presentation/InventoryViewModelTest.kt).

---

## 6. Task E — Automated Architecture Enforcement

1. **Gradle module boundary guard (build-time task / Convention Plugin):**
   - Fail configuration if any `:feature:*` module declares `implementation` or `api` on `:data:*`, `:core:network`, or `:core:database`.
   - Enforce `:domain:*` uses `kotlin("jvm")` (never `com.android.library`), making Android SDK imports physically impossible to compile.
2. **Static bytecode / AST architecture tests (Konsist or ArchUnit on JVM):**
   - No class in `..domain..` imports `android.*`, `androidx.*`, `retrofit2.*`, `okhttp3.*`, or `androidx.room.*`.
   - Every `*RepositoryImpl` class is `internal` and implements a matching interface in `..domain..`.
   - No `catch (e: Exception)` / `catch (e: Throwable)` inside `suspend` functions without explicitly rethrowing `CancellationException`.
   - Every `@HiltViewModel` accepts only domain interfaces/use cases — never `Context`, `Activity`, or `*Dao` / `*Api`.
3. **Room schema export & migration verification:**
   - Enable `exportSchema = true` and commit versioned JSON schemas under `schemas/`.
   - CI runs `MigrationTestHelper` tests validating every schema transition (`N -> N+1` and `1 -> latest`) with realistic seed data and non-null/index assertions.
4. **API surface / binary compatibility check (`kotlinx-binary-compatibility-validator`):**
   - Generates `.api` dump files for `:domain:*` and `:core:*` public modules so accidental breaking changes or leaked internal types fail PR checks immediately.
5. **CI lint rule forbidding test anti-patterns:**
   - Custom Detekt / Lint check flagging `Thread.sleep(`, raw `runBlocking` in `src/test/`, and unseeded `Random` / direct `System.currentTimeMillis()` in domain/data code.

---

## 7. CI Execution Strategy

| Pipeline Tier | Trigger | Tests Included | Target Budget |
| :--- | :--- | :--- | :---: |
| **Fast PR Gate** | Every PR commit | Unit tests, JVM repository contract tests (fake + Robolectric/in-memory DB if fast), Konsist/ArchUnit rules, Gradle boundary check, API dump check, Detekt/Lint | **< 5 min** (parallel + Gradle remote cache + affected modules only) |
| **Merge Queue / Pre-merge** | Before merging to `main` | Full unit + contract + Room migration tests + Compose screenshot tests (Roborazzi/Paparazzi, JVM — no emulator!) + targeted critical instrumentation smoke test | **< 12 min** |
| **Nightly / Release Candidate** | Scheduled nightly & release tag | Full instrumentation/E2E suite on managed device matrix, macrobenchmarks, chaos/network-fault sync suite, upgrade-path migration tests from oldest supported app version | **30–45 min** |

---

## 8. Measuring Test Effectiveness Beyond Line Coverage

Replace "line coverage %" with outcome-oriented reliability metrics:

- **Escaped defect rate by boundary** (sync bugs, migration crashes, stale-cache bugs reported per release).
- **Flaky test rate & quarantine count** (percentage of CI retries caused by non-deterministic tests; target < 1%).
- **PR feedback time (p50 / p95)** from push to green required checks.
- **Migration crash-free rate** across app upgrades (Firebase Crashlytics / Play Vitals).
- **Change failure rate & MTTR** for inventory/sync releases.
- **Contract test coverage across implementations** (100% of `Repository` implementations pass shared contract suite).
