# Session 6 Brief — Advanced Android Testing

**Title:** Advanced Android Testing: Test Architecture, Repository Contracts, and Integration Boundaries  
**Level:** Advanced (Testing) — Session 6 / 12

## Objective

Demonstrate that you can design a reliable testing strategy for a multi-module Android application, select the right test level, and identify architectural problems through testing.

## Feature Scenario (Inventory)

Simplified overview from the prompt (dependency direction corrected in the strategy doc):

- `:feature:inventory`
- `:core:domain` / `:domain:inventory`
- `:data:inventory` → `:core:network`, `:core:database`

Supported behaviors:
1. Viewing products.
2. Searching products.
3. Updating stock quantities.
4. Viewing low-stock warnings.
5. Offline access to previously synchronized inventory.
6. Automatic synchronization when connectivity returns.

Reported defects from a recent release:
- Product quantities sometimes display outdated values.
- Offline search behaves differently from online search.
- Stock updates occasionally appear successful but are not persisted.
- UI tests pass, but production synchronization failures still occur.
- Tests sometimes fail depending on execution order.

## Tasks

- **Task A — Testing matrix:** Unit, integration, UI (if justified), and critical negative scenarios for all six behaviors.
- **Task B — Repository contract tests:** At least five behavioral guarantees for `InventoryRepository` (`getProducts`, `updateStock`, `observeLowStockProducts`).
- **Task C — Offline synchronization integration test:** Local seed → offline → stock update queued → reconnect → sync submits → server acknowledges → local status updated, plus partial server failure handling.
- **Task D — Diagnose flaky tests:** Identify at least four flaws in the `runBlocking` + `Thread.sleep(1000)` test and rewrite it deterministically.
- **Task E — Architecture enforcement:** At least three automated checks preventing architectural regression in a multi-module app.

## Interview Assessment

35-module Android team with 72% line coverage, flaky instrumentation tests, slow CI, passing unit tests despite production integration defects, repository over-mocking, untested DB migrations, and feature → network violations.

1. Why is line coverage insufficient as a measure of quality?
2. How would you identify missing test coverage at architectural boundaries?
3. Which tests run on every PR vs scheduled CI pipelines?
4. How would you reduce flaky instrumentation tests?
5. How would you test Room database migrations?
6. How would you introduce repository contract tests?
7. How would you prevent architecture violations automatically?
8. How would you measure whether the testing strategy improves production reliability?
9. Additional challenge: Management asks to raise line coverage from 72% to 90% in one month — defend your response using engineering outcomes.

## Evaluation Rubric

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

Passing target: **80%**.
