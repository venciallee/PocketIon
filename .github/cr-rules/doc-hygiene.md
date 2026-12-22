# Documentation Hygiene Review Rules (`DOC-*`)

Deterministic checks (`verify_doc_hygiene.py`) already catch broken links, stale terms, directory trees, forbidden plan filenames, and line caps. Focus only on semantic drift or code-mirroring introduced by this PR:

- **`DOC-STALE-001` (`P1`)**: Flag doc claims that factually contradict this PR's code, build config, workflow triggers, or UI labels.
- **`DOC-CODE-001` (`P1`)**: Flag prose restating source structures, APIs, or PR design plans that belong in the PR description or Issue.
- **`DOC-DUP-001` (`P1`)**: Flag conflicting numbers/policies or verbatim rule duplication across `AGENTS.md`, `.agents/skills/`, `.github/cr-rules/`, and `.github/workflows/`.

Do not flag human-readable setup in `README.md`, legal/store docs (`PRIVACY.md`, `LICENSE`, `NOTICE`), external console runbooks, or concise non-enforceable engineering invariants.
