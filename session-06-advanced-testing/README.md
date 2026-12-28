# Senior Android Developer Practice — Session 6 of 12

**Advanced Android Testing: Test Architecture, Repository Contracts, and Integration Boundaries**  
*(Advanced → Senior) Session 6 / 12*

> **Note:** A completed reference implementation in this repository does **not** constitute a passed learner assessment. Attempt the exercises and interview questions before reading [reviewer-and-solutions.md](docs/reviewer-and-solutions.md).

## Status

| Dimension | Status |
| :--- | :--- |
| Learning Status | Material available |
| Assessment Status | Not assessed |
| Build / Test Verification | `check verifyArchitectureBoundaries :data:inventory:compileDebugAndroidTestKotlin` PASSED (89 distinct scenarios / 168 total debug+release executions, 0 failed; instrumented `androidTest` compiled, not executed — no device/emulator attached) |

---

## 1. Learning Objectives

Demonstrate that you can design a reliable testing strategy for a multi-module Android application, choose the lowest test level that meaningfully proves each guarantee, protect architectural boundaries automatically, and diagnose production defects that line coverage alone cannot catch.

## 2. Core Concepts

- Place tests at the **lowest level** capable of verifying the required guarantee.
- Separate **domain invariants** (`Quantity`), **raw input validation** (`validateQuantityInput`), **repository contracts**, **integration boundaries**, and **UI presentation**.
- Distinguish **implemented behavior**, **simulated remote contracts**, **storage durability**, **deferred OS background scheduling (`WorkManager`)**, and **Android OS process-death recovery**.
- Protect module boundaries via Gradle dependency-graph verification across **both JVM and Android (debug + release)** production configurations.

## 3. Testing Pyramid & Testing-Level Selection

| Test Level | Verifies | Session 6 Example |
| :--- | :--- | :--- |
| **Unit** | Isolated logic & invariants | `DomainValidationTest`, `InventoryViewModelTest` |
| **Contract** | Behavioral parity across implementations | `InventoryRepositoryContractTest` (Fake + Room) |
| **Integration** | Real DB transactions, ordering, sync, recovery | `OfflineSyncIntegrationTest`, `SyncConcurrencyAndReconciliationTest` |
| **Migration** | Schema evolution & legacy data preservation | `InventoryMigrationRobolectricTest`, `InventoryMigrationInstrumentedTest` |
| **Architecture** | Direct & transitive dependency boundaries | `verifyArchitectureBoundaries`, `ArchitectureVerificationTest` |
| **UI / E2E** | Critical user-visible workflows | Documented in [inventory-testing-strategy.md](docs/testing/inventory-testing-strategy.md) |

## 4. Test Doubles & Appropriate Usage

| Double | Purpose | Where Used Here |
| :--- | :--- | :--- |
| **Dummy** | Unused placeholder | N/A |
| **Stub** | Fixed canned responses | Scripted `RemoteStockUpdateResponse` |
| **Fake** | Lightweight working implementation | `FakeInventoryRepository`, `FakeClock`, `FakeOperationIdGenerator`, `FakeConnectivityMonitor`, `FakeInventoryRemoteDataSource` |
| **Mock** | Verify interaction contract | Only when the call itself is the contract (avoid mocking Room) |
| **Spy** | Observe real implementation | Recorded call lists / triggers in fakes |

## 5. Repository Contract Testing

See [repository-contract-testing.md](docs/testing/repository-contract-testing.md) for both the original exercise contract (`Result<Unit>`) and the refined Session 6 contract (`StockUpdateResult`), plus `CT-01`–`CT-12` (with `CT-05` / `CT-05b` at their proper validation boundaries).

## 6. Integration Testing

See [offline-synchronization-testing.md](docs/testing/offline-synchronization-testing.md) for the transactional outbox, atomic FIFO claiming, claim-token conditional transitions, stale remote refresh reconciliation, lost-ACK deduplication, conflict resolution, and connectivity-triggered scheduling (`IT-01`–`IT-28`, `RES-01`–`RES-03`, `SCHED-01`).

## 7. Test Isolation & Determinism

- Inject `Clock`, `OperationIdGenerator`, and `ConnectivityMonitor`.
- Replace `Dispatchers.Main` via `MainDispatcherRule(StandardTestDispatcher())` and share one `TestCoroutineScheduler` with `runTest(...)`.
- Never use `Thread.sleep()`, real network calls, or shared mutable test singletons.
- Always rethrow `CancellationException`.

## 8. Architecture Enforcement

See [inventory-testing-architecture.md](docs/architecture/inventory-testing-architecture.md) and `gradle/architecture-rules.gradle.kts` (`ARCH-01` domain independence, `ARCH-02` feature isolation across JVM & Android debug/release variants, `ARCH-03` test-fixture isolation, verified negatively via Gradle TestKit `ARCH-NEG-01`–`03`).

---

## 9. Practical Exercise — Inventory Feature Testing Challenge

*(Hypothetical production scenario for practice — not a verified defect report against an existing production app.)*

Your inventory feature supports:
1. Viewing products.
2. Searching products.
3. Updating stock quantities.
4. Viewing low-stock warnings.
5. Offline access to previously synchronized inventory.
6. Automatic synchronization when connectivity returns.

Reported hypothetical defects:
- Product quantities sometimes display outdated values.
- Offline search behaves differently from online search.
- Stock updates occasionally appear successful but are not persisted.
- UI tests pass despite synchronization defects.
- Tests sometimes fail depending on execution order.

### Your Tasks (Attempt Before Opening Solutions)

- **Task A — Testing Matrix:** For each of the 6 behaviors, pick unit, integration, and UI tests (if justified) plus critical negative scenarios.
- **Task B — Repository Contract Tests:** Define behavioral guarantees for `InventoryRepository` (`getProducts`, `updateStock`, `observeLowStockProducts`) and evaluate whether `Result<Unit>` communicates offline persistence vs server confirmation adequately.
- **Task C — Offline Synchronization Integration Test:** Walk through local seed → offline → queued update → reconnect → sync → server ACK → status update, plus lost ACK / partial failure / stale refresh / older ACK arriving after newer local updates.
- **Task D — Diagnose Flaky Test:** Identify flaws in the snippet below and rewrite it deterministically:
  ```kotlin
  @Test
  fun `updates inventory`() = runBlocking {
      viewModel.updateStock(ProductId("P001"), Quantity(10))
      Thread.sleep(1000)
      assertEquals(10, viewModel.uiState.value.products.first().quantity)
  }
  ```
- **Task E — Architecture Enforcement:** Design at least three automated checks preventing module boundary regressions across JVM and Android variants.

## 10. Senior-Level Interview Assessment

You join a 35-module Android team reporting:
- 72% line coverage.
- Flaky instrumentation tests and slow CI.
- Integration defects reaching production despite passing unit tests.
- Developers mocking repositories in every test.
- Rarely tested database migrations.
- Feature modules depending directly on networking implementations.

**Question:** Present a 3-month testing improvement strategy covering coverage limits, boundary gaps, CI execution tiers, flake reduction, Room migrations, contract tests, automated architecture checks, and reliability metrics.

**Additional Challenge:** Management asks to raise line coverage from 72% to 90% in one month. Would you accept that as the primary quality objective? Defend your position using engineering outcomes.

## 11. Weekly Deliverables

1. Inventory testing strategy & matrix (`docs/testing/inventory-testing-strategy.md`).
2. Repository contract test suite executed against fake and Room-backed implementations.
3. Offline synchronization integration suite (atomic write, lost ACK, stale refresh, concurrency, recovery).
4. Deterministic coroutine ViewModel test suite replacing `Thread.sleep(1000)`.
5. Room v1 → v2 migration tests with exported schemas.
6. Automated architecture boundary enforcement with negative verification.
7. CI testing strategy and quality measurement plan.

## 12. Evaluation Rubric

| Assessment Area | Weight |
| :--- | :---: |
| Testing-level selection and coverage strategy | 15% |
| Repository contract design | 20% |
| Integration and offline synchronization testing | 20% |
| Deterministic asynchronous testing | 15% |
| Architecture enforcement | 10% |
| CI strategy and test performance | 10% |
| Engineering judgment and quality metrics | 10% |
| **Total** | **100%** |

**Passing target:** **80%**  
- **90–100%:** Strong senior-level performance (correct implementation + rigorous trade-off defense).  
- **80–89%:** Meets assessment target.  
- **70–79%:** Requires targeted improvement.  
- **Below 70%:** Requires additional practice.

## 13. Technical References

- [Android Developers — Testing fundamentals](https://developer.android.com/training/testing/fundamentals)
- [Android Developers — Test your Room database](https://developer.android.com/training/data-storage/room/testing-db)
- [Android Developers — Testing Kotlin coroutines](https://developer.android.com/kotlin/coroutines/test)
- [Android Developers — Compose testing](https://developer.android.com/develop/ui/compose/testing)
- [Gradle — Dependency verification](https://docs.gradle.org/current/userguide/dependency_verification.html)

## 14. Documentation & Code Links

- **Session Brief (Original Prompt):** [session-brief.md](docs/session-brief.md)
- **Architecture:** [inventory-testing-architecture.md](docs/architecture/inventory-testing-architecture.md)
- **Testing Strategy (Primary Deliverable):** [inventory-testing-strategy.md](docs/testing/inventory-testing-strategy.md)
- **Repository Contract Guide:** [repository-contract-testing.md](docs/testing/repository-contract-testing.md)
- **Offline Sync Testing Guide:** [offline-synchronization-testing.md](docs/testing/offline-synchronization-testing.md)
- **Database Migration Guide:** [database-migration-testing.md](docs/testing/database-migration-testing.md)
- **CI Testing Strategy:** [ci-testing-strategy.md](docs/testing/ci-testing-strategy.md)
- **Solutions & Reviewer Guide (Spoilers):** [reviewer-and-solutions.md](docs/reviewer-and-solutions.md)
- **Executable Build (Isolated):** [settings.gradle.kts](settings.gradle.kts), [gradle/libs.versions.toml](gradle/libs.versions.toml), [gradle/architecture-rules.gradle.kts](gradle/architecture-rules.gradle.kts)
