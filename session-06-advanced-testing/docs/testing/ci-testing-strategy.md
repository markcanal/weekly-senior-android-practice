# CI Testing Strategy

## 1. Layered Execution Model

| Tier | Trigger | Checks Included | Target Budget |
| :--- | :--- | :--- | :---: |
| **Tier 1 — Fast PR Gate** | Every PR commit | Compilation, `verifyArchitectureBoundaries` (JVM + Android debug/release), `:core:domain:test`, `:feature:inventory:test`, `:testing:integration:test` (Fake + Room contracts, `IT-01`–`IT-28`, `RES-01`–`03`, `SCHED-01`, Robolectric migrations), `:testing:architecture:test` (TestKit negative tests + heuristics), Android Lint | < 5 min (proposed) |
| **Tier 2 — Pre-Merge / Release Gate** | Before merging schema/sync changes or cutting release | `assembleDebugAndroidTest`, `connectedDebugAndroidTest` (Android SQLite `MigrationTestHelper` + instrumentation checks), Compose screenshot tests (if added later) | 10–15 min (proposed) |
| **Tier 3 — Scheduled / Nightly** | Nightly & release candidates | Full device matrix E2E, chaos/fault-injection sync runs, chained legacy migration tests (`oldestSupported -> latest`) | 30–45 min (proposed) |

## 2. CI Reliability & Governance Rules

- **Independently executable:** Session 6 runs via `./gradlew` inside `session-06-advanced-testing/` with pinned `libs.versions.toml` and zero reliance on global machine state.
- **Actionable failure output:** Architecture checks print the exact rule ID (`[ARCH-01]`/`[ARCH-02]`/`[ARCH-03]`), module, variant classpath (`releaseCompileClasspath`), dependency chain, and remediation hint.
- **Retain reports:** Archive JUnit XML, Gradle test HTML reports, and Lint XML on failure (and on release runs).
- **Separate infra vs test failures:** Distinguish runner/emulator/network outages (`BLOCKED`) from assertion failures (`FAILED`).
- **No silent flake masking:** Never hide nondeterministic tests behind blind automatic retries or `@Ignore` without owner/expiry.
- **Honest required checks:** Do not configure root GitHub Actions to claim instrumentation or Session 1–5 tests pass when those builds aren't configured yet.

## 3. Repository Scope Note

No root `.github/workflows/` file was added or modified in the Session 6 PR (per approved scope exclusions). Adopting a root workflow is tracked separately from Session 6.
