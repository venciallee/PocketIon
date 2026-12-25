import Foundation
import Testing
@testable import AntigravityData

private let epoch = Date(timeIntervalSince1970: 0)
private let now = Date(timeIntervalSince1970: 1_773_135_000) // Tue 10 Mar 2026, 09:30 UTC
private let utc = TimeZone(identifier: "UTC")!

/// What an older app stored: `value` with some keys taken out and others put in.
private func stored<T: Codable>(_ value: T, without: [String] = [], with: [String: Any] = [:]) throws -> T {
    let data = try JSONEncoder().encode(value)
    var object = try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
    without.forEach { object[$0] = nil }
    object.merge(with) { $1 }
    return try JSONDecoder().decode(T.self, from: JSONSerialization.data(withJSONObject: object))
}

private func summary(_ id: String = "c1", at date: Date = now, isCloud: Bool = false) -> CascadeSummary {
    CascadeSummary(
        cascadeId: id, title: "Add a test", projectSlug: "demo", workspaceUri: "file:///demo",
        status: .done, stepCount: 3, updatedAt: date, isCloud: isCloud
    )
}

@Suite("A time is kept as a time")
struct StoredTimesTests {
    @Test("What an older app stored opens with its text and without it")
    func oldTexts() throws {
        let conversation = summary()
        #expect(try stored(conversation) == conversation)
        #expect(try stored(conversation, with: ["relativeTimeLabel": "3w"]) == conversation)

        let run = AutomationRunRecord(id: "r1", status: .succeeded, summaryText: "Done")
        #expect(try stored(run) == run)
        #expect(try stored(run, with: ["relativeTimeLabel": "Succeeded · 22h ago"]) == run)
        #expect(try stored(run, with: ["relativeTimeLabel": "Succeeded · 22h ago"]).at == nil)

        let item = AutomationItem(
            id: "a1", title: "Nightly", projectSlug: "demo", scheduleSummary: "Daily", section: .scheduled,
            nextRunText: "Tonight", lastRunText: "Active", recentRuns: [run]
        )
        #expect(try stored(item) == item)
        #expect(try stored(item, without: ["lastRunAt"]).lastRunAt == nil)

        var approval = WatchVerificationFixtures.makePendingApproval()
        approval.relativeTimeLabel = "2m ago"
        #expect(try stored(approval) == approval)
        #expect(try stored(approval, without: ["relativeTimeLabel"]).relativeTimeLabel == "")
    }

    @Test("A conversation without a time shows none, neither 1970 nor now")
    func missingTime() throws {
        let decoded = try stored(summary(), without: ["updatedAt"])
        #expect(decoded.updatedAt == epoch)
        for style in [PocketIonTime.Style.row, .line, .voice] {
            #expect(PocketIonTime.agoOrNil(decoded.updatedAt, now: now, style: style, .english) == nil)
        }
    }

    @Test("A row that comes without a time keeps the time that is known")
    func keepsKnownTime() {
        var row = summary(at: epoch)
        row.keepTime(of: summary(at: now))
        #expect(row.updatedAt == now)

        var newer = summary(at: now)
        newer.keepTime(of: summary(at: now.addingTimeInterval(-60)))
        #expect(newer.updatedAt == now)
    }

    @Test("A Cloud conversation without a time doesn't decide how far a page goes back")
    @MainActor
    func oldestCloudConversation() {
        let hourAgo = now.addingTimeInterval(-3_600)
        let page = [
            summary("no-time", at: epoch, isCloud: true),
            summary("new", at: now, isCloud: true),
            summary("old", at: hourAgo, isCloud: true),
            summary("local", at: hourAgo.addingTimeInterval(-60))
        ]
        #expect(AntigravitySessionStore.oldestCloudDate(in: page) == hourAgo)
        #expect(AntigravitySessionStore.oldestCloudDate(in: [page[0]]) == nil)
    }

    @Test("A document has the time of the step that wrote it, or none")
    func documentTimes() throws {
        let document = ArtifactSnapshot(
            artifactPath: "/demo/plan.md", title: "Plan", summary: "", kind: .implementationPlan, content: "# Plan", updatedAt: now
        )
        #expect(try stored(document, without: ["updatedAt"]).updatedAt == epoch)

        func step(_ index: Int, _ date: Date) -> CascadeStep {
            CascadeStep(
                cascadeId: "c1", stepIndex: index, type: .codeAction, status: .done, createdAt: date,
                codeAction: CodeActionPayload(
                    targetFileUri: "/Users/dev/.gemini/antigravity/brain/c1/implementation_plan.md",
                    description: "Writes the plan", additions: 1, deletions: 0, isArtifactFile: true
                )
            )
        }
        let steps = [step(1, now.addingTimeInterval(-300)), step(2, now)]
        let written = try #require(ArtifactSnapshot.synthesizeFromSteps(steps).first)
        #expect(written.updatedAt == now)

        var remote = written
        remote.updatedAt = epoch
        #expect(ArtifactSnapshot.mergeUserVisible(remote: [remote], steps: steps).first?.updatedAt == now)
    }

    @Test("The words about the last run are in the app's language")
    func lastRunWords() {
        func words(_ text: String, _ language: AppLanguage) -> String {
            AutomationItem(
                id: "a1", title: "Nightly", projectSlug: "demo", scheduleSummary: "Daily", section: .alwaysOn,
                nextRunText: "", lastRunText: text
            ).localizedLastRunText(for: language)
        }
        #expect(["Ran", "Paused", "Created", "Resumed", "Triggered", "Succeeded", "Failed"].map { words($0, .zhHans) }
            == ["已运行", "已暂停", "已创建", "已恢复", "已触发", "成功", "失败"])
        #expect(words("Succeeded", .english) == "Succeeded")
        #expect(words("Sidecar is disabled", .zhHans) == "Sidecar is disabled")
    }
}

@Suite("Clocks and durations are written the same way everywhere")
struct DurationTextTests {
    private func task(_ status: CortexStepStatus, ms: Int? = nil, label: String? = nil) -> ConversationActivityTask {
        ConversationActivityTask(
            id: "t", kind: .shell, title: "swift test", status: status, durationLabel: label, durationMs: ms
        )
    }

    @Test("A task counts while it runs and says how long it took when it is over")
    func tasks() {
        #expect(task(.inProgress, ms: 42_300).durationText(for: .english) == "0:42")
        #expect(task(.done, ms: 42_300).durationText(for: .english) == "42s")
        #expect(task(.done, ms: 42_300).durationText(for: .zhHans) == "42 秒")
        #expect(task(.done, ms: 3_840_000).durationText(for: .english) == "1h 4m")
        #expect(task(.inProgress, label: " 4/7 ").durationText(for: .english) == "4/7")
        #expect(task(.done, ms: 0, label: "2m").durationText(for: .zhHans) == "2m")
        #expect(task(.done, label: " ").durationText(for: .english) == nil)
    }

    @Test("The folded line of a turn uses the same words")
    func foldedTurn() {
        func title(_ seconds: Int, isChinese: Bool) -> String {
            CascadeEvidenceGroupMetadata.empty
                .formatFoldTitle(resolvedOutcome: .completed, durationSeconds: seconds, isChinese: isChinese)
        }
        #expect(title(3_840, isChinese: false) == "Worked for 1h 4m")
        #expect(title(3_840, isChinese: true) == "工作了 1 小时 4 分钟")
        #expect(title(42, isChinese: false) == "Worked for 42s")
        #expect(title(42, isChinese: true) == "工作了 42 秒")
    }

    @Test("A clock goes past an hour, on the live card too")
    func clocks() {
        #expect([42, 372, 3_849].map(PocketIonTime.clock) == ["0:42", "6:12", "1:04:09"])

        let start = now.addingTimeInterval(-3_849)
        let card = AntigravityActivityAttributes.ContentState(
            statusRaw: "CORTEX_STEP_STATUS_IN_PROGRESS",
            currentStepIndex: 1,
            totalSteps: 3,
            activeToolAction: "swift test",
            elapsedSeconds: 60,
            startedAt: start,
            topAgents: [
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "c1", title: "Add a test", subtitle: "demo-mac", phase: .running, trailingLabel: "1:00", startedAt: start
                )
            ]
        ).stoppingClocks(at: now)
        #expect(card.formattedElapsed == "1:04:09")
        #expect(card.topAgents?.first?.trailingLabel == "1:04:09")
    }

    @Test("A mentioned conversation shows its project and its time, or the one that is known")
    func mentions() {
        func line(_ project: String, _ date: Date?) -> String {
            ContextCandidateItem(
                id: "conv:c1", category: .mentions, title: "Add a test", subtitle: project, chipLabel: "Add a test", updatedAt: date
            ).subtitleText(now: now, timeZone: utc, .english)
        }
        let twoHoursAgo = now.addingTimeInterval(-7_200)
        #expect(line("ledger-svc", twoHoursAgo) == "ledger-svc · 2h ago")
        #expect(line("ledger-svc", nil) == "ledger-svc")
        #expect(line("ledger-svc", epoch) == "ledger-svc")
        #expect(line("", twoHoursAgo) == "2h ago")
        #expect(line("", nil) == "")
    }
}

@Suite("A widget's time belongs to its entry")
struct WidgetTimeTests {
    @Test("Each entry says how long ago it was at its own minute")
    func countsByEntry() {
        let wentAway = now.addingTimeInterval(-240)
        let dates = WidgetTime.entryDates(from: now, to: now.addingTimeInterval(900))
        #expect(dates.count == 15)
        #expect(dates.last == now.addingTimeInterval(840))
        let lines = dates.map { WidgetTime.line("demo-mac offline", since: wentAway, at: $0, timeZone: utc, .english) }
        #expect(lines.first == "demo-mac offline · 4m ago")
        #expect(lines[1] == "demo-mac offline · 5m ago")
        #expect(lines.last == "demo-mac offline · 18m ago")
        #expect(WidgetTime.line("demo-mac 离线", since: wentAway, at: now, timeZone: utc, .zhHans) == "demo-mac 离线 · 4 分钟前")
        #expect(WidgetTime.line("No network", since: wentAway, at: now, timeZone: utc, style: .voice, .english)
            == "No network · 4 minutes ago")
    }

    @Test("Without a time there are only the words, and one entry when there is nothing to count")
    func withoutTime() {
        for missing in [nil, epoch, now.addingTimeInterval(61)] {
            #expect(WidgetTime.line("demo-mac offline", since: missing, at: now, timeZone: utc, .english) == "demo-mac offline")
        }
        #expect(WidgetTime.entryDates(from: now, to: now) == [now])
    }

    @Test("The Watch says how old its data is")
    func watchAge() {
        let snapshot = WatchVerificationFixtures.makeSnapshot(for: .sessions, ageMinutes: 8, now: now)
        #expect(snapshot.cachedAgeLabel(now: now, timeZone: utc) == "8m ago")
        #expect(snapshot.cachedAgeLabel(now: now.addingTimeInterval(60), timeZone: utc) == "9m ago")
        #expect(snapshot.cachedAgeLabel(now: now, timeZone: utc, style: .voice) == "8 minutes ago")
        var unknown = snapshot
        unknown.generatedAt = epoch
        #expect(unknown.cachedAgeLabel(now: now, timeZone: utc) == nil)
    }
}

/// A clock, a time zone and a minute that only pass when the test says so.
@MainActor
private final class HandClock {
    var date = now
    var zone = utc
    private(set) var sleeps: [TimeInterval] = []
    private var sleeper: CheckedContinuation<Void, Error>?

    func makePage() -> PageNow {
        PageNow(
            clock: { self.date },
            timeZone: { self.zone },
            sleep: { try await self.sleep($0) }
        )
    }

    private func sleep(_ seconds: TimeInterval) async throws {
        sleeps.append(seconds)
        try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { sleeper = $0 }
        } onCancel: {
            Task { @MainActor in self.wake(throwing: CancellationError()) }
        }
    }

    private func wake(throwing error: Error? = nil) {
        let waiting = sleeper
        sleeper = nil
        if let error { waiting?.resume(throwing: error) } else { waiting?.resume() }
    }

    func settle(until done: () -> Bool) async {
        for _ in 0..<1_000 where !done() { await Task.yield() }
    }

    /// One minute passes. Returns when the page sleeps again.
    func passMinute() async {
        await settle { self.sleeper != nil }
        date += 60
        let count = sleeps.count
        wake()
        await settle { self.sleeps.count > count && self.sleeper != nil }
    }
}

@Suite("One clock for a page")
@MainActor
struct PageNowTests {
    @Test("A row that said now says 1m a minute later, without a sync")
    func countsOn() async {
        let clock = HandClock()
        let page = clock.makePage()
        let updated = clock.date
        page.start()
        page.start()
        #expect(page.ago(updated, .row, .english) == "now")
        await clock.passMinute()
        #expect(page.ago(updated, .row, .english) == "1m")
        #expect(page.ago(updated, .line, .zhHans) == "1 分钟前")
        #expect(page.ago(updated, .voice, .english) == "1 minute ago")
        #expect(clock.sleeps == [60, 60])
        page.stop()
    }

    @Test("It stands still while the page is away and is right at once when it is back")
    func standsStill() async {
        let clock = HandClock()
        let page = clock.makePage()
        let updated = clock.date
        page.start()
        await clock.settle { !clock.sleeps.isEmpty }
        page.stop()
        clock.date += 300
        await clock.settle { false }
        #expect(clock.sleeps.count == 1)
        #expect(page.ago(updated, .row, .english) == "now")
        page.start()
        #expect(page.ago(updated, .row, .english) == "5m")
        page.stop()
    }

    @Test("Another clock or time zone counts from the next minute")
    func followsThePhone() async throws {
        let clock = HandClock()
        let page = clock.makePage()
        let updated = now.addingTimeInterval(-9.5 * 3_600 - 60)
        page.start()
        #expect(page.ago(updated, .row, .english) == "9h")
        clock.zone = try #require(TimeZone(identifier: "Asia/Shanghai"))
        clock.date += 3 * 86_400
        await clock.passMinute()
        #expect(page.timeZone.identifier == "Asia/Shanghai")
        #expect(page.ago(updated, .row, .english) == "3d")
        page.stop()
    }

    @Test("A new day is used at once, but not by a page that is away")
    func followsANewDay() async {
        let clock = HandClock()
        let page = clock.makePage()
        let updated = clock.date
        page.start()
        clock.date += 2 * 86_400
        page.clockChanged()
        #expect(page.ago(updated, .row, .english) == "2d")
        page.stop()
        clock.date += 86_400
        page.clockChanged()
        #expect(page.ago(updated, .row, .english) == "2d")
    }

    @Test("The phone's own notice about a new time zone is used at once")
    func followsTheNotice() async throws {
        let clock = HandClock()
        let page = clock.makePage()
        page.start()
        clock.zone = try #require(TimeZone(identifier: "Asia/Shanghai"))
        clock.date += 120
        NotificationCenter.default.post(name: .NSSystemTimeZoneDidChange, object: nil)
        for _ in 0..<200 where page.timeZone == utc { try await Task.sleep(for: .milliseconds(5)) }
        #expect(page.timeZone.identifier == "Asia/Shanghai")
        #expect(page.now == now.addingTimeInterval(120))
        page.stop()
        clock.date += 120
        NotificationCenter.default.post(name: .NSSystemTimeZoneDidChange, object: nil)
        try await Task.sleep(for: .milliseconds(30))
        #expect(page.now == now.addingTimeInterval(120))
    }

    @Test("What happened since the last minute is new, and what has no time shows nothing")
    func newerThanThePage() {
        let clock = HandClock()
        let page = clock.makePage()
        clock.date += 59
        #expect(page.ago(clock.date, .row, .english) == "now")
        for missing in [nil, epoch, clock.date.addingTimeInterval(120)] {
            #expect(page.ago(missing, .row, .english) == nil)
        }
    }
}
