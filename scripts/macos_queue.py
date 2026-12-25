#!/usr/bin/env python3
"""Keeps the macOS runner queue clean (macos-queue.yml).

  retry          Re-queue macOS checks that GitHub dropped because no runner was free.
  cancel-merged  Cancel the macOS checks of a merged PR that are still waiting for a runner.
  no-runner      Print "true" when nothing but the lack of a runner went wrong so far in a run.
"""
from __future__ import annotations

import argparse
import contextlib
import datetime as dt
import io
import json
import os
import subprocess
import sys
from typing import Any, Callable
from urllib.parse import quote, urlencode

GITHUB_REPO = os.environ.get("GITHUB_REPOSITORY", "venciallee/PocketIon")
RETRIED = ("batch-e2e.yml", "macos-xcode-verify.yml", "kmp-verify.yml", "watchos-e2e.yml")
PR_CHECKS = ("macos-xcode-verify.yml", "kmp-verify.yml", "watchos-e2e.yml", "ios-duo-e2e.yml")
# The last job of batch-e2e.yml only sums up the others, so its own failure is no further cause.
VERDICT_JOB = "Sync Regression Issue"
MAX_ATTEMPTS = 10
RETRY_WINDOW = dt.timedelta(hours=24)

Api = Callable[..., Any]


def github(path: str, method: str = "GET") -> Any:
    command = ["gh", "api", "-X", method, f"repos/{GITHUB_REPO}/{path}"]
    result = subprocess.run(command, capture_output=True, text=True, timeout=60)
    if result.returncode != 0:
        raise RuntimeError(f"{method} {path}: {result.stderr.strip()}")
    return json.loads(result.stdout) if result.stdout.strip() else {}


def is_macos(job: dict[str, Any]) -> bool:
    return any(label.startswith(("macos", "xcode")) for label in job["labels"])


def was_dropped(jobs: list[dict[str, Any]]) -> bool:
    """True when the run failed only because macOS jobs never got a runner."""
    unsuccessful = [
        job for job in jobs
        if job["conclusion"] not in ("success", "skipped", "neutral") and not job["name"].endswith(VERDICT_JOB)
    ]
    return bool(unsuccessful) and all(
        job["conclusion"] == "cancelled" and is_macos(job) and not job.get("runner_id") for job in unsuccessful
    )


def why_outdated(run: dict[str, Any], workflow: str, api: Api) -> str | None:
    """The reason why nobody needs this run any more, or None."""
    branch, event = run["head_branch"], run["event"]
    query = urlencode({"branch": branch, "event": event, "per_page": 1})
    newest = api(f"actions/workflows/{workflow}/runs?{query}")["workflow_runs"]
    if newest and newest[0]["id"] != run["id"]:
        return "a newer run exists"
    if event == "pull_request":
        owner = run["head_repository"]["owner"]["login"]
        pulls = api(f"pulls?{urlencode({'state': 'open', 'head': f'{owner}:{branch}'})}")
        if not any(pull["head"]["sha"] == run["head_sha"] for pull in pulls):
            return "its PR is closed or has newer commits"
        return None
    refs = api(f"git/matching-refs/heads/{quote(branch)}")
    tip = next((ref["object"]["sha"] for ref in refs if ref["ref"] == f"refs/heads/{branch}"), None)
    if tip is None:
        return "its branch is gone"
    # Someone asked for a manual run of that very commit. Newer commits on main bring a batch of their own.
    if event != "workflow_dispatch" and tip != run["head_sha"]:
        return "its branch has newer commits"
    return None


def retry(api: Api = github) -> int:
    since = (dt.datetime.now(dt.timezone.utc) - RETRY_WINDOW).strftime("%Y-%m-%dT%H:%M:%SZ")
    errors = 0
    for workflow in RETRIED:
        # A run without a runner ends as "failure"; one stopped by a person or a newer push as "cancelled".
        query = urlencode({"status": "failure", "created": f">={since}", "per_page": 50})
        for run in api(f"actions/workflows/{workflow}/runs?{query}")["workflow_runs"]:
            label = f"{workflow} run {run['id']} on {run['head_branch']}, attempt {run['run_attempt']}"
            if not was_dropped(api(f"actions/runs/{run['id']}/jobs?per_page=100")["jobs"]):
                continue
            reason = why_outdated(run, workflow, api)
            if reason:
                print(f"Left alone, {reason}: {label}")
            elif run["run_attempt"] >= MAX_ATTEMPTS:
                print(f"::warning::Gave up, still no macOS runner: {label}")
            else:
                errors += not post(f"actions/runs/{run['id']}/rerun-failed-jobs", "Re-queued", label, api)
    return 1 if errors else 0


def no_runner(run_id: str, api: Api = github) -> int:
    print("true" if was_dropped(api(f"actions/runs/{run_id}/jobs?per_page=100")["jobs"]) else "false")
    return 0


def cancel_merged(branch: str, sha: str, api: Api = github) -> int:
    errors = 0
    for run in api(f"actions/runs?{urlencode({'head_sha': sha, 'per_page': 100})}")["workflow_runs"]:
        workflow = run["path"].split("@")[0].rsplit("/", 1)[-1]
        if workflow not in PR_CHECKS or run["head_branch"] != branch or run["status"] == "completed":
            continue
        label = f"{workflow} run {run['id']}"
        jobs = api(f"actions/runs/{run['id']}/jobs?per_page=100")["jobs"]
        if any(is_macos(job) and job.get("runner_id") for job in jobs):
            print(f"Left alone, it already has a macOS runner: {label}")
        else:
            errors += not post(f"actions/runs/{run['id']}/cancel", "Cancelled", label, api)
    return 1 if errors else 0


def post(path: str, done: str, label: str, api: Api) -> bool:
    try:
        api(path, "POST")
    except RuntimeError as exc:
        # The run can end or restart between the look and the call; the other runs still get their turn.
        print(f"::error::{label}: {exc}")
        return False
    print(f"::notice::{done}: {label}")
    return True


def run_self_test() -> int:
    def job(conclusion: str | None, runner: int = 0, label: str = "xcode-27", name: str = "Tests") -> dict[str, Any]:
        return {"name": name, "conclusion": conclusion, "runner_id": runner, "labels": [label]}

    plan = job("success", 5, "ubuntu-latest")
    dropped = [plan, job("cancelled"), job("skipped", label="macos-26")]
    assert was_dropped(dropped)
    assert not was_dropped([plan, job("failure", 9)]), "a failed test is not retried"
    assert not was_dropped([plan, job("cancelled"), job("failure", 9)]), "nor when another job was dropped"
    assert not was_dropped([plan, job("cancelled", 9)]), "a job stopped on its runner is not retried"
    assert not was_dropped([plan])
    for conclusion in (None, "failure"):  # while the verdict job runs, and after it
        verdict = job(conclusion, 7, "ubuntu-latest", "Record Scoped Green Marker & Sync Regression Issue")
        assert was_dropped([*dropped, verdict])
        assert not was_dropped([plan, job("failure", 9), verdict]) and not was_dropped([plan, verdict])

    base = {
        "id": 1, "head_branch": "fix/a b", "head_sha": "new", "event": "pull_request", "run_attempt": 1,
        "status": "queued", "path": ".github/workflows/macos-xcode-verify.yml",
        "head_repository": {"owner": {"login": "me"}},
    }

    def calls(action: Callable[[Api], int], run: dict[str, Any], jobs: list[dict[str, Any]], newest: int = 1,
              tip: str = "new", refs: tuple[str, ...] = (), broken: bool = False) -> tuple[int, list[str]]:
        posted: list[str] = []

        def api(path: str, method: str = "GET") -> Any:
            if method == "POST":
                posted.append(path)
                if broken:
                    raise RuntimeError("409")
                return {}
            if "/jobs" in path:
                return {"jobs": jobs}
            if path.startswith("pulls?"):
                return [{"head": {"sha": tip}}]
            if path.startswith("git/"):
                assert " " not in path
                return [{"ref": f"refs/heads/{ref}", "object": {"sha": tip}} for ref in refs]
            if "status=failure" in path:
                return {"workflow_runs": [run] if RETRIED[0] in path else []}
            if "per_page=1&" in path or path.endswith("per_page=1"):
                return {"workflow_runs": [{"id": newest}]}
            return {"workflow_runs": [run]}

        # Swallow the ::notice:: and ::error:: lines, or CI would show them as real ones.
        with contextlib.redirect_stdout(io.StringIO()):
            return action(api), posted

    again = (0, ["actions/runs/1/rerun-failed-jobs"])
    assert calls(retry, base, dropped) == again
    assert calls(retry, base, [plan, job("failure", 9)]) == (0, [])
    assert calls(retry, base, dropped, newest=2) == (0, []), "a newer run replaces it"
    assert calls(retry, base, dropped, tip="newer") == (0, []), "an old commit is not retried"
    assert calls(retry, {**base, "run_attempt": MAX_ATTEMPTS}, dropped) == (0, [])
    manual = {**base, "event": "workflow_dispatch"}
    assert calls(retry, manual, dropped, refs=("fix/a b",)) == again
    assert calls(retry, manual, dropped, refs=("fix/a b-2",)) == (0, []), "a deleted branch is not retried"
    assert calls(retry, manual, dropped, tip="newer", refs=("fix/a b",)) == again, "a release run keeps its commit"
    pushed = {**base, "event": "push"}
    assert calls(retry, pushed, dropped, refs=("fix/a b",)) == again
    assert calls(retry, pushed, dropped, tip="newer", refs=("fix/a b",)) == (0, []), "the next batch covers it"
    assert calls(retry, base, dropped, broken=True)[0] == 1, "a refused re-run must show"

    def merged(api: Api) -> int:
        return cancel_merged("fix/a b", "new", api)

    waiting = [plan, job(None)]
    assert calls(merged, base, waiting) == (0, ["actions/runs/1/cancel"])
    assert calls(merged, base, [plan, job(None, 9)]) == (0, []), "a check that already runs may finish"
    assert calls(merged, {**base, "status": "completed"}, waiting) == (0, [])
    assert calls(merged, {**base, "head_branch": "main"}, waiting) == (0, [])
    assert calls(merged, {**base, "path": ".github/workflows/batch-e2e.yml"}, waiting) == (0, [])
    print("macos_queue self-test PASSED")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--self-test", action="store_true")
    commands = parser.add_subparsers(dest="command")
    commands.add_parser("retry")
    commands.add_parser("no-runner").add_argument("--run-id", required=True)
    cancel = commands.add_parser("cancel-merged")
    cancel.add_argument("--branch", required=True)
    cancel.add_argument("--sha", required=True)
    args = parser.parse_args()
    if args.self_test:
        return run_self_test()
    if args.command == "retry":
        return retry()
    if args.command == "no-runner":
        return no_runner(args.run_id)
    if args.command == "cancel-merged":
        return cancel_merged(args.branch, args.sha)
    parser.error("choose a command or --self-test")


if __name__ == "__main__":
    sys.exit(main())
