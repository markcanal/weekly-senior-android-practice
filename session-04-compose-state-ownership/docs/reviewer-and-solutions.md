# Session 4: Senior Android Developer Technical Reviewer Guide & Solutions

This guide provides tech leads, interviewers, and senior candidates with complete model solutions, code review analysis, and interview assessment answers for **Session 4 of 12: Jetpack Compose State Ownership, Recomposition, and UI Architecture**.

---

## 1. Evaluation Rubric & Benchmark Expectations

| Assessment Area | Weight | Senior-Level Bar (Score ≥ 80%) | Common Junior/Mid Pitfalls |
| :--- | :---: | :--- | :--- |
| **State ownership and UDF design** | 20% | Separates ViewModel business state (`UiState`), `SavedStateHandle`, and local UI presentation state (`isFilterExpanded`, `LazyListState`). Uses immutable, mutually exclusive content states. | Putting repositories in Composables; storing `Boolean isLoading` + `error` + `products` loosely; hoisting dropdown booleans into ViewModel. |
| **Composable separation and state hoisting** | 15% | Separates `Route` (lifecycle/VM wiring) from stateless `Screen` and hoisted child components (`ProductSearchField`, `ProductList`). | Passing `ViewModel` directly into leaf Composables, breaking Compose `@Preview` and isolated UI tests. |
| **Lifecycle and effect correctness** | 20% | Uses `collectAsStateWithLifecycle()`, `SharingStarted.WhileSubscribed(5_000)`, and handles one-off events safely without `LaunchedEffect` re-triggering bugs on rotation. | Using `collectAsState()`, launching network calls directly in `LaunchedEffect(Unit)` without ViewModel caching, or modeling navigation inside `UiState`. |
| **Asynchronous result consistency** | 15% | Uses `debounce` + `distinctUntilChanged` + `flatMapLatest` (and doesn't swallow `CancellationException`), while keeping `TextField` query synchronous. | Letting slow `"a"` response overwrite fast `"android"` response, or debouncing the TextField state itself causing typing lag. |
| **State restoration** | 10% | Distinguishes lightweight inputs (`SavedStateHandle` for query/filter) from heavy collections (re-fetch products instead of `Bundle` overflow). | Trying to serialize 5,000 `Product` objects into `SavedStateHandle` or `rememberSaveable` (`TransactionTooLargeException`). |
| **Compose performance reasoning** | 10% | Uses `LazyColumn` stable `key`/`contentType`, `@Immutable` models, and `derivedStateOf` only where input changes faster than output. Mentions Layout Inspector & Compiler Metrics. | Wrapping every variable in `remember` or `derivedStateOf` blindly; omitting `key` on dynamic lists. |
| **Senior-level architectural trade-offs** | 10% | Explains why moving every `remember` into ViewModel degrades encapsulation, testability, and Compose lifecycle semantics. | Dogmatic "put everything in ViewModel" or "put everything in Compose." |

---

## 2. Practical Exercise Solutions (Tasks A – E)

### Task A — Five+ Critical Issues in the Inherited `ProductSearchScreen`

1. **Broken Separation of Concerns & Tight Coupling (`repository: ProductRepository` inside Composable):**
   A Composable directly invokes suspend data-layer calls. This makes UI previews impossible without mocking repositories, mixes UI layout with business error handling, and violates UDF.
2. **State Loss Across Configuration Changes & Navigation:**
   `remember { mutableStateOf(...) }` survives recomposition only—it is destroyed on screen rotation, dark mode toggle, or back-stack navigation. Every rotation wipes `products`, `query`, and re-triggers `LaunchedEffect(query)`.
3. **Out-of-Order Race Conditions & Unbounded API Spam:**
   `LaunchedEffect(query)` fires a network call on *every single keystroke* (`""`, `"a"`, `"an"`, `"and"`, `"android"`). Although `LaunchedEffect` cancels its own coroutine when `query` changes, **catching generic `Exception` swallows `CancellationException`!** Look at lines 193–195 of the flawed snippet:
   ```kotlin
   } catch (exception: Exception) {
       error = exception.message // <-- Swallows CancellationException and displays "StandaloneCoroutine was cancelled"!
   }
   ```
   This displays bogus error messages to the user during normal typing!
4. **Conflicting & Impossible UI States:**
   Independent `isLoading`, `error`, and `products` booleans/nullables allow showing a spinner, an old product list, and an error message simultaneously. Notice also `LaunchedEffect(query)` immediately runs on initial composition with `query = ""`, triggering an empty search request on screen open.
5. **Missing `LazyColumn` Keys & Unstable `List` Parameters:**
   `items(products)` without `key` uses index-based identity, causing unnecessary full-item recompositions and broken item animations/state when search results shift.
6. **Non-Descriptive Error UX & No Retry Path:**
   Exposes raw `exception.message` directly to UI with no retry button or empty-state distinction.

---

### Task B — Redesigned Screen & Components

Implemented files in `feature/product-search/`:
- [ProductSearchUiState.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-04-compose-state-ownership/feature/product-search/presentation/ProductSearchUiState.kt): Immutable `ProductSearchUiState` + sealed `SearchContentState` (`Idle`, `Loading`, `Empty`, `Content`, `Error`) + `ProductSearchEffect`.
- [ProductSearchViewModel.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-04-compose-state-ownership/feature/product-search/presentation/ProductSearchViewModel.kt): Owns search pipeline and `SavedStateHandle`.
- [ProductSearchRoute.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-04-compose-state-ownership/feature/product-search/presentation/ProductSearchRoute.kt): Uses `collectAsStateWithLifecycle()` and safe effect collection.
- [ProductSearchScreen.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-04-compose-state-ownership/feature/product-search/presentation/ProductSearchScreen.kt): Stateless UDF screen holding only local `isFilterExpanded` presentation state.
- [ProductSearchField.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-04-compose-state-ownership/feature/product-search/presentation/components/ProductSearchField.kt), [ProductList.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-04-compose-state-ownership/feature/product-search/presentation/components/ProductList.kt), [ProductSearchContent.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-04-compose-state-ownership/feature/product-search/presentation/components/ProductSearchContent.kt).

---

### Task C — Preventing Stale Responses (`a` [3s] vs `android` [300ms])

- Verified in [ProductSearchViewModelTest.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-04-compose-state-ownership/feature/product-search/test/ProductSearchViewModelTest.kt):
  1. `queryFlow` feeds `uiState.query` synchronously (zero typing lag) while also feeding `debounce(300ms)` -> `distinctUntilChanged()` -> `flatMapLatest`.
  2. When `"a"` passes 300ms, `flatMapLatest` launches `searchProductsUseCase("a")`.
  3. Rapid typing `"an" -> "and" -> "android"` absorbs `"an"` and `"and"` inside `debounce`.
  4. When `"android"` settles, `flatMapLatest` **cancels** the active `"a"` coroutine immediately (`CancellationException` propagates cleanly because `SearchProductsUseCase` explicitly rethrows it) and starts `"android"`.
  5. Even if `"a"` had not yet yielded or finished late, the cancelled collector block is detached, so `"a"` can never emit into `StateFlow` after `"android"`.

---

### Task D — State Restoration Choices (Process Recreation)

1. **Search query -> YES (`SavedStateHandle`):** Tiny string; users expect their typed query to survive app switching under memory pressure.
2. **Loaded product list -> NO (Do NOT store in `SavedStateHandle`/`Bundle`):** Storing 5,000 items in Android's `Bundle` exceeds the ~1MB Binder transaction limit and crashes with `TransactionTooLargeException`. Instead, restore the `query` + `selectedCategory`, and let the ViewModel re-fetch fresh results automatically (backed by Room/HTTP cache).
3. **Loading indicator -> NO:** Transient execution status; re-computed naturally when the restored query restarts.
4. **Expanded filter dropdown -> NO (`remember`):** Ephemeral UI overlay; restoring a popped-open dropdown after OS process kill feels broken.
5. **Scroll position -> YES (`rememberLazyListState()`):** Built on `rememberSaveable`, restoring `firstVisibleItemIndex` and `firstVisibleItemScrollOffset` automatically when the list returns.

---

### Task E — Performance Strategy for 5,000 Products

- **`LazyColumn` structure & stable keys:** `items(products, key = { it.id }, contentType = { "product_item" })` gives Compose persistent item identity and slot reuse without composing all 5,000 rows offscreen.
- **Avoid expensive work in composition:** Pre-format prices (`formattedPrice`) and filter lists on `Dispatchers.Default`/ViewModel rather than instantiating `NumberFormat`, `Regex`, or sorting 5,000 items inside `@Composable` bodies. Mark `Product` `@Immutable`.
- **Investigating recomposition:** Use **Android Studio Layout Inspector** (live recomposition/skip counters) + **Compose Compiler Metrics** (verify `Product` and `ProductSearchUiState` are marked `stable`) + **Perfetto/Macrobenchmark** on release builds (`R8` enabled; debug builds run unoptimized Compose runtime).
- **When `derivedStateOf` IS appropriate:** When state read changes far more frequently than the derived condition—e.g., `val showScrollToTop by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 2 } }` in [ProductList.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-04-compose-state-ownership/feature/product-search/presentation/components/ProductList.kt). Wrapping simple mappings like `products.size` in `derivedStateOf` adds overhead for zero benefit.

---

## 3. Senior-Level Interview Assessment — Model Answers

**Bug Report:** *"Every time the user opens a screen, returns to it, or rotates the device, some API requests execute again. Sometimes the UI briefly shows old data before showing new data."*

### 1. How do you distinguish state restoration from data reloading?
- **State restoration** preserves the user's *inputs and context* across configuration changes (ViewModel memory) and process death (`SavedStateHandle`, `rememberSaveable`)—e.g., search text, selected tab, scroll offset.
- **Data reloading** fetches fresh domain records from network/cache. On rotation, ViewModel outlives the Activity, so **zero** API calls should re-run just because the device rotated (`SharingStarted.WhileSubscribed(5_000)` keeps upstream flows alive across the 5-second rotation gap, and `init`/`stateIn` retains cached `StateFlow.value` instead of re-calling `LaunchedEffect(Unit) { vm.load() }`!).

### 2. Difference between `remember`, `rememberSaveable`, and ViewModel state?
- **`remember`**: Lives in Compose slot table; survives **recomposition only**. Lost on rotation, navigation back-stack swap, and process death. Use for animations, dropdown toggles, focus requesters.
- **`rememberSaveable`**: Persists via `SavedStateRegistry` (`Bundle`); survives **recomposition, rotation, back-stack navigation, and process death** (must be `Parcelable`/primitive/custom `Saver`). Use for UI-owned state like `LazyListState` or local tab/pager index.
- **ViewModel state (`StateFlow` + `SavedStateHandle`)**: Lives across **recomposition, rotation, and async scopes** (`viewModelScope`), and `SavedStateHandle` adds process-death survival for small inputs. Ideal owner for business/screen data and async operations.

### 3. Why is `collectAsStateWithLifecycle()` preferable to collecting a `Flow` indiscriminately?
`collectAsState()` continues collecting upstream flows even when the app is in the background (`STOPPED`), wasting battery, location/sensor subscriptions, and CPU cycles—and potentially updating UI off-screen. `collectAsStateWithLifecycle()` automatically cancels upstream collection when lifecycle falls below `STARTED` and resumes cleanly on `STARTED`.

### 4. How can incorrect `LaunchedEffect` keys trigger unwanted work?
- `LaunchedEffect(Unit)` inside a screen re-runs **every time the Composable enters composition**—including every device rotation or when popping back from a detail screen onto the back stack! This causes the exact "API request executes again on rotate/return" bug reported.
- Passing unstable/recreated keys (e.g., `LaunchedEffect(listOf(a, b))` or an un-remembered lambda) cancels and restarts the effect on unrelated recompositions.
- **Fix:** Trigger initial data loading inside ViewModel initialization or `stateIn` (not `LaunchedEffect(Unit)`), and pass stable primitives as keys when an effect genuinely must track a Composable parameter.

### 5. When would you use `derivedStateOf`?
Strictly when **reading one or more Compose `State<T>` objects that mutate frequently** (like `LazyListState.firstVisibleItemIndex`, `scrollState.value`, or animation floats) to produce a **less-frequently changing result** (like a boolean `showButton`). Do NOT use it on standard ViewModel `StateFlow` inputs unless reading high-frequency Compose `State` snapshots.

### 6. How do you handle one-off UI effects (navigation, snackbars) without confusing them with persistent screen state?
Do NOT place `navigateToDetail: Boolean` or `snackbarMessage: String?` as nullable flags inside `UiState` if avoidable—otherwise rotation replays the snackbar or double-navigates unless carefully cleared, and brief flashes of old UI state occur. Instead, use a `Channel<Effect>(Channel.BUFFERED)` exposed via `receiveAsFlow()` and collected inside `LaunchedEffect` + `repeatOnLifecycle(Lifecycle.State.STARTED)` with `withContext(Dispatchers.Main.immediate)`.

### 7. How do you prevent stale asynchronous results from updating the UI?
1. Use **`flatMapLatest`** (or cancel and replace the active `Job`) so starting request B automatically cancels in-flight request A.
2. Never catch and swallow `CancellationException` in repositories/use cases.
3. Also clear or transition to `Loading` (or show an explicit refreshing indicator scoped to the new query) rather than emitting stale cached items from a prior request alongside the new query.

### 8. How do you diagnose whether recomposition is actually causing a performance problem?
Measure before optimizing:
1. Run a **release-mode (`R8` + non-debuggable)** build—debug Compose builds disable optimizations and feel artificially slow.
2. Inspect **Android Studio Layout Inspector** recomposition & skip counts to spot composables recomposing excessively when inputs didn't change.
3. Generate **Compose Compiler Stability Reports** (`composeCompiler { reportsDestination = ... }`) to find `unstable` classes (`List`s, external module models, `var`s) preventing skipping.
4. Profile dropped frames (`JankyFrames`) with **Perfetto / Macrobenchmark** to distinguish composition bottlenecks from layout/draw or main-thread JSON parsing.

---

### Additional Challenge: *"Why not move every `remember` variable into the ViewModel to avoid state loss?"*

> *"Moving purely visual presentation state—like `isDropdownExpanded`, `TooltipState`, `Animatable` progress, or `LazyListState`—into the ViewModel creates bloated, UI-coupled ViewModels and degrades performance.*
> 1. *Every tiny UI animation or scroll pixel change would force an immutable `UiState.copy(...)` emission across `StateFlow`, triggering broader screen recompositions instead of localized Compose snapshot reads.*
> 2. *Scroll states (`LazyListState`), focus requesters, and `SnackbarHostState` are Compose UI-toolkit primitives bound to composition layout nodes; holding them in a ViewModel leaks UI toolkit dependencies into presentation logic, hurts JVM unit testing, and breaks multi-instance reusable components.*
> 3. *`rememberSaveable` already solves process-death restoration for UI-owned state cleanly at the Composable layer without burdening the ViewModel."*
