import Foundation
import Testing
@testable import AntigravityData

@Suite("Automations that a reply names")
struct AutomationMentionsTests {
    private let standup = AutomationItem(
        id: "auto-standup", title: "Daily standup digest", projectSlug: "", scheduleSummary: "", section: .scheduled,
        nextRunText: "", lastRunText: ""
    )

    @Test("There is one card for each automation: under the first reply that names it")
    func oneCard() {
        let steps = [
            reply("I set up Daily standup digest.", 1),
            reply("Daily standup digest runs at nine.", 3),
        ]
        let cards = steps.map { step in
            AutomationMentions.newlyNamed(
                in: step.finalReplyText ?? "", stepIndex: step.stepIndex, automations: [standup],
                originInstanceUuid: "mac-a", activeInstanceUuid: "mac-a", steps: { steps }
            ).map(\.id)
        }
        #expect(cards == [["auto-standup"], []])
    }

    @Test("What the user or a tool said doesn't take the card away from the reply")
    func onlyRepliesCount() {
        let asked = CascadeStep(cascadeId: "cas", stepIndex: 0, type: .userInput, status: .done)
        let steps = [asked, reply("Daily standup digest is on.", 1)]
        let named = AutomationMentions.newlyNamed(
            in: "Daily standup digest is on.", stepIndex: 1, automations: [standup],
            originInstanceUuid: "mac-a", activeInstanceUuid: "mac-a", steps: { steps }
        )
        #expect(named.map(\.id) == ["auto-standup"])
    }

    @Test("A reply speaks of the automation on its own computer, also when another one has the same")
    func itsOwnComputer() {
        // The configuration was copied, so id and title are the same. The other computer is first in the list.
        let there = item("auto-new", "Nightly changelog", "mac-b")
        let sameName = item("auto-other", "Nightly changelog", "mac-b")
        let here = item("auto-new", "Nightly changelog", "mac-a")
        let prose = "I set up Nightly changelog."

        func named(_ items: [AutomationItem], on computer: String, active: String) -> [AutomationItem] {
            AutomationMentions.named(in: prose, from: items, originInstanceUuid: computer, activeInstanceUuid: active)
        }
        #expect(named([there, sameName, here], on: "mac-a", active: "mac-b") == [here])
        #expect(named([there, sameName, here], on: "mac-b", active: "mac-a") == [there, sameName])
        #expect(named([there, sameName], on: "mac-a", active: "mac-b").isEmpty)

        let step = reply(prose, 1)
        let cards = AutomationMentions.newlyNamed(
            in: prose, stepIndex: 1, automations: [there, sameName, here],
            originInstanceUuid: "mac-a", activeInstanceUuid: "mac-b", steps: { [step] }
        )
        #expect(cards == [here])
    }

    @Test("Without a computer it is the active one")
    func noComputer() {
        let unnamed = item("auto-new", "Nightly changelog", nil)
        let far = item("auto-new", "Nightly changelog", "mac-b")
        func named(_ items: [AutomationItem], on computer: String?) -> [AutomationItem] {
            AutomationMentions.named(
                in: "Nightly changelog is on.", from: items, originInstanceUuid: computer, activeInstanceUuid: "mac-a"
            )
        }
        #expect(named([far, unnamed], on: "mac-a") == [unnamed])
        #expect(named([far, unnamed], on: "") == [unnamed])
        #expect(named([far, unnamed], on: nil) == [unnamed])
        #expect(named([unnamed], on: "mac-b").isEmpty)
    }

    @Test("A name inside another word is not named", arguments: [
        ("The files are synchronized.", false),
        ("I ran the async job.", false),
        ("Resync done, then Sync ran.", true),
        ("`Sync` runs at nine.", true),
        ("已创建Sync自动化", true),
    ])
    func wholeWords(_ prose: String, _ isNamed: Bool) {
        let sync = AutomationItem(
            id: "auto-1", title: "Sync", projectSlug: "", scheduleSummary: "", section: .scheduled, nextRunText: "", lastRunText: ""
        )
        #expect(AutomationMentions.allNamed(in: prose, from: [sync]).isEmpty != isNamed)
    }

    @Test("Words for something that runs by itself, in both languages", arguments: [
        ("I created an automation for you.", true),
        ("It runs every weekday at 9:00.", true),
        ("Runs every 30 minutes.", true),
        ("已创建自动化，每天 9 点运行。", true),
        ("I fixed every test in the module.", false),
        ("The build is green.", false),
        ("构建已通过。", false),
    ])
    func words(_ prose: String, _ speaksOfOne: Bool) {
        #expect(AutomationMentions.speaksOfOne(prose) == speaksOfOne)
    }

    private func item(_ id: String, _ title: String, _ computer: String?) -> AutomationItem {
        AutomationItem(
            id: id, title: title, projectSlug: "", scheduleSummary: "", section: .scheduled, nextRunText: "", lastRunText: "",
            originInstanceUuid: computer
        )
    }

    private func reply(_ text: String, _ index: Int) -> CascadeStep {
        CascadeStep(
            cascadeId: "cas", stepIndex: index, type: .plannerResponse, status: .done,
            plannerResponse: PlannerResponsePayload(response: text)
        )
    }
}

@Suite("Asking the computer for an automation that a reply names")
@MainActor
struct NamedAutomationsRequestTests {
    private static let host = "host-named"
    private static let other = "host-other"
    private static let made = item("auto-new", "Nightly changelog", host: host)

    @Test("An automation nobody knows is asked for once, and the page's other automations stay")
    func asksOnce() async {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: [Self.made]))])
        let store = makeStore(engine, automations: [Self.item("auto-far", "Far away", host: Self.other)])
        say("I created the automation Nightly changelog.", in: store)

        await store.readAutomationsNamedInReplies()
        await store.readAutomationsNamedInReplies()

        #expect(engine.loadTargets == [Self.host])
        #expect(engine.userWaits == [false])
        #expect(Set(store.automations.map(\.id)) == ["auto-far", "auto-new"])
        #expect(store.currentActionFeedback == nil)
    }

    @Test("Not while the turn goes on, and not for a reply that speaks of nothing that repeats")
    func onlyFinishedReplies() async {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: [Self.made]))])
        let store = makeStore(engine)
        say("The build is green.", in: store)
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets.isEmpty)

        say("I am creating an automation", in: store, status: .inProgress)
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets.isEmpty)

        say("I created the automation Nightly changelog.", in: store)
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets.count == 1)
    }

    @Test("Not while the computer is away; once it is back it is asked")
    func waitsForTheComputer() async {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: [Self.made]))])
        let store = makeStore(engine)
        say("I created the automation Nightly changelog.", in: store)
        store.isDeviceNetworkReachable = false
        let away = store.namedAutomationsLook
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets.isEmpty)

        store.isDeviceNetworkReachable = true
        #expect(store.namedAutomationsLook != away)
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets.count == 1)
    }

    @Test("A computer that turns out to be offline is asked again later, without a message")
    func offlineAnswer() async {
        let gone = UnavailableAutomationHost(instanceUuid: Self.host, name: "Demo", isOffline: true)
        let engine = AutomationEngineDouble(listOutcomes: [
            .success(AutomationListResult(items: [], unavailableHosts: [gone])),
            .success(AutomationListResult(items: [Self.made])),
        ])
        let store = makeStore(engine)
        say("I created the automation Nightly changelog.", in: store)
        await store.readAutomationsNamedInReplies()
        #expect(store.automations.isEmpty)
        #expect(store.currentActionFeedback == nil)

        await store.readAutomationsNamedInReplies()
        #expect(store.automations.map(\.id) == ["auto-new"])
    }

    @Test("A late automation error stays out of the next chat")
    func switchedChat() async {
        let engine = AutomationEngineDouble(listOutcomes: [.failure(AntigravityRPCError.httpError(statusCode: 504, body: "timeout"))])
        let store = makeStore(engine)
        say("I created the automation Nightly changelog.", in: store)
        engine.beforeAnswer = { @MainActor in store.activeCascadeId = "other" }
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets == [Self.host])
        #expect(store.currentActionFeedback == nil)
    }

    @Test("An answer that fails is said once and not tried again by itself")
    func failure() async {
        let engine = AutomationEngineDouble(listOutcomes: [.failure(AntigravityRPCError.httpError(statusCode: 500, body: "internal"))])
        let store = makeStore(engine)
        say("I created the automation Nightly changelog.", in: store)
        await store.readAutomationsNamedInReplies()
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets.count == 1)
        #expect(store.currentActionFeedback?.textEn == PocketIonWords.couldnt("load automations", .english))
        #expect(store.currentActionFeedback?.action != nil)
    }

    @Test("Retry while the phone is offline says it again; once it is online the computer is asked, as somebody waits")
    func retryWhileAway() async throws {
        let engine = AutomationEngineDouble(listOutcomes: [
            .failure(AntigravityRPCError.httpError(statusCode: 500, body: "internal")),
            .success(AutomationListResult(items: [Self.made])),
        ])
        let store = makeStore(engine)
        say("I created the automation Nightly changelog.", in: store)
        await store.readAutomationsNamedInReplies()
        let first = try #require(store.currentActionFeedback)

        store.isDeviceNetworkReachable = false
        store.invokeCurrentActionFeedbackAction()
        try await until { store.currentActionFeedback != nil && store.currentActionFeedback?.id != first.id }
        #expect(store.currentActionFeedback?.textEn == first.textEn)
        #expect(engine.loadTargets.count == 1)

        store.isDeviceNetworkReachable = true
        store.invokeCurrentActionFeedbackAction()
        try await until { !store.automations.isEmpty }
        #expect(engine.userWaits == [false, true])
    }

    @Test("One that is known from a list older than the reply is asked for; after a newer list it isn't")
    func oldList() async {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: [Self.made]))])
        let store = makeStore(engine, automations: [Self.made])
        let said = Date()
        store.lastAutomationsSyncAt = said.addingTimeInterval(3600)
        say("Nightly changelog is on.", in: store, at: said)
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets.isEmpty)

        store.lastAutomationsSyncAt = said.addingTimeInterval(-3600)
        say("Nightly changelog now also runs on Sunday.", in: store, index: 3, at: said)
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets.count == 1)
    }

    @Test("When the list loses the automations of a computer, a reply there asks for them again")
    func asksAgainAfterTheListLostThem() async {
        let there = Self.item("auto-far", "Far away", host: Self.other)
        let engine = AutomationEngineDouble(listOutcomes: [
            .success(AutomationListResult(items: [Self.made])),
            .success(AutomationListResult(items: [there])),
            .success(AutomationListResult(items: [Self.made])),
        ])
        let store = makeStore(engine)
        say("I created the automation Nightly changelog.", in: store)
        await store.readAutomationsNamedInReplies()
        #expect(store.automations.map(\.id) == ["auto-new"])
        let look = store.namedAutomationsLook

        // The Automations page reads the other computer only.
        store.selectedHostScope = .localHost(id: Self.other, name: "Other")
        store.selectedTab = .automations
        await store.refreshAutomations(isScreenVisible: true)
        #expect(store.automations.map(\.id) == ["auto-far"])
        #expect(store.namedAutomationsLook != look, "The open conversation looks again")

        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets == [Self.host, Self.other, Self.host])
        #expect(Set(store.automations.map(\.id)) == ["auto-far", "auto-new"])
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets.count == 3)
    }

    @Test("Another choice of computers forgets which replies were looked at")
    func asksAgainAfterAnotherChoice() async {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: [Self.made]))])
        let store = makeStore(engine)
        say("I created the automation Nightly changelog.", in: store, at: Date().addingTimeInterval(-3600))
        await store.readAutomationsNamedInReplies()
        store.resetAutomationReadStatus()
        await store.readAutomationsNamedInReplies()
        #expect(engine.loadTargets == [Self.host, Self.host])
    }

    @Test("A computer that was removed and is back is asked again")
    func asksAgainAfterRemoval() async {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: [Self.made]))])
        let store = makeStore(engine)
        let cid = store.activeCascadeId
        say("I created the automation Nightly changelog.", in: store, at: Date().addingTimeInterval(-3600))
        await store.readAutomationsNamedInReplies()
        #expect(store.automations.map(\.id) == ["auto-new"])

        await store.purgeHostDataAndCaches(instanceUuids: [Self.host])
        #expect(store.automations.isEmpty)
        store.activeCascadeId = cid
        say("I created the automation Nightly changelog.", in: store, at: Date().addingTimeInterval(-3600))
        await store.readAutomationsNamedInReplies()
        #expect(store.automations.map(\.id) == ["auto-new"])
        #expect(engine.loadTargets == [Self.host, Self.host])
    }

    @Test("What is done with a card is done on its computer, not on another one with the same automation")
    func actsOnItsOwnComputer() async throws {
        let there = Self.item("auto-new", "Nightly changelog", host: Self.other)
        let here = Self.made
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: [there, here]))])
        let store = makeStore(engine, automations: [there, here])
        store.automationRunNowPollDelaysSeconds = []

        store.pauseAutomation(here)
        #expect(store.automations.map(\.isEnabled) == [true, false])
        store.resumeAutomation(here)
        #expect(store.automations.map(\.lastRunText) == ["", "Resumed"])

        store.triggerAutomationNow(here)
        #expect(store.automations.map(\.isRunningNow) == [false, true])
        try await until { !engine.triggerTargets.isEmpty }
        #expect(engine.triggerTargets == [Self.host])

        store.openAutomationEdit(here)
        #expect(store.openedAutomation("auto-new")?.originInstanceUuid == Self.host)
        store.rpcClient = nil
        #expect(await store.updateAutomation(
            automationId: "auto-new", displayName: "Weekly changelog", prompt: "Write it", cronExpression: "0 9 * * 1",
            projectSlug: "", originInstanceUuid: Self.host
        ))
        #expect(store.automations.map(\.title) == ["Nightly changelog", "Weekly changelog"])

        store.deleteAutomation(here)
        #expect(store.automations.map(\.originInstanceUuid) == [Self.other])
        // Never the other one in its place: Run now and Delete act on what the page shows.
        #expect(store.openedAutomation("auto-new") == nil)
        store.deleteAutomation(here)
        store.pauseAutomation(here)
        #expect(store.automations.map(\.isEnabled) == [true])
    }

    @Test("After Pause the automation's own computer is asked, and the card stays while Home shows another one")
    func pauseReadsItsOwnComputer() async {
        var paused = Self.item("auto-new", "Nightly changelog", host: Self.other)
        paused.isEnabled = false
        let shown = Self.item("auto-here", "Daily digest", host: Self.host)
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: [paused]))])
        let store = makeStore(engine, automations: [Self.item("auto-new", "Nightly changelog", host: Self.other), shown])

        await store.readAutomationsAfterChange(of: Self.other)

        #expect(engine.loadTargets == [Self.other])
        #expect(Set(store.automations.map(\.id)) == ["auto-new", "auto-here"])
        #expect(store.automations.first { $0.id == "auto-new" }?.isEnabled == false)
    }

    // MARK: - Helpers

    private func until(_ holds: @MainActor () -> Bool) async throws {
        for _ in 0..<400 where !holds() { try await Task.sleep(for: .milliseconds(5)) }
        #expect(holds())
    }

    private func say(
        _ text: String, in store: AntigravitySessionStore, index: Int = 1, status: CortexStepStatus = .done,
        at time: Date = Date()
    ) {
        store.summaries = [CascadeSummary(
            cascadeId: "cas", title: "Demo", projectSlug: "demo", workspaceUri: "file:///demo", branchName: "main",
            status: status, stepCount: index + 1, currentStepIndex: index, totalSteps: index + 1, updatedAt: time,
            statusSubtitle: "", isPinned: false, isArchived: false, isUnread: false, modelLabel: "Demo",
            originInstanceUuid: Self.host, originHostName: "Demo"
        )]
        store.activeCascadeId = "cas"
        store.stepsByCascadeId["cas"] = [CascadeStep(
            cascadeId: "cas", stepIndex: index, type: .plannerResponse, status: status, createdAt: time,
            plannerResponse: PlannerResponsePayload(response: text)
        )]
    }

    private func makeStore(_ engine: AutomationEngineDouble, automations: [AutomationItem] = []) -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: Self.host, hostname: "Demo", channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(Self.host)")!, isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [host], activeHost: host, automations: automations,
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
            )
        )
        store.kmpEngine = engine
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        return store
    }

    private static func item(_ id: String, _ title: String, host: String) -> AutomationItem {
        AutomationItem(
            id: id, title: title, projectSlug: "", scheduleSummary: "", section: .scheduled, nextRunText: "", lastRunText: "",
            originInstanceUuid: host
        )
    }
}
