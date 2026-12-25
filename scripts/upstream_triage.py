"""Mobile relevance and version-keyed GitHub issue rendering for the weekly watcher."""
import json
import re
import sys
from pathlib import Path

from upstream_design import LABELS, VISIBLE
from upstream_tasks import END, LABEL, START, Task, design_labels, gh, issues, replace_tasks, save, tasks

DESKTOP = re.compile(r"keyboard shortcuts?|keybindings?|hotkeys?|shortcuts?|editor (?:layout|tabs?|panels?)|"
                     r"(?:ide|desktop|app) windows?|extension (?:panels?|sidebar)|window (?:layout|management|resiz)|electron", re.I)
CORE = re.compile(r"models?\b|gemini|claude|thinking|reasoning|quota|rate limits?|rpc|protobuf|protocol|handshake|"
                  r"serverversion|chat|trajectory|trajectories|step stream|streaming steps|approval|permission|"
                  r"requestedinteraction|automation|cascade|conversation|tool calls?", re.I)
UX = re.compile(r"settings?|preferences|theme|font|layout|markdown|preview|accessibility|navigation|"
                r"\b(?:ui|ux)\b|badge|sidebar|picker|zoom|voice mode", re.I)


def tier(line):
    if DESKTOP.search(line):
        return "tier3"
    if CORE.search(line):
        return "tier1"
    return "tier2" if UX.search(line) or VISIBLE.search(line) else "tier3"


def mobile_items(text):
    for line in dict.fromkeys(text.splitlines()):
        line = line.lstrip("#-*• ").strip()
        if not line or line.startswith(("Section titled ", "Model launch")) or "Read on the Antigravity blog" in line:
            continue
        for sentence in re.split(r"; |(?<=\.) ", line):
            # Split mixed release lists but keep parenthesized model options together.
            parts = re.split(r", (?![^()]*\))", sentence)
            levels = {tier(p) for p in parts} - {"tier3"}
            if len(levels) == 1 and not DESKTOP.search(sentence):
                yield sentence[:400], levels.pop()
            else:
                for part in parts:
                    level = tier(part)
                    if level != "tier3":
                        yield part[:400], level


def recent_app(text, baseline):
    """Keep unversioned launches above the latest release, stop before older/other products."""
    lines = []
    for line in text.splitlines():
        if re.match(r"^## (?:Antigravity )?(?:CLI|SDK|IDE)\b", line, re.I):
            break
        match = re.match(r"^(?:#+\s*)?v(\d+\.\d+\.\d+)\b", line)
        if match and tuple(map(int, match[1].split("."))) <= baseline:
            break
        if line.startswith("Track new features,") or line.startswith("## Antigravity App"):
            continue
        lines.append(line)
    return "\n".join(lines)


def issue(report):
    if report["stale_cdn_detected"]:
        return None
    rows = {}
    for item in report["items"]:
        if item["tier"] in ("tier1", "tier2"):
            task = Task.new(item)
            rows.setdefault(task.key, task)
    if not rows:
        return None
    version = report["detected_app_version"]
    window = json.loads((Path(__file__).resolve().parents[1] / "specs/core-rpcs.json").read_text())
    floor = window["minSupportedDesktopVersion"]
    last_smoke = window.get("lastSmokeTestedDesktopVersion", floor)
    newer = tuple(map(int, version.lstrip("v").split("."))) > tuple(map(int, last_smoke.split(".")))
    review = newer or any(t.tier == "tier1" for t in rows.values())
    body = [f"Antigravity App {report['previous_app_version']} → {version}",
            f"Desktop floor {floor} (last smoke tested on {last_smoke}) — " + (
                "run Desktop RPC smoke on the new release. Do not raise the floor automatically."
                if review else "no floor adjustment indicated.")]
    body += [
        "Tier 1 · Swift AntigravityData / HostCapabilityRegistry · KMP core-protocol, core-domain",
        "Tier 2 · Swift SharedUI, AntigravityData · KMP core-model, core-domain",
        "For technical tasks only, apply upstream-implement to retry Tier 1 or upstream-tier2 for a Draft PR. "
        "Check an item to resolve or waive it. Keep notes outside the managed list.",
        START + "\n" + END,
    ]
    return f"[Upstream] Antigravity {version}", replace_tasks("\n\n".join(body), rows)


def publish(report):
    if report["errors"]:
        raise SystemExit("Incomplete upstream scan: " + ", ".join(report["skipped_sources"]))
    result = issue(report)
    if not result:
        return
    title, body = result
    known = issues()
    existing = next((i for i in known if i["title"] == title), None)
    if existing and existing["state"] == "closed":
        return
    claimed = {key for i in known if i != existing for key in tasks(i["body"])}
    rows = tasks(existing["body"]) if existing else {}
    for key, task in tasks(body).items():
        if key not in claimed:
            rows.setdefault(key, task)
    if not rows:
        return
    if existing:
        save(existing, rows)
        return
    for label in (LABEL, "upstream-implement", "upstream-tier2", *LABELS):
        gh("label", "create", label, "--color", "1264CC", "--force")
    gh("issue", "create", "--label", ",".join(sorted({LABEL} | design_labels(rows))), "--title", title, "--body", replace_tasks(body, rows))


if __name__ == "__main__":
    publish(json.loads(Path(sys.argv[1]).read_text()))
