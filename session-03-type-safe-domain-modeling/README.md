# Senior Android Developer Practice — Session 3 of 12

**Advanced Kotlin: Type-Safe Domain Modeling and API Design**  
*(Advanced) (Kotlin) Session 3 / 12*

> **Objective:** Design Kotlin APIs that make invalid states unrepresentable, communicate business semantics through sealed hierarchies and inline value classes, and isolate infrastructure SDKs behind explicit error boundaries.

---

## Status

| Dimension | Status |
| :--- | :--- |
| Learning Status | Material available |
| Assessment Status | Not assessed |
| Build / Test Verification | Static review completed (audit flagged `catch (e: Throwable)` in sample ACL — see [PROGRESS.md](../docs/PROGRESS.md)) |

---

## Deliverables & Structure

- **Session Brief (Original Prompt):** [session-brief.md](docs/session-brief.md)
- **Architecture Design Doc (Primary Deliverable):** [auth-domain-api.md](docs/architecture/auth-domain-api.md)
- **Senior Reviewer Guide & Assessment Solutions:** [reviewer-and-solutions.md](docs/reviewer-and-solutions.md)
- **Reference Implementation & Tests:**
  - `core/domain/auth/` — [UserId.kt](core/domain/auth/model/UserId.kt), [EmailAddress.kt](core/domain/auth/model/EmailAddress.kt), [User.kt](core/domain/auth/model/User.kt), [DomainResult.kt](core/domain/auth/result/DomainResult.kt), [DomainError.kt](core/domain/auth/result/DomainError.kt), [SignInResult.kt](core/domain/auth/result/SignInResult.kt), [AuthRepository.kt](core/domain/auth/repository/AuthRepository.kt), [SignInConsumer.kt](core/domain/auth/consumer/SignInConsumer.kt)
  - `core/data/auth/` — [FirebaseAuthRepositoryImpl.kt](core/data/auth/FirebaseAuthRepositoryImpl.kt)
  - `test/core/domain/auth/` — [AuthDomainTest.kt](test/core/domain/auth/AuthDomainTest.kt)

## What You Should Be Able to Defend

1. Why `DomainResult<User>`, `DomainResult<User?>`, and `SignInResult` communicate distinct business contracts.
2. Why `out T` covariance lets `DomainResult.Failure : DomainResult<Nothing>` satisfy any `DomainResult<T>`.
3. Why `@JvmInline value class` prevents parameter mix-ups but still requires explicit invariant enforcement.
4. How anti-corruption layers map Firebase/SDK exceptions without leaking SDK types into `:core:domain`.
5. Why `data class ApiResult<T>(success, data?, error?)` permits impossible states.

## Key References

- [Kotlin — Sealed classes and interfaces](https://kotlinlang.org/docs/sealed-classes.html)
- [Kotlin — Inline value classes](https://kotlinlang.org/docs/inline-classes.html)
- [Kotlin — Generics and variance](https://kotlinlang.org/docs/generics.html)
- [Android Developers — Data layer and repositories](https://developer.android.com/topic/architecture/data-layer)
