# Inventory Testing Strategy

**Primary Deliverable — Session 6: Advanced Android Testing**

## 1. Hypothetical Defects Targeted

This strategy addresses five hypothetical production defects described in the Session 6 brief (not verified issues in any existing production app):

1. Product quantities sometimes display outdated values.
2. Offline search behaves differently from online search.
3. Stock updates occasionally appear successful but are not persisted.
4. UI tests pass despite synchronization defects.
5. Tests sometimes fail depending on execution order.

## 2. Expanded Testing Matrix

| Feature | Unit Testing (JVM) | Contract / Integration (Fake + Real Room) | UI Testing (Compose / E2E — Proposed) | Negative & Regression Scenarios |
| :--- | :--- | :--- | :--- | :--- |
| **View products** | `VM-01`–`VM-03`: loading, empty, error state mapping | `CT-01`, `CT-02`, `IT-01`, `IT-02`: remote fetch → Room persistence; offline cached read | Render list, loading shimmer, empty message, offline banner | Empty DB offline; remote failure keeps cache (`IT-02`); stale refresh skipped (`IT-14`, `IT-16`, `IT-17`, `IT-25`, `IT-26`) |
| **Search products** | `normalizeSearchQuery` trimming/lowercasing/whitespace | `CT-10`, `IT-15`: identical normalized matching online vs offline for same local dataset | Typing query updates list; "no matches" empty state | Extra whitespace, mixed case, blank query, empty results |
| **Update stock** | `CT-05` (`VM-04`), `CT-05b` (`DomainValidationTest`), `VM-05`, `VM-07`, `VM-08`, `VM-12` | `CT-03`, `CT-04`, `CT-08`, `CT-09`, `IT-03`–`IT-05`: atomic write + rollback | Validation error on negative input; local accepted confirmation | Negative raw input blocked pre-repo (`VM-04`); unknown product (`CT-04`); mid-transaction SQLite failure rolls back both tables (`IT-05`) |
| **Low-stock warnings** | `Product.isLowStock` boundary (`<= threshold`) | `CT-06`, `CT-07`: reactive Room Flow emissions crossing threshold down & up | Warning badge & accessibility label | At-threshold vs threshold+1; restock removes warning |
| **Offline access** | ViewModel offline/pending UI state (`VM-05`) | `IT-02`, `IT-03`, `IT-12`: file-backed DB close/reopen retains pending operations | Cached list remains usable with offline indicator | First-launch empty cache; abandoned `IN_PROGRESS` recovery (`IT-12`, `IT-22`) |
| **Synchronization** | `VM-06`, `VM-09`–`VM-11` | `IT-06`–`IT-11`, `IT-13`, `IT-18`–`IT-24`, `IT-28`, `RES-01`–`RES-03`, `SCHED-01` | Pending / blocked / conflict indicator & manual retry action | Lost ACK dedup (`IT-11`), equal-timestamp FIFO (`IT-20`), head blocking (`IT-21`), older ACK (`IT-23`), concurrent claim (`IT-18`, `IT-28`), cancel (`IT-24`) |

### Why Not Test Everything at Every Level?

- **Domain invariants** (`Quantity(-1)`) run in microseconds on pure JVM — testing them via Room or Compose adds noise and latency without extra confidence.
- **SQL transactions, foreign keys, indexes, and migrations** *cannot* be proved by mocked repositories or UI tests using in-memory fakes — they require real SQLite (`Room` via Robolectric + Android instrumentation).
- **UI tests** should verify rendering, accessibility, and user wiring on top of fast fakes rather than re-testing retry math or SQLite rollback (that is why UI tests can stay green while sync breaks!).

## 3. Execution Runtime Matrix

| Guarantee | Tested Runtime | Evidence |
| :--- | :--- | :--- |
| Domain invariants & raw validation | Pure JVM (`:core:domain`) | `DomainValidationTest` |
| ViewModel state & determinism | JVM (`:feature:inventory`, Hilt-free) | `InventoryViewModelTest` (`VM-01`–`VM-12`) |
| Repository parity (Fake vs Room) | JVM + Robolectric (`:testing:integration`) | `FakeInventoryRepositoryContractTest`, `RoomInventoryRepositoryContractTest` |
| Real SQLite transactions, rollback, FIFO, concurrency | Robolectric + Room (`:testing:integration`) | `OfflineSyncIntegrationTest`, `SyncConcurrencyAndReconciliationTest` |
| File-backed DB reopen durability | Robolectric + temp SQLite file | `IT-12` *(storage durability, NOT OS process kill)* |
| Room v1 → v2 migration & schema validation | Robolectric + `MigrationTestHelper` & `androidTest` | `InventoryMigrationRobolectricTest` + `InventoryMigrationInstrumentedTest` |
| Server idempotency, 409 conflicts, lost ACKs | Simulated remote contract | `FakeInventoryRemoteDataSource` *(not a real backend)* |
| Architecture boundaries (JVM + Android debug/release) | Gradle + TestKit | `verifyArchitectureBoundaries`, `ArchitectureVerificationTest` |

## 4. Quality Measurement Beyond Line Coverage

Line coverage measures **execution**, not **verification**. A test suite can hit 90%+ lines with permissive mocks while missing transaction rollback, migration bugs, and lost-ACK duplicates.

| Metric | Purpose | Type |
| :--- | :--- | :--- |
| Escaped defects by boundary (sync, stale cache, migration) | Measures real production protection | Outcome (leading indicator of test gaps) |
| Defects caught pre-release | Tracks shift-left effectiveness | Outcome |
| Test failure reproducibility & flaky rate | Measures CI trust (< 1% proposed target) | Reliability |
| CI feedback duration (PR fast lane p50/p95) | Protects developer velocity | Velocity |
| Critical workflow / boundary coverage (contracts + migrations) | Tracks real risk coverage | Structural |
| Test maintenance cost (unrelated test edits per refactor) | Flags over-mocking / brittle tests | Health |
| Diff/line coverage | Diagnostic signal on *new* critical logic only | Supporting metric |

*Honesty note:* No baseline production metrics are fabricated here. Targets above are proposed benchmarks to measure after establishing real team baselines.
