import Foundation

/// Declares the Desktop Antigravity version window that this PocketIon build has been verified against.
public struct DesktopCompatibilityRange: Sendable, Equatable, Codable {
    public let minSupportedDesktopVersion: String
    public let maxVerifiedDesktopVersion: String

    public init(
        minSupportedDesktopVersion: String,
        maxVerifiedDesktopVersion: String
    ) {
        self.minSupportedDesktopVersion = minSupportedDesktopVersion
        self.maxVerifiedDesktopVersion = maxVerifiedDesktopVersion
    }

    /// Current PocketIon verified Desktop compatibility window (updated alongside upstream RPC syncs).
    public static let current = DesktopCompatibilityRange(
        minSupportedDesktopVersion: "2.34.0",
        maxVerifiedDesktopVersion: "2.42.0"
    )
}

/// Bidirectional version compatibility guidance produced by comparing the connected Desktop host
/// version, runtime capability profile, and observed protocol errors against PocketIon's verified window.
public enum DesktopCompatibilityAction: Sendable, Equatable {
    /// Host is compatible (or offline, which is surfaced via connection status rather than version prompts).
    case compatible
    /// Desktop host is inside the supported window but lacks one or more newer optional capabilities.
    case recommendDesktopUpgrade(serverVersion: String?, missingCapabilities: [HostCapability])
    /// Desktop host is older than `minSupportedDesktopVersion`; core RPC contract may fail.
    case requireDesktopUpgrade(serverVersion: String, minRequiredVersion: String)
    /// Desktop host is newer than `maxVerifiedDesktopVersion`; user should update PocketIon on mobile.
    case recommendMobileUpgrade(serverVersion: String, maxVerifiedVersion: String, triggerError: String?)
    /// A protocol/handshake error occurred while version is unknown or within range; ask user to verify both sides.
    case verifyBothSides(serverVersion: String?, errorSummary: String)
}

/// Complete compatibility assessment ready for Phase 2 UI binding (banner, modal, or settings diagnostics).
public struct DesktopCompatibilityAssessment: Sendable, Equatable {
    public let action: DesktopCompatibilityAction
    public let isBlocking: Bool
    public let serverVersion: String?
    public let range: DesktopCompatibilityRange
    /// Stable per-version key so non-blocking banners can be dismissed for the current version pair
    /// and automatically resurface if either side upgrades to a different incompatible version.
    public let dismissKey: String?

    public init(
        action: DesktopCompatibilityAction,
        isBlocking: Bool,
        serverVersion: String?,
        range: DesktopCompatibilityRange,
        dismissKey: String?
    ) {
        self.action = action
        self.isBlocking = isBlocking
        self.serverVersion = serverVersion
        self.range = range
        self.dismissKey = dismissKey
    }
}

/// Pure, deterministic evaluator for bidirectional PC <-> Mobile version compatibility.
public enum DesktopVersionCompatibilityEvaluator {

    /// Evaluates whether the user should be prompted to upgrade Desktop, upgrade Mobile, check both, or stay silent.
    public static func evaluate(
        serverVersion: String?,
        isHostOffline: Bool = false,
        capabilityProfile: HostCapabilityProfile? = nil,
        recentProtocolError: String? = nil,
        range: DesktopCompatibilityRange = .current
    ) -> DesktopCompatibilityAssessment {
        // Never blame version mismatch when the host is simply unreachable/offline.
        if isHostOffline {
            return DesktopCompatibilityAssessment(
                action: .compatible,
                isBlocking: false,
                serverVersion: HostCapabilityProfile.normalizedVersionString(serverVersion),
                range: range,
                dismissKey: nil
            )
        }

        let normalizedVersion = HostCapabilityProfile.normalizedVersionString(serverVersion)
            ?? HostCapabilityProfile.normalizedVersionString(capabilityProfile?.reportedVersion)
        let trimmedError = recentProtocolError?.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveError = (trimmedError?.isEmpty == false) ? trimmedError : nil

        let missingCapabilities: [HostCapability] = {
            guard let profile = capabilityProfile else { return [] }
            return HostCapability.allCases.filter { profile.supportState(for: $0) == .unsupported }
        }()

        if let versionStr = normalizedVersion,
           let parsedServer = AntigravitySemVer.parse(versionStr) {
            if let minVer = AntigravitySemVer.parse(range.minSupportedDesktopVersion),
               parsedServer < minVer {
                return DesktopCompatibilityAssessment(
                    action: .requireDesktopUpgrade(
                        serverVersion: versionStr,
                        minRequiredVersion: range.minSupportedDesktopVersion
                    ),
                    isBlocking: true,
                    serverVersion: versionStr,
                    range: range,
                    dismissKey: nil
                )
            }

            if let maxVer = AntigravitySemVer.parse(range.maxVerifiedDesktopVersion),
               parsedServer > maxVer {
                let blocking = effectiveError != nil
                return DesktopCompatibilityAssessment(
                    action: .recommendMobileUpgrade(
                        serverVersion: versionStr,
                        maxVerifiedVersion: range.maxVerifiedDesktopVersion,
                        triggerError: effectiveError
                    ),
                    isBlocking: blocking,
                    serverVersion: versionStr,
                    range: range,
                    dismissKey: blocking ? nil : "mobile-upgrade:\(versionStr):\(range.maxVerifiedDesktopVersion)"
                )
            }

            if let err = effectiveError {
                return DesktopCompatibilityAssessment(
                    action: .verifyBothSides(serverVersion: versionStr, errorSummary: err),
                    isBlocking: false,
                    serverVersion: versionStr,
                    range: range,
                    dismissKey: "verify-both:\(versionStr)"
                )
            }

            if !missingCapabilities.isEmpty {
                return DesktopCompatibilityAssessment(
                    action: .recommendDesktopUpgrade(
                        serverVersion: versionStr,
                        missingCapabilities: missingCapabilities
                    ),
                    isBlocking: false,
                    serverVersion: versionStr,
                    range: range,
                    dismissKey: "pc-upgrade:\(versionStr):\(missingCapabilities.map(\.rawValue).sorted().joined(separator: ","))"
                )
            }

            return DesktopCompatibilityAssessment(
                action: .compatible,
                isBlocking: false,
                serverVersion: versionStr,
                range: range,
                dismissKey: nil
            )
        }

        // Unknown / unparseable server version
        if let err = effectiveError {
            return DesktopCompatibilityAssessment(
                action: .verifyBothSides(serverVersion: normalizedVersion, errorSummary: err),
                isBlocking: false,
                serverVersion: normalizedVersion,
                range: range,
                dismissKey: "verify-both:unknown"
            )
        }

        if !missingCapabilities.isEmpty {
            return DesktopCompatibilityAssessment(
                action: .recommendDesktopUpgrade(
                    serverVersion: normalizedVersion,
                    missingCapabilities: missingCapabilities
                ),
                isBlocking: false,
                serverVersion: normalizedVersion,
                range: range,
                dismissKey: "pc-upgrade:unknown:\(missingCapabilities.map(\.rawValue).sorted().joined(separator: ","))"
            )
        }

        return DesktopCompatibilityAssessment(
            action: .compatible,
            isBlocking: false,
            serverVersion: normalizedVersion,
            range: range,
            dismissKey: nil
        )
    }

    /// Returns `true` when an assessment should be surfaced to the user given previously dismissed keys.
    public static func shouldPresent(
        _ assessment: DesktopCompatibilityAssessment,
        dismissedKeys: Set<String>
    ) -> Bool {
        if case .compatible = assessment.action {
            return false
        }
        if assessment.isBlocking {
            return true
        }
        guard let key = assessment.dismissKey else {
            return true
        }
        return !dismissedKeys.contains(key)
    }
}
