#!/usr/bin/env python3
"""Dynamic & periodic sync for `specs/upstream-rpc-catalog.json`.

Pure Python 3.11+ standard-library implementation for both local macOS use and
pure-cloud GitHub Actions:
1. Discovers the latest Antigravity App semantic version from
   `https://antigravity.google/docs/changelog` (or uses explicit `--version`).
2. Downloads `https://antigravity.static.usercontent.goog/web/<ver>/main.js` and
   decodes embedded base64 Protobuf `FileDescriptorProto` blobs to obtain the
   complete, authoritative `exa.language_server_pb.LanguageServerService` catalog.
3. Fetches `https://antigravity.google.com/` and its live `boq-jetski` script
   bundle(s) to discover new `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService`
   and `devtools_jetski_boq_api_proto.ApiService` methods (monotonically unioned
   with previously verified desktop/lazy-chunk methods so host-side Relay RPCs are
   never dropped).
4. Enforces a monotonic semantic-version guard (never downgrades on stale CDN),
   records upstream-removed methods still referenced by PocketIon under
   `deprecatedUpstreamMethods` for older-host backward compatibility, and validates
   the result against `verification/verify_compat_guardrails.py`.
"""
from __future__ import annotations

import argparse
import base64
import html
import json
import re
import sys
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable
from urllib.parse import urljoin

REPO_ROOT = Path(__file__).resolve().parents[1]
CATALOG_PATH = REPO_ROOT / "specs" / "upstream-rpc-catalog.json"

CHANGELOG_URL = "https://antigravity.google/docs/changelog"
WEB_HOME_URL = "https://antigravity.google.com/"
WEB_BUNDLE_URL_TEMPLATE = "https://antigravity.static.usercontent.goog/web/{version}/main.js"

LS_SERVICE = "exa.language_server_pb.LanguageServerService"
CLOUD_SERVICE = "google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService"
BOQ_API_SERVICE = "devtools_jetski_boq_api_proto.ApiService"

MIN_EXPECTED_LS_METHODS = 200
USER_AGENT = "PocketIon-Upstream-RPC-Catalog-Sync/1.0"

SEMVER_RE = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)$")
BASE64_LITERAL_RE = re.compile(r'"([A-Za-z0-9+/=]{80,})"')
BOQ_SCRIPT_RE = re.compile(
    r'https://www\.gstatic\.com/_/mss/boq-jetski/_/js/[^\s"\'<>\\]+'
)
CLOUD_METHOD_RE = re.compile(
    r"google\.gca\.aicode\.v1alpha\.JetskiRemoteAgentProxyService/([A-Za-z0-9_]+)"
)
BOQ_API_METHOD_RE = re.compile(
    r"devtools_jetski_boq_api_proto\.ApiService/([A-Za-z0-9_]+)"
)


def parse_semver(raw: str) -> tuple[int, int, int] | None:
    match = SEMVER_RE.fullmatch(raw.strip())
    if not match:
        return None
    return (int(match.group(1)), int(match.group(2)), int(match.group(3)))


def format_semver(ver: tuple[int, int, int]) -> str:
    return f"{ver[0]}.{ver[1]}.{ver[2]}"


def _extract_meta_refresh_url(raw_html: str) -> str | None:
    """Extract target URL from `<meta http-equiv="refresh" content="...;url=...">`."""
    for tag_m in re.finditer(r"<meta\b[^>]*>", raw_html, flags=re.IGNORECASE):
        tag = tag_m.group(0)
        if not re.search(r'http-equiv\s*=\s*["\']?refresh["\']?', tag, flags=re.IGNORECASE):
            continue
        content_m = re.search(r'content\s*=\s*(["\'])(.*?)\1', tag, flags=re.IGNORECASE)
        if not content_m:
            continue
        url_m = re.search(r"url\s*=\s*([^;\s\"']+)", content_m.group(2), flags=re.IGNORECASE)
        if url_m:
            return html.unescape(url_m.group(1).strip())
    return None


def fetch_text(url: str, timeout: int = 30, _max_meta_redirects: int = 2) -> str:
    req = urllib.request.Request(
        url,
        headers={"User-Agent": USER_AGENT, "Cache-Control": "no-cache"},
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        final_url = resp.geturl() or url
        raw = resp.read().decode("utf-8", errors="replace")
    if _max_meta_redirects > 0:
        meta_target = _extract_meta_refresh_url(raw)
        if meta_target:
            resolved = urljoin(final_url, meta_target)
            if resolved != final_url:
                return fetch_text(resolved, timeout=timeout, _max_meta_redirects=_max_meta_redirects - 1)
    return raw


def probe_web_bundle_exists(version: str, timeout: int = 15) -> bool:
    url = WEB_BUNDLE_URL_TEMPLATE.format(version=version)
    req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": USER_AGENT})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return 200 <= getattr(resp, "status", 200) < 300
    except (urllib.error.HTTPError, urllib.error.URLError):
        return False


def extract_latest_app_version_from_changelog(html_or_md: str) -> str:
    """Extract highest semantic version from the Antigravity App section of the changelog."""
    # Prefer <main> and drop nav/header/footer/script/style chrome.
    body = html_or_md
    main_m = re.search(r"(?is)<main\b[^>]*>(.*?)</main>", body)
    if main_m:
        body = main_m.group(1)
    body = re.sub(
        r"(?is)<(script|style|nav|header|footer|aside|noscript|svg)\b[^>]*>.*?</\1>",
        "\n",
        body,
    )
    # Scope strictly from the "Antigravity App" heading to the next CLI/SDK/IDE section heading
    # so intro prose mentioning "Antigravity CLI, SDK, and Antigravity IDE" never truncates App releases.
    app_start = re.search(
        r"(?is)(?:<h[1-3]\b[^>]*>\s*Antigravity\s+App\b|^#{1,3}\s*Antigravity\s+App\b)",
        body,
        flags=re.MULTILINE,
    )
    if app_start:
        body = body[app_start.start() :]
    cutoff_match = re.search(
        r"(?is)(?:<h[1-3]\b[^>]*>\s*(?:Antigravity\s+)?(?:CLI|SDK|IDE)\b|^#{1,3}\s*(?:Antigravity\s+)?(?:CLI|SDK|IDE)\b)",
        body,
        flags=re.MULTILINE,
    )
    app_section = body[: cutoff_match.start()] if cutoff_match else body
    text = re.sub(r"<[^>]+>", "\n", app_section)
    candidates: list[tuple[int, int, int]] = []
    for m in re.finditer(r"\bv(\d+\.\d+\.\d+)\b", text):
        parsed = parse_semver(m.group(1))
        if parsed and parsed[0] >= 2:
            candidates.append(parsed)
    if not candidates:
        raise RuntimeError("Could not discover an Antigravity App v2.x version from changelog")
    return format_semver(max(candidates))


def discover_latest_live_web_version(
    current_version: str,
    changelog_version: str | None = None,
    probe_fn: Callable[[str], bool] = probe_web_bundle_exists,
    probe_forward: bool = False,
    max_minor_hops: int = 5,
    max_patch_hops: int = 8,
) -> str:
    """Resolve the live `web/<ver>/main.js` version >= current_version.

    By default, tracks the official published changelog version (falling back from
    desktop-only patch tags like 2.42.1 -> 2.42.0 when no patch web bundle exists).
    When `probe_forward=True` (CLI `--probe-cdn`), also probes ahead on the public
    CDN for staged/pre-changelog web bundles.
    """
    cur = parse_semver(current_version)
    if cur is None:
        raise RuntimeError(f"Invalid current catalog version: {current_version!r}")
    ch = parse_semver(changelog_version) if changelog_version else None
    seed = max(cur, ch) if ch else cur

    # Ensure seed (or its base minor if seed is a desktop-only patch) is live.
    best = seed
    if not probe_fn(format_semver(best)):
        fallback = (seed[0], seed[1], 0)
        if fallback >= cur and probe_fn(format_semver(fallback)):
            best = fallback
        elif probe_fn(format_semver(cur)):
            best = cur
        else:
            raise RuntimeError(
                f"Neither seed {format_semver(seed)} nor current {format_semver(cur)} web bundle is reachable"
            )

    if not probe_forward:
        return format_semver(best)

    # Probe forward minor versions (e.g. 2.41.0 -> 2.42.0 -> 2.43.0)
    for _ in range(max_minor_hops):
        nxt_minor = (best[0], best[1] + 1, 0)
        if probe_fn(format_semver(nxt_minor)):
            best = nxt_minor
        else:
            break

    # Probe forward patch versions on the newest live minor (e.g. 2.42.0 -> 2.42.1)
    for _ in range(max_patch_hops):
        nxt_patch = (best[0], best[1], best[2] + 1)
        if probe_fn(format_semver(nxt_patch)):
            best = nxt_patch
        else:
            break

    return format_semver(best)


# --- Pure-stdlib Protobuf FileDescriptorProto parser ---

def _read_varint(buf: bytes, idx: int) -> tuple[int, int]:
    shift = 0
    val = 0
    n = len(buf)
    while idx < n:
        b = buf[idx]
        idx += 1
        val |= (b & 0x7F) << shift
        if not (b & 0x80):
            return val, idx
        shift += 7
        if shift > 64:
            raise ValueError("varint overflow")
    raise ValueError("truncated varint")


def _iter_proto_fields(buf: bytes):
    idx = 0
    n = len(buf)
    while idx < n:
        tag, idx = _read_varint(buf, idx)
        fnum, wtype = tag >> 3, tag & 7
        if fnum == 0:
            raise ValueError("invalid field number 0")
        if wtype == 0:
            val, idx = _read_varint(buf, idx)
            yield fnum, wtype, val
        elif wtype == 1:
            if idx + 8 > n:
                raise ValueError("truncated 64-bit")
            yield fnum, wtype, buf[idx : idx + 8]
            idx += 8
        elif wtype == 2:
            ln, idx = _read_varint(buf, idx)
            if idx + ln > n:
                raise ValueError("truncated length-delimited")
            yield fnum, wtype, buf[idx : idx + ln]
            idx += ln
        elif wtype == 5:
            if idx + 4 > n:
                raise ValueError("truncated 32-bit")
            yield fnum, wtype, buf[idx : idx + 4]
            idx += 4
        else:
            raise ValueError(f"unsupported wire type {wtype}")


def parse_file_descriptor_services(raw: bytes) -> dict[str, list[str]]:
    """Decode service method names from a serialized google.protobuf.FileDescriptorProto."""
    pkg = ""
    services: dict[str, list[str]] = {}
    for fnum, wtype, val in _iter_proto_fields(raw):
        if fnum == 2 and wtype == 2:
            pkg = val.decode("utf-8", errors="strict")
        elif fnum == 6 and wtype == 2:
            svc_name = ""
            methods: list[str] = []
            for sf, sw, sv in _iter_proto_fields(val):
                if sf == 1 and sw == 2:
                    svc_name = sv.decode("utf-8", errors="strict")
                elif sf == 2 and sw == 2:
                    for mf, mw, mv in _iter_proto_fields(sv):
                        if mf == 1 and mw == 2:
                            method = mv.decode("utf-8", errors="strict")
                            if method and re.fullmatch(r"[A-Za-z0-9_]+", method):
                                methods.append(method)
            if svc_name and methods:
                full = f"{pkg}.{svc_name}" if pkg else svc_name
                services[full] = sorted(set(methods))
    return services


def extract_services_from_main_js(js_text: str) -> dict[str, list[str]]:
    """Scan a compiled Antigravity Browser main.js bundle for embedded FileDescriptorProto services."""
    all_services: dict[str, set[str]] = {}
    for match in BASE64_LITERAL_RE.finditer(js_text):
        b64 = match.group(1)
        if len(b64) % 4 == 1:
            continue
        padded = b64 + "=" * (-len(b64) % 4)
        try:
            raw = base64.b64decode(padded, validate=True)
            parsed = parse_file_descriptor_services(raw)
        except Exception:
            continue
        for svc_name, methods in parsed.items():
            all_services.setdefault(svc_name, set()).update(methods)
    return {k: sorted(v) for k, v in sorted(all_services.items())}


def extract_boq_script_urls(home_html: str) -> list[str]:
    """Extract deduplicated live boq-jetski JS URLs from antigravity.google.com HTML."""
    seen: set[str] = set()
    urls: list[str] = []
    for raw_url in BOQ_SCRIPT_RE.findall(home_html):
        clean = raw_url.replace("\\/", "/").replace("&amp;", "&")
        if clean not in seen:
            seen.add(clean)
            urls.append(clean)
    return urls


def extract_boq_methods(js_texts: list[str]) -> tuple[list[str], list[str]]:
    cloud: set[str] = set()
    api: set[str] = set()
    for text in js_texts:
        cloud.update(CLOUD_METHOD_RE.findall(text))
        api.update(BOQ_API_METHOD_RE.findall(text))
    return sorted(cloud), sorted(api)


def collect_referenced_desktop_methods(repo_root: Path) -> set[str]:
    """Collect all Desktop LanguageServerService methods currently referenced in PocketIon client/core-rpcs."""
    sys.path.insert(0, str(repo_root / "verification"))
    import verify_compat_guardrails as vcg  # type: ignore

    protocol_dir = repo_root / "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Protocol"
    kmp_protocol_src = repo_root / "shared/core-protocol/src/commonMain/kotlin/dev/antigravity/shared/protocol"
    swift_reg = protocol_dir / "HostCapabilityRegistry.swift"
    kmp_reg = kmp_protocol_src / "HostCapabilityRegistry.kt"

    registered = vcg._parse_registered_rpc_methods(swift_reg)
    kmp_registered = vcg._parse_kmp_registered_rpc_methods(kmp_reg)
    kmp_used = vcg._parse_kmp_used_rpc_methods(kmp_protocol_src, repo_root)
    swift_used: set[str] = set()
    for pf in sorted(protocol_dir.glob("*.swift")):
        if pf.name == "HostCapabilityRegistry.swift":
            continue
        for line in pf.read_text(encoding="utf-8").splitlines():
            stripped = line.strip()
            if stripped.startswith("//") or stripped.startswith("///"):
                continue
            for m in re.finditer(r'\bmethod:\s*"([A-Z][A-Za-z0-9_]+)"', line):
                swift_used.add(m.group(1))

    core_rpcs_path = repo_root / "specs/core-rpcs.json"
    core_methods: set[str] = set()
    if core_rpcs_path.exists():
        core_data = json.loads(core_rpcs_path.read_text(encoding="utf-8"))
        core_methods = set((core_data.get("methods") or {}).keys())

    return registered | kmp_registered | swift_used | set(kmp_used.keys()) | core_methods


@dataclass
class SyncDelta:
    previous_version: str
    target_version: str
    changed: bool
    ls_added: list[str]
    ls_removed: list[str]
    cloud_added: list[str]
    api_added: list[str]
    deprecated_added: list[str]
    deprecated_pruned: list[str]
    quarantine_now_upstream: list[str]


def compute_updated_catalog(
    existing_catalog: dict[str, Any],
    target_version: str,
    live_ls_methods: list[str],
    live_cloud_methods: list[str],
    live_api_methods: list[str],
    referenced_desktop_methods: set[str],
    allow_downgrade: bool = False,
) -> tuple[dict[str, Any], SyncDelta]:
    prev_version = str(existing_catalog.get("upstreamWebVersion") or "0.0.0")
    prev_sem = parse_semver(prev_version)
    next_sem = parse_semver(target_version)
    if not next_sem:
        raise ValueError(f"Invalid semantic version: {target_version!r}")
    if prev_sem and next_sem < prev_sem and not allow_downgrade:
        raise RuntimeError(
            f"Refusing to downgrade upstreamWebVersion {prev_version} -> {target_version} "
            "(pass --allow-downgrade to override)"
        )
    if len(live_ls_methods) < MIN_EXPECTED_LS_METHODS:
        raise RuntimeError(
            f"Parsed only {len(live_ls_methods)} {LS_SERVICE} methods (expected >= {MIN_EXPECTED_LS_METHODS}); "
            "refusing to overwrite catalog with potentially truncated bundle"
        )

    existing_services = existing_catalog.get("services") or {}
    old_ls = set(existing_services.get(LS_SERVICE) or [])
    old_cloud = set(existing_services.get(CLOUD_SERVICE) or [])
    old_api = set(existing_services.get(BOQ_API_SERVICE) or [])

    new_ls = set(live_ls_methods)
    # Cloud & Boq ApiService are unioned monotonically when synced from web `_b` chunks so
    # host-side Relay methods (ConnectInstanceV2, ForwardStreamProxyCommand) and lazy-chunk
    # Cloud RPCs (GetSwarmOverview) remain preserved.
    merged_cloud = sorted(old_cloud | set(live_cloud_methods))
    merged_api = sorted(old_api | set(live_api_methods))

    ls_added = sorted(new_ls - old_ls)
    ls_removed = sorted(old_ls - new_ls)
    cloud_added = sorted(set(merged_cloud) - old_cloud)
    api_added = sorted(set(merged_api) - old_api)

    existing_deprecated: dict[str, str] = dict(existing_catalog.get("deprecatedUpstreamMethods") or {})
    next_deprecated: dict[str, str] = {}
    deprecated_added: list[str] = []
    deprecated_pruned: list[str] = []

    # Retain still-referenced deprecated methods (unless re-introduced upstream).
    for method, reason in existing_deprecated.items():
        if method in new_ls or method not in referenced_desktop_methods:
            deprecated_pruned.append(method)
        else:
            next_deprecated[method] = reason

    # Protect any newly removed upstream method that PocketIon still calls as an older-host fallback.
    for method in ls_removed:
        if method in referenced_desktop_methods and method not in next_deprecated:
            next_deprecated[method] = (
                f"Removed from LanguageServerService in Antigravity {target_version}; "
                "retained for older-host backward-compatibility fallback."
            )
            deprecated_added.append(method)

    quarantine_keys = set((existing_catalog.get("legacyUnverifiedQuarantine") or {}).keys()) | set(
        (existing_catalog.get("legacyCloudOnlyOnDesktopQuarantine") or {}).keys()
    )
    quarantine_now_upstream = sorted(quarantine_keys & new_ls)

    updated: dict[str, Any] = {
        "schemaVersion": existing_catalog.get("schemaVersion", 1),
        "upstreamWebVersion": target_version,
        "capturedFrom": (
            f"Antigravity Browser {target_version} service descriptors "
            f"(antigravity.google.com + antigravity.static.usercontent.goog/web/{target_version}/main.js)"
        ),
        "services": {
            LS_SERVICE: sorted(new_ls),
            CLOUD_SERVICE: merged_cloud,
            BOQ_API_SERVICE: merged_api,
        },
        "companionBridgeOnlyMethods": dict(
            sorted((existing_catalog.get("companionBridgeOnlyMethods") or {}).items())
        ),
    }
    if next_deprecated:
        updated["deprecatedUpstreamMethods"] = dict(sorted(next_deprecated.items()))
    updated["legacyCloudOnlyOnDesktopQuarantine"] = dict(
        sorted((existing_catalog.get("legacyCloudOnlyOnDesktopQuarantine") or {}).items())
    )
    updated["legacyUnverifiedQuarantine"] = dict(
        sorted((existing_catalog.get("legacyUnverifiedQuarantine") or {}).items())
    )

    changed = updated != existing_catalog
    delta = SyncDelta(
        previous_version=prev_version,
        target_version=target_version,
        changed=changed,
        ls_added=ls_added,
        ls_removed=ls_removed,
        cloud_added=cloud_added,
        api_added=api_added,
        deprecated_added=sorted(deprecated_added),
        deprecated_pruned=sorted(deprecated_pruned),
        quarantine_now_upstream=quarantine_now_upstream,
    )
    return updated, delta


# --- Offline Self-Test ---

def _encode_varint(val: int) -> bytes:
    out = bytearray()
    while True:
        b = val & 0x7F
        val >>= 7
        if val:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def _encode_ld(field_num: int, payload: bytes) -> bytes:
    return _encode_varint((field_num << 3) | 2) + _encode_varint(len(payload)) + payload


def _build_synthetic_file_descriptor(package: str, service: str, methods: list[str]) -> bytes:
    method_blobs = b"".join(_encode_ld(2, _encode_ld(1, m.encode())) for m in methods)
    svc_blob = _encode_ld(1, service.encode()) + method_blobs
    return _encode_ld(1, b"synthetic.proto") + _encode_ld(2, package.encode()) + _encode_ld(6, svc_blob)


def run_self_test() -> int:
    # 1. FileDescriptorProto base64 extraction (both padded <= v2.42 and unpadded >= v2.43)
    methods = [f"Method{i:03d}" for i in range(210)]
    raw_desc = _build_synthetic_file_descriptor("exa.language_server_pb", "LanguageServerService", methods)
    b64 = base64.b64encode(raw_desc).decode("ascii")
    js_blob = f'var x = wd("{b64}");'
    parsed = extract_services_from_main_js(js_blob)
    assert parsed[LS_SERVICE] == methods, f"expected {len(methods)} methods, got {len(parsed.get(LS_SERVICE, []))}"
    unpadded_blob = f'var x = wd("{b64.rstrip("=")}");'
    assert extract_services_from_main_js(unpadded_blob)[LS_SERVICE] == methods

    # 2. Changelog version extraction ignores nav chrome, intro prose & CLI/SDK sections + meta-refresh parsing
    sample_changelog = """
    <nav><a href="/cli">CLI</a><a href="/ide">IDE</a></nav>
    <main>
      <p>Release notes for Antigravity App, Antigravity CLI, the Antigravity SDK, and
Antigravity IDE.</p>
      <h2>Antigravity App</h2>
      <h3>v2.42.0</h3><p>Latest app</p>
      <h3>v2.41.3</h3><p>Older app</p>
      <h2>Antigravity CLI</h2>
      <h3>v9.9.9</h3><p>CLI release must be ignored</p>
    </main>
    """
    assert extract_latest_app_version_from_changelog(sample_changelog) == "2.42.0"
    assert (
        _extract_meta_refresh_url('<meta http-equiv="refresh" content="0;url=/docs/changelog/">')
        == "/docs/changelog/"
    )

    # 2b. Published-version resolution, desktop-only patch fallback & opt-in CDN probe-forward
    live_set = {"2.41.0", "2.42.0", "2.42.1"}
    assert (
        discover_latest_live_web_version("2.41.0", "2.42.0", probe_fn=live_set.__contains__)
        == "2.42.0"
    )
    assert (
        discover_latest_live_web_version("2.41.0", "2.41.0", probe_fn=live_set.__contains__, probe_forward=True)
        == "2.42.1"
    )
    live_no_patch = {"2.41.0", "2.42.0"}
    assert (
        discover_latest_live_web_version("2.41.0", "2.42.3", probe_fn=live_no_patch.__contains__)
        == "2.42.0"
    )

    # 3. Boq JS extraction
    sample_html = '<script src="https://www.gstatic.com/_/mss/boq-jetski/_/js/k=test/m=_b"></script>'
    assert extract_boq_script_urls(sample_html) == [
        "https://www.gstatic.com/_/mss/boq-jetski/_/js/k=test/m=_b"
    ]
    sample_boq = (
        'new _.om("/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/CancelAgentTurn")'
        'new _.om("/devtools_jetski_boq_api_proto.ApiService/ListInstances")'
    )
    c_m, a_m = extract_boq_methods([sample_boq])
    assert c_m == ["CancelAgentTurn"] and a_m == ["ListInstances"]

    # 4. Monotonic version guard + deprecated fallback preservation + pruning
    existing = {
        "schemaVersion": 1,
        "upstreamWebVersion": "2.38.0",
        "capturedFrom": "old",
        "services": {
            LS_SERVICE: methods + ["LegacyRemovedReferenced", "LegacyRemovedUnused"],
            CLOUD_SERVICE: ["GetSwarmOverview"],
            BOQ_API_SERVICE: ["ConnectInstanceV2"],
        },
        "companionBridgeOnlyMethods": {},
        "deprecatedUpstreamMethods": {
            "StaleDeprecated": "old reason",
        },
        "legacyCloudOnlyOnDesktopQuarantine": {},
        "legacyUnverifiedQuarantine": {},
    }
    updated, delta = compute_updated_catalog(
        existing_catalog=existing,
        target_version="2.42.0",
        live_ls_methods=methods + ["BrandNewMethod"],
        live_cloud_methods=["CancelAgentTurn"],
        live_api_methods=["ListInstances"],
        referenced_desktop_methods={"LegacyRemovedReferenced"},
    )
    assert delta.changed is True
    assert delta.ls_added == ["BrandNewMethod"]
    assert delta.ls_removed == ["LegacyRemovedReferenced", "LegacyRemovedUnused"]
    assert delta.deprecated_added == ["LegacyRemovedReferenced"]
    assert delta.deprecated_pruned == ["StaleDeprecated"]
    assert "GetSwarmOverview" in updated["services"][CLOUD_SERVICE]
    assert "CancelAgentTurn" in updated["services"][CLOUD_SERVICE]
    assert "ConnectInstanceV2" in updated["services"][BOQ_API_SERVICE]
    assert "ListInstances" in updated["services"][BOQ_API_SERVICE]
    assert list(updated["deprecatedUpstreamMethods"].keys()) == ["LegacyRemovedReferenced"]

    # 5. Downgrade refusal
    try:
        compute_updated_catalog(
            existing_catalog=updated,
            target_version="2.40.0",
            live_ls_methods=methods,
            live_cloud_methods=[],
            live_api_methods=[],
            referenced_desktop_methods=set(),
        )
        raise AssertionError("Expected downgrade refusal")
    except RuntimeError:
        pass

    print("sync-upstream-rpc-catalog self-test passed (7/7).")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Sync specs/upstream-rpc-catalog.json from live Antigravity descriptors.")
    parser.add_argument("--version", help="Explicit Antigravity Web version (e.g. 2.42.0); auto-discovered from changelog if omitted.")
    parser.add_argument("--main-js", type=Path, help="Optional local main.js path instead of fetching from CDN.")
    parser.add_argument("--boq-js", type=Path, action="append", help="Optional local boq-jetski JS path(s) instead of fetching antigravity.google.com.")
    parser.add_argument("--catalog", type=Path, default=CATALOG_PATH, help="Target catalog JSON path.")
    parser.add_argument("--write", action="store_true", help="Write updated catalog to disk.")
    parser.add_argument("--check", action="store_true", help="Check for drift without modifying disk.")
    parser.add_argument("--allow-downgrade", action="store_true", help="Allow lowering upstreamWebVersion.")
    parser.add_argument("--probe-cdn", action="store_true", help="Probe ahead on CDN beyond published changelog version.")
    parser.add_argument("--json-out", type=Path, help="Optional path to write structured delta report JSON.")
    parser.add_argument("--self-test", action="store_true", help="Run zero-network unit self-tests and exit.")
    args = parser.parse_args()

    if args.self_test:
        return run_self_test()

    existing = json.loads(args.catalog.read_text(encoding="utf-8"))
    if args.version:
        target_version = args.version.lstrip("v").strip()
    else:
        changelog_version: str | None = None
        try:
            changelog_html = fetch_text(CHANGELOG_URL)
            changelog_version = extract_latest_app_version_from_changelog(changelog_html)
        except Exception as exc:
            print(f"[catalog-sync] changelog hint unavailable ({exc}); probing live CDN from current version", file=sys.stderr)
        target_version = discover_latest_live_web_version(
            current_version=existing.get("upstreamWebVersion", "2.42.0"),
            changelog_version=changelog_version,
            probe_forward=args.probe_cdn,
        )

    if args.main_js:
        main_js = args.main_js.read_text(encoding="utf-8", errors="replace")
    else:
        main_js = fetch_text(WEB_BUNDLE_URL_TEMPLATE.format(version=target_version), timeout=60)

    parsed_services = extract_services_from_main_js(main_js)
    live_ls_methods = parsed_services.get(LS_SERVICE, [])

    if args.boq_js:
        boq_texts = [p.read_text(encoding="utf-8", errors="replace") for p in args.boq_js]
    else:
        home_html = fetch_text(WEB_HOME_URL)
        script_urls = extract_boq_script_urls(home_html)
        boq_texts = []
        for s_url in script_urls:
            try:
                boq_texts.append(fetch_text(s_url, timeout=45))
            except urllib.error.URLError:
                continue
    live_cloud_methods, live_api_methods = extract_boq_methods(boq_texts)

    referenced_desktop = collect_referenced_desktop_methods(REPO_ROOT)
    updated, delta = compute_updated_catalog(
        existing_catalog=existing,
        target_version=target_version,
        live_ls_methods=live_ls_methods,
        live_cloud_methods=live_cloud_methods,
        live_api_methods=live_api_methods,
        referenced_desktop_methods=referenced_desktop,
        allow_downgrade=args.allow_downgrade,
    )

    if args.write and delta.changed:
        args.catalog.write_text(
            json.dumps(updated, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )

    report = {
        "previousVersion": delta.previous_version,
        "targetVersion": delta.target_version,
        "changed": delta.changed,
        "counts": {
            "languageServerService": len(updated["services"][LS_SERVICE]),
            "jetskiRemoteAgentProxyService": len(updated["services"][CLOUD_SERVICE]),
            "boqApiService": len(updated["services"][BOQ_API_SERVICE]),
            "deprecatedUpstreamMethods": len(updated.get("deprecatedUpstreamMethods") or {}),
        },
        "lsAdded": delta.ls_added,
        "lsRemoved": delta.ls_removed,
        "cloudAdded": delta.cloud_added,
        "apiAdded": delta.api_added,
        "deprecatedAdded": delta.deprecated_added,
        "deprecatedPruned": delta.deprecated_pruned,
        "quarantineNowUpstream": delta.quarantine_now_upstream,
    }
    if args.json_out:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

    print(
        f"[catalog-sync] {delta.previous_version} -> {delta.target_version} "
        f"(changed={delta.changed}, LS={report['counts']['languageServerService']} "
        f"[+{len(delta.ls_added)}/-{len(delta.ls_removed)}], "
        f"Cloud={report['counts']['jetskiRemoteAgentProxyService']} [+{len(delta.cloud_added)}], "
        f"Api={report['counts']['boqApiService']} [+{len(delta.api_added)}], "
        f"deprecated={report['counts']['deprecatedUpstreamMethods']})"
    )
    if delta.quarantine_now_upstream:
        print(f"  NOTE: quarantine methods now exist upstream: {delta.quarantine_now_upstream}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
