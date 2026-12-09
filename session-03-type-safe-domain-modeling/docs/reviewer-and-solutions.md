# Session 3: Senior Android Developer Technical Reviewer Guide

This guide is designed for tech leads, interviewers, and senior candidates to evaluate solutions against the **Senior Android Developer Practice — Session 3 Evaluation Rubric**.

---

## 1. Evaluation Rubric & Scoring Guide

| Assessment Area | Weight | Senior-Level Bar (Score >= 80%) | Common Junior/Mid Pitfalls |
| :--- | :---: | :--- | :--- |
| **Correct modeling of business outcomes** | 25% | - Distinguishes between `DomainResult<User>` (login) and `DomainResult<User?>` (session check).<br>- Recognizes Google Sign-In cancellation as an intentional user event, not an error. | - Using `DomainResult<User?>` for login.<br>- Treating cancellation as an `AuthError`.<br>- Using exceptions for expected domain outcomes. |
| **Type safety and value-class invariants** | 20% | - Uses `@JvmInline value class` for `UserId` and `EmailAddress`.<br>- Enforces invariants using `init` checks or companion smart constructors (`createOrNull`).<br>- Demonstrates understanding of boxing nuances. | - Using raw `String`s.<br>- Relying only on `@JvmInline` without validation.<br>- Throwing unhandled exceptions during UI typing. |
| **Kotlin sealed hierarchy and variance** | 20% | - Implements `sealed interface DomainResult<out T>`.<br>- Correctly articulates why `out T` is safe (producer role) and how `Nothing` enables polymorphic `Failure`. | - Invariance (`<T>`) requiring `Failure<T>` to carry dummy generic types.<br>- Misunderstanding contravariance vs covariance. |
| **Domain / infrastructure separation** | 15% | - `:core:domain` has zero Firebase or Android imports.<br>- Infrastructure exceptions are mapped to domain errors in the repository implementation. | - Leaking `FirebaseAuthException` into domain.<br>- Passing Android `Context` or `Intent` into domain repository. |
| **Testing and exhaustive handling** | 10% | - Verifies exhaustiveness with `when` without a lazy `else` branch.<br>- Unit tests cover value class constraints and variance assignment. | - Relying on default `else -> Unit` branches, defeating compiler exhaustiveness. |
| **Trade-off reasoning** | 10% | - Articulates concrete maintenance trade-offs between sealed results and boolean/nullable models.<br>- Defends architectural decisions during code review. | - Dogmatic answers without discussing call-site overhead, boxing, or refactoring safety. |

---

## 2. Model Answers for Assessment Tasks

### Task A & B: Domain Types and Repository
- **`UserId` and `EmailAddress`:** Value classes preventing parameter transposition (`loadUser(email, id)` fails at compile time).
- **`DomainResult<User>` vs `DomainResult<User?>`:**
  - Login operations return non-nullable `User` because login success by definition produces a valid authenticated identity.
  - Session lookup returns `User?` because "no active session" is a legitimate operational state, not an infrastructure or security failure.
- **`SignInResult`:** Provides a 3-way branch: `Success(User)`, `Cancelled`, and `Failure(AuthError)`.

### Task C: Error Boundary
- Concrete implementation in `:core:data` intercepts low-level SDK exceptions (`FirebaseAuthException`, `SocketTimeoutException`) and maps them to pure Kotlin domain error objects (`AuthError.InvalidCredentials`, `AuthError.Network`).
- `:core:domain` remains 100% agnostic of cloud providers, enabling painless migration or testing fakes.

### Task D: Exhaustiveness
- When consuming `SignInResult`, avoiding an `else` branch ensures that if the product team adds a new outcome (e.g., `SignInResult.RequiresTwoFactor(val challenge: TwoFactorChallenge)`), the compiler breaks immediately at every call site.

### Task E: Invariants
- `@JvmInline` provides zero-allocation wrapping at compile time, but **does not perform runtime validation**.
- Invariants must be enforced inside the class via `init { require(...) }` and paired with a companion `createOrNull` or `create` method returning a `Result` or `null` for safe user-input validation.

---

## 3. Pull Request Review Response Sample (for Candidate Assessment)

When reviewing a PR with:
```kotlin
data class ApiResult<T>(val success: Boolean, val data: T?, val error: String?)
```
**Recommended Senior Review Comment:**
> *"Thanks for putting this together! While this compiles and passes initial tests, using independent nullable fields alongside a boolean flag allows 6 invalid states (such as `success = true` with `data = null`, or `success = true` with a non-null `error`). When callers execute `if (result.success) { result.data?.let { ... } }`, any scenario where `data` is null silently stalls without error feedback.*
> 
> *Let's migrate this to a `sealed interface DomainResult<out T>` with `Success(val data: T)` and `Failure(val error: DomainError)`. This eliminates nullability bugs at the root, gives callers compile-time exhaustiveness in `when` expressions, and removes the need for defensive null checks throughout our presentation layer."*
