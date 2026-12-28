# Learning & Assessment Progress

This file is the source of truth for progress across the 12-week program.  
**Learning status** and **Assessment status** are tracked independently so that publishing reference material is never confused with demonstrated technical competency.

## Status Definitions

| Learning Status | Assessment Status |
| :--- | :--- |
| `Not started` | `Not assessed` |
| `Material available` | `Solution submitted` |
| `Studying` | `Under review` |
| `Practice completed` | `Passed` |
| `Reviewed` | `Requires improvement` |

## Session Tracker

| Session | Topic | Learning Status | Assessment Status | Verification Status | Notes |
| :---: | :--- | :---: | :---: | :---: | :--- |
| 01 | Testing Coroutine-Driven ViewModels | Material available | Not assessed | Static review completed | Minor KDoc & scheduler explicitness notes in audit |
| 02 | Architecture and Modularization | Material available | Not assessed | Static review completed | Illustrative `build.gradle.kts` snippets (not yet standalone build) |
| 03 | Advanced Kotlin: Type-Safe Domain Modeling | Material available | Not assessed | Static review completed | Audit flagged `catch (e: Throwable)` swallowing `CancellationException` in sample ACL |
| 04 | Jetpack Compose State Ownership | Material available | Not assessed | Static review completed | Strong UDF + `SavedStateHandle` + `flatMapLatest` test coverage |
| 05 | Dependency Injection with Hilt | Material available | Not assessed | Static review completed | Minor audit items: unused import, ignored `AuthViewModel` failure branch, `OkHttpClient` pool sharing |
| 06 | Advanced Android Testing | Material available | Not assessed | Gradle `check` + `verifyArchitectureBoundaries` + `compileDebugAndroidTestKotlin` passed (89 distinct / 168 executions) | PR #1 review fixes P1-012–019 & P2-008–010 complete; Room v1→v2 schemas; `ON DELETE CASCADE` replace fix; instrumented `androidTest` compiled only (no device) |
| 07 | Android Performance Engineering | Material available | Not assessed | Static review only | Added from delivered brief with audit report, startup/leak/Compose refactors, and Macrobenchmark sample |
| 08 | Android System Design | Not started | Not assessed | Pending | Upcoming |
| 09 | Advanced Coroutines and Flow | Not started | Not assessed | Pending | Upcoming |
| 10 | Production Reliability | Not started | Not assessed | Pending | Upcoming |
| 11 | Engineering Leadership | Not started | Not assessed | Pending | Upcoming |
| 12 | Senior Android Mock Technical Assessment | Not started | Not assessed | Pending | Capstone assessment |

## Summary Metrics

- **Repository documentation coverage:** 7 / 12 sessions (**58.3%**)
- **Assessed / passed sessions:** 0 / 12 sessions (**0.0%**)
- **Executable Gradle CI verification:** Pending (tracked as P1)
