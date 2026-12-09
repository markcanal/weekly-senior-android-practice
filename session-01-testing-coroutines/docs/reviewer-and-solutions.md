# Session 1: Senior Android Developer Technical Reviewer Guide

This guide provides tech leads, interviewers, and senior candidates with the complete solution, evaluation criteria, and architectural rationale for **Session 1 of 12: Testing Coroutine-Driven ViewModels**.

---

## 1. Evaluation Rubric & Scoring Criteria

| Assessment Area | Weight | Senior-Level Bar (Score ≥ 80%) | Common Junior/Mid Pitfalls |
| :--- | :---: | :--- | :--- |
| **Coroutine Test Setup & Dispatcher Management** | 20% | Uses `MainDispatcherRule` with `TestWatcher`; correctly applies `Dispatchers.setMain` and `resetMain`; leverages `runTest` with virtual scheduler. | Missing `resetMain()`; using `runBlocking` in unit tests; instantiating Android loopers in JVM tests. |
| **State & Dependency Interaction Assertions** | 25% | Asserts observable `StateFlow` values; verifies dependency call counts and arguments without introspecting private state or methods. | Testing private methods via reflection; relying on MockK `verify(exactly = 1)` for internal implementation details rather than state. |
| **Deterministic Asynchronous Testing** | 25% | Tests Scenarios A through D with zero real-time delays; uses `CompletableDeferred` to prove UI publication is independent of background completion. | Using `delay(1000)` or `Thread.sleep()`; tests that pass locally but fail on CI due to thread starvation. |
| **Test Isolation & Dependency Substitution** | 15% | Uses handwritten predictable fakes that allow controlled suspension; keeps test setup isolated per test run. | Over-reliance on brittle mock setups with hardcoded `coEvery { ... } returns ...` that break on refactoring. |
| **Trade-Off Reasoning & Assessment Answers** | 15% | Thoroughly articulates structured concurrency, virtual time skipping, hot vs cold flow collection, and `SupervisorJob` cancellation boundaries. | Superficial answers merely listing API names (`runTest`, `advanceUntilIdle`) without explaining mechanics. |

---

## 2. Senior Interview Assessment — Model Answers

### Question 1: Why is the `runBlocking` + `delay(1000)` test unreliable?

```kotlin
@Test
fun `loads user successfully`() = runBlocking {
    viewModel.loadUser()
    delay(1000)
    assertEquals(expectedUser, viewModel.state.value.user)
}
```

#### Flaws:
1. **Wall-Clock Dependency & CI Flakiness:**
   `runBlocking` paired with `delay(1000)` relies on physical wall-clock time. On an overloaded CI runner with limited CPU cores and high thread contention, executing `viewModel.loadUser()` across thread boundaries may take 1050ms. The assertion executes prematurely at 1000ms and fails.
2. **Artificial Test Suite Bloat:**
   If a test suite contains 200 coroutine tests each executing `delay(1000)`, the unit test suite takes over 3 minutes to run.
3. **No Control Over the Coroutine Dispatcher:**
   `viewModelScope` uses `Dispatchers.Main.immediate`. Without setting a `TestDispatcher`, `runBlocking` does not intercept `viewModelScope` launches, leading to unhandled thread scheduling races or `Looper not mocked` exceptions.
4. **Hides Concurrency Bugs:**
   An arbitrary delay waits for *everything* to settle, masking race conditions, missing cancellation handlers, and uncoordinated state transitions that would fail in production.

---

### Question 2: How would you redesign it using coroutine testing tools?

```kotlin
@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    @Test
    fun `loads user successfully`() = runTest {
        val fakeRepo = FakeUserRepository(initialUser = expectedUser)
        val viewModel = AuthViewModel(userRepository = fakeRepo)

        viewModel.loadUser()
        
        // Advances the test scheduler virtual clock until all scheduled coroutines finish
        advanceUntilIdle()

        assertEquals(expectedUser, viewModel.state.value.user)
    }
}
```

#### Key Improvements:
- **`runTest`**: Creates a virtual `TestScope`. Virtual time advances instantly without thread blocking.
- **`StandardTestDispatcher`**: Coroutines are enqueued deterministically. Calling `advanceUntilIdle()` flushes the queue without guesswork.
- **Zero Flakiness**: The test runs in milliseconds and produces identical results regardless of hardware performance.

---

### Question 3: How would you test one-off effects (`Flow<UiEffect>`) without making assumptions about execution timing?

One-off effects (like navigation, snackbars, or toasts) are typically emitted via a `Channel` or `SharedFlow`. Unlike `StateFlow`, they do not hold a current replay value. If collected after emission, the event is permanently lost.

#### Recommended Solutions:

#### Approach A: Using Turbine (Industry Standard)
Turbine allows asserting flow emissions in a synchronous, step-by-step DSL:
```kotlin
@Test
fun `emits navigation effect on login success`() = runTest {
    viewModel.effects.test {
        viewModel.onLoginClicked()
        assertEquals(UiEffect.NavigateToHome, awaitItem())
        expectNoEvents()
    }
}
```

#### Approach B: BackgroundScope Collection (Native Coroutines Test API)
Launch a collector inside `backgroundScope` before triggering the action:
```kotlin
@Test
fun `emits navigation effect on login success`() = runTest {
    val receivedEffects = mutableListOf<UiEffect>()
    
    // Launch collection in backgroundScope: automatically cancelled when runTest finishes
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
        viewModel.effects.toList(receivedEffects)
    }

    viewModel.onLoginClicked()

    assertEquals(listOf(UiEffect.NavigateToHome), receivedEffects)
}
```

---

### Question 4: How would you verify that a failed coroutine doesn't unintentionally cancel unrelated ViewModel operations?

#### The Problem:
In standard coroutines, if a child coroutine fails with an unhandled exception, it cancels its parent job, which in turn cancels all sibling coroutines.

#### The Architectural Solution:
`viewModelScope` is built with a `SupervisorJob`:
```kotlin
val viewModelScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
```
In a `SupervisorJob`, failure of a child does not propagate to siblings or the parent scope.

#### Test Verification:
Launch two concurrent operations—one that throws an exception, and one that completes normally. Verify that the second operation completes and updates state:
```kotlin
@Test
fun `failing analytics call does not cancel user profile loading`() = runTest {
    fakeAnalytics.shouldThrow = true
    fakeUserRepo.userToReturn = expectedUser

    viewModel.refreshScreen()
    advanceUntilIdle()

    // Assert that despite analytics failing, user profile was successfully loaded
    assertEquals(expectedUser, viewModel.state.value.user)
}
```

---

### Question 5: When would you use a fake instead of a mocking framework?

| Criterion | Handwritten Fakes (Recommended for Core Domains) | Mocking Frameworks (MockK / Mockito) |
| :--- | :--- | :--- |
| **Refactoring Resilience** | High. Renaming methods or changing internal call order does not break tests as long as public contract holds. | Low. Tests often break if internal method calls or order change (`coVerify { api.callA() before api.callB() }`). |
| **Stateful Behavior** | Easy to model in-memory state (e.g. `FakeAuthRepository` that stores and clears users). | Difficult and verbose. Requires chaining complex `coEvery { ... } answers { ... }`. |
| **Controlled Concurrency** | Trivial. You can inject a `CompletableDeferred` directly to simulate network latency or suspension gates (as in Scenario D). | Verbose and error-prone when coordinating multi-step coroutine suspensions. |
| **Reusability** | A single `FakeUserRepository` can be shared across 50 test classes across features. | Mock definitions are duplicated across test files. |
| **When to Use Mocks** | When faking a massive third-party API or SDK with 100 methods where writing an in-memory implementation is impractical. | For leaf-node external dependencies or verifying fire-and-forget logging. |

---

## 3. Deliverable Checklist Verification

- [x] Four tests covering Scenarios A–D in [AuthViewModelTest.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-01-testing-coroutines/src/test/presentation/AuthViewModelTest.kt).
- [x] Reusable [MainDispatcherRule.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-01-testing-coroutines/src/test/presentation/MainDispatcherRule.kt).
- [x] Controlled suspend fakes in [AuthFakes.kt](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-01-testing-coroutines/src/test/presentation/fakes/AuthFakes.kt).
- [x] Architectural strategy in [coroutine-testing-strategy.md](file:///home/kwan-ai/Documents/github/personal/weekly-senior-android-practice/session-01-testing-coroutines/docs/architecture/coroutine-testing-strategy.md).
