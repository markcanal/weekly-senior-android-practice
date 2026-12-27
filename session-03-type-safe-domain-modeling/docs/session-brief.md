# Senior Android Developer Practice — Session 3 of 12
## Advanced Kotlin: Type-safe domain modeling and API design

**(Advanced) (Kotlin) Session 3 / 12**

### Today's objective
Design Kotlin APIs that make invalid states harder to represent, communicate business meaning through types, and provide predictable contracts to other layers.

Last session covered module boundaries. Today we're going deeper into what those modules should actually expose.

We'll use authentication as the practical example, building on the repository API you've previously worked with.

---

### 1. Core concepts

#### A. Model business outcomes explicitly
Consider this API:
```kotlin
interface AuthRepository {
    suspend fun signInWithGoogle(): DomainResult<User?>
    suspend fun signInEmailPassword(
        params: SignInParams
    ): DomainResult<User?>
}
```
The problem isn't necessarily that it compiles or doesn't work. The question is whether its types accurately express its contract.

What does `User?` mean?
1. A successful login returned a user.
2. Login succeeded, but no user was returned.
3. There is no authenticated user.
4. Something went wrong.

These are different situations, and your API should distinguish them appropriately.
For example, signing in successfully should normally guarantee a user, whereas looking up the current user may legitimately return no user.

A possible design:
```kotlin
interface AuthRepository {
    suspend fun signInEmailPassword(
        params: SignInParams
    ): DomainResult<User>

    suspend fun signInWithGoogle(): SignInResult

    suspend fun getCurrentUser(): DomainResult<User?>

    suspend fun signOut(): DomainResult<Unit>
}
```
Notice that different operations can have different result types because their business semantics differ.

#### B. Sealed interfaces for controlled states
A sealed hierarchy makes the possible outcomes explicit.
```kotlin
sealed interface SignInResult {
    data class Success(
        val user: User
    ) : SignInResult

    data object Cancelled : SignInResult

    data class Failure(
        val error: AuthError
    ) : SignInResult
}
```
Consumers can handle all known outcomes:
```kotlin
when (val result = repository.signInWithGoogle()) {
    is SignInResult.Success -> {
        // Navigate to authenticated application
    }
    SignInResult.Cancelled -> {
        // User cancelled sign-in
    }
    is SignInResult.Failure -> {
        // Handle authentication failure
    }
}
```
The compiler can help identify missing branches when handling a sealed hierarchy.

**Senior consideration:** Don't create a sealed class for every simple return value. Use it when the alternatives have meaningful behavioral or business differences.

#### C. Value classes for domain primitives
Consider:
```kotlin
data class User(
    val id: String,
    val email: String
)
```
Both values are strings. That makes accidental parameter interchange possible.
```kotlin
fun loadUser(
    userId: String,
    email: String
)
```
A stronger API uses semantic types:
```kotlin
@JvmInline
value class UserId(val value: String)

@JvmInline
value class EmailAddress(val value: String)

data class User(
    val id: UserId,
    val email: EmailAddress
)
```
Now the compiler distinguishes these values.

Value classes can provide stronger domain semantics without requiring a conventional wrapper object in every situation. Their runtime representation and boxing behavior still depend on how they are used.

**Important:** A value class alone does not guarantee valid data. You still need to enforce its invariants.

#### D. Variance and generic result types
Consider:
```kotlin
sealed interface DomainResult<out T> {
    data class Success<T>(

val data: T
    ) : DomainResult<T>

    data class Failure(
        val error: DomainError
    ) : DomainResult<Nothing>
}

Why out T?

Because the result only produces values of type T. Covariance allows a DomainResult<Nothing> to be used where a DomainResult<User> is expected.

This is useful for representing a failure without having to manufacture a meaningless value of the success type.

A senior developer should understand not just the syntax of variance, but also why a type is safe to declare covariant.
2. Practical exercise — Redesign the authentication API
(Senior-level coding challenge)

Your task is to redesign the authentication domain contract.
Business requirements
1. Successful email/password sign-in must return a valid User.
2. Successful Google sign-in must return a valid User.
3. Google sign-in cancellation is not an authentication failure.
4. Looking up the current user can legitimately return no authenticated user.
5. Invalid credentials must be distinguishable from network errors.
6. Account-disabled errors must be distinguishable from invalid credentials.
7. The domain layer must not expose Firebase, Android, or other provider-specific SDK types.
8. IDs and email addresses must not be interchangeable accidentally.
Task A — Design the types
Implement:
- UserId
- EmailAddress
- User
- DomainResult
- DomainError
- AuthError
- SignInResult
You may decide whether some of these types should be combined or separated, provided you justify the design.
Task B — Redesign the repository
Provide your complete AuthRepository interface.

Pay particular attention to the difference between:
DomainResult<User>

and:
DomainResult<User?>

Explain why each method uses its chosen return type.
Task C — Model the error boundary
Suppose your Firebase implementation receives:
- Invalid credentials.
- Network unavailable.
- Account disabled.
- Google sign-in cancelled.
- An unexpected provider exception.
Show how these are translated into your domain-level types.

Your domain module should not need to import Firebase exception classes.
Task D — Demonstrate exhaustiveness
Write a when expression that consumes your sign-in result.

Show how success, cancellation, and failure are handled separately.

Also explain what happens when a new outcome is added to your sealed hierarchy.
Task E — Explain your invariants
For your EmailAddress and UserId types, explain how invalid instances are prevented.

Do not assume that using @JvmInline automatically validates their contents.
3. Senior-level interview assessment
Imagine you are reviewing a pull request containing this implementation:
data class ApiResult<T>(
    val success: Boolean,
    val data: T?,
    val error: String?
)

And its usage:
if (result.success) {
    result.data?.let {
        updateUser(it)
    }
} else {
    showError(result.error ?: "Unknown error")
}

The implementation passes its current tests.

Assessment questions:
1. What invalid combinations can this model represent?
2. Why is success + null data + non-null error problematic?
3. Would you replace it with a sealed class, sealed interface, or something else? Why?
4. How would you distinguish expected business failures from unexpected technical failures?
5. Would you expose Throwable or provider-specific exceptions in your domain model?
6. When might a generic Result<T> be sufficient, and when would a domain-specific result be preferable?
7. How would your design affect future changes to the authentication API?
Additional challenge: Your teammate argues that a sealed result hierarchy is unnecessary boilerplate and that nullable fields plus a Boolean are easier to maintain. Defend or revise your position using concrete trade-offs.
4. Weekly deliverable
Deliverable: Type-safe authentication domain API

Suggested project structure
core/domain/
└── auth/
    ├── model/
    │   ├── User.kt
    │   ├── UserId.kt
    │   └── EmailAddress.kt
    ├── result/
    │   ├── DomainResult.kt
    │   ├── DomainError.kt
    │   └── SignInResult.kt
    └── repository/
        └── AuthRepository.kt

Weekly completion criteria:
- [ ] Implement the domain types.
- [ ] Implement the repository interface.
- [ ] Demonstrate exhaustive outcome handling.
- [ ] Write tests for value-class validation and result handling.
- [ ] Document at least three design decisions and their trade-offs.
Suggested artifact: docs/architecture/auth-domain-api.md

The deliverable should be small enough to complete in one focused practice session, but detailed enough to defend in an interview.
5. Evaluation rubric
Assessment area	Weight
Correct modeling of business outcomes	25%
Type safety and value-class invariants	20%
Kotlin sealed hierarchy and variance understanding	20%
Domain/infrastructure separation	15%
Testing and exhaustive handling	10%
Trade-off reasoning	10%
Total	100%


Target score
80%
A strong senior-level submission should demonstrate that you can design a stable API that communicates its guarantees clearly, rather than simply replacing data classes with sealed classes.
6. Expected answers and evaluation criteria
Try the challenge before revealing the guidance below.

Answer key (Attempt first)
7. Technical references
- Kotlin — Sealed classes and interfaces
- Kotlin — Inline value classes
- Kotlin — Generics and variance
- Android — Data layer and repositories
Your assessment checkpoint
Complete the authentication API redesign and the interview question before consulting the answer key.

Share your Kotlin implementation and architectural reasoning when ready. I'll review it for type safety, API clarity, correctness, testability, and unnecessary abstraction, then score it against the rubric.

Program progress: Session 3/12 completed. Next up: Jetpack Compose state management, including state ownership, unidirectional data flow, recomposition, and handling asynchronous UI effects.













