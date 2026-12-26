import Foundation
import XCTest
@testable import AntigravityData

final class FeedbackIssueTests: XCTestCase {

    func testFeedbackSlashCommandPlacedLastInPocketIonSection() {
        let items = SlashCommandItem.commands(isRemoteAgent: false, customSkills: [], isNewConversation: true)
        XCTAssertEqual(items.last?.command, "/feedback")
        XCTAssertEqual(items.last?.category, .pocketIon)
        XCTAssertTrue(items.last?.isPocketIonSection == true)
        XCTAssertEqual(items.last?.executionKind, .clientAction)
        XCTAssertTrue(items.last?.insertsDraftOnSelection == true)
        if let feedback = items.last {
            let applied = SlashCommandItem.applySelection(feedback, toDraft: "/fe")
            XCTAssertEqual(applied, "/feedback ")
            XCTAssertNil(SlashCommandItem.activeSlashContext(in: applied))
        }
        let modelCmd = items.first(where: { $0.command == "/model" })
        XCTAssertFalse(modelCmd?.insertsDraftOnSelection ?? true)
    }

    func testFeedbackMatchesStandaloneInlineTitleAndAliases() {
        XCTAssertEqual(SlashCommandItem.matchImmediateClientAction(for: "/feedback")?.command, "/feedback")
        XCTAssertTrue(SlashCommandItem.isFeedbackCommand("/feedback"))
        XCTAssertTrue(SlashCommandItem.isFeedbackCommand("/feedback "))
        XCTAssertNil(SlashCommandItem.extractFeedbackInitialTitle(from: "/feedback"))

        XCTAssertEqual(
            SlashCommandItem.matchImmediateClientAction(for: "/feedback Voice stops on lock screen")?.command,
            "/feedback"
        )
        XCTAssertTrue(SlashCommandItem.isFeedbackCommand("/feedback Voice stops on lock screen"))
        XCTAssertEqual(
            SlashCommandItem.extractFeedbackInitialTitle(from: "/feedback Voice stops on lock screen"),
            "Voice stops on lock screen"
        )

        XCTAssertEqual(SlashCommandItem.matchImmediateClientAction(for: "/bug Stream stalls")?.command, "/feedback")
        XCTAssertTrue(SlashCommandItem.isFeedbackCommand("/bug Stream stalls"))
        XCTAssertEqual(SlashCommandItem.extractFeedbackInitialTitle(from: "/bug Stream stalls"), "Stream stalls")

        // Non-feedback client actions reject trailing text
        XCTAssertNil(SlashCommandItem.matchImmediateClientAction(for: "/model gemini"))
        XCTAssertFalse(SlashCommandItem.isFeedbackCommand("/model"))
    }

    @MainActor
    func testSessionStoreFeedbackComposeThenSendOpensFeedbackSheet() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let feedbackCmd = SlashCommandItem.allCommands.first(where: { $0.command == "/feedback" })!

        store.composerDraftText = "/fe"
        store.applySlashCommand(feedbackCmd)
        XCTAssertEqual(store.composerDraftText, "/feedback ")
        XCTAssertNil(store.presentedSheet)

        store.composerDraftText = "/feedback Tap had no effect"
        XCTAssertTrue(store.sendCurrentDraft())
        XCTAssertEqual(store.presentedSheet, .feedbackIssue(initialTitle: "Tap had no effect"))
        XCTAssertEqual(store.composerDraftText, "/feedback Tap had no effect")
    }

    func testFeedbackMarkdownBuilderOmitsDisabledSectionsAndNeverFabricatesDesktopVersion() {
        let env = FeedbackEnvironmentSnapshot(
            deviceModel: "iPhone 16",
            osVersion: "iOS 18.4",
            appVersion: "1.2.0",
            appBuild: "42",
            desktopVersion: nil,
            connectionLabel: "LAN",
            lastErrorCode: "PI-STREAM-RESET",
            lastErrorRelativeTime: "2m ago"
        )
        let draft = FeedbackDraft(
            kind: .bug,
            title: "Voice stops when locking phone",
            details: "Happens after 30 seconds of dictation.",
            includeVersions: true,
            includeLastError: true
        )

        XCTAssertEqual(FeedbackMarkdownBuilder.issueTitle(for: draft), "[Bug] Voice stops when locking phone")
        let body = FeedbackMarkdownBuilder.issueBody(for: draft, environment: env)
        XCTAssertTrue(body.contains("### What happened"))
        XCTAssertTrue(body.contains("### Environment"))
        XCTAssertTrue(body.contains("- **Antigravity:** unknown · LAN"))
        XCTAssertTrue(body.contains("`PI-STREAM-RESET · 2m ago`"))
        XCTAssertTrue(body.contains("<sub>Sent from PocketIon with /feedback</sub>"))

        let optedOut = FeedbackDraft(
            kind: .idea,
            title: "Compact watch mode",
            details: "",
            includeVersions: false,
            includeLastError: false
        )
        XCTAssertEqual(FeedbackMarkdownBuilder.issueTitle(for: optedOut), "[Idea] Compact watch mode")
        let optedOutBody = FeedbackMarkdownBuilder.issueBody(for: optedOut, environment: env)
        XCTAssertFalse(optedOutBody.contains("### Environment"))
        XCTAssertFalse(optedOutBody.contains("PI-STREAM-RESET"))
    }

    func testFeedbackBrowserFallbackHandlesLongBodiesSafely() {
        let env = FeedbackEnvironmentSnapshot(
            deviceModel: "iPhone 16",
            osVersion: "iOS 18.4",
            appVersion: "1.2.0",
            appBuild: "42",
            desktopVersion: "2.42.0",
            connectionLabel: "Cloud relay"
        )
        let shortDraft = FeedbackDraft(kind: .bug, title: "Short bug", details: "Quick repro")
        let shortFallback = FeedbackMarkdownBuilder.browserFallbackURL(for: shortDraft, environment: env)
        XCTAssertFalse(shortFallback.bodyCopiedSeparately)
        XCTAssertTrue(shortFallback.urlString.contains("github.com/venciallee/PocketIon/issues/new"))
        XCTAssertTrue(shortFallback.urlString.contains("body="))

        let hugeDraft = FeedbackDraft(kind: .bug, title: "Huge bug", details: String(repeating: "a", count: 7000))
        let hugeFallback = FeedbackMarkdownBuilder.browserFallbackURL(for: hugeDraft, environment: env)
        XCTAssertTrue(hugeFallback.bodyCopiedSeparately)
        XCTAssertFalse(hugeFallback.urlString.contains("body="))
    }

    func testFeedbackHTTPStatusMapping() {
        XCTAssertEqual(FeedbackMarkdownBuilder.mapHTTPStatus(401), .unauthorized)
        XCTAssertEqual(FeedbackMarkdownBuilder.mapHTTPStatus(410), .issuesDisabled)
        XCTAssertEqual(
            FeedbackMarkdownBuilder.mapHTTPStatus(429, retryAfterSeconds: 45),
            .forbiddenOrRateLimited(retryAfterSeconds: 45)
        )
        XCTAssertEqual(FeedbackMarkdownBuilder.mapHTTPStatus(504), .timedOut)
        XCTAssertEqual(FeedbackMarkdownBuilder.mapHTTPStatus(502), .offlineOrServer(statusCode: 502))
    }

    func testAFailedReportShowsNoCodeAndCallsTheActionRetry() {
        let failed = FeedbackGitHubError.offlineOrServer(statusCode: 500)
        XCTAssertEqual(failed.localizedDetail(for: .english), "Nothing was posted. Your report is kept.")
        XCTAssertEqual(failed.localizedDetail(for: .zhHans), "尚未提交，你的内容已保留。")
        XCTAssertEqual(FeedbackGitHubError.unknown("").localizedHeadline(for: .zhHans), "无法提交 Issue")
        let errors: [FeedbackGitHubError] = [failed, .unauthorized, .timedOut, .forbiddenOrRateLimited(retryAfterSeconds: nil)]
        for error in errors {
            XCTAssertFalse(error.localizedDetail(for: .english).lowercased().contains("try again"), "\(error)")
        }
    }

    func testRemoteHostAndRelayInstanceDefaultToEmptyUnknownVersion() {
        let host = RemoteHostInstance(
            instanceId: "host-1",
            hostname: "MacBook Pro",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-1")!
        )
        XCTAssertEqual(host.version, "")

        let relay = RelayInstanceInfo(
            uuid: "host-1",
            name: "MacBook Pro"
        )
        XCTAssertEqual(relay.version, "")
    }

    func testParseTokenExchangeHandlesDeviceFlowAndRefreshRotation() {
        let authorized = FeedbackMarkdownBuilder.parseTokenExchange(
            accessToken: "ghu_sample_access",
            refreshToken: "ghr_sample_refresh",
            errorCode: nil,
            isRefreshGrant: false
        )
        XCTAssertEqual(
            authorized,
            .authorized(
                FeedbackOAuthTokenBundle(
                    accessToken: "ghu_sample_access",
                    refreshToken: "ghr_sample_refresh"
                )
            )
        )

        XCTAssertEqual(
            FeedbackMarkdownBuilder.parseTokenExchange(accessToken: nil, refreshToken: nil, errorCode: "authorization_pending"),
            .authorizationPending
        )
        XCTAssertEqual(
            FeedbackMarkdownBuilder.parseTokenExchange(accessToken: nil, refreshToken: nil, errorCode: "slow_down"),
            .slowDown
        )
        XCTAssertEqual(
            FeedbackMarkdownBuilder.parseTokenExchange(accessToken: nil, refreshToken: nil, errorCode: "expired_token", isRefreshGrant: false),
            .failed(.deviceCodeExpired)
        )
        XCTAssertEqual(
            FeedbackMarkdownBuilder.parseTokenExchange(accessToken: nil, refreshToken: nil, errorCode: "expired_token", isRefreshGrant: true),
            .failed(.unauthorized)
        )
        XCTAssertEqual(
            FeedbackMarkdownBuilder.parseTokenExchange(accessToken: nil, refreshToken: nil, errorCode: "bad_refresh_token", isRefreshGrant: true),
            .failed(.unauthorized)
        )
        XCTAssertEqual(
            FeedbackMarkdownBuilder.parseTokenExchange(accessToken: nil, refreshToken: nil, errorCode: "access_denied"),
            .failed(.accessDenied)
        )
    }

    func testFeedbackToastFactoriesProduceExpectedCopyAndActions() {
        let posted = ActionFeedback.feedbackPosted(id: "fb-1", issueNumber: 142)
        XCTAssertEqual(posted.localizedText(isChinese: false), "Issue #142 posted")
        XCTAssertEqual(posted.localizedText(isChinese: true), "Issue #142 已提交")
        XCTAssertEqual(posted.action?.localizedLabel(isChinese: false), "Open")
        XCTAssertEqual(posted.action?.localizedLabel(isChinese: true), "查看")
        XCTAssertEqual(posted.autoDismissMilliseconds, ActionFeedback.autoDismissWithActionMilliseconds)

        let copied = ActionFeedback.feedbackBodyCopied(id: "fb-2")
        XCTAssertEqual(copied.tone, .success)
        XCTAssertEqual(copied.autoDismissMilliseconds, ActionFeedback.autoDismissNoActionMilliseconds)
    }
}
