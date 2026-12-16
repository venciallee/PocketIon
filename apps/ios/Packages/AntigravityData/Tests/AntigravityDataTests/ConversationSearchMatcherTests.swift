import XCTest
@testable import AntigravityData

final class ConversationSearchMatcherTests: XCTestCase {

    func testSingleTokenQueryMatchesTitleOnlyAndNeverFloodsFromProjectName() {
        // Searching "Anti" must NOT match an unrelated conversation inside "PocketAntigravity".
        XCTAssertNil(
            ConversationSearchMatcher.scoreConversation(
                title: "Empty Content Troubleshoot",
                projectDisplayName: "PocketAntigravity",
                query: "Anti"
            )
        )
        // Meanwhile the project itself matches via project search.
        XCTAssertNotNil(
            ConversationSearchMatcher.scoreProject(
                name: "PocketAntigravity",
                query: "Anti"
            )
        )
        // Conversations whose titles contain "Anti" still match cleanly.
        XCTAssertNotNil(
            ConversationSearchMatcher.scoreConversation(
                title: "Antigravity Developer Tools Setup",
                projectDisplayName: "PocketIon",
                query: "Anti"
            )
        )
    }

    func testRenamedProjectStaleSlugNeverCausesFalsePositiveMatches() {
        let stableProjectId = "11111111-2222-4333-8444-555555555555"
        let renamedProject = ProjectWorkspace(
            id: stableProjectId,
            name: "PocketIon",
            pathDisplay: "~/workspace/PocketIon",
            workspaceUri: "file:///Users/dev/workspace/PocketIon",
            runtime: .macBookPro,
            hostName: "MacBook-Dev",
            localProjectId: stableProjectId,
            originInstanceUuid: "mac-01"
        )
        let historicalSummary = CascadeSummary(
            cascadeId: "cas-cjk-1",
            title: "新增输入框支持 @ 吗，缺少功能",
            projectSlug: "PocketAntigravity",
            workspaceUri: "file:///Users/dev/workspace/PocketAntigravity",
            branchName: "main",
            status: .done,
            stepCount: 8,
            updatedAt: Date(),
            isCloud: false,
            localProjectId: stableProjectId,
            originInstanceUuid: "mac-01"
        )

        let resolvedName = ConversationSearchMatcher.resolveProjectDisplayName(
            for: historicalSummary,
            projects: [renamedProject]
        )
        XCTAssertEqual(resolvedName, "PocketIon")
        XCTAssertFalse(
            ConversationSearchMatcher.matchesConversation(
                title: historicalSummary.title,
                projectDisplayName: resolvedName,
                query: "Anti"
            )
        )
        XCTAssertTrue(
            ConversationSearchMatcher.matchesConversation(
                title: historicalSummary.title,
                projectDisplayName: resolvedName,
                query: "PocketIon 输入框"
            )
        )
    }

    func testSentinelSlugsAndScopePrefixesNeverLeakIntoSearchResults() {
        let recentsAntigravitySlug = CascadeSummary(
            cascadeId: "cas-recents-1",
            title: "Fix startup crash",
            projectSlug: "antigravity-cloud",
            workspaceUri: "",
            branchName: "main",
            status: .done,
            stepCount: 3,
            updatedAt: Date(),
            isCloud: true
        )
        XCTAssertNil(
            ConversationSearchMatcher.resolveProjectDisplayName(
                for: recentsAntigravitySlug,
                projects: []
            )
        )
        XCTAssertFalse(
            ConversationSearchMatcher.matchesConversation(
                title: recentsAntigravitySlug.title,
                projectDisplayName: "antigravity-cloud",
                query: "anti"
            )
        )
        XCTAssertFalse(
            ConversationSearchMatcher.matchesConversation(
                title: "Fix startup crash",
                projectDisplayName: "cloud:PocketIon",
                query: "cloud crash"
            )
        )
        XCTAssertFalse(
            ConversationSearchMatcher.matchesConversation(
                title: "Fix startup crash",
                projectDisplayName: "host:antigravity-mac:PocketIon",
                query: "host crash"
            )
        )
        XCTAssertNil(ConversationSearchMatcher.sanitizeProjectDisplayName("outside-of-project"))
        XCTAssertNil(ConversationSearchMatcher.sanitizeProjectDisplayName("11111111-2222-4333-8444-555555555555"))
    }

    func testMultiTokenAndCjkFullWidthSpaceQueriesWork() {
        XCTAssertTrue(
            ConversationSearchMatcher.matchesConversation(
                title: "Antigravity Device Binding Auth",
                projectDisplayName: "PocketIon",
                query: "device auth"
            )
        )
        XCTAssertTrue(
            ConversationSearchMatcher.matchesConversation(
                title: "Empty Content Troubleshoot",
                projectDisplayName: "PocketAntigravity",
                query: "PocketAntigravity empty"
            )
        )
        XCTAssertTrue(
            ConversationSearchMatcher.matchesConversation(
                title: "新增输入框支持 @ 吗，缺少功能",
                projectDisplayName: "PocketIon",
                query: "输入框\u{3000}@"
            )
        )
        // All tokens in project name with zero title match must still be rejected.
        XCTAssertFalse(
            ConversationSearchMatcher.matchesConversation(
                title: "Empty Content Troubleshoot",
                projectDisplayName: "acme/web-console",
                query: "acme web"
            )
        )
    }

    func testRelevanceRankingPrefersExactThenPrefixThenWordBoundaryThenSubstring() {
        let exact = ConversationSearchMatcher.scoreConversation(title: "Anti", projectDisplayName: nil, query: "anti")!
        let prefix = ConversationSearchMatcher.scoreConversation(title: "Antigravity Tools", projectDisplayName: nil, query: "anti")!
        let boundary = ConversationSearchMatcher.scoreConversation(title: "Debug Antigravity sync", projectDisplayName: nil, query: "anti")!
        let substring = ConversationSearchMatcher.scoreConversation(title: "PocketAntigravity migration", projectDisplayName: nil, query: "anti")!
        let crossField = ConversationSearchMatcher.scoreConversation(
            title: "Empty Content Troubleshoot",
            projectDisplayName: "PocketAntigravity",
            query: "anti empty"
        )!

        XCTAssertGreaterThan(exact, prefix)
        XCTAssertGreaterThan(prefix, boundary)
        XCTAssertGreaterThan(boundary, substring)
        XCTAssertGreaterThan(substring, crossField)
    }

    @MainActor
    func testStoreFilteredSummariesIgnoresStatusSubtitleNoiseAndRanksTitleMatches() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        // ESDD summaries carry statusSubtitle like "Done · Walkthrough ready" and "Running · Step 4 of 7".
        store.searchQuery = "Walkthrough"
        XCTAssertTrue(store.filteredSummaries.isEmpty, "statusSubtitle must not cause false-positive search matches")

        store.searchQuery = "ledger-svc"
        XCTAssertTrue(store.filteredSummaries.isEmpty, "Single-token project slug must not flood chat results")

        store.searchQuery = "ledger rate"
        XCTAssertEqual(store.filteredSummaries.map(\.cascadeId), ["cas-rate-limiter"])

        store.searchQuery = "rate transfers"
        XCTAssertEqual(store.filteredSummaries.map(\.cascadeId), ["cas-rate-limiter"])
    }
}
