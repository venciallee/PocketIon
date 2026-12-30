#!/usr/bin/env python3
"""Automated local review, build/test verification, commit, push, and PR creation pipeline.

Runs the full PocketIon delivery loop in one deterministic command:
  1. Pre-flight & Git hygiene (feature branch off origin/main, local personal Git identity, gh auth)
  2. Automated local review gates (scripts/verify.py, test-gap-guard, diff surface & parity summary)
  3. Affected local compiles & unit tests (auto-detected from changed files: Swift, Xcode, Android/KMP)
  4. Commit, push, and idempotent PR creation/update targeting main (using REST PATCH on updates)

Usage:
  python3 scripts/ship-pr.py --title "fix(ios,android): ..." --summary "What changed and why"
  python3 scripts/ship-pr.py --dry-run --title "feat(ios): ..." --summary "Preview checks only"
  python3 scripts/ship-pr.py --self-test
"""
from __future__ import annotations

import argparse
import json
import os
import platform
import re
import shutil
import subprocess
import sys
import tempfile
import time
import unittest
from dataclasses import dataclass, field
from pathlib import Path
from typing import Sequence

ROOT = Path(__file__).resolve().parent.parent

CONVENTIONAL_COMMIT_RE = re.compile(
    r"^(feat|fix|perf|refactor|test|docs|chore|ci|build|style|revert)"
    r"(\([a-z0-9,._/-]+\))?!?: .+"
)

EXCLUDED_UNTRACKED_PREFIXES = (
    ".build/",
    ".claude/",
    ".tmp",
    "build/",
    "DerivedData/",
    "verification/output/",
)
EXCLUDED_BASENAMES = {
    ".DS_Store",
    "local.properties",
    "local.signing.xcconfig",
}
EXCLUDED_SUFFIXES = (".trace", ".xcresult", ".log", ".orig", ".swp")

SECRET_LINE_PATTERNS = (
    re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----"),
    re.compile(r"\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}\b"),
    re.compile(r"\bAIza[0-9A-Za-z_-]{30,}\b"),
    re.compile(r"\bsk-[A-Za-z0-9]{24,}\b"),
)


@dataclass
class StepOutcome:
    name: str
    status: str  # "passed" | "failed" | "skipped"
    duration_ms: int
    summary: str = ""
    command: str = ""


@dataclass
class ShipReport:
    branch: str = ""
    base: str = "main"
    commit_sha: str = ""
    pr_url: str = ""
    pr_action: str = ""
    changed_files: list[str] = field(default_factory=list)
    surfaces: list[str] = field(default_factory=list)
    parity_note: str = ""
    steps: list[StepOutcome] = field(default_factory=list)
    dry_run: bool = False


def preferred_python() -> str:
    """Prefer Python 3.11+ (e.g. Homebrew) when available so modern repo scripts compile cleanly."""
    candidates = [
        shutil.which("python3.14"),
        shutil.which("python3.13"),
        shutil.which("python3.12"),
        shutil.which("python3.11"),
        "/opt/homebrew/bin/python3",
        sys.executable,
    ]
    for cand in candidates:
        if not cand or not os.path.isfile(cand):
            continue
        try:
            ver = subprocess.check_output(
                [cand, "-c", "import sys; print(sys.version_info >= (3, 11))"],
                stderr=subprocess.DEVNULL,
                text=True,
            ).strip()
            if ver == "True":
                return cand
        except OSError:
            continue
        except subprocess.SubprocessError:
            continue
    return sys.executable


def find_java_home() -> str | None:
    """Locate JDK 17+ using JAVA_HOME, /usr/libexec/java_home, and standard macOS/Linux paths."""
    candidates: list[str] = []
    if os.environ.get("JAVA_HOME"):
        candidates.append(os.environ["JAVA_HOME"])
    if Path("/usr/libexec/java_home").is_file():
        for flag in (["-v", "21"], ["-v", "17+"], []):
            try:
                out = subprocess.check_output(
                    ["/usr/libexec/java_home", *flag],
                    stderr=subprocess.DEVNULL,
                    text=True,
                ).strip()
                if out:
                    candidates.append(out)
            except subprocess.SubprocessError:
                pass
    jvm_root = Path("/Library/Java/JavaVirtualMachines")
    if jvm_root.is_dir():
        for entry in sorted(jvm_root.iterdir(), reverse=True):
            home = entry / "Contents" / "Home"
            if home.is_dir():
                candidates.append(str(home))
    candidates.extend([
        "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home",
        "/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home",
        "/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home",
        "/Applications/Android Studio.app/Contents/jbr/Contents/Home",
    ])
    for cand in candidates:
        java_bin = Path(cand) / "bin" / "java"
        if not java_bin.is_file():
            continue
        try:
            proc = subprocess.run(
                [str(java_bin), "-version"],
                capture_output=True,
                text=True,
                check=False,
            )
            text = (proc.stderr or "") + (proc.stdout or "")
            m = re.search(r'version "(\d+)(?:\.(\d+))?', text)
            if m:
                major = int(m.group(1))
                if major == 1 and m.group(2):
                    major = int(m.group(2))
                if major >= 17:
                    return cand
        except OSError:
            continue
    return None


def find_android_home() -> str | None:
    """Locate Android SDK from env, local.properties, or standard install paths."""
    for env_key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        val = os.environ.get(env_key)
        if val and Path(val).is_dir():
            return val
    local_props = ROOT / "local.properties"
    if local_props.is_file():
        for line in local_props.read_text(encoding="utf-8", errors="ignore").splitlines():
            if line.strip().startswith("sdk.dir="):
                raw = line.split("=", 1)[1].strip().replace("\\:", ":")
                if Path(raw).is_dir():
                    return raw
    for cand in (
        Path.home() / "Library" / "Android" / "sdk",
        Path.home() / "Android" / "Sdk",
    ):
        if cand.is_dir():
            return str(cand)
    return None


def run_cmd(
    cmd: Sequence[str],
    *,
    cwd: Path = ROOT,
    env: dict[str, str] | None = None,
    capture: bool = True,
) -> tuple[int, str]:
    merged_env = os.environ.copy()
    if env:
        merged_env.update(env)
    proc = subprocess.run(
        list(cmd),
        cwd=str(cwd),
        env=merged_env,
        stdin=subprocess.DEVNULL,
        stdout=subprocess.PIPE if capture else None,
        stderr=subprocess.STDOUT if capture else None,
        text=True,
        check=False,
    )
    return proc.returncode, proc.stdout or ""


def normalize_repo_path(rel_path: str) -> str:
    norm = rel_path.replace("\\", "/")
    while norm.startswith("./"):
        norm = norm[2:]
    return norm


def is_safe_repo_path(rel_path: str) -> bool:
    norm = normalize_repo_path(rel_path)
    if not norm:
        return False
    base = Path(norm).name
    if base in EXCLUDED_BASENAMES:
        return False
    if any(norm.endswith(s) for s in EXCLUDED_SUFFIXES):
        return False
    if any(norm.startswith(p) for p in EXCLUDED_UNTRACKED_PREFIXES):
        return False
    return True


def detect_surfaces(files: Sequence[str]) -> list[str]:
    surfaces: set[str] = set()
    for path in files:
        norm = path.replace("\\", "/")
        if norm.startswith("apps/ios/Packages/AntigravityData/"):
            surfaces.add("ios_data_pkg")
        if norm.startswith("apps/ios/"):
            surfaces.add("ios_app")
        if norm.startswith("apps/android/core-ui/"):
            surfaces.add("android_core_ui")
        if norm.startswith("apps/android/"):
            surfaces.add("android_app")
        if norm.startswith("shared/"):
            surfaces.add("shared_kmp")
        if norm.startswith(("scripts/", "verification/", ".agents/", ".github/", "docs/")) or norm == "AGENTS.md":
            surfaces.add("tooling_or_docs")
    return sorted(surfaces)


def parity_summary(files: Sequence[str]) -> str:
    has_ios = any(f.startswith("apps/ios/") for f in files)
    has_android = any(f.startswith("apps/android/") for f in files)
    has_shared = any(f.startswith("shared/") for f in files)
    if has_ios and has_android:
        return "Cross-platform parity: both iOS and Android updated."
    if has_ios and not has_android:
        return "iOS-only surface touched (confirm single-OS scope or pair Android fix)."
    if has_android and not has_ios:
        return "Android-only surface touched (confirm single-OS scope or pair iOS fix)."
    if has_shared:
        return "Shared KMP surface touched."
    return "Tooling/docs/config surface touched."


def scan_diff_for_secrets(diff_text: str) -> list[str]:
    hits: list[str] = []
    for line in diff_text.splitlines():
        if not line.startswith("+") or line.startswith("+++"):
            continue
        for pat in SECRET_LINE_PATTERNS:
            if pat.search(line):
                hits.append(pat.pattern)
    return hits


def build_pr_body(
    *,
    summary: str,
    files: Sequence[str],
    surfaces: Sequence[str],
    parity_note: str,
    steps: Sequence[StepOutcome],
    test_gap_waiver: str | None = None,
) -> str:
    lines: list[str] = ["## Summary", "", summary.strip(), ""]
    lines.append("## Changed Surfaces")
    lines.append(f"- **Surfaces**: {', '.join(surfaces) if surfaces else 'repo'}")
    lines.append(f"- **Files**: {len(files)} changed")
    lines.append(f"- **Parity**: {parity_note}")
    lines.append("")
    lines.append("## Local Review & Verification")
    for step in steps:
        icon = {"passed": "✅", "skipped": "⏭️", "failed": "❌"}.get(step.status, "•")
        dur = f"{step.duration_ms / 1000:.1f}s" if step.duration_ms >= 1000 else f"{step.duration_ms}ms"
        detail = f" — {step.summary}" if step.summary else ""
        lines.append(f"- {icon} **{step.name}** (`{dur}`){detail}")
    if test_gap_waiver:
        lines.append("")
        lines.append(f"无需新增用例：{test_gap_waiver.strip()}")
    lines.append("")
    return "\n".join(lines)


def current_branch() -> str:
    rc, out = run_cmd(["git", "rev-parse", "--abbrev-ref", "HEAD"])
    if rc != 0:
        raise RuntimeError(f"Failed to determine git branch: {out.strip()}")
    return out.strip()


def verify_history_root(ref: str = "HEAD") -> tuple[bool, str]:
    rc_base, base_roots = run_cmd(["git", "rev-list", "--max-parents=0", "refs/remotes/origin/main"])
    if rc_base != 0 or not base_roots.strip():
        return True, "origin/main not present locally; skipped root check"
    allowed = set(base_roots.strip().splitlines())
    rc_head, head_roots = run_cmd(["git", "rev-list", "--max-parents=0", ref])
    if rc_head != 0:
        return False, f"Failed to inspect root commits: {head_roots.strip()}"
    foreign = [r for r in head_roots.strip().splitlines() if r and r not in allowed]
    if foreign:
        return False, f"Foreign root commit(s) outside origin/main: {', '.join(foreign)}"
    return True, "Branch root matches origin/main"


def resolve_local_git_identity() -> tuple[str, str]:
    """Require repo-local personal git identity (AGENTS.md #2) before committing."""
    rc_n, name = run_cmd(["git", "config", "--local", "--get", "user.name"])
    rc_e, email = run_cmd(["git", "config", "--local", "--get", "user.email"])
    if rc_n == 0 and rc_e == 0 and name.strip() and email.strip():
        return name.strip(), email.strip()
    raise RuntimeError(
        "Repo-local git user.name / user.email is not configured. "
        "Set your personal open-source identity with:\n"
        "  git config --local user.name <personal-name>\n"
        "  git config --local user.email <personal-email>"
    )


def collect_working_tree_changes(explicit_files: Sequence[str] | None) -> tuple[list[str], list[str]]:
    """Return (files_to_stage, skipped_unsafe_files) from explicit list or porcelain status."""
    if explicit_files:
        safe: list[str] = []
        skipped: list[str] = []
        for path in explicit_files:
            norm = normalize_repo_path(path)
            if is_safe_repo_path(norm):
                safe.append(norm)
            else:
                skipped.append(norm)
        return sorted(set(safe)), sorted(set(skipped))

    rc, out = run_cmd(["git", "status", "--porcelain", "-uall"])
    if rc != 0:
        raise RuntimeError(f"git status failed: {out.strip()}")
    safe = []
    skipped = []
    for line in out.splitlines():
        if len(line) < 4:
            continue
        raw_path = line[3:].strip()
        if " -> " in raw_path:
            raw_path = raw_path.split(" -> ", 1)[1].strip()
        raw_path = raw_path.strip('"')
        if is_safe_repo_path(raw_path):
            safe.append(raw_path)
        else:
            skipped.append(raw_path)
    return sorted(set(safe)), sorted(set(skipped))


def changed_files_vs_origin_main() -> list[str]:
    rc, out = run_cmd(["git", "diff", "--name-only", "origin/main...HEAD"])
    if rc != 0:
        return []
    return sorted(line.strip() for line in out.splitlines() if line.strip())


def parse_repo_slug() -> str:
    rc, out = run_cmd(["gh", "repo", "view", "--json", "nameWithOwner", "--jq", ".nameWithOwner"])
    if rc != 0 or not out.strip():
        raise RuntimeError(f"Failed to resolve GitHub repository via gh: {out.strip()}")
    return out.strip()


def record_step(report: ShipReport, name: str, fn) -> StepOutcome:
    t0 = time.monotonic()
    status, summary, cmd = fn()
    dur = int((time.monotonic() - t0) * 1000)
    outcome = StepOutcome(name=name, status=status, duration_ms=dur, summary=summary, command=cmd)
    report.steps.append(outcome)
    badge = {"passed": "[PASS]", "skipped": "[SKIP]", "failed": "[FAIL]"}.get(status, "[INFO]")
    print(f"{badge} {name} ({dur}ms): {summary}", flush=True)
    return outcome


def run_ship_pipeline(args: argparse.Namespace) -> int:
    report = ShipReport(base=args.base, dry_run=args.dry_run)
    py_bin = preferred_python()

    # 1. Pre-flight: commit message, identity, branch, gh auth
    if not CONVENTIONAL_COMMIT_RE.match(args.title.strip()):
        print(
            f"[FAIL] Title must follow Conventional Commits (<type>(<scope>): <summary>), got: {args.title!r}",
            file=sys.stderr,
        )
        return 2

    try:
        git_name, git_email = resolve_local_git_identity()
    except RuntimeError as exc:
        print(f"[FAIL] {exc}", file=sys.stderr)
        return 2

    branch = current_branch()
    if branch == args.base:
        if not args.branch:
            print(
                f"[FAIL] Refusing to commit directly on '{args.base}'. "
                "Create a feature branch first or pass --branch <name>.",
                file=sys.stderr,
            )
            return 2
        if args.dry_run:
            branch = args.branch
        else:
            rc, out = run_cmd(["git", "checkout", "-b", args.branch, f"origin/{args.base}"])
            if rc != 0:
                print(f"[FAIL] Could not create branch {args.branch}: {out.strip()}", file=sys.stderr)
                return 1
            branch = args.branch
    report.branch = branch

    ok_root, root_msg = verify_history_root("HEAD")
    if not ok_root:
        print(f"[FAIL] {root_msg}", file=sys.stderr)
        return 1

    rc_gh, out_gh = run_cmd(["gh", "auth", "status"])
    if rc_gh != 0:
        print(f"[FAIL] gh CLI is not authenticated:\n{out_gh.strip()}", file=sys.stderr)
        return 1

    wt_files, skipped_files = collect_working_tree_changes(args.files)
    if skipped_files:
        print(f"[INFO] Ignored non-shippable local files: {', '.join(skipped_files[:8])}", flush=True)

    branch_files = changed_files_vs_origin_main()
    all_files = sorted(set(wt_files) | set(branch_files))
    if not all_files:
        print("[FAIL] No changed files detected in working tree or branch vs origin/main.", file=sys.stderr)
        return 1

    report.changed_files = all_files
    report.surfaces = detect_surfaces(all_files)
    report.parity_note = parity_summary(all_files)
    print(
        f"[ship-pr] branch={branch} base={args.base} author={git_name} <{git_email}> "
        f"files={len(all_files)} surfaces={','.join(report.surfaces)}",
        flush=True,
    )

    # 2. Local Self-Review Gates
    def step_secret_scan() -> tuple[str, str, str]:
        chunks = []
        for diff_cmd in (["git", "diff", "origin/main...HEAD"], ["git", "diff"], ["git", "diff", "--cached"]):
            rc, out = run_cmd(diff_cmd)
            if rc == 0 and out:
                chunks.append(out)
        for rel in wt_files:
            p = ROOT / rel
            if p.is_file() and p.stat().st_size < 1_000_000:
                rc_trk, _ = run_cmd(["git", "ls-files", "--error-unmatch", rel])
                if rc_trk != 0:
                    text = p.read_text(encoding="utf-8", errors="ignore")
                    chunks.append("\n".join("+" + ln for ln in text.splitlines()))
        hits = scan_diff_for_secrets("\n".join(chunks))
        if hits:
            return "failed", f"Potential secret pattern(s) detected: {', '.join(sorted(set(hits)))}", "secret-scan"
        return "passed", f"0 secret hits across {len(all_files)} changed files", "secret-scan"

    if record_step(report, "Secret & diff hygiene", step_secret_scan).status == "failed":
        return 1

    def step_verify_py() -> tuple[str, str, str]:
        cmd = [py_bin, "scripts/verify.py"]
        env = {"PATH": f"{Path(py_bin).parent}:{os.environ.get('PATH', '')}"}
        rc, out = run_cmd(cmd, env=env)
        tail = "\n".join(out.strip().splitlines()[-8:])
        if rc != 0:
            print(out, file=sys.stderr)
            return "failed", f"verify.py failed:\n{tail}", " ".join(cmd)
        last = out.strip().splitlines()[-1] if out.strip() else "passed"
        return "passed", last, " ".join(cmd)

    if record_step(report, "Repo verify.py gate", step_verify_py).status == "failed":
        return 1

    # 3. Affected Local Builds & Unit Tests
    if not args.skip_builds:
        if "ios_data_pkg" in report.surfaces and platform.system() == "Darwin":
            def step_swift_test() -> tuple[str, str, str]:
                cmd = ["swift", "test", "--package-path", "apps/ios/Packages/AntigravityData"]
                if args.swift_filter:
                    cmd.extend(["--filter", args.swift_filter])
                rc, out = run_cmd(cmd)
                if rc != 0:
                    print("\n".join(out.splitlines()[-40:]), file=sys.stderr)
                    return "failed", "AntigravityData swift test failed", " ".join(cmd)
                return "passed", "AntigravityData tests passed", " ".join(cmd)

            if record_step(report, "Swift AntigravityData tests", step_swift_test).status == "failed":
                return 1

        if "ios_app" in report.surfaces and platform.system() == "Darwin":
            def step_ios_build() -> tuple[str, str, str]:
                if any(f.startswith("apps/ios/") and f.endswith(".swift") for f in wt_files):
                    run_cmd(["bash", "scripts/sync-xcode.sh", "--defer-kmp"])
                cmd = [
                    "xcodebuild",
                    "-project", "PocketIon.xcodeproj",
                    "-scheme", "PocketIon",
                    "-destination", "generic/platform=iOS Simulator",
                    "-derivedDataPath", ".build/DerivedData",
                    "CODE_SIGN_IDENTITY=-",
                    "CODE_SIGNING_REQUIRED=NO",
                    "AD_HOC_CODE_SIGNING_ALLOWED=YES",
                    "build",
                ]
                rc, out = run_cmd(cmd)
                if rc != 0:
                    errs = [ln for ln in out.splitlines() if "error:" in ln][:20]
                    print("\n".join(errs or out.splitlines()[-30:]), file=sys.stderr)
                    return "failed", "iOS simulator build failed", " ".join(cmd)
                return "passed", "PocketIon iOS Simulator build succeeded", " ".join(cmd)

            if record_step(report, "iOS simulator build", step_ios_build).status == "failed":
                return 1

        if any(s in report.surfaces for s in ("android_core_ui", "android_app", "shared_kmp")):
            def step_android_kmp() -> tuple[str, str, str]:
                java_home = find_java_home()
                if not java_home:
                    return "skipped", "JDK 17/21 not found locally; skipping Gradle gate", "gradlew"
                android_home = find_android_home()
                tasks: list[str] = []
                if "shared_kmp" in report.surfaces:
                    tasks.extend([
                        ":shared:core-model:jvmTest",
                        ":shared:core-protocol:jvmTest",
                        ":shared:core-markdown:jvmTest",
                        ":shared:core-domain:jvmTest",
                    ])
                if android_home and ("android_core_ui" in report.surfaces or "android_app" in report.surfaces):
                    tasks.extend([
                        ":apps:android:core-ui:compileDebugKotlin",
                        ":apps:android:app:compileDebugKotlin",
                    ])
                    if args.android_tests:
                        tasks.append(":apps:android:app:testDebugUnitTest")
                        for pattern in args.android_tests:
                            tasks.extend(["--tests", pattern])
                if not tasks:
                    return "skipped", "Android SDK not found locally; skipped Android compile", "gradlew"
                env = {
                    "JAVA_HOME": java_home,
                    "PATH": f"{java_home}/bin:{os.environ.get('PATH', '')}",
                }
                if android_home:
                    env["ANDROID_HOME"] = android_home
                cmd = ["./gradlew", *tasks, "--no-daemon"]
                rc, out = run_cmd(cmd, env=env)
                if rc != 0:
                    print("\n".join(out.splitlines()[-40:]), file=sys.stderr)
                    return "failed", "Gradle compile/test failed", " ".join(cmd)
                return "passed", f"Gradle passed ({len(tasks)} task/arg entries)", " ".join(cmd)

            if record_step(report, "Android / KMP build & tests", step_android_kmp).status == "failed":
                return 1

    # Dry-run exits before mutating git or GitHub
    if args.dry_run:
        body = build_pr_body(
            summary=args.summary,
            files=all_files,
            surfaces=report.surfaces,
            parity_note=report.parity_note,
            steps=report.steps,
            test_gap_waiver=args.test_gap_waiver,
        )
        print("\n[DRY-RUN] Planned PR Body:\n" + body)
        if args.json:
            print(json.dumps(report.__dict__, default=lambda o: o.__dict__, indent=2))
        return 0

    # 4. Stage & Commit
    if wt_files:
        def step_commit() -> tuple[str, str, str]:
            rc_add, out_add = run_cmd(["git", "add", "--", *wt_files])
            if rc_add != 0:
                return "failed", f"git add failed: {out_add.strip()}", "git add"
            rc_diff, _ = run_cmd(["git", "diff", "--cached", "--quiet"])
            if rc_diff == 0:
                return "skipped", "Nothing new staged after git add", "git commit"
            cmd = ["git", "commit", "-m", args.title.strip()]
            if args.commit_body:
                cmd.extend(["-m", args.commit_body.strip()])
            rc_c, out_c = run_cmd(cmd)
            if rc_c != 0:
                return "failed", f"git commit failed: {out_c.strip()}", "git commit"
            _, sha = run_cmd(["git", "rev-parse", "--short", "HEAD"])
            report.commit_sha = sha.strip()
            return "passed", f"Committed {report.commit_sha} as {git_name} <{git_email}>", "git commit"

        if record_step(report, "Git commit", step_commit).status == "failed":
            return 1
    else:
        _, sha = run_cmd(["git", "rev-parse", "--short", "HEAD"])
        report.commit_sha = sha.strip()

    # Check test-gap-guard against committed HEAD vs origin/main so PR never lacks waiver/tests
    def step_test_gap() -> tuple[str, str, str]:
        guard = ROOT / "scripts" / "test-gap-guard.py"
        if not guard.is_file():
            return "skipped", "test-gap-guard.py not present", "test-gap-guard"
        cmd = [py_bin, "scripts/test-gap-guard.py", "--mode", "pre-push", "--base", f"origin/{args.base}", "--head", "HEAD"]
        rc, out = run_cmd(cmd)
        if rc != 0:
            print(out, file=sys.stderr)
            return "failed", "Removed UI test accessibility IDs still referenced by tests", " ".join(cmd)
        needs_review = "Changes that need test review" in out
        if needs_review and not args.test_gap_waiver:
            print(out, file=sys.stderr)
            return (
                "failed",
                "test-gap-guard requires matching test updates or --test-gap-waiver '<reason>'",
                " ".join(cmd),
            )
        if needs_review and args.test_gap_waiver:
            return "passed", "Advice noted; PR body includes explicit waiver line", " ".join(cmd)
        return "passed", "No test gaps flagged", " ".join(cmd)

    if record_step(report, "Test-gap guard", step_test_gap).status == "failed":
        return 1

    # 5. Push & Open/Update PR
    def step_push() -> tuple[str, str, str]:
        cmd = ["git", "push", "-u", "origin", branch]
        rc, out = run_cmd(cmd)
        if rc != 0:
            print(out, file=sys.stderr)
            return "failed", f"git push failed: {out.strip().splitlines()[-1] if out.strip() else rc}", " ".join(cmd)
        return "passed", f"Pushed origin/{branch}", " ".join(cmd)

    if record_step(report, "Git push", step_push).status == "failed":
        return 1

    def step_open_or_update_pr() -> tuple[str, str, str]:
        body = build_pr_body(
            summary=args.summary,
            files=all_files,
            surfaces=report.surfaces,
            parity_note=report.parity_note,
            steps=report.steps,
            test_gap_waiver=args.test_gap_waiver,
        )
        rc_list, out_list = run_cmd([
            "gh", "pr", "list",
            "--head", branch,
            "--base", args.base,
            "--state", "open",
            "--json", "number,url",
        ])
        if rc_list != 0:
            return "failed", f"gh pr list failed: {out_list.strip()}", "gh pr list"
        existing = json.loads(out_list or "[]")
        with tempfile.NamedTemporaryFile("w", suffix=".md", delete=False, encoding="utf-8") as tmp:
            tmp.write(body)
            body_path = tmp.name
        try:
            if existing:
                pr_num = existing[0]["number"]
                pr_url = existing[0]["url"]
                repo_slug = parse_repo_slug()
                # Use GitHub REST API PATCH instead of `gh pr edit` to avoid deprecated classic Projects GraphQL errors.
                rc_p, out_p = run_cmd([
                    "gh", "api", "-X", "PATCH",
                    f"repos/{repo_slug}/pulls/{pr_num}",
                    "-f", f"title={args.title.strip()}",
                    "-F", f"body=@{body_path}",
                    "--jq", ".html_url",
                ])
                if rc_p != 0:
                    return "failed", f"PR update failed: {out_p.strip()}", "gh api PATCH"
                report.pr_url = pr_url
                report.pr_action = "updated"
                return "passed", f"Updated PR #{pr_num}: {pr_url}", "gh api PATCH"

            cmd = [
                "gh", "pr", "create",
                "--base", args.base,
                "--head", branch,
                "--title", args.title.strip(),
                "--body-file", body_path,
            ]
            if args.draft:
                cmd.append("--draft")
            rc_c, out_c = run_cmd(cmd)
            if rc_c != 0:
                return "failed", f"gh pr create failed: {out_c.strip()}", "gh pr create"
            url = next((ln.strip() for ln in reversed(out_c.splitlines()) if ln.strip().startswith("http")), out_c.strip())
            report.pr_url = url
            report.pr_action = "created"
            return "passed", f"Created PR: {url}", "gh pr create"
        finally:
            try:
                os.unlink(body_path)
            except OSError:
                pass

    if record_step(report, "Open/Update GitHub PR", step_open_or_update_pr).status == "failed":
        return 1

    def step_enable_auto_merge() -> tuple[str, str, str]:
        if args.draft:
            return "skipped", "Draft PR — auto-merge skipped", "gh pr merge --auto --squash"
        if args.no_auto_merge:
            return "skipped", "Disabled via --no-auto-merge", "gh pr merge --auto --squash"
        if args.base != "main":
            return "skipped", f"Non-main base ({args.base}) — auto-merge skipped", "gh pr merge --auto --squash"
        pr_target = extract_pr_number(report.pr_url) or branch
        cmd = ["gh", "pr", "merge", str(pr_target), "--auto", "--squash"]
        rc_m, out_m = run_cmd(cmd)
        if rc_m == 0:
            return "passed", f"Enabled squash auto-merge for PR #{pr_target}", " ".join(cmd)
        lowered = out_m.lower()
        if "already enabled" in lowered or "is already" in lowered:
            return "passed", f"Squash auto-merge already enabled for PR #{pr_target}", " ".join(cmd)
        # Do not fail an already-created PR if auto-merge is not enabled on the repo or PR is already clean.
        first_line = next((ln.strip() for ln in out_m.splitlines() if ln.strip()), f"exit {rc_m}")
        return "skipped", f"Auto-merge not armed ({first_line})", " ".join(cmd)

    record_step(report, "Enable PR auto-merge", step_enable_auto_merge)

    if args.json:
        print(json.dumps(report.__dict__, default=lambda o: o.__dict__, indent=2))
    else:
        print(f"\n[DONE] PR {report.pr_action}: {report.pr_url}", flush=True)
    return 0


def extract_pr_number(pr_url: str) -> int | None:
    match = re.search(r"/pull/(\d+)\b", pr_url or "")
    return int(match.group(1)) if match else None


class ShipPrSelfTests(unittest.TestCase):
    def test_conventional_commit_validation(self) -> None:
        self.assertIsNotNone(CONVENTIONAL_COMMIT_RE.match("perf(ios,android): virtualize Markdown previews"))
        self.assertIsNotNone(CONVENTIONAL_COMMIT_RE.match("chore(workflow): add ship-pr automation"))
        self.assertIsNone(CONVENTIONAL_COMMIT_RE.match("updated stuff"))

    def test_safe_repo_path_filters_artifacts(self) -> None:
        self.assertTrue(is_safe_repo_path("scripts/ship-pr.py"))
        self.assertTrue(is_safe_repo_path(".agents/skills/ship-pr/SKILL.md"))
        self.assertFalse(is_safe_repo_path(".DS_Store"))
        self.assertFalse(is_safe_repo_path(".build/DerivedData/foo"))
        self.assertFalse(is_safe_repo_path("local.signing.xcconfig"))
        self.assertFalse(is_safe_repo_path("tmp/sample.trace"))

    def test_detect_surfaces_and_parity(self) -> None:
        files = [
            "apps/ios/App/Views/Foo.swift",
            "apps/android/core-ui/src/main/kotlin/Foo.kt",
        ]
        self.assertEqual(detect_surfaces(files), ["android_app", "android_core_ui", "ios_app"])
        self.assertIn("both iOS and Android", parity_summary(files))

    def test_secret_scanner_flags_private_key_only_on_added_lines(self) -> None:
        marker = "-----BEGIN " + "PRIVATE KEY-----"
        clean = f"- {marker}\n+let ok = true\n"
        self.assertEqual(scan_diff_for_secrets(clean), [])
        leaked = f"+{marker}\n"
        self.assertTrue(len(scan_diff_for_secrets(leaked)) == 1)

    def test_pr_body_includes_waiver_when_provided(self) -> None:
        body = build_pr_body(
            summary="Automate commit and PR flow.",
            files=["scripts/ship-pr.py"],
            surfaces=["tooling_or_docs"],
            parity_note="Tooling/docs/config surface touched.",
            steps=[StepOutcome("Repo verify.py gate", "passed", 1200, "4/4 suites passed")],
            test_gap_waiver="Covered by --self-test",
        )
        self.assertIn("无需新增用例：Covered by --self-test", body)
        self.assertIn("Repo verify.py gate", body)

    def test_extract_pr_number_and_auto_merge_flag(self) -> None:
        self.assertEqual(extract_pr_number("https://github.com/venciallee/PocketIon/pull/912"), 912)
        self.assertIsNone(extract_pr_number(""))
        parser = build_parser()
        default_args = parser.parse_args(["--title", "chore(ci): test"])
        self.assertFalse(default_args.no_auto_merge)
        opt_out_args = parser.parse_args(["--title", "chore(ci): test", "--no-auto-merge"])
        self.assertTrue(opt_out_args.no_auto_merge)


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(description="PocketIon automated review, build, commit, and PR workflow.")
    p.add_argument("--title", help="Conventional Commit title & PR title (e.g. 'fix(ios,android): ...').")
    p.add_argument("--summary", default="", help="Short PR summary (defaults to --title).")
    p.add_argument("--commit-body", default="", help="Optional extended commit message body.")
    p.add_argument("--base", default="main", help="Target PR base branch (default: main).")
    p.add_argument("--branch", default="", help="Create this branch off origin/<base> if currently on <base>.")
    p.add_argument("--files", nargs="*", help="Explicit repo-relative files to stage (default: all safe dirty files).")
    p.add_argument("--swift-filter", default="", help="Optional --filter for AntigravityData swift test.")
    p.add_argument("--android-tests", nargs="*", help="Optional --tests class patterns for :apps:android:app:testDebugUnitTest.")
    p.add_argument("--test-gap-waiver", default="", help="Explicit waiver reason if test-gap-guard flags advice.")
    p.add_argument("--skip-builds", action="store_true", help="Skip platform builds when already verified in the same session.")
    p.add_argument("--draft", action="store_true", help="Open PR as a draft.")
    p.add_argument("--no-auto-merge", action="store_true", help="Do not enable GitHub squash auto-merge after opening/updating the PR.")
    p.add_argument("--dry-run", action="store_true", help="Run review & build gates only; do not commit, push, or create PR.")
    p.add_argument("--json", action="store_true", help="Emit JSON report.")
    p.add_argument("--self-test", action="store_true", help="Run deterministic offline unit tests and exit.")
    return p


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.self_test:
        suite = unittest.defaultTestLoader.loadTestsFromTestCase(ShipPrSelfTests)
        res = unittest.TextTestRunner(verbosity=2).run(suite)
        return 0 if res.wasSuccessful() else 1
    if not args.title:
        parser.error("--title is required unless --self-test is specified.")
    if not args.summary:
        args.summary = args.title
    return run_ship_pipeline(args)


if __name__ == "__main__":
    raise SystemExit(main())
