# Hilt Dependency Architecture Review

> **Session 5 Deliverable** — Component scopes, lifecycle ownership, lifecycle-safe Activity integration, modular dependency graphs, and Hilt-free unit testing.

---

## 1. Diagnosis of the Flawed Implementation (Task A)

The original snippet compiles and "works" on first launch, but introduces **six structural and lifecycle defects** that explain every symptom reported by the team:

### Issue 1: Fatal Memory Leak — `@Singleton` Retains `MainActivity`
```kotlin
@Singleton
class AuthManager @Inject constructor(
    private val activity: MainActivity,
    private val authRepository: AuthRepository
)
```
- **Why it matters:** `SingletonComponent` lives for the entire process lifetime. Injecting `MainActivity` into a `@Singleton` pins the first `MainActivity` instance (along with its entire View hierarchy, `Window`, and `Context`) in memory forever. Every configuration change (rotation, dark mode, locale) creates a new `MainActivity` while the old one remains unreachable by GC—directly causing the **increasing memory usage after repeated Activity recreation**.
- Furthermore, Hilt **rejects** injecting an `ActivityComponent` binding (`MainActivity`) into a `SingletonComponent` binding at compile time unless someone worked around it with a global mutable holder or custom cast—either way, it is a severe lifecycle inversion.

### Issue 2: Dependency Inversion Violation & Feature Compilation Coupling
`ProductViewModel` (in a feature module) injects `AuthManager` (which directly references `MainActivity` from `:app`) and `AppModule` binds `AuthRepositoryImpl` directly inside `:app` or a shared module. Meanwhile, `ProductRepositoryImpl` is `@Singleton` and concrete classes are referenced across boundaries.
- **Why it matters:** Feature modules cannot compile independently if they depend on `:app` (`MainActivity`) or `:data` implementation classes (`AuthRepositoryImpl`, `ProductRepositoryImpl`). High-level presentation/domain policies are coupled to low-level Android and data details.

### Issue 3: Over-Scoping Stateless Repositories as `@Singleton`
`ProductRepositoryImpl` and `AuthRepositoryImpl` (via `provideAuthRepository`) are both annotated with `@Singleton`.
- **Why it matters:** Stateless repositories that merely coordinate `Api` and `Dao` calls do not own shared mutable state. Marking them `@Singleton` forces them (and any state they accidentally accumulate) to live for the entire process lifetime, encourages developers to store mutable caches on repositories without synchronization, and prevents garbage collection when no screen needs them.

### Issue 4: Misuse of `@Provides` for Interface-to-Implementation Binding
```kotlin
@Provides
@Singleton
fun provideAuthRepository(
    implementation: AuthRepositoryImpl
): AuthRepository = implementation
```
- **Why it matters:** Using `@Provides` in an `object` module for a simple interface binding forces Dagger/Hilt to generate a factory method and a module instance wrapper, even though no custom construction logic exists. `@Binds` in an `abstract class` module is zero-overhead at runtime because Dagger resolves the binding directly at compile time.

### Issue 5: Untestable `AuthManager` and `ProductViewModel`
Because `AuthManager` requires a concrete `MainActivity` in its constructor and is a concrete class rather than an interface, unit tests for `ProductViewModel` cannot construct `AuthManager` on the JVM without Robolectric or a full Hilt test harness (`@HiltAndroidTest`).
- **Why it matters:** Slows down unit tests from milliseconds to seconds and couples business-logic tests to Android framework classes.

### Issue 6: Ambiguous Ownership & Missing Scopes on Infrastructure
In the original setup, `AppModule` mixes feature/domain bindings (`AuthRepository`) into a catch-all `@InstallIn(SingletonComponent::class)` `AppModule` without separating network infrastructure (`OkHttpClient`, `Retrofit`, APIs) or qualifying multiple client configurations (e.g., authenticated vs. public `OkHttpClient`). Developers have no clear rule for what belongs in `SingletonComponent` vs. `ActivityComponent` vs. unscoped.

---

## 2. Redesigned Component & Dependency Graph (Task B & Task E)

### Scope Decisions

| Dependency | Proposed Scope | Rationale |
| :--- | :--- | :--- |
| **`OkHttpClient`** | `@Singleton` | Owns heavy connection pools, dispatcher thread pools, and HTTP cache. Must be shared process-wide to avoid socket/thread exhaustion. |
| **`Retrofit`** | `@Singleton` | Holds service proxy cache, converter factories, and call adapter factories; stateless wrapper around a `@Singleton` `OkHttpClient`. |
| **`AuthRepositoryImpl`** | **Unscoped** (or `@Singleton` *only* if it owns shared in-memory session state) | Stateless coordinator over `AuthApi` and `TokenStorage`. Unscoped lets Hilt create lightweight instances per consumer and GC them with the consumer's component. (Shared session/token state, if any, belongs in a dedicated `@Singleton SessionStore`). |
| **`ProductRepositoryImpl`** | **Unscoped** | Stateless coordinator over `ProductApi` and `ProductDao`. Does not own process-wide mutable state; Room `Dao` and `Retrofit` API are already backed by `@Singleton` DB/network pools. |
| **`AuthManager` / `AuthCoordinator`** | **Unscoped** (pure domain/auth coordinator) + **`@ActivityScoped` `ExternalAuthLauncher`** | Split responsibilities: pure auth coordination (`AuthCoordinator` or `AuthUseCase`) has no `Activity` reference and is unscoped. The Activity-bound UI flow (`ExternalAuthLauncher`) is `@ActivityScoped` and bound in `ActivityComponent`. |
| **`ProductViewModel`** | `@HiltViewModel` (`ViewModelComponent`) | Lifecycle-managed by `ViewModelProvider` / `ViewModelComponent`; survives configuration changes and is cleared when the navigation backstack entry / Activity finishes. |

### Corrected Component & Module Graph

```mermaid
flowchart TB
    subgraph App[":app (Composition Root)"]
        AppClass["@HiltAndroidApp Application"]
        MainAct["@AndroidEntryPoint MainActivity"]
        ActMod["ActivityAuthModule (@InstallIn(ActivityComponent))"]
    end

    subgraph FeatureAuth[":feature:auth"]
        AuthVM["@HiltViewModel AuthViewModel"]
    end

    subgraph FeatureProduct[":feature:product"]
        ProdVM["@HiltViewModel ProductViewModel"]
    end

    subgraph CoreDomain[":core:domain (Pure Kotlin)"]
        AuthRepo["interface AuthRepository"]
        ProdRepo["interface ProductRepository"]
        AuthLauncher["interface ExternalAuthLauncher"]
    end

    subgraph DataAuth[":data:auth"]
        AuthRepoImpl["AuthRepositoryImpl"]
        AuthDataMod["AuthDataModule (@Binds, SingletonComponent)"]
    end

    subgraph DataProduct[":data:product"]
        ProdRepoImpl["ProductRepositoryImpl"]
        ProdDataMod["ProductDataModule (@Binds, SingletonComponent)"]
    end

    subgraph CoreNetwork[":core:network"]
        NetMod["NetworkModule (@Provides @Singleton)"]
        OkHttp["OkHttpClient (@AuthenticatedClient / @PublicClient)"]
        Retro["Retrofit"]
    end

    FeatureAuth --> CoreDomain
    FeatureProduct --> CoreDomain
    DataAuth --> CoreDomain
    DataAuth --> CoreNetwork
    DataProduct --> CoreDomain
    DataProduct --> CoreNetwork
    App --> FeatureAuth
    App --> FeatureProduct
    App --> DataAuth
    App --> DataProduct
    App --> CoreNetwork

    ActMod -.->|"@Binds @ActivityScoped"| AuthLauncher
    AuthDataMod -.->|"@Binds (unscoped)"| AuthRepo
    ProdDataMod -.->|"@Binds (unscoped)"| ProdRepo
    NetMod -.->|"@Provides @Singleton"| OkHttp
    NetMod -.->|"@Provides @Singleton"| Retro
```

> [!IMPORTANT]
> Notice the direction of arrows: **Feature modules only depend on `:core:domain`**. They never import `:data:*`, `:core:network`, or `:app`. The `:app` module is the sole composition root that aggregates feature, data, and infrastructure modules so Hilt can generate the complete `SingletonComponent` and `ActivityComponent` graphs.

---

## 3. Corrected Hilt Modules: `@Binds` vs. `@Provides` & Qualifiers (Task C)

### Repository Binding (`@Binds`)
```kotlin
@Module
@InstallIn(SingletonComponent::class)
abstract class AuthDataModule {

    @Binds
    abstract fun bindAuthRepository(
        implementation: AuthRepositoryImpl
    ): AuthRepository
}
```

### Infrastructure Provision (`@Provides` + `@Qualifier`)
```kotlin
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AuthenticatedClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PublicClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    @PublicClient
    fun providePublicOkHttpClient(): OkHttpClient =
        OkHttpClient.Builder().build()

    @Provides
    @Singleton
    @AuthenticatedClient
    fun provideAuthenticatedOkHttpClient(
        authInterceptor: AuthInterceptor
    ): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .build()

    @Provides
    @Singleton
    fun provideRetrofit(
        @AuthenticatedClient okHttpClient: OkHttpClient
    ): Retrofit =
        Retrofit.Builder()
            .baseUrl("https://api.example.com/")
            .client(okHttpClient)
            .build()
}
```

### When to use `@Binds` vs. `@Provides`
- **Use `@Binds`** in an `abstract class` module when you own the implementation class, it has an `@Inject constructor`, and you are simply mapping an interface to that concrete implementation. Hilt generates no factory wrapper for `@Binds`.
- **Use `@Provides`** in an `object` module when:
  1. You do not own the class (third-party SDKs like `Retrofit`, `OkHttpClient`, `RoomDatabase`).
  2. Construction requires a Builder, factory method, or runtime configuration (`Retrofit.Builder()...build()`).
  3. Multiple qualified configurations of the same type are needed (`@AuthenticatedClient` vs `@PublicClient`).

---

## 4. Lifecycle-Safe Activity Integration (Task D)

When `AuthManager` needs to launch an external authentication flow (e.g., Chrome Custom Tabs, OAuth `ActivityResultLauncher`, or Google Sign-In UI) that requires an `Activity`:

### Option 1 (Recommended for Compose / Modern Android): UI-Driven Event + `Activity` as Method Parameter / Launcher
1. `AuthViewModel` / `ProductViewModel` never holds an `Activity` or `ActivityScoped` dependency.
2. When authentication is required, the ViewModel emits a one-shot UI effect (e.g., `AuthEffect.LaunchExternalSignIn(request)`).
3. The Composable / `Activity` collects the effect and invokes `externalAuthLauncher.launch(activity, request)` or an `ActivityResultLauncher`.
4. **Why this is safest:** ViewModels (`ViewModelComponent`) outlive `Activity` instances across configuration changes. Even an `@ActivityScoped` dependency **cannot** be injected into a `@HiltViewModel` (Hilt enforces this at compile time because `ViewModelComponent` is a sibling/longer-lived scope than `ActivityComponent`).

### Option 2 (When an Activity-scoped coordinator is needed in UI layer): `@ActivityScoped` Interface
If an Activity-level UI helper must be injected into a `Fragment` or `Activity` (never into a `ViewModel` or `@Singleton`):
```kotlin
// :core:domain or :feature:auth (no Android Activity import if using an opaque handle or callback)
interface ExternalAuthLauncher {
    suspend fun launchExternalAuth(): ExternalAuthResult
}

// :app (ActivityComponent only!)
@ActivityScoped
class ActivityExternalAuthLauncher @Inject constructor(
    private val activity: FragmentActivity
) : ExternalAuthLauncher { ... }

@Module
@InstallIn(ActivityComponent::class)
abstract class ActivityAuthModule {
    @Binds
    @ActivityScoped
    abstract fun bindExternalAuthLauncher(
        impl: ActivityExternalAuthLauncher
    ): ExternalAuthLauncher
}
```
Here, `ActivityExternalAuthLauncher` is strictly bound in `ActivityComponent` with `@ActivityScoped`. When `MainActivity` is destroyed on rotation, the old `ActivityComponent` and its `ActivityExternalAuthLauncher` are garbage-collected together—zero leaks.

---

## 5. Unit Testing Consumers Without Hilt

Because `ProductViewModel` depends only on the pure Kotlin interface `ProductRepository` and `AuthRepository` via constructor injection (`@Inject constructor`), unit tests do not need Hilt, Robolectric, or `:data` / `:core:network`:

```kotlin
class ProductViewModelTest {

    @Test
    fun `loads products and reflects authenticated state without Hilt`() = runTest {
        val fakeProductRepo = FakeProductRepository(
            products = listOf(Product("p1", "Keyboard", 99.0))
        )
        val fakeAuthRepo = FakeAuthRepository(initialSignedIn = true)

        val viewModel = ProductViewModel(
            productRepository = fakeProductRepo,
            authRepository = fakeAuthRepo
        )

        val state = viewModel.uiState.value
        assertEquals(1, state.products.size)
        assertTrue(state.isAuthenticated)
    }
}
```
See [ProductViewModelTest.kt](../../feature/product/src/test/kotlin/com/practice/feature/product/ProductViewModelTest.kt) for the full executable test suite.

---

## 6. Architectural Trade-offs

1. **Unscoped Stateless Repositories vs. `@Singleton` Repositories**
   - *Choice:* Keep stateless repositories unscoped; reserve `@Singleton` for shared mutable state (`SessionStore`) and expensive infrastructure (`OkHttpClient`, `Retrofit`, `RoomDatabase`).
   - *Trade-off:* Slightly more short-lived object allocations when multiple ViewModels inject a repository, in exchange for eliminating accidental global mutable state, avoiding unnecessary synchronization, and allowing prompt garbage collection.
   - *Reversibility:* Trivial—adding or removing `@Singleton` on a `@Binds` method or implementation class is a one-line change.

2. **Fine-Grained `:data:*` Modules + `:core:domain` vs. Monolithic `:data` Module**
   - *Choice:* Feature modules depend only on `:core:domain`; `:data:auth` and `:data:product` implement contracts and are wired in `:app`.
   - *Trade-off:* Increases Gradle module count and requires explicit `build.gradle.kts` wiring in `:app`, in exchange for parallel compilation, strict Dependency Inversion enforcement, and fast isolated feature tests.

3. **UI-Driven One-Shot Effect for External Auth vs. Injecting `Activity` into a Coordinator**
   - *Choice:* Emit a UI effect from `@HiltViewModel` and pass `Activity` / `ActivityResultLauncher` at the UI call site (or use `@ActivityScoped` strictly in `ActivityComponent`).
   - *Trade-off:* Adds a small amount of UI-layer event handling boilerplate, in exchange for compile-time safety against `ViewModel` → `Activity` and `@Singleton` → `Activity` memory leaks and 100% JVM-testable ViewModels.

4. **`@Binds` Abstract Modules vs. `@Provides` Object Modules**
   - *Choice:* Default to `@Binds` for all interface-to-implementation mappings; reserve `@Provides` for third-party builders and `@Qualifier` variants.
   - *Trade-off:* Requires separate `abstract class` modules from `object` `@Provides` modules (or `@JvmStatic` methods), in exchange for smaller generated Dagger code and lower runtime overhead.
