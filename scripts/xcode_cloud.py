#!/usr/bin/env python3
"""Release checks shared by the Xcode Cloud scripts (ci_scripts/) and ios-release.yml.

  gate           Fail unless the full E2E suite is green on the commit being shipped.
  verify-archive Check the structure, privacy manifests and versions of an .xcarchive.
"""
from __future__ import annotations

import argparse
import json
import os
import plistlib
import sys
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Callable

GITHUB_REPO = "venciallee/PocketIon"
# Same verdict job that ios-release.yml, android-release.yml and release.yml look for.
VERDICT_JOB = "Record Green Baseline Marker & Sync Regression Issue"
EXTENSIONS = ("PocketIonLiveActivity.appex", "PocketIonShare.appex")

Fetch = Callable[[str], dict[str, Any]]


def github_get(path: str) -> dict[str, Any]:
    headers = {"Accept": "application/vnd.github+json", "User-Agent": "xcode-cloud-release-gate"}
    token = os.environ.get("GITHUB_TOKEN", "")
    if token:
        headers["Authorization"] = f"Bearer {token}"
    request = urllib.request.Request(f"https://api.github.com/repos/{GITHUB_REPO}/{path}", headers=headers)
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return json.load(response)
        except urllib.error.HTTPError as exc:
            if exc.code < 500 or attempt == 2:
                raise
        except (urllib.error.URLError, TimeoutError):
            if attempt == 2:
                raise
        time.sleep(5 * (attempt + 1))
    raise AssertionError("unreachable")


def find_green_e2e_run(sha: str, fetch: Fetch) -> int | None:
    runs = fetch(f"actions/workflows/batch-e2e.yml/runs?head_sha={sha}&per_page=10")["workflow_runs"]
    for run in runs:
        if run["conclusion"] != "success":
            continue
        # A run that decided to skip the suite is also a "success"; only the verdict job proves it ran.
        jobs = fetch(f"actions/runs/{run['id']}/jobs?per_page=100")["jobs"]
        if any(job["name"] == VERDICT_JOB and job["conclusion"] == "success" for job in jobs):
            return run["id"]
    return None


def run_gate(sha: str, fetch: Fetch = github_get) -> int:
    if os.environ.get("POCKETION_SKIP_E2E_GATE", "").lower() == "true":
        print("warning: E2E not verified: gate bypassed via POCKETION_SKIP_E2E_GATE=true.")
        return 0
    try:
        run_id = find_green_e2e_run(sha, fetch)
    except (OSError, KeyError, ValueError) as exc:
        # HTTPError and URLError are OSErrors. Not knowing is not the same as green.
        print(f"error: could not read E2E results for {sha} from GitHub: {exc}", file=sys.stderr)
        if isinstance(exc, urllib.error.HTTPError) and exc.code in (403, 429):
            print("Probably rate-limited: add a read-only GITHUB_TOKEN secret to the workflow.", file=sys.stderr)
        return 1
    if run_id is None:
        print(
            f"error: no green full E2E run for {sha}. Run batch-e2e.yml (mode=release) on this commit first, "
            "or set POCKETION_SKIP_E2E_GATE=true (bootstrap / hotfix only).",
            file=sys.stderr,
        )
        return 1
    print(f"Verified full E2E green run {run_id} for {sha}.")
    return 0


def archive_problems(archive: Path, build_number: str = "") -> list[str]:
    app = archive / "Products/Applications/PocketIon.app"
    watch_app = app / "Watch/PocketIonWatch.app"
    watch_widgets = watch_app / "PlugIns/PocketIonWatchWidgets.appex"
    bundles = [
        app,
        *(app / "PlugIns" / name for name in EXTENSIONS),
        watch_app,
        watch_widgets,
    ]
    missing = [p for p in (archive / "Info.plist", *(b / "Info.plist" for b in bundles)) if not p.is_file()]
    if missing:
        return [f"missing {p.relative_to(archive)}" for p in missing]

    problems: list[str] = []
    if "ApplicationProperties" not in plistlib.loads((archive / "Info.plist").read_bytes()):
        problems.append("not a valid iOS App Archive (missing ApplicationProperties)")
    for bundle in bundles:
        if not (bundle / "PrivacyInfo.xcprivacy").is_file():
            problems.append(f"missing embedded privacy manifest in {bundle.name}")

    plists = [plistlib.loads((b / "Info.plist").read_bytes()) for b in bundles]
    if plists[0].get("ITSAppUsesNonExemptEncryption") is not False:
        problems.append("ITSAppUsesNonExemptEncryption must be false")
    watch_plist = plists[bundles.index(watch_app)]
    if watch_plist.get("ITSAppUsesNonExemptEncryption") is not False:
        problems.append("PocketIonWatch.app ITSAppUsesNonExemptEncryption must be false")
    app_bundle_id = plists[0].get("CFBundleIdentifier")
    watch_companion_id = watch_plist.get("WKCompanionAppBundleIdentifier")
    if app_bundle_id and watch_companion_id and watch_companion_id != app_bundle_id:
        problems.append(
            f"PocketIonWatch.app WKCompanionAppBundleIdentifier={watch_companion_id!r} differs from {app_bundle_id!r}"
        )
    launch_attr_types = watch_plist.get("WKSupportsLiveActivityLaunchAttributeTypes")
    if not isinstance(launch_attr_types, list) or "AntigravityActivityAttributes" not in launch_attr_types:
        problems.append(
            "PocketIonWatch.app WKSupportsLiveActivityLaunchAttributeTypes must include 'AntigravityActivityAttributes'"
        )
    for bundle, plist in zip(bundles, plists):
        for key in ("CFBundleShortVersionString", "CFBundleVersion"):
            if plist.get(key) != plists[0].get(key):
                problems.append(f"{bundle.name} {key}={plist.get(key)!r} differs from the app's {plists[0].get(key)!r}")
    if build_number and plists[0].get("CFBundleVersion") != build_number:
        problems.append(f"CFBundleVersion={plists[0].get('CFBundleVersion')!r}, expected {build_number!r}")
    return problems


def _dir_size_bytes(path: Path) -> int:
    return sum(p.stat().st_size for p in path.rglob("*") if p.is_file() and not p.is_symlink())


def run_verify_archive(archive: Path, build_number: str = "") -> int:
    problems = archive_problems(archive, build_number)
    for problem in problems:
        print(f"error: {problem}", file=sys.stderr)
    if problems:
        return 1
    app = archive / "Products/Applications/PocketIon.app"
    watch_app = app / "Watch/PocketIonWatch.app"
    watch_widgets = watch_app / "PlugIns/PocketIonWatchWidgets.appex"
    print("[PASS] Archive structure, 5 bundles (including Apple Watch & WatchWidgets), privacy manifests, versions and export compliance.")
    for label, target in (
        ("PocketIon.app (total)", app),
        ("  PlugIns/PocketIonLiveActivity.appex", app / "PlugIns/PocketIonLiveActivity.appex"),
        ("  PlugIns/PocketIonShare.appex", app / "PlugIns/PocketIonShare.appex"),
        ("  Watch/PocketIonWatch.app (incl. widgets)", watch_app),
        ("    PlugIns/PocketIonWatchWidgets.appex", watch_widgets),
    ):
        if target.exists():
            size_bytes = _dir_size_bytes(target)
            print(f"[SIZE] {label}: {size_bytes / (1024 * 1024):.2f} MB ({size_bytes} bytes)")
    return 0


def run_self_test() -> int:
    os.environ.pop("POCKETION_SKIP_E2E_GATE", None)

    def fake(conclusion: str, verdict: str) -> Fetch:
        def fetch(path: str) -> dict[str, Any]:
            if "/runs?" in path:
                return {"workflow_runs": [{"id": 7, "conclusion": conclusion}]}
            return {"jobs": [{"name": VERDICT_JOB, "conclusion": verdict}]}
        return fetch

    def rate_limited(path: str) -> dict[str, Any]:
        raise urllib.error.HTTPError(path, 403, "rate limit", None, None)  # type: ignore[arg-type]

    assert run_gate("sha", fake("success", "success")) == 0
    assert run_gate("sha", fake("success", "skipped")) == 1, "a skipped suite is not green"
    assert run_gate("sha", fake("failure", "success")) == 1
    assert run_gate("sha", fake(None, "success")) == 1, "a running suite is not green"  # type: ignore[arg-type]
    assert run_gate("sha", lambda _: {"workflow_runs": []}) == 1
    assert run_gate("sha", rate_limited) == 1, "an unreadable result must block"
    os.environ["POCKETION_SKIP_E2E_GATE"] = "true"
    assert run_gate("sha", rate_limited) == 0
    del os.environ["POCKETION_SKIP_E2E_GATE"]

    with tempfile.TemporaryDirectory() as tmp:
        archive = Path(tmp)
        app = archive / "Products/Applications/PocketIon.app"
        watch_app = app / "Watch/PocketIonWatch.app"
        watch_widgets = watch_app / "PlugIns/PocketIonWatchWidgets.appex"
        good = {
            "CFBundleIdentifier": "com.thousandtimes.pocketion",
            "CFBundleShortVersionString": "1.2.3",
            "CFBundleVersion": "42",
            "ITSAppUsesNonExemptEncryption": False,
        }
        good_watch = {
            **good,
            "CFBundleIdentifier": "com.thousandtimes.pocketion.watchkitapp",
            "WKCompanionAppBundleIdentifier": "com.thousandtimes.pocketion",
            "WKSupportsLiveActivityLaunchAttributeTypes": ["AntigravityActivityAttributes"],
        }
        assert archive_problems(archive), "an empty archive must fail"
        (archive / "Info.plist").write_bytes(plistlib.dumps({"ApplicationProperties": {}}))
        for bundle in (app, *(app / "PlugIns" / name for name in EXTENSIONS), watch_app, watch_widgets):
            bundle.mkdir(parents=True)
            plist = good_watch if bundle == watch_app else good
            (bundle / "Info.plist").write_bytes(plistlib.dumps(plist))
            (bundle / "PrivacyInfo.xcprivacy").touch()
        assert archive_problems(archive, "42") == []
        assert run_verify_archive(archive, "42") == 0
        assert archive_problems(archive, "43"), "a wrong build number must fail"
        share = app / "PlugIns/PocketIonShare.appex"
        (share / "Info.plist").write_bytes(plistlib.dumps({**good, "CFBundleVersion": "1"}))
        assert archive_problems(archive), "an extension with another build number must fail"
        (share / "Info.plist").write_bytes(plistlib.dumps(good))
        (share / "PrivacyInfo.xcprivacy").unlink()
        assert archive_problems(archive), "a missing privacy manifest must fail"
        (share / "PrivacyInfo.xcprivacy").touch()
        (watch_app / "Info.plist").write_bytes(
            plistlib.dumps({**good_watch, "WKCompanionAppBundleIdentifier": "com.wrong.app"})
        )
        assert archive_problems(archive), "mismatched watch companion bundle id must fail"
        (watch_app / "Info.plist").write_bytes(
            plistlib.dumps({**good_watch, "WKSupportsLiveActivityLaunchAttributeTypes": []})
        )
        assert archive_problems(archive), "empty WKSupportsLiveActivityLaunchAttributeTypes must fail"
        watch_without_la = {k: v for k, v in good_watch.items() if k != "WKSupportsLiveActivityLaunchAttributeTypes"}
        (watch_app / "Info.plist").write_bytes(plistlib.dumps(watch_without_la))
        assert archive_problems(archive), "missing WKSupportsLiveActivityLaunchAttributeTypes must fail"
        (watch_app / "Info.plist").write_bytes(plistlib.dumps(good_watch))
        (watch_widgets / "PrivacyInfo.xcprivacy").unlink()
        assert archive_problems(archive), "a missing watch widget privacy manifest must fail"
        (watch_widgets / "PrivacyInfo.xcprivacy").touch()
        (watch_app / "Info.plist").unlink()
        assert archive_problems(archive), "a missing embedded watch app must fail"

    print("xcode_cloud.py --self-test PASSED")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--self-test", action="store_true")
    sub = parser.add_subparsers(dest="command")
    gate = sub.add_parser("gate")
    gate.add_argument("--sha", required=True)
    verify = sub.add_parser("verify-archive")
    verify.add_argument("archive", type=Path)
    verify.add_argument("--build-number", default="")
    args = parser.parse_args()
    if args.self_test:
        return run_self_test()
    if args.command == "gate":
        return run_gate(args.sha)
    if args.command == "verify-archive":
        return run_verify_archive(args.archive, args.build_number)
    parser.error("choose gate, verify-archive or --self-test")


if __name__ == "__main__":
    sys.exit(main())
