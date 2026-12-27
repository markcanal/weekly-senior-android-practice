# Weekly Senior Android Developer Practice

A structured, 12-week engineering practice repository focused on the architectural, concurrency, testing, performance, and design skills expected of Senior Android Engineers. Rather than building isolated toy demos, each session tackles a realistic production problem with explicit trade-offs, deterministic tests, and senior-level code review criteria.

> **Progress Snapshot:** **7 / 12** sessions documented (**58.3%** material coverage) • **0 / 12** independently assessed/passed.  
> See [docs/ROADMAP.md](docs/ROADMAP.md) and [docs/PROGRESS.md](docs/PROGRESS.md) for full tracking.

## Quick Links

- [12-Week Roadmap](docs/ROADMAP.md)
- [Learning & Assessment Progress](docs/PROGRESS.md)
- [Senior Assessment Rubric](docs/ASSESSMENT_RUBRIC.md)
- [Contributing & Session Conventions](CONTRIBUTING.md)

## Why This Repository Exists

Moving from intermediate to senior Android development is less about memorizing APIs and more about **system boundaries, testability, state ownership, performance evidence, and architectural clarity**. Every session includes:

1. **Reference Implementation & Tests** — Production-style Kotlin, Compose, Hilt, testing, and benchmark examples.
2. **Architecture & Strategy Docs** — Written rationale, boundary rules, and trade-off analyses under `docs/`.
3. **Senior Reviewer Guide & Interview Solutions** — Code review checklists, common pitfalls, and rubric-aligned answers in `docs/reviewer-and-solutions.md`.
4. **Original Session Brief** — Preserved problem statement and scoring criteria in `docs/session-brief.md` (Sessions 01–04, 06–07).

---

## Sessions (Weeks 01–12)

| Session | Topic | Focus Area | Deliverables & Code | Learning | Assessment |
| :---: | :--- | :--- | :--- | :---: | :---: |
| **01** | [Testing Coroutine-Driven ViewModels](session-01-testing-coroutines/README.md) | `StateFlow`, `viewModelScope`, `StandardTestDispatcher`, fakes | [Strategy Doc](session-01-testing-coroutines/docs/architecture/coroutine-testing-strategy.md)<br>[Reviewer Guide](session-01-testing-coroutines/docs/reviewer-and-solutions.md)<br>[Tests & Fakes](session-01-testing-coroutines/src/test/presentation) | Material available | Not assessed |
| **02** | [Architecture and Modularization](session-02-architecture-modularization/README.md) | Module boundaries, API vs Impl, build times, dependency inversion | [ADR](session-02-architecture-modularization/docs/ADR-Android-Modularization.md)<br>[Reviewer Guide](session-02-architecture-modularization/docs/reviewer-and-solutions.md)<br>[Module Samples](session-02-architecture-modularization/modules) | Material available | Not assessed |
| **03** | [Advanced Kotlin: Type-Safe Domain Modeling](session-03-type-safe-domain-modeling/README.md) | Sealed hierarchies, covariance (`out T`), `@JvmInline`, error boundaries | [Design Doc](session-03-type-safe-domain-modeling/docs/architecture/auth-domain-api.md)<br>[Reviewer Guide](session-03-type-safe-domain-modeling/docs/reviewer-and-solutions.md)<br>[Domain Code](session-03-type-safe-domain-modeling/core/domain/auth) | Material available | Not assessed |
| **04** | [Jetpack Compose State Ownership](session-04-compose-state-ownership/README.md) | State hoisting, UDF, recomposition stability, `flatMapLatest`, restoration | [Design Doc](session-04-compose-state-ownership/docs/architecture/compose-state-management.md)<br>[Reviewer Guide](session-04-compose-state-ownership/docs/reviewer-and-solutions.md)<br>[Product Search](session-04-compose-state-ownership/feature/product-search) | Material available | Not assessed |
| **05** | [Dependency Injection with Hilt](session-05-hilt-dependency-injection/README.md) | Component scopes, lifecycle ownership, `@Binds` vs `@Provides`, qualifiers | [DI Review](session-05-hilt-dependency-injection/docs/architecture/dependency-injection-review.md)<br>[Reviewer Guide](session-05-hilt-dependency-injection/docs/reviewer-and-solutions.md)<br>[Modular Hilt Graph](session-05-hilt-dependency-injection/app) | Material available | Not assessed |
| **06** | [Advanced Android Testing](session-06-advanced-testing/README.md) | Test pyramid, Room contracts, offline sync integration, architecture checks | [Testing Strategy](session-06-advanced-testing/docs/testing/inventory-testing-strategy.md)<br>[Architecture](session-06-advanced-testing/docs/architecture/inventory-testing-architecture.md)<br>[Reviewer Guide](session-06-advanced-testing/docs/reviewer-and-solutions.md)<br>[Gradle & Room Build](session-06-advanced-testing/settings.gradle.kts) | Material available | Not assessed |
| **07** | [Android Performance Engineering](session-07-performance-engineering/README.md) | Profiling, startup TTID/TTFD, memory leaks, Compose rendering, benchmarks | [Performance Audit](session-07-performance-engineering/docs/performance/android-performance-audit.md)<br>[Reviewer Guide](session-07-performance-engineering/docs/reviewer-and-solutions.md)<br>[Refactors & Benchmark](session-07-performance-engineering/benchmark/src/androidTest/InventoryBenchmark.kt) | Material available | Not assessed |
| **08–12** | [Upcoming Sessions](docs/ROADMAP.md) | System design, advanced concurrency, reliability, leadership, mock capstone | See [docs/ROADMAP.md](docs/ROADMAP.md) | Not started | Not assessed |

---

## Repository Structure

```text
weekly-senior-android-practice/
├── .github/workflows/validation.yml
├── docs/
│   ├── ROADMAP.md
│   ├── PROGRESS.md
│   └── ASSESSMENT_RUBRIC.md
├── session-01-testing-coroutines/
├── session-02-architecture-modularization/
├── session-03-type-safe-domain-modeling/
├── session-04-compose-state-ownership/
├── session-05-hilt-dependency-injection/
├── session-06-advanced-testing/
├── session-07-performance-engineering/
├── CONTRIBUTING.md
└── README.md
```

## Build & Verification Note

Sessions 01–07 currently contain standalone Kotlin reference files and documentation (no root `settings.gradle.kts` / Gradle wrapper yet). Static review findings and CI validation status are tracked honestly in [docs/PROGRESS.md](docs/PROGRESS.md). Executable Gradle compilation and automated test execution are planned as the next P1 milestone.
