# Senior Android Developer Practice — Session 5 of 12

**Dependency Injection with Hilt: Component scopes, lifecycle ownership, and dependency graphs**  
*(Advanced) (Dependency Injection) Session 5 / 12*

> **Objective:** Demonstrate that you can design and maintain a dependency injection graph, choose appropriate component scopes, and prevent lifecycle-related bugs in a production Android application.

---

## Deliverables & Structure

- **Architecture Review (Primary Deliverable):** [dependency-injection-review.md](docs/architecture/dependency-injection-review.md)
- **Senior Reviewer Guide & Assessment Solutions:** [reviewer-and-solutions.md](docs/reviewer-and-solutions.md)
- **Reference Implementation (Modular Hilt Graph & Pure Unit Tests):**
  - `:core:domain` — Pure Kotlin contracts (`AuthRepository`, `ProductRepository`, `ExternalAuthLauncher`, domain models)
  - `:core:network` — Infrastructure module (`NetworkModule` with `@AuthenticatedClient` / `@PublicClient` qualifiers, `Retrofit`, `OkHttpClient`)
  - `:data:auth` & `:data:product` — Repository implementations & `@Binds` Hilt modules
  - `:feature:auth` & `:feature:product` — Feature ViewModels (`@HiltViewModel`) depending only on `:core:domain` contracts
  - `:app` — Application composition root (`@HiltAndroidApp`, `MainActivity` `@AndroidEntryPoint`, Activity-bound `ExternalAuthLauncher` integration)
  - `test` — Pure JUnit unit test (`ProductViewModelTest`) verifying `ProductViewModel` with a fake repository without bootstrapping Hilt
