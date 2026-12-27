# Session 7 Brief — Android Performance Engineering

**Title:** Android Performance Engineering: Profiling, Memory, Startup, and Rendering  
**Level:** Advanced (Performance Engineering) — Session 7 / 12

## Objective

Develop the ability to diagnose Android performance problems systematically, identify their root causes using profiling tools, and implement optimizations that produce measurable improvements.

## Scenario & Baseline Observations

Production inventory application reported as increasingly slow after several minutes of use:

| Metric | Observed Baseline |
| :--- | :---: |
| Cold startup | **3.8 s** |
| Initial memory (after dashboard) | **145 MB** |
| Memory after repeated navigation | **310 MB** |
| Slow frames during inventory scrolling | **18%** |

Additional observations:
- Dashboard initialization creates several repositories and SDK clients.
- Inventory screen loads 2,000 products.
- Product images are transformed during scrolling.
- Search triggers requests on every keystroke.
- A singleton analytics manager registers Activity callbacks.
- Database queries sometimes execute on the main thread.

## Tasks

- **Task A — Prioritize the investigation:** Top 5 issues with likely root cause, tool, expected evidence, and proposed optimization.
- **Task B — Startup optimization:** Classify dependency graph init, DB init, analytics init, remote config fetch, initial dashboard data retrieval, and image cache init (before first frame vs deferred vs lazy).
- **Task C — Memory investigation:** Procedure for diagnosing 145 MB → 310 MB (reproduce, heap dumps, retained object comparison, ownership chains, cache vs leak, verification).
- **Task D — Compose and rendering:** Refactor `InventoryScreen` removing `expensiveImageTransformation` from composition; cover stable keys, image loading/caching, recomposition, and lazy list performance.
- **Task E — Measurable acceptance criteria:** At least 4 criteria with measurement methodology and baseline comparison.

## Interview Assessment

Large multi-million-user app with startup regressions across 3 releases, ANRs, post-navigation memory growth, device-dependent scroll variance, and unmeasured optimizations.

Present a **first 30-day Performance Owner strategy** covering:
1. Trustworthy performance baseline
2. Prioritization across startup, memory, rendering, and network
3. ANR investigation
4. Memory leak identification and fixes
5. Compose rendering measurement
6. CI performance benchmarks
7. Future regression prevention
8. Communicating improvements to engineering leadership
9. Additional challenge: Approving/rejecting replacing Kotlin data classes with primitive arrays.

## Evaluation Rubric

| Assessment Area | Weight |
| :--- | :---: |
| Performance investigation and prioritization | 20% |
| Startup optimization | 15% |
| Memory profiling and leak diagnosis | 20% |
| Compose rendering optimization | 15% |
| Benchmarking and measurement | 15% |
| Performance regression prevention | 10% |
| Engineering trade-off reasoning | 5% |
| **Total** | **100%** |

Passing target: **80%**.
