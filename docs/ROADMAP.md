# 12-Week Senior Android Developer Practice Roadmap

This roadmap tracks the full 12-week engineering progression from deterministic unit testing through system design, reliability, and senior technical leadership.

> **Important:** Having reference material in this repository does **not** count as passing the corresponding assessment. Competency is tracked separately in [PROGRESS.md](PROGRESS.md).

## Program Overview

| Week | Session | Topic | Difficulty | Primary Focus | Repository Status |
| :---: | :---: | :--- | :---: | :--- | :---: |
| 01 | `session-01-testing-coroutines` | Testing Coroutine-Driven ViewModels | Intermediate → Senior | `StateFlow`, `viewModelScope`, `StandardTestDispatcher`, fakes | Documented |
| 02 | `session-02-architecture-modularization` | Architecture and Modularization | Advanced | Module boundaries, API vs Impl, build times, dependency inversion | Documented |
| 03 | `session-03-type-safe-domain-modeling` | Advanced Kotlin: Type-Safe Domain Modeling | Advanced | Sealed hierarchies, covariance (`out T`), `@JvmInline`, error boundaries | Documented |
| 04 | `session-04-compose-state-ownership` | Jetpack Compose State Ownership | Advanced | State hoisting, UDF, recomposition stability, lifecycle collection | Documented |
| 05 | `session-05-hilt-dependency-injection` | Dependency Injection with Hilt | Advanced | Component scopes, lifecycle ownership, `@Binds` vs `@Provides`, qualifiers | Documented |
| 06 | `session-06-advanced-testing` | Advanced Android Testing | Advanced | Test pyramid, Room persistence, repository contracts, offline sync integration, architecture checks | Implemented (isolated Gradle build) |
| 07 | `session-07-performance-engineering` | Android Performance Engineering | Advanced | Profiling, memory leaks, startup optimization, rendering, DB performance | Documented |
| 08 | `session-08-android-system-design` | Android System Design | Advanced | Offline-first architecture, synchronization, conflict resolution | Upcoming |
| 09 | `session-09-advanced-concurrency` | Advanced Coroutines and Flow | Advanced | Structured concurrency, race conditions, backpressure | Upcoming |
| 10 | `session-10-production-reliability` | Production Reliability | Senior | Security, observability, error recovery, release engineering | Upcoming |
| 11 | `session-11-engineering-leadership` | Engineering Leadership | Senior | Code review, technical debt, architectural migration, trade-off decisions | Upcoming |
| 12 | `session-12-final-assessment` | Final Capstone Mock Technical Assessment | Senior | Comprehensive end-to-end assessment integrating Weeks 01–11 | Upcoming |

## Design Principles

1. **Progressive depth:** Start at single-component determinism (Week 01), expand to module and contract boundaries (Weeks 02–06), then system-wide behavior, scale, reliability, and leadership (Weeks 07–12).
2. **Production trade-offs over toy demos:** Every session includes an ADR / design document explaining *why* a choice was made and what it costs.
3. **Executable truth:** Sessions 01–07 currently contain standalone Kotlin reference files; converting key modules into a validated Gradle build is tracked as a P1 repository improvement.
4. **Capstone synthesis:** Week 12 is a timed mock technical assessment, not another tutorial.
