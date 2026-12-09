# Weekly Senior Android Developer Practice

A structured, weekly engineering practice repository focused on the architectural, concurrency, and design skills expected of Senior Android Engineers. Rather than building isolated toy demos, each session tackles a realistic production problem with explicit trade-offs, deterministic tests, and senior-level code review criteria.

## Why This Repository Exists

Moving from intermediate to senior Android development is less about memorizing APIs and more about **system boundaries, testability, state ownership, and architectural clarity**. This repository serves as both a hands-on engineering lab and a reference portfolio for:

- Designing **deterministic, fast unit tests** for coroutine-driven presentation logic
- Enforcing **clean module boundaries** and dependency inversion in multi-module Gradle builds
- Modeling **illegal states as unrepresentable** using Kotlin's type system and anti-corruption layers
- Managing **unidirectional data flow (UDF)** and recomposition stability in Jetpack Compose
- Structuring **compile-time dependency injection** with Hilt without coupling unit tests to DI frameworks

## How Each Session Is Structured

Every session is organized around three core artifacts:

1. **Reference Implementation & Tests** — Production-style Kotlin, Compose, and Hilt code paired with deterministic unit tests and controlled test fakes.
2. **Architecture Decision Records (ADRs)** — Written rationale, boundary rules, and trade-off analyses under `docs/architecture/` (or `docs/`).
3. **Senior Reviewer Guide & Rubrics** — Code review checklists, common pitfalls, and assessment solutions in `docs/reviewer-and-solutions.md`.

## Tech Stack & Core Concepts

- **Language & Async:** Kotlin, Coroutines, `Flow` / `StateFlow`, `kotlinx-coroutines-test`
- **UI:** Jetpack Compose, lifecycle-aware state collection, state hoisting
- **Architecture & DI:** Multi-module Gradle (`:core`, `:data`, `:feature`, `:app`), Hilt (`@Binds`, `@Provides`, qualifiers, component scopes)
- **Testing:** JUnit, `StandardTestDispatcher`, `MainDispatcherRule`, fake-based testing

---

## Table of Contents

| Session | Topic | Focus Area | Deliverables & Code |
| :---: | :--- | :--- | :--- |
| **01** | [Testing Coroutine-Driven ViewModels](session-01-testing-coroutines/README.md) | Unit testing StateFlow, `viewModelScope`, deterministic scheduling, and TestDispatchers | [Architecture ADR](session-01-testing-coroutines/docs/architecture/coroutine-testing-strategy.md)<br>[Reviewer Guide](session-01-testing-coroutines/docs/reviewer-and-solutions.md)<br>[Test Suite & Fakes](session-01-testing-coroutines/src/test/presentation) |
| **02** | [Architecture and Modularization](session-02-architecture-modularization/README.md) | Module boundaries, API vs Impl separation, build times, dependency inversion | [Architecture ADR](session-02-architecture-modularization/docs/ADR-Android-Modularization.md)<br>[Reviewer Guide](session-02-architecture-modularization/docs/reviewer-and-solutions.md)<br>[Module Samples](session-02-architecture-modularization/modules) |
| **03** | [Advanced Kotlin: Type-Safe Domain Modeling](session-03-type-safe-domain-modeling/README.md) | Sealed hierarchies, covariance (`out T`), value classes (`@JvmInline`), error boundaries | [Architecture ADR](session-03-type-safe-domain-modeling/docs/architecture/auth-domain-api.md)<br>[Reviewer Guide](session-03-type-safe-domain-modeling/docs/reviewer-and-solutions.md)<br>[Domain Code](session-03-type-safe-domain-modeling/core/domain/auth) |
| **04** | [Jetpack Compose State Ownership](session-04-compose-state-ownership/README.md) | State hoisting, UDF, recomposition stability, lifecycle collection, search pipelines | [Architecture ADR](session-04-compose-state-ownership/docs/architecture/compose-state-management.md)<br>[Reviewer Guide](session-04-compose-state-ownership/docs/reviewer-and-solutions.md)<br>[Product Search Feature](session-04-compose-state-ownership/feature/product-search) |
| **05** | [Dependency Injection with Hilt](session-05-hilt-dependency-injection/README.md) | Component scopes, lifecycle ownership, `@Binds` vs `@Provides`, qualifiers, Hilt-free tests | [Architecture Review](session-05-hilt-dependency-injection/docs/architecture/dependency-injection-review.md)<br>[Reviewer Guide](session-05-hilt-dependency-injection/docs/reviewer-and-solutions.md)<br>[Modular Hilt Graph](session-05-hilt-dependency-injection/app) |

---

## Session 1 Deliverables Summary

- **Production ViewModel:** [AuthViewModel.kt](session-01-testing-coroutines/src/main/presentation/AuthViewModel.kt)
- **UI State & Dependencies:** [AuthUiState.kt](session-01-testing-coroutines/src/main/presentation/AuthUiState.kt), [AuthDependencies.kt](session-01-testing-coroutines/src/main/presentation/dependencies/AuthDependencies.kt)
- **Deterministic Test Suite (Scenarios A–D):** [AuthViewModelTest.kt](session-01-testing-coroutines/src/test/presentation/AuthViewModelTest.kt)
- **Main Dispatcher Rule:** [MainDispatcherRule.kt](session-01-testing-coroutines/src/test/presentation/MainDispatcherRule.kt)
- **Controlled Test Fakes:** [AuthFakes.kt](session-01-testing-coroutines/src/test/presentation/fakes/AuthFakes.kt)
- **Architecture Strategy Doc:** [coroutine-testing-strategy.md](session-01-testing-coroutines/docs/architecture/coroutine-testing-strategy.md)
- **Senior Reviewer Guide & Assessment Answers:** [reviewer-and-solutions.md](session-01-testing-coroutines/docs/reviewer-and-solutions.md)

---

## Session 2 Deliverables Summary

- **Architecture Decision Record:** [ADR-Android-Modularization.md](session-02-architecture-modularization/docs/ADR-Android-Modularization.md)
- **Senior Reviewer Guide & Interview Assessment:** [reviewer-and-solutions.md](session-02-architecture-modularization/docs/reviewer-and-solutions.md)
- **Gradle & Module Samples:**
  - `:core:domain` — [build.gradle.kts](session-02-architecture-modularization/modules/core/domain/build.gradle.kts), [RewardsRepository.kt](session-02-architecture-modularization/modules/core/domain/src/main/kotlin/com/rewards/core/domain/repository/RewardsRepository.kt), [RedeemRewardUseCase.kt](session-02-architecture-modularization/modules/core/domain/src/main/kotlin/com/rewards/core/domain/usecase/RedeemRewardUseCase.kt)
  - `:data` — [build.gradle.kts](session-02-architecture-modularization/modules/data/build.gradle.kts), [RewardsRepositoryImpl.kt](session-02-architecture-modularization/modules/data/src/main/kotlin/com/rewards/data/repository/RewardsRepositoryImpl.kt), [RewardsDataModule.kt](session-02-architecture-modularization/modules/data/src/main/kotlin/com/rewards/data/di/RewardsDataModule.kt)
  - `:feature:rewards` — [build.gradle.kts](session-02-architecture-modularization/modules/feature/rewards/build.gradle.kts), [RewardsNavigation.kt](session-02-architecture-modularization/modules/feature/rewards/src/main/kotlin/com/rewards/feature/rewards/RewardsNavigation.kt), [RewardsViewModel.kt](session-02-architecture-modularization/modules/feature/rewards/src/main/kotlin/com/rewards/feature/rewards/RewardsViewModel.kt)
  - `:app` — [build.gradle.kts](session-02-architecture-modularization/modules/app/build.gradle.kts), [RewardsAppNavigator.kt](session-02-architecture-modularization/modules/app/src/main/kotlin/com/rewards/app/RewardsAppNavigator.kt)

---

## Session 3 Deliverables Summary

- **Domain Models & Invariants:** [UserId.kt](session-03-type-safe-domain-modeling/core/domain/auth/model/UserId.kt), [EmailAddress.kt](session-03-type-safe-domain-modeling/core/domain/auth/model/EmailAddress.kt), [User.kt](session-03-type-safe-domain-modeling/core/domain/auth/model/User.kt)
- **Results & Errors:** [DomainResult.kt](session-03-type-safe-domain-modeling/core/domain/auth/result/DomainResult.kt), [DomainError.kt](session-03-type-safe-domain-modeling/core/domain/auth/result/DomainError.kt), [SignInResult.kt](session-03-type-safe-domain-modeling/core/domain/auth/result/SignInResult.kt)
- **Repository Interface:** [AuthRepository.kt](session-03-type-safe-domain-modeling/core/domain/auth/repository/AuthRepository.kt)
- **Data Layer Anti-Corruption Layer:** [FirebaseAuthRepositoryImpl.kt](session-03-type-safe-domain-modeling/core/data/auth/FirebaseAuthRepositoryImpl.kt)
- **Exhaustive Consumer:** [SignInConsumer.kt](session-03-type-safe-domain-modeling/core/domain/auth/consumer/SignInConsumer.kt)
- **Unit Tests:** [AuthDomainTest.kt](session-03-type-safe-domain-modeling/test/core/domain/auth/AuthDomainTest.kt)
- **Senior Reviewer Guide & Assessment:** [reviewer-and-solutions.md](session-03-type-safe-domain-modeling/docs/reviewer-and-solutions.md)

---

## Session 4 Deliverables Summary

- **Architecture Decision Record:** [compose-state-management.md](session-04-compose-state-ownership/docs/architecture/compose-state-management.md)
- **Senior Reviewer Guide & Interview Assessment:** [reviewer-and-solutions.md](session-04-compose-state-ownership/docs/reviewer-and-solutions.md)
- **Domain Contracts:** [Product.kt](session-04-compose-state-ownership/feature/product-search/domain/Product.kt), [SearchProductsUseCase.kt](session-04-compose-state-ownership/feature/product-search/domain/SearchProductsUseCase.kt)
- **Presentation State & ViewModel:** [ProductSearchUiState.kt](session-04-compose-state-ownership/feature/product-search/presentation/ProductSearchUiState.kt), [ProductSearchViewModel.kt](session-04-compose-state-ownership/feature/product-search/presentation/ProductSearchViewModel.kt)
- **Compose UI & Hoisted Components:** [ProductSearchRoute.kt](session-04-compose-state-ownership/feature/product-search/presentation/ProductSearchRoute.kt), [ProductSearchScreen.kt](session-04-compose-state-ownership/feature/product-search/presentation/ProductSearchScreen.kt), [ProductSearchField.kt](session-04-compose-state-ownership/feature/product-search/presentation/components/ProductSearchField.kt), [ProductList.kt](session-04-compose-state-ownership/feature/product-search/presentation/components/ProductList.kt), [ProductSearchContent.kt](session-04-compose-state-ownership/feature/product-search/presentation/components/ProductSearchContent.kt)
- **Rapid Input Concurrency Tests:** [ProductSearchViewModelTest.kt](session-04-compose-state-ownership/feature/product-search/test/ProductSearchViewModelTest.kt)

---

## Session 5 Deliverables Summary

- **Architecture Review:** [dependency-injection-review.md](session-05-hilt-dependency-injection/docs/architecture/dependency-injection-review.md)
- **Senior Reviewer Guide & Interview Assessment:** [reviewer-and-solutions.md](session-05-hilt-dependency-injection/docs/reviewer-and-solutions.md)
- **Core Contracts (`:core:domain`):** [DomainModels.kt](session-05-hilt-dependency-injection/core/domain/src/main/kotlin/com/practice/core/domain/model/DomainModels.kt), [AuthRepository.kt](session-05-hilt-dependency-injection/core/domain/src/main/kotlin/com/practice/core/domain/repository/AuthRepository.kt), [ProductRepository.kt](session-05-hilt-dependency-injection/core/domain/src/main/kotlin/com/practice/core/domain/repository/ProductRepository.kt), [ExternalAuthLauncher.kt](session-05-hilt-dependency-injection/core/domain/src/main/kotlin/com/practice/core/domain/auth/ExternalAuthLauncher.kt)
- **Network Infrastructure (`:core:network`):** [NetworkQualifiers.kt](session-05-hilt-dependency-injection/core/network/src/main/kotlin/com/practice/core/network/di/NetworkQualifiers.kt), [NetworkModule.kt](session-05-hilt-dependency-injection/core/network/src/main/kotlin/com/practice/core/network/di/NetworkModule.kt), [AuthInterceptor.kt](session-05-hilt-dependency-injection/core/network/src/main/kotlin/com/practice/core/network/AuthInterceptor.kt), [NetworkApis.kt](session-05-hilt-dependency-injection/core/network/src/main/kotlin/com/practice/core/network/api/NetworkApis.kt)
- **Data Implementations & `@Binds` Modules:** [AuthRepositoryImpl.kt](session-05-hilt-dependency-injection/data/auth/src/main/kotlin/com/practice/data/auth/AuthRepositoryImpl.kt), [AuthDataModule.kt](session-05-hilt-dependency-injection/data/auth/src/main/kotlin/com/practice/data/auth/di/AuthDataModule.kt), [ProductRepositoryImpl.kt](session-05-hilt-dependency-injection/data/product/src/main/kotlin/com/practice/data/product/ProductRepositoryImpl.kt), [ProductDataModule.kt](session-05-hilt-dependency-injection/data/product/src/main/kotlin/com/practice/data/product/di/ProductDataModule.kt)
- **Feature ViewModels & Hilt-Free Unit Tests:** [AuthViewModel.kt](session-05-hilt-dependency-injection/feature/auth/src/main/kotlin/com/practice/feature/auth/AuthViewModel.kt), [ProductViewModel.kt](session-05-hilt-dependency-injection/feature/product/src/main/kotlin/com/practice/feature/product/ProductViewModel.kt), [ProductViewModelTest.kt](session-05-hilt-dependency-injection/feature/product/src/test/kotlin/com/practice/feature/product/ProductViewModelTest.kt)
- **App Composition Root (`:app`):** [PracticeApplication.kt](session-05-hilt-dependency-injection/app/src/main/kotlin/com/practice/app/PracticeApplication.kt), [MainActivity.kt](session-05-hilt-dependency-injection/app/src/main/kotlin/com/practice/app/MainActivity.kt), [ActivityExternalAuthLauncher.kt](session-05-hilt-dependency-injection/app/src/main/kotlin/com/practice/app/auth/ActivityExternalAuthLauncher.kt)
