# Senior Android Developer Practice — Session 1 of 12

**Testing Coroutine-Driven ViewModels**  
*(Intermediate → Senior) (Testing & Coroutines) Session 1 / 12*

> **Objective:** Demonstrate that you can test asynchronous Android presentation logic (`StateFlow`, `viewModelScope`, and `suspend` dependencies) deterministically, without relying on timing assumptions or real delays.

---

## Status

| Dimension | Status |
| :--- | :--- |
| Learning Status | Material available |
| Assessment Status | Not assessed |
| Build / Test Verification | Static review completed (root Gradle wrapper not yet configured) |

---

## Deliverables & Structure

- **Session Brief (Original Prompt):** [session-brief.md](docs/session-brief.md)
- **Architecture Strategy (Primary Deliverable):** [coroutine-testing-strategy.md](docs/architecture/coroutine-testing-strategy.md)
- **Senior Reviewer Guide & Assessment Solutions:** [reviewer-and-solutions.md](docs/reviewer-and-solutions.md)
- **Reference Implementation & Tests:**
  - `src/main/presentation/` — [AuthUiState.kt](src/main/presentation/AuthUiState.kt), [AuthViewModel.kt](src/main/presentation/AuthViewModel.kt), [AuthDependencies.kt](src/main/presentation/dependencies/AuthDependencies.kt)
  - `src/test/presentation/` — [MainDispatcherRule.kt](src/test/presentation/MainDispatcherRule.kt), [AuthFakes.kt](src/test/presentation/fakes/AuthFakes.kt), [AuthViewModelTest.kt](src/test/presentation/AuthViewModelTest.kt)

## What You Should Be Able to Defend

1. Why `runBlocking` + `delay()` produces flaky tests in CI while `runTest` + `StandardTestDispatcher` is deterministic.
2. How `Dispatchers.setMain` replaces `viewModelScope`'s default Main dispatcher on the JVM.
3. How `CompletableDeferred` verifies state publication independently of trailing background work (Scenario D).
4. How to test one-off effects and isolate coroutine failures without cancelling unrelated work.
5. When handwritten fakes outperform mocking frameworks.

## Key References

- [Android Developers — Testing Kotlin coroutines](https://developer.android.com/kotlin/coroutines/test)
- [Android Developers — Test your app's architecture](https://developer.android.com/training/testing/fundamentals)
