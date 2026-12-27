# Inventory Testing Architecture

This document defines the module boundaries, data ownership, dependency inversion, test-fixture ownership, and known architectural limitations of Session 6's isolated multi-module Gradle build.

## 1. Module Dependency Graph (Cycle-Free)

```mermaid
flowchart TD
    domain[":core:domain<br/>(Pure Kotlin JVM)"]
    dataInv[":data:inventory<br/>(Android Library + Room + Sync)"]
    featureInv[":feature:inventory<br/>(Android Library + ViewModel, Hilt-free)"]
    coreTest[":core:testing<br/>(Generic JVM test utils only)"]
    invFixtures[":testing:inventory-fixtures<br/>(Domain-level fakes only)"]
    contract[":testing:contract<br/>(Abstract CT harness)"]
    integration[":testing:integration<br/>(Room + Robolectric + FakeRemote)"]
    arch[":testing:architecture<br/>(Gradle TestKit negative tests + heuristics)"]

    dataInv --> domain
    featureInv --> domain

    coreTest -.->|api| domain
    invFixtures -.->|api| domain
    invFixtures -.->|api| coreTest
    contract -.->|api| domain
    contract -.->|api| coreTest

    featureInv -.->|testImplementation| coreTest
    featureInv -.->|testImplementation| invFixtures

    integration -.->|testImplementation| domain
    integration -.->|testImplementation| dataInv
    integration -.->|testImplementation| coreTest
    integration -.->|testImplementation| invFixtures
    integration -.->|testImplementation| contract

    arch -.->|testImplementation| gradleTestKit["gradleTestKit()"]
```

## 2. Module Responsibilities

| Module | Plugin | Responsibility | Prohibited Dependencies |
| :--- | :--- | :--- | :--- |
| `:core:domain` | `kotlin.jvm` | `ProductId`, `Quantity`, `validateQuantityInput`, `Product`, `SyncStatus`, `PendingStockOperation`, `InventoryRepository`, `SynchronizationGateway`, `Clock`, `OperationIdGenerator`, `ConnectivityMonitor` | Android SDK, Room, Retrofit, OkHttp, Hilt, Lifecycle, `:data:*`, `:feature:*` |
| `:data:inventory` | `android.library` + `ksp` | Room entities/DAOs, `InventoryDatabase` (v1→v2), `MIGRATION_1_2`, `OfflineFirstInventoryRepository`, `InventorySyncCoordinator`, `ActiveSyncOwnerRegistry`, `ConnectivityTriggeredSyncScheduler`, `RemoteInventoryDataSource` | `:feature:*`, `:core:testing`, `:testing:*` |
| `:feature:inventory` | `android.library` | `InventoryUiState`, Hilt-free `InventoryViewModel` with raw-input validation before calling repository | `:data:*`, Room, Retrofit, OkHttp, production deps on `:core:testing` / `:testing:*` |
| `:core:testing` | `kotlin.jvm` | Generic JVM utilities (`FakeClock`, `FakeOperationIdGenerator`, `FakeConnectivityMonitor`, `MainDispatcherRule`) | Android framework, Room, inventory-specific infrastructure |
| `:testing:inventory-fixtures` | `kotlin.jvm` | Domain-level fakes (`FakeInventoryRepository`, `ControlledSynchronizationGateway`, `InventoryTestData`) | Android framework, `:data:inventory` (avoids Gradle cycles) |
| `:testing:contract` | `kotlin.jvm` | Reusable abstract `InventoryRepositoryContractTest` (`CT-01`–`CT-04`, `CT-06`–`CT-12`) | Concrete `:data:inventory` implementation |
| `:testing:integration` | `android.library` | `FakeInventoryRemoteDataSource` (simulated server), Fake & Room contract runners, `IT-01`–`IT-28`, `RES-01`–`RES-03`, `SCHED-01`, Robolectric migration tests | Never consumed by production modules |
| `:testing:architecture` | `kotlin.jvm` | Gradle TestKit negative verification (`ARCH-NEG-01`–`03`) running `gradle/architecture-rules.gradle.kts`, plus supplementary source-text heuristics | Never consumed by production modules |

## 3. Data & Boundary Ownership

- **Single source of truth (UI):** Local Room SQLite database (`products` table). Presentation observes reactive `Flow`s from `InventoryRepository` and never talks to remote sources directly.
- **Transactional outbox:** `pending_stock_operations` and `sync_metadata` live alongside `products` in `InventoryDatabase` so quantity updates and pending operations commit atomically via `database.withTransaction`.
- **Dependency inversion:** Both `:feature:inventory` and `:data:inventory` depend inward on `:core:domain`.
- **Test fixture isolation (`P2-004`):** Generic utilities sit in `:core:testing`, domain fakes in `:testing:inventory-fixtures`, and infrastructure-specific `FakeInventoryRemoteDataSource` inside `:testing:integration` so no module forms a cycle and no production classpath can leak test fixtures (`ARCH-03`).

## 4. Architecture Enforcement & Limitations

`gradle/architecture-rules.gradle.kts` registers `verifyArchitectureBoundaries`, inspecting:
- JVM modules: `compileClasspath`, `runtimeClasspath`.
- Android modules: `debugCompileClasspath`, `debugRuntimeClasspath`, `releaseCompileClasspath`, `releaseRuntimeClasspath`.
- Both **direct and transitive** resolved components (`resolutionResult.root`).

Verified negatively via Gradle TestKit in `:testing:architecture`:
- `ARCH-NEG-01`: Applying `com.android.library` to `:core:domain` fails with `[ARCH-01]`.
- `ARCH-NEG-02`: Adding `releaseImplementation(project(":data:inventory"))` to an Android `:feature:inventory` module fails with `[ARCH-02]` naming `releaseCompileClasspath` (`P2-007`).
- `ARCH-NEG-03`: Transitively pulling `:core:testing` into production via `:testing:inventory-fixtures` fails with `[ARCH-03]`.

*Supplementary heuristics:* `:testing:architecture` also checks for `Thread.sleep(`, `GlobalScope`, and direct `System.currentTimeMillis()` in production code. These regex checks are explicitly **supplementary** and do **not** prove runtime cancellation correctness.

## 5. Architectural Trade-Offs & Known Limitations

- **Isolated Gradle build:** Kept inside `session-06-advanced-testing/` rather than restructuring Sessions 1–5.
- **No Hilt / Composition Root module:** Session 5 already covered Hilt graphs; Session 6 keeps `InventoryViewModel` pure constructor-injected so tests stay fast and DI-free.
- **Integer quantities:** Explicit simplification (`Quantity(Int)`), not compatible with decimal inventory backends.
- **Single-process concurrency:** `Mutex` + `ActiveSyncOwnerRegistry` + Room `claim_token` protect single-process callers only. Multi-process scheduling (`WorkManager`) is deferred.
- **Simulated remote server:** `FakeInventoryRemoteDataSource` models revision numbers, idempotency deduplication, HTTP 409 conflicts, and lost ACKs in-process.
