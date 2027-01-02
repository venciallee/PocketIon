#!/usr/bin/env python3
"""Self-test suite for `verify_relay_sync_guards.py` (works under `python -O`)."""

from __future__ import annotations

import json
import tempfile
from pathlib import Path

from relay_sync_guards_rules import (
    BaselineError,
    DEFAULT_R3_IDENTIFIERS,
    R1_MESSAGE,
    R2A_PLAIN_LITERAL_MESSAGE,
    R2_MESSAGE,
    R3_MESSAGE,
    RULE_R1,
    RULE_R2A,
    RULE_R2B,
    RULE_R3,
    inspect_relay_sync_guards,
    write_baseline,
)


class SelfTestError(RuntimeError):
    """Explicit failure raised by self-tests (never stripped under `python -O`)."""


def _check(condition: bool, message: str) -> None:
    if not condition:
        raise SelfTestError(message)


def _write(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


def _write_base_rpc_fixtures(root: Path) -> None:
    _write(
        root / "shared/core-protocol/src/commonMain/kotlin/RpcClient.kt",
        "class RpcClient {\n"
        "    internal val HOST_HEALTH_VOTER_PROXY_METHODS: Set<String> = setOf(\n"
        '        "GetWorkspaceInfos",\n'
        "    )\n"
        "    internal suspend fun markRelayInstanceDead(uuid: String, reasonIsUnregistered: Boolean) {}\n"
        "    suspend fun vote(uuid: String) {\n"
        "        markRelayInstanceDead(uuid, reasonIsUnregistered = true)\n"
        "        markRelayInstanceDead(uuid, reasonIsUnregistered = false)\n"
        "    }\n"
        "}\n",
    )
    _write(
        root / "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Protocol/RpcClient.swift",
        "actor RpcClient {\n"
        '    internal static let hostHealthVoterProxyMethods: Set<String> = ["GetWorkspaceInfos"]\n'
        "    internal func markRelayInstanceDead(_ uuid: String, reasonIsUnregistered: Bool) {}\n"
        "    func vote(_ uuid: String) {\n"
        "        markRelayInstanceDead(uuid, reasonIsUnregistered: true)\n"
        "        markRelayInstanceDead(uuid, reasonIsUnregistered: false)\n"
        "    }\n"
        "}\n",
    )


def _write_base_store_fixtures(root: Path) -> None:
    _write(
        root / "shared/core-domain/src/commonMain/kotlin/SyncStore.kt",
        "data class SyncState(\n"
        "    val isStreamHealthy: Boolean = false,\n"
        "    val isUsingShortPollingFallback: Boolean = false,\n"
        ")\n"
        "class SyncStore {\n"
        "    // comment: state.value.isStreamHealthy isUsingShortPollingFallback isSummaryStreamHealthy()\n"
        "    /* nested /* comment: state.value.isStreamHealthy */ still comment */\n"
        "    fun isSummaryStreamHealthy(): Boolean = state.value.isStreamHealthy\n"
        "    fun write(prev: SyncState) = prev.copy(isStreamHealthy = true, isUsingShortPollingFallback = false)\n"
        "    fun ok(hostId: String) = hasHealthySummaryStreamForTarget(hostId)\n"
        "    fun tryFetchKmpIncrementalBinaryDelta() = Unit\n"
        "}\n",
    )
    _write(
        root / "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/SessionStore.swift",
        "class SessionStore {\n"
        "    var isSummaryStreamHealthy: Bool { false }\n"
        "    var isUsingShortPollingFallback: Bool { false }\n"
        "    internal var isSwiftSummaryStreamInShortPollingFallback: Bool = false\n"
        "    // comment: isSummaryStreamHealthy shouldDeferIdleLargeRelayLiveStream\n"
        '    let logMsg = "isSummaryStreamHealthy shouldDeferIdleLargeRelayLiveStream"\n'
        "    func writeFlag() { self.isSwiftSummaryStreamInShortPollingFallback = true }\n"
        "    func passLabel(_ v: Bool) { helper(isStreamHealthy: v) }\n"
        "    func readFlag() -> Bool { return self.isSummaryStreamHealthy }\n"
        "    func checkDefer() -> Bool { return shouldDeferIdleLargeRelayLiveStream() }\n"
        "}\n",
    )


def _make_base_fixture(root: Path) -> tuple[Path, dict]:
    _write_base_rpc_fixtures(root)
    _write_base_store_fixtures(root)
    for rel in (
        "shared/core-domain/src/commonTest/kotlin/SyncStoreTest.kt",
        "apps/ios/Packages/AntigravityData/Tests/AntigravityDataTests/StoreTests.swift",
        "apps/android/app/src/test/kotlin/BadTest.kt",
        "apps/android/app/build/generated/kotlin/BadBuild.kt",
        "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Generated/Gen.swift",
    ):
        _write(
            root / rel,
            "val a = syncState.value.isStreamHealthy\n"
            "val b = store.isSummaryStreamHealthy\n"
            "markRelayInstanceDead(u, false)\n"
            "tryFetchKmpIncrementalBinaryDelta()\n",
        )
    bp = root / "baseline.json"
    baseline = {
        "r3_platform_sync_identifiers": list(DEFAULT_R3_IDENTIFIERS),
        "rules": {
            RULE_R1: {
                "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/SessionStore.swift": 1,
                "shared/core-domain/src/commonMain/kotlin/SyncStore.kt": 1,
            },
            RULE_R2B: {
                "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Protocol/RpcClient.swift": 1,
                "shared/core-protocol/src/commonMain/kotlin/RpcClient.kt": 1,
            },
            RULE_R3: {
                "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/SessionStore.swift": 1,
            },
        },
    }
    bp.write_text(json.dumps(baseline, indent=2) + "\n", encoding="utf-8")
    return bp, baseline


def _test_passing_and_notices() -> None:
    with tempfile.TemporaryDirectory(prefix="ag-rg-pass-") as tmp:
        root = Path(tmp)
        bp, baseline = _make_base_fixture(root)
        res = inspect_relay_sync_guards(root, bp)
        _check(res["passed"], f"Base fixture failed: {res['warnings']}")
        _check(res["totals"] == {RULE_R1: 2, RULE_R2B: 2, RULE_R3: 1}, f"Bad totals: {res['totals']}")
        _check(res["notices"] == [], f"Unexpected notices: {res['notices']}")
        _check(res["conservatively_lexed_files"] == [], f"Unexpected conservative files: {res['conservatively_lexed_files']}")

        # Lower count passes and emits notice
        baseline["rules"][RULE_R1]["shared/core-domain/src/commonMain/kotlin/SyncStore.kt"] = 3
        bp.write_text(json.dumps(baseline, indent=2) + "\n", encoding="utf-8")
        res_low = inspect_relay_sync_guards(root, bp)
        _check(res_low["passed"], f"Lower count should pass: {res_low['warnings']}")
        _check(len(res_low["notices"]) == 1 and "lowered by 2" in res_low["notices"][0], str(res_low["notices"]))

        # Lower-count notice is STILL emitted when another violation exists
        _write(root / "apps/ios/App/Extra.swift", "let x = store.isSummaryStreamHealthy\n")
        res_both = inspect_relay_sync_guards(root, bp)
        _check(not res_both["passed"], "Violation must fail")
        _check(len(res_both["notices"]) == 1 and "lowered by 2" in res_both["notices"][0], "Notice missing alongside failure")


def _test_r1_kotlin_and_swift() -> None:
    with tempfile.TemporaryDirectory(prefix="ag-rg-r1-") as tmp:
        root = Path(tmp)
        bp, _ = _make_base_fixture(root)
        kt_path = root / "shared/core-domain/src/commonMain/kotlin/SyncStore.kt"
        kt_path.write_text(
            kt_path.read_text(encoding="utf-8")
            + "val r1 = ConversationSyncState::isStreamHealthy\n"
            + "val r2 = coordinator::isSummaryStreamHealthy\n"
            + "fun f(syncState: State) {\n"
            + "    with(syncState.value) { if (isStreamHealthy) x() }\n"
            + "    syncState.value.run { isUsingShortPollingFallback }\n"
            + "    val r5 = state.value.\n"
            + "        isStreamHealthy\n"
            + "}\n",
            encoding="utf-8",
        )
        _write(
            root / "apps/ios/App/SharedReader.swift",
            "func f(_ cond: Bool) -> Bool {\n"
            "    let t = cond ?\n"
            "        isSummaryStreamHealthy : false\n"
            "    return t || coordinator.syncState.value.isStreamHealthy || state.isStreamHealthy\n"
            "}\n",
        )
        res = inspect_relay_sync_guards(root, bp)
        _check(not res["passed"], "R1 violations must fail")
        kt_warns = [w for w in res["warnings"] if w["file"].endswith("SyncStore.kt")]
        _check(len(kt_warns) == 1 and "1 to 6" in kt_warns[0]["message"], f"Expected 1->6 for Kotlin R1: {kt_warns}")
        _check(R1_MESSAGE in kt_warns[0]["message"], f"Missing R1 message: {kt_warns}")
        sw_warns = [w for w in res["warnings"] if w["file"] == "apps/ios/App/SharedReader.swift"]
        _check(len(sw_warns) == 1 and "has 3 occurrence(s)" in sw_warns[0]["message"], f"Expected 3 Swift R1 hits: {sw_warns}")


def _test_r2a_plain_literals_and_mismatch() -> None:
    cases = [
        ("kt", 'setOf("GetWorkspaceInfos") + EXTRA'),
        ("kt", 'setOf("GetWorkspaceInfos").plus("B")'),
        ("swift", '["GetWorkspaceInfos"].union(["B"])'),
        ("swift", 'Set(["GetWorkspaceInfos"]).union(extra)'),
    ]
    for lang, expr in cases:
        with tempfile.TemporaryDirectory(prefix="ag-rg-r2a-expr-") as tmp:
            root = Path(tmp)
            bp, _ = _make_base_fixture(root)
            if lang == "kt":
                p = root / "shared/core-protocol/src/commonMain/kotlin/RpcClient.kt"
                p.write_text(
                    'class RpcClient { internal val HOST_HEALTH_VOTER_PROXY_METHODS: Set<String> = ' + expr + " }\n",
                    encoding="utf-8",
                )
            else:
                p = root / "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Protocol/RpcClient.swift"
                p.write_text(
                    "actor RpcClient { internal static let hostHealthVoterProxyMethods: Set<String> = " + expr + " }\n",
                    encoding="utf-8",
                )
            res = inspect_relay_sync_guards(root, bp)
            r2a = [w for w in res["warnings"] if w["check_id"] == RULE_R2A]
            _check(len(r2a) == 1 and R2A_PLAIN_LITERAL_MESSAGE in r2a[0]["message"], f"Case `{expr}` failed: {r2a}")

    # Mismatch and missing literal
    with tempfile.TemporaryDirectory(prefix="ag-rg-r2a-mis-") as tmp:
        root = Path(tmp)
        bp, _ = _make_base_fixture(root)
        p = root / "shared/core-protocol/src/commonMain/kotlin/RpcClient.kt"
        p.write_text(p.read_text(encoding="utf-8").replace('"GetWorkspaceInfos",', '"GetWorkspaceInfos", "Extra",'), encoding="utf-8")
        res = inspect_relay_sync_guards(root, bp)
        r2a = [w for w in res["warnings"] if w["check_id"] == RULE_R2A]
        _check(len(r2a) == 1 and "Extra" in r2a[0]["message"] and "GetWorkspaceInfos" in r2a[0]["message"], f"Mismatch failed: {r2a}")

        p.write_text("class RpcClient {}\n", encoding="utf-8")
        res_missing = inspect_relay_sync_guards(root, bp)
        r2a_m = [w for w in res_missing["warnings"] if w["check_id"] == RULE_R2A]
        _check(len(r2a_m) == 1 and "found 0" in r2a_m[0]["message"], f"Missing literal failed: {r2a_m}")


def _test_r2b_calls() -> None:
    with tempfile.TemporaryDirectory(prefix="ag-rg-r2b-") as tmp:
        root = Path(tmp)
        bp, _ = _make_base_fixture(root)
        kt_rpc = root / "shared/core-protocol/src/commonMain/kotlin/RpcClient.kt"
        kt_rpc.write_text(
            kt_rpc.read_text(encoding="utf-8")
            + "fun extra(u: String, transient: Boolean) {\n"
            + "    markRelayInstanceDead(u, false)\n"
            + "    markRelayInstanceDead(u, reasonIsUnregistered = transient)\n"
            + "    markRelayInstanceDead(u, true)\n"
            + "}\n",
            encoding="utf-8",
        )
        _write(
            root / "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Protocol/OtherCaller.swift",
            "func bad(_ u: String, transient: Bool) {\n"
            "    markRelayInstanceDead(u, reasonIsUnregistered: transient)\n"
            "    markRelayInstanceDead(u, false)\n"
            "    markRelayInstanceDead(u, true)\n"
            "}\n",
        )
        res = inspect_relay_sync_guards(root, bp)
        kt_w = [w for w in res["warnings"] if w["check_id"] == RULE_R2B and w["file"].endswith("RpcClient.kt")]
        sw_w = [w for w in res["warnings"] if w["check_id"] == RULE_R2B and w["file"].endswith("OtherCaller.swift")]
        _check(len(kt_w) == 1 and "1 to 3" in kt_w[0]["message"] and R2_MESSAGE in kt_w[0]["message"], f"Kotlin R2b: {kt_w}")
        _check(len(sw_w) == 1 and "has 2 occurrence(s)" in sw_w[0]["message"], f"Swift R2b: {sw_w}")


def _test_lexer_raw_strings_and_conservative_fallback() -> None:
    with tempfile.TemporaryDirectory(prefix="ag-rg-lex-") as tmp:
        root = Path(tmp)
        bp, _ = _make_base_fixture(root)
        # Raw strings & extended regexes stay balanced and do not blank following code
        _write(
            root / "apps/ios/App/RawStrings.swift",
            'let re = #"a"/*"#\n'
            'let x = #"\\"#; if isSummaryStreamHealthy {}\n'
            'let multi = #"""\n"/*"\n"""#\n'
            "let rx = #/(unbalanced[regex/#\n"
            "let y = store.isUsingShortPollingFallback\n",
        )
        # Unbalanced Swift file: bare regex with `/*` blanks tail under primary lexer; conservative scan recovers hit
        _write(
            root / "apps/ios/App/UnbalancedSwift.swift",
            "func f() {\n"
            "    let bare = /a/*/\n"
            "    if isSummaryStreamHealthy {}\n"
            "}\n",
        )
        # Unbalanced Kotlin file -> conservative fallback
        _write(
            root / "shared/core-domain/src/commonMain/kotlin/UnbalancedKt.kt",
            "fun broken() { if (syncState.value.isStreamHealthy) { x() }\n",
        )
        res = inspect_relay_sync_guards(root, bp)
        raw_w = [w for w in res["warnings"] if w["file"] == "apps/ios/App/RawStrings.swift"]
        _check(len(raw_w) == 1 and "has 2 occurrence(s)" in raw_w[0]["message"], f"RawStrings failed: {raw_w}")
        _check("apps/ios/App/RawStrings.swift" not in res["conservatively_lexed_files"], "RawStrings should stay balanced")

        for rel in ("apps/ios/App/UnbalancedSwift.swift", "shared/core-domain/src/commonMain/kotlin/UnbalancedKt.kt"):
            _check(rel in res["conservatively_lexed_files"], f"Expected `{rel}` in conservatively_lexed_files")
            warns = [w for w in res["warnings"] if w["file"] == rel and w["check_id"] == RULE_R1]
            _check(len(warns) == 1 and "has 1 occurrence(s)" in warns[0]["message"], f"Conservative scan missed `{rel}`: {warns}")


def _test_r3_and_coverage() -> None:
    with tempfile.TemporaryDirectory(prefix="ag-rg-cov-") as tmp:
        root = Path(tmp)
        bp, baseline = _make_base_fixture(root)
        baseline["r3_platform_sync_identifiers"].append("customSyncDecision")
        bp.write_text(json.dumps(baseline, indent=2) + "\n", encoding="utf-8")

        sw_store = root / "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/SessionStore.swift"
        sw_store.write_text(
            sw_store.read_text(encoding="utf-8") + "let extra = kmpDeltaOffsetIgnoredHosts\n",
            encoding="utf-8",
        )
        _write(root / "apps/ios/Widgets/WidgetSync.swift", "let x = shouldDeferIdleLargeRelayLiveStream()\n")
        _write(root / "apps/ios/App/SpeedTest.swift", "let x = store.isSummaryStreamHealthy\n")
        _write(root / "apps/android/app/src/release/java/dev/antigravity/build/SyncHelper.java", "class SyncHelper { void f() { customSyncDecision(); } }\n")
        _write(root / "apps/android/app/src/main/kotlin/dev/antigravity/test/PkgTestHelper.kt", "fun f() = tryFetchKmpIncrementalBinaryDelta()\n")

        res = inspect_relay_sync_guards(root, bp)
        warn_files = {w["file"]: w for w in res["warnings"]}
        for expected in (
            "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/SessionStore.swift",
            "apps/ios/Widgets/WidgetSync.swift",
            "apps/ios/App/SpeedTest.swift",
            "apps/android/app/src/release/java/dev/antigravity/build/SyncHelper.java",
            "apps/android/app/src/main/kotlin/dev/antigravity/test/PkgTestHelper.kt",
        ):
            _check(expected in warn_files, f"Coverage missed `{expected}`; got {sorted(warn_files)}")
        _check("1 to 2" in warn_files["apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/SessionStore.swift"]["message"], "R3 above baseline failed")
        _check(R3_MESSAGE in warn_files["apps/ios/Widgets/WidgetSync.swift"]["message"], "Missing R3 message")
        _check(res["scanned_by_root"]["apps/ios"] >= 4 and res["scanned_by_root"]["apps/android"] >= 2, str(res["scanned_by_root"]))


def _test_damaged_baseline_and_repair() -> None:
    damaged_payloads = [
        "{not valid json",
        json.dumps({"rules": {}}),
        json.dumps({"r3_platform_sync_identifiers": [], "rules": {RULE_R1: {}, RULE_R2B: {}, RULE_R3: {}}}),
        json.dumps({"r3_platform_sync_identifiers": ["bad-ident!"], "rules": {RULE_R1: {}, RULE_R2B: {}, RULE_R3: {}}}),
        json.dumps({"r3_platform_sync_identifiers": ["okIdent"], "rules": {RULE_R1: {"a.kt": True}, RULE_R2B: {}, RULE_R3: {}}}),
    ]
    with tempfile.TemporaryDirectory(prefix="ag-rg-base-") as tmp:
        root = Path(tmp)
        bp, _ = _make_base_fixture(root)
        for idx, content in enumerate(damaged_payloads):
            bp.write_text(content, encoding="utf-8")
            failed = False
            try:
                inspect_relay_sync_guards(root, bp)
            except BaselineError:
                failed = True
            _check(failed, f"Damaged baseline #{idx} should have raised BaselineError")

        # Repairing via write_baseline must succeed from broken file and then pass inspection
        write_baseline(root, bp)
        repaired = inspect_relay_sync_guards(root, bp)
        _check(repaired["passed"], f"Repaired baseline failed inspection: {repaired['warnings']}")


def run_self_test(repo_root: Path, default_baseline: Path) -> int:
    _test_passing_and_notices()
    _test_r1_kotlin_and_swift()
    _test_r2a_plain_literals_and_mismatch()
    _test_r2b_calls()
    _test_lexer_raw_strings_and_conservative_fallback()
    _test_r3_and_coverage()
    _test_damaged_baseline_and_repair()

    if default_baseline.exists():
        live = inspect_relay_sync_guards(repo_root, default_baseline)
        _check(isinstance(live["warning_count"], int) and isinstance(live["totals"], dict), "Invalid live result shape")

    print("verify_relay_sync_guards.py --self-test PASSED")
    return 0
