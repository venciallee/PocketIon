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
    }

    func testFeedbackMatchesStandaloneInlineTitleAndAliases() {
        XCTAssertEqual(SlashCommandItem.matchImmediateClientAction(for: "/feedback")?.command, "/feedback")
        XCTAssertNil(SlashCommandItem.extractFeedbackInitialTitle(from: "/feedback"))

        XCTAssertEqual(
            SlashCommandItem.matchImmediateClientAction(for: "/feedback Voice stops on lock screen")?.command,
            "/feedback"
        )
        XCTAssertEqual(
            SlashCommandItem.extractFeedbackInitialTitle(from: "/feedback Voice stops on lock screen"),
            "Voice stops on lock screen"
        )

        XCTAssertEqual(SlashCommandItem.matchImmediateClientAction(for: "/bug Stream stalls")?.command, "/feedback")
        XCTAssertEqual(SlashCommandItem.extractFeedbackInitialTitle(from: "/bug Stream stalls"), "Stream stalls")

        // Non-feedback client actions reject trailing text
        XCTAssertNil(SlashCommandItem.matchImmediateClientAction(for: "/model gemini"))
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
        XCTAssertTrue(body.contains("Antigravity Desktop:** unknown · LAN"))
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
}
