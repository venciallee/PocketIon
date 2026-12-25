#!/usr/bin/env python3
"""Adaptive Batch E2E Gatekeeper (`verification/adaptive_batch_gatekeeper.py`).

PRs use no macOS runner, so `main` is where iOS is built and tested. Every merge asks for a batch; while
one runs, `batch-e2e.yml` keeps only the newest request, so the merges in between share the next run.
Decides:
  1. Whether to run: not without a code change since the last green run, and not again after a red run
     until new code arrives.
  2. What runs: only the lanes and UI tests that the changes since the last green run need.
  3. The whole suite: on releases (`release/**`, tags `v*`/`release-*`, GitHub `release` events, or
     `workflow_dispatch` with mode=release), and when `main` has no green run to compare with.

Emits a standard `e2e_impact_planner`-compatible JSON plan (`--plan-out`), a human-readable
batch summary Markdown (`--summary-out`), and GitHub Actions outputs (`--github-output`).
"""
from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[1]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from verification import e2e_impact_planner as planner  # noqa: E402

NON_RUNTIME_DOMAINS = {
    "docs-meta",
    "verification-output",
    "cr-agent",
    "helper-scripts",
}


@dataclass(frozen=True)
class BatchCommit:
    sha: str
    timestamp: int
    subject: str
    files: tuple[str, ...]


def is_runtime_impacting_file(path: str) -> bool:
    imp = planner.classify_file(path)
    return imp["domain"] not in NON_RUNTIME_DOMAINS


def _git_output(repo_root: Path, args: list[str]) -> str | None:
    try:
        return subprocess.check_output(
            ["git", *args],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            text=True,
        )
    except Exception:
        return None


def _is_valid_ancestor(repo_root: Path, candidate_sha: str, head_ref: str) -> bool:
    if not candidate_sha:
        return False
    res = subprocess.run(
        ["git", "merge-base", "--is-ancestor", candidate_sha, head_ref],
        cwd=repo_root,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    return res.returncode == 0


def collect_commits_since(
    repo_root: Path,
    last_green_sha: str,
    head_ref: str = "HEAD",
) -> tuple[str, bool, list[BatchCommit]]:
    """Returns (head_sha, baseline_reachable, commits_newest_first)."""
    head_sha = (_git_output(repo_root, ["rev-parse", head_ref]) or "").strip()
    if not head_sha:
        return "", False, []

    if not last_green_sha or not _is_valid_ancestor(repo_root, last_green_sha, head_sha):
        return head_sha, False, []

    if last_green_sha == head_sha:
        return head_sha, True, []

    raw = _git_output(
        repo_root,
        ["log", "--first-parent", "--format=%H\x1f%ct\x1f%s", f"{last_green_sha}..{head_sha}"],
    )
    if raw is None:
        return head_sha, False, []

    commits: list[BatchCommit] = []
    for line in raw.splitlines():
        if not line.strip():
            continue
        parts = line.split("\x1f", 2)
        if len(parts) != 3:
            continue
        sha, ts_raw, subject = parts
        files_out = _git_output(
            repo_root,
            ["diff-tree", "--no-commit-id", "--name-only", "-r", "-m", "--first-parent", sha],
        ) or ""
        files = tuple(sorted({f.strip() for f in files_out.splitlines() if f.strip()}))
        commits.append(
            BatchCommit(
                sha=sha.strip(),
                timestamp=int(ts_raw.strip() or "0"),
                subject=subject.strip(),
                files=files,
            )
        )
    return head_sha, True, commits


def evaluate_batch_decision(
    *,
    head_sha: str,
    last_green_sha: str,
    last_failed_sha: str,
    baseline_reachable: bool,
    commits: list[BatchCommit],
    event_name: str = "push",
    ref: str = "refs/heads/main",
    dispatch_mode: str = "adaptive",
    code_since_failure: bool = True,
    changed_uitests: list[str] | None = None,
) -> dict[str, Any]:
    """Pure decision engine for Adaptive Batch E2E & Release Full E2E."""
    ev = (event_name or "").strip().lower()
    dm = (dispatch_mode or "adaptive").strip().lower()
    ref_s = (ref or "").strip()

    is_release = (
        ev == "release"
        or dm == "release"
        or ref_s.startswith("refs/tags/v")
        or ref_s.startswith("refs/tags/release-")
        or ref_s.startswith("refs/tags/release/")
        or ref_s.startswith("refs/heads/release/")
    )
    force_batch = ev == "workflow_dispatch" and dm == "batch"

    all_changed_files = sorted({f for c in commits for f in c.files})
    code_commits = [c for c in commits if any(is_runtime_impacting_file(f) for f in c.files)]
    code_commit_count = len(code_commits)
    total_commit_count = len(commits)

    if is_release:
        should_run = True
        trigger_tier = "release"
        reason = f"Mandatory 100% Release Full E2E triggered (event={ev or 'manual'}, ref={ref_s or 'HEAD'})"
    elif force_batch:
        should_run = True
        trigger_tier = "manual-batch"
        reason = "Manual Batch E2E requested via workflow_dispatch (mode=batch)"
    elif baseline_reachable and code_commit_count == 0:
        should_run = False
        trigger_tier = "skip-no-code-changes"
        reason = f"No code change among the {total_commit_count} commit(s) since the last green run ({last_green_sha[:8]})"
    elif last_failed_sha and (last_failed_sha == head_sha or not code_since_failure):
        should_run = False
        trigger_tier = "skip-awaiting-fix"
        reason = f"{last_failed_sha[:8]} failed, is tracked in the regression issue, and no code changed since"
    elif not baseline_reachable:
        should_run = True
        trigger_tier = "initial-baseline"
        reason = "No reachable prior green Batch E2E baseline on main — running initial full baseline"
    else:
        should_run = True
        trigger_tier = "batch"
        reason = f"{code_commit_count} code MR(s) since the last green run ({last_green_sha[:8]})"

    # Build the concrete multi-platform E2E plan when running.
    full_run = (
        is_release
        or trigger_tier == "initial-baseline"
        or (force_batch and not all_changed_files)
    )
    if full_run:
        e2e_plan = planner.build_verification_plan(
            changed_files=all_changed_files,
            force_mode="release" if is_release else "full",
            event_name=event_name,
            ref=ref,
        )
        run_ios_e2e = True
        run_android_e2e = True
        run_kmp_ios_tests = True
        run_watchos_sim = True
        run_esdd_full = True
    elif should_run:
        # Union across all MRs in the batch, also those of a red run before it.
        e2e_plan = planner.build_verification_plan(
            changed_files=all_changed_files,
            batch=True,
            changed_uitests=changed_uitests,
        )
        run_ios_e2e = e2e_plan["gates"]["needsMacOS"]
        run_android_e2e = e2e_plan["gates"]["needsAndroid"]
        run_kmp_ios_tests = e2e_plan["gates"]["runKmpIosTests"]
        run_watchos_sim = e2e_plan["gates"]["runWatchOSSim"]
        run_esdd_full = True
    else:
        e2e_plan = planner.build_verification_plan(changed_files=[], force_mode="auto")
        run_ios_e2e = False
        run_android_e2e = False
        run_kmp_ios_tests = False
        run_watchos_sim = False
        run_esdd_full = False

    return {
        "shouldRun": should_run,
        "isRelease": is_release,
        "fullRun": full_run,
        "triggerTier": trigger_tier,
        "reason": reason,
        "headSha": head_sha,
        "lastGreenSha": last_green_sha if baseline_reachable else "",
        "lastFailedSha": last_failed_sha,
        "totalCommitCount": total_commit_count,
        "codeCommitCount": code_commit_count,
        "lanes": {
            "runIosE2e": run_ios_e2e,
            "runAndroidE2e": run_android_e2e,
            "runKmpIosTests": run_kmp_ios_tests,
            "runWatchosSim": run_watchos_sim,
            "runEsddFull": run_esdd_full,
        },
        "commits": [
            {
                "sha": c.sha,
                "shortSha": c.sha[:8],
                "timestamp": c.timestamp,
                "subject": c.subject,
                "isRuntime": any(is_runtime_impacting_file(f) for f in c.files),
                "fileCount": len(c.files),
            }
            for c in commits
        ],
        "e2ePlan": e2e_plan,
    }


def render_batch_summary(decision: dict[str, Any]) -> str:
    icon = "🚀" if decision["isRelease"] else ("✅" if decision["shouldRun"] else "⏭️")
    verdict = "RUN" if decision["shouldRun"] else "SKIP / DEFER"
    lanes = decision["lanes"]
    base_label = decision["lastGreenSha"][:8] if decision["lastGreenSha"] else "(initial baseline)"

    lines = [
        f"## {icon} Adaptive Batch E2E Decision — `{verdict}` (`{decision['triggerTier']}`)",
        "",
        f"- **Reason**: {decision['reason']}",
        f"- **HEAD**: `{decision['headSha'][:8]}` | **Last Green E2E**: `{base_label}`",
        f"- **Unverified Commits Since Last Green**: `{decision['codeCommitCount']}` runtime code MR(s) (`{decision['totalCommitCount']}` total)",
        "",
    ]

    if decision["shouldRun"]:
        ui_tests = f"{len(decision['e2ePlan']['xcuitests'])}/{len(planner.ALL_XCUITESTS)}"
        lines.extend(
            [
                f"### Scheduled E2E Lanes ({'full run' if decision['fullRun'] else 'scoped to the merged changes'})",
                "",
                "| Lane | Action |",
                "| :--- | :--- |",
                f"| Fast Gates + KMP JVM + Full ESDD Headless | ✅ RUN |",
                f"| iOS Simulator XCUITest ({ui_tests}) + Live RPC | {'✅ RUN' if lanes['runIosE2e'] else '⏭️ SKIP (iOS untouched)'} |",
                f"| KMP iOS Simulator Tests + XCFramework (single macOS runner) | {'✅ RUN' if lanes['runKmpIosTests'] else '⏭️ SKIP (shared/ untouched)'} |",
                f"| Apple Watch Simulator E2E (W01–W08) | {'✅ RUN' if lanes['runWatchosSim'] else '⏭️ SKIP (Watch untouched)'} |",
                f"| Android KVM Emulator E2E + R8 Release APK/AAB + 16KB + Roborazzi | {'✅ RUN' if lanes['runAndroidE2e'] else '⏭️ SKIP (Android untouched)'} |",
                "",
            ]
        )

    commits = decision["commits"]
    if commits:
        lines.extend(
            [
                f"### MRs / Commits Included in Batch (`{len(commits)}`)",
                "",
            ]
        )
        for item in commits[:40]:
            tag = "code" if item["isRuntime"] else "docs/meta"
            lines.append(f"- `{item['shortSha']}` [{tag}] {item['subject']}")
        if len(commits) > 40:
            lines.append(f"- *...and {len(commits) - 40} more commits*")
        lines.append("")

    return "\n".join(lines)


def write_github_outputs(path: Path, decision: dict[str, Any]) -> None:
    lanes = decision["lanes"]
    kv = {
        "should_run": "true" if decision["shouldRun"] else "false",
        "is_release": "true" if decision["isRelease"] else "false",
        "full_run": "true" if decision["fullRun"] else "false",
        "trigger_tier": decision["triggerTier"],
        "head_sha": decision["headSha"],
        "last_green_sha": decision["lastGreenSha"],
        "code_commit_count": str(decision["codeCommitCount"]),
        "total_commit_count": str(decision["totalCommitCount"]),
        "run_ios_e2e": "true" if lanes["runIosE2e"] else "false",
        "run_android_e2e": "true" if lanes["runAndroidE2e"] else "false",
        "run_kmp_ios_tests": "true" if lanes["runKmpIosTests"] else "false",
        "run_watchos_sim": "true" if lanes["runWatchosSim"] else "false",
        "run_esdd_full": "true" if lanes["runEsddFull"] else "false",
    }
    with path.open("a", encoding="utf-8") as fh:
        for k, v in kv.items():
            fh.write(f"{k}={v}\n")


def run_self_tests() -> None:
    base = "a" * 40
    head = "b" * 40

    def mk_commit(idx: int, files: list[str], subject: str = "fix: demo") -> BatchCommit:
        return BatchCommit(sha=f"{idx:040x}", timestamp=0, subject=f"{subject} (#{100 + idx})", files=tuple(files))

    def batch(*commits: list[str], **kwargs: Any) -> dict[str, Any]:
        options = {"last_green_sha": base, "last_failed_sha": "", "baseline_reachable": True, **kwargs}
        return evaluate_batch_decision(
            head_sha=head, commits=[mk_commit(i, files) for i, files in enumerate(commits, start=1)], **options
        )

    ios = "apps/ios/App/ViewControllers/Automations/AutomationsViewController.swift"
    android = "apps/android/app/src/main/kotlin/MainActivity.kt"
    shared = "shared/core-domain/src/commonMain/kotlin/Store.kt"
    everything = set(planner.ALL_XCUITESTS)
    core = set(planner.CORE_XCUITESTS)

    # 1-2. Nothing merged, or only docs -> skip
    assert batch()["triggerTier"] == "skip-no-code-changes" and batch()["shouldRun"] is False
    d2 = batch(*[["README.md", "AGENTS.md"]] * 10)
    assert d2["shouldRun"] is False and d2["codeCommitCount"] == 0

    # 3. One merged code change is enough, and it runs only what it needs
    d3 = batch([ios])
    assert d3["shouldRun"] and d3["triggerTier"] == "batch" and not d3["fullRun"]
    assert d3["lanes"]["runIosE2e"] and not d3["lanes"]["runAndroidE2e"]
    assert not d3["lanes"]["runKmpIosTests"] and not d3["lanes"]["runWatchosSim"]
    assert d3["e2ePlan"]["xcuitests"] == [
        "testAutomationsCreateWithPromptDraftFlow",
        "testAutomationNewAndEditPagesSaveToTheHost",
        "testNewAutomationThatCannotBeTurnedOnSaysSo",
    ]

    # 4. Android only -> no macOS runner
    d4 = batch([android])
    assert d4["lanes"]["runAndroidE2e"] and not d4["lanes"]["runIosE2e"] and not d4["lanes"]["runKmpIosTests"]

    # 5. Merges that waited together: the union of what they need; shared/ runs inside the iPhone app
    d5 = batch([ios], [shared])
    assert set(d5["e2ePlan"]["xcuitests"]) == core | {
        "testAutomationsCreateWithPromptDraftFlow",
        "testAutomationNewAndEditPagesSaveToTheHost",
        "testNewAutomationThatCannotBeTurnedOnSaysSo",
    } < everything
    assert d5["lanes"]["runIosE2e"] and d5["lanes"]["runAndroidE2e"] and d5["lanes"]["runKmpIosTests"]
    assert batch(["apps/ios/Watch/Views/WatchSessionsListView.swift"])["lanes"]["runWatchosSim"]

    # 6. Not even the project file brings the whole suite: that one runs before a submission
    d6 = batch(["project.yml"])
    assert set(d6["e2ePlan"]["xcuitests"]) == core and not d6["fullRun"]

    # 7. After a red run -> wait for new code, also when only docs came since
    assert batch([ios], last_failed_sha=head)["triggerTier"] == "skip-awaiting-fix"
    assert batch([ios], last_failed_sha="c" * 40, code_since_failure=False)["triggerTier"] == "skip-awaiting-fix"
    assert batch([ios], last_failed_sha="c" * 40)["shouldRun"]
    assert batch([ios], last_failed_sha=head, event_name="workflow_dispatch", dispatch_mode="batch")["shouldRun"]

    # 8. A release tag ALWAYS forces 100% full E2E across all platforms, also with 0 new commits
    for release_ref in (
        "refs/tags/v2.5.0",
        "refs/tags/release-2026-12",
        "refs/tags/release-ios-v2.5.0",
        "refs/tags/release-android-v2.5.0",
    ):
        d8 = batch(last_failed_sha=head, ref=release_ref)
        assert d8["shouldRun"] is True and d8["isRelease"] is True and d8["triggerTier"] == "release", release_ref
        assert all(d8["lanes"].values()) and d8["fullRun"], release_ref
        assert set(d8["e2ePlan"]["xcuitests"]) == everything, release_ref

    # 9. No prior green run -> full baseline, but not again over a HEAD that already failed
    d9 = batch(last_green_sha="", baseline_reachable=False)
    assert d9["shouldRun"] is True and d9["triggerTier"] == "initial-baseline"
    assert all(d9["lanes"].values()) and d9["fullRun"]
    d10 = batch(last_green_sha="", baseline_reachable=False, last_failed_sha=head)
    assert d10["shouldRun"] is False and d10["triggerTier"] == "skip-awaiting-fix"

    print("✓ adaptive_batch_gatekeeper self-test PASSED (9/9 batch & release scenarios verified)")


def main() -> int:
    parser = argparse.ArgumentParser(description="Adaptive Batch E2E Gatekeeper")
    parser.add_argument("--self-test", action="store_true", help="Run deterministic self-tests")
    parser.add_argument("--last-green-sha", default="", help="SHA of last successful Batch E2E on main")
    parser.add_argument("--last-failed-sha", default="", help="SHA of last failed Batch E2E on main")
    parser.add_argument("--head", default="HEAD", help="Git head ref/SHA")
    parser.add_argument("--event-name", default=os.environ.get("GITHUB_EVENT_NAME", "push"))
    parser.add_argument("--ref", default=os.environ.get("GITHUB_REF", "refs/heads/main"))
    parser.add_argument("--dispatch-mode", default=os.environ.get("BATCH_DISPATCH_MODE", "adaptive"))
    parser.add_argument("--plan-out", default=None, help="Path to write e2e-plan.json for runners")
    parser.add_argument("--decision-out", default=None, help="Path to write full decision JSON")
    parser.add_argument("--summary-out", default=None, help="Path to write Markdown summary")
    parser.add_argument("--github-output", default=None, help="Append key=value lines to GITHUB_OUTPUT")
    parser.add_argument("--github-step-summary", default=None, help="Append Markdown summary to GITHUB_STEP_SUMMARY")
    args = parser.parse_args()

    if args.self_test:
        run_self_tests()
        return 0

    head_sha, reachable, commits = collect_commits_since(
        REPO_ROOT,
        last_green_sha=args.last_green_sha.strip(),
        head_ref=args.head,
    )
    last_failed_sha = args.last_failed_sha.strip()
    _, failure_reachable, since_failure = collect_commits_since(REPO_ROOT, last_failed_sha, args.head)
    decision = evaluate_batch_decision(
        head_sha=head_sha,
        last_green_sha=args.last_green_sha.strip(),
        last_failed_sha=last_failed_sha,
        baseline_reachable=reachable,
        commits=commits,
        event_name=args.event_name,
        ref=args.ref,
        dispatch_mode=args.dispatch_mode,
        code_since_failure=not failure_reachable
        or any(is_runtime_impacting_file(f) for c in since_failure for f in c.files),
        changed_uitests=planner.changed_uitests_in_git_diff(REPO_ROOT, args.last_green_sha.strip(), head_sha)
        if reachable
        else None,
    )

    summary_md = render_batch_summary(decision)
    print(summary_md)

    if args.plan_out:
        out_p = Path(args.plan_out)
        out_p.parent.mkdir(parents=True, exist_ok=True)
        out_p.write_text(json.dumps(decision["e2ePlan"], indent=2) + "\n", encoding="utf-8")

    if args.decision_out:
        dec_p = Path(args.decision_out)
        dec_p.parent.mkdir(parents=True, exist_ok=True)
        dec_p.write_text(json.dumps(decision, indent=2) + "\n", encoding="utf-8")

    if args.summary_out:
        sum_p = Path(args.summary_out)
        sum_p.parent.mkdir(parents=True, exist_ok=True)
        sum_p.write_text(summary_md + "\n", encoding="utf-8")

    if args.github_output:
        write_github_outputs(Path(args.github_output), decision)

    if args.github_step_summary:
        with Path(args.github_step_summary).open("a", encoding="utf-8") as fh:
            fh.write(summary_md + "\n")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
