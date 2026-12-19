"""Mobile relevance and version-keyed GitHub issue rendering for the weekly watcher."""
import json
import re
import subprocess
import sys
from pathlib import Path

LABEL = "upstream-triage"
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
    return "tier2" if UX.search(line) else "tier3"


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
    groups = {"tier1": [], "tier2": []}
    for item in report["items"]:
        level = item["tier"]
        if level in groups:
            summary = item["summary"].replace("@", "＠").replace("`", "'")
            line = f"- {item['source']} · `{summary}`"
            if line not in groups[level]:
                groups[level].append(line)
    if not any(groups.values()):
        return None
    version = report["detected_app_version"]
    window = json.loads((Path(__file__).resolve().parents[1] / "specs/core-rpcs.json").read_text())
    maximum = window["maxVerifiedDesktopVersion"]
    newer = tuple(map(int, version.lstrip("v").split("."))) > tuple(map(int, maximum.split(".")))
    review = newer or groups["tier1"]
    body = [f"Antigravity App {report['previous_app_version']} → {version}",
            f"Compatibility through {maximum} — " + (
                "review both bounds after Desktop RPC smoke. Do not raise the floor automatically."
                if review else "no window adjustment indicated.")]
    for key, title, modules in [
        ("tier1", "Tier 1 · Required", "Swift AntigravityData / HostCapabilityRegistry · KMP core-protocol, core-domain"),
        ("tier2", "Tier 2 · Evaluate", "Swift SharedUI, AntigravityData · KMP core-model, core-domain"),
    ]:
        items = groups[key]
        body.extend([f"### {title} ({len(items)})", modules, *items[:40]])
        if len(items) > 40:
            body.append("More changes in the official documentation.")
    return f"[Upstream] Antigravity {version}", "\n\n".join(body)


def publish(report):
    if report["errors"]:
        raise SystemExit("Incomplete upstream scan: " + ", ".join(report["skipped_sources"]))
    result = issue(report)
    if not result:
        return
    title, body = result
    pages = subprocess.check_output(["gh", "api", "--paginate", "--slurp",
                                     f"repos/{{owner}}/{{repo}}/issues?state=all&labels={LABEL}&per_page=100"])
    for page in json.loads(pages):
        for existing in page:
            if "pull_request" not in existing and existing["title"] == title:
                if existing["state"] == "open" and existing["body"] != body:
                    subprocess.run(["gh", "issue", "edit", str(existing["number"]), "--body", body], check=True)
                return
    subprocess.run(["gh", "label", "create", LABEL, "--color", "1264CC", "--force"], check=True)
    subprocess.run(["gh", "issue", "create", "--label", LABEL, "--title", title, "--body", body], check=True)


if __name__ == "__main__":
    publish(json.loads(Path(sys.argv[1]).read_text()))
