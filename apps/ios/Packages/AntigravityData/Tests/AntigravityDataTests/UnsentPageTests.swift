import XCTest
@testable import AntigravityData

/// A new conversation that only this phone knows is the same page as the draft. Kotlin twin: `UnsentPageTest.kt`.
@MainActor
final class UnsentPageTests: XCTestCase {
    private let studio = UnsentPageTests.computer("demo-studio", "Studio")
    private let laptop = UnsentPageTests.computer("demo-laptop", "Laptop")
    private lazy var shop = project("shop", branch: "main")
    private lazy var notes = project("notes", branch: "drafts")
    private let cloud = ProjectWorkspace(
        id: "cloud:demo/shop", name: "demo/shop", pathDisplay: "demo/shop", workspaceUri: "cloud://demo/shop",
        runtime: .cloud, hostName: "Cloud", activeBranch: "main"
    )

    private static func computer(_ id: String, _ name: String) -> RemoteHostInstance {
        RemoteHostInstance(instanceId: id, hostname: name, channel: .directHost, endpointURL: URL(string: "http://127.0.0.1:9")!, isOnline: true)
    }

    private func project(_ id: String, branch: String) -> ProjectWorkspace {
        ProjectWorkspace(
            id: id, name: id, pathDisplay: "/demo/\(id)", workspaceUri: "file:///demo/\(id)", runtime: .macBookPro,
            hostName: studio.hostname, activeBranch: branch, localProjectId: "local-\(id)", originInstanceUuid: studio.instanceId
        )
    }

    private func makeStore() -> AntigravitySessionStore {
        let store = AntigravitySessionStore(hosts: [studio, laptop], activeHost: studio, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isConnectingToBackend = false
        store.selectedHostScope = .localHost(id: studio.instanceId, name: studio.hostname)
        store.projects = [shop, notes, cloud]
        store.summaries = []
        return store
    }

    private func row(_ id: String, in store: AntigravitySessionStore) throws -> CascadeSummary {
        try XCTUnwrap(store.summaries.first { $0.cascadeId == id })
    }

    func testANewConversationIsAPageUntilSomethingWasSent() throws {
        let store = makeStore()
        let id = store.createConversationInProject(shop.id)
        let page = try XCTUnwrap(store.openUnsentConversation)
        XCTAssertEqual([page.projectSlug, page.originInstanceUuid], ["shop", studio.instanceId])
        XCTAssertFalse(page.isCloud)

        store.stepsByCascadeId[id] = [CascadeStep(cascadeId: id, stepIndex: 0, type: .userInput, status: .done, userInput: "Hello")]
        XCTAssertNil(store.openUnsentConversation)
    }

    func testAnotherProjectStaysInTheSameConversation() throws {
        let store = makeStore()
        let id = store.createConversationInProject(shop.id)
        store.composerDraftText = "A page for refunds"
        XCTAssertEqual(try row(id, in: store).branchName, "main")

        store.updatePendingDraftProject(notes.id)

        let moved = try row(id, in: store)
        XCTAssertEqual([moved.projectSlug, moved.workspaceUri, moved.branchName], ["notes", notes.workspaceUri, "drafts"])
        XCTAssertEqual([moved.localProjectId, moved.originInstanceUuid], ["local-notes", studio.instanceId])
        XCTAssertEqual([store.activeCascadeId, store.composerDraftText], [id, "A page for refunds"])
        XCTAssertNil(store.pendingDraftConversation)

        store.updatePendingDraftProject("")
        let without = try row(id, in: store)
        XCTAssertTrue(AntigravityCloudDetector.isNoProjectSlug(without.projectSlug))
        XCTAssertEqual([without.workspaceUri, without.branchName], ["", ""])
        XCTAssertNil(without.localProjectId)
    }

    func testAnotherComputerDoesNotKeepAProjectItDoesNotHave() throws {
        let store = makeStore()
        let id = store.createConversationInProject(shop.id)

        store.updatePendingDraftHost(instanceId: laptop.instanceId, hostname: laptop.hostname)

        let moved = try row(id, in: store)
        XCTAssertEqual([moved.originInstanceUuid, moved.originHostName], [laptop.instanceId, laptop.hostname])
        XCTAssertTrue(AntigravityCloudDetector.isNoProjectSlug(moved.projectSlug))
        XCTAssertEqual(moved.workspaceUri, "")
        XCTAssertEqual(store.activeCascadeId, id)
    }

    func testACloudConversationCanGoToAComputer() throws {
        let store = makeStore()
        let id = store.createConversationInProject(cloud.id)
        XCTAssertTrue(try XCTUnwrap(store.openUnsentConversation).isCloud)

        store.updatePendingDraftProject(shop.id)

        let moved = try row(id, in: store)
        XCTAssertFalse(store.isSummaryCloudRuntime(moved))
        XCTAssertEqual([moved.projectSlug, moved.originInstanceUuid], ["shop", studio.instanceId])
    }

    func testWhatIsStoredUntilItHasANameIsShownInTheLanguageOfTheApp() throws {
        let store = makeStore()
        store.appearancePreferences.language = .english
        let conversation = try row(store.createConversationInProject(shop.id), in: store)
        var automation = conversation
        automation.title = "New Automation"
        XCTAssertEqual(store.displayTitle(for: conversation), "New conversation")
        XCTAssertEqual(store.displayTitle(for: automation), "New automation")

        store.appearancePreferences.language = .zhHans
        XCTAssertEqual(store.displayTitle(for: conversation), "新建对话")
        XCTAssertEqual(store.displayTitle(for: automation), "新建自动化")
        automation.title = "Release notes"
        XCTAssertEqual(store.displayTitle(for: automation), "Release notes")
    }
}
