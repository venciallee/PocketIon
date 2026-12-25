#!/usr/bin/env python3
"""Local Desktop Connect smoke. Write mode creates a session and can consume quota."""
from __future__ import annotations

import argparse
import http.client
import json
import re
import runpy
import ssl
import sys
import tempfile
import time
from datetime import datetime
from pathlib import Path
from urllib.parse import urlsplit

SPECS = Path(__file__).resolve().parents[1] / "specs"
CORE = json.loads((SPECS / "core-rpcs.json").read_text())
READS = ("GetStatus", "GetUserStatus", "RetrieveUserQuotaSummary", "GetCascadeModelConfigData",
         "GetAllCascadeTrajectories", "GetWorkspaceInfos")
STEPS = "GetCascadeTrajectorySteps"
WRITES = ("StartCascade", "SendUserCascadeMessage", "HandleCascadeUserInteraction")
META = {"ideName": "antigravity", "extensionName": "antigravity", "locale": "en"}


def parse_semver(raw):
    match = re.fullmatch(r"v?(\d+)\.(\d+)\.(\d+)(?:[-+][\w.-]+)?", str(raw).strip())
    return tuple(map(int, match.groups())) if match else None


def evaluate_version_compat(version):
    parsed = parse_semver(version)
    if not parsed:
        return "verify_both_sides"
    if parsed < parse_semver(CORE["minSupportedDesktopVersion"]):
        return "require_desktop_upgrade"
    return "compatible"


def check_plan():
    catalog = json.loads((SPECS / "upstream-rpc-catalog.json").read_text())
    methods = CORE["methods"]
    low = parse_semver(CORE["minSupportedDesktopVersion"])
    last_smoke = CORE.get("lastSmokeTestedDesktopVersion")
    parsed_smoke = parse_semver(last_smoke) if last_smoke is not None else low
    allowed_methods = set(catalog["services"][CORE["service"]]) | set((catalog.get("deprecatedUpstreamMethods") or {}).keys())
    if not low or not parsed_smoke or low > parsed_smoke or not set(methods) <= allowed_methods:
        raise ValueError("Invalid Desktop floor or catalog")
    if not set((*READS, STEPS, *WRITES)) <= methods.keys() or {
        k for k, v in methods.items() if v["required"]
    } != set((*READS, STEPS)) - {"RetrieveUserQuotaSummary"}:
        raise ValueError("Invalid probe plan")


def connect(args):
    if not args.endpoint:
        bridge = runpy.run_path(str(Path(__file__).with_name("mac-companion-bridge.py")))
        host = bridge["discover_local_language_server"]() if sys.platform == "darwin" else None
        if not host:
            raise ValueError("Start Antigravity on macOS or provide --endpoint and --csrf-token")
        args.endpoint = host["upstream_url"]
        args.csrf_token = host["upstream_csrf"]
        args.insecure = True
    try:
        url = urlsplit(args.endpoint)
        _ = url.port
    except ValueError:
        raise ValueError("Invalid --endpoint URL") from None
    if url.scheme not in ("https", "http") or not url.hostname or url.username or url.query or url.fragment:
        raise ValueError("Invalid --endpoint URL")
    if url.hostname not in ("localhost", "127.0.0.1", "::1") and (
        args.include_write_smoke or args.insecure or url.scheme != "https"
    ):
        raise ValueError("Writes, HTTP and --insecure require a loopback endpoint")
    headers = {"Content-Type": "application/json", "Connect-Protocol-Version": "1"}
    if args.csrf_token:
        headers["x-codeium-csrf-token"] = args.csrf_token

    def call(method, payload):
        if url.scheme == "https":
            context = ssl._create_unverified_context() if args.insecure else ssl.create_default_context()
            conn = http.client.HTTPSConnection(url.hostname, url.port, timeout=12, context=context)
        else:
            conn = http.client.HTTPConnection(url.hostname, url.port, timeout=12)
        try:
            path = f"{url.path.rstrip('/')}/{CORE['service']}/{method}"
            conn.request("POST", path, json.dumps(payload), headers)
            response = conn.getresponse()
            return response.status, response.read()
        finally:
            conn.close()
    return call


class InvalidResponse(Exception):
    pass


def require(condition, reason):
    if not condition:
        raise InvalidResponse(reason)


def models(data):
    configs = data.get("clientModelConfigs")
    require(isinstance(configs, list) and configs, "missing model catalog")

    def identifier(config):
        model = config["modelOrAlias"]["model"]
        require(isinstance(model, str) and model.strip(), "invalid model ID")
        return model

    ids = [identifier(c) for c in configs]
    default = identifier(data.get("defaultOverrideModelConfig") or configs[0])
    require(default in ids, "default model missing from catalog")
    return {"modelCount": len(ids), "heliumAvailable": any("HELIUM" in m.upper() for m in ids)}


def modified(summary):
    value = summary.get("lastModifiedTime") or summary.get("updatedAt") or summary.get("lastStepTime") or summary.get("lastUserInputTime") or summary.get("createdTime")
    if isinstance(value, dict):
        return float(value["seconds"])
    return datetime.fromisoformat(value.replace("Z", "+00:00")).timestamp() if value else 0


def extract_version(data):
    keys = ("serverVersion", "desktopVersion", "appVersion", "languageServerVersion", "version")
    for obj in [data, *(data.get(k) for k in ("serverInfo", "userStatus", "host", "metadata", "status"))]:
        if isinstance(obj, dict):
            for key in keys:
                parsed = parse_semver(obj.get(key))
                if parsed:
                    return ".".join(map(str, parsed))
    return None


def validate(method, data, result):
    if method == "GetStatus":
        raw = extract_version(data)
        result.update(serverVersion=raw,
                      compatibility=evaluate_version_compat(raw))
    elif method == "GetUserStatus":
        require(isinstance(data.get("userStatus"), dict), "missing userStatus")
    elif method == "RetrieveUserQuotaSummary":
        require(data and isinstance(data.get("quotaSummary", data), dict), "invalid quota summary")
    elif method == "GetCascadeModelConfigData":
        result.update(models(data))
    elif method == "GetAllCascadeTrajectories":
        history = data.get("trajectorySummaries", {})
        require(isinstance(history, dict), "invalid trajectorySummaries")
        require(all(key.strip() and isinstance(item, dict) for key, item in history.items()), "invalid session")
        return {key: modified(item) for key, item in history.items()}
    elif method in ("GetWorkspaceInfos", STEPS):
        items = data.get("steps", []) if method == STEPS else data.get("workspaces", data.get("workspaceInfos", []))
        require(isinstance(items, list) and all(isinstance(i, dict) for i in items), "invalid snapshot")
        fields = {"steps"} if method == STEPS else {"workspaces", "workspaceInfos"}
        require(not data or fields.intersection(data), "missing snapshot fields")
    return data


def smoke(call, write):
    results = []

    def probe(method, payload, check=None):
        result = {"method": method, "http": None, "ok": False}
        results.append(result)
        try:
            status, raw = call(method, payload)
            result["http"] = status
            data = json.loads(raw)
            require(isinstance(data, dict), "expected JSON object")
            if status != 200 or "error" in data or "code" in data:
                code = data.get("code")
                safe = {"invalid_argument", "unimplemented", "unauthenticated", "permission_denied",
                        "unavailable", "internal", "not_found", "resource_exhausted", "failed_precondition"}
                raise InvalidResponse(code if isinstance(code, str) and code in safe else "RPC error (body redacted)")
            value = validate(method, data, result)
            if check:
                check(data)
            result["ok"] = True
            return value
        except InvalidResponse as exc:
            result["error"] = str(exc)
        except (OSError, http.client.HTTPException, ValueError, TypeError, KeyError, AttributeError, OverflowError) as exc:
            result["error"] = type(exc).__name__ + " (details redacted)"
        return None

    payloads = {"RetrieveUserQuotaSummary": {"forceRefresh": True},
                "GetCascadeModelConfigData": {"metadata": META}}
    for method in READS:
        value = probe(method, payloads.get(method, {}))
        if method == "GetAllCascadeTrajectories":
            history = value
    if history:
        latest = max(history, key=history.get)
        probe(STEPS, {"cascadeId": latest, "stepOffset": 0})
    if write and all(r["ok"] or not CORE["methods"][r["method"]]["required"] for r in results):
        with tempfile.TemporaryDirectory(prefix="pocketion-smoke-") as directory:
            write_session(probe, Path(directory).resolve().as_uri(), results, history)
    return results


def write_session(probe, uri, results, history):
    def fresh(data):
        cid = data.get("cascadeId")
        require(isinstance(cid, str) and cid.strip() and cid not in history, "missing or reused cascadeId")

    session = probe("StartCascade", {"metadata": META, "workspaceUris": [uri]}, fresh)
    if not session:
        return
    cid = session["cascadeId"]
    prompt = "PocketIon smoke. Reply OK only. Do not use tools, run commands or access files."
    if probe("SendUserCascadeMessage", {"cascadeId": cid, "metadata": META, "items": [{"text": prompt}]}) is None:
        return
    for attempt in range(5):
        if attempt:
            time.sleep(1)
        snapshot = probe(STEPS, {"cascadeId": cid, "stepOffset": 0})
        if snapshot is None:
            return
        for index, step in enumerate(snapshot.get("steps", [])):
            request = step.get("requestedInteraction")
            if (step.get("cascadeId", cid) == cid and isinstance(request, dict)
                    and isinstance(request.get("permission"), dict)):
                interaction = {"trajectoryId": step.get("trajectoryId") or snapshot.get("trajectoryId") or cid,
                               "stepIndex": index, "permission": {"allow": False, "scope": "PERMISSION_SCOPE_UNSPECIFIED"}}
                if probe(WRITES[-1], {"cascadeId": cid, "interaction": interaction}) is not None:
                    probe(STEPS, {"cascadeId": cid, "stepOffset": 0})
                return
    results.append({"method": WRITES[-1], "skipped": "no permission request"})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--endpoint")
    parser.add_argument("--csrf-token")
    for flag in ("insecure", "json", "dry-run", "include-write-smoke"):
        parser.add_argument("--" + flag, action="store_true")
    args = parser.parse_args()
    report = {
        key: CORE[key]
        for key in ("minSupportedDesktopVersion", "lastSmokeTestedDesktopVersion")
        if key in CORE
    }
    report["probes"] = [*READS, STEPS] + (list(WRITES) if args.include_write_smoke else [])
    try:
        check_plan()
        if not args.dry_run:
            results = report["results"] = smoke(connect(args), args.include_write_smoke)
            report["ok"] = all(r.get("ok", True) or not CORE["methods"][r["method"]]["required"]
                               and r["method"] not in WRITES for r in results)
        else:
            report["ok"] = True
    except ValueError as exc:
        report.update(ok=False, error=str(exc) if type(exc) is ValueError else "Invalid configuration")
    print(json.dumps(report, indent=None if args.json else 2))
    return 0 if report["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
