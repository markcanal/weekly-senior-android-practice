# Session 7 — Senior Reviewer Guide & Assessment Solutions

This guide accompanies [android-performance-audit.md](performance/android-performance-audit.md) and answers the 30-day Performance Owner interview scenario plus common review pitfalls.

---

## 1. Interview Assessment Answers (First 30 Days as Performance Owner)

### Q1. How would you establish a trustworthy performance baseline?
- **Days 1–7:** Define 3–5 critical user journeys (CUJs): cold start to dashboard, open inventory, scroll 2,000 items, search, and navigate back.
- Measure on **non-debuggable, R8-minified release builds** with real representative hardware (at least one mid-tier / low-end device, not just a flagship dev phone).
- Combine **lab metrics** (Macrobenchmark + Perfetto, repeatable, low noise) with **field metrics** (Play Vitals TTID/TTFD, slow/frozen frames, ANR rate, crash-free sessions across real OEM/Android version distributions).

### Q2. How would you prioritize startup, memory, rendering, and network issues?
- Rank by **severity × frequency × revenue/retention impact**:
  1. ANRs & OOM crashes (user-blocking, Play Vitals ranking penalties)
  2. Memory leaks causing compounding slowdown/OOMs
  3. Cold startup regressions on top entry points
  4. Scroll jank on high-traffic lists
  5. Redundant network/background battery drain
- Prefer fixes that deliver measurable improvement with small blast radius first to build credibility and momentum.

### Q3. How would you investigate an ANR?
- Pull **deobfuscated ANR traces** from Play Console / Crashlytics (or `ApplicationExitInfo` on API 30+).
- Inspect the **main thread stack trace** *and* **all held/blocked locks** (classic deadlock/lock contention where Main waits on an IO thread holding a monitor).
- Separate causes: synchronous disk/DB/SharedPreferences on Main, slow Binder IPC, broadcast/service timeouts, heavy `Application.onCreate`, or CPU starvation.
- Reproduce with Perfetto tracing to verify thread states (`Running` vs `Sleeping` vs `Uninterruptible Sleep` / IO wait) before fixing.

### Q4. How would you identify and fix memory leaks?
- Run LeakCanary in debug/dogfood builds and triage by **retained size × occurrence count**.
- Validate suspected leaks with paired heap dumps on a release-like build; trace the shortest strong reference path to a GC root.
- Fix lifecycle ownership at the source (never wrap a leak in `WeakReference` as a band-aid — unregister callbacks, use `Application` context instead of `Activity` context, cancel scopes in lifecycle teardown, bound caches).

### Q5. How would you measure Compose rendering performance?
- Enable **Compose Compiler metrics/reports** to spot unexpected unstable classes/lambdas on *hot* screens (diagnostic input, not a mandate to annotate everything `@Immutable`).
- Run **Macrobenchmark `FrameTimingMetric`** against release builds with Baseline Profiles applied.
- Inspect **Perfetto traces** and **Layout Inspector** recomposition counts *during the exact sluggish scroll/interaction* to distinguish expensive composition from expensive layout/draw/image decoding.

### Q6. How would you introduce performance benchmarks into CI?
- Keep noisy emulator benchmarks **off blocking PR gates**; run them on **dedicated physical lab devices** (or Firebase Test Lab / Macrobenchmark Gradle tasks) on nightly/merge-queue schedules with controlled variance (fixed CPU/screen state, 10+ iterations, median/p95).
- Use **statistical delta thresholds** (e.g., >10% regression over rolling baseline triggers alert + Perfetto artifact upload) to avoid false alarms.

### Q7. How would you prevent future regressions?
- Maintain **Baseline Profiles** regenerated automatically on release branches.
- Enforce `StrictMode` in debug builds, LeakCanary checks in CI smoke tests, and automated dependency/startup audits (flagging new `ContentProvider` auto-initializers or heavy libraries).
- Assign CUJ budgets (startup, frame jank, APK size, memory) with clear owners.

### Q8. How would you communicate improvements to engineering leadership?
- Translate technical metrics into **product & business outcomes**: e.g., "Reduced cold start p95 from 3.8 s → 1.9 s and eliminated the 165 MB navigation leak, lowering OOM exits by X% and freeing Y ms per session."
- Show **time-series trend charts** (before/after on identical devices + Play Vitals field confirmation), clearly separating lab wins from real-world rollout impact.

### Additional Challenge: Replacing Kotlin Data Classes with Primitive Arrays
**Decision:** **Reject by default** unless profiling proves it is a genuine hot-path bottleneck.  
**Engineering rationale:**
- Kotlin data classes provide clarity, immutability, structural equality, and Compose stability — replacing them with parallel primitive arrays (`String[]`, `Int[]`, etc., "struct of arrays") introduces severe index-mismatch bugs, harder code reviews, and poor maintainability.
- **How to evaluate objectively:**
  1. Profile the specific allocation/GC/CPU slice in Perfetto or a **Microbenchmark** (`androidx.benchmark`).
  2. Measure whether GC pauses or allocation rate from those objects actually contribute >5% of frame time or memory footprint.
  3. Only if proven critical (e.g., tight 60 FPS graphics/audio DSP loop over 100k+ entries), encapsulate the primitive representation behind a clean, tested type (with inline value classes/clear invariants) and document the benchmark numbers justifying the complexity.

---

## 2. Common Pitfalls Checklist (Code Review)

- [ ] Profiling a **debuggable** build (JIT + debug ART checks skew results wildly vs R8 release).
- [ ] Optimizing without a baseline measurement or changing 5 things at once so impact cannot be attributed.
- [ ] Using `WeakReference` to paper over a missing `unregisterListener()` / lifecycle cancellation.
- [ ] Moving SDK init to a background thread without checking thread-safety or early-consumer readiness.
- [ ] Wrapping every collection in `@Immutable` / `remember` blindly instead of fixing the real main-thread image/DB bottleneck.
- [ ] Measuring `Activity` startup only by TTID while ignoring TTFD (showing a blank spinner faster is not a real win).
