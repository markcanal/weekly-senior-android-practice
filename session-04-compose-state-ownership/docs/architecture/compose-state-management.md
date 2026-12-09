# Compose State Management & UI Architecture: Product Search Refactoring

**Status:** Accepted  
**Session:** Senior Android Developer Practice — Session 4 of 12  
**Focus:** State Ownership, Unidirectional Data Flow (UDF), Lifecycle Safety, Rapid Search Concurrency, and Recomposition Performance  

---

## 1. Architectural Overview & State Ownership Matrix

In Jetpack Compose, **who owns state** is determined by **scope, lifetime, and whether it alters business behavior**—not merely whether it appears on screen.

```mermaid
flowchart TB
    subgraph Route["ProductSearchRoute (Lifecycle Boundary)"]
        COL["collectAsStateWithLifecycle()"]
        EFF["LaunchedEffect + repeatOnLifecycle(STARTED)"]
    end

    subgraph VM["ProductSearchViewModel (Business & Async Owner)"]
        SSH["SavedStateHandle (query, category)"]
        PIPE["debounce + distinctUntilChanged + flatMapLatest"]
        STATE["StateFlow<ProductSearchUiState>"]
        CHAN["Channel<ProductSearchEffect>"]
        SSH --> PIPE --> STATE
    end

    subgraph UI["Stateless UI Hierarchy"]
        SCR["ProductSearchScreen (owns isFilterExpanded)"]
        FLD["ProductSearchField (Hoisted)"]
        LIST["ProductList (owns LazyListState via rememberLazyListState)"]
    end

    VM -->|"Immutable UiState"| COL --> SCR
    SCR --> FLD
    SCR --> LIST
    FLD -->|"onQueryChanged / onCategorySelected"| VM
    VM -->|"One-off Effects"| EFF
```

| State Item | Owner | Mechanism | Survives Process Recreation? | Architectural Justification |
| :--- | :--- | :--- | :---: | :--- |
| **Search query** | `ProductSearchViewModel` | `SavedStateHandle.getStateFlow` | **Yes** | Drives business search; lightweight string; user expects typed text to remain if backgrounded and killed. |
| **Selected category filter** | `ProductSearchViewModel` | `SavedStateHandle.getStateFlow` | **Yes** | Alters domain query results; small enum/parcelable. |
| **Loaded product list** | `ProductSearchViewModel` | `StateFlow<SearchContentState>` (in-memory) | **No** (Re-fetched from restored query) | Can contain thousands of items. Persisting 5,000 products in `Bundle` risks `TransactionTooLargeException` (~1MB binder limit). Re-fetching from restored query/DB cache is safer and fresher. |
| **Loading / Error state** | `ProductSearchViewModel` | `SearchContentState` | **No** | Ephemeral async operation status; re-derived automatically when the restored query executes. |
| **Expanded filter dropdown** | `ProductSearchScreen` | `remember { mutableStateOf(false) }` | **No** | Purely temporary UI presentation state. Re-opening a dead app with a dropdown popped open is jarring UX. |
| **Scroll position** | `ProductList` | `rememberLazyListState()` | **Yes** | `rememberLazyListState()` internally wraps `rememberSaveable`, restoring index/offset cleanly without polluting ViewModel. |

---

## 2. Asynchronous Consistency During Rapid Search Input

When a user types `a -> an -> and -> android`, naive `LaunchedEffect(query)` or uncoordinated `viewModelScope.launch` calls create out-of-order race conditions: a 3-second response for `"a"` arrives *after* a 300ms response for `"android"` and overwrites the screen with stale items.

### Two-Path Reactive Pipeline in `ProductSearchViewModel`:
1. **Immediate Synchronous Input Path:**
   `queryFlow` updates `ProductSearchUiState.query` **without debouncing**, ensuring the `OutlinedTextField` renders every keystroke with zero lag.
2. **Debounced, Latest-Wins Search Path:**
   - `debounce { if (it.isBlank()) 0L else 300L }`: Avoids firing intermediate requests (`"an"`, `"and"`) while clearing immediately when empty.
   - `distinctUntilChanged()`: Eliminates duplicate searches if trimmed query and category haven't changed.
   - `flatMapLatest { ... }`: Structurally **cancels** the previous coroutine (`"a"`) the instant `"android"` triggers. Because `SearchProductsUseCase` explicitly rethrows `CancellationException`, cancelled requests never emit stale results.

---

## 3. Lifecycle-Aware Collection & One-Off Effects

- **`collectAsStateWithLifecycle()`**: Suspends upstream `StateFlow` collection when the UI drops below `Lifecycle.State.STARTED` (e.g., user presses Home). Combined with `SharingStarted.WhileSubscribed(5_000)` on `stateIn`, background sensors/streams pause cleanly after 5s while surviving configuration changes (rotation) without re-executing API requests!
- **One-Off Effects (`Channel<ProductSearchEffect>`)**: Navigation and Snackbars are transient events, NOT persistent state. Putting `navigateToProductId: String?` inside `UiState` causes accidental re-navigation on rotation unless cleared manually. Collecting `Channel.receiveAsFlow()` inside `repeatOnLifecycle(Lifecycle.State.STARTED)` with `Dispatchers.Main.immediate` prevents both dropped events and background crashes.

---

## 4. Compose Performance Strategy (5,000+ Products)

1. **Lazy Composition & Item Keys (`LazyColumn`):**
   Providing `key = { it.id }` and `contentType = { "product_item" }` ensures Compose tracks item identity across insertions/reorders instead of falling back to positional indices, and recycles composition nodes across rows.
2. **Immutable Stability:**
   Annotating `Product` and `ProductSearchUiState` with `@Immutable` guarantees the Compose compiler marks parameters stable, enabling skippable row compositions. (Price formatting is precomputed before UI rendering rather than allocating `NumberFormat` instances inside composition.)
3. **Targeted `derivedStateOf`:**
   Used strictly where input frequency exceeds output change frequency—e.g., converting rapid pixel-by-pixel `listState.firstVisibleItemIndex` reads into a boolean `showScrollToTop` (`firstVisibleItemIndex > 2`), preventing full-container recomposition on every scroll frame.
4. **Evidence-Based Diagnosis:**
   Never guess about recomposition. Measure via **Android Studio Layout Inspector (Recomposition Counts)**, **Compose Compiler Metrics** (`-Pplugin:androidx.compose.compiler.plugins.kotlin:metricsDestination=...`) to catch unstable classes (`List` parameters or `var` fields), and **Perfetto / Macrobenchmark** frame timing traces in release mode (`R8` enabled).
