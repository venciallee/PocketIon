---
name: ship-pr
description: Automated post-implementation delivery workflow: self-review diff, run local repo and platform builds/tests, then commit, push, and open or update a GitHub PR targeting main without asking for confirmation.
---

# Automated Review, Build, Commit & PR Workflow

Activate immediately after finishing code changes and resolving all issues — do **not** pause to ask the user whether to commit, push, or open a PR.

## 1. Self-Review Diff First
Inspect `git status` and `git diff` before shipping:
- Correctness & edge cases: check error paths, concurrency/state lifecycles, and regressions.
- Cross-platform parity: verify sibling OS (`apps/ios/` vs `apps/android/`) and `shared/` match unless explicitly single-OS.
- Personal open-source policy: verify zero company names, corporate emails, internal URLs, secrets, or local scratch files.
- Fix any issue found in self-review before continuing.

## 2. Run the Automated Ship Pipeline
Execute `scripts/ship-pr.py` with a Conventional Commit title and concise summary:

```bash
python3 scripts/ship-pr.py \
  --title "<type>(<scope>): <concise summary>" \
  --summary "<what changed, root cause, and verification highlights>"
```

What the pipeline enforces automatically before touching Git/GitHub:
1. **Git safety**: refuses committing on `main` (pass `--branch <name>` to branch off `origin/main`), checks history root against `origin/main`, verifies repo-local personal Git identity, and checks `gh auth status`.
2. **Repo gates**: secret scan on added lines + `scripts/verify.py` (`spec`, `rpc`, `v233`, `compat`, UI standard, UI perf guardrails, doc hygiene).
3. **Affected local builds & tests**: auto-runs `AntigravityData` `swift test`, iOS Simulator `xcodebuild`, and Android/KMP Gradle compile/tests based on changed paths (pass `--swift-filter` or `--android-tests` for targeted suites; use `--skip-builds` only when identical builds just passed on the exact final diff).
4. **Test-gap & PR delivery**: runs `scripts/test-gap-guard.py` (add tests, or pass `--test-gap-waiver "<reason>"` only when genuinely covered), commits staged files, pushes `origin/<branch>`, creates/updates the PR via REST API, and arms GitHub native squash auto-merge (`gh pr merge --auto --squash`, opt out with `--no-auto-merge`) so the PR merges automatically once `CI Gate` is green.

## 3. When to Stop Instead of Shipping
Stop and report to the user **only** if:
- A review finding, `scripts/verify.py`, local build, or unit test fails and cannot be cleanly resolved.
- Branch history or Git identity fails safety checks (never bypass hooks or force-push).
- The user explicitly asked not to commit or open a PR for this task.

## 4. Reporting
Report the PR URL, commit SHA, key changes, and the verification summary directly. Native GitHub auto-merge waits for the required `CI Gate` status check; never bypass CI to merge before required checks are green.
