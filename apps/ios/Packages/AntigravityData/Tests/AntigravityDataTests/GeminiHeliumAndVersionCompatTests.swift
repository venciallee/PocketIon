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
            ProtocolCompatibilityEngine.downgradedEnumReplacement(for: "MODEL_GOOGLE_GEMINI_HELIUM"),
            "MODEL_GOOGLE_GEMINI_2_5_FLASH"
        )
        XCTAssertEqual(
            ProtocolCompatibilityEngine.downgradedEnumReplacement(for: "MODEL_GOOGLE_GEMINI_4_HELIUM"),
            "MODEL_GOOGLE_GEMINI_2_5_FLASH"
        )
    }

    // MARK: - Bidirectional Version Compatibility Matrix

    private let range = DesktopCompatibilityRange(
        minSupportedDesktopVersion: "2.34.0"
    )

    func testCompatibleWhenAtOrAboveMinimumFloorAndNoMissingCapabilities() {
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

    func testOfflineHostKeepsTheTrueVersionStateInSettings() {
        func offline(_ version: String?) -> DesktopCompatibilityAssessment {
            DesktopVersionCompatibilityEvaluator.evaluate(serverVersion: version, isHostOffline: true, range: range)
        }

        let newer = offline("2.43.1-v2")
        XCTAssertEqual(newer.serverVersion, "2.43.1")
        XCTAssertEqual(newer.settingsStatus, .compatible)
        XCTAssertEqual(offline("2.20.0").settingsStatus, .updatePC)
        XCTAssertEqual(offline("2.42.0").settingsStatus, .compatible)
        XCTAssertEqual(offline(nil).settingsStatus, .checkVersions)
        XCTAssertFalse(DesktopVersionCompatibilityEvaluator.shouldPresent(newer, dismissedKeys: []))
    }

    @MainActor
    func testVersionIsUnknownBeforeAComputerIsPaired() {
        let placeholder = RemoteHostInstance(
            instanceId: "unpaired",
            hostname: "Antigravity Desktop",
            version: "",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.com")!,
            isOnline: false
        )
        let store = AntigravitySessionStore(hosts: [], activeHost: placeholder, createInitialRPCClient: false)
        let assessment = store.desktopVersionCompatibility
        XCTAssertNil(assessment.serverVersion)
        XCTAssertEqual(assessment.settingsStatus, .checkVersions)
    }

    func testBuildSuffixDoesNotMakeAVersionOlder() {
        let result = DesktopVersionCompatibilityEvaluator.evaluate(serverVersion: "2.34.0-v2", range: range)
        XCTAssertEqual(result.settingsStatus, .compatible)
    }

    func testRequireDesktopUpgradeIsNeverHardBlockingAndIsDismissibleWithoutError() {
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
        XCTAssertFalse(result.isBlocking, "Client must never hard-lock by version number alone")
        XCTAssertEqual(result.settingsStatus, .updatePC)
        if let key = result.dismissKey {
            XCTAssertTrue(DesktopVersionCompatibilityEvaluator.shouldPresent(result, dismissedKeys: []))
            XCTAssertFalse(DesktopVersionCompatibilityEvaluator.shouldPresent(result, dismissedKeys: [key]))
        }
    }

    func testRecommendDesktopUpgradeNonBlockingWhenOptionalCapabilitiesUnsupported() {
        var profile = HostCapabilityProfile(hostKey: "mac-1", reportedVersion: "2.38.0")
        profile.recordMethodUnsupported("GetSidecars")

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

    func testNewerDesktopReleasesAreCompatibleWithoutFalseUpdateAppWarning() {
        let result = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: "2.50.0",
            isHostOffline: false,
            capabilityProfile: nil,
            recentProtocolError: nil,
            hasAppUpdateAvailable: false,
            range: range
        )
        XCTAssertEqual(result.action, .compatible)
        XCTAssertFalse(result.isBlocking)
        XCTAssertEqual(result.settingsStatus, .compatible)
        XCTAssertFalse(DesktopVersionCompatibilityEvaluator.shouldPresent(result, dismissedKeys: []))
    }

    func testRuntimeProtocolErrorWithoutAppUpdateSurfacesDiagnosticsNotFakeAppUpdate() {
        let result = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: "2.46.0",
            isHostOffline: false,
            capabilityProfile: nil,
            recentProtocolError: "unknown field automationCard in response",
            hasAppUpdateAvailable: false,
            range: range
        )
        XCTAssertEqual(
            result.action,
            .verifyBothSides(
                serverVersion: "2.46.0",
                errorSummary: "unknown field automationCard in response"
            )
        )
        XCTAssertEqual(result.settingsStatus, .checkVersions)
        XCTAssertFalse(result.isBlocking, "Never hard-lock the client even when decode fails")
        XCTAssertTrue(DesktopVersionCompatibilityEvaluator.shouldPresent(result, dismissedKeys: []))
    }

    func testRuntimeProtocolErrorWithConfirmedAppUpdateRecommendsMobileUpgrade() {
        let result = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: "2.46.0",
            isHostOffline: false,
            capabilityProfile: nil,
            recentProtocolError: "unknown field automationCard in response",
            hasAppUpdateAvailable: true,
            latestAppVersion: "0.2.0",
            range: range
        )
        XCTAssertEqual(
            result.action,
            .recommendMobileUpgrade(
                serverVersion: "2.46.0",
                latestAppVersion: "0.2.0",
                triggerError: "unknown field automationCard in response"
            )
        )
        XCTAssertEqual(result.settingsStatus, .updateApp)
        XCTAssertFalse(result.isBlocking)
        XCTAssertTrue(DesktopVersionCompatibilityEvaluator.shouldPresent(result, dismissedKeys: []))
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

    // MARK: - Server-Driven Future Model Extensibility (Zero Hardcoding)

    func testUnknownFutureModelAutoFormatsNameAndDerivesThinkingFromSupportedEfforts() {
        XCTAssertEqual(
            AntigravityRPCClient.inferCanonicalNameFromModelId("MODEL_GOOGLE_GEMINI_5_KRYPTON"),
            "Gemini 5 Krypton"
        )
        XCTAssertEqual(
            AntigravityRPCClient.inferCanonicalNameFromModelId("MODEL_CLAUDE_6_5_SONNET_THINKING"),
            "Claude 6.5 Sonnet (Thinking)"
        )

        let rawLow = CascadeModelConfig.RawModelVariantEntry(
            config: CascadeModelConfig(
                modelId: "MODEL_GOOGLE_GEMINI_5_KRYPTON_LOW",
                displayName: "Gemini 5 Krypton (Low)",
                subtitle: "Future model",
                hasThinkingBadge: false,
                mode: .planning,
                effort: .low
            ),
            explicitSupportedEfforts: nil,
            isRecommended: false,
            rawDescription: "Future model",
            quotaSuffix: nil
        )
        let rawHigh = CascadeModelConfig.RawModelVariantEntry(
            config: CascadeModelConfig(
                modelId: "MODEL_GOOGLE_GEMINI_5_KRYPTON_HIGH",
                displayName: "Gemini 5 Krypton (High)",
                subtitle: "Future model",
                hasThinkingBadge: false,
                mode: .planning,
                effort: .high
            ),
            explicitSupportedEfforts: nil,
            isRecommended: true,
            rawDescription: "Future model",
            quotaSuffix: nil
        )
        let consolidated = CascadeModelConfig.groupEffortVariants(
            [rawLow, rawHigh],
            defaultModelId: "MODEL_GOOGLE_GEMINI_5_KRYPTON_HIGH"
        )
        XCTAssertEqual(consolidated.count, 1)
        XCTAssertEqual(consolidated.first?.displayName, "Gemini 5 Krypton")
        XCTAssertEqual(consolidated.first?.hasThinkingBadge, true)
        XCTAssertEqual(consolidated.first?.supportedEfforts, [.low, .high])
    }

    func testUnknownFutureModelDowngradesDynamicallyWithoutHardcodedMap() {
        XCTAssertEqual(
            ProtocolCompatibilityEngine.downgradedEnumReplacement(
                for: "MODEL_GOOGLE_GEMINI_5_KRYPTON",
                preferredDefaultModelId: "MODEL_GOOGLE_GEMINI_4_NEON"
            ),
            "MODEL_GOOGLE_GEMINI_4_NEON"
        )
        XCTAssertEqual(
            ProtocolCompatibilityEngine.downgradedEnumReplacement(for: "MODEL_GOOGLE_GEMINI_5_KRYPTON"),
            "MODEL_GOOGLE_GEMINI_2_5_PRO"
        )
        XCTAssertEqual(
            ProtocolCompatibilityEngine.downgradedEnumReplacement(for: "MODEL_CLAUDE_6_OPUS"),
            "MODEL_CLAUDE_4_5_SONNET_THINKING"
        )
    }
}
