# Senior Android Developer Practice — Session 2 of 12

**Architecture and Modularization**  
*(Advanced) (Architecture) Session 2 / 12*

> **Objective:** Identify module dependency violations, design clean multi-module boundaries with proper Gradle configuration (`api` vs `implementation`), and plan incremental migrations that improve build performance without big-bang regressions.

---

## Status

| Dimension | Status |
| :--- | :--- |
| Learning Status | Material available |
| Assessment Status | Not assessed |
| Build / Test Verification | Static review completed (illustrative `build.gradle.kts` snippets only) |

---

## Deliverables & Structure

- **Session Brief (Original Prompt):** [session-brief.md](docs/session-brief.md)
- **Architecture Decision Record (Primary Deliverable):** [ADR-Android-Modularization.md](docs/ADR-Android-Modularization.md)
- **Senior Reviewer Guide & Assessment Solutions:** [reviewer-and-solutions.md](docs/reviewer-and-solutions.md)
- **Illustrative Module Samples:**
  - `:core:domain` — [build.gradle.kts](modules/core/domain/build.gradle.kts), [Reward.kt](modules/core/domain/src/main/kotlin/com/rewards/core/domain/model/Reward.kt), [RewardsRepository.kt](modules/core/domain/src/main/kotlin/com/rewards/core/domain/repository/RewardsRepository.kt), [RedeemRewardUseCase.kt](modules/core/domain/src/main/kotlin/com/rewards/core/domain/usecase/RedeemRewardUseCase.kt)
  - `:data` — [build.gradle.kts](modules/data/build.gradle.kts), [RewardsRepositoryImpl.kt](modules/data/src/main/kotlin/com/rewards/data/repository/RewardsRepositoryImpl.kt), [RewardsDataModule.kt](modules/data/src/main/kotlin/com/rewards/data/di/RewardsDataModule.kt)
  - `:feature:rewards` — [build.gradle.kts](modules/feature/rewards/build.gradle.kts), [RewardsNavigation.kt](modules/feature/rewards/src/main/kotlin/com/rewards/feature/rewards/RewardsNavigation.kt), [RewardsViewModel.kt](modules/feature/rewards/src/main/kotlin/com/rewards/feature/rewards/RewardsViewModel.kt)
  - `:app` — [build.gradle.kts](modules/app/build.gradle.kts), [RewardsAppNavigator.kt](modules/app/src/main/kotlin/com/rewards/app/RewardsAppNavigator.kt)

## What You Should Be Able to Defend

1. Why `:core:domain` stays pure Kotlin JVM and owns repository interfaces and business logic.
2. How `:feature` modules communicate through contracts/navigation without depending on each other's implementations.
3. When `api` vs `implementation` changes Gradle ABI recompilation blast radius.
4. When `:feature:rewards:api` / `:impl` separation pays off vs adding unnecessary overhead.
5. How to respond when leadership requests an arbitrary target module count.

## Key References

- [Android Developers — Modularization](https://developer.android.com/topic/modularization)
- [Android Developers — Guide to app architecture](https://developer.android.com/topic/architecture)
- [Gradle — Best practices](https://docs.gradle.org/current/userguide/best_practices_general.html)
- [Gradle — Java Library Plugin (`api` vs `implementation`)](https://docs.gradle.org/current/userguide/java_library_plugin.html)
