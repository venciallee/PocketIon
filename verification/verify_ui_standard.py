#!/usr/bin/env python3
"""One standard for sizes, spacing, corners, colours, parts, words and time on iPhone and Android.

The standard is `docs/ue/STANDARD.md`, its pictures are `v2-ds-standard`, `v2-ds-parts`, `v2-ds-interaction` and
`v2-ds-sheets` in `docs/ue/system`. Every use has one value, one part and one word. This check finds what is made by
hand and says what to write instead. Which words, times and parts it looks for is in `specs/ue/ue-spec.json`.

    python3 verification/verify_ui_standard.py              check against the baseline (CI)
    python3 verification/verify_ui_standard.py --list       every place, with its replacement
    python3 verification/verify_ui_standard.py --list --file AgentsHomeViewController.swift
    python3 verification/verify_ui_standard.py --summary    counts per file
    python3 verification/verify_ui_standard.py --update     lower the baseline after a clean-up
    python3 verification/verify_ui_standard.py --self-test

The baseline only goes down: a file may not gain a hand-written value, and `--update` refuses to raise a count.
The token files themselves have no baseline: the names in TOKENS take their value from the data, or the check fails.
Escape hatch for a real exception: `// ui-standard-allow: <rule-id> <why>` on the line or the one above it.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from collections import Counter, defaultdict
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BASELINE = Path(__file__).resolve().parent / "ui_standard_baseline.json"
SPEC = json.loads((ROOT / "specs/ue/ue-spec.json").read_text(encoding="utf-8"))

IOS_ROOTS = ("apps/ios/App", "apps/ios/SharedUI")
ANDROID_ROOTS = ("apps/android/app/src/main", "apps/android/core-ui/src/main")
# The files that define the values, and the few that draw pictures or brand colours rather than interface.
SKIP = (
    "DesignSystem/PocketIonTokens.swift", "DesignSystem/AntigravityTheme.swift", "/ui/theme/", "/ui/motion/", "/ui/icons/",
    "AntigravityFileIcon", "MaterialFileIcon", "SyntaxHighlight", "CodeHighlight", "LiveActivity", "Widget", "Watch", "DebugScene",
    "SharedUI/Brand/AntigravityBrandMark.swift",  # made from assets/brand/icon-spec.json by scripts/render-brand-icons.py
)

# Words and times are looked for everywhere the app speaks, widgets and the Watch too.
WORD_ROOTS = (
    ("apps/ios/App", ".swift"), ("apps/ios/SharedUI", ".swift"), ("apps/ios/Extensions", ".swift"), ("apps/ios/Watch", ".swift"),
    ("apps/ios/WatchWidgets", ".swift"), ("apps/ios/Packages/AntigravityData/Sources", ".swift"),
    ("apps/android/app/src/main", ".kt"), ("apps/android/core-ui/src/main", ".kt"), ("apps/android/core-platform/src/main", ".kt"), ("shared", ".kt"),
)
WORD_SKIP = ("/Generated/", "UeSpec", "/Fixtures/", "Fixture", "Showcase", "SpecGallery", "Test/", "Tests/", "/build/")
STRING = r'"((?:[^"\\\n]|\\.)*)"'
SAID_RE = re.compile(r"(?<!\w)(?:t|tr)\(\s*" + STRING + r"\s*,\s*" + STRING)      # lang.t("English", "中文"), tr("English", "中文")
READ_ALOUD_RE = re.compile(r"(?:accessibility\w*\(|contentDescription\s*=|stateDescription\s*=)[^\n]*$")
FILLED_RE = re.compile(r"\\\([^()]*(?:\([^()]*\)[^()]*)*\)|\$\{[^}]*\}|\$\w+")     # \(name), ${name}, $name

ALLOW_RE = re.compile(r"ui-standard-allow:\s*([a-z-]+)")
NUM = r"(\d+(?:\.\d+)?)"

IOS_FONT_RE = re.compile(r"\.font\(\s*\.system\(\s*size:\s*" + NUM + r"\s*(?:,\s*weight:\s*\.(\w+))?")
IOS_GLYPH_RE = re.compile(r"\bImage\(systemName|\bImage\(uiImage|\bLabel\(")
IOS_TEXT_RE = re.compile(r"\bText\(|\bTextField\(|\bTextEditor\(")
IOS_PADDING_RE = re.compile(r"\.padding\(\s*(?:(?:\.\w+|\[[^\]]*\])\s*,\s*)?" + NUM + r"\s*\)")
IOS_SPACING_RE = re.compile(r"\bspacing:\s*" + NUM + r"\b")
IOS_RADIUS_RE = re.compile(r"\bcornerRadius:\s*" + NUM)
IOS_SHEET_RE = re.compile(r"\bdetents:\s*\[|\.presentationDetents\(|\bpreset:\s*\.(?:custom|tallLarge|compactLarge)\b")
IOS_POPUP_RE = re.compile(r"\.(popover|confirmationDialog|pocketIonConfirmDialog)\(")
IOS_COLOR_RE = re.compile(r"\bColor\(\s*(?:red:|hex|\.sRGB)|(?<![\w.])RGB\(\s*0x|\bUIColor\(\s*(?:red:|hex)")

AND_FONT_RE = re.compile(r"\bfontSize\s*=\s*" + NUM + r"\.sp")
AND_PADDING_RE = re.compile(r"\bpadding\(([^()]*)\)|\bPaddingValues\(([^()]*)\)")
AND_SPACING_RE = re.compile(r"\bspacedBy\(\s*" + NUM + r"\.dp")
AND_RADIUS_RE = re.compile(r"\bRoundedCornerShape\(([^()]*)\)")
AND_COLOR_RE = re.compile(r"\bColor\(0x[0-9A-Fa-f]{6,8}\)")
AND_POPUP_RE = re.compile(r"(?<![\w.])(AntigravityMaterialSheetContainer|ModalBottomSheet|AlertDialog|BasicAlertDialog|Dialog|Popup|SnackbarHost)\(|\b(Toast)\.makeText\(")
AND_POPUP_USE = {"AntigravityMaterialSheetContainer": "PocketIonModalSheet", "ModalBottomSheet": "PocketIonModalSheet", "Dialog": "PocketIonFullScreenFrame", "Popup": "PocketIonModalSheet or PocketIonSuggestionPanel",
                 "SnackbarHost": "the app's one Snackbar", "Toast": "the app's one Snackbar"}
DP_RE = re.compile(NUM + r"\.dp")

SPACE = (2, 4, 6, 8, 12, 16, 20, 24, 32)

# Names the pages use whose value comes from the data, so that one number changes in one file: file → where → names.
_MODES = ("Dark", "Light")
_FADES = ("Sheet", "Navigation", "LiveUpdate", "Disclosure", "Composer", "Voice", "ModelSwitch")
TOKENS: dict[str, dict[str, tuple[str, ...]]] = {
    "apps/ios/SharedUI/DesignSystem/PocketIonTokens.swift": {
        "PocketIonPalette": tuple(n + m for n in ("canvas", "card", "bubble", "well", "code", "ink", "body", "secondary", "muted", "ionBlue") for m in _MODES)
        + ("amberDark", "amberLightSwatch", "amberLightText", "emeraldDark", "emeraldLightSwatch", "emeraldLightText")
        + ("coralDarkSwatch", "coralDarkGlyph", "coralLightSwatch", "coralLightText"),
        "PocketIonSpacing": ("screenHorizontalPadding", "rowLeadingInset", "rowTrailingInset", "rowLeadToTextGap", "sectionGap", "rowLeadSlotWidth", "listRowHeightSingle", "listRowHeightSubtitle", "streamCardMinHeight"),
        "PocketIonRadii": ("card", "groupInSheet", "codeBlock", "inlineChip", "sheet"),
        "IconSize": ("inline", "badge", "row", "toolbar"),
        "Button": ("fullWidthHeight", "regularHeight", "compactHeight"),
        "Composer": ("pillHeight", "pillCornerRadius", "button", "inset", "gap", "textInset"),
        "FilterPill": ("height",),
    },
    "apps/ios/SharedUI/DesignSystem/AntigravityMotion.swift": {
        "PocketIonMotionSpec": tuple(f"{n}Spring{v}" for n in ("press", "expandHeight", "collapseHeight", "composerHeight") for v in ("Response", "Damping"))
        + ("reduceMotionCrossfadeDuration", "sheetReduceMotionFadeDuration", "pageReduceMotionFadeDuration", "expandReduceMotionFadeDuration")
        + ("loadingShowDelaySeconds", "loadingMinVisibleSeconds"),
    },
    "apps/android/core-ui/src/main/kotlin/dev/antigravity/android/core/ui/theme/PocketIonStyleTokens.kt": {
        "PocketIonSpacing": ("screenHorizontal", "cardInnerPadding", "sectionGap", "androidRowLeadToTextGap", "androidRowLeadSlotWidth", "androidRowSingleLineHeight", "androidRowTwoLineHeight"),
        "PocketIonRadii": ("card", "codeBlock", "xs4", "sheet", "composerPill"),
        "PocketIonIconSizes": ("composer",),
        "PocketIonComponentMetrics": ("buttonMediumHeight", "minTouchTarget", "buttonSmallHeight", "filterPillHeight")
        + ("composerHeight", "composerButton", "composerCircle", "composerInset", "composerGap", "composerTextInset"),
    },
    "apps/android/core-ui/src/main/kotlin/dev/antigravity/android/core/ui/motion/AntigravityMotion.kt": {
        "Loading": ("SHOW_DELAY_MS", "MIN_VISIBLE_MS"),
        **{where: ("REDUCED_MOTION_FADE_MS",) for where in _FADES},
    },
    "apps/android/core-ui/src/main/kotlin/dev/antigravity/android/core/ui/theme/AntigravityTheme.kt": {
        "AntigravityExtendedColors": ("composerUserBubble", "surfaceBubble", "surfaceWell")
        + tuple(f"slot{n}{t}" for n in ("IonBlue", "Amber", "Emerald", "Coral") for t in ("", "Text")),
        "AntigravityDesignTokens": ("canvasObsidian", "surfaceCard", "surfacePill", "surfaceCodeBlock", "inkReading", "inkLabel", "inkSecondary", "inkMuted")
        + ("MIN_TOUCH_TARGET_DP", "CardCornerRadius", "SheetCornerRadius"),
    },
    "apps/android/core-ui/src/main/kotlin/dev/antigravity/android/core/ui/theme/AntigravityDesignProfile.kt": {
        "AntigravityDesignProfile": ("cardCornerRadius", "sheetCornerRadius"),
    },
    "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/ChatSyncTransitionPolicy.swift": {
        "ChatFloatingPillHysteresisPolicy": ("showDelaySeconds", "minVisibleSeconds"),
    },
    "apps/android/app/src/main/kotlin/dev/antigravity/android/ui/chat/ChatSyncTransitionPolicy.kt": {
        "ChatFloatingPillHysteresisPolicy": ("SHOW_DELAY_MS", "MIN_VISIBLE_MS"),
    },
}
# Under Reduce Motion everything takes the same fade: a length typed right after the question is a second one. 0 and 1 ms are no fade.
OTHER_FADE_RE = re.compile(r"\breduced?Motion\b\)?\s*(?:\?|->|\{)?\s*(?:return\s+)?(?:\.?\w+\(\s*)?(?:\w+\s*[:=]\s*)?(\d+(?:\.\d+)?)")
# On a page the same, where the length stands in an animation; `!reduceMotion ? …` is the other case.
PAGE_FADE_RE = re.compile(
    r"(?<!!)\breduced?Motion\b\)?\s*(?:\?|->|\{)?\s*(?:\w+\(\s*(?:\w+\s*[:=]\s*)?){0,2}(?:\.(?:ease\w+|linear|spring)|\btween)\(\s*(?:\w+\s*[:=]\s*)?" + NUM
    + r"|\bduration(?:Millis)?\s*[:=]\s*(?:if\s*\(\s*)?(?:\w+\.)?reduced?Motion\b\)?\s*\??\s*" + NUM
)


def _ios_text(size: float, weight: str | None) -> str:
    strong = weight in ("semibold", "bold", "heavy", "medium")
    if size <= 11:
        return ".caption2Bold" if strong else ".caption2"
    if size <= 12:
        return ".caption1Bold" if strong else ".caption1"
    if size <= 13.5:
        return ".footnoteSemibold" if strong else ".footnote"
    if size <= 15.5:
        return ".subheadSemibold" if strong else ".subhead"
    if size <= 16.5:
        return ".calloutSemibold" if strong else ".callout"
    if size <= 18:
        return ".headline" if strong else ".body"
    if size <= 21:
        return ".title3"
    return ".title2" if size <= 24 else ".title1" if size <= 30 else ".largeTitle"


def _ios_glyph(size: float) -> str:
    if size <= 13.5:
        return "IconSize.inline (13)"
    if size <= 16:
        return "IconSize.badge (15)"
    if size <= 19:
        return "IconSize.row (18)"
    return "IconSize.toolbar (20)" if size <= 24 else "a named size"


def _android_text(size: float) -> str:
    if size <= 11:
        return "labelSmall (11)"
    if size <= 12.5:
        return "bodySmall / labelMedium (12)"
    if size <= 14.5:
        return "bodyMedium / titleSmall / labelLarge (14)"
    if size <= 17:
        return "bodyLarge / titleMedium (16)"
    return "titleLarge (22)" if size <= 22 else "headlineMedium (28)" if size <= 32 else "a named size"


def _space(value: float) -> str:
    if value in SPACE:
        return f"s{int(value)}, or the name for its use (sectionGap, rowLeadingInset, …)"
    if value == 10:
        return "s8 between things, s12 as padding"
    if value == 14:
        return "s16 as an inset, s12 between things"
    if value > 36:
        return "a named size, or measure the thing it makes room for"
    near = min(SPACE, key=lambda s: (abs(s - value), s))
    return f"s{near}"


def _radius(value: float, android: bool) -> str:
    if value >= 99:
        return "capsule"
    if value <= 6:
        return "xs4" if android else "inlineChip (5)"
    if android:
        return "sm8 (chip)" if value <= 9 else "md12 (tile, picture, code)" if value <= 15 else "card (20)" if value <= 24 else "sheet (28)"
    return "codeBlock (12)" if value <= 16 else "card (22)" if value <= 26 else "sheet"


@dataclass(frozen=True)
class Finding:
    rule: str
    file: str
    line: int
    value: str
    use: str


def _allowed(lines: list[str], i: int, rule: str) -> bool:
    for j in (i, i - 1):
        if 0 <= j < len(lines):
            m = ALLOW_RE.search(lines[j])
            if m and m.group(1) in (rule, "all"):
                return True
    return False


def _code(line: str) -> str:
    # keep "https://" inside strings, drop a trailing comment
    return re.sub(r"(?<!:)//.*$", "", line)


def _ios_target_is_glyph(lines: list[str], i: int) -> bool:
    """Does this .font belong to an Image? Look at the view it hangs on, above it."""
    for j in range(i, max(-1, i - 16), -1):
        code = _code(lines[j])
        if IOS_TEXT_RE.search(code):
            return False
        if IOS_GLYPH_RE.search(code):
            return True
    return False


def check_ios(rel: str, text: str) -> list[Finding]:
    out: list[Finding] = []
    lines = text.splitlines()

    def add(rule: str, i: int, value: str, use: str) -> None:
        if not _allowed(lines, i, rule):
            out.append(Finding(rule, rel, i + 1, value, use))

    for i, line in enumerate(lines):
        code = _code(line)
        for m in IOS_FONT_RE.finditer(code):
            size = float(m.group(1))
            if _ios_target_is_glyph(lines, i):
                if size not in (13, 15, 18, 20, 22):
                    add("ios-icon-size", i, m.group(1), _ios_glyph(size))
            else:
                add("ios-text-size", i, m.group(1), f".pocketIonFont({_ios_text(size, m.group(2))})")
        for rx in (IOS_PADDING_RE, IOS_SPACING_RE):
            for m in rx.finditer(code):
                if float(m.group(1)) > 1:
                    add("ios-space", i, m.group(1), "PocketIonSpacing." + _space(float(m.group(1))))
        for m in IOS_RADIUS_RE.finditer(code):
            if float(m.group(1)) > 3:
                add("ios-radius", i, m.group(1), "PocketIonRadii." + _radius(float(m.group(1)), False))
        if not rel.endswith(("PocketIonSheetPrimitives.swift", "AntigravityLiquidGlassChrome.swift", "AntigravityAdaptiveComponents.swift")):
            for m in IOS_SHEET_RE.finditer(code):
                add("ios-sheet-height", i, m.group(0).strip(), "PocketIonModalSheet(.list / .short / .form), which sets its own height")
        if "/DesignSystem/" not in rel:
            for m in IOS_POPUP_RE.finditer(code):
                add("ios-popup", i, "." + m.group(1), "a .short PocketIonModalSheet" if m.group(1) == "popover" else "the system's .alert")
        for m in IOS_COLOR_RE.finditer(code):
            add("ios-color", i, m.group(0), "a colour in AntigravityTheme or a PocketIonAccentSlot")
    return out


def check_android(rel: str, text: str) -> list[Finding]:
    out: list[Finding] = []
    lines = text.splitlines()

    def add(rule: str, i: int, value: str, use: str) -> None:
        if not _allowed(lines, i, rule):
            out.append(Finding(rule, rel, i + 1, value, use))

    for i, line in enumerate(lines):
        code = _code(line)
        for m in AND_FONT_RE.finditer(code):
            add("android-text-size", i, m.group(1), "typography." + _android_text(float(m.group(1))))
        for m in AND_PADDING_RE.finditer(code):
            for d in DP_RE.finditer(m.group(1) or m.group(2) or ""):
                if float(d.group(1)) > 1:
                    add("android-space", i, d.group(1), "spacing." + _space(float(d.group(1))))
        for m in AND_SPACING_RE.finditer(code):
            if float(m.group(1)) > 1:
                add("android-space", i, m.group(1), "spacing." + _space(float(m.group(1))))
        for m in AND_RADIUS_RE.finditer(code):
            for d in DP_RE.finditer(m.group(1)):
                if float(d.group(1)) > 3:
                    add("android-radius", i, d.group(1), "radii." + _radius(float(d.group(1)), True))
        if "/core/ui/components/" not in rel:
            for m in AND_POPUP_RE.finditer(code):
                name = m.group(1) or m.group(2)
                add("android-popup", i, name, AND_POPUP_USE.get(name, "PocketIonConfirmDialog or PocketIonModalDialog"))
        for m in AND_COLOR_RE.finditer(code):
            add("android-color", i, m.group(0), "a colour in AntigravityExtendedColors or a PocketIonAccentSlot")
    return out


def _word_rules() -> dict[str, list[tuple[re.Pattern[str], str]]]:
    rules: dict[str, list[tuple[re.Pattern[str], str]]] = {"en": [], "zh": []}
    for thing in SPEC["words"]["things"]:
        for lang, rx in thing["catch"].items():
            rules[lang].append((re.compile(rx), thing[lang]))
    for lang, table in SPEC["words"]["catch"].items():
        rules[lang] += [(re.compile(rx), use) for rx, use in table.items()]
    return rules


def _shared_words() -> dict[tuple[str, str], str]:
    """Both languages of a word that has a name, and that name."""
    states = {(said[0], said[1]): f"ConversationState.{state['key']}" for state in SPEC["states"] for said in (state["word"], state["voice"]) if said}
    return states | {(said[0], said[1]): f"Words.{name}" for name, said in SPEC["words"]["fixed"].items()}


WORDS = _word_rules()
SHARED_WORDS = _shared_words()
TIMES = {k: re.compile(v) for k, v in SPEC["time"]["catch"].items()}
PARTS = {k: [(re.compile(p["catch"][k]), p[k]) for p in SPEC["parts"] if k in p.get("catch", {})] for k in ("ios", "android")}


def check_words(rel: str, text: str) -> list[Finding]:
    """What the app says: one word for one thing, and every time from one place."""
    out: list[Finding] = []
    lines = text.splitlines()
    os_ = "ios" if rel.endswith(".swift") else "android"

    def add(rule: str, at: int, value: str, use: str) -> None:
        i = text.count("\n", 0, at)
        if not _allowed(lines, i, rule):
            out.append(Finding(rule, rel, i + 1, value, use))

    for m in SAID_RE.finditer(text):
        if name := SHARED_WORDS.get((m.group(1), m.group(2))):
            add(f"{os_}-typed-word", m.start(), m.group(1), ("PocketIon" if os_ == "ios" else "Ue") + name)
        for lang, said in (("en", m.group(1)), ("zh", m.group(2))):
            plain = FILLED_RE.sub(" ", said)
            for rx, use in WORDS[lang]:
                for hit in rx.finditer(plain):
                    if use.startswith(("no word", "不写字")) and READ_ALOUD_RE.search(text, max(0, m.start() - 60), m.start()):
                        continue  # a ring has no word on the screen, but one for VoiceOver and TalkBack
                    add(f"{os_}-word", m.start(), hit.group(0), use)
    for m in TIMES[os_].finditer(text):
        add(f"{os_}-time", m.start(), m.group(0).strip('"'), "PocketIonTime" if os_ == "ios" else "UeTime")
    return out


def check_parts(rel: str, text: str) -> list[Finding]:
    """A second top bar, spinner, empty page or press effect next to the shared one."""
    out: list[Finding] = []
    lines = text.splitlines()
    os_ = "ios" if rel.endswith(".swift") else "android"
    if "/DesignSystem/" in rel or "/core/ui/components/" in rel:
        return out
    for i, line in enumerate(lines):
        for rx, use in PARTS[os_]:
            for m in rx.finditer(_code(line)):
                if not _allowed(lines, i, f"{os_}-part"):
                    out.append(Finding(f"{os_}-part", rel, i + 1, m.group(0), use))
    return out


def _place(code: str, where: str) -> str:
    """The enum, object or class of that name up to its last bracket; what comes after it in the file is another place."""
    start = re.search(r"\b(?:enum|class|object)\s+" + where + r"\b", code)
    if not start:
        return ""
    depth, i = 0, start.end()
    while i < len(code):
        if code[i] in "({":
            depth += 1
        elif code[i] in ")}":
            depth -= 1
            if depth <= 0 and not re.match(r"\s*(?::[^\n{}()]*)?\{", code[i + 1:]):     # `class A(…) {` goes on
                return code[start.start():i + 1]
        i += 1
    return code[start.start():]


def _from_data(body: str, name: str) -> tuple[bool, str]:
    """Does this name take its value from the data, everywhere it gets one in this place, itself or through another name? And what it says if not."""
    seen: set[str] = set()
    said = "missing"
    while name not in seen:
        seen.add(name)
        # `val name: Dp = …`, and `name = …` handed to a constructor: once per theme or version of Android
        values = re.findall(r"(?:\b(?:let|val)\s+|(?m:^)[ \t]*)" + name + r"\b[^=\n]*=(?!=)\s*([^\n]+)", body)
        if not values:
            return False, said
        typed = [v for v in values if not all(re.search(r"\b(?:PocketIonSpec|UeSpec)\.", one) for one in re.split(r"\belse\b", v))]
        if not typed:
            return True, values[0].rstrip(" ,")
        said = typed[0].rstrip(" ,") if said == "missing" else said
        other = re.match(r"([A-Za-z_]\w*)\s*,?\s*$", typed[0])
        if not other or len(typed) > 1:
            return False, said
        name = other.group(1)
    return False, said


def check_tokens(rel: str, text: str, places: dict[str, tuple[str, ...]]) -> list[Finding]:
    out: list[Finding] = []
    rule = "ios-token" if rel.endswith(".swift") else "android-token"
    code = "\n".join(_code(line) for line in text.splitlines())
    for where, names in places.items():
        body = _place(code, where)
        for name in names:
            ok, said = _from_data(body, name)
            if not ok:
                out.append(Finding(rule, rel, 0, f"{where}.{name} = {said}", "its value in specs/ue/ue-spec.json, through PocketIonSpec or UeSpec"))
    return out


def check_fades(rel: str, text: str) -> list[Finding]:
    rule = "ios-token" if rel.endswith(".swift") else "android-token"
    code = "\n".join(_code(line) for line in text.splitlines())
    rx = OTHER_FADE_RE if "/motion/" in rel or rel.endswith("AntigravityMotion.swift") else PAGE_FADE_RE
    lengths = [(m.start(), next(g for g in m.groups() if g)) for m in rx.finditer(code)]
    return [Finding(rule, rel, code.count("\n", 0, at) + 1, f"a fade of {length} under Reduce Motion", "motion.base.fade, the one fade there is")
            for at, length in lengths if float(length) not in (0, 1)]


def scan_tokens(root: Path) -> list[Finding]:
    out = [f for rel, places in TOKENS.items() for f in check_tokens(rel, (root / rel).read_text(encoding="utf-8"), places)]
    for roots, ext in ((IOS_ROOTS, ".swift"), (ANDROID_ROOTS, ".kt")):
        for base in roots:
            for path in sorted((root / base).rglob("*" + ext)):
                out.extend(check_fades(path.relative_to(root).as_posix(), path.read_text(encoding="utf-8")))
    return out


def scan(root: Path) -> list[Finding]:
    out: list[Finding] = []
    for base, ext in WORD_ROOTS:
        for path in sorted((root / base).rglob("*" + ext)):
            rel = path.relative_to(root).as_posix()
            if not any(s in rel for s in WORD_SKIP):
                out.extend(check_words(rel, path.read_text(encoding="utf-8")))
    for roots, ext, check in ((IOS_ROOTS, ".swift", check_ios), (ANDROID_ROOTS, ".kt", check_android)):
        for base in roots:
            for path in sorted((root / base).rglob("*" + ext)):
                rel = path.relative_to(root).as_posix()
                if any(s in rel for s in SKIP):
                    continue
                body = path.read_text(encoding="utf-8")
                out.extend(check(rel, body))
                out.extend(check_parts(rel, body))
    return out


def counts(found: list[Finding]) -> dict[str, dict[str, int]]:
    # These two may reach nothing, and the baseline must know them then too.
    table: dict[str, dict[str, int]] = defaultdict(dict, {"ios-typed-word": {}, "android-typed-word": {}})
    for (rule, file), n in Counter((f.rule, f.file) for f in found).items():
        table[rule][file] = n
    return {rule: dict(sorted(files.items())) for rule, files in sorted(table.items())}


def compare(now: dict[str, dict[str, int]], base: dict[str, dict[str, int]]) -> tuple[list[str], int]:
    """Files that gained hand-written values, and how many places the baseline could drop."""
    worse: list[str] = []
    slack = 0
    if base:  # a rule the baseline doesn't know yet starts with what is there
        base = {**{rule: files for rule, files in now.items() if rule not in base}, **base}
    for rule in sorted(set(now) | set(base)):
        files = set(now.get(rule, {})) | set(base.get(rule, {}))
        for file in sorted(files):
            a, b = now.get(rule, {}).get(file, 0), base.get(rule, {}).get(file, 0)
            if a > b:
                worse.append(f"{rule}: {file}: {b} → {a}")
            slack += max(0, b - a)
    return worse, slack


def self_test() -> int:
    ios = """
        Text(title)
            .font(.system(size: 13.5, weight: .semibold))
        Image(systemName: "gear")
            .font(.system(size: 14, weight: .semibold))
        Image(systemName: "gear")
            .font(.system(size: 18))
        HStack(spacing: 10) { Text("a").padding(.horizontal, 14) }
        VStack(spacing: PocketIonSpacing.s8) { Text("b").padding(.horizontal, PocketIonSpacing.s16).padding(0) }
        RoundedRectangle(cornerRadius: 18)
        // ui-standard-allow: ios-color matches the scanner's viewfinder
        Color(red: 0, green: 0, blue: 0)
        Color(red: 0.06, green: 0.73, blue: 0.51)
        .antigravityLiquidGlassSheet(detents: [.fraction(0.76), .large])
        .popover(isPresented: $shown) { Text("c") }
        .sheet(isPresented: $shown) { PocketIonModalSheet(.list, header: .title("d")) { Text("e") } }
    """
    got = [(f.rule, f.value) for f in check_ios("x.swift", ios)]
    want = [("ios-text-size", "13.5"), ("ios-icon-size", "14"), ("ios-space", "14"), ("ios-space", "10"), ("ios-radius", "18"), ("ios-color", "Color(red:"), ("ios-sheet-height", "detents: ["), ("ios-popup", ".popover")]
    assert got == want, got
    android = """
        Text(style = style.typography.rowTitle.copy(fontSize = 15.sp))
        Modifier.padding(start = 20.dp, end = spacing.s12).clip(RoundedCornerShape(14.dp))
        Arrangement.spacedBy(8.dp)
        Color(0xFF123456)
        Modifier.size(24.dp)
        AlertDialog(onDismissRequest = onDismiss)
        PocketIonConfirmDialog(title = title)
    """
    got = [(f.rule, f.value) for f in check_android("x.kt", android)]
    want = [("android-text-size", "15"), ("android-space", "20"), ("android-radius", "14"), ("android-space", "8"), ("android-color", "Color(0xFF123456)"), ("android-popup", "AlertDialog")]
    assert got == want, got
    assert compare({"r": {"a": 2, "b": 1}}, {"r": {"a": 1, "b": 3}}) == (["r: a: 1 → 2"], 2)
    assert compare({"r": {"a": 1}, "new": {"a": 5}}, {"r": {"a": 1}}) == ([], 0)
    said = '''
        Text(lang.t("Failed to reach the host", "无法连接主机"))
        Text(lang.t("\\(hostName) is offline", "\\(hostName) 已离线"))
        Text(lang.t("\\(minutes) min ago", "\\(minutes) 分钟前"))
        Text(lang.t(
            "Loading...",
            "加载中…"
        ))
        ProgressRing().accessibilityLabel(lang.t("Loading files", "正在加载文件"))
        let id = "host"
        // ui-standard-allow: ios-word the name of Antigravity's own setting
        Text(lang.t("Desktop", "桌面端"))
        Button(lang.t(
            "Retry", "重试")) {}
        Text(LiveActivityLocale.t("Failed", "失败", isChinese: isZh))
    '''
    got = [(f.rule, f.line, f.value) for f in check_words("x.swift", said)]
    want = [("ios-word", 2, "host"), ("ios-word", 2, "Failed to"), ("ios-word", 2, "主机"), ("ios-word", 5, "..."), ("ios-word", 5, "Loading"), ("ios-word", 5, "加载中"),
            ("ios-typed-word", 13, "Retry"), ("ios-typed-word", 15, "Failed"), ("ios-time", 4, "\\(minutes) min ago"), ("ios-time", 4, "分钟前")]
    assert got == want, got
    got = [f.value for f in check_words("x.kt", 'Text(tr("${host.name}: $n sessions", "$n 个会话")); val a = "$n min ago"')]
    assert got == ["sessions", "会话", "$n min ago"], got
    got = [f.value for f in check_parts("x.swift", "ProgressView()\nProgressView(value: 0.5)\nprivate var topBar: some View {\nvar emptyStateCard: some View {")]
    assert got == ["ProgressView()", "var topBar", "var emptyStateCard"], got
    tokens = '''
        enum Radii {
            static let card: CGFloat = PocketIonSpec.Corner.box
            static let group: CGFloat = card
            static let sheet: CGFloat = 44
        }
        enum Button { static let height: CGFloat = PocketIonSpec.Button.chip }
        reduceMotion
            ? .easeOut(duration: 0.15)
            : .spring(response: 0.3)
        .easeOut(duration: reduceMotion ? 0.12 : Spec.long)
        reduceMotion ? .easeOut(duration: Spec.fade) : .easeOut(duration: 0.18)
        .easeOut(duration: reduceMotion ? Spec.reduceMotionFade : 0.18)
    '''
    got = [f.value for f in check_tokens("x.swift", tokens, {"Radii": ("card", "group", "sheet", "gone", "height"), "Button": ("height",)})]
    assert got == ["Radii.sheet = 44", "Radii.gone = missing", "Radii.height = missing"], got
    fades = ["a fade of 0.15 under Reduce Motion", "a fade of 0.12 under Reduce Motion"]
    for file in ("AntigravityMotion.swift", "Page.swift"):
        got = [f.value for f in check_fades(file, tokens)]
        assert got == fades, (file, got)
    tokens = '''
        data class Radii(val card: Dp = UeSpec.Corner.BOX.dp, val sheet: Dp = 28.dp)
        reducedMotion -> tween(REDUCED_MOTION_FADE_MS)
        reducedMotion -> tween(durationMillis = 150)
        if (reducedMotion) tween(0) else tween(120)
        tween(durationMillis = if (reducedMotion) 100 else 300)
    '''
    got = [f.value for f in check_tokens("x.kt", tokens.replace(", val", ",\n val"), {"Radii": ("card", "sheet")})]
    assert got == ["Radii.sheet = 28.dp)"], got
    for file in ("ui/motion/x.kt", "ui/chat/x.kt"):
        got = [f.value for f in check_fades(file, tokens)]
        assert got == ["a fade of 150 under Reduce Motion", "a fade of 100 under Reduce Motion"], (file, got)
    page = '''
        enter = if (reducedMotion) {
            fadeIn(animationSpec = tween(durationMillis = 120))
        } else { fadeIn(tween(90)) }
        withAnimation(isOpen && !reduceMotion ? .easeInOut(duration: 0.25) : nil)
        .animation(reduceMotion ? nil : .easeOut(duration: 0.16), value: isOpen)
        scale = if (reducedMotion) 0.5f else 1f
    '''
    got = [f.value for f in check_fades("ui/chat/x.kt", page)]
    assert got == ["a fade of 120 under Reduce Motion"], got
    theme = '''
        data class Colors(
            val isDark: Boolean,
            val canvas: Color,
            val slot: Color = if (isDark) Color(UeSpec.Palette.AMBER_DARK) else Color(UeSpec.Palette.AMBER_LIGHT),
            val well: Color = if (isDark) Color(UeSpec.Palette.WELL_DARK) else Color(0xFFEEF0F3),
        ) {
            val card = Color(UeSpec.Palette.CARD_DARK)
        }
        object Themes {
            val Dark = Colors(
                canvas = Color(UeSpec.Palette.CANVAS_DARK),
                ink = Color(UeSpec.Palette.INK_DARK),
            )
            val Light = Colors(
                canvas = Color(UeSpec.Palette.CANVAS_LIGHT),
                ink = Color(0xFF0C0D10),
            )
        }
        data class Profile(val corner: Dp = UeSpec.Corner.BOX.dp) {
            fun of(sdk: Int) = when {
                sdk >= 36 -> Profile(
                    corner = UeSpec.Corner.BOX.dp,
                )
                else -> Profile(
                    corner = 18.dp,
                )
            }
        }
    '''
    got = [f.value for f in check_tokens("x.kt", theme, {"Colors": ("slot", "well", "card"), "Themes": ("canvas", "ink", "slot"), "Profile": ("corner",)})]
    assert got == ["Colors.well = if (isDark) Color(UeSpec.Palette.WELL_DARK) else Color(0xFFEEF0F3)", "Themes.ink = Color(0xFF0C0D10)", "Themes.slot = missing", "Profile.corner = 18.dp"], got
    print("verify_ui_standard self-test passed")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--list", action="store_true")
    ap.add_argument("--summary", action="store_true")
    ap.add_argument("--update", action="store_true")
    ap.add_argument("--self-test", action="store_true")
    ap.add_argument("--file", default="", help="only files whose path contains this")
    ap.add_argument("--root", type=Path, default=ROOT)
    args = ap.parse_args()
    if args.self_test:
        return self_test()

    # Not counted against the baseline: a token that types its number again is wrong at once
    typed = scan_tokens(args.root)
    if typed:
        print("✗ A token has its own number again, so changing the data no longer changes the app:")
        for f in typed:
            print(f"  {f.file}{f':{f.line}' if f.line else ''}: {f.value} → {f.use}")
        return 1

    found = [f for f in scan(args.root) if args.file in f.file]
    if args.list:
        for f in found:
            print(f"{f.file}:{f.line}: {f.rule}: {f.value} → {f.use}")
        print(f"{len(found)} places")
        return 0
    if args.summary:
        per = Counter(f.file for f in found)
        for file, n in per.most_common():
            kinds = Counter(f.rule.split("-", 1)[1] for f in found if f.file == file)
            print(f"{n:4}  {file}  " + ", ".join(f"{k} {v}" for k, v in kinds.most_common()))
        print(f"{len(found)} places in {len(per)} files: " + ", ".join(f"{k} {v}" for k, v in sorted(Counter(f.rule for f in found).items())))
        return 0

    now = counts(found)
    base = json.loads(BASELINE.read_text()) if BASELINE.exists() else {}
    worse, slack = compare(now, base)
    if args.update:
        if BASELINE.exists() and worse:
            print("✗ The baseline only goes down:\n  " + "\n  ".join(worse))
            return 1
        BASELINE.write_text(json.dumps(now, indent=1, sort_keys=True) + "\n")
        print(f"✓ Baseline: {len(found)} places left")
        return 0
    if worse:
        print("✗ Made by hand where the standard has a value, a part or a word (see docs/ue/STANDARD.md):\n  " + "\n  ".join(worse))
        print("  python3 verification/verify_ui_standard.py --list --file <name>   shows each place and what to write instead")
        return 1
    print(f"✓ UI standard: {len(found)} places left that are made by hand, none new" + (f"; {slack} fewer than the baseline, run --update" if slack else ""))
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except BrokenPipeError:  # `--list | head`
        sys.exit(0)
