# Senior Android Developer Practice — Session 2 of 12
## Architecture and Modularization

There are several architectural problems here.
Your assignment
Task A — Identify the problems

Identify at least four architectural issues in this graph.

Task B — Redesign the module structure

Propose a corrected module dependency graph.

Your design must explain:
- Where repository interfaces belong.
- Where repository implementations belong.
- Which module owns business logic.
- How features communicate without directly depending on each other's implementation.
- Where Hilt dependency bindings should live.
Task C — Gradle implementation

Write a representative build.gradle.kts dependency declaration for:
1. :feature:rewards
2. :data
3. :app
Use implementation and api appropriately.

Task D — Trade-off

Would you introduce separate :feature:rewards:api and :feature:rewards:impl modules?

Explain when this separation is justified and when it would be unnecessary complexity.

You may present your answer as a dependency diagram, Gradle snippets, and a short architectural explanation.
3. Senior-level interview assessment
Imagine you join an Android team with a 20-module application.

The application has these problems:
- Full builds take approximately 8 minutes.
- Feature teams frequently modify shared modules.
- A small change in a shared module causes many modules to recompile.
- Features depend on each other directly.
- Developers are reluctant to refactor because of regression risks.
Interview question:

You have been assigned to improve the architecture over the next three months.

Explain your strategy.

Your response should cover:
1. How would you identify the most problematic module dependencies?
2. How would you decide which modules deserve extraction or restructuring?
3. How would you reduce unnecessary Gradle recompilation?
4. How would you enforce dependency boundaries?
5. How would you migrate without introducing a large regression risk?
6. What measurable indicators would demonstrate that your changes were successful?
Additional challenge: Management asks you to split the application into 40 modules immediately because a competitor uses that many. How would you respond?

This is intentionally an architecture and engineering judgment question. There is no single correct module count.
4. Weekly deliverable
Create a short architecture proposal for the Rewards application.

Deliverable: Modularization proposal

Suggested artifact structure
1. Current architecture problems — identify at least four.
2. Proposed module structure — include a dependency diagram.
3. Dependency rules — explain which modules can depend on which.
4. DI strategy — explain how Hilt connects abstractions and implementations.
5. Migration strategy — propose three incremental migration steps.
6. Success metrics — specify at least three measurable outcomes.
Suggested filename

ADR-Android-Modularization.md

Keep this proposal concise. A strong two-page architecture decision is better than a complicated diagram without clear reasoning.
5. Evaluation rubric
Attempt the exercise before consulting the expected-answer criteria below.
Evaluation area	Weight
Identifying dependency violations	20%
Correct module boundaries	25%
Gradle dependency exposure decisions	15%
DI and feature communication strategy	15%
Migration and build-performance strategy	15%
Engineering trade-off reasoning	10%
Total	100%


Target score: 80%. A senior-level answer should demonstrate sound trade-offs, not just familiarity with Clean Architecture terminology.
6. Expected answers and evaluation criteria
Answer key (Spoilers)

Try the exercise first. Open this section afterward to compare your reasoning.
7. Recommended technical references
- Android Developers — Modularization
- Android Developers — Guide to app architecture
- Gradle — Best practices
- Gradle — Understanding dependency configurations
Your assessment checkpoint
For this session, I want to evaluate your architectural reasoning, not whether you can draw a familiar Clean Architecture diagram.

Submit your answers in this order:
1. Four or more problems in the original dependency graph.
2. Your redesigned module dependency graph.
3. Your three Gradle dependency declarations.
4. Your answer about API/implementation separation.
5. Your three-month architecture improvement strategy.
I'll evaluate the result against the rubric, challenge any questionable architectural decisions, and identify what you already understand versus what needs more practice.

Progress: Session 2/12 — Architecture and modularization. The next session will build on this foundation with advanced Kotlin type design and API modeling, rather than repeating coroutine testing or module-boundary exercises.
