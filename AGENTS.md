## Architecture & Factory Stack

Pinned baseline: `mattiasgreen/base@9d60119` (`jvm25-vanilla-es6` factory stack).

- **FCIS + Hexagonal + Humble Shell Law (~100% Pure Core)** is non-negotiable. See `CODING_STANDARDS.md` for judgement-call rules and `GLOSSARY.md` / `docs/adr/` for canonical domain language and decisions.
- Keep `AGENTS.md` short; offload deterministic rules to mechanical Ring 1–3 gates (ArchUnit including the Outward Humble Shell Guard, Spotless, static analysis, frontend checks, mutation testing on `core/`).

## Agent skills

### Issue tracker

Local markdown files under `.scratch/`. See `docs/agents/issue-tracker.md`.

### Triage labels

Default five canonical roles (`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`). See `docs/agents/triage-labels.md`.

### Domain docs

Single-context (`GLOSSARY.md` + `docs/adr/` at the repo root). See `docs/agents/domain.md`.
