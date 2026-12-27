Weekly Senior Android Practice — Session 1
Testing coroutine-driven ViewModels
Focus: Unit testing StateFlow, viewModelScope, and suspend dependencies.

Difficulty: Intermediate → Senior
Objective: Demonstrate that you can test asynchronous Android presentation logic deterministically, without relying on timing assumptions.

This session builds on the BaseViewModel, StateFlow, and authentication-related code you've previously been working with.
1. Core concepts
Testing coroutine-driven ViewModels requires more than checking whether a function returns the expected value.

You need to verify that:
1. State transitions happen correctly.
2. Asynchronous operations are handled deterministically.
3. Dependencies are invoked under the correct conditions.
4. Coroutine execution and cancellation behave as expected.
5. Tests don't depend on real delays, network access, or Android framework behavior.
Important concepts
Concept	Purpose
runTest	Executes coroutine tests using a controlled test scheduler.
StandardTestDispatcher	Gives you control over when coroutines execute.
advanceUntilIdle()	Advances scheduled coroutine work until no tasks remain.
Dispatchers.setMain()	Replaces the Main dispatcher for ViewModel unit tests.
StateFlow assertions	Verify observable state rather than private implementation details.
Fake dependencies	Provide predictable behavior without depending on external systems.


Senior-level consideration: A passing test is not necessarily a good test. It should verify observable behavior, remain deterministic, and avoid coupling itself to implementation details.
2. Practical exercise
Let's use the authentication logic you've previously shared:
private fun getCurrentUser() {
    launch {
        val user = getCurrentUserUseCase(NoParams)

        updateState { state ->
            state.copy(currentUser = user)
        }

        if (user != null) {
            pushTokenProvider.getToken()?.let { token ->
                registerTokenUseCase(token)
            }
        }
    }
}

Assume:
- launch executes inside viewModelScope.
- getCurrentUserUseCase is a suspend operation.
- pushTokenProvider.getToken() is suspendable.
- registerTokenUseCase is suspendable.
- Your ViewModel exposes a StateFlow containing currentUser.
Your task: Write unit tests
Create a test class for the ViewModel and cover these scenarios.

Test A — No authenticated user

Given:
- getCurrentUserUseCase returns null.
Expected behavior:
- currentUser remains null.
- The push token provider is not called.
- Token registration is not called.
Test B — Authenticated user without a push token

Given:
- getCurrentUserUseCase returns a valid user.
- pushTokenProvider.getToken() returns null.
Expected behavior:
- The ViewModel publishes the authenticated user.
- Token registration is not called.
Test C — Authenticated user with a push token

Given:
- getCurrentUserUseCase returns a valid user.
- pushTokenProvider.getToken() returns a valid token.
Expected behavior:
- The ViewModel publishes the authenticated user.
- The token is passed to registerTokenUseCase.
Test D — State publication should not wait for token registration

This is the more interesting scenario.

Given:
- getCurrentUserUseCase returns a valid user.
- The token provider returns a valid token.
- registerTokenUseCase is deliberately suspended using a CompletableDeferred.
Expected behavior:
- The authenticated user becomes observable through StateFlow even while token registration remains suspended.
This tests whether you understand the distinction between publishing UI state and completing subsequent background work.
Technical constraints
Your implementation must:
- Use runTest.
- Handle the Main dispatcher correctly.
- Avoid Thread.sleep() and arbitrary delay() calls.
- Use fakes or mocks for dependencies.
- Avoid testing private methods directly.
- Assert observable behavior through the ViewModel's public API.
You can use MockK, Mockito, or handwritten fakes.
3. Senior-level assessment question
Imagine your ViewModel exposes:
val state: StateFlow<UiState>
val effects: Flow<UiEffect>

Internally, it launches several concurrent coroutines using viewModelScope.

A developer writes this test:
@Test
fun `loads user successfully`() = runBlocking {
    viewModel.loadUser()

    delay(1000)

    assertEquals(expectedUser, viewModel.state.value.user)
}

The test passes locally but occasionally fails in CI.

Explain:
1. Why is this test unreliable?
2. How would you redesign it using coroutine testing tools?
3. How would you test one-off effects without making assumptions about execution timing?
4. How would you verify that a failed coroutine doesn't unintentionally cancel unrelated ViewModel operations?
5. When would you use a fake instead of a mocking framework?
I expect you to explain the engineering reasoning, not just list API names.
4. Weekly deliverable
By the end of this practice session, produce:

A ViewModel unit test suite containing:
- Four tests covering scenarios A–D.
- A dispatcher rule or equivalent test setup.
- At least one fake dependency or controlled suspend operation.
- A short explanation of why your tests are deterministic.
Suggested structure:
src/test/
└── presentation/
    ├── MainDispatcherRule.kt
    └── AuthViewModelTest.kt

You don't need to build a complete application. Focus on test quality.
5. Evaluation criteria
Keep this section for checking your work after attempting the exercise.
Assessment area	Weight
Correct coroutine test setup and dispatcher management	20%
Correct state and dependency interaction assertions	25%
Deterministic asynchronous testing	25%
Appropriate test isolation and dependency substitution	15%
Explanation of design decisions and trade-offs	15%
Total	100%


What distinguishes a senior-level answer?
A strong submission should demonstrate that you understand:
- Why runBlocking is not an appropriate default for testing ViewModel coroutine behavior.
- Why arbitrary delays are fragile.
- How coroutine scheduling affects assertions.
- Why observable behavior is more important than private method execution.
- How structured concurrency and exception propagation affect test design.
- How to isolate asynchronous work without hiding real concurrency problems.
Passing target: 80%.

A score above 90% requires not only correct tests but also sound explanations of the trade-offs.
6. Recommended reference
The official Android documentation is useful for checking your test setup:
- Android: Testing Kotlin coroutines
- Android: Test your app's architecture
Your assignment
Start with the four unit tests. Then answer the senior-level assessment question in your own words.

Don't optimize for finishing quickly. Optimize for explaining why your solution is correct.

Share your implementation and reasoning here. I'll review it as a Senior Android Developer technical assessment, identify weaknesses, challenge questionable design decisions, and give you a score with specific improvement recommendations.

