# Android Performance Investigation Report

**Deliverable:** Session 7 — Android Performance Engineering  
**Baseline:** Cold start **3.8 s** | Memory **145 MB → 310 MB** | Slow frames **18%** (2,000 products)

> **Golden rule:** Measure first, isolate the bottleneck, change one variable, and re-measure on the same device class and build variant (release-like, non-debuggable, R8 enabled).

---

## 1. Task A — Prioritized Investigation (Top 5 Issues)

Ranked by **user-perceived severity × blast radius × crash/ANR risk**:

| Rank | Issue | Likely Root Cause | Investigation Tool | Expected Evidence | Proposed Optimization |
| :-: | :--- | :--- | :--- | :--- | :--- |
| **1** | **Singleton analytics manager retaining Activities (145 → 310 MB)** | Singleton holds strong reference to `Activity` / callbacks beyond `onDestroy()`, pinning entire View hierarchies, Compose slots, and decoded Bitmaps | LeakCanary + Android Studio Memory Profiler (heap dump diff) | Growing `Activity` instance count after repeated open/close; shortest strong GC root path through singleton callback list | Stop storing `Activity` in singletons; use `Application.ActivityLifecycleCallbacks` with screen-name strings or `DefaultLifecycleObserver` unregistered in `onDestroy()`; see [LifecycleSafeAnalyticsTracker.kt](../../core/analytics/LifecycleSafeAnalyticsTracker.kt) |
| **2** | **Main-thread DB queries & ANR / jank risk** | Synchronous Room/SQLite reads/writes on `Dispatchers.Main` (possibly missing indexes or loading all 2,000 rows eagerly) | StrictMode (debug), Perfetto system trace, Android Studio Database Inspector | Main-thread slices blocked in `SQLiteDatabase.rawQuery` / `CursorWindow`; `Choreographer#doFrame` > 16.67 ms; Play Vitals ANR traces | Move all DB work to `Dispatchers.IO` (or Room `suspend`/Flow); add indexes on `name`/`sku`/`category`/`updated_at`; paginate with Paging 3 instead of materializing all 2,000 rows on first load |
| **3** | **Image transformation during `LazyColumn` scroll (18% slow frames)** | Calling `expensiveImageTransformation(product.imageUrl)` synchronously inside composition decodes/transforms bitmaps on main thread every scroll/recomposition | Perfetto frame timeline, Layout Inspector (recomposition counts), Macrobenchmark `FrameTimingMetric` | Long `Choreographer#doFrame` + `Compose:recompose` slices during fling; high GC allocation spikes; missing image cache hits | Offload image fetch/decode/resize/transform to an async image loader (Coil/Glide) with sized requests, bounded memory + disk caches, and stable `key`/`contentType`; see [OptimizedInventoryScreen.kt](../../feature/inventory/OptimizedInventoryScreen.kt) |
| **4** | **Cold startup 3.8 s from eager dashboard & SDK init** | `Application.onCreate()` and first Activity synchronously instantiate repositories, Room, analytics, remote config, and SDK clients before first frame | Perfetto startup trace (`reportFullyDrawn`), Macrobenchmark `StartupTimingMetric` | Long `bindApplication` and `activityStart` slices on main thread; TTID/TTFD gap; JIT compilation churn | Defer non-critical init post-first-frame, lazily initialize repositories/DB via Hilt `Provider<T>`, add Baseline Profiles, and measure TTID vs TTFD separately; see [StartupInitializer.kt](../../app/startup/StartupInitializer.kt) |
| **5** | **Unthrottled per-keystroke search requests** | Every character fires an HTTP/DB request without debounce, deduplication, or cancellation — wasting CPU, radio/battery, memory allocations, and causing stale UI updates | Android Studio Network Inspector, Perfetto CPU/thread trace | Burst of overlapping `/search?q=a`, `q=an`, `q=and` calls; redundant JSON parsing allocations | Apply `debounce(300)` + `distinctUntilChanged()` + `flatMapLatest` (reusing Session 4 pattern) plus lightweight response caching and HTTP request cancellation |

---

## 2. Task B — Startup Initialization Strategy

Distinguish **Time to Initial Display (TTID)** (first frame painted) from **Time to Full Display (TTFD)** (meaningful dashboard data ready).

| Operation | Classification | Thread / Timing | Justification |
| :--- | :--- | :--- | :--- |
| **Dependency graph initialization (Hilt)** | **Before first frame (minimal)** | Main thread, lightweight | Keep `@Singleton` bindings cheap and avoid heavy work inside `@Provides` or constructors; inject `dagger.Lazy<T>` / `Provider<T>` for expensive collaborators so the root graph instantiates in single-digit ms |
| **Database initialization (Room)** | **Lazy (first data access)** | `Dispatchers.IO`, never `Application.onCreate()` | Opening SQLite & running migrations during `onCreate` stalls cold start even for screens that don't need DB immediately (e.g., Login, Splash, deep links). Warm asynchronously on IO once first frame draws |
| **Analytics initialization** | **Deferred post-first-frame** | Background thread after `Choreographer` first frame (or IdleHandler) | Buffer early events in a tiny bounded in-memory ring buffer and flush once SDK initializes; analytics must never delay TTID |
| **Remote configuration fetch** | **Deferred + cached defaults** | Background network fetch after startup | Render immediately using baked-in defaults + last persisted config; fetch updated flags asynchronously and apply on next cold start (or safely mid-session where flags support dynamic updates) |
| **Initial dashboard data retrieval** | **After TTID, before TTFD** | `Dispatchers.IO` started from ViewModel | Paint shell/skeleton immediately so TTID is fast, then stream cached DB rows first (offline-first) while refreshing remotely; call `reportFullyDrawn()` once real content renders |
| **Image cache initialization (Coil/Glide)** | **Lazy (first image load) or deferred** | Background thread | Configure bounded memory/disk cache ratios lazily on first `ImageLoader` access rather than touching disk/statvfs inside `Application.onCreate()` |

**Supporting levers:**
- Add **Baseline Profiles** covering cold startup + inventory screen open + initial scroll to remove JIT compilation overhead on launch.
- Avoid App Startup / `ContentProvider` bloat from third-party SDKs (audit `mergedManifest` for auto-init providers).

---

## 3. Task C — Memory Leak Investigation (145 MB → 310 MB)

1. **Reproduce deterministically:**
   - Use a **non-debuggable release-like build** (or profileable build) where possible; record baseline PSS / Java heap / Native heap after launching to Dashboard and forcing GC.
   - Script the navigation loop (e.g., Dashboard → Inventory → Detail → Back × 10 cycles), then trigger GC and wait ~2 seconds.
2. **Capture paired heap dumps:**
   - Dump A: right after Dashboard settles (baseline ~145 MB).
   - Dump B: after 10 navigation cycles + explicit GC (~310 MB).
3. **Compare retained objects:**
   - Diff Dump B vs Dump A in Android Studio Memory Profiler (or Perfetto `heapprofd` / LeakCanary).
   - Sort by **Allocations Delta** and **Retained Size**. Red flags: `Activity` count > 1, multiple `Fragment`/`NavBackStackEntry`/`ViewModel` instances, growing `List<Product>`, or retained `Bitmap` / `byte[]` arrays.
4. **Trace shortest strong reference path (ownership chain):**
   - Pick the largest suspicious retained object (e.g., `InventoryActivity#2`) and inspect **References → Show nearest GC root**.
   - Typical finding: `AnalyticsManager.INSTANCE → listeners (ArrayList) → anonymous ActivityLifecycleCallback → InventoryActivity`.
5. **Distinguish legitimate caching from memory leaks:**
   - **Legitimate bounded cache:** grows up to a configured ceiling (e.g., LRU bitmap cache capped at 15–20% of memory class) and **plateaus** across cycles 10→20→30; shrinks under `onTrimMemory()`.
   - **Memory leak:** grows **linearly without bound** per navigation cycle (cycle 20 > cycle 10 > cycle 5) and keeps short-lived lifecycle owners (`Activity`, `View`, `LifecycleOwner`) reachable from long-lived roots (`object`, static field, `Application` scope, global coroutine scope).
6. **Verify the fix:**
   - Re-run the exact 10- and 20-cycle script and compare Dump C against Dump A.
   - Confirm `Activity` instance count returns to 1 (or 0 after destroy), native/Java heap plateaus instead of climbing, and LeakCanary reports **0 leaks** in an automated debug/CI smoke test.

---

## 4. Task D — Compose & Rendering Optimization

Flawed code:
```kotlin
@Composable
fun InventoryScreen(products: List<Product>) {
    LazyColumn {
        items(products) { product ->
            ProductItem(
                product = product,
                image = expensiveImageTransformation(product.imageUrl)
            )
        }
    }
}
```

### Performance Risks
1. **Synchronous expensive transformation in composition:** Runs on the main thread for every visible row on initial composition, scroll, and any parent recomposition. Breaks the 16.67 ms (60 Hz) / 8.33 ms (120 Hz) budget.
2. **Missing `key`:** Compose falls back to list index — inserting/reordering/filtering products forces every subsequent item to recompose and destroys remembered per-item state.
3. **Missing `contentType`:** Prevents slot/subcomposition node reuse across homogeneous rows.
4. **No image sizing / caching / cancellation:** Leaving the viewport does not cancel in-flight decode/transform work, and full-resolution bitmaps bloat memory.
5. **Unbounded eager list (2,000 items):** If combined with unindexed DB reads or heavy UI models, startup and GC pressure spike unnecessarily.
6. **Potentially unstable `List<Product>` parameter:** Without strong skipping / immutable wrappers or `@Immutable` UI models, parent state changes can re-trigger list recomposition unnecessarily.

### Refactored Design
See [OptimizedInventoryScreen.kt](../../feature/inventory/OptimizedInventoryScreen.kt):
- Pass `@Immutable` UI row models (`InventoryRowUiModel`) containing pre-formatted strings/prices (zero formatting allocations inside composition).
- Specify `key = { it.id }` and `contentType = { "inventory_row" }`.
- Replace `expensiveImageTransformation(product.imageUrl)` with an async image request model (`ImageRequestModel` with target `widthPx`/`heightPx`, disk+memory cache key, and coroutine-scoped cancellation via Coil `AsyncImage`).
- Keep scroll state hoisted cleanly with `rememberLazyListState()` and guard scroll-dependent UI (e.g., scroll-to-top button) behind `derivedStateOf`.

---

## 5. Task E — Measurable Acceptance Criteria

All targets are measured against the **same physical reference device** (mid-tier Android device, release build, R8 enabled, warm caches cleared for cold start):

| Metric | Baseline | Release Target | Measurement Method | Gate / Regression Guard |
| :--- | :---: | :---: | :--- | :--- |
| **Cold startup TTID (median / p95)** | 3.8 s | **≤ 1.8 s median / ≤ 2.4 s p95** | Macrobenchmark `StartupTimingMetric(StartupMode.COLD)` (10+ iterations) + Play Vitals | Fail nightly benchmark if regression > 10% |
| **Scroll frame jank (slow frames)** | 18% | **≤ 5% slow frames (p95 frame duration ≤ 16.67 ms at 60 Hz)** | Macrobenchmark `FrameTimingMetric` scrolling 2,000-item fixture | Track p50/p90/p95/p99 `frameDurationCpuMs` in CI |
| **Retained memory after 10 nav cycles** | 145 → 310 MB (+165 MB) | **0 retained `Activity` leaks; delta ≤ +25 MB (bounded cache plateau)** | Scripted Perfetto/Memory Profiler heap dump + LeakCanary instrumentation run | CI fails on any detected `Activity`/`Fragment` leak |
| **Main-thread DB blocking** | Unmeasured (present) | **0 ms synchronous DB queries on main thread** | `StrictMode.ThreadPolicy` in debug/CI + Perfetto trace check | Fail debug/test builds on disk reads/writes on Main |
| **Search request fan-out** | 1 request / keystroke | **≥ 70% reduction in duplicate/intermediate requests while typing** | Network Interceptor / unit test with `StandardTestDispatcher` virtual clock | Asserted deterministically in ViewModel tests |

---

## 6. Optimization Trade-Offs

1. **Lazy DB & Deferred Analytics Init vs First-Use Latency:** Deferring initialization dramatically improves cold start TTID, but the *first* screen that queries Room or emits analytics pays a small one-time initialization cost (mitigated by moving it to `Dispatchers.IO` and buffering early analytics events with a bounded cap — accepting possible loss of the final event if killed before flush).
2. **In-Memory Image/Data Caching vs RAM Footprint:** Caching decoded thumbnails makes scrolling buttery smooth and cuts CPU/battery, but unbounded caches cause OOMs on low-RAM devices. We explicitly trade a bounded memory ceiling (e.g., 15–20% of app memory class + `onTrimMemory()` eviction) for predictable headroom.
