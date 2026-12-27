# Contributing & Session Conventions

This repository is structured as a consistent 12-week Senior Android engineering lab. When adding a new session or submitting a solution, follow these conventions.

## Standard Session Directory Layout

```text
session-XX-short-topic/
├── README.md                        # Concise standardized overview & links
├── docs/
│   ├── session-brief.md             # Original prompt / problem statement & rubric
│   ├── architecture/ (or testing/)  # Primary ADR / technical strategy deliverable
│   └── reviewer-and-solutions.md    # Interview answers, pitfalls, review checklist
└── ...                              # Reference Kotlin implementations & tests
```

## Standardized Session `README.md` Sections

1. Title, level, and session number (`Session X of 12`)
2. Concise objective quote
3. Status table (`Learning Status`, `Assessment Status`, `Build / Test Verification`)
4. Deliverables & Structure with relative links
5. What You Should Be Able to Defend (4–6 bullet takeaways)
6. Key References

## Verification & Honesty Policy

- Never mark a session as `Passed` simply because reference code was committed.
- Never claim tests passed unless they were actually executed via Gradle or a compiler.
- Record static-review findings and pending build verification transparently in [docs/PROGRESS.md](docs/PROGRESS.md).

## Updating Progress

Whenever a session is added or assessed, update:
1. [docs/ROADMAP.md](docs/ROADMAP.md)
2. [docs/PROGRESS.md](docs/PROGRESS.md)
3. Root [README.md](README.md)
