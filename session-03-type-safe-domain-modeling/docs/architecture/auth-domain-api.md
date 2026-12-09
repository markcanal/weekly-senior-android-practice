# Architecture Decision Record: Type-Safe Authentication Domain API

**Status:** Accepted  
**Session:** Senior Android Developer Practice — Session 3 of 12  
**Focus:** Type-Safe Domain Modeling, Kotlin Variance, Invariants, and API Contracts  

---

## 1. Architectural Context & Motivation

In multi-module Android architectures, the domain layer serves as the pure business core of the application. It dictates the behavioral contracts that the presentation layer observes and the data layer implements.

A common anti-pattern in Android domain design is **"primitive obsession"** combined with **"permissive typing"**—such as passing generic `String`s for IDs and emails, or returning loose types like `DomainResult<User?>` for operations where a user is strictly required. Permissive typing forces downstream consumers (ViewModels, UI Composables) to write defensive boilerplate (`user ?: return`, `if (result.data != null)`) to handle impossible business states.

This document establishes the architecture for a robust, type-safe authentication domain API.

---

## 2. Core Design Decisions & Trade-Offs

### Decision 1: Explicit Semantic Types via Kotlin Value Classes (`@JvmInline value class`)

#### Rationale:
Both user identifiers and email addresses are fundamentally strings. When modeled as plain `String`s:
```kotlin
fun loadUser(userId: String, email: String)
```
Callers can easily swap the arguments at the call site without any compiler diagnostic:
```kotlin
loadUser(user.email, user.id) // Compiles, but causes subtle runtime bugs or silent DB lookup misses
```

By wrapping them into `@JvmInline value class UserId` and `EmailAddress`, the Kotlin compiler statically prevents parameter interchange.

#### Invariant Enforcement:
A value class alone does not guarantee validity (e.g. `UserId("")` is still an instance of `UserId`). We enforce invariants through:
1. `init { require(...) }` in the primary constructor to forbid illegal instances.
2. A companion smart constructor `createOrNull(raw: String)` for non-throwing validation from user input forms.

#### Trade-Offs & Boxing Considerations:
- **Zero-allocation benefit:** In monomorphic call sites where the value class is passed directly to functions expecting `UserId`, the JVM represents it directly as an unboxed `java.lang.String`.
- **Boxing penalty:** If stored in generic collections (e.g., `List<UserId>`) or assigned to an interface (`Any`), the JVM wraps it in an object instance. However, domain boundary arguments operate predominantly on direct values, making the performance overhead negligible compared to the architectural safety gains.

---

### Decision 2: Operation-Specific Return Types (`DomainResult<User>` vs `DomainResult<User?>` vs `SignInResult`)

Rather than forcing every repository method into a single generic envelope, each operation's return type matches its true business semantics:

| Method | Return Type | Business Justification |
| :--- | :--- | :--- |
| `signInEmailPassword(...)` | `DomainResult<User>` | Authenticating with credentials either establishes a valid user session or fails. Returning `DomainResult<User?>` would introduce an invalid state: *"The sign-in succeeded, but there is no user."* |
| `signInWithGoogle()` | `SignInResult` | Interactive federated OAuth can be **Cancelled** by the user (closing the dialog). Cancellation is an intentional user interaction, NOT a system failure or an error. A dedicated 3-branch sealed interface (`Success`, `Cancelled`, `Failure`) models this cleanly. |
| `getCurrentUser()` | `DomainResult<User?>` | Checking active session legitimately returns `null` if the user is unauthenticated. This is a valid state, not an error. A `Failure` is reserved for technical errors (e.g., Android Keystore crypto corruption or disk read errors). |
| `signOut()` | `DomainResult<Unit>` | Operation either succeeds or fails. No meaningful data payload is returned. |

---

### Decision 3: Covariant Result Hierarchy (`DomainResult<out T>`)

```kotlin
sealed interface DomainResult<out T> {
    data class Success<out T>(val data: T) : DomainResult<T>
    data class Failure(val error: DomainError) : DomainResult<Nothing>
}
```

#### Why `out T` (Covariance)?
`DomainResult` is a producer of `T`; it never accepts `T` as an argument in its public interface. 
By marking `T` with `out`:
- `DomainResult<Nothing>` is a valid subtype of `DomainResult<User>`, `DomainResult<String>`, and any other `DomainResult<T>`.
- `Failure` can inherit from `DomainResult<Nothing>`.
- A single, generic `DomainResult.Failure` can be returned across all repository functions without needing to fabricate dummy `User` instances or pass unused generic type parameters.

---

### Decision 4: Strict Error Boundary & Anti-Corruption in Data Layer

Domain models must never leak third-party infrastructure SDKs:
- `:core:domain` has **zero** dependencies on Firebase, Google Credential Manager, or Android framework classes.
- `:core:data` implements `AuthRepository` and acts as an **Anti-Corruption Layer (ACL)**.
- Infrastructure exceptions (`FirebaseAuthInvalidCredentialsException`, `SocketTimeoutException`, `IOException`) are caught and mapped into pure domain types (`AuthError.InvalidCredentials`, `AuthError.Network`).

---

## 3. Reviewer Assessment: Pull Request Review of `ApiResult<T>`

### The PR Code Under Review:
```kotlin
data class ApiResult<T>(
    val success: Boolean,
    val data: T?,
    val error: String?
)

// Usage:
if (result.success) {
    result.data?.let {
        updateUser(it)
    }
} else {
    showError(result.error ?: "Unknown error")
}
```

### Senior Engineer Review Findings:

#### 1. Invalid State Combinations
`ApiResult<T>` has 3 independent nullable/boolean fields, creating $2 \times 2 \times 2 = 8$ potential states:
1. `success = true, data = User, error = null` (Valid Success)
2. `success = false, data = null, error = "Invalid password"` (Valid Failure)
3. `success = true, data = null, error = null` (**Illegal:** Succeeded, but no data exists. UI silently hangs or does nothing!)
4. `success = true, data = User, error = "Timeout"` (**Contradictory:** Succeeded, but has an error. Which one is true?)
5. `success = false, data = User, error = "Error"` (**Contradictory:** Failed, but contains a User.)
6. `success = false, data = null, error = null` (**Illegal:** Failed, but has no error message; UI displays fallback "Unknown error".)
7. `success = true, data = null, error = "Error"` (**Illegal & Contradictory**)
8. `success = false, data = User, error = null` (**Illegal & Contradictory**)

6 out of 8 possible representations are **invalid or ambiguous states**.

#### 2. Why `success = true + data = null` Is Highly Problematic
In the caller's code:
```kotlin
if (result.success) {
    result.data?.let { updateUser(it) }
}
```
If `result.success` is `true` but `result.data` is `null`, the `let` block is skipped entirely, the `else` block is never reached, and the application fails silently. The user is left on a frozen loading screen with no feedback.

#### 3. Sealed Interface vs Data Class
Replace `ApiResult<T>` with a sealed interface:
- **Exhaustiveness:** The compiler forces callers to handle all cases in a `when` statement. If a new outcome is introduced, compilation fails until all call sites adapt.
- **Smart Casting:** Once checked via `is Result.Success`, the compiler automatically casts `result` to access `data` without safe-call operators (`?.`) or bang-bang operators (`!!`).
- **Memory efficiency:** No need to store 3 references in every instance; a `Success` only holds `data`, and a `Failure` only holds `error`.

#### 4. Defending Against the Teammate's Argument: "Sealed classes are unnecessary boilerplate"

| Aspect | Teammate's Proposal (`Boolean + Nullables`) | Sealed Hierarchy Approach |
| :--- | :--- | :--- |
| **Boilerplate** | Less declaration syntax initially. | 6-10 lines of interface declarations. |
| **Defensive Code** | Requires null checks, elvis operators, and fallback defaults (`?: "Unknown"`) at **every call site**. | Zero defensive null checks at call sites. Compiler guarantees types. |
| **Compiler Verification** | None. Missing failure branches or forgotten data checks compile silently. | Compile-time exhaustiveness checking. |
| **Refactoring Safety** | Adding a state (e.g. 2FA required, Session Expired) requires adding more nullable fields, multiplying invalid combinations. | Adding a new branch immediately flags every affected screen at build time. |

**Verdict:** The slight boilerplate in declaring a sealed hierarchy is paid once at the definition site, whereas `Boolean + Nullables` imposes cognitive overhead, defensive code, and bug risks across **every single consumer** across the lifetime of the application.
