import json
import runpy
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import upstream_triage as triage

HERE = Path(__file__).parent
rpc = runpy.run_path(str(HERE / "smoke-core-rpcs.py"))
sync = runpy.run_path(str(HERE / "sync-antigravity-docs.py"))


class SmokeTests(unittest.TestCase):
    def test_window(self):
        for version, expected in [(None, "verify_both_sides"), ("unknown", "verify_both_sides"),
                                  ("2.33.99", "require_desktop_upgrade"), ("2.34.0", "compatible"),
                                  ("v2.42.0", "compatible"), ("2.42.1", "recommend_mobile_upgrade")]:
            self.assertEqual(rpc["evaluate_version_compat"](version), expected)

    def setUp(self):
        self.calls = []
        self.data = {
            "GetStatus": {"serverVersion": "2.42.0"},
            "GetUserStatus": {"userStatus": {}},
            "RetrieveUserQuotaSummary": {"quotaSummary": {}},
            "GetCascadeModelConfigData": {"clientModelConfigs": [
                {"modelOrAlias": {"model": "MAIN"}}, {"modelOrAlias": {"model": "GEMINI_HELIUM"}}]},
            "GetAllCascadeTrajectories": {"trajectorySummaries": {
                "old": {"updatedAt": "2026-01-01T00:00:00Z"}, "recent": {"lastModifiedTime": {"seconds": "1893456000"}}}},
            "StartCascade": {"cascadeId": "fresh"},
            rpc["STEPS"]: {"steps": [{"requestedInteraction": {"permission": {}}}]},
        }

    def call(self, method, payload):
        self.calls.append((method, payload))
        data = self.data.get(method, {})
        return (403 if "code" in data else 200), json.dumps(data).encode()

    def test_read_only(self):
        results = rpc["smoke"](self.call, False)
        self.assertTrue(all(r["ok"] for r in results))
        self.assertTrue(results[3]["heliumAvailable"])
        self.assertEqual(self.calls[2][1], {"forceRefresh": True})
        self.assertEqual(self.calls[-1][1]["cascadeId"], "recent")
        self.assertFalse(set(rpc["WRITES"]) & dict(self.calls).keys())

    def test_no_history(self):
        self.data["GetAllCascadeTrajectories"] = {}
        rpc["smoke"](self.call, False)
        self.assertNotIn(rpc["STEPS"], dict(self.calls))

    def test_failure_is_redacted(self):
        self.data["GetStatus"] = {"code": "permission_denied", "message": "sensitive"}
        result = rpc["smoke"](self.call, False)[0]
        self.assertFalse(result["ok"])
        self.assertEqual(result["http"], 403)
        self.assertNotIn("sensitive", str(result))

    def test_decode_failure(self):
        self.data[rpc["STEPS"]] = {"steps": ["bad"]}
        self.assertFalse(rpc["smoke"](self.call, True)[-1]["ok"])
        self.assertNotIn("StartCascade", dict(self.calls))

    def test_write_only_denies_fresh_session(self):
        rpc["smoke"](self.call, True)
        sent = dict(self.calls)
        self.assertEqual(sent["SendUserCascadeMessage"]["cascadeId"], "fresh")
        reply = sent["HandleCascadeUserInteraction"]
        self.assertEqual(reply["cascadeId"], "fresh")
        self.assertFalse(reply["interaction"]["permission"]["allow"])

    def test_reused_session(self):
        self.data["StartCascade"] = {"cascadeId": "old"}
        self.assertFalse(rpc["smoke"](self.call, True)[-1]["ok"])
        self.assertNotIn("SendUserCascadeMessage", dict(self.calls))


class WeeklyTests(unittest.TestCase):
    def test_tiers(self):
        for text in ("model launch", "thinking depth", "quota", "RPC handshake", "chat step stream",
                     "approval", "automation cards"):
            self.assertEqual(triage.tier(text), "tier1")
        self.assertEqual(triage.tier("sectioned settings"), "tier2")
        for text in ("IDE window settings", "keyboard shortcut for chat", "editor layout", "local extension panel"):
            self.assertEqual(triage.tier(text), "tier3")

    def report(self, text):
        with tempfile.TemporaryDirectory() as root:
            folder = Path(root)
            (folder / "manifest.json").write_text('{"latestAppVersion":"v2.41.0"}')
            sync["run_sync"](folder, folder, mobile=True, include_core_docs=False,
                             fetch_fn=lambda _: "<main>" + text + "</main>")
            return json.loads((folder / "delta-report.json").read_text())

    def test_summary(self):
        report = self.report("<h3>Gemini Helium</h3><h3>v2.42.0</h3><p>New settings groups</p>"
                             "<p>Editor layout</p><h3>v2.40.1</h3><p>Old quota</p>")
        title, body = triage.issue(report)
        self.assertIn("v2.42.0", title)
        for item in ("v2.41.0 → v2.42.0", "Gemini Helium", "settings groups", "Swift", "KMP", "review both"):
            self.assertIn(item, body)
        self.assertNotIn("Old quota", body)
        self.assertNotIn("Editor layout", body)

    def test_guide_cache(self):
        with tempfile.TemporaryDirectory() as root:
            folder = Path(root)
            guide = "<main><p>Existing quota</p></main>"
            def fetch(url):
                return "<main><h2>v2.33.0</h2></main>" if "changelog" in url else guide
            for expected in (False, True):
                report = sync["run_sync"](folder, folder, mobile=True, line_cache=folder / "cache", fetch_fn=fetch)
                summaries = [item.summary for item in report.items]
                self.assertNotIn("Existing quota", summaries)
                self.assertEqual("New approval" in summaries, expected)
                guide = "<main><p>Existing quota</p><p>New approval</p></main>"

    def test_noise(self):
        self.assertIsNone(triage.issue(self.report("<h3>v2.42.0</h3><p>IDE window layout</p>")))

    @patch("upstream_triage.subprocess")
    def test_dedupe(self, gh):
        report = self.report("<h3>v2.42.0</h3><p>Quota update</p>")
        title, body = triage.issue(report)
        for state, previous, count in [("open", body, 0), ("closed", "", 0), ("open", "", 1)]:
            gh.reset_mock()
            gh.check_output.return_value = json.dumps([[dict(number=1, title=title, state=state, body=previous)]])
            triage.publish(report)
            self.assertEqual(gh.run.call_count, count)
