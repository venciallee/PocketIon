#!/usr/bin/env python3
"""Static anti-mock-leak guardrail for PocketIon production sources.

Enforces two rules across non-test, non-fixture Swift & Kotlin production files
under `apps/ios`, `apps/android`, and `shared`:

1. `fixture-fallback-leak`: No unconditional fallback (`??`, `?:`, default
   parameter `=`, or non-preview widget snapshot fallback) to
   `WatchVerificationFixtures`, `ESDDVerificationFixtures`,
   `EsddVerificationFixtures`, or `.samplePreview` outside explicit
   verification (`isVerificationMode`, `--watch-verify`, ESDD scenes) or
   widget/UI preview (`placeholder(in:)`, `context.isPreview == true`,
   `#Preview`, `@Preview`) paths.

2. `hardcoded-fixture-id-fallback`: No unconditional production fallback
   (`??`, `?:`, `ifBlank`, `ifEmpty`, empty-check ternary, or default
   parameter `=`) to hardcoded fixture identifiers:
     - "ledger-svc"
     - "MacBook Pro"
     - "middleware/ratelimit.go"
     - "internal/middleware/ratelimit.go"
     - "Add rate limiter"
     - "file:///Users/dev/code/ledger-svc"

Run directly to scan the repository, or pass `--self-test` to validate the
detector against built-in leak and allowlist regression cases.
"""

from __future__ import annotations

import argparse
import re
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Sequence

REPO_ROOT = Path(__file__).resolve().parent.parent

SCAN_ROOTS = (
    Path("apps/ios"),
    Path("apps/android"),
    Path("shared"),
)

SCAN_EXTENSIONS = {".swift", ".kt"}

EXCLUDED_DIR_PARTS = {
    ".build",
    "build",
    "DerivedData",
    "Tests",
    "UITests",
    "WatchCompanionTests",
    "test",
    "commonTest",
    "jvmTest",
    "androidTest",
    "iosTest",
    "debug",
    "Fixtures",
}

EXCLUDED_FILE_PATTERNS = (
    re.compile(r".*VerificationFixtures.*\.swift$"),
    re.compile(r".*VerificationFixtures.*\.kt$"),
    re.compile(r".*Fixtures\.swift$"),
    re.compile(r".*Fixtures\.kt$"),
    re.compile(r".*InteractiveDemo.*\.swift$"),
    re.compile(r".*InteractiveDemo.*\.kt$"),
    re.compile(r".*DemoCatalog.*\.swift$"),
    re.compile(r".*DemoCatalog.*\.kt$"),
    re.compile(r".*DemoMode.*\.swift$"),
    re.compile(r".*DemoMode.*\.kt$"),
    re.compile(r".*Tests\.swift$"),
    re.compile(r".*Test\.swift$"),
    re.compile(r".*Test\.kt$"),
    re.compile(r".*Mock.*\.swift$"),
    re.compile(r".*Mock.*\.kt$"),
)

FIXTURE_SYMBOLS_RE = re.compile(
    r"\b(?:WatchVerificationFixtures|ESDDVerificationFixtures|EsddVerificationFixtures)\b|\.samplePreview\b"
)

HARDCODED_FIXTURE_LITERALS = (
    "ledger-svc",
    "MacBook Pro",
    "middleware/ratelimit.go",
    "internal/middleware/ratelimit.go",
    "Add rate limiter",
    "file:///Users/dev/code/ledger-svc",
)

HARDCODED_LITERAL_RE = re.compile(
    r'"(' + "|".join(re.escape(lit) for lit in HARDCODED_FIXTURE_LITERALS) + r'|Add rate limiter[^"]*)"'
)

# Fallback operators / patterns on the same line or preceding line
FALLBACK_OP_RE = re.compile(
    r"(\?\?|\?:|\bifBlank\s*\{|\bifEmpty\s*\{|\bisEmpty\s*\?|\belse\b)"
)

# Default parameter or property initializer: `foo: String = "ledger-svc"` or `= WatchVerificationFixtures...`
DEFAULT_PARAM_OR_INIT_RE = re.compile(
    r"(?:(?:var|val|let)\s+\w+(?:\s*:\s*[^=]+)?|\w+\s*:\s*[^=,)]+?)\s*=\s*"
)

# Comparison / negative filter (not a fallback): `!= "MacBook Pro"`, `.equals("MacBook Pro"`, `== "Add rate limiter`
COMPARISON_ONLY_RE = re.compile(
    r'(?:==|!=|\.equals\s*\()\s*"(?:' + "|".join(re.escape(lit) for lit in HARDCODED_FIXTURE_LITERALS) + r')'
)

# Explicit verification / demo / preview guard markers in surrounding context
VERIFICATION_CONTEXT_RE = re.compile(
    r"\b(?:"
    r"isVerificationMode|"
    r"watchVerify|"
    r"isInteractiveDemoMode|"
    r"isDemoMode|"
    r"isFixtureSeeded|"
    r"seedVerification\w*|"
    r"verificationSeed\w*|"
    r"bootstrapVerification\w*|"
    r"applyVerification\w*|"
    r"loadVerification\w*|"
    r"applyScene|"
    r"VerificationScene|"
    r"ESDDScene|"
    r"EsddScene|"
    r"PreviewProvider"
    r")\b|#Preview\b|@Preview\b|--watch-verify"
)

# `placeholder(in:` is always a widget gallery placeholder, never live data
PLACEHOLDER_FUNC_RE = re.compile(r"\bfunc\s+placeholder\s*\(")

# `static let samplePreview` / `val samplePreview` definition itself
SAMPLE_PREVIEW_DEF_RE = re.compile(r"\b(?:static\s+let|static\s+var|val)\s+samplePreview\b")

# Suppression comment for verified non-production helpers if ever needed
ALLOW_COMMENT_RE = re.compile(r"no-prod-mock-leak:\s*allow\b")


@dataclass(frozen=True)
class Violation:
    path: str
    line: int
    rule: str
    message: str
    snippet: str


def is_excluded_path(rel_path: Path) -> bool:
    if rel_path.suffix not in SCAN_EXTENSIONS:
        return True
    for part in rel_path.parts:
        if part in EXCLUDED_DIR_PARTS:
            return True
    name = rel_path.name
    for pat in EXCLUDED_FILE_PATTERNS:
        if pat.match(name):
            return True
    return False


def _strip_line_comment(line: str) -> str:
    """Return code portion before `//` outside string literals."""
    in_str = False
    escaped = False
    for idx in range(len(line) - 1):
        ch = line[idx]
        if escaped:
            escaped = False
            continue
        if ch == "\\" and in_str:
            escaped = True
            continue
        if ch == '"':
            in_str = not in_str
            continue
        if not in_str and ch == "/" and line[idx + 1] == "/":
            return line[:idx]
    return line


def _in_allowed_verification_or_preview_scope(
    lines: Sequence[str],
    line_idx: int,
    *,
    allow_context_is_preview: bool,
) -> bool:
    """Check if `line_idx` sits inside an explicit verification, demo, or preview block."""
    # Check current line and enclosing scope header (up to 90 lines back, stopping at top-level decls)
    start = max(0, line_idx - 90)
    window = lines[start : line_idx + 1]

    # Check if the current line itself is a `context.isPreview ? <fixture>` branch
    current = _strip_line_comment(lines[line_idx])
    if allow_context_is_preview:
        # Allowed if `context.isPreview` is on the same line BEFORE the fixture symbol,
        # AND there is no `??` or `?:` fallback on this line.
        if "context.isPreview" in current and "??" not in current and "?:" not in current:
            return True
        # Allowed if previous non-blank line is `context.isPreview` ternary true branch (`? <fixture>`)
        if line_idx > 0:
            prev = _strip_line_comment(lines[line_idx - 1]).strip()
            curr_stripped = current.strip()
            if "context.isPreview" in prev and curr_stripped.startswith("?") and "??" not in curr_stripped:
                return True

    # Walk backwards tracking brace depth to find enclosing `if` / `guard` / `func` / `#Preview`
    depth = 0
    for idx in range(line_idx, start - 1, -1):
        code = _strip_line_comment(lines[idx])
        if idx < line_idx:
            depth += code.count("}") - code.count("{")
        if depth <= 0:
            if PLACEHOLDER_FUNC_RE.search(code):
                return True
            if SAMPLE_PREVIEW_DEF_RE.search(code):
                return True
            if VERIFICATION_CONTEXT_RE.search(code):
                # Make sure we don't treat `if !isVerificationMode` as allowing a leak!
                if re.search(r"!\s*(?:\w+\.)?isVerificationMode\b", code):
                    # Negated check: only allow if this is an `else` branch (not the `!isVerificationMode` body)
                    if "else" not in code:
                        continue
                return True
            if allow_context_is_preview and re.search(r"\bif\s+context\.isPreview\b", code):
                return True
    return False


def scan_source(rel_path: str, content: str) -> list[Violation]:
    violations: list[Violation] = []
    lines = content.splitlines()
    in_block_comment = False

    for idx, raw_line in enumerate(lines):
        stripped = raw_line.strip()
        if in_block_comment:
            if "*/" in stripped:
                in_block_comment = False
            continue
        if stripped.startswith("/*"):
            if "*/" not in stripped:
                in_block_comment = True
            continue
        if stripped.startswith("//") or stripped.startswith("*"):
            continue
        if ALLOW_COMMENT_RE.search(raw_line):
            continue

        code = _strip_line_comment(raw_line)
        if not code.strip():
            continue

        prev_code = _strip_line_comment(lines[idx - 1]).strip() if idx > 0 else ""

        # --- Rule 1: Unconditional fallback to VerificationFixtures / .samplePreview ---
        if FIXTURE_SYMBOLS_RE.search(code):
            has_fallback_op = (
                "??" in code
                or "?:" in code
                or prev_code.endswith("??")
                or prev_code.endswith("?:")
                or (
                    DEFAULT_PARAM_OR_INIT_RE.search(code) is not None
                    and FIXTURE_SYMBOLS_RE.search(code.split("=", 1)[-1]) is not None
                )
            )
            # Also catch non-preview ternary else branch or bare `return <FixtureSymbol>`
            is_non_preview_else = bool(
                re.match(r"^\s*:\s*", code) and FIXTURE_SYMBOLS_RE.search(code)
            )
            is_bare_return_fixture = bool(
                re.match(r"^\s*return\s+", code) and FIXTURE_SYMBOLS_RE.search(code)
            )
            if has_fallback_op or is_non_preview_else or is_bare_return_fixture:
                if not _in_allowed_verification_or_preview_scope(
                    lines, idx, allow_context_is_preview=not (has_fallback_op or is_non_preview_else)
                ):
                    violations.append(
                        Violation(
                            path=rel_path,
                            line=idx + 1,
                            rule="fixture-fallback-leak",
                            message="Production fallback to verification fixture or .samplePreview outside verification/preview scope",
                            snippet=stripped,
                        )
                    )
                    continue

        # --- Rule 2: Hardcoded fixture identifiers in production fallbacks / defaults ---
        lit_match = HARDCODED_LITERAL_RE.search(code)
        if lit_match:
            # Skip pure equality/inequality filter checks (e.g. `!it.equals("MacBook Pro", ignoreCase = true)`)
            if COMPARISON_ONLY_RE.search(code) and "??" not in code and "?:" not in code:
                continue

            # Check if this literal is used as a fallback or default value
            is_fallback_use = False
            if FALLBACK_OP_RE.search(code):
                # Exclude `if isVerificationMode ? "ledger-svc" : ""` where verification guard is inline
                if re.search(r"\b(?:isVerificationMode|isFixtureSeeded)\b", code) and not re.search(
                    r"!\s*(?:\w+\.)?isVerificationMode\b", code
                ):
                    is_fallback_use = False
                else:
                    is_fallback_use = True
            elif prev_code.endswith(("??", "?:", "else", "->")):
                is_fallback_use = True
            elif DEFAULT_PARAM_OR_INIT_RE.search(code):
                rhs = code.split("=", 1)[-1]
                if HARDCODED_LITERAL_RE.search(rhs):
                    is_fallback_use = True
            elif re.match(r'^\s*(?:return\s+|:\s*)?"', code):
                # e.g., `return "ledger-svc"` or `return "file:///Users/dev/code/ledger-svc"` as a fallback return
                is_fallback_use = True

            if is_fallback_use:
                if not _in_allowed_verification_or_preview_scope(
                    lines, idx, allow_context_is_preview=True
                ):
                    violations.append(
                        Violation(
                            path=rel_path,
                            line=idx + 1,
                            rule="hardcoded-fixture-id-fallback",
                            message=f'Production fallback/default to hardcoded fixture literal "{lit_match.group(1)}"',
                            snippet=stripped,
                        )
                    )

    return violations


def iter_production_files(repo_root: Path) -> Iterable[Path]:
    for root in SCAN_ROOTS:
        base = repo_root / root
        if not base.exists():
            continue
        for path in sorted(base.rglob("*")):
            if not path.is_file():
                continue
            rel = path.relative_to(repo_root)
            if is_excluded_path(rel):
                continue
            yield path


def scan_repo(repo_root: Path) -> list[Violation]:
    all_violations: list[Violation] = []
    for path in iter_production_files(repo_root):
        rel = str(path.relative_to(repo_root))
        try:
            text = path.read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        all_violations.extend(scan_source(rel, text))
    return all_violations


def run_self_test() -> int:
    # 1. Leak cases that MUST be flagged
    leak_cases: list[tuple[str, str, str]] = [
        (
            "WatchChatStreamView.swift",
            """
            private var session: WatchSessionSnapshot {
                store.session(for: cascadeId)
                    ?? WatchVerificationFixtures.makeSnapshot(for: .chatStream).sessions[0]
            }
            """,
            "fixture-fallback-leak",
        ),
        (
            "WatchApprovalNotificationView.swift",
            """
            public init(approval: WatchPendingApproval = WatchVerificationFixtures.makePendingApproval()) {
                self.approval = approval
            }
            """,
            "fixture-fallback-leak",
        ),
        (
            "WatchComplicationWidgets.swift",
            """
            public func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) {
                let snap = context.isPreview
                    ? WatchVerificationFixtures.makeSnapshot(for: .sessions)
                    : (WatchComplicationSnapshotStore.load() ?? WatchVerificationFixtures.makeSnapshot(for: .sessions))
                completion(Entry(snapshot: snap))
            }
            """,
            "fixture-fallback-leak",
        ),
        (
            "PocketIonAgentsWidget.swift",
            """
            public func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) {
                let snapshot = context.isPreview
                    ? .samplePreview
                    : (PocketIonWidgetSnapshotStore.load() ?? .samplePreview)
                completion(Entry(snapshot: snapshot))
            }
            """,
            "fixture-fallback-leak",
        ),
        (
            "AntigravityShareViewController.swift",
            """
            public init(targetHostName: String = "MacBook Pro", targetWorkspaceName: String = "ledger-svc") {}
            """,
            "hardcoded-fixture-id-fallback",
        ),
        (
            "WorkspaceAndAutomationStore.kt",
            """
            public data class State(
                public val selectedProjectId: String = "ledger-svc",
            )
            """,
            "hardcoded-fixture-id-fallback",
        ),
        (
            "AutomationsScreen.kt",
            """
            val host = connectionState.activeHost?.hostname ?: "MacBook Pro"
            """,
            "hardcoded-fixture-id-fallback",
        ),
        (
            "InChatAutomationCard.kt",
            """
            val host = hostName.ifBlank { "MacBook Pro" }
            """,
            "hardcoded-fixture-id-fallback",
        ),
        (
            "AntigravitySessionStore+ReviewAndSettings.swift",
            """
            let path = currentDiffFile?.filePath ?? "middleware/ratelimit.go"
            """,
            "hardcoded-fixture-id-fallback",
        ),
        (
            "AntigravitySessionStore+ChatAndInteractions.swift",
            """
            let basePrefix: String = {
                if !isVerificationMode && selectedWorkspaceUri.hasPrefix("file://") {
                    return selectedWorkspaceUri
                }
                return "file:///Users/dev/code/ledger-svc"
            }()
            """,
            "hardcoded-fixture-id-fallback",
        ),
        (
            "CascadeChatViewController.swift",
            """
            let navTitle = store.activeSummary?.title
                ?? (isLiveOrPaired ? "Conversation" : "Add rate limiter to /transfers")
            """,
            "hardcoded-fixture-id-fallback",
        ),
        (
            "AntigravityShellController.swift",
            """
            return (store.hasPairedBackend || store.isLiveBackendConnected)
                ? AntigravityCloudDetector.noProjectDisplayName
                : "ledger-svc"
            """,
            "hardcoded-fixture-id-fallback",
        ),
        (
            "WatchFallbackHelper.swift",
            """
            private func fallbackApproval() -> WatchPendingApproval {
                return WatchVerificationFixtures.makePendingApproval()
            }
            """,
            "fixture-fallback-leak",
        ),
    ]

    # 2. Allowed cases that MUST NOT be flagged
    allowed_cases: list[tuple[str, str]] = [
        (
            "WatchComplicationWidgets.swift",
            """
            public func placeholder(in context: Context) -> WatchComplicationEntry {
                WatchComplicationEntry(
                    date: Date(),
                    snapshot: WatchVerificationFixtures.makeSnapshot(for: .sessions),
                    isPreview: true
                )
            }
            public func getSnapshot(in context: Context, completion: @escaping (WatchComplicationEntry) -> Void) {
                let snap: WatchCompanionSnapshot? = context.isPreview
                    ? WatchVerificationFixtures.makeSnapshot(for: .sessions)
                    : WatchComplicationSnapshotStore.load()
                completion(WatchComplicationEntry(date: Date(), snapshot: snap, isPreview: context.isPreview))
            }
            """,
        ),
        (
            "PocketIonAgentsWidget.swift",
            """
            public func placeholder(in context: Context) -> PocketIonAgentsWidgetEntry {
                PocketIonAgentsWidgetEntry(date: Date(), snapshot: .samplePreview, isPreview: true)
            }
            public func getSnapshot(in context: Context, completion: @escaping (PocketIonAgentsWidgetEntry) -> Void) {
                let snapshot = context.isPreview
                    ? .samplePreview
                    : (PocketIonWidgetSnapshotStore.load() ?? PocketIonWidgetSnapshot(items: []))
                completion(PocketIonAgentsWidgetEntry(date: Date(), snapshot: snapshot, isPreview: context.isPreview))
            }
            """,
        ),
        (
            "AntigravitySessionStore+NavigationAndHome.swift",
            """
            if isVerificationMode {
                files = ["internal/middleware/ratelimit.go"]
            } else {
                return []
            }
            """,
        ),
        (
            "CascadeChatScreen.kt",
            """
            val rawTitle = activeSummary?.title
                ?: if (coordinator.isVerificationMode) "Add rate limiter" else tr("Conversation", "对话")
            """,
        ),
        (
            "AntigravityKmpRpcClient.kt",
            """
            val fallback = host.hostname.takeIf {
                it.isNotBlank() && !it.equals("MacBook Pro", ignoreCase = true)
            }
            """,
        ),
        (
            "WorkspaceAndAutomationStore.kt",
            """
            public fun seedVerification(
                selectedProjectId: String = "ledger-svc",
            ) {
                isFixtureSeeded = true
            }
            """,
        ),
    ]

    failures: list[str] = []
    for fname, snippet, expected_rule in leak_cases:
        found = scan_source(fname, snippet)
        if not any(v.rule == expected_rule for v in found):
            failures.append(f"Expected {expected_rule} in {fname}, got: {found}")

    for fname, snippet in allowed_cases:
        found = scan_source(fname, snippet)
        if found:
            failures.append(f"Unexpected violation in allowed case {fname}: {found}")

    if failures:
        print("FAIL: verify_no_prod_mock_leak --self-test failed:")
        for msg in failures:
            print(f"  - {msg}")
        return 1

    print(
        f"PASS: verify_no_prod_mock_leak --self-test "
        f"({len(leak_cases)} leak cases caught, {len(allowed_cases)} allowed cases clean)"
    )
    return 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Static anti-mock-leak guardrail")
    parser.add_argument(
        "--self-test",
        action="store_true",
        help="Run built-in unit tests for leak detection and allowlists",
    )
    args = parser.parse_args(argv)

    if args.self_test:
        return run_self_test()

    violations = scan_repo(REPO_ROOT)
    if violations:
        print(f"FAIL: Found {len(violations)} production mock/fixture fallback leak(s):")
        for v in violations:
            print(f"  {v.path}:{v.line} [{v.rule}] {v.message}")
            print(f"    {v.snippet}")
        return 1

    print("PASS: No production mock/fixture fallback leaks detected across apps/ios, apps/android, shared.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
