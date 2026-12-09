# Session 5: Senior Android Developer Technical Reviewer Guide & Solutions

This guide provides tech leads, interviewers, and senior candidates with complete model solutions, code review analysis, and interview assessment answers for **Session 5 of 12: Dependency Injection with Hilt — Component Scopes, Lifecycle Ownership, and Dependency Graphs**.

---

## 1. Evaluation Rubric & Benchmark Expectations

| Assessment Area | Weight | Senior-Level Bar (Score ≥ 80%) | Common Junior/Mid Pitfalls |
| :--- | :---: | :--- | :--- |
| **Hilt component and scope understanding** | 25% | Accurately maps component lifetimes (`SingletonComponent`, `ActivityRetainedComponent`, `ViewModelComponent`, `ActivityComponent`). Explains that scope controls instance reuse *within* a component instance, not global magic. | Annotating everything `@Singleton`; assuming unscoped means "bad" or that `@ActivityRetainedScoped` is the same as `@Singleton`. |
| **Lifecycle and memory leak prevention** | 20% | Immediately spots `@Singleton` retaining `MainActivity` as a fatal leak + compile-time hierarchy violation. Decouples UI-triggered Activity flows via `@ActivityScoped` or one-shot UI effects. | Passing `Activity` into `ViewModel` or `@Singleton` coordinators; holding `Context` references without distinguishing `Application` vs `Activity`. |
| **Correct dependency binding strategy** | 15% | Uses `@Inject constructor` for owned classes, `@Binds` in `abstract class` modules for interface mappings, and `@Provides` + `@Qualifier` for third-party builders or multi-variant types. | Using `@Provides` in `object` modules for simple interface-to-impl bindings; forgetting `@Qualifier` when providing multiple `OkHttpClient`s. |
| **Modular dependency architecture** | 15% | Enforces Dependency Inversion: `:feature:*` depends only on `:core:domain`; `:data:*` implements contracts; `:app` acts as the composition root. | Letting `:feature:product` depend on `:data:auth` or `:app` (`MainActivity`) so Hilt can resolve bindings. |
| **Testability and isolation** | 15% | Demonstrates pure JVM unit tests (`ProductViewModelTest`) using constructor-injected fakes without `@HiltAndroidTest` or Robolectric. | Requiring `@HiltAndroidTest` and full Dagger graph generation for simple ViewModel unit tests. |
| **Senior-level trade-off reasoning** | 10% | Refutes "expensive = always `@Singleton`" by separating construction cost, shared mutable state, thread safety, and lifecycle ownership. | Applying dogmatic rules ("always `@Singleton`" or "never `@Singleton`"). |

---

## 2. Practical Exercise Solutions (Tasks A – E)

### Task A — Issues in the Original Implementation
See [dependency-injection-review.md](architecture/dependency-injection-review.md) Section 1 for the full breakdown of all six issues:
1. **`@Singleton AuthManager` retaining `MainActivity`:** Causes a severe memory leak on every configuration change and violates Hilt's component hierarchy (`SingletonComponent` cannot inject `ActivityComponent` bindings).
2. **Dependency Inversion Violation:** `ProductViewModel` depends on `AuthManager` (coupled to `:app`'s `MainActivity`), and `AppModule` couples `:app` / `:feature` to `:data` concrete classes, breaking independent feature compilation.
3. **Over-Scoping Stateless Repositories as `@Singleton`:** `ProductRepositoryImpl` and `AuthRepositoryImpl` have no process-wide mutable state of their own; scoping them as `@Singleton` risks accidental global state accumulation and prevents GC.
4. **Misusing `@Provides` for Interface Mapping:** `provideAuthRepository(impl: AuthRepositoryImpl): AuthRepository` generates unnecessary Dagger factory and module wrapper code instead of zero-overhead `@Binds`.
5. **Untestable `AuthManager` & `ProductViewModel`:** Concrete `MainActivity` constructor parameter blocks fast JVM unit tests.
6. **Ambiguous Ownership & Missing Network Qualifiers:** Catch-all `AppModule` mixes domain bindings with infrastructure without separating `@AuthenticatedClient` vs `@PublicClient`.

### Task B — Redesigned Scope Table

| Dependency | Proposed Scope | Rationale |
| :--- | :--- | :--- |
| **`AuthManager` (split)** | **Unscoped** (`AuthViewModel` / domain coordinator) + **`@ActivityScoped`** (`ExternalAuthLauncher`) | Business/auth logic has no `Activity` reference; Activity-bound launch logic lives strictly in `ActivityComponent`. |
| **`AuthRepositoryImpl`** | **Unscoped** (shared mutable state extracted to `@Singleton SessionStateStore` / `SessionTokenStore`) | Stateless coordinator over `AuthApi` and `@Singleton` token/session stores. |
| **`ProductRepositoryImpl`** | **Unscoped** | Stateless coordinator over `ProductApi` and `ProductDao`; underlying DB and HTTP pools are `@Singleton`. |
| **`Retrofit`** | `@Singleton` | Caches service proxies and converter/adapter factories; wraps `@Singleton OkHttpClient`. |
| **`OkHttpClient`** | `@Singleton` (with `@AuthenticatedClient` / `@PublicClient`) | Owns connection pools, dispatcher threads, and HTTP cache; must be shared process-wide. |
| **`ProductViewModel`** | `@HiltViewModel` (`ViewModelComponent`) | Survives configuration changes and is cleared when the navigation destination / Activity finishes. |

### Task C — `@Binds` vs. `@Provides`
- Reference implementations:
  - `@Binds` in `abstract class` modules: [AuthDataModule.kt](../data/auth/src/main/kotlin/com/practice/data/auth/di/AuthDataModule.kt), [ProductDataModule.kt](../data/product/src/main/kotlin/com/practice/data/product/di/ProductDataModule.kt)
  - `@Provides` + `@Qualifier` in `object` module: [NetworkModule.kt](../core/network/src/main/kotlin/com/practice/core/network/di/NetworkModule.kt), [NetworkQualifiers.kt](../core/network/src/main/kotlin/com/practice/core/network/di/NetworkQualifiers.kt)

### Task D — Lifecycle-Safe Activity Integration
- Reference implementation:
  - Pure contract in `:core:domain`: [ExternalAuthLauncher.kt](../core/domain/src/main/kotlin/com/practice/core/domain/auth/ExternalAuthLauncher.kt)
  - One-shot effect emitted by `@HiltViewModel`: [AuthViewModel.kt](../feature/auth/src/main/kotlin/com/practice/feature/auth/AuthViewModel.kt)
  - `@ActivityScoped` implementation & `ActivityComponent` module in `:app`: [ActivityExternalAuthLauncher.kt](../app/src/main/kotlin/com/practice/app/auth/ActivityExternalAuthLauncher.kt)
  - Collected safely with `repeatOnLifecycle(Lifecycle.State.STARTED)` in [MainActivity.kt](../app/src/main/kotlin/com/practice/app/MainActivity.kt)

### Task E — Modularization & Composition Root
- `:core:domain`: `AuthRepository`, `ProductRepository`, `ExternalAuthLauncher`, domain models (`Product`, `AuthSession`, `ExternalAuthResult`). Pure Kotlin, zero Android/Hilt runtime dependencies.
- `:core:network`: `NetworkModule`, `@AuthenticatedClient` / `@PublicClient`, `OkHttpClient`, `Retrofit`, `AuthApi`, `ProductApi`, `AuthInterceptor`, `SessionTokenStore`.
- `:data:auth` & `:data:product`: `AuthRepositoryImpl` + `AuthDataModule`, `ProductRepositoryImpl` + `ProductDataModule`. Depend on `:core:domain` and `:core:network`.
- `:feature:auth` & `:feature:product`: `AuthViewModel`, `ProductViewModel`. Depend **only** on `:core:domain`.
- `:app`: `@HiltAndroidApp PracticeApplication` and `@AndroidEntryPoint MainActivity` aggregate all modules so Hilt generates the unified component graph at compile time.

---

## 3. Senior-Level Interview Assessment — Model Answers

### 1. Inspecting the Dependency Graph (30-Module Codebase)
- Enable Dagger/Hilt compiler reporting and inspect generated `*HiltComponents` / `@ComponentTreeDeps` or use **Dagger/Hilt Graph Visualization** / **Android Studio Dagger Gutter Icons** to trace bindings across modules.
- Audit Gradle module dependencies (`./gradlew :feature:foo:dependencies`) to find illegal edges (`:feature:* -> :data:*` or `:feature:* -> :app`).
- Grep for `@InstallIn(SingletonComponent::class)` and `@Singleton` across feature/data modules to build an inventory of process-scoped objects.

### 2. Identifying Incorrect Component Scopes
- **Rule of thumb:** Only scope a dependency when **instance sharing** is functionally required (shared mutable state, expensive OS/network/DB pool) *and* its lifetime matches the target component.
- Flag any stateless repository, mapper, or use case annotated with `@Singleton`.
- Flag any dependency scoped to `SingletonComponent` that only serves a single user flow or screen (candidates for `ActivityRetainedComponent`, `ViewModelComponent`, or unscoped).

### 3. Identifying and Preventing Lifecycle Leaks
- **Static & Compile-time checks:** Search for `Activity`, `Fragment`, `View`, or `Context` constructor parameters inside `@Singleton` or `@ViewModelScoped` classes. Replace `Activity` context with `@ApplicationContext` where only app resources/prefs are needed, or move Activity-bound logic to `@ActivityScoped` / UI-effect callbacks.
- **Runtime verification:** Integrate **LeakCanary** in debug builds and run automated rotation / `recreate()` stress tests to catch retained `Activity` or `View` instances.

### 4. Separating Feature Contracts from Infrastructure
- Extract pure Kotlin interfaces and domain models into `:core:domain` (or `:feature:X:api` / `:core:X:api` contracts).
- Move implementations (`*RepositoryImpl`) and `@Binds` modules into `:data:*` modules.
- Enforce boundaries with Gradle **Dependency Analysis Plugin** or **ArchUnit / Konsist** checks in CI so `:feature:*` cannot import `:data:*`.

### 5. Constructor Injection vs. `@Binds` vs. `@Provides`
- **Constructor Injection (`@Inject constructor`):** Default for all owned classes. Zero module boilerplate.
- **`@Binds` (`abstract class` module):** Default for binding an owned `@Inject` implementation to an interface. No runtime factory overhead.
- **`@Provides` (`object` module):** Reserved for third-party classes (`Retrofit`, `OkHttpClient`, `Room`), builder/factory construction, or `@Qualifier` variants.

### 6. Making Business Logic Testable Without Hilt
- Ensure ViewModels and UseCases accept pure Kotlin interfaces via `@Inject constructor` and never import `Context`, `Activity`, or Hilt test annotations.
- Write fast JVM unit tests using lightweight in-memory fakes (see [ProductViewModelTest.kt](../feature/product/src/test/kotlin/com/practice/feature/product/ProductViewModelTest.kt)). Reserve `@HiltAndroidTest` strictly for end-to-end integration/UI tests.

### 7. Handling Multiple Implementations with Qualifiers
- Define `@Qualifier` annotations with `@Retention(AnnotationRetention.BINARY)` (e.g., `@AuthenticatedClient`, `@PublicClient`).
- Apply the same qualifier on both the `@Provides`/`@Binds` declaration and the consumer injection site. Avoid `@Named("string")` in favor of type-safe custom annotations to prevent typo bugs.

### 8. Gradual Migration Strategy Without Breaking Features
1. **Stop the bleeding (CI Guardrails):** Add lint/Konsist rules banning `Activity`/`View` injection into `@Singleton` and blocking new `:feature -> :data` edges.
2. **Extract contracts & fix leaks first:** Pull interfaces into `:core:domain` (using `typealias` temporarily if package moves would cause huge diffs) and refactor `@Singleton` Activity leaks into `@ActivityScoped` or UI effects.
3. **Unscope stateless bindings incrementally:** Remove `@Singleton` from stateless repositories/use cases one module at a time while verifying unit tests and LeakCanary, then split catch-all `AppModule`s into feature/data-owned `@Binds` modules.

### Additional Challenge: *"If a dependency is expensive to construct, it should always be `@Singleton`."*
**Reject this statement as an oversimplification.**
1. **Expensive construction ≠ Shared ownership:** A dependency might be moderately expensive to construct (e.g., a large parser or per-session cache) yet hold user-session or screen-specific state. Making it `@Singleton` leaks user state across logout/login or retains memory after the flow finishes—`ActivityRetainedScoped`, `ViewModelScoped`, or a custom session scope may be the right lifetime.
2. **Thread safety & synchronization cost:** A `@Singleton` instance is accessible concurrently from any thread in the process. Making an object `@Singleton` forces you to guarantee thread safety (mutexes, atomics, immutable state), which can introduce contention or subtle race conditions.
3. **Memory vs. CPU trade-off:** Holding an expensive object in memory forever (`@Singleton`) trades RAM for CPU. On memory-constrained Android devices, keeping rarely used heavy objects alive process-wide increases LMK (Low Memory Killer) termination risk.
4. **When `@Singleton` *is* justified:** True process-wide infrastructure with connection/thread pools (`OkHttpClient`, `RoomDatabase`, `WorkManager`) or process-wide shared mutable state (`SessionTokenStore`).
