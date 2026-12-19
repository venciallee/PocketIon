#!/usr/bin/env python3
"""
PocketIon Local Core RPC Smoke Test (Phase 1)

Probes PocketIon's own core Connect-RPC endpoints against a user's local
Antigravity `language_server` (or Cloud Relay endpoint) and evaluates
bidirectional PC <-> Mobile version compatibility.

Design invariants:
- Standard library only (zero third-party dependencies).
- Never downloads, scrapes, or stores Antigravity browser JS/bundle code.
- Only calls PocketIon's own read-only core RPCs.
"""

from __future__ import annotations

import argparse
import json
import re
import ssl
import sys
import urllib.error
import urllib.request
from dataclasses import dataclass
from typing import Any, Dict, List, Optional, Tuple

SERVICE_PREFIX = "/exa.language_server_pb.LanguageServerService"
MIN_SUPPORTED_DESKTOP = (2, 34, 0)
MAX_VERIFIED_DESKTOP = (2, 42, 0)


@dataclass(frozen=True)
class RpcProbe:
    method: str
    payload: Dict[str, Any]
    required: bool = True
    description: str = ""


CORE_PROBES: List[RpcProbe] = [
    RpcProbe("GetStatus", {}, True, "Host liveness & serverVersion"),
    RpcProbe("GetUserStatus", {}, True, "Account plan, email & model configs"),
    RpcProbe("RetrieveUserQuotaSummary", {"forceRefresh": True}, False, "Per-pool quota & manual refresh (v2.41.1+)"),
    RpcProbe("GetCascadeModelConfigData", {}, True, "Available models (incl. Gemini Helium)"),
    RpcProbe("GetAllCascadeTrajectories", {}, True, "Conversation trajectory list"),
    RpcProbe("GetWorkspaceInfos", {}, True, "Open workspace roots"),
]


def parse_semver(raw: Optional[str]) -> Optional[Tuple[int, int, int]]:
    if not raw:
        return None
    m = re.search(r"(\d+)\.(\d+)\.(\d+)", raw)
    if not m:
        return None
    return (int(m.group(1)), int(m.group(2)), int(m.group(3)))


def evaluate_version_compat(version_str: Optional[str]) -> Dict[str, Any]:
    parsed = parse_semver(version_str)
    window = {
        "minSupportedDesktop": ".".join(map(str, MIN_SUPPORTED_DESKTOP)),
        "maxVerifiedDesktop": ".".join(map(str, MAX_VERIFIED_DESKTOP)),
    }
    if parsed is None:
        return {
            "status": "unknown",
            "serverVersion": version_str,
            "recommendation": "verify_both_sides",
            **window,
        }
    if parsed < MIN_SUPPORTED_DESKTOP:
        return {
            "status": "desktop_too_old",
            "serverVersion": ".".join(map(str, parsed)),
            "recommendation": "require_desktop_upgrade",
            **window,
        }
    if parsed > MAX_VERIFIED_DESKTOP:
        return {
            "status": "desktop_newer_than_verified",
            "serverVersion": ".".join(map(str, parsed)),
            "recommendation": "recommend_mobile_upgrade",
            **window,
        }
    return {
        "status": "compatible",
        "serverVersion": ".".join(map(str, parsed)),
        "recommendation": "none",
        **window,
    }


def extract_version(payload: Any) -> Optional[str]:
    if not isinstance(payload, dict):
        return None
    for key in ("serverVersion", "desktopVersion", "appVersion", "languageServerVersion", "version"):
        val = payload.get(key)
        if isinstance(val, str) and parse_semver(val):
            return val
    for v in payload.values():
        if isinstance(v, dict):
            nested = extract_version(v)
            if nested:
                return nested
    return None


def call_rpc(
    endpoint: str,
    probe: RpcProbe,
    csrf_token: Optional[str],
    timeout: float,
    insecure: bool,
) -> Dict[str, Any]:
    url = endpoint.rstrip("/") + f"{SERVICE_PREFIX}/{probe.method}"
    body = json.dumps(probe.payload).encode("utf-8")
    headers = {
        "Content-Type": "application/json",
        "Connect-Protocol-Version": "1",
    }
    if csrf_token:
        headers["x-codeium-csrf-token"] = csrf_token

    ctx = None
    if url.lower().startswith("https") and insecure:
        ctx = ssl._create_unverified_context()

    req = urllib.request.Request(url, data=body, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=timeout, context=ctx) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            parsed_json = None
            try:
                parsed_json = json.loads(raw) if raw.strip() else {}
            except json.JSONDecodeError:
                parsed_json = None
            return {
                "method": probe.method,
                "required": probe.required,
                "ok": 200 <= resp.status < 300,
                "httpStatus": resp.status,
                "serverVersion": extract_version(parsed_json),
                "hasHelium": "helium" in raw.lower(),
            }
    except urllib.error.HTTPError as e:
        err_body = e.read().decode("utf-8", errors="replace")[:240]
        return {
            "method": probe.method,
            "required": probe.required,
            "ok": False,
            "httpStatus": e.code,
            "error": err_body,
        }
    except Exception as e:
        return {
            "method": probe.method,
            "required": probe.required,
            "ok": False,
            "httpStatus": None,
            "error": str(e),
        }


def main(argv: List[str]) -> int:
    parser = argparse.ArgumentParser(
        description="PocketIon local core Connect-RPC smoke test & version compatibility probe."
    )
    parser.add_argument(
        "--endpoint",
        help="Base endpoint of local Antigravity language_server (<scheme>://<host>:<port>)",
    )
    parser.add_argument(
        "--csrf-token",
        default=None,
        help="Optional x-codeium-csrf-token header for direct local host requests",
    )
    parser.add_argument(
        "--insecure",
        action="store_true",
        help="Allow self-signed TLS certificate on local language_server",
    )
    parser.add_argument(
        "--timeout",
        type=float,
        default=8.0,
        help="Per-RPC request timeout in seconds (default: 8.0)",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        dest="json_output",
        help="Emit machine-readable JSON summary",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="List core RPC probes and compatibility window without making network calls",
    )
    args = parser.parse_args(argv)

    if args.dry_run:
        summary = {
            "mode": "dry-run",
            "compatibilityWindow": {
                "minSupportedDesktop": ".".join(map(str, MIN_SUPPORTED_DESKTOP)),
                "maxVerifiedDesktop": ".".join(map(str, MAX_VERIFIED_DESKTOP)),
            },
            "probes": [
                {"method": p.method, "required": p.required, "description": p.description}
                for p in CORE_PROBES
            ],
        }
        print(json.dumps(summary, indent=2, ensure_ascii=False))
        return 0

    if not args.endpoint:
        parser.error("--endpoint is required unless --dry-run is specified")

    results: List[Dict[str, Any]] = []
    detected_version: Optional[str] = None
    helium_seen = False

    for probe in CORE_PROBES:
        res = call_rpc(args.endpoint, probe, args.csrf_token, args.timeout, args.insecure)
        results.append(res)
        if not detected_version and res.get("serverVersion"):
            detected_version = res["serverVersion"]
        if res.get("hasHelium"):
            helium_seen = True

    compat = evaluate_version_compat(detected_version)
    required_failures = [r for r in results if r["required"] and not r["ok"]]

    report = {
        "endpoint": args.endpoint,
        "compatibility": compat,
        "heliumDetectedInCatalog": helium_seen,
        "requiredFailures": len(required_failures),
        "results": results,
    }

    if args.json_output:
        print(json.dumps(report, indent=2, ensure_ascii=False))
    else:
        print(f"Endpoint: {args.endpoint}")
        print(
            f"Version Compat: {compat['status']} "
            f"(server={compat['serverVersion']}, window={compat['minSupportedDesktop']}..{compat['maxVerifiedDesktop']}, "
            f"action={compat['recommendation']})"
        )
        print(f"Gemini Helium Detected: {'yes' if helium_seen else 'no'}")
        for r in results:
            tag = "PASS" if r["ok"] else ("FAIL" if r["required"] else "WARN")
            detail = f"HTTP {r.get('httpStatus')}" if r.get("httpStatus") else r.get("error", "error")
            print(f"  [{tag}] {r['method']} ({detail})")

    return 1 if required_failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
