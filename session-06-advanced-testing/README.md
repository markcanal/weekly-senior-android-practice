# Senior Android Developer Practice — Session 6 of 12

**Advanced Android Testing: Test Architecture, Repository Contracts, and Integration Boundaries**  
*(Advanced) (Testing) Session 6 / 12*

> **Objective:** Design a reliable testing strategy for a multi-module Android application, choose the lowest test level that meaningfully proves each guarantee, protect module boundaries with automated checks, and replace flaky timing-based tests with deterministic verification.

---

## Status

| Dimension | Status |
| :--- | :--- |
| Learning Status | Material available |
| Assessment Status | Not assessed |
| Build / Test Verification | Static review only (root Gradle wrapper not yet configured) |

---

## Deliverables & Structure

- **Session Brief (Original Prompt):** [session-brief.md](docs/session-brief.md)
- **Inventory Testing Strategy (Primary Deliverable):** [inventory-testing-strategy.md](docs/testing/inventory-testing-strategy.md)
- **Senior Reviewer Guide & Interview Solutions:** [reviewer-and-solutions.md](docs/reviewer-and-solutions.md)
- **Reference Implementation & Test Suites:**
  - `core/domain/inventory/` — [InventoryModels.kt](core/domain/inventory/InventoryModels.kt), [InventoryRepository.kt](core/domain/inventory/InventoryRepository.kt)
  - `data/inventory/` — [InventoryDataSources.kt](data/inventory/InventoryDataSources.kt), [OfflineFirstInventoryRepository.kt](data/inventory/OfflineFirstInventoryRepository.kt)
  - `feature/inventory/` — [InventoryViewModel.kt](feature/inventory/InventoryViewModel.kt)
  - `test/contract/` — [InventoryRepositoryContractTest.kt](test/contract/InventoryRepositoryContractTest.kt), [ContractTestRunners.kt](test/contract/ContractTestRunners.kt)
  - `test/integration/` — [OfflineSyncIntegrationTest.kt](test/integration/OfflineSyncIntegrationTest.kt)
  - `test/presentation/` — [InventoryViewModelTest.kt](test/presentation/InventoryViewModelTest.kt)

## What You Should Be Able to Defend

1. Why each of the six inventory behaviors maps to a specific test level (unit, contract, integration, UI) rather than defaulting to mocks everywhere.
2. How a single reusable contract test suite proves behavioral parity across repository implementations.
3. How an offline-first write survives process death, network loss, and partial server failures without losing updates or duplicating mutations.
4. Why `runBlocking` + `Thread.sleep(1000)` produces false confidence and flakes in CI, and how virtual-time scheduling fixes it.
5. How automated architecture checks prevent dependency drift without relying purely on manual code review.
6. Why a 72% → 90% line-coverage mandate is the wrong primary quality objective.

## Key References

- [Android Developers — Testing fundamentals](https://developer.android.com/training/testing/fundamentals)
- [Android Developers — Test your Room database](https://developer.android.com/training/data-storage/room/testing-db)
- [Android Developers — Testing Kotlin coroutines](https://developer.android.com/kotlin/coroutines/test)
- [Android Developers — Compose testing](https://developer.android.com/develop/ui/compose/testing)
- [Gradle — Dependency verification](https://docs.gradle.org/current/userguide/dependency_verification.html)
