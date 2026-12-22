#!/usr/bin/env python3
"""PR / pre-push test-gap guard (`scripts/test-gap-guard.py`).

Answers one question for a branch diff (merge-base(origin/main, HEAD)..HEAD):
"does this change need new or updated tests, and did it bring them?"

Four checks, cheapest first:

1. STALE_TEST_ID (hard error, no waiver except an explicit `test-gap-guard: ignore-id <id>` line):
   an accessibility identifier / Compose testTag string literal was removed from app sources,
   no longer exists anywhere in app sources at HEAD, but a UI test still references it.
   Those tests will fail on the next Batch E2E run, so the push / PR is stopped now.
   UNKNOWN_TEST_ID (same severity and waiver) covers what the diff cannot show: an iOS / watchOS UI
   test queries a literal identifier that no app source produces, removed long ago or never there.
   "Must not exist" assertions on such an id always pass, so they only cost E2E time.
   Only references this branch adds or breaks block it; ones already unknown at the merge-base are listed.
2. MUST_REVIEW (blocks the PR unless tests changed or the PR body carries a waiver line
   `无需新增用例：<reason>` / `No new tests needed: <reason>`):
   - the release classifier from `scripts/audit-release-e2e-gaps.py`, run on the whole diff;
   - impact signals beyond UI: KMP core-domain/model, RPC/relay protocol, auth/pairing/keychain,
     sync/store/cache, cross-platform runtime changes, and large runtime diffs.
3. Smoke-plan outputs for CI: `ui_smoke` (`ui-smoke` PR label -> run the XCUITest smoke
   subset on the PR; otherwise XCUITests wait for Batch E2E) and `kmp_ios_tests` (shared Kotlin sources that compile
   for iOS changed -> run `iosSimulatorArm64Test` on the PR).

Modes:
- `--mode pre-push`: prints the report; exits 1 only on STALE_TEST_ID (MUST_REVIEW is advice,
  because the PR body does not exist yet).
- `--mode ci`: exits 1 on STALE_TEST_ID or an unwaived MUST_REVIEW.
- `--mode report`: never fails (used by the CR agent context).
"""
from __future__ import annotations

import argparse
import importlib.util
import json
import os
import re
import subprocess
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[1]

WAIVER_RE = re.compile(
    r"^[ \t>*\-]*(?:无需新增用例|不需要新增用例|No new tests needed)[ \t]*[:：][ \t]*(?P<reason>\S.{3,})$",
    re.IGNORECASE | re.MULTILINE,
)
IGNORE_ID_RE = re.compile(r"test-gap-guard:\s*ignore-id\s+(?P<id>[A-Za-z0-9_.:-]+)", re.IGNORECASE)

# Identifier-shaped string literals: lower-kebab/snake with at least one separator,
# e.g. "btn-chat-more", "composer_btn_send". Plain words ("status") are too ambiguous.
ID_LITERAL_RE = re.compile(r'"([a-z][a-z0-9]*(?:[-_][a-z0-9]+)+)"')

IOS_APP_SOURCE_PREFIXES = ("apps/ios/App/", "apps/ios/Watch/", "apps/ios/Extensions/", "apps/ios/SharedUI/", "apps/ios/Packages/")
ANDROID_APP_SOURCE_PREFIXES = ("apps/android/",)
UI_TEST_PREFIXES = ("tests/ios-ui/", "tests/watchos-ui/")
ANDROID_UI_TEST_MARKERS = ("/src/androidTest/", "/src/test/")

KMP_IOS_SOURCE_RE = re.compile(r"^shared/[^/]+/src/(commonMain|iosMain|nativeMain|appleMain)/")
KMP_TEST_RE = re.compile(r"^shared/[^/]+/src/\w*Test/")

LARGE_RUNTIME_DIFF_LINES = 600

SOURCE_EXTS = (".swift", ".kt", ".kts", ".py", ".ts", ".tsx", ".m", ".h")


@dataclass(frozen=True)
class ChangedFile:
    status: str
    path: str
    added: int
    deleted: int


@dataclass(frozen=True)
class Signal:
    key: str
    title: str
    files: tuple[str, ...]
    wants: str


@dataclass
class GuardResult:
    base: str
    head: str
    changed: list[ChangedFile]
    stale_ids: list[dict[str, Any]] = field(default_factory=list)
    ignored_ids: list[str] = field(default_factory=list)
    inherited_ids: list[str] = field(default_factory=list)
    classifier: dict[str, Any] = field(default_factory=dict)
    signals: list[Signal] = field(default_factory=list)
    waiver_reason: str = ""
    ui_smoke: bool = False
    ui_smoke_reasons: list[str] = field(default_factory=list)
    kmp_ios_tests: bool = False

    @property
    def must_review(self) -> list[str]:
        items = [f"[classifier] {r}" for item in self.classifier.get("mustReview", []) for r in item.get("reasons", [])]
        items += [f"[{s.key}] {s.title}" for s in self.signals]
        return items

    @property
    def blocked_by_gap(self) -> bool:
        return bool(self.must_review) and not self.waiver_reason


# ---------------------------------------------------------------------------- git


def _git(args: list[str], repo_root: Path = REPO_ROOT) -> str:
    return subprocess.check_output(["git", *args], cwd=repo_root, text=True, stderr=subprocess.DEVNULL)


def resolve_base(base: str, head: str, repo_root: Path = REPO_ROOT) -> str:
    try:
        return _git(["merge-base", base, head], repo_root).strip()
    except subprocess.CalledProcessError:
        return base


def changed_files(base: str, head: str, repo_root: Path = REPO_ROOT) -> list[ChangedFile]:
    status_by_path: dict[str, str] = {}
    for row in _git(["diff", "--name-status", "--no-renames", f"{base}..{head}"], repo_root).splitlines():
        parts = row.split("\t")
        if len(parts) >= 2:
            status_by_path[parts[-1]] = parts[0][:1]
    out: list[ChangedFile] = []
    for row in _git(["diff", "--numstat", "--no-renames", f"{base}..{head}"], repo_root).splitlines():
        parts = row.split("\t")
        if len(parts) < 3:
            continue
        added = int(parts[0]) if parts[0].isdigit() else 0
        deleted = int(parts[1]) if parts[1].isdigit() else 0
        out.append(ChangedFile(status_by_path.get(parts[2], "M"), parts[2], added, deleted))
    return out


def removed_lines(base: str, head: str, paths: list[str], repo_root: Path = REPO_ROOT) -> list[str]:
    if not paths:
        return []
    diff = _git(["diff", "--no-renames", "-U0", f"{base}..{head}", "--", *paths], repo_root)
    return [ln[1:] for ln in diff.splitlines() if ln.startswith("-") and not ln.startswith("---")]


# ---------------------------------------------------------------------- path kinds


def is_ui_test_file(path: str) -> bool:
    return path.startswith(UI_TEST_PREFIXES) or (
        path.startswith("apps/android/") and any(m in path for m in ANDROID_UI_TEST_MARKERS)
    )


def is_app_source(path: str) -> bool:
    if not path.endswith((".swift", ".kt")) or is_test_file(path):
        return False
    return path.startswith(IOS_APP_SOURCE_PREFIXES) or path.startswith(ANDROID_APP_SOURCE_PREFIXES)


def is_test_file(path: str) -> bool:
    return (
        path.startswith(("tests/", "verification/"))
        or "/Tests/" in path
        or "/src/test/" in path
        or "/src/androidTest/" in path
        or bool(KMP_TEST_RE.match(path))
        or path.endswith(("Tests.swift", "Test.kt", "UITests.swift"))
    )


def is_runtime_source(path: str) -> bool:
    if is_test_file(path) or not path.endswith(SOURCE_EXTS):
        return False
    return path.startswith(("apps/ios/", "apps/android/", "shared/")) or path == "scripts/mac-companion-bridge.py"


def platform_of(path: str) -> str:
    if path.startswith("apps/ios/") or path.startswith("tests/ios-ui/") or path.startswith("tests/watchos-ui/"):
        return "ios"
    if path.startswith("apps/android/"):
        return "android"
    if path.startswith("shared/"):
        return "shared"
    return "other"


# ------------------------------------------------------------------ 1. stale IDs


def _git_grep_literals(head: str, literals: list[str], pathspecs: list[str], repo_root: Path) -> list[tuple[str, int, str]]:
    """(path, line, matched literal) for every occurrence of any literal at `head`."""
    if not literals:
        return []
    args = ["grep", "-n", "-o", "-F"]
    for lit in literals:
        args += ["-e", lit]
    try:
        out = _git([*args, head, "--", *pathspecs], repo_root)
    except subprocess.CalledProcessError:  # exit 1 = no match
        return []
    hits: list[tuple[str, int, str]] = []
    for row in out.splitlines():
        # <head>:<path>:<line>:<match>
        rest = row[len(head) + 1 :] if row.startswith(head + ":") else row
        path, line, match = rest.split(":", 2)
        hits.append((path, int(line), match))
    return hits


def _git_grep_lines(head: str, pattern: str, pathspecs: list[str], repo_root: Path) -> list[tuple[str, int, str]]:
    """(path, line, text) for every Swift line at `head` matching a basic regex."""
    try:
        out = _git(["grep", "-n", "-e", pattern, head, "--", *(f"{p}*.swift" for p in pathspecs)], repo_root)
    except subprocess.CalledProcessError:  # exit 1 = no match
        return []
    rows = (row[len(head) + 1 :].split(":", 2) for row in out.splitlines())
    return [(path, int(line), text) for path, line, text in rows]


def find_stale_test_ids(base: str, head: str, changed: list[ChangedFile], repo_root: Path = REPO_ROOT) -> list[dict[str, Any]]:
    app_paths = [c.path for c in changed if is_app_source(c.path)]
    removed_ids = sorted({m for ln in removed_lines(base, head, app_paths, repo_root) for m in ID_LITERAL_RE.findall(ln)})
    if not removed_ids:
        return []
    literals = [f'"{i}"' for i in removed_ids]
    app_hits = _git_grep_literals(head, literals, ["apps/ios", "apps/android"], repo_root)
    still_in_app = {m.strip('"') for path, _, m in app_hits if is_app_source(path)}
    gone = [i for i in removed_ids if i not in still_in_app]
    if not gone:
        return []
    test_hits = _git_grep_literals(head, [f'"{i}"' for i in gone], ["tests/ios-ui", "tests/watchos-ui", "apps/android"], repo_root)
    refs: dict[str, list[str]] = {}
    for path, line, m in test_hits:
        if is_ui_test_file(path) and path.endswith((".swift", ".kt")):
            refs.setdefault(m.strip('"'), []).append(f"{path}:{line}")
    return [{"id": i, "references": refs[i]} for i in gone if i in refs]


# Literal element queries: `app.buttons["btn-x"]`, `descendants(matching: .any)["x-y"]`.
TEST_QUERY_RE = re.compile(r'[\w)]\["([a-z][a-z0-9]*(?:[-_][A-Za-z0-9.]+)+)"\]')
ELEMENT_QUERY_RE = re.compile(
    r"(?:buttons|staticTexts|otherElements|textFields|textViews|images|cells|switches|scrollViews|sheets|menuItems"
    r"|descendants\(matching: \.\w+\))$"
)
SWIFT_INTERPOLATION_RE = re.compile(r"\\\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\)")
QUOTED_RE = re.compile(r'"([^"\n]*)"')


def find_unknown_test_ids(head: str, repo_root: Path = REPO_ROOT) -> list[dict[str, Any]]:
    """Identifiers iOS / watchOS UI tests query that no iOS app source produces (literal or interpolated)."""
    refs: dict[str, list[str]] = {}
    for path, line, text in _git_grep_lines(head, '\\["[a-z]', list(UI_TEST_PREFIXES), repo_root):
        if text.lstrip().startswith("//"):
            continue
        for m in TEST_QUERY_RE.finditer(text):
            if ELEMENT_QUERY_RE.search(text[: m.start() + 1]):
                refs.setdefault(m.group(1), []).append(f"{path}:{line}")
    if not refs:
        return []
    literals: set[str] = set()
    patterns: set[str] = set()
    for path, _, text in _git_grep_lines(head, '"', list(IOS_APP_SOURCE_PREFIXES), repo_root):
        if not is_app_source(path) or text.lstrip().startswith("//"):
            continue
        # NUL marks an interpolation, so quotes nested inside it do not split the outer literal.
        for lit in QUOTED_RE.findall(SWIFT_INTERPOLATION_RE.sub("\0", text)):
            if "\0" in lit:
                # `"\(idPrefix)-5h"` may build any id ending in -5h; `"\(a)-\(b)"` says nothing.
                if re.search(r"[A-Za-z0-9]", lit):
                    patterns.add(".+".join(re.escape(p) for p in lit.split("\0")))
            else:
                literals.add(lit)
        literals.update(QUOTED_RE.findall(text))
    dynamic = re.compile("|".join(sorted(patterns))) if patterns else None
    return [
        {"id": i, "unknown": True, "references": refs[i]}
        for i in sorted(refs)
        if i not in literals and not (dynamic and dynamic.fullmatch(i))
    ]


# Shared identifier constants (`apps/ios/SharedUI/AccessibilityIDs/PocketIonAccessibilityID.swift`).
# Views and UI tests both use `PocketIonAccessibilityID.<Namespace>.<name>`; removing a constant
# breaks the UI-test build, but a view that STOPS using a constant (switching to another id) leaves
# the constant compiling while no element carries it any more. That case is checked here.
SHARED_ID_FILE = "apps/ios/SharedUI/AccessibilityIDs/PocketIonAccessibilityID.swift"
SHARED_ID_REF_RE = re.compile(r"PocketIonAccessibilityID\.([A-Z][A-Za-z0-9]*)\.([a-z][A-Za-z0-9]*)\b(?!\s*\()")
SHARED_ID_DECL_RE = re.compile(r'static\s+let\s+([a-z][A-Za-z0-9]*)\s*=\s*"([^"]+)"')
SHARED_ID_NS_RE = re.compile(r"\benum\s+([A-Z][A-Za-z0-9]*)\b")


def _shared_id_values(head: str, repo_root: Path) -> dict[str, str]:
    """`Namespace.name` -> identifier value, parsed from the shared constants file at `head`."""
    try:
        text = _git(["show", f"{head}:{SHARED_ID_FILE}"], repo_root)
    except subprocess.CalledProcessError:
        return {}
    values: dict[str, str] = {}
    namespace = ""
    for line in text.splitlines():
        ns = SHARED_ID_NS_RE.search(line)
        if ns and ns.group(1) != "PocketIonAccessibilityID":
            namespace = ns.group(1)
        decl = SHARED_ID_DECL_RE.search(line)
        if decl and namespace:
            values[f"{namespace}.{decl.group(1)}"] = decl.group(2)
    return values


def find_stale_shared_id_refs(base: str, head: str, changed: list[ChangedFile], repo_root: Path = REPO_ROOT) -> list[dict[str, Any]]:
    """Shared constants this diff stopped using in app sources that UI tests still query."""
    ios_paths = [c.path for c in changed if is_app_source(c.path) and c.path.startswith("apps/ios/") and c.path != SHARED_ID_FILE]
    dropped = {f"{a}.{b}" for ln in removed_lines(base, head, ios_paths, repo_root) for a, b in SHARED_ID_REF_RE.findall(ln)}
    if not dropped:
        return []
    values = _shared_id_values(head, repo_root)
    literals = [f"PocketIonAccessibilityID.{k}" for k in sorted(dropped)]
    still_used: set[str] = set()
    for path, _, m in _git_grep_literals(head, literals, ["apps/ios"], repo_root):
        if path != SHARED_ID_FILE and is_app_source(path):
            still_used.add(m.removeprefix("PocketIonAccessibilityID."))
    gone = [k for k in sorted(dropped) if k not in still_used and k in values]
    if not gone:
        return []
    refs: dict[str, list[str]] = {}
    for path, line, m in _git_grep_literals(head, [f"PocketIonAccessibilityID.{k}" for k in gone], ["tests/ios-ui", "tests/watchos-ui"], repo_root):
        if is_ui_test_file(path):
            refs.setdefault(m.removeprefix("PocketIonAccessibilityID."), []).append(f"{path}:{line}")
    return [
        {"id": values[k], "constant": f"PocketIonAccessibilityID.{k}", "references": refs[k]}
        for k in gone
        if k in refs
    ]


# ------------------------------------------------------------ 2. impact signals


def _load_release_classifier():
    spec = importlib.util.spec_from_file_location("audit_release_e2e_gaps", REPO_ROOT / "scripts" / "audit-release-e2e-gaps.py")
    if spec is None or spec.loader is None:
        raise RuntimeError("cannot load scripts/audit-release-e2e-gaps.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


def _filter_classifier(result: dict[str, Any], changed: list[ChangedFile]) -> dict[str, Any]:
    """Keep the release classifier's PR-relevant rules.

    - The "protocol surface without live-RPC verifier" rule is replaced by the `rpc-relay`
      signal, which also accepts protocol unit tests (almost every PR touches core-protocol).
    - "Dual-platform ... missed <X> parity" is dropped when the PR changed a test on <X>.
    """
    tested = {platform_of(c.path) for c in changed if is_test_file(c.path)}
    kept: list[dict[str, Any]] = []
    for item in result.get("mustReview", []):
        reasons = []
        for r in item.get("reasons", []):
            if r.startswith("Modified Connect-RPC / protocol surface"):
                continue
            if "missed iOS XCUITest parity" in r and "ios" in tested:
                continue
            if "missed Android E2E parity" in r and "android" in tested:
                continue
            reasons.append(r)
        if reasons:
            kept.append({**item, "reasons": reasons})
    return {**result, "mustReview": kept, "mustReviewCount": len(kept)}


def run_release_classifier(subject: str, changed: list[ChangedFile]) -> dict[str, Any]:
    mod = _load_release_classifier()
    commit = mod.AuditedCommit(
        sha="0" * 40,
        subject=subject,
        changes=tuple(mod.FileChange(status=c.status, path=c.path) for c in changed),
    )
    return _filter_classifier(mod.audit_commits([commit]), changed)


SIGNAL_RULES: list[tuple[str, str, Any, Any, str]] = [
    (
        "kmp-core",
        "KMP shared core (domain/model/protocol/markdown) logic changed without shared commonTest/jvmTest updates",
        lambda p: bool(re.match(r"^shared/core-(domain|model|protocol|markdown)/src/(commonMain|iosMain|jvmMain|nativeMain)/", p)),
        lambda p: bool(KMP_TEST_RE.match(p)),
        "shared/<module>/src/commonTest/",
    ),
    (
        "rpc-relay",
        "Connect-RPC / relay / companion protocol changed without protocol tests or live-RPC verifier updates",
        lambda p: (
            p.startswith(("apps/ios/Packages/AntigravityData/Sources/AntigravityData/Protocol/", "shared/core-protocol/src/"))
            or p == "scripts/mac-companion-bridge.py"
            or re.search(r"(?i)relay", p.rsplit("/", 1)[-1]) is not None
        )
        and not is_test_file(p),
        lambda p: p.startswith("verification/verify-")
        or p in {"verification/verify_compat_guardrails.py", "scripts/test_upstream.py"}
        or (p.startswith("shared/core-protocol/") and KMP_TEST_RE.match(p) is not None)
        or "AntigravityData/Tests/" in p,
        "shared/core-protocol/src/commonTest/, AntigravityData/Tests/, verification/verify-live-rpc-flow.py",
    ),
    (
        "auth",
        "Auth / sign-in / pairing / keychain / token code changed without tests",
        lambda p: is_runtime_source(p)
        and re.search(r"(?i)(auth|login|signin|sign-in|pairing|keychain|credential|(?<!design)token)", p.rsplit("/", 1)[-1]) is not None,
        None,
        "a test on the same platform (AntigravityData/Tests/, shared commonTest, Android test/androidTest)",
    ),
    (
        "sync-store",
        "Sync / store / cache / projection code changed without tests",
        lambda p: is_runtime_source(p)
        and re.search(r"(?i)(sync|/store/|store\.|cache|projection|persist)", p) is not None,
        None,
        "a test on the same platform (shared/core-domain/src/commonTest/, AntigravityData/Tests/)",
    ),
]


def compute_signals(changed: list[ChangedFile]) -> list[Signal]:
    paths = [c.path for c in changed]
    signals: list[Signal] = []
    for key, title, touches, covers, wants in SIGNAL_RULES:
        hit = [p for p in paths if touches(p)]
        if covers is None:
            hit_platforms = {platform_of(p) for p in hit}
            covered = any(is_test_file(p) and platform_of(p) in hit_platforms for p in paths)
        else:
            covered = any(covers(p) for p in paths)
        if hit and not covered:
            signals.append(Signal(key, title, tuple(hit[:8]), wants))

    runtime = [c for c in changed if is_runtime_source(c.path)]
    platforms = sorted({platform_of(c.path) for c in runtime} - {"other"})
    if len(platforms) >= 2 and not any(is_test_file(c.path) for c in changed):
        signals.append(
            Signal(
                "cross-platform",
                f"Runtime change spans {', '.join(platforms)} but no test changed on any platform",
                tuple(sorted({c.path for c in runtime})[:8]),
                "a test per changed platform (" + ", ".join(platforms) + ")",
            )
        )

    runtime_lines = sum(c.added + c.deleted for c in runtime)
    if runtime_lines >= LARGE_RUNTIME_DIFF_LINES and not any(is_test_file(c.path) for c in changed):
        signals.append(
            Signal(
                "large-diff",
                f"Large runtime diff ({runtime_lines} lines) with no test changes",
                tuple(c.path for c in sorted(runtime, key=lambda c: -(c.added + c.deleted))[:8]),
                "tests for the riskiest changed paths",
            )
        )
    return signals


# ------------------------------------------------------------- 3. smoke outputs


def compute_smoke(changed: list[ChangedFile], labels: list[str]) -> tuple[bool, list[str], bool]:
    reasons = ["`ui-smoke` label"] if "ui-smoke" in labels else []
    kmp_ios = any(KMP_IOS_SOURCE_RE.match(c.path) or KMP_TEST_RE.match(c.path) for c in changed) or "kmp-ios" in labels
    return bool(reasons), reasons, kmp_ios


# --------------------------------------------------------------------- driver


def run_guard(base: str, head: str, subject: str, pr_body: str, labels: list[str], repo_root: Path = REPO_ROOT) -> GuardResult:
    merge_base = resolve_base(base, head, repo_root)
    changed = changed_files(merge_base, head, repo_root)
    result = GuardResult(base=merge_base, head=head, changed=changed)
    ignored = {m.group("id") for m in IGNORE_ID_RE.finditer(pr_body or "")}
    stale = find_stale_test_ids(merge_base, head, changed, repo_root)
    stale += find_stale_shared_id_refs(merge_base, head, changed, repo_root)
    known = {s["id"] for s in stale}
    # A branch cut before main cleaned up its unknown ids still carries them: not this change's fault.
    # Counting references (lines move) still catches a new query of an id that was unknown already.
    at_base = {u["id"]: len(u["references"]) for u in find_unknown_test_ids(merge_base, repo_root)}
    for u in find_unknown_test_ids(head, repo_root):
        if len(u["references"]) <= at_base.get(u["id"], 0):
            result.inherited_ids.append(u["id"])
        elif u["id"] not in known:
            stale.append(u)
    result.stale_ids = [s for s in stale if s["id"] not in ignored]
    result.ignored_ids = sorted(s["id"] for s in stale if s["id"] in ignored)
    result.classifier = run_release_classifier(subject or "chore: branch diff", changed)
    result.signals = compute_signals(changed)
    waiver = WAIVER_RE.search(pr_body or "")
    result.waiver_reason = waiver.group("reason").strip() if waiver else ""
    result.ui_smoke, result.ui_smoke_reasons, result.kmp_ios_tests = compute_smoke(changed, labels)
    return result


def render_markdown(r: GuardResult, mode: str) -> str:
    lines = ["## Test-gap guard", ""]
    lines.append(f"- Diff: `{r.base[:10]}..{r.head[:10] if len(r.head) > 10 else r.head}` ({len(r.changed)} files)")
    if r.stale_ids:
        lines += ["", "### ❌ UI tests use IDs the app does not have", ""]
        lines += [
            f"- `{s['id']}`" + (f" (`{s['constant']}`, no longer used by any view)" if s.get("constant") else "")
            + (" (not produced by any app source)" if s.get("unknown") else "")
            + f" → {', '.join(s['references'][:4])}"
            for s in r.stale_ids
        ]
        lines += ["", "Update those tests to the new identifier (or add a stable identifier back in app code). "
                  "Delete an assertion that only checks a removed element stays gone."]
    if r.ignored_ids:
        lines += ["", "- Ignored by PR body: " + ", ".join(f"`{i}`" for i in r.ignored_ids)]
    if r.inherited_ids:
        lines += ["", "- Unknown to the app already at the merge-base (not blocking): " + ", ".join(f"`{i}`" for i in r.inherited_ids)]
    gaps = r.must_review
    if gaps:
        head = "### ⚠️ Changes that need test review"
        if r.waiver_reason:
            head += f" (waived: {r.waiver_reason})"
        lines += ["", head, ""]
        for item in r.classifier.get("mustReview", []):
            for reason in item.get("reasons", []):
                lines.append(f"- **classifier**: {reason} → {', '.join(item.get('recommendedTargets', [])) or '—'}")
        for s in r.signals:
            lines.append(f"- **{s.key}**: {s.title} → add tests in {s.wants}")
            lines.append(f"  - files: {', '.join(f'`{f}`' for f in s.files)}")
        if not r.waiver_reason:
            lines += [
                "",
                "Add or update tests, or, if none are needed, put this line in the PR description:",
                "",
                "`无需新增用例：<原因>`",
            ]
    if not r.stale_ids and not gaps:
        lines += ["", "✅ No test gaps detected."]
    if r.ui_smoke or r.kmp_ios_tests:
        lines += ["", "### PR smoke plan", ""]
        if r.ui_smoke:
            lines.append("- XCUITest smoke subset: " + "; ".join(r.ui_smoke_reasons))
        if r.kmp_ios_tests:
            lines.append("- KMP `iosSimulatorArm64Test`: shared Kotlin sources compiled for iOS changed")
    if mode == "pre-push" and gaps:
        lines += ["", "(pre-push: advice only; the PR check blocks unless tests change or the PR has the waiver line)"]
    return "\n".join(lines) + "\n"


def to_json(r: GuardResult) -> dict[str, Any]:
    return {
        "base": r.base,
        "head": r.head,
        "changedFiles": len(r.changed),
        "staleTestIds": r.stale_ids,
        "ignoredIds": r.ignored_ids,
        "inheritedIds": r.inherited_ids,
        "mustReview": r.must_review,
        "classifierMustReview": r.classifier.get("mustReview", []),
        "signals": [{"key": s.key, "title": s.title, "files": list(s.files), "wants": s.wants} for s in r.signals],
        "waiverReason": r.waiver_reason,
        "blockedByGap": r.blocked_by_gap,
        "uiSmoke": r.ui_smoke,
        "uiSmokeReasons": r.ui_smoke_reasons,
        "kmpIosTests": r.kmp_ios_tests,
    }


# ------------------------------------------------------------------ self-test


def run_self_test() -> int:
    import tempfile

    def sh(cwd: Path, *args: str) -> None:
        subprocess.check_call(list(args), cwd=cwd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    with tempfile.TemporaryDirectory() as tmp:
        repo = Path(tmp)
        sh(repo, "git", "init", "-q", "-b", "main")
        sh(repo, "git", "config", "user.email", "t@example.invalid")
        sh(repo, "git", "config", "user.name", "t")
        view = repo / "apps/ios/App/Views/ChatView.swift"
        view.parent.mkdir(parents=True)
        view.write_text('Button("x").accessibilityIdentifier("btn-chat-more")\nText("y").accessibilityIdentifier("chat-title")\n')
        test = repo / "tests/ios-ui/AntigravityInteractiveUITests.swift"
        test.parent.mkdir(parents=True)
        test.write_text('func testX() { app.buttons["btn-chat-more"].tap(); app.staticTexts["chat-title"].tap() }\n')
        dom = repo / "shared/core-domain/src/commonMain/kotlin/Store.kt"
        dom.parent.mkdir(parents=True)
        dom.write_text("fun a() = 1\n")
        sh(repo, "git", "add", "-A")
        sh(repo, "git", "commit", "-qm", "base")
        sh(repo, "git", "checkout", "-qb", "feature")
        view.write_text('Button("x").accessibilityIdentifier("btn-chat-actions")\nText("y").accessibilityIdentifier("chat-title")\n')
        dom.write_text("fun a() = 2\n")
        sh(repo, "git", "commit", "-qam", "feat(ui): rename chat more button")

        r = run_guard("main", "HEAD", "feat(ui): rename chat more button", "", [], repo)
        assert [s["id"] for s in r.stale_ids] == ["btn-chat-more"], r.stale_ids
        assert any(s.key == "kmp-core" for s in r.signals), r.signals
        assert r.blocked_by_gap and r.kmp_ios_tests and not r.ui_smoke, to_json(r)
        assert run_guard("main", "HEAD", "feat(ui): x", "", ["ui-smoke"], repo).ui_smoke

        r2 = run_guard("main", "HEAD", "feat(ui): x", "Summary\n\n无需新增用例：只改了文案和常量\n", [], repo)
        assert r2.waiver_reason == "只改了文案和常量" and not r2.blocked_by_gap
        assert r2.stale_ids, "waiver must not hide stale IDs"

        r3 = run_guard("main", "HEAD", "feat(ui): x", "test-gap-guard: ignore-id btn-chat-more", [], repo)
        assert not r3.stale_ids and r3.ignored_ids == ["btn-chat-more"]

        test.write_text('func testX() { app.buttons["btn-chat-actions"].tap(); app.staticTexts["chat-title"].tap() }\n')
        (repo / "shared/core-domain/src/commonTest/kotlin").mkdir(parents=True)
        (repo / "shared/core-domain/src/commonTest/kotlin/StoreTest.kt").write_text("class StoreTest\n")
        sh(repo, "git", "add", "-A")
        sh(repo, "git", "commit", "-qm", "test: follow rename")
        r4 = run_guard("main", "HEAD", "feat(ui): rename chat more button", "", [], repo)
        assert not r4.stale_ids and not r4.blocked_by_gap, to_json(r4)

        # Shared constants: a view stops using PocketIonAccessibilityID.Chat.more -> stale.
        ids = repo / SHARED_ID_FILE
        ids.parent.mkdir(parents=True)
        ids.write_text(
            'public enum PocketIonAccessibilityID {\n    public enum Chat {\n'
            '        public static let more = "btn-chat-more-menu"\n'
            '        public static let title = "chat-title"\n    }\n}\n'
        )
        view.write_text(
            'Button("x").accessibilityIdentifier(PocketIonAccessibilityID.Chat.more)\n'
            'Text("y").accessibilityIdentifier(PocketIonAccessibilityID.Chat.title)\n'
        )
        test.write_text('func testX() { app.buttons[PocketIonAccessibilityID.Chat.more].tap() }\n')
        sh(repo, "git", "add", "-A")
        sh(repo, "git", "commit", "-qm", "refactor: shared ids")
        sh(repo, "git", "branch", "-f", "main", "HEAD")
        view.write_text('Button("x").accessibilityIdentifier("btn-chat-overflow")\nText("y").accessibilityIdentifier(PocketIonAccessibilityID.Chat.title)\n')
        sh(repo, "git", "commit", "-qam", "feat(ui): new overflow button")
        r5 = run_guard("main", "HEAD", "feat(ui): new overflow button", "", [], repo)
        assert [(s["id"], s.get("constant")) for s in r5.stale_ids] == [("btn-chat-more-menu", "PocketIonAccessibilityID.Chat.more")], r5.stale_ids

        # Queries of ids the app never had block the branch that adds them; interpolated ids are fine.
        view.write_text(
            'Text("y").accessibilityIdentifier("chat-title")\n'
            'Text("z").accessibilityIdentifier("row-\\(kind.map { "x\\($0)" } ?? "none")-\\(id)")\n'
            'Text("w").accessibilityIdentifier("\\(idPrefix)-5h")\n'
        )
        test.write_text(
            'let payload = ["session-name": "x"]; let s = streams["cid-sample"]\n'
            'XCTAssertFalse(app.buttons["btn-legacy-pill"].exists)\n'
            'app.descendants(matching: .any)["row-a-1"].firstMatch.tap(); app.buttons["usage-5h"].tap()\n'
            'app.staticTexts["chat-title"].tap()\n'
        )
        sh(repo, "git", "commit", "-qam", "test: legacy pill")
        r6 = run_guard("main", "HEAD", "test: x", "", [], repo)
        assert [s["id"] for s in r6.stale_ids] == ["btn-legacy-pill"], r6.stale_ids
        # Already on the base (branch cut before main cleaned it up): listed, not blocking...
        sh(repo, "git", "branch", "-f", "main", "HEAD")
        test.write_text("\n" + test.read_text())
        sh(repo, "git", "commit", "-qam", "test: move lines")
        r7 = run_guard("main", "HEAD", "test: x", "", [], repo)
        assert not r7.stale_ids and r7.inherited_ids == ["btn-legacy-pill"], to_json(r7)
        # ...unless the branch queries it once more, or removes the element an old query relies on.
        test.write_text(test.read_text() + 'XCTAssertFalse(app.buttons["btn-legacy-pill"].exists)\n')
        view.write_text(view.read_text().replace('"\\(idPrefix)-5h"', '"\\(idPrefix)-7d"'))
        sh(repo, "git", "commit", "-qam", "feat(ui): x")
        r8 = run_guard("main", "HEAD", "feat(ui): x", "", [], repo)
        assert [s["id"] for s in r8.stale_ids] == ["btn-legacy-pill", "usage-5h"], r8.stale_ids

    assert WAIVER_RE.search("- No new tests needed: docs-only rename") is not None
    assert WAIVER_RE.search("无需新增用例：") is None
    print("[test-gap-guard] self-test OK")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n", 1)[0])
    ap.add_argument("--base", default="origin/main", help="base ref; the merge-base with --head is used")
    ap.add_argument("--head", default="HEAD")
    ap.add_argument("--mode", choices=["pre-push", "ci", "report"], default="report")
    ap.add_argument("--subject", default=os.environ.get("PR_TITLE", ""), help="PR title / commit subject for the classifier")
    ap.add_argument("--pr-body-env", default="PR_BODY", help="env var holding the PR description")
    ap.add_argument("--labels", default=os.environ.get("PR_LABELS", ""), help="comma-separated PR labels")
    ap.add_argument("--json-out", default="")
    ap.add_argument("--markdown-out", default="")
    ap.add_argument("--github-output", default="")
    ap.add_argument("--self-test", action="store_true")
    args = ap.parse_args()

    if args.self_test:
        return run_self_test()

    subject = args.subject
    if not subject:
        try:
            subject = _git(["log", "-1", "--format=%s", args.head]).strip()
        except subprocess.CalledProcessError:
            subject = ""
    labels = [x.strip() for x in args.labels.split(",") if x.strip()]
    r = run_guard(args.base, args.head, subject, os.environ.get(args.pr_body_env, ""), labels)
    md = render_markdown(r, args.mode)
    sys.stdout.write(md)
    if args.markdown_out:
        Path(args.markdown_out).write_text(md, encoding="utf-8")
    if args.json_out:
        Path(args.json_out).write_text(json.dumps(to_json(r), ensure_ascii=False, indent=2), encoding="utf-8")
    if args.github_output:
        with open(args.github_output, "a", encoding="utf-8") as fh:
            fh.write(f"ui_smoke={'true' if r.ui_smoke else 'false'}\n")
            fh.write(f"kmp_ios_tests={'true' if r.kmp_ios_tests else 'false'}\n")
            fh.write(f"stale_ids={len(r.stale_ids)}\n")
            fh.write(f"must_review={len(r.must_review)}\n")
            fh.write(f"blocked={'true' if (r.stale_ids or r.blocked_by_gap) else 'false'}\n")

    if args.mode == "report":
        return 0
    if r.stale_ids:
        return 1
    if args.mode == "ci" and r.blocked_by_gap:
        return 1
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:  # a broken guard must never block a local push
        if "pre-push" in sys.argv:
            print(f"[test-gap-guard] skipped: {exc!r}", file=sys.stderr)
            sys.exit(0)
        raise
