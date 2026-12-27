# Senior Android Developer Practice — Session 7 of 12

**Android Performance Engineering: Profiling, Memory, Startup, and Rendering**  
*(Advanced) (Performance Engineering) Session 7 / 12*

> **Objective:** Diagnose Android performance problems systematically, identify root causes with profiling tools, and implement optimizations backed by measurable before-and-after evidence rather than intuition.

---

## Status

| Dimension | Status |
| :--- | :--- |
| Learning Status | Material available |
| Assessment Status | Not assessed |
| Build / Test Verification | Static review only (root Gradle wrapper not yet configured) |

---

## Deliverables & Structure

- **Session Brief (Original Prompt):** [session-brief.md](docs/session-brief.md)
- **Performance Investigation Report (Primary Deliverable):** [android-performance-audit.md](docs/performance/android-performance-audit.md)
- **Senior Reviewer Guide & Interview Solutions:** [reviewer-and-solutions.md](docs/reviewer-and-solutions.md)
- **Reference Implementation & Benchmark Sample:**
  - `app/startup/` — [StartupInitializer.kt](app/startup/StartupInitializer.kt)
  - `core/analytics/` — [LifecycleSafeAnalyticsTracker.kt](core/analytics/LifecycleSafeAnalyticsTracker.kt)
  - `feature/inventory/` — [OptimizedInventoryScreen.kt](feature/inventory/OptimizedInventoryScreen.kt)
  - `benchmark/src/androidTest/` — [InventoryBenchmark.kt](benchmark/src/androidTest/InventoryBenchmark.kt)

## What You Should Be Able to Defend

1. Why measurement comes before optimization: baseline → bottleneck → single change → re-measure.
2. Which initialization tasks truly belong before the first frame vs lazy or deferred off the main thread.
3. How to separate a true memory leak (145 MB → 310 MB retained `Activity`/graph) from legitimate bounded caching using heap dumps and dominator trees.
4. Why calling `expensiveImageTransformation()` inside `LazyColumn` destroys the 16.67 ms / 8.33 ms frame budget, and how to fix it cleanly.
5. How to define repeatable Macrobenchmark + Play Vitals acceptance criteria and prevent regressions across releases.
6. How to evaluate speculative micro-optimizations (e.g., replacing Kotlin data classes with primitive arrays) with evidence and maintainability trade-offs.

## Key References

- [Android Developers — App startup time](https://developer.android.com/topic/performance/vitals/launch-time)
- [Android Developers — Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview)
- [Android Developers — Memory profiling](https://developer.android.com/studio/profile/memory-profiler)
- [Android Developers — Rendering performance](https://developer.android.com/topic/performance/rendering)
- [Android Developers — Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/overview)
- [Perfetto — System tracing](https://perfetto.dev/docs/)
