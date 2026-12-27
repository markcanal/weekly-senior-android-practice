# Senior Android Assessment Rubric

Every session in this repository is scored against both a session-specific rubric (in each session's `docs/session-brief.md`) and these cross-cutting senior engineering criteria.

## Scoring Thresholds

| Score | Interpretation |
| :---: | :--- |
| **< 70%** | Requires foundational revision before advancing |
| **70% – 79%** | Requires improvement; address specific architectural or testing gaps |
| **80% – 89%** | **Pass** — meets Senior Android Developer practice target |
| **90% – 100%** | **Strong Pass** — correct implementation *plus* clear, evidence-backed trade-off reasoning |

## Cross-Cutting Evaluation Dimensions

1. **Correctness & Edge Cases** — Handles failure states, empty states, concurrency races, cancellation (`CancellationException`), and process death accurately.
2. **Architectural Boundaries** — Respects module direction (`:feature` never depends on `:data` / `:core:network`), keeps `:domain` platform-agnostic, and isolates third-party SDKs behind anti-corruption layers.
3. **Testability & Determinism** — Tests verify observable behavior at the lowest meaningful level without `Thread.sleep`, real delays, or unnecessary over-mocking.
4. **Engineering Trade-Offs** — Explains *why* an approach was chosen, when a simpler alternative is better, and what costs are accepted.
5. **Communication & Review Readiness** — ADRs, KDoc, and PR-style explanations are concise, accurate, and defensible in a senior technical interview.

## Marking a Session as Passed

A session moves to **`Passed`** in [PROGRESS.md](PROGRESS.md) only when:

- You have completed the exercise independently (without copying the reference solution first).
- Your code compiles cleanly (or is reviewed line-by-line where platform APIs are mocked).
- You can defend the design decisions and answer the session's interview questions in your own words.
