#!/usr/bin/env python3
"""Rule scanners, file discovery, baseline I/O, and ratchet evaluation for relay sync guards."""

from __future__ import annotations

import json
import re
from collections import defaultdict
from dataclasses import asdict, dataclass
from pathlib import Path

from relay_sync_guards_lexer import (
    brackets_balanced,
    extract_balanced,
    strip_comments,
    strip_line_comments_only,
)

RULE_R1 = "r1-global-push-health-flag"
RULE_R2A = "r2a-liveness-voter-parity"
RULE_R2B = "r2b-liveness-voter-callers"
RULE_R3 = "r3-platform-sync-decisions"

RATCHET_RULES = (RULE_R1, RULE_R2B, RULE_R3)

R1_MESSAGE = (
    "Ask for the push health of one host: `hasHealthySummaryStreamForTarget(hostId)` "
    "with a non-blank host id. The global flag only describes the selected host. "
    "If this read is keyed by host, rename the accessor or update the baseline and say why in the commit."
)
R2_MESSAGE = (
    "A transient failure may count against a host only for a liveness voter. "
    "Do not add a new caller; add the method to the voter allow-list if it exists to prove liveness."
)
R2A_PLAIN_LITERAL_MESSAGE = (
    "Voter set must stay a plain literal so both platforms can be compared."
)
R3_MESSAGE = (
    "Step-sync decisions (delta merge, stream deferral, sync retries) belong to `shared/`. "
    "Platform code calls open/close and renders state."
)

DEFAULT_R3_IDENTIFIERS = [
    "kmpDeltaOffsetIgnoredHosts",
    "shouldDeferIdleLargeRelayLiveStream",
    "tryFetchKmpIncrementalBinaryDelta",
]

SCAN_ROOTS: tuple[tuple[str, str, set[str]], ...] = (
    ("shared", "shared", {".kt"}),
    ("apps/ios", "ios", {".swift"}),
    ("apps/android", "android", {".kt", ".java"}),
)

ALWAYS_EXCLUDED_DIRS = {".build", "DerivedData", "Pods", "generated", "Generated"}
VALID_IDENT_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")

# --- R1 Kotlin/Java patterns ---
_KT_R1_ALT = "isStreamHealthy|isUsingShortPollingFallback|isSummaryStreamHealthy"
KT_R1_TOKEN_RE = re.compile(rf"\b(?:{_KT_R1_ALT})\b")
KT_R1_DECL_RE = re.compile(rf"\b(?:val|var|fun)\s+({_KT_R1_ALT})\b")
KT_R1_PARAM_DECL_RE = re.compile(
    rf"[(,]\s*(?:(?:@\w+(?:\([^)]*\))?|override|open|final|private|public|internal|protected|val|var|noinline|crossinline|vararg)\s+)*({_KT_R1_ALT})\s*:(?!:)"
)
KT_R1_WRITER_RE = re.compile(rf"\b({_KT_R1_ALT})\b(?=\s*=(?!=))")

# --- R1 Swift patterns ---
_SWIFT_R1_ALT = "isSummaryStreamHealthy|isUsingShortPollingFallback|isSwiftSummaryStreamInShortPollingFallback"
SWIFT_R1_TOKEN_RE = re.compile(rf"\b(?:{_SWIFT_R1_ALT})\b")
SWIFT_R1_STREAM_HEALTHY_MEMBER_RE = re.compile(r"\.\s*(isStreamHealthy)\b")
SWIFT_R1_DECL_RE = re.compile(
    rf"(?:^|[\s;{{])(?:var|let|func)\s+(isStreamHealthy|{_SWIFT_R1_ALT})\b"
)
SWIFT_R1_PARAM_DECL_RE = re.compile(
    rf"[(,]\s*(?:(?:_|[A-Za-z_][A-Za-z0-9_]*)\s+)?(isStreamHealthy|{_SWIFT_R1_ALT})\s*:(?!:)"
)
SWIFT_R1_WRITER_RE = re.compile(rf"\b(isStreamHealthy|{_SWIFT_R1_ALT})\b(?=\s*=(?!=))")

# --- R2 patterns ---
KT_VOTER_DECL_RE = re.compile(r"\b(?:val|var)\s+HOST_HEALTH_VOTER_PROXY_METHODS\b")
SWIFT_VOTER_DECL_RE = re.compile(r"\b(?:let|var)\s+hostHealthVoterProxyMethods\b")
KT_SET_CTOR_RE = re.compile(
    r"^\s*(?:setOf|hashSetOf|linkedSetOf|mutableSetOf|emptySet)(?:<[^>\n]*>)?\s*\("
)
SWIFT_SET_CTOR_RE = re.compile(r"^\s*Set(?:<[^>\n]*>)?\s*\(")
QUOTED_LITERAL_RE = re.compile(r'"([^"\\]*(?:\\.[^"\\]*)*)"')
CONTINUATION_OP_RE = re.compile(r"^(?:\.|\?\.|\+|-(?!>)|!!|(?:plus|minus|union|subtracting|filter)\b)")

MARK_DEAD_CALL_RE = re.compile(r"\bmarkRelayInstanceDead\s*\(")
KT_FUN_PREFIX_RE = re.compile(r"\bfun\s+$")
SWIFT_FUNC_PREFIX_RE = re.compile(r"\bfunc\s+$")
JAVA_METHOD_DECL_PREFIX_RE = re.compile(
    r"\b(?:public|private|protected|static|final|synchronized|void|boolean|int|String)\s+$"
)
KT_NAMED_UNREG_RE = re.compile(r"^reasonIsUnregistered\s*=\s*(.+)$", re.DOTALL)
SWIFT_NAMED_UNREG_RE = re.compile(r"^reasonIsUnregistered\s*:\s*(.+)$", re.DOTALL)
KT_ANY_NAMED_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*\s*=(?!=)")
SWIFT_ANY_NAMED_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*\s*:(?!:)")


class BaselineError(ValueError):
    """Raised when the baseline file is missing, unreadable, or fails schema validation."""


@dataclass(frozen=True)
class SourceFile:
    path: Path
    rel: str
    lang: str   # "kt" | "java" | "swift"
    scope: str  # "shared" | "ios" | "android"
    root_label: str


@dataclass(frozen=True)
class Hit:
    rule: str
    file: str
    line: int
    snippet: str


@dataclass(frozen=True)
class ExcludedSite:
    kind: str  # "declaration" | "writer"
    file: str
    line: int
    snippet: str


@dataclass(frozen=True)
class GuardWarning:
    check_id: str
    file: str
    line: int
    message: str


@dataclass(frozen=True)
class VoterDef:
    file: str
    line: int
    members: list[str] | None
    error: str | None


def _is_excluded_dir_parts(dir_parts: tuple[str, ...]) -> bool:
    for idx, seg in enumerate(dir_parts):
        if seg in ALWAYS_EXCLUDED_DIRS:
            return True
        if seg == "Tests" or seg.endswith("Tests") or seg.endswith("UITests"):
            return True
        if seg == "build" and "src" not in dir_parts[:idx] and "Sources" not in dir_parts[:idx]:
            return True
        if seg == "src" and idx + 1 < len(dir_parts):
            nxt = dir_parts[idx + 1]
            if nxt == "test" or nxt.endswith("Test"):
                return True
    return False


def collect_production_files(repo_root: Path) -> tuple[list[SourceFile], dict[str, int]]:
    """Scan all source files under shared, apps/ios, apps/android excluding by path segment only."""
    found: dict[str, SourceFile] = {}
    counts_by_root: dict[str, int] = {label: 0 for label, _, _ in SCAN_ROOTS}

    for root_label, scope, exts in SCAN_ROOTS:
        base = repo_root / root_label
        if not base.is_dir():
            continue
        for path in sorted(base.rglob("*")):
            if not path.is_file() or path.suffix not in exts:
                continue
            rel_path = path.relative_to(repo_root)
            if _is_excluded_dir_parts(rel_path.parts[:-1]):
                continue
            lang = "swift" if path.suffix == ".swift" else ("java" if path.suffix == ".java" else "kt")
            rel = rel_path.as_posix()
            found[rel] = SourceFile(path=path, rel=rel, lang=lang, scope=scope, root_label=root_label)
            counts_by_root[root_label] += 1

    return [found[k] for k in sorted(found)], counts_by_root


def _line_number(text: str, offset: int) -> int:
    return text.count("\n", 0, offset) + 1


def _validate_identifiers(raw: object, path: Path) -> list[str]:
    if not isinstance(raw, list) or not raw:
        raise BaselineError(
            f"Baseline `{path.name}` has missing or empty `r3_platform_sync_identifiers`; "
            "run `--update-baseline` to repair."
        )
    cleaned: list[str] = []
    for item in raw:
        if not isinstance(item, str) or not VALID_IDENT_RE.match(item):
            raise BaselineError(
                f"Baseline `{path.name}` has malformed R3 identifier `{item!r}`; "
                "run `--update-baseline` to repair."
            )
        cleaned.append(item)
    return cleaned


def _validate_rules(raw: object, path: Path) -> dict[str, dict[str, int]]:
    if not isinstance(raw, dict):
        raise BaselineError(
            f"Baseline `{path.name}` is missing a valid `rules` object; run `--update-baseline` to repair."
        )
    rules: dict[str, dict[str, int]] = {}
    for rule_id in RATCHET_RULES:
        per_file = raw.get(rule_id)
        if not isinstance(per_file, dict):
            raise BaselineError(
                f"Baseline `{path.name}` is missing rule map `{rule_id}`; run `--update-baseline` to repair."
            )
        validated: dict[str, int] = {}
        for k, v in per_file.items():
            if not isinstance(k, str) or not k or isinstance(v, bool) or not isinstance(v, int) or v < 0:
                raise BaselineError(
                    f"Baseline `{path.name}` has invalid count `{k!r}: {v!r}` under `{rule_id}`; "
                    "run `--update-baseline` to repair."
                )
            validated[k] = v
        rules[rule_id] = validated
    return rules


def load_baseline_strict(baseline_path: Path) -> tuple[dict[str, dict[str, int]], list[str]]:
    if not baseline_path.exists():
        raise BaselineError(
            f"Baseline `{baseline_path.name}` does not exist; run `--update-baseline` to create it."
        )
    try:
        raw = json.loads(baseline_path.read_text(encoding="utf-8"))
    except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise BaselineError(
            f"Baseline `{baseline_path.name}` is not valid JSON ({exc}); run `--update-baseline` to repair."
        ) from exc
    if not isinstance(raw, dict):
        raise BaselineError(
            f"Baseline `{baseline_path.name}` root must be a JSON object; run `--update-baseline` to repair."
        )
    identifiers = _validate_identifiers(raw.get("r3_platform_sync_identifiers"), baseline_path)
    rules = _validate_rules(raw.get("rules"), baseline_path)
    return rules, identifiers


def load_r3_identifiers_for_update(baseline_path: Path) -> list[str]:
    """Preserve valid R3 identifiers from existing baseline if intact; otherwise use defaults."""
    try:
        raw = json.loads(baseline_path.read_text(encoding="utf-8"))
        if isinstance(raw, dict):
            return _validate_identifiers(raw.get("r3_platform_sync_identifiers"), baseline_path)
    except (OSError, UnicodeDecodeError, json.JSONDecodeError, BaselineError):
        pass
    return list(DEFAULT_R3_IDENTIFIERS)


def _scan_r1_kotlin(sf: SourceFile, code: str, orig_lines: list[str]) -> tuple[list[Hit], list[ExcludedSite]]:
    excluded: list[ExcludedSite] = []
    excluded_spans: set[tuple[int, int]] = set()

    for regex, kind in (
        (KT_R1_DECL_RE, "declaration"),
        (KT_R1_PARAM_DECL_RE, "declaration"),
        (KT_R1_WRITER_RE, "writer"),
    ):
        for m in regex.finditer(code):
            span = m.span(1)
            if span in excluded_spans:
                continue
            excluded_spans.add(span)
            lineno = _line_number(code, span[0])
            excluded.append(ExcludedSite(kind, sf.rel, lineno, orig_lines[lineno - 1].strip()))

    hits: list[Hit] = []
    for m in KT_R1_TOKEN_RE.finditer(code):
        if m.span() in excluded_spans:
            continue
        lineno = _line_number(code, m.start())
        hits.append(Hit(RULE_R1, sf.rel, lineno, orig_lines[lineno - 1].strip()))
    return hits, excluded


def _scan_r1_swift(sf: SourceFile, code: str, orig_lines: list[str]) -> tuple[list[Hit], list[ExcludedSite]]:
    excluded: list[ExcludedSite] = []
    excluded_spans: set[tuple[int, int]] = set()

    for regex, kind in (
        (SWIFT_R1_DECL_RE, "declaration"),
        (SWIFT_R1_PARAM_DECL_RE, "declaration"),
        (SWIFT_R1_WRITER_RE, "writer"),
    ):
        for m in regex.finditer(code):
            span = m.span(1)
            if span in excluded_spans:
                continue
            excluded_spans.add(span)
            lineno = _line_number(code, span[0])
            excluded.append(ExcludedSite(kind, sf.rel, lineno, orig_lines[lineno - 1].strip()))

    hit_spans: set[tuple[int, int]] = set()
    for m in SWIFT_R1_TOKEN_RE.finditer(code):
        if m.span() not in excluded_spans:
            hit_spans.add(m.span())
    for m in SWIFT_R1_STREAM_HEALTHY_MEMBER_RE.finditer(code):
        span = m.span(1)
        if span not in excluded_spans:
            hit_spans.add(span)

    hits: list[Hit] = []
    for start, _ in sorted(hit_spans):
        lineno = _line_number(code, start)
        hits.append(Hit(RULE_R1, sf.rel, lineno, orig_lines[lineno - 1].strip()))
    return hits, excluded


def _parse_string_set_literal(inner: str) -> tuple[list[str] | None, str | None]:
    members = QUOTED_LITERAL_RE.findall(inner)
    residual = re.sub(r"[\s,]+", "", QUOTED_LITERAL_RE.sub("", inner))
    if residual:
        return None, f"non-literal token(s) `{residual}` inside set. {R2A_PLAIN_LITERAL_MESSAGE}"
    return sorted(set(members)), None


def _check_voter_trailing(uncommented: str, close_idx: int) -> str | None:
    after = uncommented[close_idx + 1 :]
    nl = after.find("\n")
    same_line = after if nl == -1 else after[:nl]
    same_stripped = same_line.strip()
    if same_stripped and not same_stripped.startswith((";", "}")):
        return f"trailing expression `{same_stripped}` after set literal. {R2A_PLAIN_LITERAL_MESSAGE}"
    if same_stripped.startswith((";", "}")):
        return None
    rest_stripped = after[nl + 1 :].lstrip() if nl != -1 else ""
    if rest_stripped and CONTINUATION_OP_RE.match(rest_stripped):
        snippet = rest_stripped.splitlines()[0].strip()
        return f"chained expression `{snippet}` after set literal. {R2A_PLAIN_LITERAL_MESSAGE}"
    return None


def _find_decl_assignment_rhs(uncommented: str, decl_end: int) -> int | None:
    """Return index right after `=` on the declaration header, or None if getter/non-assignment."""
    tail = uncommented[decl_end:]
    for idx, ch in enumerate(tail):
        if ch == "=" and (idx + 1 >= len(tail) or tail[idx + 1] != "="):
            return decl_end + idx + 1
        if ch in ("{", ";"):
            return None
        if ch == "\n":
            rest = tail[idx + 1 :].lstrip()
            if not rest.startswith("="):
                return None
    return None


def _parse_kt_voter_rhs(sf: SourceFile, uncommented: str, decl_end: int, lineno: int) -> VoterDef:
    rhs_start = _find_decl_assignment_rhs(uncommented, decl_end)
    if rhs_start is None:
        return VoterDef(sf.rel, lineno, None, f"computed/non-literal declaration. {R2A_PLAIN_LITERAL_MESSAGE}")
    ctor = KT_SET_CTOR_RE.match(uncommented[rhs_start:])
    if ctor is None:
        return VoterDef(sf.rel, lineno, None, f"initializer is not a setOf(...) literal. {R2A_PLAIN_LITERAL_MESSAGE}")
    open_idx = rhs_start + ctor.end() - 1
    extracted = extract_balanced(uncommented, open_idx, "(", ")")
    if extracted is None:
        return VoterDef(sf.rel, lineno, None, f"unclosed Kotlin voter set literal. {R2A_PLAIN_LITERAL_MESSAGE}")
    inner, close_idx = extracted
    trailing_err = _check_voter_trailing(uncommented, close_idx)
    if trailing_err is not None:
        return VoterDef(sf.rel, lineno, None, trailing_err)
    members, parse_err = _parse_string_set_literal(inner)
    return VoterDef(sf.rel, lineno, members, parse_err)


def _parse_swift_voter_rhs(sf: SourceFile, uncommented: str, decl_end: int, lineno: int) -> VoterDef:
    rhs_start = _find_decl_assignment_rhs(uncommented, decl_end)
    if rhs_start is None:
        return VoterDef(sf.rel, lineno, None, f"computed/non-literal declaration. {R2A_PLAIN_LITERAL_MESSAGE}")
    rhs = uncommented[rhs_start:]
    ws_len = len(rhs) - len(rhs.lstrip())
    pos = rhs_start + ws_len
    if pos < len(uncommented) and uncommented[pos] == "[":
        extracted = extract_balanced(uncommented, pos, "[", "]")
        if extracted is None:
            return VoterDef(sf.rel, lineno, None, f"unclosed Swift array/set literal. {R2A_PLAIN_LITERAL_MESSAGE}")
        inner, close_idx = extracted
    else:
        ctor = SWIFT_SET_CTOR_RE.match(uncommented[rhs_start:])
        if ctor is None:
            return VoterDef(sf.rel, lineno, None, f"initializer is not a plain Swift set literal. {R2A_PLAIN_LITERAL_MESSAGE}")
        outer = extract_balanced(uncommented, rhs_start + ctor.end() - 1, "(", ")")
        if outer is None:
            return VoterDef(sf.rel, lineno, None, f"unclosed Swift Set(...) literal. {R2A_PLAIN_LITERAL_MESSAGE}")
        outer_inner, close_idx = outer
        stripped_outer = outer_inner.strip()
        if not stripped_outer:
            inner = ""
        elif stripped_outer.startswith("["):
            bracket = extract_balanced(stripped_outer, 0, "[", "]")
            if bracket is None or stripped_outer[bracket[1] + 1 :].strip():
                return VoterDef(sf.rel, lineno, None, f"non-literal Set(...) argument. {R2A_PLAIN_LITERAL_MESSAGE}")
            inner = bracket[0]
        else:
            return VoterDef(sf.rel, lineno, None, f"non-literal Set(...) argument. {R2A_PLAIN_LITERAL_MESSAGE}")
    trailing_err = _check_voter_trailing(uncommented, close_idx)
    if trailing_err is not None:
        return VoterDef(sf.rel, lineno, None, trailing_err)
    members, parse_err = _parse_string_set_literal(inner)
    return VoterDef(sf.rel, lineno, members, parse_err)


def _scan_r2a_voter_literal(sf: SourceFile, uncommented: str) -> list[VoterDef]:
    if sf.lang == "kt":
        return [
            _parse_kt_voter_rhs(sf, uncommented, m.end(), _line_number(uncommented, m.start()))
            for m in KT_VOTER_DECL_RE.finditer(uncommented)
        ]
    if sf.lang == "swift":
        return [
            _parse_swift_voter_rhs(sf, uncommented, m.end(), _line_number(uncommented, m.start()))
            for m in SWIFT_VOTER_DECL_RE.finditer(uncommented)
        ]
    return []


def _split_top_level_args(inner: str) -> list[str]:
    args: list[str] = []
    start = 0
    depth = 0
    for idx, ch in enumerate(inner):
        if ch in "([{":
            depth += 1
        elif ch in ")]}" and depth > 0:
            depth -= 1
        elif ch == "," and depth == 0:
            args.append(inner[start:idx].strip())
            start = idx + 1
    tail = inner[start:].strip()
    if tail:
        args.append(tail)
    return args


def _passes_literal_true_unregistered(inner: str, lang: str) -> bool:
    args = _split_top_level_args(inner)
    if not args:
        return False
    named_re = SWIFT_NAMED_UNREG_RE if lang == "swift" else KT_NAMED_UNREG_RE
    any_named_re = SWIFT_ANY_NAMED_RE if lang == "swift" else KT_ANY_NAMED_RE
    for arg in args:
        m = named_re.match(arg)
        if m is not None:
            return m.group(1).strip() == "true"
    if len(args) >= 2 and not any_named_re.match(args[0]) and not any_named_re.match(args[1]):
        return args[1].strip() == "true"
    return False


def _scan_r2b_mark_dead(sf: SourceFile, code: str, orig_lines: list[str]) -> list[Hit]:
    hits: list[Hit] = []
    prefix_re = (
        SWIFT_FUNC_PREFIX_RE
        if sf.lang == "swift"
        else (JAVA_METHOD_DECL_PREFIX_RE if sf.lang == "java" else KT_FUN_PREFIX_RE)
    )
    for m in MARK_DEAD_CALL_RE.finditer(code):
        prefix = code[max(0, m.start() - 24) : m.start()]
        if prefix_re.search(prefix):
            continue
        extracted = extract_balanced(code, m.end() - 1, "(", ")")
        if extracted is not None and _passes_literal_true_unregistered(extracted[0], sf.lang):
            continue
        lineno = _line_number(code, m.start())
        hits.append(Hit(RULE_R2B, sf.rel, lineno, orig_lines[lineno - 1].strip()))
    return hits


def _scan_r3_platform_sync(
    sf: SourceFile,
    code: str,
    orig_lines: list[str],
    r3_pattern: re.Pattern[str],
) -> list[Hit]:
    if sf.scope not in ("ios", "android"):
        return []
    return [
        Hit(RULE_R3, sf.rel, _line_number(code, m.start()), orig_lines[_line_number(code, m.start()) - 1].strip())
        for m in r3_pattern.finditer(code)
    ]


def _scan_code_rules(
    sf: SourceFile,
    code: str,
    orig_lines: list[str],
    r3_pattern: re.Pattern[str],
) -> tuple[dict[str, list[Hit]], list[ExcludedSite]]:
    if sf.lang == "swift":
        r1_hits, r1_excl = _scan_r1_swift(sf, code, orig_lines)
    else:
        r1_hits, r1_excl = _scan_r1_kotlin(sf, code, orig_lines)
    return (
        {
            RULE_R1: r1_hits,
            RULE_R2B: _scan_r2b_mark_dead(sf, code, orig_lines),
            RULE_R3: _scan_r3_platform_sync(sf, code, orig_lines, r3_pattern),
        },
        r1_excl,
    )


def _scan_single_file(
    sf: SourceFile,
    r3_pattern: re.Pattern[str],
) -> tuple[list[Hit], list[ExcludedSite], list[VoterDef], bool]:
    text = sf.path.read_text(encoding="utf-8", errors="ignore")
    orig_lines = text.splitlines()
    masked = strip_comments(text, lang=sf.lang, mask_strings=True)

    primary_by_rule, r1_excl = _scan_code_rules(sf, masked, orig_lines, r3_pattern)
    has_voter_token = (
        (sf.lang == "kt" and "HOST_HEALTH_VOTER_PROXY_METHODS" in text)
        or (sf.lang == "swift" and "hostHealthVoterProxyMethods" in text)
    )
    voter_defs = (
        _scan_r2a_voter_literal(sf, strip_comments(text, lang=sf.lang, mask_strings=False))
        if has_voter_token
        else []
    )

    lexed_conservatively = not brackets_balanced(masked)
    if lexed_conservatively:
        conservative = strip_line_comments_only(text)
        fallback_by_rule, fallback_excl = _scan_code_rules(sf, conservative, orig_lines, r3_pattern)
        for rule_id in RATCHET_RULES:
            if len(fallback_by_rule[rule_id]) > len(primary_by_rule[rule_id]):
                primary_by_rule[rule_id] = fallback_by_rule[rule_id]
                if rule_id == RULE_R1:
                    r1_excl = fallback_excl
        if has_voter_token and not voter_defs:
            voter_defs = _scan_r2a_voter_literal(sf, conservative)

    hits = [h for rule_id in RATCHET_RULES for h in primary_by_rule[rule_id]]
    return hits, r1_excl, voter_defs, lexed_conservatively


def scan_tree(repo_root: Path, r3_identifiers: list[str]) -> dict:
    files, scanned_by_root = collect_production_files(repo_root)
    r3_pattern = re.compile(r"\b(?:" + "|".join(re.escape(i) for i in r3_identifiers) + r")\b")

    hits: list[Hit] = []
    r1_excluded: list[ExcludedSite] = []
    kt_voter_defs: list[VoterDef] = []
    swift_voter_defs: list[VoterDef] = []
    conservative_files: list[str] = []

    for sf in files:
        file_hits, file_excl, voter_defs, is_conservative = _scan_single_file(sf, r3_pattern)
        hits.extend(file_hits)
        r1_excluded.extend(file_excl)
        if sf.lang == "kt":
            kt_voter_defs.extend(voter_defs)
        elif sf.lang == "swift":
            swift_voter_defs.extend(voter_defs)
        if is_conservative:
            conservative_files.append(sf.rel)

    counts: dict[str, dict[str, int]] = {r: {} for r in RATCHET_RULES}
    lines_by_rule_file: dict[tuple[str, str], list[int]] = defaultdict(list)
    for h in hits:
        counts[h.rule][h.file] = counts[h.rule].get(h.file, 0) + 1
        lines_by_rule_file[(h.rule, h.file)].append(h.line)

    return {
        "scanned_files": len(files),
        "scanned_by_root": scanned_by_root,
        "hits": hits,
        "r1_excluded": r1_excluded,
        "counts": {r: dict(sorted(m.items())) for r, m in counts.items()},
        "lines_by_rule_file": lines_by_rule_file,
        "kt_voter_defs": kt_voter_defs,
        "swift_voter_defs": swift_voter_defs,
        "conservatively_lexed_files": conservative_files,
    }


def _rule_message(rule_id: str) -> str:
    return {RULE_R1: R1_MESSAGE, RULE_R2B: R2_MESSAGE, RULE_R3: R3_MESSAGE}[rule_id]


def _check_single_voter_def(defs: list[VoterDef], label: str, fallback_file: str) -> GuardWarning | None:
    if len(defs) != 1:
        f = defs[0].file if defs else fallback_file
        ln = defs[0].line if defs else 1
        return GuardWarning(RULE_R2A, f, ln, f"Expected 1 {label} literal, found {len(defs)}. {R2_MESSAGE}")
    d = defs[0]
    if d.error or d.members is None:
        return GuardWarning(RULE_R2A, d.file, d.line, f"Invalid {label}: {d.error} {R2_MESSAGE}")
    return None


def _evaluate_r2a(
    kt_defs: list[VoterDef],
    swift_defs: list[VoterDef],
) -> tuple[list[str], list[GuardWarning], dict[str, object]]:
    warnings = [
        w
        for w in (
            _check_single_voter_def(kt_defs, "Kotlin `HOST_HEALTH_VOTER_PROXY_METHODS`", "shared"),
            _check_single_voter_def(swift_defs, "Swift `hostHealthVoterProxyMethods`", "apps/ios"),
        )
        if w is not None
    ]
    if warnings:
        return [], warnings, {}

    kt, sw = kt_defs[0], swift_defs[0]
    if kt.members is None or sw.members is None:
        return [], warnings, {}
    info: dict[str, object] = {
        "kotlin": kt.members,
        "swift": sw.members,
        "kotlin_file": f"{kt.file}:{kt.line}",
        "swift_file": f"{sw.file}:{sw.line}",
    }
    if kt.members != sw.members:
        msg = (
            f"Kotlin `HOST_HEALTH_VOTER_PROXY_METHODS` ({kt.members}) differs from "
            f"Swift `hostHealthVoterProxyMethods` ({sw.members}). {R2_MESSAGE}"
        )
        return [], [GuardWarning(RULE_R2A, sw.file, sw.line, msg)], info
    return [f"{RULE_R2A}: Kotlin and Swift liveness voter sets match ({kt.members})"], [], info


def _evaluate_ratchet(
    scan: dict,
    baseline_rules: dict[str, dict[str, int]],
) -> tuple[list[str], list[GuardWarning], list[str], dict[str, int]]:
    checks: list[str] = []
    warnings: list[GuardWarning] = []
    notices: list[str] = []
    totals = {r: sum(scan["counts"][r].values()) for r in RATCHET_RULES}
    lowerable_occ = 0
    lowerable_entries = 0

    for rule_id in RATCHET_RULES:
        now_map = scan["counts"][rule_id]
        base_map = baseline_rules[rule_id]
        rule_failed = False
        for rel in sorted(set(now_map) | set(base_map)):
            cur, base = now_map.get(rel, 0), base_map.get(rel, 0)
            if cur > base:
                rule_failed = True
                hit_lines = scan["lines_by_rule_file"].get((rule_id, rel), [1])
                line_summary = ", ".join(str(ln) for ln in hit_lines[:8])
                if len(hit_lines) > 8:
                    line_summary += f", ... (+{len(hit_lines) - 8} more)"
                detail = (
                    f"new file not in baseline has {cur} occurrence(s) (line(s): {line_summary})"
                    if base == 0
                    else f"count increased from baseline {base} to {cur} (line(s): {line_summary})"
                )
                warnings.append(GuardWarning(rule_id, rel, hit_lines[0], f"{detail}. {_rule_message(rule_id)}"))
            elif cur < base:
                lowerable_occ += base - cur
                lowerable_entries += 1
        if not rule_failed:
            checks.append(f"{rule_id}: {totals[rule_id]} occurrence(s) across {len(now_map)} file(s) (within baseline)")

    if lowerable_occ > 0:
        notices.append(
            f"Baseline can be lowered by {lowerable_occ} occurrence(s) across {lowerable_entries} file(s); "
            "run `python3 verification/verify_relay_sync_guards.py --update-baseline`."
        )
    return checks, warnings, notices, totals


def inspect_relay_sync_guards(repo_root: Path, baseline_path: Path) -> dict:
    baseline_rules, r3_identifiers = load_baseline_strict(baseline_path)
    scan = scan_tree(repo_root, r3_identifiers)
    r2a_checks, r2a_warnings, r2a_info = _evaluate_r2a(scan["kt_voter_defs"], scan["swift_voter_defs"])
    r_checks, r_warnings, notices, totals = _evaluate_ratchet(scan, baseline_rules)
    warnings = r2a_warnings + r_warnings
    return {
        "passed": len(warnings) == 0,
        "scanned_files": scan["scanned_files"],
        "scanned_by_root": scan["scanned_by_root"],
        "conservatively_lexed_files": scan["conservatively_lexed_files"],
        "warning_count": len(warnings),
        "totals": totals,
        "counts": scan["counts"],
        "r2a_voter_methods": r2a_info,
        "r3_platform_sync_identifiers": r3_identifiers,
        "checks": r2a_checks + r_checks,
        "notices": notices,
        "warnings": [asdict(w) for w in warnings],
    }


def write_baseline(repo_root: Path, baseline_path: Path) -> dict:
    r3_identifiers = load_r3_identifiers_for_update(baseline_path)
    scan = scan_tree(repo_root, r3_identifiers)
    payload = {
        "r3_platform_sync_identifiers": r3_identifiers,
        "rules": {r: scan["counts"][r] for r in RATCHET_RULES},
    }
    baseline_path.write_text(json.dumps(payload, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    return payload
