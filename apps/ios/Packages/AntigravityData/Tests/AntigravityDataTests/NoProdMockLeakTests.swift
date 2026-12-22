import XCTest
@testable import AntigravityData

@MainActor
final class NoProdMockLeakTests: XCTestCase {

    func testUnpairedLiveStoreDoesNotLeakFixtureDefaults() {
        let store = AntigravitySessionStore.makeLiveStore(
            preferencesStore: InMemoryPreferencesStore()
        )

        XCTAssertFalse(store.isVerificationMode)
        XCTAssertEqual(store.selectedProjectId, "")
        XCTAssertTrue(store.projects.isEmpty)
        XCTAssertTrue(store.summaries.isEmpty)

        // @-file mention suggestions must return [] when workspace has no indexed files in live mode
        store.composerDraftText = "@rate"
        XCTAssertEqual(store.activeFileMentionSuggestions, [])

        // Attaching a file mention without a file:// workspace URI must never fall back to ledger-svc
        store.selectedWorkspaceUri = ""
        store.attachFileMention("src/app.swift")
        XCTAssertEqual(store.composerAttachments.count, 1)
        XCTAssertEqual(store.composerAttachments.first?.targetUri, "antigravity://file/src/app.swift")
        XCTAssertFalse(store.composerAttachments.first?.targetUri.contains("ledger-svc") ?? true)

        // Submitting a diff line comment with no active diff file must not fabricate middleware/ratelimit.go
        store.activeLineCommentDraft = "Check nullability"
        store.submitDiffLineComment(sendImmediately: false)
        XCTAssertTrue(store.diffComments.isEmpty)
    }

    func testCascadeSummaryDefaultAndDecodedProjectSlugIsEmpty() throws {
        let summary = CascadeSummary(
            cascadeId: "cid-1",
            title: "Real task",
            workspaceUri: "file:///tmp/project",
            status: .inProgress,
            stepCount: 1
        )
        XCTAssertEqual(summary.projectSlug, "")

        let json = """
        {
          "cascadeId": "cid-2",
          "title": "Decoded task",
          "workspaceUri": "file:///tmp/project",
          "status": 2,
          "stepCount": 2
        }
        """
        let decoded = try JSONDecoder().decode(CascadeSummary.self, from: Data(json.utf8))
        XCTAssertEqual(decoded.projectSlug, "")
    }

    func testEmptyWatchSnapshotContainsNoFixtureData() {
        let snapshot = WatchCompanionSnapshot(
            activeDeviceId: "",
            activeDeviceName: "",
            devices: [],
            sessions: [],
            activeApproval: nil
        )
        XCTAssertTrue(snapshot.sessions.isEmpty)
        XCTAssertNil(snapshot.activeApproval)
        XCTAssertFalse(snapshot.activeDeviceName.contains("MacBook Pro"))
    }
}
