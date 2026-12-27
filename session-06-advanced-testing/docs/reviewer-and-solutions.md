# Session 6 — Senior Reviewer Guide & Assessment Solutions

This guide accompanies [inventory-testing-strategy.md](testing/inventory-testing-strategy.md) and provides structured answers to the 35-module interview assessment plus code review criteria.

---

## 1. Interview Assessment Answers (35-Module Team)

### Q1. Why is line coverage insufficient as a measure of quality?
- Line coverage measures **execution**, not **verification**. A test with no assertions (or overly permissive mocks) can hit 100% of lines while verifying zero invariants.
- It rewards testing trivial boilerplate (getters, DTOs, mappers) while completely missing high-risk interactions (SQL transactions, offline queue recovery, race conditions, coroutine cancellation, migrations).
- Under Goodhart's Law, when teams are judged by coverage %, they write brittle, implementation-coupled tests that slow down refactoring without catching production bugs.

### Q2. How would you identify missing test coverage at architectural boundaries?
- Map critical production incidents (escaped bugs) back to boundary crossings: ViewModel↔UseCase, Repository↔Room, Repository↔Remote API, DB schema `vN→vN+1`, WorkManager↔Repository.
- Audit test doubles: any test suite where *every* repository is mocked leaves the real data boundary completely unverified.
- Build a boundary checklist per feature: contract tests for each repository implementation, transaction/migration tests for each Room table, parity tests where online and offline paths share business rules, and cancellation tests for async pipelines.

### Q3. Which tests should run on every PR vs scheduled CI pipelines?
- **Every PR (< 5 min):** Pure JVM unit tests, repository contract tests, Konsist/ArchUnit boundary rules, Gradle dependency guards, Detekt/Lint, API compatibility dumps — scoped to affected modules with build cache enabled.
- **Merge queue (< 12 min):** Full unit + Room migration tests + JVM Compose screenshot tests + minimal critical-path E2E smoke test.
- **Nightly / Release:** Full emulator/device-matrix E2E suite, fault-injection sync tests, Macrobenchmark startup/scroll tests, and oldest-supported-version upgrade migrations.

### Q4. How would you reduce flaky instrumentation tests?
- **Shift down the pyramid:** Replace UI tests that only validate business logic or layout states with JVM unit tests and Paparazzi/Roborazzi screenshot tests.
- **Quarantine & track:** Move known flakes out of the blocking PR gate immediately with an owner + SLA so developers keep trusting CI.
- **Eliminate root causes:** Replace `Thread.sleep` / polling with idling resources or deterministic fakes, inject `Clock` and `CoroutineDispatcher`, wipe DB/DataStore between tests, and disable animations on test devices.
- **Isolate external systems:** Use MockWebServer or deterministic local fakes — never live staging APIs in PR tests.

### Q5. How would you test Room database migrations?
- Set `exportSchema = true` in Room so every version produces a committed JSON schema under `schemas/`.
- Write `MigrationTestHelper` instrumentation/Robolectric tests that create the DB at version `N`, insert representative rows (including edge values: nulls, unicode, empty strings, legacy enum strings), run migrations `N -> N+1`, and validate schema **and** migrated data integrity.
- Add at least one chained test (`oldestSupportedVersion -> latestVersion`) to catch compound migration mistakes.

### Q6. How would you introduce repository contract tests?
- Start with the **highest-defect repositories** (e.g., Inventory, Auth, Payments), not a big-bang rewrite.
- Extract an abstract JUnit base class (`InventoryRepositoryContractTest`) defining `abstract fun createSubject(): InventoryRepository` plus helper fixtures.
- Implement concrete subclasses running the exact same suite against both `FakeInventoryRepository` and the real `OfflineFirstInventoryRepository` (backed by in-memory Room + fake remote API).
- Now feature unit tests can trust that the fake behaves identically to production!

### Q7. How would you prevent architecture violations automatically?
- Enforce JVM-only Gradle plugin for `:domain:*` modules (compiler enforces zero Android imports).
- Add a Gradle convention-plugin check blocking `:feature:* -> :data:*` or `:feature:* -> :core:network`.
- Run Konsist/ArchUnit rules in PR CI checking package visibility (`internal` impls), `CancellationException` rethrowing, and DI injection rules.
- Keep violations in an explicit allowlist baseline that can only *shrink* (ratchet pattern), so legacy modules don't block incremental adoption.

### Q8. How would you measure whether the testing strategy improves production reliability?
- Track **escaped defects** (especially sync, persistence, and migration bugs) per release.
- Track **crash-free users/sessions** before and after app upgrades (migration safety).
- Track **flaky rate** (% of PRs requiring re-run due to unrelated test failures) and **CI feedback latency (p50/p95)**.
- Track **false-green / false-red rates**: bugs caught in PR vs bugs discovered in production or nightly runs.

### Additional Challenge: 72% → 90% Line Coverage in One Month
**Decision:** Do **not** accept 90% line coverage as the primary objective.  
**Engineering rationale:**
- Raising coverage 18 percentage points in 4 weeks incentivizes low-value tests on trivial getters/DTOs and heavy mocking — directly worsening the exact problems the team has (passing unit tests with production integration failures, slower CI, harder refactors).
- **Proposed alternative commitment:**
  1. Require 100% contract-test coverage on the top 3 defect-prone repositories (Inventory, Sync, Auth).
  2. Enforce Room migration tests on every schema change going forward + backfill the latest 2 migrations.
  3. Block new `:feature -> :network` dependencies with an automated Gradle check and migrate 2 existing violations per sprint.
  4. Cut PR flaky failure rate by 50% and keep PR CI under 5–10 minutes.
  5. Track coverage strictly as a **diagnostic signal on newly changed critical code** (e.g., diff coverage for domain/data logic), not as a repo-wide KPI.

---

## 2. Common Pitfalls Checklist (Code Review)

- [ ] Swallowing `CancellationException` in `catch (e: Exception)` or `runCatching { ... }` inside `suspend` functions.
- [ ] Running `updateStock` and writing the pending sync record in *two separate* DB operations instead of one atomic transaction.
- [ ] Using `UnconfinedTestDispatcher` as a band-aid to hide missing `advanceUntilIdle()` or ordering bugs.
- [ ] Using mocks for `InventoryRepository` in every ViewModel test so fake/real drift goes undetected.
- [ ] Calling `System.currentTimeMillis()` or `Instant.now()` directly inside backoff/staleness logic instead of injecting a `Clock`.
- [ ] Asserting `list.first()` instead of looking up by domain ID.
- [ ] Sharing mutable `Fake*` instances across tests without resetting state in `@Before`.
