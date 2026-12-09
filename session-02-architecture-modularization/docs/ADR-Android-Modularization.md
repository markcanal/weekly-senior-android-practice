# ADR: Android Modularization & Dependency Boundaries for Rewards Application

**Status:** Proposed / Accepted  
**Session:** Senior Android Developer Practice — Session 2 of 12  
**Focus:** Dependency Inversion, Gradle Build Avoidance, Feature Isolation, and Incremental Migration  

---

## 1. Current Architecture Problems

In typical tightly coupled Android codebases (where `:feature:rewards`, `:data`, `:domain`, and `:app` have inverted or horizontal dependencies), four critical architectural violations degrade velocity and build health:

1. **Inverted Domain-to-Data Dependency (Violates Dependency Inversion Principle):**
   When `:feature:rewards` or `:domain` depends directly on `:data`, business and UI layers become coupled to concrete infrastructure details (Retrofit DTOs, Room entities, Firebase SDKs). Any schema or network change forces recompilation of downstream feature modules.
2. **Direct Feature-to-Feature Dependencies:**
   When `:feature:rewards` depends directly on `:feature:auth` or `:feature:profile`, modules cannot be built, tested, or owned independently. Changes in one feature trigger ABI ripple recompilations across sibling features and risk circular dependencies.
3. **Overuse of `api` Instead of `implementation` in Shared/Data Modules:**
   Exposing dependencies transitively via Gradle's `api` configuration leaks internal libraries (e.g., OkHttp, Gson, Room) onto consumer compile classpaths, destroying Gradle compilation avoidance and increasing incremental build times.
4. **Monolithic Shared Modules & Leaked Concrete Implementations:**
   Putting all models, UI widgets, and repository implementations into a single shared `:core` or `:common` module creates a bottleneck where every small edit invalidates the build cache for the entire 20-module graph.

---

## 2. Proposed Module Structure

The target topology enforces a strict **Directed Acyclic Graph (DAG)** with inverted dependencies: concrete `:data` depends on `:core:domain`, and features remain completely isolated horizontally.

```mermaid
flowchart TD
    APP[":app (Composition Root & NavHost)"]

    subgraph Features["Isolated Feature Layer (Horizontal Isolation)"]
        FREW[":feature:rewards"]
        FAUTH[":feature:auth"]
        FPROF[":feature:profile"]
    end

    subgraph Data["Infrastructure Layer"]
        DATA[":data (Repo Impls & Hilt @Binds)"]
    end

    subgraph Core["Pure Contracts & Shared Foundations"]
        DOM[":core:domain (Pure Kotlin JVM — Interfaces, Models, UseCases)"]
        UI[":core:ui (Design System Components)"]
        NAV[":core:navigation (Lightweight Route Contracts)"]
    end

    APP --> FREW
    APP --> FAUTH
    APP --> FPROF
    APP --> DATA

    FREW --> DOM
    FREW --> UI
    FREW --> NAV

    FAUTH --> DOM
    FAUTH --> UI
    FAUTH --> NAV

    FPROF --> DOM
    FPROF --> UI
    FPROF --> NAV

    DATA --> DOM
```

---

## 3. Dependency Rules

| Module Layer | Can Depend On | Cannot Depend On | Ownership Responsibility |
| :--- | :--- | :--- | :--- |
| **`:app`** | `:feature:*`, `:data`, `:core:*` | N/A (Top of graph) | Application startup, Dagger/Hilt root graph assembly, top-level `NavHost` routing between features. |
| **`:feature:*`** | `:core:domain`, `:core:ui`, `:core:navigation` | `:data`, other `:feature:*`, `:app` | Screen UI (Compose), ViewModels, presentation state, feature-specific navigation endpoints. |
| **`:data`** | `:core:domain` (and `:core:network` / `:core:database` if split) | `:feature:*`, `:app` | Repository implementations (`internal`), DTO-to-Domain mappers, caching, network calls, Hilt `@Binds` modules. |
| **`:core:domain`** | Pure Kotlin Stdlib / Coroutines / `javax.inject` | `:data`, `:feature:*`, Android SDK | Domain entities, repository interfaces, shared business use cases. Pure JVM module for fastest compilation. |

### Gradle Exposure Discipline (`implementation` vs `api`)
- Default to **`implementation`** everywhere so transitive dependencies remain hidden from downstream compile classpaths.
- Reserve **`api`** strictly for types that appear directly in a module's public method signatures, return types, or supertypes (e.g., exposing `androidx.navigation.NavGraphBuilder` from a feature module if `:app` calls a `NavGraphBuilder.rewardsScreen(...)` extension).

---

## 4. DI Strategy (Connecting Abstractions and Implementations with Hilt)

Because `:feature:rewards` depends only on `:core:domain` (and never on `:data`), it cannot instantiate `RewardsRepositoryImpl`. Hilt bridges this boundary at compile time:

1. **Contract in `:core:domain`:** Declares `interface RewardsRepository` and constructor-injects it into `RedeemRewardUseCase` using standard `javax.inject.Inject` (keeping `:core:domain` free of Android/Hilt SDK plugins).
2. **Implementation & Binding in `:data`:** `internal class RewardsRepositoryImpl` implements `RewardsRepository`. Alongside it sits an `@Module @InstallIn(SingletonComponent::class)` abstract class (`RewardsDataModule`) containing `@Binds abstract fun bindRewardsRepository(impl: RewardsRepositoryImpl): RewardsRepository`.
3. **Assembly in `:app`:** Because `:app` depends on both `:feature:rewards` and `:data`, the `@HiltAndroidApp` processor inside `:app` aggregates all `@InstallIn` modules across the dependency graph, automatically injecting `RewardsRepositoryImpl` wherever `:feature:rewards` requests `RewardsRepository`.

---

## 5. Migration Strategy (Three Incremental Steps)

To eliminate regression risk on a live 20-module codebase, migrate incrementally via **Strangler Fig** and **Dependency Inversion** rather than a risky big-bang rewrite:

1. **Step 1 — Establish `:core:domain` & Extract Interfaces (Zero Runtime Risk):**
   Introduce pure Kotlin interfaces in `:core:domain` matching existing repository signatures. Have existing classes in `:data` implement these interfaces and bind them via Hilt `@Binds`. Legacy callers continue working undisturbed.
2. **Step 2 — Decouple Horizontal Feature Dependencies via `:app` Navigation Callbacks:**
   Break `:feature:A -> :feature:B` links one screen at a time by replacing direct Activity/Fragment/Composable references with navigation lambdas or `:core:navigation` route objects wired in `:app`. Add a CI Gradle dependency-guard check (e.g., custom Gradle task or `module-graph-assert`) forbidding new feature-to-feature edges.
3. **Step 3 — Split Bloated Shared Modules & Replace `api` with `implementation`:**
   Audit the shared module using build scans; extract high-churn code into cohesive modules (e.g., `:core:ui`, `:core:analytics`) and convert `api(...)` dependencies to `implementation(...)` to restore Gradle compilation avoidance.

---

## 6. Success Metrics

| Metric | Baseline (Broken Graph) | 3-Month Target | Measurement Method |
| :--- | :--- | :--- | :--- |
| **Incremental Build Time (1-line change in `:data`)** | Triggers downstream feature recompilation (~3–5 min) | **< 45 seconds** (only `:data` & `:app` relink) | Gradle Build Scan / CI build duration telemetry |
| **Clean Full Build Time** | ~8 minutes | **≤ 4.5 minutes** (parallelism + JVM domain modules) | CI pipeline P50/P90 clean build tracking |
| **Architectural Boundary Violations** | Multiple feature-to-feature & feature-to-data edges | **0 forbidden edges** enforced on every PR | Automated CI check (`dependencyGuard` / custom Gradle graph task) |
| **Unit Test Execution Speed (Business Logic)** | Requires Robolectric/Android test runner | **< 10 seconds** pure JVM execution in `:core:domain` | CI JUnit test report for `:core:domain:test` |
