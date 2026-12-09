Weekly Senior Android practiceSenior Android Developer Practice — Session 4 of 12
Jetpack Compose: State ownership, recomposition, and UI architecture
(Advanced) (Jetpack Compose) Session 4 / 12

Today's objective: Design a Compose screen where state has a clear owner, UI updates are predictable, and recomposition remains efficient as the application grows.

This session builds on the previous architecture and Kotlin exercises. We're moving from designing good domain APIs to designing reliable UI APIs.
1. Core concepts
A. State ownership: where should state live?
Not all state belongs in a ViewModel.

Consider a product search screen:
State	Recommended owner	Reason
Search query	ViewModel or saved state	Drives business-related search
Search results	ViewModel	Comes from application data
Loading status	ViewModel	Represents asynchronous operation
Search error	ViewModel	Represents application operation outcome
Selected category filter	ViewModel or saved state	Affects search results and may need restoration
Expanded dropdown	Composable	Temporary presentation state
Password visibility	Composable	Local presentation concern
Scroll position	Compose state	UI-specific state, restorable when appropriate


The important distinction is not whether state is visible in the UI.

It is whether that state needs to survive recomposition, navigation, configuration changes, process recreation, or whether it affects application behavior.
B. Unidirectional data flow
A well-structured Compose screen follows this pattern:

ViewModel

Owns application screen state

UiState

Immutable state exposed to the UI

Composable UI

Renders the current state

User actions

Events sent back to the ViewModel

The ViewModel processes events and publishes updated state.

A typical implementation:
data class ProductSearchUiState(
    val query: String = "",
    val isLoading: Boolean = false,
    val products: List<Product> = emptyList(),
    val errorMessage: String? = null
)

ViewModel:
class ProductSearchViewModel(
    private val searchProducts: SearchProductsUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ProductSearchUiState()
    )

    val uiState = _uiState.asStateFlow()

    fun onQueryChanged(query: String) {
        _uiState.update {
            it.copy(query = query)
        }
    }
}

Composable:
@Composable
fun ProductSearchRoute(
    viewModel: ProductSearchViewModel
) {
    val uiState by viewModel.uiState
        .collectAsStateWithLifecycle()

    ProductSearchScreen(
        state = uiState,
        onQueryChanged = viewModel::onQueryChanged
    )
}

Notice that the Composable does not need to know how the search operation works.
C. State hoisting
State hoisting means moving state ownership to a caller and passing the current value and callbacks to the child.

Instead of this:
@Composable
fun SearchField() {
    var query by remember {
        mutableStateOf("")
    }

    TextField(
        value = query,
        onValueChange = { query = it }
    )
}

Prefer this when the parent or ViewModel owns the query:
@Composable
fun SearchField(
    query: String,
    onQueryChanged: (String) -> Unit
) {
    TextField(
        value = query,
        onValueChange = onQueryChanged
    )
}

Benefits:
- Easier previews.
- Easier testing.
- Reusable UI components.
- Clearer ownership.
- Predictable data flow.
Senior consideration: Don't hoist every piece of state to the ViewModel. Keep state as low as possible while ensuring all required consumers share a single source of truth.
D. Recomposition and stability
Compose recomposes when observed state or relevant inputs change.

Consider:
@Composable
fun ProductList(
    products: List<Product>
) {
    LazyColumn {
        items(products) { product ->
            ProductItem(product)
        }
    }
}

You should understand:
- Recomposition is not the same as rebuilding the entire screen.
- Compose can skip eligible composables when their inputs are unchanged.
- Stable types and immutable state make change tracking more predictable.
- Creating unnecessary objects or performing expensive calculations during composition can hurt performance.
- remember caches a value across recompositions, while rememberSaveable can also restore supported state after recreation.
Do not add remember everywhere or assume every recomposition is a performance problem. Measure before optimizing.
E. Effects and lifecycle
Compose provides effect APIs for work that should not happen as an ordinary side effect of composition.
API	Typical use
LaunchedEffect(key)	Coroutine work tied to a composable's presence and key
DisposableEffect(key)	Register and clean up listeners
SideEffect	Publish Compose state to an external object after successful composition
rememberUpdatedState	Access the latest callback or value inside a long-lived effect


For example:
LaunchedEffect(productId) {
    viewModel.loadProduct(productId)
}

Changing productId cancels the previous effect and launches another.

A senior developer should be able to explain why effect keys matter and why business operations should not accidentally execute merely because a composable recomposes.
2. Practical exercise — Refactor a flawed Compose screen
(Senior-level coding challenge)

Imagine you inherit this implementation:
@Composable
fun ProductSearchScreen(
    repository: ProductRepository
) {
    var query by remember {
        mutableStateOf("")
    }

    var products by remember {
        mutableStateOf(emptyList<Product>())
    }

    var isLoading by remember {
        mutableStateOf(false)
    }

    var error by remember {
        mutableStateOf<String?>(null)
    }

    LaunchedEffect(query) {
        isLoading = true

        try {
            products = repository.search(query)
            error = null
        } catch (exception: Exception) {
            error = exception.message
        }

        isLoading = false
    }

    Column {
        TextField(
            value = query,
            onValueChange = {
                query = it
            }
        )

        if (isLoading) {
            CircularProgressIndicator()
        }

        error?.let {
            Text(it)
        }

        LazyColumn {
            items(products) { product ->
                Text(product.name)
            }
        }
    }
}

It works during a basic demonstration, but it has architectural and state-management weaknesses.
Your assignment
Task A — Identify the problems

Identify at least five issues or risks.

Consider state ownership, lifecycle, error handling, UI responsibilities, and asynchronous behavior.

Task B — Redesign the screen

Implement:
1. ProductSearchUiState.
2. ProductSearchViewModel.
3. ProductSearchRoute.
4. ProductSearchScreen.
5. ProductSearchField.
6. ProductList.
The screen should:
- Collect ViewModel state using lifecycle-aware collection.
- Use state hoisting for reusable child components.
- Handle loading, content, empty and error states.
- Keep presentation-only state local.
- Avoid making repository calls directly from Composables.
Task C — Handle rapid search input

Imagine a user types:
a → an → and → android

The first request takes three seconds, but the last request takes only 300 milliseconds.

Explain how your implementation prevents an older response from overwriting the latest result.

You may use a StateFlow pipeline with debounce, distinctUntilChanged, and flatMapLatest, or another justified approach.

Task D — State restoration

Decide which of these should survive process recreation:
- Search query.
- Loaded product list.
- Loading indicator.
- Expanded filter dropdown.
- Scroll position.
Explain your choices and how you would implement restoration.

Task E — Performance

Suppose a product list contains 5,000 products.

Explain how you would:
- Structure the list using LazyColumn.
- Provide stable item keys.
- Avoid unnecessary expensive calculations during composition.
- Investigate unnecessary recomposition.
- Decide whether derivedStateOf is appropriate.
3. Senior-level interview assessment
A developer reports the following problem:
Every time the user opens a screen, returns to it, or rotates the device, some API requests execute again. Sometimes the UI briefly shows old data before showing new data.

You are assigned to investigate and fix the issue.

Answer these questions:
1. How do you distinguish state restoration from data reloading?
2. What is the difference between remember, rememberSaveable, and ViewModel state?
3. Why is collectAsStateWithLifecycle() preferable to collecting a Flow indiscriminately from a screen?
4. How can incorrect LaunchedEffect keys trigger unwanted work?
5. When would you use derivedStateOf?
6. How would you handle one-off UI effects such as navigation or a snackbar without confusing them with persistent screen state?
7. How would you prevent stale asynchronous results from updating the UI?
8. How would you diagnose whether recomposition is actually causing a performance problem?
Additional challenge: A teammate proposes moving every remember variable into the ViewModel to avoid state loss. Explain why this is not necessarily a good architectural decision.
4. Weekly deliverable
Deliverable: Product Search Compose refactoring

Suggested structure
feature/product-search/
└── presentation/
    ├── ProductSearchRoute.kt
    ├── ProductSearchScreen.kt
    ├── ProductSearchViewModel.kt
    ├── ProductSearchUiState.kt
    └── components/
        ├── ProductSearchField.kt
        ├── ProductList.kt
        └── ProductSearchContent.kt

Completion criteria
- [ ] Clear state ownership.
- [ ] Immutable UI state.
- [ ] Lifecycle-aware state collection.
- [ ] State-hoisted reusable Composables.
- [ ] Loading, empty, error and content handling.
- [ ] Correct behavior during rapid query changes.
- [ ] Appropriate restoration strategy.
- [ ] Stable list item keys and performance reasoning.
Suggested artifact: docs/architecture/compose-state-management.md

You can implement this as a standalone feature or as a refactoring proposal with Kotlin snippets.
5. Evaluation rubric
Assessment area	Weight
State ownership and UDF design	20%
Composable separation and state hoisting	15%
Lifecycle and effect correctness	20%
Asynchronous result consistency	15%
State restoration	10%
Compose performance reasoning	10%
Senior-level architectural trade-offs	10%
Total	100%


Passing target
80%
For a score above 90%, your implementation should handle lifecycle and asynchronous edge cases correctly, with a clear explanation of why each state belongs where it does.
6. Expected answers and evaluation criteria
Try the exercise before opening this section.

Expected solution (Spoilers)
7. Recommended references
- Android Developers — State and Jetpack Compose
- Android Developers — Lifecycle-aware Flow collection
- Android Developers — Side effects in Compose
- Android Developers — Compose performance
Assessment checkpoint
The main thing I want to evaluate this week is whether you can justify where state lives and how long it should live, rather than just knowing Compose APIs.

Your deliverable should demonstrate:
1. A clear ViewModel-to-UI contract.
2. Proper state hoisting.
3. Correct asynchronous search behavior.
4. A deliberate restoration strategy.
5. Evidence-based performance decisions.
When ready, share your implementation or architectural reasoning for review. I'll score it, identify strengths and weaknesses, and adapt the next practice session based on demonstrated understanding.

Program progress: Session 4/12. Next topic: Dependency Injection with Hilt — component scopes, lifecycle ownership, dependency graphs, and avoiding scope-related memory and lifecycle bugs.
