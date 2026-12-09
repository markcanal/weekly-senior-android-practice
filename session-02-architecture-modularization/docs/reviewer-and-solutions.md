# Session 2: Senior Android Developer Technical Reviewer Guide & Solutions

This guide provides tech leads, interviewers, and senior candidates with complete model solutions, Gradle implementations, interview assessment answers, and scoring criteria for **Session 2 of 12: Architecture and Modularization**.

---

## 1. Evaluation Rubric & Benchmark Expectations

| Assessment Area | Weight | Senior-Level Bar (Score ≥ 80%) | Common Junior/Mid Pitfalls |
| :--- | :---: | :--- | :--- |
| **Identifying dependency violations** | 20% | Spots inverted `:domain -> :data` or `:feature -> :data` couplings, horizontal `:feature -> :feature` links, transitive `api` leaks, and Android framework contamination in domain. | Only complains about "not following Clean Architecture" without naming compile-time, testing, or ABI consequences. |
| **Correct module boundaries** | 25% | Enforces a clean DAG where `:core:domain` owns repository interfaces and business rules, `:data` depends on `:core:domain`, and `:app` acts as composition root. | Putting repository implementations in `:domain`, or letting `:feature:rewards` depend directly on `:data`. |
| **Gradle dependency exposure decisions** | 15% | Uses `implementation` by default to preserve compilation avoidance; uses `api` strictly when types leak into public signatures/supertypes. | Using `api` everywhere (defeating encapsulation), or blindly copying dependencies across every `build.gradle.kts`. |
| **DI and feature communication strategy** | 15% | Connects abstractions and implementations via Hilt `@Binds` in `:data` resolved at `:app`; coordinates cross-feature navigation via `:app` or lightweight navigation contracts. | Trying to manually instantiate implementations across modules, or importing sibling `:feature:*` classes directly. |
| **Migration and build-performance strategy** | 15% | Proposes measurable, incremental refactoring steps (dependency analysis, build scans, CI boundary enforcement, strangler pattern) without a big-bang rewrite. | Suggesting "pause product work for 2 months to rewrite all 20 modules." |
| **Engineering trade-off reasoning** | 10% | Evaluates `:api`/`:impl` split and module count based on team size, compile avoidance, and cognitive overhead rather than cargo-culting competitor setups. | Dogmatic insistence on splitting every module into `:api`/`:impl` or blindly adopting 40 modules. |

---

## 2. Practical Exercise Solutions (Tasks A – D)

### Task A — Identify at Least Four Architectural Problems

1. **Feature/Domain Coupling to Concrete Data Layer (`:feature:rewards -> :data` / `:domain -> :data`):**
   Violates the Dependency Inversion Principle (DIP). Business rules and UI become coupled to Retrofit, Room, or Firebase implementations. Any edit in `:data` invalidates compilation of `:feature:rewards`.
2. **Horizontal Feature-to-Feature Dependencies (`:feature:rewards -> :feature:auth`):**
   Features cannot compile, test, or ship independently. Creates tightly coupled release trains, risks circular dependency errors, and prevents parallel Gradle execution across features.
3. **Transitive Exposure via `api` Instead of `implementation`:**
   When `:data` or shared modules expose dependencies with `api`, internal details (like OkHttp or Gson) leak into downstream compile classpaths. Even non-ABI changes or internal upgrades trigger broad cascading recompilations.
4. **Impure Domain / Shared Monolith Mixing Concerns:**
   When domain logic depends on Android SDK (`Context`, Hilt Android plugins) or lives in a single shared `:common` module, pure business logic loses fast JVM unit testability and creates a high-churn bottleneck that forces every module to rebuild on trivial changes.
5. **Composition Root Leakage:**
   When feature modules instantiate or bind data-layer classes directly instead of delegating wiring to `:app`, modules cannot be swapped with test fakes or isolated preview harnesses.

---

### Task B — Redesigned Module Structure & Ownership

```mermaid
flowchart TD
    APP[":app"]
    FREW[":feature:rewards"]
    FAUTH[":feature:auth"]
    DATA[":data"]
    DOM[":core:domain"]
    UI[":core:ui"]
    NAV[":core:navigation"]

    APP --> FREW
    APP --> FAUTH
    APP --> DATA

    FREW --> DOM
    FREW --> UI
    FREW --> NAV

    FAUTH --> DOM
    FAUTH --> UI
    FAUTH --> NAV

    DATA --> DOM
```

#### Explicit Ownership Rules:
- **Where repository interfaces belong:** Inside `:core:domain` (e.g., [RewardsRepository.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-02-architecture-modularization/modules/core/domain/src/main/kotlin/com/rewards/core/domain/repository/RewardsRepository.kt)). Being pure Kotlin interfaces, they define *what* the business needs without caring *how* it is fetched or cached.
- **Where repository implementations belong:** Inside `:data` (e.g., [RewardsRepositoryImpl.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-02-architecture-modularization/modules/data/src/main/kotlin/com/rewards/data/repository/RewardsRepositoryImpl.kt)), marked `internal` so external modules cannot bypass the abstraction.
- **Which module owns business logic:** Shared or cross-cutting business logic lives in `:core:domain` as pure Kotlin UseCases (e.g., [RedeemRewardUseCase.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-02-architecture-modularization/modules/core/domain/src/main/kotlin/com/rewards/core/domain/usecase/RedeemRewardUseCase.kt)). Feature-exclusive presentation logic lives in the feature's ViewModel.
- **How features communicate without depending on each other's implementation:**
  - **Navigation:** Features expose type-safe route objects and accept navigation lambdas (`onNavigateToCheckout: (String) -> Unit`)—see [RewardsNavigation.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-02-architecture-modularization/modules/feature/rewards/src/main/kotlin/com/rewards/feature/rewards/RewardsNavigation.kt). `:app` wires the lambdas together in [RewardsAppNavigator.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-02-architecture-modularization/modules/app/src/main/kotlin/com/rewards/app/RewardsAppNavigator.kt).
  - **Shared Data:** Features reactively observe shared domain state via `:core:domain` repositories/streams (e.g., observing current user session) rather than querying another feature module directly.
- **Where Hilt dependency bindings should live:** Inside `:data` alongside the implementation via `@Module @InstallIn(SingletonComponent::class)` with `@Binds` (e.g., [RewardsDataModule.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-02-architecture-modularization/modules/data/src/main/kotlin/com/rewards/data/di/RewardsDataModule.kt)). Because `:app` depends on both `:feature:rewards` and `:data`, Hilt generates the unified Dagger graph at `:app` compile time.

---

### Task C — Representative Gradle Declarations (`implementation` vs `api`)

Reference files created in `modules/`:
1. **`:feature:rewards`** — [modules/feature/rewards/build.gradle.kts](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-02-architecture-modularization/modules/feature/rewards/build.gradle.kts)
   - Uses `implementation(projects.core.domain)` because domain types are injected into `internal`/ViewModel constructors and not exposed as public module APIs consumed by `:app` directly.
   - Uses `api(libs.androidx.navigation.compose)` *only* because `NavGraphBuilder.rewardsScreen(...)` uses `NavGraphBuilder` in its public signature called by `:app`. (If `:feature:rewards` exposed an abstraction-free entry or `:app` depended on navigation directly, `implementation` would suffice.)
2. **`:data`** — [modules/data/build.gradle.kts](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-02-architecture-modularization/modules/data/build.gradle.kts)
   - Uses `implementation(projects.core.domain)` and `implementation(libs.retrofit)` / `implementation(libs.room.runtime)`.
   - Crucially avoids `api(...)` so Retrofit/Room/OkHttp stay strictly encapsulated inside `:data`.
3. **`:app`** — [modules/app/build.gradle.kts](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-02-architecture-modularization/modules/app/build.gradle.kts)
   - Uses `implementation` for `:feature:*`, `:data`, and `:core:*`. Nothing depends on `:app`, so `api` never makes sense here.

---

### Task D — Trade-off: Should You Split `:feature:rewards` into `:api` and `:impl`?

**Short answer:** **Not by default** for `:feature:rewards` in a standard app; **only introduce `:api`/`:impl` when a concrete consumer boundary demands it.**

#### When `:api` / `:impl` Separation IS Justified:
1. **Cross-feature public contracts or embedded widgets:** If `:feature:checkout` needs to embed a `RewardsBalanceBadge` Composable or launch a typed `RewardsNavigator` interface owned by `:feature:rewards`, splitting `:feature:rewards:api` (lightweight interface/route/models) from `:feature:rewards:impl` (heavy UI, ViewModels, Hilt bindings) lets `:feature:checkout` depend solely on `:api` without compiling `:impl` or creating cycles.
2. **Large multi-team scale (build-time optimization):** When `:impl` changes frequently, separating stable `:api` contracts preserves Gradle ABI compilation avoidance for all consumers—changing `:impl` only relinks `:app`, without recompiling sibling features.
3. **Dynamic feature delivery / plugin swap:** When multiple implementations (e.g., mock vs prod, or flavor-specific implementations) are swapped via DI at `:app` level.

#### When `:api` / `:impl` Separation IS Unnecessary Complexity:
1. **Purely leaf-node features:** If `:feature:rewards` is only wired by `:app` via navigation routes in `:core:navigation` or simple lambdas, nobody else depends on `:feature:rewards`. Splitting it doubles Gradle configuration overhead, `build.gradle.kts` boilerplate, and navigation indirection for zero build-speed gain.
2. **Small/medium teams (< 10 Android engineers):** Extra module boundaries slow down small teams moving across feature boundaries due to IDE sync overhead and boilerplate interfaces with single implementations.

---

## 3. Senior-Level Interview Assessment — Model Answers

**Scenario:** 20-module app, 8-minute full builds, shared module churn causing massive recompiles, direct feature dependencies, high regression fear.

### 1. How would you identify the most problematic module dependencies?
- **Gradle Build Scans & `--profile` / `--scan`:** Measure critical-path bottlenecks, non-cacheable tasks, and how much wall-clock time each module contributes.
- **Dependency Graph & ABI Impact Analysis:** Visualize the project graph (using Gradle `dependencies` / `module-graph-assert` / Graphviz). Identify **high-fan-in** modules (many modules depend on them) that also have **high churn** in `git log`—these are the exact culprits causing 8-minute cascading rebuilds.
- **Find `api(...)` leaks & cycles:** Inspect every `api(...)` declaration in shared modules and check if KAPT/KSP annotation processors are re-running across downstream modules unnecessarily.

### 2. How would you decide which modules deserve extraction or restructuring?
Apply the **Stability-Churn Matrix**:
- **High Churn + High Fan-In (Extract & Split immediately):** A bloated `:core:common` containing UI components, analytics events, string utils, and network models gets modified daily and invalidates 18/20 modules. Split it by change cadence and domain cohesion (e.g., `:core:designsystem`, `:core:analytics-api`, `:core:model`).
- **Feature-to-Feature Edges (Decouple):** Any `:feature:A -> :feature:B` edge gets replaced by a shared route contract or `:app` callback.
- **Low Churn + Low Fan-In (Leave alone):** Don't split stable modules just for aesthetic symmetry.

### 3. How would you reduce unnecessary Gradle recompilation?
1. **Replace `api` with `implementation`:** Prevents transitive ABI changes from propagating up the build graph.
2. **Extract pure Kotlin/JVM modules (`:core:domain`, `:core:model`):** Skipping Android Gradle Plugin (AGP), resource merging, and manifest processing makes modules compile orders of magnitude faster.
3. **Migrate KAPT → KSP:** Eliminates Java stub generation overhead (especially impactful for Hilt/Room).
4. **Enable Gradle Configuration Cache & Build Cache (local + remote CI):** Ensures untouched modules are pulled straight from cache instead of recompiled.
5. **Break up fat `:core` modules + introduce `:api`/`:impl` *only* for high-fan-in infrastructure** (e.g., `:core:analytics:api` vs `:core:analytics:impl`).

### 4. How would you enforce dependency boundaries?
Social agreements decay under deadline pressure; boundaries must be automated in CI:
- **Gradle Dependency Rules / Plugins:** Use plugins like `com.jraska.module.graph.assertion` or a custom Gradle `VerificationTask` asserting:
  - `:feature:*` cannot depend on `:feature:*` or `:data`.
  - `:core:domain` cannot depend on Android libraries or `:data`.
- **Kotlin `internal` visibility:** Mark repository implementations, Retrofit APIs, and DAOs `internal` to `:data` so even if `:app` depends on `:data`, `:app` code cannot accidentally reference `RewardsRepositoryImpl` directly.
- **CODEOWNERS:** Require architecture/core-platform approval on edits to `:core:*` public contracts and `settings.gradle.kts`.

### 5. How would you migrate without introducing a large regression risk?
- **No big-bang freeze:** Keep shipping product features while refactoring incrementally via the **Strangler Fig** pattern.
- **Step 1 (Safe Contract Extraction):** Create interfaces in `:core:domain` mirroring existing classes without deleting old implementations; bind via Hilt `@Binds`.
- **Step 2 (Feature-by-Feature Decoupling):** Decouple one feature edge per sprint, backed by existing UI/screenshot/unit tests and feature flags if navigation paths change.
- **Step 3 (Lock the Door First):** Put CI rules on *new* dependencies ("ratcheting") so developers cannot add new violations while existing ones are burned down.

### 6. What measurable indicators would demonstrate success?
1. **Incremental & Full Build Times:** P50/P90 local incremental compile time after touching a shared/data file drops (e.g., from 3–5 min → < 45 sec); clean CI builds drop from 8 min → ≤ 4.5 min.
2. **Gradle Build Cache Hit Rate:** Percentage of cacheable tasks hitting cache in CI increases (e.g., > 75% on feature PRs).
3. **Blast Radius (Modules Rebuilt per PR):** Average number of modules recompiled per feature PR drops from ~15/20 to ≤ 3/20.
4. **Dependency Violation Count:** Forbidden `:feature -> :feature` and `:feature -> :data` edges burned down to 0.
5. **Test Execution Speed:** Pure JVM domain unit tests run in < 10 seconds without Robolectric/emulator startup.

---

### Additional Challenge: Management asks you to split the app into 40 modules immediately because a competitor uses 40 modules. How would you respond?

> *"Module count is a symptom of team structure, feature surface area, and build-graph bottlenecks—not an engineering KPI. Splitting a 20-module app into 40 modules right now without fixing our underlying dependency boundaries (`:feature -> :feature`, `api` leaks, and shared-module churn) will actually make builds **slower** due to increased Gradle configuration/sync overhead and extra boilerplate, while increasing developer friction.*
>
> *Instead, let's invest the next 6–8 weeks in fixing dependency direction, replacing `api` with `implementation`, breaking horizontal feature links, and splitting only the high-churn shared modules proven by Gradle Build Scans to cause our 8-minute builds. We can measure progress directly through P90 build time and blast radius per PR. Once the graph is clean, if a new team or business vertical genuinely needs its own module boundary, we can add modules deliberately based on real ownership and build data rather than targeting an arbitrary number."*
