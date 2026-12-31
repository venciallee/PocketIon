#!/usr/bin/env python3
"""Conservative automated housekeeping for bot-authored PRs and Issues.

Prevents stale bot-generated Draft PRs, superseded automation PRs, legacy RFC/Doc-Sync
issues, and completed `[Upstream]` checklists from accumulating over time while never
touching human-authored PRs/Issues or active singleton CI/Doc-Audit trackers.

Usage:
  python3 scripts/github_housekeeping.py --dry-run
  python3 scripts/github_housekeeping.py --apply
  python3 scripts/github_housekeeping.py --self-test
"""
from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Callable
from urllib.parse import quote

BOT_LOGINS = frozenset({"github-actions[bot]"})
PROTECTED_LABELS = frozenset({"keep-open", "pinned"})

LEGACY_ISSUE_TITLE_RE = re.compile(r"^\[(?:RFC|Doc-Sync)\]\s+Antigravity\s+v\d+\.\d+\.\d+\b")
UPSTREAM_ISSUE_TITLE_RE = re.compile(r"^\[Upstream\]\s+Antigravity\s+v\d+\.\d+\.\d+$")
BATCH_E2E_TITLE_PREFIX = "[CI] Batch E2E Regression"
DOC_AUDIT_TITLE_PREFIX = "[Doc-Audit]"
DOC_AUDIT_MARKER = "<!-- pocketion-doc-audit-issue -->"
UPSTREAM_TASKS_START = "<!-- pocketion:tasks -->"
UPSTREAM_TASKS_END = "<!-- /pocketion:tasks -->"
CHECKLIST_ROW_RE = re.compile(r"^- \[([ xX])\] `([0-9a-f]{12})` ", re.M)

LEGACY_SYNC_BRANCH_RE = re.compile(r"^feat/sync-antigravity-v\d+\.\d+\.\d+$")
CODEX_UPSTREAM_BRANCH_RE = re.compile(r"^(codex/upstream-\d+-tier[12])-")


@dataclass(frozen=True)
class Action:
    kind: str  # "close_pr" | "close_issue"
    number: int
    title: str
    reason: str
    comment: str
    state_reason: str = ""  # "completed" | "not_planned" (issues only)
    delete_branch: str = ""


def parse_iso8601(ts: str) -> datetime:
    cleaned = ts.strip()
    if cleaned.endswith("Z"):
        cleaned = cleaned[:-1] + "+00:00"
    dt = datetime.fromisoformat(cleaned)
    return dt if dt.tzinfo is not None else dt.replace(tzinfo=timezone.utc)


def _labels_of(item: dict[str, Any]) -> set[str]:
    return {str(lbl.get("name", "")).strip().lower() for lbl in (item.get("labels") or []) if isinstance(lbl, dict)}


def _author_login(item: dict[str, Any]) -> str:
    user = item.get("user") or {}
    return str(user.get("login", "")).strip()


def _is_protected(item: dict[str, Any]) -> bool:
    return bool(_labels_of(item) & PROTECTED_LABELS)


def _upstream_checklist_completed(body: str) -> bool:
    if UPSTREAM_TASKS_START not in body or UPSTREAM_TASKS_END not in body:
        return False
    block = body.split(UPSTREAM_TASKS_START, 1)[1].split(UPSTREAM_TASKS_END, 1)[0]
    checklist_lines = [line for line in block.splitlines() if line.startswith("- [")]
    rows = CHECKLIST_ROW_RE.findall(block)
    if not rows or len(rows) != len(checklist_lines):
        return False
    return all(flag.lower() == "x" for flag, _ in rows)


def _stream_key_for_bot_pr(pr: dict[str, Any]) -> str | None:
    head = pr.get("head") or {}
    ref = str(head.get("ref", ""))
    if LEGACY_SYNC_BRANCH_RE.fullmatch(ref):
        return "legacy-doc-sync"
    m = CODEX_UPSTREAM_BRANCH_RE.match(ref)
    if m:
        return m.group(1)
    return None


def _branch_safe_to_delete(pr: dict[str, Any], all_open_prs: list[dict[str, Any]]) -> str:
    head = pr.get("head") or {}
    base = pr.get("base") or {}
    head_repo = (head.get("repo") or {}).get("full_name")
    base_repo = (base.get("repo") or {}).get("full_name")
    head_ref = str(head.get("ref", "")).strip()
    if not head_ref or not head_repo or head_repo != base_repo:
        return ""
    if head_ref in {"main", "master"}:
        return ""
    pr_num = int(pr["number"])
    for other in all_open_prs:
        if int(other["number"]) == pr_num:
            continue
        other_base_ref = str((other.get("base") or {}).get("ref", ""))
        other_head_ref = str((other.get("head") or {}).get("ref", ""))
        other_head_repo = ((other.get("head") or {}).get("repo") or {}).get("full_name")
        if other_base_ref == head_ref:
            return ""
        if other_head_repo == head_repo and other_head_ref == head_ref:
            return ""
    return head_ref


def plan_housekeeping(
    open_prs: list[dict[str, Any]],
    open_issues: list[dict[str, Any]],
    *,
    now: datetime,
    draft_pr_days: int = 14,
    pr_days: int = 30,
    legacy_issue_days: int = 14,
    stale_issue_days: int = 45,
) -> list[Action]:
    """Compute a deterministic list of safe cleanup actions for bot-authored PRs and Issues."""
    actions: list[Action] = []
    draft_cutoff = now - timedelta(days=draft_pr_days)
    pr_cutoff = now - timedelta(days=pr_days)
    legacy_cutoff = now - timedelta(days=legacy_issue_days)
    stale_issue_cutoff = now - timedelta(days=stale_issue_days)

    # Identify newest PR per automated bot stream so superseded bot PRs close promptly.
    bot_prs = [
        pr
        for pr in open_prs
        if _author_login(pr) in BOT_LOGINS
        and not _is_protected(pr)
        and ((pr.get("head") or {}).get("repo") or {}).get("full_name")
        == ((pr.get("base") or {}).get("repo") or {}).get("full_name")
    ]
    newest_by_stream: dict[str, int] = {}
    for pr in bot_prs:
        stream = _stream_key_for_bot_pr(pr)
        if not stream:
            continue
        num = int(pr["number"])
        if stream not in newest_by_stream or num > newest_by_stream[stream]:
            newest_by_stream[stream] = num

    for pr in sorted(bot_prs, key=lambda p: int(p["number"])):
        num = int(pr["number"])
        title = str(pr.get("title", ""))
        is_draft = bool(pr.get("draft"))
        updated_at = parse_iso8601(str(pr.get("updated_at") or pr.get("created_at")))
        stream = _stream_key_for_bot_pr(pr)
        branch = _branch_safe_to_delete(pr, open_prs)

        if stream and newest_by_stream.get(stream, num) > num:
            newer = newest_by_stream[stream]
            actions.append(
                Action(
                    kind="close_pr",
                    number=num,
                    title=title,
                    reason=f"superseded by bot PR #{newer} in stream `{stream}`",
                    comment=(
                        f"Superseded by newer automated PR #{newer}. "
                        "Closing automatically via weekly repository housekeeping "
                        "(add label `keep-open` to opt out)."
                    ),
                    delete_branch=branch,
                )
            )
            continue

        if is_draft and updated_at <= draft_cutoff:
            age_days = int((now - updated_at).total_seconds() // 86400)
            actions.append(
                Action(
                    kind="close_pr",
                    number=num,
                    title=title,
                    reason=f"stale bot Draft PR ({age_days}d inactive >= {draft_pr_days}d)",
                    comment=(
                        f"No activity for {age_days} days on this automated Draft PR. "
                        "Closing automatically via weekly repository housekeeping "
                        "(reopen or add label `keep-open` if still needed)."
                    ),
                    delete_branch=branch,
                )
            )
        elif not is_draft and updated_at <= pr_cutoff:
            age_days = int((now - updated_at).total_seconds() // 86400)
            actions.append(
                Action(
                    kind="close_pr",
                    number=num,
                    title=title,
                    reason=f"stale bot PR ({age_days}d inactive >= {pr_days}d)",
                    comment=(
                        f"No activity for {age_days} days on this automated PR. "
                        "Closing automatically via weekly repository housekeeping "
                        "(reopen or add label `keep-open` if still needed)."
                    ),
                    delete_branch=branch,
                )
            )

    for iss in sorted(open_issues, key=lambda i: int(i["number"])):
        if "pull_request" in iss:
            continue
        if _author_login(iss) not in BOT_LOGINS or _is_protected(iss):
            continue

        num = int(iss["number"])
        title = str(iss.get("title", ""))
        body = str(iss.get("body") or "")
        labels = _labels_of(iss)
        updated_at = parse_iso8601(str(iss.get("updated_at") or iss.get("created_at")))

        # Active singleton trackers have dedicated auto-close workflows; never close them here.
        if title.startswith(BATCH_E2E_TITLE_PREFIX):
            continue
        if title.startswith(DOC_AUDIT_TITLE_PREFIX) or DOC_AUDIT_MARKER in body:
            continue

        # Safety net for `[Upstream]` checklists whose items are all checked off.
        if UPSTREAM_ISSUE_TITLE_RE.fullmatch(title) or "upstream-triage" in labels:
            if _upstream_checklist_completed(body):
                actions.append(
                    Action(
                        kind="close_issue",
                        number=num,
                        title=title,
                        reason="all upstream checklist tasks completed",
                        comment="All checklist tasks are marked complete. Closing automatically via repository housekeeping.",
                        state_reason="completed",
                    )
                )
            continue

        if LEGACY_ISSUE_TITLE_RE.match(title) and updated_at <= legacy_cutoff:
            age_days = int((now - updated_at).total_seconds() // 86400)
            actions.append(
                Action(
                    kind="close_issue",
                    number=num,
                    title=title,
                    reason=f"legacy bot issue ({age_days}d inactive >= {legacy_issue_days}d)",
                    comment=(
                        f"Legacy automated issue inactive for {age_days} days. "
                        "Closing automatically via weekly repository housekeeping "
                        "(add label `keep-open` to opt out)."
                    ),
                    state_reason="not_planned",
                )
            )
            continue

        if updated_at <= stale_issue_cutoff:
            age_days = int((now - updated_at).total_seconds() // 86400)
            actions.append(
                Action(
                    kind="close_issue",
                    number=num,
                    title=title,
                    reason=f"stale bot issue ({age_days}d inactive >= {stale_issue_days}d)",
                    comment=(
                        f"No activity for {age_days} days on this automated issue. "
                        "Closing automatically via weekly repository housekeeping "
                        "(reopen or add label `keep-open` if still needed)."
                    ),
                    state_reason="not_planned",
                )
            )

    return actions


def gh_api(repo: str, path: str, method: str = "GET", payload: dict[str, Any] | None = None, paginate: bool = False) -> Any:
    cmd = ["gh", "api", "-X", method, f"repos/{repo}/{path}"]
    if paginate:
        cmd.extend(["--paginate", "--slurp"])
    stdin_text: str | None = None
    if payload is not None:
        cmd.extend(["--input", "-"])
        stdin_text = json.dumps(payload)
    proc = subprocess.run(cmd, input=stdin_text, capture_output=True, text=True, timeout=60, check=False)
    if proc.returncode != 0:
        raise RuntimeError(f"gh api {method} {path} failed ({proc.returncode}): {proc.stderr.strip()}")
    if not proc.stdout.strip():
        return None
    data = json.loads(proc.stdout)
    if paginate and isinstance(data, list):
        return [item for page in data for item in (page if isinstance(page, list) else [page])]
    return data


def apply_actions(
    repo: str,
    actions: list[Action],
    *,
    api_fn: Callable[..., Any] = gh_api,
) -> None:
    for act in actions:
        api_fn(repo, f"issues/{act.number}/comments", method="POST", payload={"body": act.comment})
        if act.kind == "close_pr":
            api_fn(repo, f"pulls/{act.number}", method="PATCH", payload={"state": "closed"})
            if act.delete_branch:
                encoded = "/".join(quote(seg, safe="") for seg in act.delete_branch.split("/"))
                try:
                    api_fn(repo, f"git/refs/heads/{encoded}", method="DELETE")
                except RuntimeError as exc:
                    print(f"::warning::Closed PR #{act.number} but could not delete branch {act.delete_branch}: {exc}", file=sys.stderr)
        elif act.kind == "close_issue":
            patch: dict[str, Any] = {"state": "closed"}
            if act.state_reason:
                patch["state_reason"] = act.state_reason
            api_fn(repo, f"issues/{act.number}", method="PATCH", payload=patch)


def render_summary(actions: list[Action], *, applied: bool) -> str:
    mode = "Applied" if applied else "Dry Run"
    lines = [f"## GitHub Bot PR & Issue Housekeeping ({mode})", ""]
    if not actions:
        lines.append("No stale or superseded bot-authored PRs or Issues found.")
        return "\n".join(lines) + "\n"
    lines.extend([
        "| Action | # | Title | Reason | Branch Cleanup |",
        "| :--- | ---: | :--- | :--- | :--- |",
    ])
    for act in actions:
        safe_title = act.title.replace("|", "\\|")
        branch_col = f"`{act.delete_branch}`" if act.delete_branch else "—"
        lines.append(f"| `{act.kind}` | #{act.number} | {safe_title} | {act.reason} | {branch_col} |")
    return "\n".join(lines) + "\n"


def _run_self_test() -> int:
    now = datetime(2026, 12, 31, 9, 0, tzinfo=timezone.utc)
    repo_meta = {"full_name": "venciallee/PocketIon"}
    fork_meta = {"full_name": "someone/PocketIon"}

    def make_pr(
        num: int,
        *,
        author: str = "github-actions[bot]",
        draft: bool = True,
        days_ago: int = 20,
        head_ref: str = "feat/sync-antigravity-v2.41.0",
        base_ref: str = "main",
        labels: list[str] | None = None,
        fork: bool = False,
    ) -> dict[str, Any]:
        ts = (now - timedelta(days=days_ago)).isoformat().replace("+00:00", "Z")
        return {
            "number": num,
            "title": f"PR #{num}",
            "draft": draft,
            "updated_at": ts,
            "user": {"login": author},
            "labels": [{"name": lbl} for lbl in (labels or [])],
            "head": {"ref": head_ref, "repo": fork_meta if fork else repo_meta},
            "base": {"ref": base_ref, "repo": repo_meta},
        }

    def make_issue(
        num: int,
        *,
        title: str,
        body: str = "",
        author: str = "github-actions[bot]",
        days_ago: int = 20,
        labels: list[str] | None = None,
    ) -> dict[str, Any]:
        ts = (now - timedelta(days=days_ago)).isoformat().replace("+00:00", "Z")
        return {
            "number": num,
            "title": title,
            "body": body,
            "updated_at": ts,
            "user": {"login": author},
            "labels": [{"name": lbl} for lbl in (labels or [])],
        }

    prs = [
        # Superseded legacy bot sync PR (even though fresh: 1d old) -> close + delete branch
        make_pr(10, days_ago=1, head_ref="feat/sync-antigravity-v2.41.0"),
        # Newest legacy bot sync PR, still fresh (2d old) -> keep
        make_pr(11, days_ago=2, head_ref="feat/sync-antigravity-v2.42.0"),
        # Stale bot Draft PR (15d old) -> close + delete branch
        make_pr(12, days_ago=15, head_ref="codex/upstream-898-tier2-100"),
        # Protected bot PR -> keep
        make_pr(13, days_ago=40, head_ref="codex/upstream-898-tier1-101", labels=["keep-open"]),
        # Human Draft PR (60d old) -> never touch
        make_pr(14, author="venciallee", days_ago=60, head_ref="feat/wip"),
        # Fork bot PR -> never touch
        make_pr(15, days_ago=40, head_ref="bot/fork", fork=True),
        # Stale non-draft bot PR (35d old) whose branch is targeted by another PR -> close, do NOT delete branch
        make_pr(16, draft=False, days_ago=35, head_ref="chore/bot-base"),
        make_pr(17, author="venciallee", days_ago=1, head_ref="feat/stacked", base_ref="chore/bot-base"),
    ]

    completed_upstream_body = (
        "Header\n<!-- pocketion:tasks -->\n"
        "- [x] `0123456789ab` tier1 · changelog · `Done` — Merged abcdef1234\n"
        "<!-- /pocketion:tasks -->"
    )
    open_upstream_body = (
        "Header\n<!-- pocketion:tasks -->\n"
        "- [ ] `0123456789ab` tier2 · changelog · `Open` — design-needed\n"
        "<!-- /pocketion:tasks -->"
    )
    issues = [
        # Legacy [RFC] 20d old -> close as not_planned
        make_issue(101, title="[RFC] Antigravity v2.41.0 Tier 3 capabilities require architecture review", days_ago=20),
        # Legacy [Doc-Sync] 20d old -> close as not_planned
        make_issue(102, title="[Doc-Sync] Antigravity v2.34.0 upstream delta ready", days_ago=20),
        # Active [Upstream] with unchecked item (even 90d old) -> keep
        make_issue(103, title="[Upstream] Antigravity v2.42.0", body=open_upstream_body, days_ago=90, labels=["upstream-triage"]),
        # Completed [Upstream] with all items checked -> close as completed
        make_issue(104, title="[Upstream] Antigravity v2.41.0", body=completed_upstream_body, days_ago=1, labels=["upstream-triage"]),
        # Singleton CI tracker (60d old) -> never touch
        make_issue(105, title="[CI] Batch E2E Regression on main", days_ago=60),
        # Singleton Doc-Audit tracker (60d old) -> never touch
        make_issue(106, title="[Doc-Audit] Repository documentation drift & pruning review", body=DOC_AUDIT_MARKER, days_ago=60),
        # Human issue (90d old) -> never touch
        make_issue(107, title="Feature request", author="venciallee", days_ago=90),
        # Uncategorized bot issue (50d old) -> close as not_planned
        make_issue(108, title="[Bot] Temporary report", days_ago=50),
    ]

    actions = plan_housekeeping(prs, issues, now=now)
    by_num = {a.number: a for a in actions}
    assert set(by_num) == {10, 12, 16, 101, 102, 104, 108}, f"Unexpected action set: {sorted(by_num)}"
    assert by_num[10].delete_branch == "feat/sync-antigravity-v2.41.0"
    assert by_num[12].delete_branch == "codex/upstream-898-tier2-100"
    assert by_num[16].delete_branch == "", "Stacked base branch must not be deleted"
    assert by_num[104].state_reason == "completed"
    assert by_num[101].state_reason == "not_planned"

    # Verify apply_actions REST calls
    recorded: list[tuple[str, str, dict[str, Any] | None]] = []

    def fake_api(repo: str, path: str, method: str = "GET", payload: dict[str, Any] | None = None) -> None:
        recorded.append((method, path, payload))

    apply_actions("venciallee/PocketIon", [by_num[10], by_num[104]], api_fn=fake_api)
    assert ("POST", "issues/10/comments", {"body": by_num[10].comment}) in recorded
    assert ("PATCH", "pulls/10", {"state": "closed"}) in recorded
    assert ("DELETE", "git/refs/heads/feat/sync-antigravity-v2.41.0", None) in recorded
    assert ("PATCH", "issues/104", {"state": "closed", "state_reason": "completed"}) in recorded
    assert "| `close_pr` | #10 |" in render_summary(actions, applied=False)

    print("github_housekeeping.py --self-test PASSED")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Safe weekly housekeeping for bot-authored PRs and Issues.")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", "venciallee/PocketIon"))
    parser.add_argument("--apply", action="store_true", help="Apply cleanup actions (default is dry-run).")
    parser.add_argument("--dry-run", action="store_true", help="Preview cleanup actions without mutating GitHub.")
    parser.add_argument("--draft-pr-days", type=int, default=14)
    parser.add_argument("--pr-days", type=int, default=30)
    parser.add_argument("--legacy-issue-days", type=int, default=14)
    parser.add_argument("--stale-issue-days", type=int, default=45)
    parser.add_argument("--github-step-summary", default=os.environ.get("GITHUB_STEP_SUMMARY", ""))
    parser.add_argument("--self-test", action="store_true", help="Run offline deterministic unit tests.")
    args = parser.parse_args(argv)

    if args.self_test:
        return _run_self_test()

    do_apply = args.apply and not args.dry_run
    open_prs = gh_api(args.repo, "pulls?state=open&per_page=100", paginate=True) or []
    open_issues = gh_api(args.repo, "issues?state=open&per_page=100", paginate=True) or []

    actions = plan_housekeeping(
        open_prs,
        open_issues,
        now=datetime.now(timezone.utc),
        draft_pr_days=args.draft_pr_days,
        pr_days=args.pr_days,
        legacy_issue_days=args.legacy_issue_days,
        stale_issue_days=args.stale_issue_days,
    )

    if do_apply and actions:
        apply_actions(args.repo, actions)

    summary = render_summary(actions, applied=do_apply)
    print(summary)
    if args.github_step_summary:
        with Path(args.github_step_summary).open("a", encoding="utf-8") as fh:
            fh.write(summary + "\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
