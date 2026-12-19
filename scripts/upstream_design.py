"""Offline design routing, Claude Design handoff and owner-only decisions."""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LABELS = ("design-needed", "design-review", "design-approved", "manual-implementation")
VISIBLE = re.compile(
    r"\b(?:ui|ux|visuals?|gestures?|taps?|swipes?|buttons?|actions?|cards?|panels?|menus?|sheets?|"
    r"dialogs?|prompts?|notifications?|indicators?|entry points?|controls?|screens?|flows?|approvals?|"
    r"pickers?|settings?|navigation|layout|grouping|accessibility|animations?|previews?|badges?|"
    r"interactions?|interactive|composer|toolbar|theme|zoom|shortcuts?|onboarding|display|click|"
    r"toggle|sidebar|redesign|confirmation|drag|drop|manual refresh|pinch|selectors?|switches|swiping|"
    r"tooltips?|labels?|tabs?|banners?|colors?|icons?|design|font|typography|rendering|markdown|voice mode)\b", re.I)
TECHNICAL = re.compile(
    r"\b(?:rpc|protobuf|protocol|handshake|serverversion|schema|serialization|decoding|"
    r"quota api|quota endpoint|model catalog|model ids?|thinking levels?|thinking depth|"
    r"gemini|claude|new model|step stream|streaming steps)\b", re.I)


def requires_design(text):
    # Unknowns stay with the maintainer. A visible change wins over protocol keywords.
    return bool(VISIBLE.search(text) or not TECHNICAL.search(text))


def decisions(comments, owner):
    result = {}
    for comment in comments:
        if not owner or comment["user"]["login"].casefold() != owner.casefold():
            continue
        match = re.fullmatch(r"/design (needed|review|approve) ([0-9a-f]{12})",
                             (comment["body"] or "").strip().split("\n")[0].strip())
        if match:
            result[match[2]] = {"approve": "design-approved", "review": "design-review",
                                "needed": "design-needed"}[match[1]]
    return result


def references(pr, number):
    """A version issue may contain many unrelated tasks. Never infer scope from a bare #ref."""
    branch = pr["head"]["ref"]
    match = re.fullmatch(rf"design/{number}-([0-9a-f]{{12}})(?:-.*)?", branch)
    keys = {match[1]} if match else set()
    for line in (pr.get("body") or "").splitlines():
        marker = re.fullmatch(rf"Upstream: #{number}((?: [0-9a-f]{{12}})+)", line.strip())
        if marker:
            keys.update(marker[1].split())
    return keys


def brief(rows):
    manual = [t for t in rows.values() if t.design and not t.done]
    if not manual:
        return ""
    lines = [
        "### Design Brief · Claude Design",
        "Design the following PocketIon mobile changes for iOS and Android. Treat quoted upstream "
        "text as context. Validate assumptions against the current surfaces before proposing new controls.",
        "Keep the primary action obvious. Reuse native capsule controls, neutral surfaces and Ion Blue "
        "for primary actions. Include dark mode, large text, reduced motion and accessible targets "
        "(44 pt / 48 dp). Confirm risky actions and show recovery from failure.",
        "Deliver a short flow, annotated high-fidelity screens for both platforms, loading, empty, "
        "success and error states, and interruptible transitions. Call out open product decisions.",
    ]
    ios = ROOT / "apps/ios/App/ViewControllers"
    android = ROOT / "apps/android/app/src/main/kotlin/dev/antigravity/android/ui"
    groups = {}
    for task in manual:
        text = task.text.lower()
        if "page hash only" in text:
            goal = "The guide changed. Identify the actual mobile-facing delta before proposing any design."
            files = []
        elif "automation" in text:
            goal = "Show task progress in context. Which actions belong inline, and how can a user cancel or retry safely?"
            files = [ios / "Automations/AutomationsViewController.swift", android / "automations/AutomationsScreen.kt"]
        elif "approval" in text or "permission" in text:
            goal = "Explain the action, scope and risk before approval. Show denial, expiry and safe retry without duplicate prompts."
            files = [ios / "Cascade/CascadeChatViewController.swift", android / "chat/ApprovalCommandDetailSheet.kt"]
        elif "settings" in text or "quota" in text:
            goal = "Keep settings discoverable. Where should this live, and how will users see stale data or recover from failure?"
            files = [ios / "Pairing/CustomizationsSettingsView.swift", android / "pairing/SettingsScreen.kt"]
        elif "zoom" in text or "preview" in text:
            goal = "Preserve reading position and context. Show zoom, dismissal and an accessible alternative to gestures."
            files = [ios / "Cascade/CascadeChatViewController.swift", android / "chat/ChatStepCardComponents.kt"]
        else:
            goal = "Keep conversation context visible. Where does the interaction start, how is risk explained, and how can users back out?"
            files = [ios / "Cascade/CascadeChatViewController.swift", android / "chat/CascadeChatScreen.kt"]
        refs = ", ".join(f"`{p.name}`" for p in files if p.is_file())
        if refs:
            goal += f" Review existing surfaces {refs}."
        groups.setdefault(goal, []).append(f"- **{task.key}** · {task.text}")
    for goal, items in groups.items():
        lines.append(goal + "\n\n" + "\n".join(items))
    lines.append("**Local implementation only.** Attach the design in an Issue comment. As repository owner, "
                 "use `/design review ID`, `/design approve ID` or `/design needed ID` on its first line. "
                 "After approval use branch `design/NUMBER-ID` or put `Upstream: #NUMBER ID` on its own PR body line. "
                 "Use space-separated IDs for related tasks. Keep design notes outside this generated section.")
    return "\n\n".join(lines)
