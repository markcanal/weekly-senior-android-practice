# Senior Android Developer Practice — Session 4 of 12

**Jetpack Compose: State Ownership, Recomposition, and UI Architecture**  
*(Advanced) (Jetpack Compose) Session 4 / 12*

> **Objective:** Design a Compose screen with clear state ownership, unidirectional data flow (UDF), lifecycle-aware collection, safe rapid-input cancellation, deliberate process-death restoration, and efficient list rendering.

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
- **Architecture Design Doc (Primary Deliverable):** [compose-state-management.md](docs/architecture/compose-state-management.md)
- **Senior Reviewer Guide & Assessment Solutions:** [reviewer-and-solutions.md](docs/reviewer-and-solutions.md)
- **Reference Implementation & Tests:**
  - `feature/product-search/domain/` — [Product.kt](feature/product-search/domain/Product.kt), [SearchProductsUseCase.kt](feature/product-search/domain/SearchProductsUseCase.kt)
  - `feature/product-search/presentation/` — [ProductSearchUiState.kt](feature/product-search/presentation/ProductSearchUiState.kt), [ProductSearchViewModel.kt](feature/product-search/presentation/ProductSearchViewModel.kt), [ProductSearchRoute.kt](feature/product-search/presentation/ProductSearchRoute.kt), [ProductSearchScreen.kt](feature/product-search/presentation/ProductSearchScreen.kt)
  - `feature/product-search/presentation/components/` — [ProductSearchField.kt](feature/product-search/presentation/components/ProductSearchField.kt), [ProductList.kt](feature/product-search/presentation/components/ProductList.kt), [ProductSearchContent.kt](feature/product-search/presentation/components/ProductSearchContent.kt)
  - `feature/product-search/test/` — [ProductSearchViewModelTest.kt](feature/product-search/test/ProductSearchViewModelTest.kt)

## What You Should Be Able to Defend

1. Why UI-local ephemeral state stays in Composables while business/restorable state belongs in `ViewModel` / `SavedStateHandle`.
2. How `debounce` + `distinctUntilChanged` + `flatMapLatest` prevents stale responses from overwriting newer searches while keeping input responsive.
3. Why `collectAsStateWithLifecycle()` beats unbounded Flow collection in Composables.
4. Which state survives process recreation (`query`, `category`, scroll position) vs gets reloaded (`products`, `isLoading`).
5. How `key`, `contentType`, and `derivedStateOf` optimize large `LazyColumn` lists.

## Key References

- [Android Developers — State and Jetpack Compose](https://developer.android.com/develop/ui/compose/state)
- [Android Developers — Lifecycle-aware Flow collection](https://developer.android.com/topic/architecture/ui-layer/state-production)
- [Android Developers — Side effects in Compose](https://developer.android.com/develop/ui/compose/side-effects)
- [Android Developers — Compose performance](https://developer.android.com/develop/ui/compose/performance)
