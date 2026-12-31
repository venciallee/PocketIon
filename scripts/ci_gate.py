#!/usr/bin/env python3
"""Evaluates required PR CI workflows and publishes the single 'CI Gate' commit status.

Mirrors the single-gate pattern used by high-velocity monorepos:
  - Always requires core PR workflows (cr-agent, doc-hygiene, history-guard,
    macos-xcode-verify, test-gap-guard).
  - Dynamically requires path-filtered PR workflows (android-verify, kmp-verify,
    zizmor) whenever any changed PR file matches their on.pull_request.paths globs.
  - Fails open (requires all workflows) if the PR file list is truncated/unavailable.
  - Also waits on or fails for any other active pull_request CI workflow on head_sha.

Usage:
  python3 scripts/ci_gate.py evaluate --pr 912
  python3 scripts/ci_gate.py evaluate --sha <head_sha>
  python3 scripts/ci_gate.py evaluate --all-open
  python3 scripts/ci_gate.py --self-test
"""
from __future__ import annotations

import argparse
import contextlib
import io
import json
import os
import re
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable
from urllib.parse import urlencode

ROOT = Path(__file__).resolve().parent.parent
WORKFLOWS_DIR = ROOT / ".github" / "workflows"
GITHUB_REPO = os.environ.get("GITHUB_REPOSITORY", "venciallee/PocketIon")
STATUS_CONTEXT = "CI Gate"
MAX_DESCRIPTION_LEN = 140
MAX_PR_FILES_PAGES = 30

ALWAYS_REQUIRED_WORKFLOWS: tuple[str, ...] = (
    "cr-agent.yml",
    "doc-hygiene.yml",
    "history-guard.yml",
    "macos-xcode-verify.yml",
    "test-gap-guard.yml",
)

PATH_FILTERED_WORKFLOWS: tuple[str, ...] = (
    "android-verify.yml",
    "kmp-verify.yml",
    "zizmor.yml",
)

ALL_PR_CI_WORKFLOWS: tuple[str, ...] = ALWAYS_REQUIRED_WORKFLOWS + PATH_FILTERED_WORKFLOWS

IGNORED_WORKFLOWS: frozenset[str] = frozenset({
    "auto-enable-automerge.yml",
    "ci-gate.yml",
    "delete-merged-branch.yml",
    "macos-queue.yml",
    "upstream-reconcile.yml",
})

Api = Callable[..., Any]


@dataclass(frozen=True)
class GateVerdict:
    state: str  # "success" | "pending" | "failure"
    description: str
    expected: tuple[str, ...]
    passed: tuple[str, ...]
    pending: tuple[str, ...]
    failed: tuple[str, ...]


def github(path: str, method: str = "GET", body: dict[str, Any] | None = None) -> Any:
    command = ["gh", "api", "-X", method, f"repos/{GITHUB_REPO}/{path}"]
    stdin_text: str | None = None
    if body is not None:
        command.extend(["--input", "-"])
        stdin_text = json.dumps(body)
    result = subprocess.run(
        command,
        input=stdin_text,
        capture_output=True,
        text=True,
        timeout=60,
    )
    if result.returncode != 0:
        raise RuntimeError(f"{method} {path}: {result.stderr.strip()}")
    return json.loads(result.stdout) if result.stdout.strip() else {}


def parse_pr_paths(workflow_text: str) -> list[str]:
    """Extract `on.pull_request.paths` entries from a GitHub Actions workflow YAML."""
    lines = workflow_text.splitlines()
    in_on = False
    in_pr = False
    in_paths = False
    on_indent = -1
    pr_indent = -1
    paths_indent = -1
    patterns: list[str] = []

    for raw in lines:
        stripped = raw.strip()
        if not stripped or stripped.startswith("#"):
            continue
        indent = len(raw) - len(raw.lstrip(" "))

        if not in_on:
            if re.match(r"^on\s*:\s*$", stripped):
                in_on = True
                on_indent = indent
            continue

        if indent <= on_indent:
            break

        if not in_pr:
            if re.match(r"^pull_request\s*:\s*$", stripped):
                in_pr = True
                pr_indent = indent
            continue

        if indent <= pr_indent:
            break

        if not in_paths:
            if re.match(r"^paths\s*:\s*$", stripped):
                in_paths = True
                paths_indent = indent
            continue

        if indent <= paths_indent:
            break

        if stripped.startswith("-"):
            item = stripped[1:].strip()
            # Strip inline comments outside quotes.
            if item and item[0] in ("'", '"'):
                quote_char = item[0]
                end = item.find(quote_char, 1)
                if end != -1:
                    item = item[1:end]
            else:
                item = item.split("#", 1)[0].strip()
            if item:
                patterns.append(item)

    return patterns


def _glob_to_regex(pattern: str) -> re.Pattern[str]:
    """Convert a GitHub Actions path filter glob to an anchored regex."""
    pattern = pattern.lstrip("/")
    out: list[str] = ["^"]
    i = 0
    n = len(pattern)
    while i < n:
        ch = pattern[i]
        if ch == "*":
            if i + 1 < n and pattern[i + 1] == "*":
                if i + 2 < n and pattern[i + 2] == "/":
                    out.append("(?:.*/)?")
                    i += 3
                else:
                    out.append(".*")
                    i += 2
            else:
                out.append("[^/]*")
                i += 1
        elif ch == "?":
            out.append("[^/]")
            i += 1
        else:
            out.append(re.escape(ch))
            i += 1
    out.append("$")
    return re.compile("".join(out))


def matches_github_paths(filepath: str, patterns: list[str]) -> bool:
    """Evaluate GitHub Actions `paths:` matching (including `!` negation patterns)."""
    normalized = filepath.lstrip("/")
    matched = False
    for raw_pattern in patterns:
        if raw_pattern.startswith("!"):
            if matched and _glob_to_regex(raw_pattern[1:]).match(normalized):
                matched = False
        else:
            if not matched and _glob_to_regex(raw_pattern).match(normalized):
                matched = True
    return matched


def load_workflow_path_filters(workflows_dir: Path = WORKFLOWS_DIR) -> dict[str, list[str]]:
    filters: dict[str, list[str]] = {}
    for wf in PATH_FILTERED_WORKFLOWS:
        wf_path = workflows_dir / wf
        if not wf_path.is_file():
            raise RuntimeError(f"Missing expected workflow file: {wf_path}")
        patterns = parse_pr_paths(wf_path.read_text(encoding="utf-8"))
        if not patterns:
            raise RuntimeError(f"Workflow {wf} has no on.pull_request.paths entries")
        filters[wf] = patterns
    return filters


def expected_workflows_for_files(
    changed_files: list[str] | None,
    path_filters: dict[str, list[str]],
) -> tuple[str, ...]:
    """Compute required workflows for a PR. Fails open if changed_files is None."""
    if changed_files is None:
        return ALL_PR_CI_WORKFLOWS
    required = list(ALWAYS_REQUIRED_WORKFLOWS)
    for wf in PATH_FILTERED_WORKFLOWS:
        patterns = path_filters.get(wf, [])
        if not patterns or any(matches_github_paths(path, patterns) for path in changed_files):
            required.append(wf)
    return tuple(required)


def workflow_filename(run: dict[str, Any]) -> str:
    raw = str(run.get("path") or "")
    return raw.split("@", 1)[0].rsplit("/", 1)[-1]


def short_name(workflow: str) -> str:
    return workflow[:-4] if workflow.endswith(".yml") else workflow


def truncate_description(text: str) -> str:
    if len(text) <= MAX_DESCRIPTION_LEN:
        return text
    return text[: MAX_DESCRIPTION_LEN - 1].rstrip() + "…"


def latest_runs_by_workflow(runs: list[dict[str, Any]]) -> dict[str, dict[str, Any]]:
    latest: dict[str, dict[str, Any]] = {}
    for run in runs:
        wf = workflow_filename(run)
        if not wf or wf in IGNORED_WORKFLOWS:
            continue
        prev = latest.get(wf)
        key = (int(run.get("run_number") or 0), str(run.get("created_at") or ""), int(run.get("id") or 0))
        if prev is None:
            latest[wf] = run
            continue
        prev_key = (int(prev.get("run_number") or 0), str(prev.get("created_at") or ""), int(prev.get("id") or 0))
        if key > prev_key:
            latest[wf] = run
    return latest


def compute_verdict(
    *,
    is_draft: bool,
    expected_workflows: tuple[str, ...],
    runs: list[dict[str, Any]],
) -> GateVerdict:
    if is_draft:
        return GateVerdict(
            state="pending",
            description="Draft PR — waiting until ready for review",
            expected=expected_workflows,
            passed=(),
            pending=expected_workflows,
            failed=(),
        )

    latest = latest_runs_by_workflow(runs)
    passed: list[str] = []
    pending: list[str] = []
    failed: list[str] = []

    for wf in expected_workflows:
        run = latest.get(wf)
        if run is None:
            pending.append(wf)
            continue
        if run.get("status") != "completed":
            pending.append(wf)
            continue
        if run.get("conclusion") == "success":
            passed.append(wf)
        else:
            failed.append(wf)

    # Also enforce any extra pull_request workflow run present on head_sha.
    expected_set = set(expected_workflows)
    for wf in sorted(latest):
        if wf in expected_set:
            continue
        run = latest[wf]
        if run.get("status") != "completed":
            pending.append(wf)
        elif run.get("conclusion") not in ("success", "skipped", "neutral"):
            failed.append(wf)

    if failed:
        names = ", ".join(short_name(wf) for wf in failed)
        desc = truncate_description(f"Failed: {names}")
        state = "failure"
    elif pending:
        names = ", ".join(short_name(wf) for wf in pending)
        desc = truncate_description(f"Waiting for: {names}")
        state = "pending"
    else:
        desc = f"All {len(expected_workflows)} required CI workflows passed"
        state = "success"

    return GateVerdict(
        state=state,
        description=desc,
        expected=expected_workflows,
        passed=tuple(passed),
        pending=tuple(pending),
        failed=tuple(failed),
    )


def fetch_pr_changed_files(pr_number: int, reported_count: int | None, api: Api) -> list[str] | None:
    """Return changed file paths (including renames), or None to fail open."""
    if reported_count is not None and reported_count >= 3000:
        return None
    files: list[str] = []
    for page in range(1, MAX_PR_FILES_PAGES + 1):
        query = urlencode({"per_page": 100, "page": page})
        batch = api(f"pulls/{pr_number}/files?{query}")
        if not isinstance(batch, list):
            return None
        for entry in batch:
            filename = entry.get("filename")
            if filename:
                files.append(str(filename))
            prev = entry.get("previous_filename")
            if prev:
                files.append(str(prev))
        if len(batch) < 100:
            return files
    return None


def fetch_pr_workflow_runs(head_sha: str, api: Api) -> list[dict[str, Any]]:
    runs: list[dict[str, Any]] = []
    for page in range(1, 11):
        query = urlencode({"head_sha": head_sha, "event": "pull_request", "per_page": 100, "page": page})
        payload = api(f"actions/runs?{query}")
        batch = payload.get("workflow_runs") or []
        runs.extend(batch)
        total = int(payload.get("total_count") or len(runs))
        if len(runs) >= total or len(batch) < 100:
            break
    return runs


def current_gate_status(head_sha: str, api: Api) -> tuple[str, str] | None:
    payload = api(f"commits/{head_sha}/status?per_page=100")
    for item in payload.get("statuses") or []:
        if item.get("context") == STATUS_CONTEXT:
            return (str(item.get("state") or ""), str(item.get("description") or ""))
    return None


def build_target_url() -> str | None:
    server = os.environ.get("GITHUB_SERVER_URL")
    repo = os.environ.get("GITHUB_REPOSITORY")
    run_id = os.environ.get("GITHUB_RUN_ID")
    if server and repo and run_id:
        return f"{server}/{repo}/actions/runs/{run_id}"
    return None


def evaluate_pull(
    pull: dict[str, Any],
    *,
    path_filters: dict[str, list[str]],
    api: Api = github,
    dry_run: bool = False,
) -> GateVerdict | None:
    if pull.get("state") != "open":
        return None
    base_ref = (pull.get("base") or {}).get("ref")
    if base_ref != "main":
        return None

    pr_number = int(pull["number"])
    head_sha = str((pull.get("head") or {}).get("sha") or "")
    if not head_sha:
        return None

    is_draft = bool(pull.get("draft"))
    changed_files = None if is_draft else fetch_pr_changed_files(pr_number, pull.get("changed_files"), api)
    expected = expected_workflows_for_files(changed_files, path_filters)
    runs = [] if is_draft else fetch_pr_workflow_runs(head_sha, api)
    verdict = compute_verdict(is_draft=is_draft, expected_workflows=expected, runs=runs)

    print(
        f"PR #{pr_number} ({head_sha[:8]}): {verdict.state} — {verdict.description} "
        f"[expected={len(verdict.expected)} passed={len(verdict.passed)} "
        f"pending={len(verdict.pending)} failed={len(verdict.failed)}]"
    )

    if dry_run:
        return verdict

    existing = current_gate_status(head_sha, api)
    if existing == (verdict.state, verdict.description):
        print(f"PR #{pr_number}: '{STATUS_CONTEXT}' unchanged ({verdict.state}), skipping post.")
        return verdict

    payload: dict[str, Any] = {
        "state": verdict.state,
        "context": STATUS_CONTEXT,
        "description": verdict.description,
    }
    target_url = build_target_url()
    if target_url:
        payload["target_url"] = target_url
    api(f"statuses/{head_sha}", "POST", payload)
    print(f"PR #{pr_number}: posted '{STATUS_CONTEXT}' = {verdict.state}")
    return verdict


def list_open_main_pulls(api: Api) -> list[dict[str, Any]]:
    pulls: list[dict[str, Any]] = []
    for page in range(1, 11):
        query = urlencode({"state": "open", "base": "main", "per_page": 100, "page": page})
        batch = api(f"pulls?{query}")
        if not batch:
            break
        pulls.extend(batch)
        if len(batch) < 100:
            break
    return pulls


def evaluate_command(
    *,
    pr_number: int | None = None,
    head_sha: str | None = None,
    all_open: bool = False,
    dry_run: bool = False,
    api: Api = github,
    workflows_dir: Path = WORKFLOWS_DIR,
) -> int:
    path_filters = load_workflow_path_filters(workflows_dir)
    if pr_number is not None:
        pull = api(f"pulls/{pr_number}")
        evaluate_pull(pull, path_filters=path_filters, api=api, dry_run=dry_run)
        return 0

    pulls = list_open_main_pulls(api)
    if head_sha:
        matched = [p for p in pulls if (p.get("head") or {}).get("sha") == head_sha]
        if not matched:
            print(f"No open PR targeting main has head SHA {head_sha[:8]}; nothing to update.")
            return 0
        for pull in matched:
            evaluate_pull(pull, path_filters=path_filters, api=api, dry_run=dry_run)
        return 0

    if all_open:
        for pull in pulls:
            evaluate_pull(pull, path_filters=path_filters, api=api, dry_run=dry_run)
        return 0

    raise ValueError("Specify --pr, --sha, or --all-open")


def run_self_test() -> int:
    # 1. Verify real workflow files in this repo parse cleanly.
    for wf in ALL_PR_CI_WORKFLOWS:
        assert (WORKFLOWS_DIR / wf).is_file(), f"Missing workflow {wf}"
    real_filters = load_workflow_path_filters(WORKFLOWS_DIR)
    assert "apps/android/**" in real_filters["android-verify.yml"]
    assert "shared/**" in real_filters["kmp-verify.yml"]
    assert ".github/workflows/**" in real_filters["zizmor.yml"]

    # 2. Glob matching tests.
    assert matches_github_paths("apps/android/app/Foo.kt", ["apps/android/**"])
    assert matches_github_paths("settings.gradle.kts", ["settings.gradle.kts"])
    assert not matches_github_paths("apps/ios/App/Foo.swift", ["apps/android/**"])
    assert matches_github_paths(".github/workflows/ci-gate.yml", [".github/workflows/**"])
    assert not matches_github_paths("docs/README.md", ["docs/**", "!docs/README.md"])

    # 3. Expected workflow selection tests.
    assert expected_workflows_for_files(["apps/ios/App/Foo.swift"], real_filters) == ALWAYS_REQUIRED_WORKFLOWS
    assert expected_workflows_for_files(["apps/android/app/Foo.kt"], real_filters) == (
        *ALWAYS_REQUIRED_WORKFLOWS,
        "android-verify.yml",
    )
    assert expected_workflows_for_files(["shared/core-domain/Foo.kt"], real_filters) == (
        *ALWAYS_REQUIRED_WORKFLOWS,
        "android-verify.yml",
        "kmp-verify.yml",
    )
    assert expected_workflows_for_files([".github/workflows/ci-gate.yml"], real_filters) == (
        *ALWAYS_REQUIRED_WORKFLOWS,
        "zizmor.yml",
    )
    assert expected_workflows_for_files(None, real_filters) == ALL_PR_CI_WORKFLOWS, "fail-open must require all"

    # 4. Verdict evaluation tests.
    def mk_run(wf: str, status: str = "completed", conclusion: str | None = "success", run_no: int = 1) -> dict[str, Any]:
        return {
            "id": run_no * 10,
            "run_number": run_no,
            "created_at": f"2026-12-30T00:0{run_no}:00Z",
            "path": f".github/workflows/{wf}",
            "status": status,
            "conclusion": conclusion,
        }

    base_runs = [mk_run(wf) for wf in ALWAYS_REQUIRED_WORKFLOWS]
    v_ok = compute_verdict(is_draft=False, expected_workflows=ALWAYS_REQUIRED_WORKFLOWS, runs=base_runs)
    assert v_ok.state == "success" and "All 5 required CI workflows passed" in v_ok.description

    # Missing expected path-filtered workflow stays pending.
    expected_android = (*ALWAYS_REQUIRED_WORKFLOWS, "android-verify.yml")
    v_missing = compute_verdict(is_draft=False, expected_workflows=expected_android, runs=base_runs)
    assert v_missing.state == "pending" and "android-verify" in v_missing.description

    # Latest run supersedes earlier failure on the same SHA (e.g., after PR edit or re-run).
    v_rerun = compute_verdict(
        is_draft=False,
        expected_workflows=expected_android,
        runs=[
            *base_runs,
            mk_run("android-verify.yml", "completed", "failure", run_no=1),
            mk_run("android-verify.yml", "completed", "success", run_no=2),
        ],
    )
    assert v_rerun.state == "success"

    # Failure or cancellation fails the gate.
    v_fail = compute_verdict(
        is_draft=False,
        expected_workflows=expected_android,
        runs=[*base_runs, mk_run("android-verify.yml", "completed", "cancelled", run_no=1)],
    )
    assert v_fail.state == "failure" and "android-verify" in v_fail.description

    # Draft PR stays pending.
    v_draft = compute_verdict(is_draft=True, expected_workflows=ALWAYS_REQUIRED_WORKFLOWS, runs=base_runs)
    assert v_draft.state == "pending" and "Draft" in v_draft.description

    # Extra active pull_request workflow blocks until green; ignored workflows don't block.
    v_extra_pending = compute_verdict(
        is_draft=False,
        expected_workflows=ALWAYS_REQUIRED_WORKFLOWS,
        runs=[*base_runs, mk_run("watchos-e2e.yml", "in_progress", None), mk_run("ci-gate.yml", "in_progress", None)],
    )
    assert v_extra_pending.state == "pending" and "watchos-e2e" in v_extra_pending.description

    # 5. End-to-end API mocking: idempotency, rename matching, and SHA lookup.
    posted: list[tuple[str, dict[str, Any]]] = []
    existing_status: list[dict[str, Any]] = []

    def fake_api(path: str, method: str = "GET", body: dict[str, Any] | None = None) -> Any:
        if method == "POST":
            assert body is not None
            posted.append((path, body))
            existing_status[:] = [{"context": body["context"], "state": body["state"], "description": body["description"]}]
            return {}
        if path.startswith("pulls?"):
            return [{"number": 912, "state": "open", "draft": False, "base": {"ref": "main"}, "head": {"sha": "abc123"}, "changed_files": 1}]
        if path.startswith("pulls/912/files"):
            return [{"filename": "docs/x.md", "previous_filename": "apps/android/old.kt"}]
        if path.startswith("actions/runs?"):
            return {
                "total_count": 6,
                "workflow_runs": [*base_runs, mk_run("android-verify.yml")],
            }
        if path.startswith("commits/abc123/status"):
            return {"statuses": existing_status}
        raise AssertionError(f"Unexpected API call: {method} {path}")

    with contextlib.redirect_stdout(io.StringIO()):
        assert evaluate_command(head_sha="abc123", api=fake_api) == 0
        # Second identical run must be a no-op (idempotent).
        assert evaluate_command(head_sha="abc123", api=fake_api) == 0
        # Unknown/superseded SHA does nothing.
        assert evaluate_command(head_sha="old999", api=fake_api) == 0

    assert len(posted) == 1
    assert posted[0][0] == "statuses/abc123"
    assert posted[0][1]["context"] == STATUS_CONTEXT
    assert posted[0][1]["state"] == "success"
    assert "All 6 required CI workflows passed" == posted[0][1]["description"]

    print("ci_gate self-test PASSED")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--self-test", action="store_true", help="Run deterministic offline self-tests and exit.")
    subparsers = parser.add_subparsers(dest="command")

    eval_p = subparsers.add_parser("evaluate", help="Evaluate PR CI workflows and update 'CI Gate' commit status.")
    target = eval_p.add_mutually_exclusive_group(required=True)
    target.add_argument("--pr", type=int, help="Evaluate a specific PR number.")
    target.add_argument("--sha", help="Evaluate open PR(s) targeting main whose head SHA matches.")
    target.add_argument("--all-open", action="store_true", help="Evaluate all open PRs targeting main.")
    eval_p.add_argument("--dry-run", action="store_true", help="Compute and print verdict without posting status.")

    args = parser.parse_args()
    if args.self_test:
        return run_self_test()
    if args.command == "evaluate":
        return evaluate_command(
            pr_number=args.pr,
            head_sha=args.sha,
            all_open=args.all_open,
            dry_run=args.dry_run,
        )
    parser.error("choose a command or --self-test")


if __name__ == "__main__":
    sys.exit(main())
