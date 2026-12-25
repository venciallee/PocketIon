import json
import runpy
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import upstream_design as design
import upstream_delivery as delivery
import upstream_tasks as queue
import upstream_triage as triage

HERE = Path(__file__).parent
rpc = runpy.run_path(str(HERE / "smoke-core-rpcs.py"))
sync = runpy.run_path(str(HERE / "sync-antigravity-docs.py"))


class SmokeTests(unittest.TestCase):
    def test_window(self):
        for version, expected in [(None, "verify_both_sides"), ("unknown", "verify_both_sides"),
                                  ("2.33.99", "require_desktop_upgrade"), ("2.34.0", "compatible"),
                                  ("v2.42.0", "compatible"), ("2.43.1", "compatible"),
                                  ("99.0.0", "compatible")]:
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
        for item in ("v2.41.0 → v2.42.0", "Gemini Helium", "settings groups", "Swift", "KMP", "Desktop RPC smoke"):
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

    @patch("upstream_triage.gh")
    @patch("upstream_triage.issues")
    def test_dedupe(self, issues, gh):
        report = self.report("<h3>v2.42.0</h3><p>Quota update</p>")
        title, body = triage.issue(report)
        issues.return_value = [dict(number=1, title=title, state="open", body=body + "\nManual notes")]
        triage.publish(report)
        issues.return_value[0]["state"] = "closed"
        triage.publish(report)
        report["detected_app_version"] = "v2.43.0"
        triage.publish(report)
        gh.assert_not_called()


class DeliveryTests(unittest.TestCase):
    def setUp(self):
        self.report = dict(stale_cdn_detected=False, detected_app_version="v2.42.0",
                           previous_app_version="v2.41.0", errors=[], items=[
                               dict(tier="tier1", source="changelog", summary="Quota API refresh"),
                               dict(tier="tier2", source="changelog", summary="Optional protocol schema")])
        title, body = triage.issue(self.report)
        self.issue = dict(title=title, body=body + "\nManual notes", number=7, state="open")
        self.first, self.second = queue.tasks(body)
        self.saved = []

        def save(issue, rows):
            if all(t.done for t in rows.values()):
                issue["state"] = "closed"
            issue["body"] = queue.replace_tasks(issue["body"], rows)
            self.saved.append(issue.copy())

        self.enterContext(patch("upstream_delivery.save", side_effect=save))
        self.enterContext(patch("upstream_delivery.issues", return_value=[self.issue]))
        self.pulls = self.enterContext(patch("upstream_delivery.open_prs", return_value={}))
        self.gh = self.enterContext(patch("upstream_delivery.gh", return_value="https://example.org/pull/21"))
        self.git = self.enterContext(patch("upstream_delivery.git", side_effect=self.command))
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.enterContext(patch("upstream_delivery.ROOT", self.root))
        self.enterContext(patch.dict("os.environ", GITHUB_RUN_ID="5", HAS_AGENT="true",
                                     GITHUB_OUTPUT=str(self.root / "output")))

    def command(self, *args):
        if args[0] in ("rev-parse", "ls-remote"):
            return "abc"
        if "--name-only" in args:
            return "shared/core-model/src/commonMain/Model.kt"
        if "ls-files" in args:
            return args[-1]
        return ""

    def publish(self, tier, decisions):
        (self.root / "result.json").write_text(json.dumps(decisions))
        delivery.publish(7, tier, list(decisions))

    def test_full_lifecycle(self):
        delivery.plan(0, "tier1")
        plan = json.loads((self.root / "plan.json").read_text())
        self.assertEqual(list(plan["items"]), [self.first])
        self.publish("tier1", {self.first: "change"})
        self.assertNotIn("--draft", self.gh.call_args.args)
        with self.assertRaises(ValueError):
            self.publish("tier1", {self.first: "change"})
        self.assertEqual(self.gh.call_count, 1)
        for status in ("CI failed", "CI passed · awaiting merge", "Merged abcd"):
            delivery.sync(self.issue, {}, {21: (status, status.startswith("Merged"))})
            self.assertIn(status, self.issue["body"])
            self.assertEqual(self.issue["state"], "open")
        self.publish("tier2", {self.second: "change"})
        self.assertIn("--draft", self.gh.call_args.args)
        delivery.sync(self.issue, {}, {21: ("Merged 1234", True)})
        self.assertEqual(self.issue["state"], "closed")
        self.assertIn("Manual notes", self.issue["body"])

    def test_existing_pr_and_abandonment(self):
        self.pulls.return_value = {17: {"head": {"ref": "feat/quota"}}}
        self.publish("tier1", {self.first: 17})
        self.gh.assert_not_called()
        self.git.assert_not_called()
        rows = delivery.sync(self.issue, {}, {17: ("Pending", False)})
        self.assertIn(self.first, delivery.pending(rows, "tier1"))

    def test_covered_and_uncertain(self):
        self.publish("tier1", {self.first: "shared/core-model/src/commonMain/Model.kt"})
        self.publish("tier2", {self.second: "review"})
        self.assertIn("Already covered", self.issue["body"])
        self.assertIn("Review", self.issue["body"])
        self.assertEqual(self.issue["state"], "open")
        self.gh.assert_not_called()

    def test_recover_after_interrupted_write(self):
        pulls = {42: {"user": {"login": queue.BOT}, "body": f"<!-- upstream:7 {self.first} -->"}}
        rows = delivery.sync(self.issue, pulls, {42: ("In progress", False)})
        self.assertFalse(delivery.pending(rows, "tier1"))

    def test_no_key(self):
        with patch.dict("os.environ", HAS_AGENT="false"), self.assertRaises(SystemExit):
            delivery.plan(0, "tier1")
        self.assertIn("Blocked", self.issue["body"])
        self.assertFalse((self.root / "plan.json").exists())

    def test_manual_waiver_and_rescan(self):
        self.issue["body"] = self.issue["body"].replace("- [ ]", "- [x]", 1)
        self.report["items"].append(dict(tier="tier1", source="changelog", summary="New approval"))
        with patch("upstream_triage.issues", return_value=[self.issue]), patch("upstream_triage.save", delivery.save):
            triage.publish(self.report)
        self.assertIn("Manual notes", self.issue["body"])
        self.assertTrue(queue.tasks(self.issue["body"])[self.first].done)
        self.assertEqual(len(queue.tasks(self.issue["body"])), 3)

    def test_checks(self):
        pr = dict(state="OPEN", isDraft=False, statusCheckRollup=[])
        for conclusion, label in [(None, "In progress"), ("FAILURE", "CI failed"), ("SUCCESS", "CI passed")]:
            pr["statusCheckRollup"] = [{"conclusion": conclusion}]
            self.assertIn(label, delivery.lifecycle(pr)[0])
        self.assertEqual(delivery.lifecycle(dict(state="CLOSED")), ("Pending", False))
        self.assertTrue(delivery.lifecycle(dict(state="MERGED", mergeCommit={"oid": "abc"}))[1])

    def test_publication_guard(self):
        for path in (".github/workflows/job.yml", "apps/android/app/src/main/ui/View.kt",
                     "apps/ios/SharedUI/View.swift", "shared/core/src/../bad.kt", "scripts/verify.py"):
            with self.assertRaises(ValueError):
                delivery.check_paths([path])
        with self.assertRaises(ValueError):
            self.publish("tier1", {self.second: "change"})
        self.git.assert_not_called()

    def test_snapshot_blocks_concurrent_work(self):
        delivery.plan(0, "tier1")
        output = dict(line.split("=", 1) for line in (self.root / "output").read_text().splitlines())
        self.pulls.return_value = {99: {"head": {"ref": "feat/model", "sha": "abcdef"}}}
        with patch.dict("os.environ", SNAPSHOT=output["snapshot"]), self.assertRaises(ValueError):
            self.publish("tier1", {self.first: "change"})
        self.git.assert_not_called()
        self.gh.assert_not_called()

    def test_open_tier_blocks_second_agent(self):
        self.pulls.return_value = {21: {"user": {"login": queue.BOT}, "head": {"ref": "codex/upstream-7-tier1-5"}}}
        delivery.plan(7, "tier1")
        self.assertFalse((self.root / "plan.json").exists())

    @patch("upstream_tasks.api")
    @patch("upstream_tasks.gh")
    def test_manual_close_and_stale_write(self, gh, api):
        self.issue["body"] = self.issue["body"].replace("- [ ]", "- [x]")
        rows = queue.tasks(self.issue["body"])
        gh.return_value = json.dumps({**self.issue, "body": "new notes"})
        with self.assertRaises(RuntimeError):
            queue.save(self.issue, rows)
        api.assert_not_called()
        gh.return_value = json.dumps(self.issue)
        queue.save(self.issue, rows)
        api.assert_called_once_with("issues/7", state="closed")


class DesignTests(unittest.TestCase):
    def setUp(self):
        self.report = dict(stale_cdn_detected=False, detected_app_version="v2.42.0",
                           previous_app_version="v2.41.0", errors=[], items=[
                               dict(tier="tier1", source="changelog", summary="Automation cards"),
                               dict(tier="tier2", source="changelog", summary="Settings groups"),
                               dict(tier="tier1", source="changelog", summary="Quota RPC")])
        title, body = triage.issue(self.report)
        self.issue = dict(title=title, body=body + "\nLocal design notes", number=8, state="open")
        self.card, self.settings, self.rpc = queue.tasks(body)
        self.comments = []
        self.enterContext(patch.dict("os.environ", GITHUB_REPOSITORY_OWNER="dev"))
        self.enterContext(patch("upstream_delivery.api", return_value=self.comments))
        self.gh = self.enterContext(patch("upstream_delivery.gh"))
        self.enterContext(patch("upstream_delivery.save", side_effect=lambda i, r:
                                i.update(body=queue.replace_tasks(i["body"], r))))
        self.pr = dict(user={"login": "dev"}, head={"ref": f"design/8-{self.card}"},
                       state="open", draft=False, body="")

    def command(self, action, key, user="dev"):
        self.comments.append({"user": {"login": user}, "body": f"/design {action} {key}\nDesign notes"})

    def sync(self, status="In progress", done=False):
        return delivery.sync(self.issue, {21: self.pr}, {21: (status, done)}, reconcile=True)

    def test_offline_brief_and_routing(self):
        body = self.issue["body"]
        for text in ("Claude Design", "Automation cards", "Settings groups", "AutomationsScreen.kt",
                     "AutomationsViewController.swift", "dark mode", "iOS and Android"):
            self.assertIn(text, body)
        rows = queue.tasks(body)
        self.assertEqual(list(delivery.pending(rows, "tier1")), [self.rpc])
        self.assertFalse(delivery.pending(rows, "tier2"))
        self.assertEqual(queue.design_labels(rows), {"design-needed", "manual-implementation"})
        self.assertEqual(body, queue.replace_tasks(body, rows))
        for text in ("RPC approval dialog", "Model picker", "New behavior", "Quota refresh button",
                     "New model with swipe actions", "New thinking level selector"):
            self.assertTrue(design.requires_design(text))
        self.assertEqual(triage.tier("New swipe gesture"), "tier2")
        for text in ("Gemini Helium", "New model", "Protobuf field", "Quota API", "Thinking depth"):
            self.assertFalse(design.requires_design(text))

    def test_block_then_confirm_and_merge(self):
        self.command("approve", self.card, "other")
        rows = self.sync()
        self.gh.assert_called_once_with("pr", "ready", 21, "--undo")
        self.assertIn("design-needed", rows[self.card].status)
        self.command("review", self.card)
        self.assertIn("design-review", self.sync()[self.card].status)
        self.command("approve", self.card)
        rows = self.sync("CI failed")
        self.assertIn("PR #21 · design-approved · CI failed", rows[self.card].status)
        self.assertIn("design-needed", rows[self.settings].status)
        self.assertEqual(list(delivery.pending(rows, "tier1")), [self.rpc])
        rows = self.sync("Merged 1234", True)
        self.assertTrue(rows[self.card].done)
        self.assertFalse(rows[self.settings].done)
        self.assertIn("Local design notes", self.issue["body"])
        self.assertEqual(self.gh.call_count, 1)

    def test_multi_task_reference_revocation_and_close(self):
        self.pr.update(head={"ref": "feat/mobile"}, body=f"Upstream: #8 {self.settings} {self.card}")
        for key in (self.card, self.settings):
            self.command("approve", key)
        self.sync()
        self.gh.assert_not_called()
        self.command("needed", self.settings)
        self.sync()
        self.gh.assert_called_once()
        rows = self.sync("Pending")
        self.assertEqual(rows[self.card].status, "design-approved")
        self.assertEqual(rows[self.settings].status, "design-needed")
        self.assertFalse(delivery.pending(rows, "tier2"))
        self.assertEqual(list(delivery.pending(rows, "tier1")), [self.rpc])

    def test_unapproved_merge_stays_open(self):
        self.pr["state"] = "closed"
        row = self.sync("Merged 1234", True)[self.card]
        self.assertFalse(row.done)
        self.assertIn("missing owner confirmation", row.status)

    def test_push_to_main_records_a_pr_merged_before_any_refresh(self):
        self.command("approve", self.card)
        repo = {"id": 1}
        merged = {**self.pr, "number": 21, "state": "closed", "base": {"ref": "main", "repo": repo},
                  "head": {**self.pr["head"], "repo": repo}}
        fork = {**merged, "number": 22, "head": {"ref": f"design/8-{self.settings}", "repo": {"id": 2}}}
        self.gh.return_value = json.dumps(dict(state="MERGED", isDraft=False, statusCheckRollup=[],
                                               mergeCommit={"oid": "1234567890abcdef"}))
        replies = {"commits/abc/pulls": [merged, fork], "issues/8/comments?per_page=100": self.comments}
        with patch("upstream_delivery.issues", return_value=[self.issue]), \
                patch("upstream_delivery.open_prs", return_value={}), \
                patch("upstream_delivery.api", side_effect=replies.__getitem__), \
                patch.dict("os.environ", GITHUB_EVENT_NAME="push", GITHUB_SHA="abc"):
            delivery.plan(0, "sync")
        rows = queue.tasks(self.issue["body"])
        self.assertTrue(rows[self.card].done)
        self.assertIn("PR #21 · design-approved · Merged 1234567890", rows[self.card].status)
        self.assertEqual(rows[self.settings].status, "design-needed")

    def test_no_guessing_or_bot_claims(self):
        self.pr.update(head={"ref": "feat/chat"}, body=f"Refs #8\nUpstream: #9 {self.card}")
        self.assertEqual(self.sync()[self.card].status, "design-needed")
        self.pr.update(user={"login": queue.BOT}, body=f"<!-- upstream:8 {self.card} -->")
        self.assertEqual(self.sync()[self.card].status, "design-needed")
        self.gh.assert_not_called()

    def test_approved_tasks_cannot_be_published_by_agent(self):
        self.command("approve", self.card)
        with patch("upstream_delivery.issues", return_value=[self.issue]), \
                patch("upstream_delivery.open_prs", return_value={}), \
                tempfile.TemporaryDirectory() as root, patch("upstream_delivery.ROOT", Path(root)):
            delivery.sync(self.issue, {}, {})
            Path(root, "result.json").write_text(json.dumps({self.card: "change"}))
            with self.assertRaises(ValueError):
                delivery.publish(8, "tier1", [self.card])
            self.gh.assert_not_called()

    def test_group_similar_briefs_but_approve_individually(self):
        rows = queue.tasks(self.issue["body"])
        added = queue.Task.new(dict(tier="tier1", source="changelog", summary="Automation status card"))
        rows[added.key] = added
        brief = design.brief(rows)
        self.assertEqual(brief.count("Show task progress"), 1)
        self.assertIn(self.card, brief)
        self.assertIn(added.key, brief)
        self.assertNotIn(self.rpc, brief)

    @patch("upstream_tasks.gh")
    @patch("upstream_tasks.api")
    def test_labels_preserve_unrelated_labels(self, api, gh):
        self.issue["labels"] = [{"name": queue.LABEL}, {"name": "custom"}]
        gh.return_value = json.dumps(self.issue)
        rows = queue.tasks(self.issue["body"])
        rows[self.settings].status = "design-approved"
        queue.save(self.issue, rows)
        self.assertEqual(set(api.call_args.kwargs["labels"]),
                         {queue.LABEL, "custom", "design-needed", "design-approved", "manual-implementation"})


class UpstreamRpcCatalogSyncTests(unittest.TestCase):
    def test_sync_script_self_test_and_live_catalog_version(self):
        import importlib.util
        import sys

        script_path = Path(__file__).resolve().parent / "sync-upstream-rpc-catalog.py"
        spec = importlib.util.spec_from_file_location("sync_upstream_rpc_catalog", script_path)
        assert spec and spec.loader
        mod = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = mod
        try:
            spec.loader.exec_module(mod)
        finally:
            sys.modules.pop(spec.name, None)

        self.assertEqual(mod.run_self_test(), 0)

        catalog = json.loads((Path(__file__).resolve().parents[1] / "specs/upstream-rpc-catalog.json").read_text())
        parsed = mod.parse_semver(catalog["upstreamWebVersion"])
        self.assertIsNotNone(parsed)
        self.assertGreaterEqual(parsed, (2, 42, 0))
        ls_methods = set(catalog["services"][mod.LS_SERVICE])
        self.assertIn("GetUserQuotaSummary", ls_methods)
        self.assertIn("CancelAgentTurn", ls_methods)
        deprecated = catalog.get("deprecatedUpstreamMethods", {})
        self.assertIsInstance(deprecated, dict)
        self.assertEqual(ls_methods & set(deprecated.keys()), set())
