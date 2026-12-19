"""Plan from current GitHub state, publish a verified patch, or refresh PR status."""
from __future__ import annotations

import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

from upstream_design import decisions, references
from upstream_tasks import BOT, api, gh, issues, save, tasks

ROOT = Path(os.environ.get("RUNNER_TEMP", "/tmp")) / "delivery"
LINK = re.compile(r"^PR #(\d+)\b")
SOURCE = re.compile(r"(?:shared/[^/]+/src/.*\.kt|apps/ios/Packages/AntigravityData/(?:Sources|Tests)/.*\.swift|"
                    r"apps/android/app/src/.*\.kt)")


def open_prs():
    return {p["number"]: p for p in api("pulls?state=open&base=main&per_page=100")
            if p["head"]["repo"] and p["head"]["repo"]["id"] == p["base"]["repo"]["id"]}


def lifecycle(pr):
    if pr["state"] == "MERGED":
        return "Merged " + pr["mergeCommit"]["oid"][:10], True
    if pr["state"] == "CLOSED":
        return "Pending", False
    checks = [c.get("conclusion") or c.get("state") for c in pr["statusCheckRollup"]]
    if any(c in ("FAILURE", "ERROR", "CANCELLED", "TIMED_OUT", "ACTION_REQUIRED", "STARTUP_FAILURE") for c in checks):
        return "CI failed", False
    if "SUCCESS" in checks and all(c in ("SUCCESS", "SKIPPED", "NEUTRAL") for c in checks):
        return "Draft · CI passed" if pr["isDraft"] else "CI passed · awaiting merge", False
    return "In progress", False


def sync(issue, pulls, cache, *, reconcile=False):
    rows = tasks(issue["body"])
    manual = {k: t for k, t in rows.items() if t.design and not t.done}
    states = {}
    if manual:
        comments = api(f"issues/{issue['number']}/comments?per_page=100")
        states = decisions(comments, os.getenv("GITHUB_REPOSITORY_OWNER"))
        for key, task in manual.items():
            if not LINK.match(task.status):
                task.status = states.get(key, "design-needed")
    for number, pr in pulls.items():
        if pr["user"]["login"].endswith("[bot]"):
            continue
        for key in references(pr, issue["number"]) & rows.keys():
            task = rows[key]
            if task.done:
                continue
            if not LINK.match(task.status):
                task.status = f"PR #{number}" + (" · design-needed" if key in manual else "")
            if (reconcile and key in manual and states.get(key) != "design-approved"
                    and pr["state"] == "open" and not pr["draft"]):
                gh("pr", "ready", number, "--undo")
                pr["draft"] = True
    # Recover a PR created just before a failed Issue write.
    for number, pr in pulls.items():
        if pr["user"]["login"] != BOT:
            continue
        marker = re.search(rf"<!-- upstream:{issue['number']} ([a-f0-9 ]+) -->", pr.get("body") or "")
        if marker:
            for key in marker[1].split():
                if key in rows and not rows[key].design and not rows[key].done and not LINK.match(rows[key].status):
                    rows[key].status = f"PR #{number}"
    for task in rows.values():
        match = LINK.match(task.status)
        if task.done or not match:
            continue
        number = int(match[1])
        if number not in cache:
            pr = json.loads(gh("pr", "view", number, "--json", "state,isDraft,mergeCommit,statusCheckRollup"))
            cache[number] = lifecycle(pr)
        status, task.done = cache[number]
        if task.design:
            state = states.get(task.key, "design-needed")
            if status == "Pending":
                task.status = state
                continue
            if not task.done and state != "design-approved" and status.startswith("CI passed"):
                status = "CI passed · waiting for design"
            if task.done and state != "design-approved":
                task.done = False
                status += " · missing owner confirmation"
            task.status = f"PR #{number} · {state} · {status}"
        else:
            task.status = status if status == "Pending" else f"PR #{number} · {status}"
    save(issue, rows)
    return rows


def pending(rows, tier):
    return {key: t.text for key, t in rows.items()
            if not t.design and not t.done and t.tier == tier and not LINK.match(t.status)}


def fingerprint(items, pulls):
    snapshot = {n: p["head"].get("sha") for n, p in pulls.items()}
    return hashlib.sha256(json.dumps([items, snapshot], sort_keys=True).encode()).hexdigest()


def plan(number, tier):
    queue = [i for i in issues() if i["state"] == "open" and (not number or i["number"] == number)]
    if not queue:
        return
    pulls = open_prs()
    # A quick merge can precede the first open-event refresh.
    if tier == "sync" and os.getenv("GITHUB_EVENT_NAME") == "pull_request_target":
        pr = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())["pull_request"]
        if (pr["state"] == "closed" and pr["base"]["ref"] == "main"
                and pr["head"]["repo"] and pr["head"]["repo"]["id"] == pr["base"]["repo"]["id"]):
            pulls.setdefault(pr["number"], pr)
    cache = {}
    for issue in reversed(queue):
        rows = sync(issue, pulls, cache, reconcile=tier == "sync")
        if tier == "sync":
            continue
        items = pending(rows, tier)
        if not items:
            continue
        if any(p["head"]["ref"].startswith(f"codex/upstream-{issue['number']}-{tier}-") for p in pulls.values()):
            continue
        if not number:
            items = {k: v for k, v in items.items() if not rows[k].status.startswith("Review")}
        if not items:
            continue
        if os.environ.get("HAS_AGENT") != "true":
            # Re-read after sync so unrelated progress and manual notes are retained.
            current = next(i for i in issues() if i["number"] == issue["number"])
            fresh = tasks(current["body"])
            for key in pending(fresh, tier).keys() & items.keys():
                fresh[key].status = "Blocked · configure GEMINI_API_KEY"
            save(current, fresh)
            raise SystemExit("Missing GEMINI_API_KEY. Configure the Actions secret and retry.")
        context = {n: {"title": p["title"], "branch": p["head"]["ref"]} for n, p in pulls.items()}
        ROOT.mkdir(exist_ok=True)
        data = dict(issue=issue["number"], tier=tier, items=items, open_prs=context)

        for n in context:
            # Metadata and file lists are inert input. Never check out another PR.
            files = gh("pr", "view", n, "--json", "files", "--jq", ".files[].path")
            context[n]["files"] = files.splitlines()[:80]
        (ROOT / "plan.json").write_text(json.dumps(data))
        with open(os.environ["GITHUB_OUTPUT"], "a") as output:
            print("snapshot=" + fingerprint(items, pulls), file=output)
            print("keys=" + " ".join(items), file=output)
            print(f"issue={issue['number']}", file=output)
        return


def check_paths(paths):
    if not paths or any(not SOURCE.fullmatch(p) or not re.fullmatch(r"[A-Za-z0-9_./+-]+", p)
                        or "/ui/" in p.lower() or "/../" in p for p in paths):
        raise ValueError("Expected a non-empty source/test-only change outside UI and automation files")


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def publish(number, tier, keys):
    issue = next(i for i in issues() if i["number"] == number and i["state"] == "open")
    rows = tasks(issue["body"])
    pulls = open_prs()
    available = pending(rows, tier)
    result = json.loads((ROOT / "result.json").read_text())
    if set(result) != set(keys) or not set(keys) <= available.keys():
        raise ValueError("Task selection changed. Re-plan before publishing.")
    if os.environ.get("SNAPSHOT") and fingerprint({key: available[key] for key in keys}, pulls) != os.environ["SNAPSHOT"]:
        raise ValueError("Tasks or open PR heads changed during generation. Retry to check coverage.")
    changed = []
    for key, decision in result.items():
        if decision == "change":
            changed.append(key)
        elif type(decision) is int and decision in pulls:
            rows[key].status = f"PR #{decision} · In progress"
        elif decision == "review":
            rows[key].status = "Review · needs maintainer decision"
        elif isinstance(decision, str) and SOURCE.fullmatch(decision) and git("ls-files", "--", decision) == decision:
            check_paths([decision])
            rows[key].status = f"Already covered · `{decision}`"
            rows[key].done = True
        else:
            raise ValueError("Invalid decision or referenced PR no longer open")
    if changed:
        if git("rev-parse", "HEAD") != git("ls-remote", "origin", "refs/heads/main").split()[0]:
            raise ValueError("Main changed during generation. Re-plan against the latest code.")
        branch = f"codex/upstream-{number}-{tier}-{os.environ['GITHUB_RUN_ID']}"
        if any(p["head"]["ref"].startswith(f"codex/upstream-{number}-{tier}-") for p in pulls.values()):
            raise ValueError("An implementation PR is already open for this tier")
        git("apply", "--index", str(ROOT / "changes.patch"))
        paths = git("diff", "--cached", "--name-only").splitlines()
        check_paths(paths)
        if git("diff", "--cached", "--summary", "--diff-filter=DT") or "120000" in git("diff", "--cached", "--summary"):
            raise ValueError("Refusing deletion, type change or symbolic link")
        git("diff", "--cached", "--check")
        title = f"feat: {issue['title']} {tier} (#{number})"
        body = "\n".join([f"Refs #{number}", f"<!-- upstream:{number} {' '.join(changed)} -->", "",
                          *(f"- `{k}` {available[k]}" for k in changed), "", "### Changes",
                          *(f"- `{p}`" for p in paths), "", "Passed `./scripts/verify.py`. Review cross-platform "
                          "compatibility and run Desktop RPC smoke before changing version bounds."])
        git("-c", "user.name=github-actions[bot]", "-c",
            "user.email=41898282+github-actions[bot]@users.noreply.github.com", "commit", "-m", title)
        git("push", "origin", f"HEAD:refs/heads/{branch}")
        url = gh("pr", "create", "--base", "main", "--head", branch, "--title", title, "--body", body,
                 *(["--draft"] if tier == "tier2" else []))
        pr = int(url.rsplit("/", 1)[1])
        for key in changed:
            rows[key].status = f"PR #{pr} · In progress"
    save(issue, rows)


if __name__ == "__main__":
    action, number, tier = sys.argv[1:4]
    if tier not in ("tier1", "tier2", "sync"):
        raise ValueError("Invalid tier")
    if action == "publish":
        publish(int(number), tier, os.environ["TASK_KEYS"].split())
    else:
        plan(int(number or 0), tier)
