import XCTest
@testable import AntigravityData

final class GeminiHeliumAndVersionCompatTests: XCTestCase {

    // MARK: - Gemini Helium Parity

    func testGeminiHeliumPresentInLiveDefaultCatalogWithFourThinkingLevels() {
        let helium = CascadeModelConfig.liveDefaultCatalog.first {
            $0.modelId == "MODEL_GOOGLE_GEMINI_HELIUM"
        }
        XCTAssertNotNil(helium, "Gemini Helium must be included in liveDefaultCatalog")
        XCTAssertEqual(helium?.displayName, "Gemini Helium")
        XCTAssertEqual(helium?.hasThinkingBadge, true)
        XCTAssertEqual(helium?.effort, .high)
        XCTAssertEqual(helium?.supportedEfforts, [.low, .medium, .high, .extra])
        XCTAssertEqual(helium?.isNewBadge, true)
    }

    func testPartitionPrimaryModelsSurfacesGeminiHelium() {
        let (primary, extra) = CascadeModelConfig.partitionPrimaryAndExtraModels(
            CascadeModelConfig.liveDefaultCatalog
        )
        XCTAssertTrue(
            primary.contains(where: { $0.modelId == "MODEL_GOOGLE_GEMINI_HELIUM" }),
            "Gemini Helium should appear in the primary model partition"
        )
        XCTAssertFalse(
            extra.contains(where: { $0.modelId == "MODEL_GOOGLE_GEMINI_HELIUM" }),
            "Gemini Helium should not be duplicated in extra models"
        )
    }

    func testGeminiHeliumDescriptiveSubtitleAndEnumDowngrade() {
        let subtitle = CascadeModelConfig.descriptiveSubtitle(forModelLabel: "Gemini Helium")
        XCTAssertTrue(subtitle.lowercased().contains("4 thinking levels"))

        XCTAssertEqual(
            HostCapabilityRegistry.downgradedEnumReplacement(for: "MODEL_GOOGLE_GEMINI_HELIUM"),
            "MODEL_GOOGLE_GEMINI_2_5_FLASH"
        )
        XCTAssertEqual(
            HostCapabilityRegistry.downgradedEnumReplacement(for: "MODEL_GOOGLE_GEMINI_4_HELIUM"),
            "MODEL_GOOGLE_GEMINI_2_5_FLASH"
        )
    }

    // MARK: - Bidirectional Version Compatibility Matrix

    private let range = DesktopCompatibilityRange(
        minSupportedDesktopVersion: "2.34.0",
        maxVerifiedDesktopVersion: "2.42.0"
    )

    func testCompatibleWhenWithinVerifiedWindowAndNoMissingCapabilities() {
        let result = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: "v2.42.0",
            isHostOffline: false,
            capabilityProfile: HostCapabilityProfile(hostKey: "mac-1", reportedVersion: "2.42.0"),
            recentProtocolError: nil,
            range: range
        )
        XCTAssertEqual(result.action, .compatible)
        XCTAssertFalse(result.isBlocking)
        XCTAssertFalse(DesktopVersionCompatibilityEvaluator.shouldPresent(result, dismissedKeys: []))
    }

    func testOfflineHostNeverTriggersVersionUpgradePrompt() {
        let result = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: "2.20.0",
            isHostOffline: true,
            capabilityProfile: nil,
            recentProtocolError: "UNIMPLEMENTED",
            range: range
        )
        XCTAssertEqual(result.action, .compatible)
        XCTAssertFalse(result.isBlocking)
    }

    func testRequireDesktopUpgradeWhenServerOlderThanMinSupported() {
        let result = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: "2.31.4",
            isHostOffline: false,
            capabilityProfile: nil,
            recentProtocolError: nil,
            range: range
        )
        XCTAssertEqual(
            result.action,
            .requireDesktopUpgrade(serverVersion: "2.31.4", minRequiredVersion: "2.34.0")
        )
        XCTAssertTrue(result.isBlocking)
        XCTAssertTrue(DesktopVersionCompatibilityEvaluator.shouldPresent(result, dismissedKeys: ["anything"]))
    }

    func testRecommendDesktopUpgradeNonBlockingWhenOptionalCapabilitiesUnsupported() {
        var profile = HostCapabilityProfile(hostKey: "mac-1", reportedVersion: "2.38.0")
        profile.markMethodUnsupported("GetAutomations")

        let result = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: "2.38.0",
            isHostOffline: false,
            capabilityProfile: profile,
            recentProtocolError: nil,
            range: range
        )
        if case let .recommendDesktopUpgrade(serverVersion, missing) = result.action {
            XCTAssertEqual(serverVersion, "2.38.0")
            XCTAssertFalse(missing.isEmpty)
        } else {
            XCTFail("Expected .recommendDesktopUpgrade, got \(result.action)")
        }
        XCTAssertFalse(result.isBlocking)
        let key = try? XCTUnwrap(result.dismissKey)
        if let key {
            XCTAssertTrue(DesktopVersionCompatibilityEvaluator.shouldPresent(result, dismissedKeys: []))
            XCTAssertFalse(DesktopVersionCompatibilityEvaluator.shouldPresent(result, dismissedKeys: [key]))
        }
    }

    func testRecommendMobileUpgradeSoftWhenServerNewerWithoutProtocolError() {
        let result = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: "2.45.0",
            isHostOffline: false,
            capabilityProfile: nil,
            recentProtocolError: nil,
            range: range
        )
        XCTAssertEqual(
            result.action,
            .recommendMobileUpgrade(
                serverVersion: "2.45.0",
                maxVerifiedVersion: "2.42.0",
                triggerError: nil
            )
        )
        XCTAssertFalse(result.isBlocking)
        XCTAssertNotNil(result.dismissKey)
    }

    func testRecommendMobileUpgradeBlockingWhenServerNewerWithProtocolError() {
        let result = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: "2.46.0",
            isHostOffline: false,
            capabilityProfile: nil,
            recentProtocolError: "unknown field automationCard in response",
            range: range
        )
        XCTAssertEqual(
            result.action,
            .recommendMobileUpgrade(
                serverVersion: "2.46.0",
                maxVerifiedVersion: "2.42.0",
                triggerError: "unknown field automationCard in response"
            )
        )
        XCTAssertTrue(result.isBlocking)
        XCTAssertNil(result.dismissKey)
    }

    func testVerifyBothSidesWhenUnknownVersionAndProtocolError() {
        let result = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: nil,
            isHostOffline: false,
            capabilityProfile: nil,
            recentProtocolError: "HTTP 501 UNIMPLEMENTED",
            range: range
        )
        XCTAssertEqual(
            result.action,
            .verifyBothSides(serverVersion: nil, errorSummary: "HTTP 501 UNIMPLEMENTED")
        )
        XCTAssertFalse(result.isBlocking)
    }
}
