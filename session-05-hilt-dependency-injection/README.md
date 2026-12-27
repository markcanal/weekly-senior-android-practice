# Senior Android Developer Practice — Session 5 of 12

**Dependency Injection with Hilt: Component Scopes, Lifecycle Ownership, and Dependency Graphs**  
*(Advanced) (Dependency Injection) Session 5 / 12*

> **Objective:** Design and maintain a compile-time dependency injection graph, choose appropriate component scopes, prevent lifecycle leaks, and keep presentation unit tests free of DI frameworks.

---

## Status

| Dimension | Status |
| :--- | :--- |
| Learning Status | Material available |
| Assessment Status | Not assessed |
| Build / Test Verification | Static review completed (minor audit notes in [PROGRESS.md](../docs/PROGRESS.md)) |

---

## Deliverables & Structure

- **Architecture Review (Primary Deliverable):** [dependency-injection-review.md](docs/architecture/dependency-injection-review.md)
- **Senior Reviewer Guide & Assessment Solutions:** [reviewer-and-solutions.md](docs/reviewer-and-solutions.md)
- **Reference Implementation (Modular Hilt Graph & Pure Unit Tests):**
  - `:core:domain` — Pure Kotlin contracts (`AuthRepository`, `ProductRepository`, `ExternalAuthLauncher`, domain models)
  - `:core:network` — Infrastructure module (`NetworkModule` with `@AuthenticatedClient` / `@PublicClient` qualifiers, `Retrofit`, `OkHttpClient`, `AuthInterceptor`)
  - `:data:auth` & `:data:product` — Repository implementations & `@Binds` Hilt modules
  - `:feature:auth` & `:feature:product` — Feature ViewModels (`@HiltViewModel`) depending only on `:core:domain` contracts
  - `:app` — Application composition root (`@HiltAndroidApp`, `MainActivity` `@AndroidEntryPoint`, Activity-bound `ExternalAuthLauncher` integration)
  - `test` — Pure JUnit unit test ([ProductViewModelTest.kt](feature/product/src/test/kotlin/com/practice/feature/product/ProductViewModelTest.kt)) verifying `ProductViewModel` with fakes without bootstrapping Hilt

## What You Should Be Able to Defend

1. Why `@Singleton` must never capture `Activity`-scoped or UI-owned collaborators.
2. When to prefer `@Binds` (interface binding) vs `@Provides` (builder/third-party factories).
3. How custom qualifiers disambiguate `@PublicClient` vs `@AuthenticatedClient` Retrofit/OkHttp graphs.
4. How one-shot UI effects decouple `@HiltViewModel` from `@ActivityScoped` launchers.
5. Why constructor injection keeps JVM unit tests fast and DI-framework-free.

## Key References

- [Android Developers — Dependency injection with Hilt](https://developer.android.com/training/dependency-injection/hilt-android)
- [Android Developers — Hilt component hierarchy and scopes](https://developer.android.com/training/dependency-injection/hilt-android#component-hierarchy)
