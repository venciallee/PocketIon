"""Issue checklist is the durable queue. Only bot-owned sections are rewritten."""
from __future__ import annotations

import hashlib
import json
import re
import subprocess
from dataclasses import dataclass

from upstream_design import LABELS, brief, requires_design

LABEL = "upstream-triage"
BOT = "github-actions[bot]"
START = "<!-- pocketion:tasks -->"
END = "<!-- /pocketion:tasks -->"
ROW = re.compile(r"^- \[([ xX])\] `([0-9a-f]{12})` (tier[12]) · (.*?`) — ([^\n]*)$", re.M)


def gh(*args):
    return subprocess.check_output(["gh", *map(str, args)], text=True).strip()


def api(path, **fields):
    args = ["gh", "api", "repos/{owner}/{repo}/" + path]
    if fields:
        return json.loads(subprocess.check_output([*args, "-X", "PATCH", "--input", "-"],
                                                  input=json.dumps(fields), text=True))
    pages = json.loads(subprocess.check_output([*args, "--paginate", "--slurp"]))
    return [item for page in pages for item in page]


def issues():
    return [i for i in api(f"issues?state=all&labels={LABEL}&per_page=100")
            if "pull_request" not in i and i["user"]["login"] == BOT
            and re.fullmatch(r"\[Upstream\] Antigravity v\d+\.\d+\.\d+", i["title"])]


@dataclass
class Task:
    key: str
    tier: str
    text: str
    status: str = "Pending"
    done: bool = False

    @property
    def design(self):
        # An existing handoff stays manual even if the routing keywords change.
        return any(label in self.status for label in LABELS[:3]) or requires_design(self.text.split("`", 1)[-1])

    @classmethod
    def new(cls, item):
        summary = " ".join(item["summary"].split()).replace("@", "＠").replace("`", "'").replace("<", "‹")
        text = f"{item['source']} · `{summary}`"
        key = hashlib.sha256(summary.casefold().encode()).hexdigest()[:12]
        task = cls(key, item["tier"], text)
        if task.design:
            task.status = "design-needed"
        return task

    def render(self):
        return f"- [{'x' if self.done else ' '}] `{self.key}` {self.tier} · {self.text} — {self.status}"


def tasks(body):
    if not body or START not in body:
        return {}
    block = body.split(START, 1)[1].split(END, 1)[0]
    rows = {key: Task(key, tier, text, status, flag.lower() == "x")
            for flag, key, tier, text, status in ROW.findall(block)}
    if END not in body or len(rows) != sum(line.startswith("- [") for line in block.splitlines()):
        raise ValueError("Malformed checklist. Restore the task lines before syncing.")
    return rows


def replace_tasks(body, rows):
    before, rest = body.split(START, 1)
    _, after = rest.split(END, 1)
    block = [before + START, *(t.render() for t in rows.values())]
    design = brief(rows)
    if design:
        block.append("\n" + design + "\n")
    return "\n".join([*block, END + after])


def design_labels(rows):
    states = set()
    for task in rows.values():
        if task.design and not task.done:
            states.add("manual-implementation")
            states.add(next((label for label in LABELS[:3] if label in task.status), "design-needed"))
    return states


def save(issue, rows):
    body = replace_tasks(issue["body"], rows)
    changes = {}
    if body != issue["body"]:
        changes["body"] = body
    if rows and all(t.done for t in rows.values()):
        changes["state"] = "closed"
    if "labels" in issue:
        labels = {label["name"] for label in issue["labels"]}
        target = (labels - set(LABELS)) | design_labels(rows)
        if labels != target:
            changes["labels"] = sorted(target)
    if changes:
        number = issue["number"]
        current = json.loads(gh("api", f"repos/{{owner}}/{{repo}}/issues/{number}"))
        if (current["body"] != issue["body"] or current["state"] != "open"
                or current.get("labels") != issue.get("labels")):
            raise RuntimeError("Issue changed during sync. Retry against the latest checklist.")
        api(f"issues/{number}", **changes)
