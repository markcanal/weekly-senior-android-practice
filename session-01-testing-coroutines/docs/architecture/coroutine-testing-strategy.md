# Coroutine Testing Strategy for Android ViewModels

**Session:** Senior Android Developer Practice — Session 1 of 12  
**Focus:** Deterministic Testing of `StateFlow`, `viewModelScope`, and Suspend Dependencies  

---

## 1. Architectural Principles of Coroutine Testing

Testing asynchronous code in Android presentation layers has historically been fraught with flakiness when teams resort to wall-clock timeouts (`Thread.sleep()`, `delay(1000)`). A senior Android engineer treats asynchronous testing as **deterministic scheduling verification**, not probabilistic timing.

```mermaid
flowchart LR
    subgraph TestEnvironment["Test Environment (Virtual Time)"]
        TestScheduler["TestScheduler (Clock: 0ms)"]
        TestDispatcher["StandardTestDispatcher"]
        TestScheduler --> TestDispatcher
    end

    subgraph ViewModelExecution["ViewModel Scope (Dispatchers.Main)"]
        VM["AuthViewModel"]
        Job1["Coroutine 1: Fetch User"]
        Job2["Coroutine 2: Push Token"]
    end

    TestDispatcher -.->|"Replaces Main via MainDispatcherRule"| VM
    VM --> Job1
    Job1 -->|"Suspends at Gate"| FakeDep["FakeRegisterTokenUseCase"]
    TestScheduler -->|"advanceUntilIdle()"| VM
```

---

## 2. Core Coroutine Testing Tools

### 1. `runTest` vs `runBlocking`
- `runBlocking`: Blocks the current test thread until the coroutine and all children finish. It uses actual **wall-clock time**. If code contains `delay(5000)`, the test physically sleeps for 5 seconds. Furthermore, `runBlocking` has no concept of virtual time control or coroutine task skipping.
- `runTest`: Creates a `TestScope` backed by a `TestScheduler`. All calls to `delay()` automatically skip virtual time without real-world waiting. It also automatically checks for uncaught coroutine exceptions and active child jobs at test completion.

### 2. `StandardTestDispatcher` vs `UnconfinedTestDispatcher`
- `StandardTestDispatcher`: Enqueues new coroutines into a queue. Coroutines do not execute immediately when launched; they wait until the test explicitly calls `advanceUntilIdle()`, `advanceTimeBy()`, or `runCurrent()`. This offers full control over step-by-step interleaving.
- `UnconfinedTestDispatcher`: Executes newly launched coroutines eagerly until their first suspension point. Useful for simple tests where intermediate queue inspection is not needed, but can mask subtle ordering and concurrency bugs.

### 3. `MainDispatcherRule`
Because Android's `Dispatchers.Main` relies on the Android OS `Looper.getMainLooper()`, standard JVM unit tests throw an `IllegalStateException` unless `Dispatchers.setMain()` is called. Encapsulating this in a reusable JUnit `TestWatcher` guarantees clean setup and teardown (`resetMain()`) across all tests.

---

## 3. Practical Exercise: State vs Background Decoupling (Scenario D)

A critical architectural pitfall in Android development is tying UI state updates to non-critical background synchronization.

In `AuthViewModel`:
```kotlin
fun loadCurrentUser() {
    viewModelScope.launch {
        val user = getCurrentUserUseCase(NoParams)
        _state.update { it.copy(currentUser = user) }

        if (user != null) {
            pushTokenProvider.getToken()?.let { token ->
                registerTokenUseCase(token)
            }
        }
    }
}
```

### The Architectural Contract:
1. The UI must render the authenticated profile immediately after `getCurrentUserUseCase` succeeds.
2. Even if push token registration is delayed, queued, or running on a slow connection, the user must never be blocked on a loading screen.

### Deterministic Test Verification:
By providing a `CompletableDeferred<Unit>()` inside `FakeRegisterTokenUseCase`:
1. The test triggers `viewModel.loadCurrentUser()`.
2. Calling `advanceUntilIdle()` advances the virtual scheduler until `registerTokenUseCase` suspends on `suspensionGate.await()`.
3. The test asserts that `viewModel.state.value.currentUser` is already populated.
4. Calling `suspensionGate.complete(Unit)` and `advanceUntilIdle()` verifies subsequent background completion cleanly.
