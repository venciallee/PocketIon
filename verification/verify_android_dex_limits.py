#!/usr/bin/env python3
"""Release Android DEX method-size gate (`verify_android_dex_limits.py`).

Enforces ART's JIT/AOT compiler instruction ceiling (`10,000` 16-bit code units) and
PocketIon's tighter UI Composable budget (default `8,500` cu) across all `classes*.dex`
files inside an Android `.apk` or `.aab` using pure Python stdlib (<2s runtime).

When an R8 `mapping.txt` is provided via `--mapping`, obfuscated classes and methods are
de-obfuscated and every method under `dev.antigravity.android.ui.*` or
`dev.antigravity.android.core.ui.*` is checked against both `--ui-limit` and `--art-ceiling`.
When `--mapping` is omitted on an R8-minified APK (0 un-obfuscated UI packages present),
the script falls back to detecting Compose `@Composable` methods by their `Composer` parameter
signature so regressions are still caught.

Usage:
  python3 verification/verify_android_dex_limits.py --self-test
  python3 verification/verify_android_dex_limits.py --apk app-release.apk --mapping mapping.txt
  python3 verification/verify_android_dex_limits.py --apk app-release.apk --ui-limit 8500
"""

from __future__ import annotations

import argparse
import json
import re
import struct
import sys
import tempfile
import time
import zipfile
from collections import Counter
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Optional

UI_CLASS_PREFIXES: tuple[str, ...] = (
    "dev.antigravity.android.ui.",
    "dev.antigravity.android.core.ui.",
)

DEFAULT_UI_LIMIT = 8500
DEFAULT_ART_CEILING = 10000
DEFAULT_TOP_COUNT = 15

# Minimum code units for which we inspect per-method mapping entries and protos when mapping is used.
METHOD_DETAIL_MIN_CU = 1500

RESIDUAL_SIG_RE = re.compile(r'"com\.android\.tools\.r8\.residualsignature"\s*,\s*"signature"\s*:\s*"([^"]+)"')


@dataclass(frozen=True)
class DexMethodStat:
    insns_size: int
    dex_name: str
    obf_class: str
    obf_method: str
    proto_idx: int
    dex_signature: str = ""
    orig_class: str = ""
    orig_method: str = ""
    is_ui: bool = False
    is_composable_fallback: bool = False

    @property
    def display_class(self) -> str:
        return self.orig_class or self.obf_class

    @property
    def display_method(self) -> str:
        return self.orig_method or self.obf_method

    @property
    def display_full(self) -> str:
        return f"{self.display_class}.{self.display_method}"


def _read_uleb128(buf: bytes, pos: int) -> tuple[int, int]:
    result = 0
    shift = 0
    while True:
        b = buf[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if (b & 0x80) == 0:
            return result, pos
        shift += 7


def _descriptor_to_dotted(desc: str) -> str:
    if len(desc) >= 2 and desc[0] == "L" and desc[-1] == ";":
        return desc[1:-1].replace("/", ".")
    return desc


class _DexReader:
    """Lightweight lazy DEX reader for class/method/proto metadata and code_item.insns_size."""

    def __init__(self, name: str, data: bytes) -> None:
        if len(data) < 112 or data[:4] != b"dex\n" or data[7:8] != b"\x00":
            raise ValueError(f"{name}: invalid DEX header")
        self.name = name
        self.data = data
        self.str_cnt, self.str_off = struct.unpack_from("<II", data, 56)
        self.typ_cnt, self.typ_off = struct.unpack_from("<II", data, 64)
        self.pro_cnt, self.pro_off = struct.unpack_from("<II", data, 72)
        self.met_cnt, self.met_off = struct.unpack_from("<II", data, 88)
        self.cls_cnt, self.cls_off = struct.unpack_from("<II", data, 96)
        self._str_cache: dict[int, str] = {}
        self._type_cache: dict[int, str] = {}
        self._proto_params_cache: dict[int, tuple[tuple[str, ...], str]] = {}

    def get_string(self, idx: int) -> str:
        cached = self._str_cache.get(idx)
        if cached is not None:
            return cached
        soff = struct.unpack_from("<I", self.data, self.str_off + idx * 4)[0]
        _, pos = _read_uleb128(self.data, soff)
        end = self.data.index(0, pos)
        val = self.data[pos:end].decode("utf-8", "replace")
        self._str_cache[idx] = val
        return val

    def get_type(self, idx: int) -> str:
        cached = self._type_cache.get(idx)
        if cached is not None:
            return cached
        desc_idx = struct.unpack_from("<I", self.data, self.typ_off + idx * 4)[0]
        val = self.get_string(desc_idx)
        self._type_cache[idx] = val
        return val

    def get_proto_parts(self, idx: int) -> tuple[tuple[str, ...], str]:
        cached = self._proto_params_cache.get(idx)
        if cached is not None:
            return cached
        _, ret_idx, params_off = struct.unpack_from("<III", self.data, self.pro_off + idx * 12)
        ret_type = self.get_type(ret_idx)
        if params_off == 0:
            parts: tuple[tuple[str, ...], str] = ((), ret_type)
        else:
            count = struct.unpack_from("<I", self.data, params_off)[0]
            type_idxs = struct.unpack_from(f"<{count}H", self.data, params_off + 4)
            parts = (tuple(self.get_type(t) for t in type_idxs), ret_type)
        self._proto_params_cache[idx] = parts
        return parts

    def get_proto_signature(self, idx: int) -> str:
        params, ret = self.get_proto_parts(idx)
        return f"({''.join(params)}){ret}"

    def detect_composer_candidates(self, counter: Counter[str]) -> None:
        """Count non-framework types appearing in Compose `(..., Composer, I[, I...])V` signatures."""
        data = self.data
        met_off = self.met_off
        for i in range(self.met_cnt):
            _, pidx, _ = struct.unpack_from("<HHI", data, met_off + i * 8)
            params, ret = self.get_proto_parts(pidx)
            if ret != "V" or len(params) < 2 or params[-1] != "I":
                continue
            # Compose functions end with `(..., Composer, Int)` or `(..., Composer, Int, Int)` (defaults).
            cand = params[-2]
            if cand == "I" and len(params) >= 3:
                cand = params[-3]
            if cand.startswith("L") and not cand.startswith(("Ljava/", "Landroid/", "Lkotlin/")):
                counter[cand] += 1

    def iter_methods(self, min_cu: int = 1) -> list[tuple[int, str, str, int]]:
        """Return `(insns_size, dotted_class, method_name, proto_idx)` for methods with code >= min_cu."""
        data = self.data
        cls_off = self.cls_off
        met_off = self.met_off
        results: list[tuple[int, str, str, int]] = []
        for i in range(self.cls_cnt):
            class_data_off = struct.unpack_from("<I", data, cls_off + i * 32 + 24)[0]
            if class_data_off == 0:
                continue
            pos = class_data_off
            static_fields, pos = _read_uleb128(data, pos)
            instance_fields, pos = _read_uleb128(data, pos)
            direct_methods, pos = _read_uleb128(data, pos)
            virtual_methods, pos = _read_uleb128(data, pos)
            for _ in range(static_fields + instance_fields):
                _, pos = _read_uleb128(data, pos)
                _, pos = _read_uleb128(data, pos)
            for count in (direct_methods, virtual_methods):
                method_idx = 0
                for _ in range(count):
                    diff, pos = _read_uleb128(data, pos)
                    method_idx += diff
                    _, pos = _read_uleb128(data, pos)  # access_flags
                    code_off, pos = _read_uleb128(data, pos)
                    if code_off == 0:
                        continue
                    insns_size = struct.unpack_from("<I", data, code_off + 12)[0]
                    if insns_size < min_cu:
                        continue
                    cidx, pidx, nidx = struct.unpack_from("<HHI", data, met_off + method_idx * 8)
                    results.append(
                        (
                            insns_size,
                            _descriptor_to_dotted(self.get_type(cidx)),
                            self.get_string(nidx),
                            pidx,
                        )
                    )
        return results


def _extract_method_name_from_mapping_lhs(lhs: str) -> tuple[str, bool]:
    """Parse ProGuard/R8 method mapping LHS into `(method_name, is_qualified_foreign)`.

    Examples:
      `32:586:void AgentsHomeScreen(Foo,Bar):323:323` -> `("AgentsHomeScreen", False)`
      `30:31:long androidx.compose.ui.graphics.Color.access$getBlack$cp():113:113`
        -> `("androidx.compose.ui.graphics.Color.access$getBlack$cp", True)`
    """
    paren_idx = lhs.find("(")
    if paren_idx < 0:
        return "", True
    head = lhs[:paren_idx].strip()
    space_idx = head.rfind(" ")
    if space_idx < 0:
        return "", True
    token = head[space_idx + 1 :].strip()
    if not token:
        return "", True
    return token, ("." in token)


def parse_r8_mapping(
    mapping_path: Path,
    *,
    method_capture_classes: set[str],
    ui_prefixes: tuple[str, ...] = UI_CLASS_PREFIXES,
) -> tuple[dict[str, str], dict[tuple[str, str, str], str], dict[tuple[str, str], str]]:
    """Fast single-pass binary scan of an R8/ProGuard `mapping.txt`.

    Returns:
      - `class_map`: `{obf_class: orig_class}` for all UI classes and `method_capture_classes`.
      - `method_by_sig`: `{(obf_class, obf_method, residual_sig): orig_method_name}`
      - `method_by_name`: `{(obf_class, obf_method): orig_method_name}`
    """
    class_map: dict[str, str] = {}
    method_by_sig: dict[tuple[str, str, str], str] = {}
    method_by_name: dict[tuple[str, str], str] = {}
    # Track whether the current `method_by_name` entry came from a non-inlined local method.
    method_is_local: dict[tuple[str, str], bool] = {}

    ui_prefix_bytes = tuple(p.encode("utf-8") for p in ui_prefixes)
    capture_class_bytes = {c.encode("utf-8") for c in method_capture_classes}

    cur_obf_class: Optional[str] = None
    cur_orig_simple: str = ""
    cur_capture_methods = False
    last_member_obf: Optional[str] = None
    last_member_orig: Optional[str] = None

    with mapping_path.open("rb") as fh:
        for raw_line in fh:
            if not raw_line:
                continue
            b0 = raw_line[0]
            if b0 == 35:  # '#' top-level metadata comment (e.g. sourceFile)
                continue
            if b0 != 32:  # Class header: `orig.Class -> obf.Class:`
                cur_obf_class = None
                cur_orig_simple = ""
                cur_capture_methods = False
                last_member_obf = None
                last_member_orig = None
                arrow_idx = raw_line.find(b" -> ")
                if arrow_idx < 0:
                    continue
                obf_b = raw_line[arrow_idx + 4 :].rstrip(b"\r\n:")
                orig_b = raw_line[:arrow_idx]
                is_ui = orig_b.startswith(ui_prefix_bytes)
                is_interesting = obf_b in capture_class_bytes
                if is_ui or is_interesting:
                    obf_s = obf_b.decode("utf-8", "replace")
                    orig_s = orig_b.decode("utf-8", "replace")
                    class_map[obf_s] = orig_s
                    if is_interesting:
                        cur_obf_class = obf_s
                        cur_orig_simple = orig_s.rsplit(".", 1)[-1]
                        cur_capture_methods = True
                continue

            if not cur_capture_methods or cur_obf_class is None:
                continue

            stripped = raw_line.lstrip(b" ")
            if not stripped:
                continue
            if stripped[0] == 35:  # Indented R8 JSON metadata comment
                if (
                    last_member_obf is not None
                    and last_member_orig is not None
                    and b"residualsignature" in stripped
                ):
                    m = RESIDUAL_SIG_RE.search(stripped.decode("utf-8", "replace"))
                    if m:
                        sig = m.group(1)
                        if sig.startswith("("):
                            method_by_sig.setdefault(
                                (cur_obf_class, last_member_obf, sig),
                                last_member_orig,
                            )
                continue

            # Only parse method entries (must contain `(` and ` -> `).
            if b"(" not in stripped:
                last_member_obf = None
                last_member_orig = None
                continue
            arrow_idx = stripped.rfind(b" -> ")
            if arrow_idx < 0:
                continue
            obf_m = stripped[arrow_idx + 4 :].rstrip(b"\r\n").decode("utf-8", "replace")
            lhs = stripped[:arrow_idx].decode("utf-8", "replace")
            orig_m, is_foreign = _extract_method_name_from_mapping_lhs(lhs)
            if not orig_m:
                continue
            # R8 synthetic overload frames sometimes prefix `<obfPkg>.<SimpleClass>.<method>`
            # (e.g. `z4.AgentsHomeScreenKt.AgentsHomeScreen`); strip redundant same-class prefix.
            if is_foreign and cur_orig_simple:
                same_cls_marker = f".{cur_orig_simple}."
                marker_idx = orig_m.find(same_cls_marker)
                if marker_idx >= 0:
                    orig_m = orig_m[marker_idx + len(same_cls_marker) :]
                    is_foreign = "." in orig_m

            key = (cur_obf_class, obf_m)
            last_member_obf = obf_m
            last_member_orig = orig_m
            prev_local = method_is_local.get(key)
            if prev_local is None:
                method_by_name[key] = orig_m
                method_is_local[key] = not is_foreign
            elif not is_foreign and not prev_local:
                # Prefer a direct method name in this class over an inlined callee frame.
                method_by_name[key] = orig_m
                method_is_local[key] = True

    return class_map, method_by_sig, method_by_name


def _load_dex_readers(archive_path: Path) -> list[_DexReader]:
    if not archive_path.is_file():
        raise FileNotFoundError(f"APK/AAB/DEX not found: {archive_path}")

    if archive_path.suffix.lower() == ".dex":
        return [_DexReader(archive_path.name, archive_path.read_bytes())]

    readers: list[_DexReader] = []
    with zipfile.ZipFile(archive_path, "r") as zf:
        dex_names = sorted(
            name
            for name in zf.namelist()
            if name.endswith(".dex")
            and (
                name.startswith("classes")
                or "/dex/classes" in name
            )
        )
        for name in dex_names:
            readers.append(_DexReader(name, zf.read(name)))
    if not readers:
        raise ValueError(f"No classes*.dex entries found inside {archive_path}")
    return readers


def analyze_apk(
    apk_path: Path,
    *,
    mapping_path: Optional[Path] = None,
    ui_limit: int = DEFAULT_UI_LIMIT,
    art_ceiling: int = DEFAULT_ART_CEILING,
    top_count: int = DEFAULT_TOP_COUNT,
) -> dict:
    t0 = time.monotonic()
    readers = _load_dex_readers(apk_path)

    raw_methods: list[tuple[int, str, str, int, _DexReader]] = []
    for reader in readers:
        for insns, cls_name, meth_name, pidx in reader.iter_methods(min_cu=1):
            raw_methods.append((insns, cls_name, meth_name, pidx, reader))

    raw_methods.sort(key=lambda row: row[0], reverse=True)

    # Identify classes worth resolving method names for (top methods + any large method).
    interesting_classes: set[str] = set()
    for idx, (insns, cls_name, _, _, _) in enumerate(raw_methods):
        if idx < max(top_count * 2, 40) or insns >= METHOD_DETAIL_MIN_CU:
            interesting_classes.add(cls_name)
        else:
            break

    class_map: dict[str, str] = {}
    method_by_sig: dict[tuple[str, str, str], str] = {}
    method_by_name: dict[tuple[str, str], str] = {}
    if mapping_path is not None:
        if not mapping_path.is_file():
            raise FileNotFoundError(f"Mapping file not found: {mapping_path}")
        class_map, method_by_sig, method_by_name = parse_r8_mapping(
            mapping_path,
            method_capture_classes=interesting_classes,
        )

    all_stats: list[DexMethodStat] = []
    ui_stats: list[DexMethodStat] = []

    for idx, (insns, obf_class, obf_method, pidx, reader) in enumerate(raw_methods):
        orig_class = class_map.get(obf_class, obf_class)
        is_ui = orig_class.startswith(UI_CLASS_PREFIXES)
        need_detail = is_ui or idx < max(top_count, 30) or insns >= METHOD_DETAIL_MIN_CU
        dex_sig = ""
        orig_method = ""
        if need_detail and mapping_path is not None:
            dex_sig = reader.get_proto_signature(pidx)
            orig_method = (
                method_by_sig.get((obf_class, obf_method, dex_sig))
                or method_by_name.get((obf_class, obf_method))
                or obf_method
            )
        stat = DexMethodStat(
            insns_size=insns,
            dex_name=reader.name,
            obf_class=obf_class,
            obf_method=obf_method,
            proto_idx=pidx,
            dex_signature=dex_sig,
            orig_class=orig_class,
            orig_method=orig_method or obf_method,
            is_ui=is_ui,
        )
        all_stats.append(stat)
        if is_ui:
            ui_stats.append(stat)

    used_compose_fallback = False
    detected_composer_type: Optional[str] = None
    if mapping_path is None:
        # When `--mapping` is omitted on an R8-obfuscated APK, Manifest-kept classes (like
        # BroadcastReceivers/Services) may still keep `dev.antigravity.android.ui.*` names while
        # all Compose screens are minified. Detect an obfuscated `Composer` parameter type and
        # include all Composables taking it so regressions are caught even without mapping.txt.
        composer_counts: Counter[str] = Counter()
        for reader in readers:
            reader.detect_composer_candidates(composer_counts)
        if composer_counts:
            top_type, top_hits = composer_counts.most_common(1)[0]
            is_obfuscated_composer = (
                top_type != "Landroidx/compose/runtime/Composer;"
                and top_hits >= 5
            )
            if is_obfuscated_composer or (not ui_stats and top_type == "Landroidx/compose/runtime/Composer;"):
                detected_composer_type = top_type
                used_compose_fallback = True
                scan_floor = min(ui_limit, art_ceiling, 4000)
                updated_all: list[DexMethodStat] = []
                ui_stats = []
                for idx, (stat, (_, _, _, pidx, reader)) in enumerate(zip(all_stats, raw_methods)):
                    is_comp = False
                    if not stat.is_ui and (stat.insns_size >= scan_floor or idx < max(top_count, 30)):
                        params, _ = reader.get_proto_parts(pidx)
                        is_comp = detected_composer_type in params
                    if is_comp:
                        stat = DexMethodStat(
                            insns_size=stat.insns_size,
                            dex_name=stat.dex_name,
                            obf_class=stat.obf_class,
                            obf_method=stat.obf_method,
                            proto_idx=stat.proto_idx,
                            dex_signature=reader.get_proto_signature(pidx),
                            orig_class=stat.orig_class,
                            orig_method=stat.orig_method,
                            is_ui=True,
                            is_composable_fallback=True,
                        )
                    updated_all.append(stat)
                    if stat.is_ui:
                        ui_stats.append(stat)
                all_stats = updated_all

    art_violations = [s for s in ui_stats if s.insns_size >= art_ceiling]
    limit_violations = [s for s in ui_stats if s.insns_size > ui_limit]
    max_ui = ui_stats[0] if ui_stats else None
    duration_ms = int((time.monotonic() - t0) * 1000)

    return {
        "ok": len(art_violations) == 0 and len(limit_violations) == 0,
        "apk": str(apk_path),
        "mapping": str(mapping_path) if mapping_path else None,
        "dex_files": len(readers),
        "total_methods": len(all_stats),
        "ui_methods_checked": len(ui_stats),
        "ui_limit": ui_limit,
        "art_ceiling": art_ceiling,
        "used_compose_fallback": used_compose_fallback,
        "detected_composer_type": detected_composer_type,
        "duration_ms": duration_ms,
        "max_ui_method": asdict(max_ui) if max_ui else None,
        "art_ceiling_violations": [asdict(s) for s in art_violations],
        "ui_limit_violations": [asdict(s) for s in limit_violations],
        "top_methods": [asdict(s) for s in all_stats[:top_count]],
        "top_ui_methods": [asdict(s) for s in ui_stats[:top_count]],
    }


def _encode_uleb128(value: int) -> bytes:
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value != 0:
            byte |= 0x80
        out.append(byte)
        if value == 0:
            break
    return bytes(out)


def _build_synthetic_dex(
    methods: list[tuple[str, str, tuple[str, ...], str, int]],
) -> bytes:
    """Build a minimal valid DEX 035 binary containing the specified `(class_desc, method, params, ret, insns_size)`."""
    # Collect unique strings, types, protos, methods, classes.
    strings_set: set[str] = set()
    types_set: set[str] = set()
    protos_set: set[tuple[str, tuple[str, ...]]] = set()
    classes_map: dict[str, list[tuple[str, tuple[str, ...], str, int]]] = {}

    def _shorty_char(desc: str) -> str:
        return "L" if desc.startswith(("L", "[")) else desc[0]

    for cls_desc, mname, params, ret, insns in methods:
        types_set.add(cls_desc)
        types_set.add(ret)
        for p in params:
            types_set.add(p)
        shorty = _shorty_char(ret) + "".join(_shorty_char(p) for p in params)
        strings_set.add(shorty)
        strings_set.add(mname)
        protos_set.add((ret, params))
        classes_map.setdefault(cls_desc, []).append((mname, params, ret, insns))

    for t in types_set:
        strings_set.add(t)

    strings = sorted(strings_set)
    str_idx = {s: i for i, s in enumerate(strings)}
    types = sorted(types_set)
    typ_idx = {t: i for i, t in enumerate(types)}
    protos = sorted(protos_set, key=lambda pr: (typ_idx[pr[0]], [typ_idx[p] for p in pr[1]]))
    pro_idx = {pr: i for i, pr in enumerate(protos)}

    method_entries: list[tuple[int, int, int]] = []
    method_lookup: dict[tuple[str, str, tuple[str, ...], str], int] = {}
    for cls_desc, mname, params, ret, _ in methods:
        key = (cls_desc, mname, params, ret)
        if key not in method_lookup:
            entry = (typ_idx[cls_desc], pro_idx[(ret, params)], str_idx[mname])
            method_lookup[key] = len(method_entries)
            method_entries.append(entry)
    # Sort method_ids per DEX spec: (class_idx, name_idx, proto_idx).
    sorted_methods = sorted(
        method_lookup.items(),
        key=lambda kv: (typ_idx[kv[0][0]], str_idx[kv[0][1]], pro_idx[(kv[0][3], kv[0][2])]),
    )
    method_entries = []
    method_lookup = {}
    for idx, (key, _) in enumerate(sorted_methods):
        cls_desc, mname, params, ret = key
        method_lookup[key] = idx
        method_entries.append((typ_idx[cls_desc], pro_idx[(ret, params)], str_idx[mname]))

    # Section layout after 112-byte header.
    header_size = 112
    str_ids_off = header_size
    typ_ids_off = str_ids_off + len(strings) * 4
    pro_ids_off = typ_ids_off + len(types) * 4
    met_ids_off = pro_ids_off + len(protos) * 12
    cls_defs_off = met_ids_off + len(method_entries) * 8
    data_start = cls_defs_off + len(classes_map) * 32

    data_buf = bytearray()

    def _align4() -> None:
        while (data_start + len(data_buf)) % 4 != 0:
            data_buf.append(0)

    # String data items
    str_data_offs: list[int] = []
    for s in strings:
        str_data_offs.append(data_start + len(data_buf))
        encoded = s.encode("utf-8")
        data_buf.extend(_encode_uleb128(len(s)))
        data_buf.extend(encoded)
        data_buf.append(0)

    # Type lists for protos
    proto_param_offs: list[int] = []
    for ret, params in protos:
        if not params:
            proto_param_offs.append(0)
        else:
            _align4()
            proto_param_offs.append(data_start + len(data_buf))
            data_buf.extend(struct.pack("<I", len(params)))
            for p in params:
                data_buf.extend(struct.pack("<H", typ_idx[p]))

    # Code items + class_data_items
    class_defs_bytes = bytearray()
    for cls_desc in sorted(classes_map.keys(), key=lambda c: typ_idx[c]):
        cls_methods = sorted(
            classes_map[cls_desc],
            key=lambda m: method_lookup[(cls_desc, m[0], m[1], m[2])],
        )
        code_offs: list[tuple[int, int]] = []
        for mname, params, ret, insns in cls_methods:
            _align4()
            coff = data_start + len(data_buf)
            # code_item header: registers(H), ins(H), outs(H), tries(H), debug_info_off(I), insns_size(I)
            data_buf.extend(struct.pack("<HHHHII", 2, 1, 0, 0, 0, insns))
            # Store 2 bytes per instruction slot? No, parser only reads header.insns_size; pad 4 bytes.
            data_buf.extend(b"\x00\x00\x00\x00")
            code_offs.append((method_lookup[(cls_desc, mname, params, ret)], coff))

        cd_off = data_start + len(data_buf)
        data_buf.extend(_encode_uleb128(0))  # static_fields
        data_buf.extend(_encode_uleb128(0))  # instance_fields
        data_buf.extend(_encode_uleb128(len(code_offs)))  # direct_methods
        data_buf.extend(_encode_uleb128(0))  # virtual_methods
        prev_midx = 0
        for midx, coff in code_offs:
            data_buf.extend(_encode_uleb128(midx - prev_midx))
            prev_midx = midx
            data_buf.extend(_encode_uleb128(0x0009))  # PUBLIC | STATIC
            data_buf.extend(_encode_uleb128(coff))

        class_defs_bytes.extend(
            struct.pack(
                "<IIIIIIII",
                typ_idx[cls_desc],
                0x0001,
                0xFFFFFFFF,
                0,
                0xFFFFFFFF,
                0,
                cd_off,
                0,
            )
        )

    out = bytearray(112)
    out[0:8] = b"dex\n035\x00"
    file_size = data_start + len(data_buf)
    struct.pack_into("<I", out, 32, file_size)
    struct.pack_into("<I", out, 36, 112)
    struct.pack_into("<I", out, 40, 0x12345678)
    struct.pack_into("<II", out, 56, len(strings), str_ids_off)
    struct.pack_into("<II", out, 64, len(types), typ_ids_off)
    struct.pack_into("<II", out, 72, len(protos), pro_ids_off)
    struct.pack_into("<II", out, 88, len(method_entries), met_ids_off)
    struct.pack_into("<II", out, 96, len(classes_map), cls_defs_off)
    struct.pack_into("<II", out, 104, len(data_buf), data_start)

    for off in str_data_offs:
        out.extend(struct.pack("<I", off))
    for t in types:
        out.extend(struct.pack("<I", str_idx[t]))
    for (ret, params), poff in zip(protos, proto_param_offs):
        shorty = _shorty_char(ret) + "".join(_shorty_char(p) for p in params)
        out.extend(struct.pack("<III", str_idx[shorty], typ_idx[ret], poff))
    for cidx, pidx, nidx in method_entries:
        out.extend(struct.pack("<HHI", cidx, pidx, nidx))
    out.extend(class_defs_bytes)
    out.extend(data_buf)
    return bytes(out)


def _write_test_apk(path: Path, dex_bytes: bytes) -> None:
    with zipfile.ZipFile(path, "w") as zf:
        zf.writestr("classes.dex", dex_bytes)


def run_self_test() -> int:
    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)

        # 1. Un-obfuscated clean APK: UI method 8295 <= 8500, huge non-UI RPC method 25000 allowed.
        clean_apk = tmp_dir / "clean.apk"
        _write_test_apk(
            clean_apk,
            _build_synthetic_dex(
                [
                    ("Ldev/antigravity/android/ui/home/AgentsHomeScreenKt;", "AgentsHomeScreen", ("I",), "V", 8295),
                    ("Ldev/antigravity/shared/protocol/AntigravityKmpRpcClient;", "decodeHuge", ("I",), "V", 25000),
                ]
            ),
        )
        res_clean = analyze_apk(clean_apk, ui_limit=8500)
        assert res_clean["ok"] is True, res_clean
        assert res_clean["max_ui_method"]["insns_size"] == 8295, res_clean
        assert len(res_clean["art_ceiling_violations"]) == 0, res_clean

        # 2. Un-obfuscated APK exceeding UI limit (8600 > 8500) must FAIL.
        warn_apk = tmp_dir / "over-limit.apk"
        _write_test_apk(
            warn_apk,
            _build_synthetic_dex(
                [
                    ("Ldev/antigravity/android/core/ui/components/SheetKt;", "BigSheet", ("I",), "V", 8600),
                ]
            ),
        )
        res_limit = analyze_apk(warn_apk, ui_limit=8500)
        assert res_limit["ok"] is False, res_limit
        assert len(res_limit["ui_limit_violations"]) == 1, res_limit
        assert len(res_limit["art_ceiling_violations"]) == 0, res_limit

        # 3. R8-obfuscated APK + mapping.txt with comments, inlined frames & residualsignature overloads.
        obf_pass_apk = tmp_dir / "obf-pass.apk"
        _write_test_apk(
            obf_pass_apk,
            _build_synthetic_dex(
                [
                    ("Lz4/p1;", "a", ("LF0/p;", "I"), "V", 8295),
                    ("Lz4/p1;", "a", ("I",), "V", 400),
                    ("LM4/V9;", "e2", ("I",), "V", 108678),
                ]
            ),
        )
        mapping_file = tmp_dir / "mapping.txt"
        mapping_file.write_text(
            "\n".join(
                [
                    "# compiler: R8",
                    "dev.antigravity.android.ui.home.AgentsHomeScreenKt -> z4.p1:",
                    '# {"id":"sourceFile","fileName":"AgentsHomeScreen.kt"}',
                    "    1:5:void androidx.compose.ui.Color.helper():10:10 -> a",
                    "    10:90:void AgentsHomeScreen(androidx.compose.runtime.Composer,int):323:323 -> a",
                    '      # {"id":"com.android.tools.r8.residualsignature","signature":"(LF0/p;I)V"}',
                    "    91:99:void SmallHelper(int):12:12 -> a",
                    '      # {"id":"com.android.tools.r8.residualsignature","signature":"(I)V"}',
                    "dev.antigravity.shared.protocol.AntigravityKmpRpcClient -> M4.V9:",
                    "    1:100:void bigRpc(int):1:100 -> e2",
                ]
            )
            + "\n",
            encoding="utf-8",
        )
        res_obf_pass = analyze_apk(obf_pass_apk, mapping_path=mapping_file, ui_limit=8500)
        assert res_obf_pass["ok"] is True, res_obf_pass
        assert res_obf_pass["max_ui_method"]["orig_class"] == "dev.antigravity.android.ui.home.AgentsHomeScreenKt"
        assert res_obf_pass["max_ui_method"]["orig_method"] == "AgentsHomeScreen"
        assert res_obf_pass["max_ui_method"]["insns_size"] == 8295

        # 4. R8-obfuscated APK exceeding ART 10,000 ceiling (19,008 & 17,608) with mapping -> FAIL.
        obf_fail_apk = tmp_dir / "obf-fail.apk"
        _write_test_apk(
            obf_fail_apk,
            _build_synthetic_dex(
                [
                    ("Lv4/W;", "a", ("LF0/p;", "I"), "V", 19008),
                    ("Lx4/W2;", "e", ("LF0/p;", "I"), "V", 17608),
                    ("Lz4/p1;", "b", ("LF0/p;", "I"), "V", 120),
                    ("Lz4/p1;", "c", ("LF0/p;", "I"), "V", 120),
                    ("Lz4/p1;", "d", ("LF0/p;", "I"), "V", 120),
                    ("LM4/U9;", "e2", ("I",), "V", 109066),
                ]
            ),
        )
        fail_mapping = tmp_dir / "fail-mapping.txt"
        fail_mapping.write_text(
            "\n".join(
                [
                    "dev.antigravity.android.ui.AntigravityAppRootKt -> v4.W:",
                    "    1:10:void AntigravityAppRoot(androidx.compose.runtime.Composer,int):10:10 -> a",
                    "dev.antigravity.android.ui.chat.CascadeChatScreenKt -> x4.W2:",
                    "    1:10:void CascadeChatScreen(androidx.compose.runtime.Composer,int):20:20 -> e",
                ]
            )
            + "\n",
            encoding="utf-8",
        )
        res_obf_fail = analyze_apk(obf_fail_apk, mapping_path=fail_mapping, ui_limit=8500)
        assert res_obf_fail["ok"] is False, res_obf_fail
        assert len(res_obf_fail["art_ceiling_violations"]) == 2, res_obf_fail

        # 5. Same obfuscated APK WITHOUT mapping: Compose signature heuristic still catches 19,008 & 17,608!
        res_no_map_fail = analyze_apk(obf_fail_apk, mapping_path=None, ui_limit=8500)
        assert res_no_map_fail["used_compose_fallback"] is True, res_no_map_fail
        assert res_no_map_fail["ok"] is False, res_no_map_fail
        assert [v["insns_size"] for v in res_no_map_fail["art_ceiling_violations"]] == [19008, 17608], res_no_map_fail

    print("[PASS] verify_android_dex_limits.py self-test (5 scenarios passed)")
    return 0


def _print_report(report: dict) -> None:
    print(
        f"[DEX] {Path(report['apk']).name}: {report['dex_files']} dex file(s), "
        f"{report['total_methods']} methods, {report['ui_methods_checked']} UI methods checked "
        f"(limit={report['ui_limit']} cu, ART ceiling={report['art_ceiling']} cu) in {report['duration_ms']}ms"
    )
    if report["used_compose_fallback"]:
        print(
            f"[DEX] Note: --mapping not supplied on obfuscated APK; using Compose signature fallback "
            f"(Composer={report['detected_composer_type']})."
        )

    print(f"Top {len(report['top_methods'])} largest DEX methods:")
    for idx, m in enumerate(report["top_methods"], start=1):
        tag = "[UI] " if m["is_ui"] else "     "
        orig_full = f"{m['orig_class']}.{m['orig_method']}"
        obf_full = f"{m['obf_class']}.{m['obf_method']}"
        label = f"{orig_full} ({obf_full})" if orig_full != obf_full else orig_full
        print(f"  {idx:>2}. {m['insns_size']:>7,} cu  {tag}{label}")

    if report["top_ui_methods"]:
        print(f"Top {min(len(report['top_ui_methods']), 10)} largest UI methods:")
        for idx, m in enumerate(report["top_ui_methods"][:10], start=1):
            orig_full = f"{m['orig_class']}.{m['orig_method']}"
            obf_full = f"{m['obf_class']}.{m['obf_method']}"
            label = f"{orig_full} ({obf_full})" if orig_full != obf_full else orig_full
            flag = ""
            if m["insns_size"] >= report["art_ceiling"]:
                flag = "  <-- EXCEEDS ART 10,000 CEILING"
            elif m["insns_size"] > report["ui_limit"]:
                flag = f"  <-- EXCEEDS UI LIMIT ({report['ui_limit']})"
            print(f"  {idx:>2}. {m['insns_size']:>7,} cu  {label}{flag}")

    if report["ok"]:
        max_ui = report["max_ui_method"]
        max_desc = (
            f"{max_ui['orig_class']}.{max_ui['orig_method']} ({max_ui['insns_size']:,} cu <= {report['ui_limit']:,})"
            if max_ui
            else "none"
        )
        print(f"[PASS] Release Android DEX UI method limits clean (max UI: {max_desc}, 0 methods >= {report['art_ceiling']:,} cu).")
    else:
        print(
            f"[FAIL] Release Android DEX UI method limits violated: "
            f"{len(report['art_ceiling_violations'])} method(s) >= {report['art_ceiling']:,} cu, "
            f"{len(report['ui_limit_violations'])} method(s) > {report['ui_limit']:,} cu.",
            file=sys.stderr,
        )


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Verify Release Android DEX UI method sizes stay below ART compiler limits."
    )
    parser.add_argument("--self-test", action="store_true", help="Run built-in synthetic DEX & mapping self-tests.")
    parser.add_argument("--apk", type=Path, help="Path to Android .apk, .aab, or .dex file.")
    parser.add_argument("--mapping", type=Path, default=None, help="Optional R8 mapping.txt for de-obfuscation.")
    parser.add_argument(
        "--ui-limit",
        type=int,
        default=DEFAULT_UI_LIMIT,
        help=f"Maximum allowed code units for Android UI methods (default: {DEFAULT_UI_LIMIT}).",
    )
    parser.add_argument(
        "--art-ceiling",
        type=int,
        default=DEFAULT_ART_CEILING,
        help=f"Hard ART compiler instruction limit ceiling (default: {DEFAULT_ART_CEILING}).",
    )
    parser.add_argument(
        "--top",
        type=int,
        default=DEFAULT_TOP_COUNT,
        help=f"Number of top methods to print (default: {DEFAULT_TOP_COUNT}).",
    )
    parser.add_argument("--json", action="store_true", help="Emit JSON output.")
    args = parser.parse_args(argv)

    if args.self_test:
        return run_self_test()

    if args.apk is None:
        parser.error("--apk is required unless --self-test is passed.")

    report = analyze_apk(
        args.apk,
        mapping_path=args.mapping,
        ui_limit=args.ui_limit,
        art_ceiling=args.art_ceiling,
        top_count=args.top,
    )
    if args.json:
        print(json.dumps(report, indent=2))
    else:
        _print_report(report)
    return 0 if report["ok"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
