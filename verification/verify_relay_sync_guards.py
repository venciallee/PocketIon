#!/usr/bin/env python3
"""Architecture guards for multi-host relay sync (`verify_relay_sync_guards.py`).

Fail-closed source-scan ratchet enforcing multi-host relay sync invariants across
production sources (`shared/**/*.kt`, `apps/ios/**/*.swift`, `apps/android/**/*.{kt,java}`),
excluding only test source sets/folders, build outputs, and generated folders by path segment:

- R1 (`r1-global-push-health-flag`): Reads of single-host global summary push-health flags
  (Kotlin/Java whole-word `isStreamHealthy`, `isUsingShortPollingFallback`,
  `isSummaryStreamHealthy`; Swift member reads `.isStreamHealthy` plus whole-word
  `isSummaryStreamHealthy`, `isUsingShortPollingFallback`,
  `isSwiftSummaryStreamInShortPollingFallback`), excluding declarations, parameter
  declarations, Swift argument labels, and writer assignments.
  Known limit: Kotlin positional destructuring (`val (_, _, healthy) = syncState`)
  cannot be detected statically without type resolution.
- R2(a) (`r2a-liveness-voter-parity`): Kotlin `HOST_HEALTH_VOTER_PROXY_METHODS` and
  Swift `hostHealthVoterProxyMethods` must each be a single plain string-set literal
  with identical members.
- R2(b) (`r2b-liveness-voter-callers`): Every call to `markRelayInstanceDead(` that does
  not pass literal `true` (named or positional) for `reasonIsUnregistered`.
- R3 (`r3-platform-sync-decisions`): References in `apps/ios` and `apps/android` to the
  step-sync identifiers listed in `r3_platform_sync_identifiers` of the baseline JSON.

Usage:
    python3 verification/verify_relay_sync_guards.py                  # check against baseline
    python3 verification/verify_relay_sync_guards.py --json           # machine-readable report
    python3 verification/verify_relay_sync_guards.py --update-baseline
    python3 verification/verify_relay_sync_guards.py --list           # list matched hits
    python3 verification/verify_relay_sync_guards.py --list-excluded  # list excluded R1 sites
    python3 verification/verify_relay_sync_guards.py --self-test
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path

VERIFICATION_DIR = Path(__file__).resolve().parent
if str(VERIFICATION_DIR) not in sys.path:
    sys.path.insert(0, str(VERIFICATION_DIR))

from relay_sync_guards_rules import (  # noqa: E402
    BaselineError,
    RATCHET_RULES,
    inspect_relay_sync_guards,
    load_baseline_strict,
    scan_tree,
    write_baseline,
)
from relay_sync_guards_selftest import run_self_test  # noqa: E402

ROOT = VERIFICATION_DIR.parent
DEFAULT_BASELINE = VERIFICATION_DIR / "relay_sync_guards_baseline.json"


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Multi-host relay sync architecture guards (source-scan ratchet)."
    )
    parser.add_argument("--json", action="store_true", help="Print JSON output.")
    parser.add_argument(
        "--update-baseline",
        action="store_true",
        help="Rewrite (or repair) the baseline JSON from the current tree.",
    )
    parser.add_argument(
        "--list",
        action="store_true",
        help="Print every matched occurrence (file:line, rule, snippet) and exit 0.",
    )
    parser.add_argument(
        "--list-excluded",
        action="store_true",
        help="Print every excluded R1 declaration/writer site and exit 0.",
    )
    parser.add_argument("--baseline", type=Path, default=DEFAULT_BASELINE, help="Baseline JSON path.")
    parser.add_argument("--root", type=Path, default=ROOT, help="Repository root directory to scan.")
    parser.add_argument("--self-test", action="store_true", help="Run built-in self-tests and exit.")
    return parser


def _print_text_report(result: dict) -> None:
    print("=== Multi-Host Relay Sync Architecture Guards ===")
    by_root = ", ".join(f"{k}: {v}" for k, v in result["scanned_by_root"].items())
    print(f"  Scanned {result['scanned_files']} files ({by_root})")
    for item in result["checks"]:
        print(f"  ✓ {item}")
    is_gha = os.environ.get("GITHUB_ACTIONS", "").lower() == "true"
    for w in result["warnings"]:
        print(f"  [FAIL] [{w['check_id']}] {w['file']}:{w['line']} — {w['message']}")
        if is_gha:
            print(
                f"::error file={w['file']},line={w['line']},title=Relay Sync Guard ({w['check_id']})::{w['message']}"
            )
    for notice in result["notices"]:
        print(f"  [NOTICE] {notice}")
    conservative = result.get("conservatively_lexed_files") or []
    if conservative:
        print(f"  [NOTE] Lexed conservatively ({len(conservative)} file(s)): {', '.join(conservative)}")
    if result["passed"]:
        print(f"RELAY SYNC GUARDS PASSED (totals={result['totals']}).")
    else:
        print(f"RELAY SYNC GUARDS FAILED ({result['warning_count']} violation(s)).")


def _emit_baseline_error(exc: BaselineError, baseline_path: Path, as_json: bool) -> int:
    msg = str(exc)
    if as_json:
        payload = {
            "passed": False,
            "scanned_files": 0,
            "scanned_by_root": {},
            "conservatively_lexed_files": [],
            "warning_count": 1,
            "totals": {},
            "counts": {},
            "r2a_voter_methods": {},
            "r3_platform_sync_identifiers": [],
            "checks": [],
            "notices": [],
            "warnings": [{"check_id": "baseline-invalid", "file": baseline_path.name, "line": 1, "message": msg}],
        }
        print(json.dumps(payload, indent=2))
    else:
        print(f"ERROR: {msg}")
    return 1


def _handle_list_mode(args: argparse.Namespace) -> int:
    _, r3_identifiers = load_baseline_strict(args.baseline)
    scan = scan_tree(args.root, r3_identifiers)
    if args.list_excluded:
        for item in scan["r1_excluded"]:
            print(f"{item.file}:{item.line} [{item.kind}] {item.snippet}")
        print(f"Total R1 excluded sites: {len(scan['r1_excluded'])}")
        return 0
    for hit in scan["hits"]:
        print(f"{hit.file}:{hit.line} [{hit.rule}] {hit.snippet}")
    totals = {r: sum(scan["counts"][r].values()) for r in RATCHET_RULES}
    print(f"Totals: {totals}")
    return 0


def main(argv: list[str] | None = None) -> int:
    args = _build_parser().parse_args(argv)
    if args.self_test:
        return run_self_test(ROOT, DEFAULT_BASELINE)
    if args.update_baseline:
        payload = write_baseline(args.root, args.baseline)
        totals = {r: sum(payload["rules"][r].values()) for r in RATCHET_RULES}
        print(f"Updated {args.baseline}: {totals}")
        return 0
    try:
        if args.list or args.list_excluded:
            return _handle_list_mode(args)
        result = inspect_relay_sync_guards(args.root, args.baseline)
    except BaselineError as exc:
        return _emit_baseline_error(exc, args.baseline, args.json)

    if args.json:
        print(json.dumps(result, indent=2))
    else:
        _print_text_report(result)
    return 0 if result["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
