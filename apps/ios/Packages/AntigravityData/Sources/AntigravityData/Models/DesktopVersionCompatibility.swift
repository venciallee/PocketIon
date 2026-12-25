import Foundation

/// Declares the minimum Desktop Antigravity version floor required by this PocketIon build.
///
/// Newer desktop releases are treated as compatible unless a real runtime protocol error occurs.
public struct DesktopCompatibilityRange: Sendable, Equatable, Codable {
    public let minSupportedDesktopVersion: String

    public init(
        minSupportedDesktopVersion: String
    ) {
        self.minSupportedDesktopVersion = minSupportedDesktopVersion
    }

    /// Current PocketIon minimum Desktop compatibility floor.
    public static let current = DesktopCompatibilityRange(
        minSupportedDesktopVersion: "2.34.0"
    )
}

/// Trailing status badge for `Settings › System › Versions` (UE `v2-ds-settings-3`).
public enum DesktopVersionSettingsStatus: String, Sendable, Equatable {
    case compatible
    case updatePC
    case updateApp
    case checkVersions
}

/// Bidirectional version compatibility guidance produced by comparing the connected Desktop host
/// version, runtime capability profile, and observed protocol errors against PocketIon's verified window.
///
/// Product invariant: PocketIon NEVER hard-locks or blocks the user based on version numbers alone.
/// Chat and approvals always remain usable; version hints are dismissible and protocol errors surface
/// inline on the failed action.
public enum DesktopCompatibilityAction: Sendable, Equatable {
    /// Host is compatible (or offline, which is surfaced via connection status rather than version prompts).
    case compatible
    /// Desktop host is inside the supported window but lacks one or more newer optional capabilities (State A).
    case recommendDesktopUpgrade(serverVersion: String?, missingCapabilities: [HostCapability])
    /// Desktop host is older than `minSupportedDesktopVersion` (State B — non-blocking advisory; escalates
    /// to an actionable failure explanation only if a core RPC actually fails).
    case requireDesktopUpgrade(serverVersion: String, minRequiredVersion: String)
    /// A real protocol error occurred AND `AppReleaseUpdateResolver` confirmed a newer PocketIon release exists.
    case recommendMobileUpgrade(serverVersion: String?, latestAppVersion: String?, triggerError: String)
    /// A protocol/handshake error occurred while version is unknown or within range (State D — neutral Retry + Copy).
    case verifyBothSides(serverVersion: String?, errorSummary: String)
}

/// Complete compatibility assessment bound to Settings › System › Versions and non-blocking chat banners/sheets.
public struct DesktopCompatibilityAssessment: Sendable, Equatable {
    public let action: DesktopCompatibilityAction
    /// Always `false` under PocketIon's non-blocking policy: version numbers never lock out the user.
    public let isBlocking: Bool
    public let serverVersion: String?
    public let range: DesktopCompatibilityRange
    /// Stable per-version key so non-blocking banners can be dismissed for the current version pair
    /// and automatically resurface if either side upgrades to a different version.
    public let dismissKey: String?
    /// Non-nil when an actual runtime protocol/send error triggered or accompanied this assessment.
    public let activeProtocolError: String?

    public init(
        action: DesktopCompatibilityAction,
        isBlocking: Bool = false,
        serverVersion: String?,
        range: DesktopCompatibilityRange,
        dismissKey: String?,
        activeProtocolError: String? = nil
    ) {
        self.action = action
        self.isBlocking = isBlocking
        self.serverVersion = serverVersion
        self.range = range
        self.dismissKey = dismissKey
        self.activeProtocolError = activeProtocolError
    }

    /// Quiet summary badge for `Settings › System › Versions`. An offline computer gets no version prompt,
    /// but Settings still compares the version it last reported.
    public var settingsStatus: DesktopVersionSettingsStatus {
        switch action {
        case .compatible:
            return DesktopVersionCompatibilityEvaluator.settingsStatus(of: serverVersion, in: range)
        case .recommendDesktopUpgrade, .requireDesktopUpgrade:
            return .updatePC
        case .recommendMobileUpgrade:
            return .updateApp
        case .verifyBothSides:
            return .checkVersions
        }
    }
}

/// Pure, deterministic evaluator for bidirectional PC <-> Mobile version compatibility.
public enum DesktopVersionCompatibilityEvaluator {

    static func settingsStatus(
        of serverVersion: String?,
        in range: DesktopCompatibilityRange
    ) -> DesktopVersionSettingsStatus {
        guard let version = AntigravitySemVer.parse(serverVersion) else { return .checkVersions }
        if let oldest = AntigravitySemVer.parse(range.minSupportedDesktopVersion), version < oldest { return .updatePC }
        return .compatible
    }

    /// `2.43.0-v2` is release 2.43.0, as on Android. Read as a pre-release it would count as older than 2.43.0.
    private static func releaseVersion(_ raw: String?) -> String? {
        guard let version = AntigravitySemVer.parse(raw) else { return nil }
        return "\(version.major).\(version.minor).\(version.patch)"
    }

    /// Evaluates whether to show a non-blocking version hint, an inline failure explanation, or stay silent.
    public static func evaluate(
        serverVersion: String?,
        isHostOffline: Bool = false,
        capabilityProfile: HostCapabilityProfile? = nil,
        recentProtocolError: String? = nil,
        hasAppUpdateAvailable: Bool = false,
        latestAppVersion: String? = nil,
        range: DesktopCompatibilityRange = .current
    ) -> DesktopCompatibilityAssessment {
        // Never blame version mismatch when the host is simply unreachable/offline.
        if isHostOffline {
            return DesktopCompatibilityAssessment(
                action: .compatible,
                isBlocking: false,
                serverVersion: releaseVersion(serverVersion),
                range: range,
                dismissKey: nil,
                activeProtocolError: nil
            )
        }

        let normalizedVersion = releaseVersion(serverVersion) ?? releaseVersion(capabilityProfile?.reportedVersion)
        let trimmedError = recentProtocolError?.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveError = (trimmedError?.isEmpty == false) ? trimmedError : nil
        let trimmedLatestApp = latestAppVersion?.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalizedLatestApp = (trimmedLatestApp?.isEmpty == false) ? trimmedLatestApp : nil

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
                    isBlocking: false,
                    serverVersion: versionStr,
                    range: range,
                    dismissKey: "pc-old:\(versionStr):\(range.minSupportedDesktopVersion)",
                    activeProtocolError: effectiveError
                )
            }

            if let err = effectiveError {
                if hasAppUpdateAvailable {
                    return DesktopCompatibilityAssessment(
                        action: .recommendMobileUpgrade(
                            serverVersion: versionStr,
                            latestAppVersion: normalizedLatestApp,
                            triggerError: err
                        ),
                        isBlocking: false,
                        serverVersion: versionStr,
                        range: range,
                        dismissKey: "mobile-upgrade:\(versionStr):\(normalizedLatestApp ?? "update")",
                        activeProtocolError: err
                    )
                }
                return DesktopCompatibilityAssessment(
                    action: .verifyBothSides(serverVersion: versionStr, errorSummary: err),
                    isBlocking: false,
                    serverVersion: versionStr,
                    range: range,
                    dismissKey: "verify-both:\(versionStr)",
                    activeProtocolError: err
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
                    dismissKey: "pc-upgrade:\(versionStr):\(missingCapabilities.map(\.rawValue).sorted().joined(separator: ","))",
                    activeProtocolError: nil
                )
            }

            return DesktopCompatibilityAssessment(
                action: .compatible,
                isBlocking: false,
                serverVersion: versionStr,
                range: range,
                dismissKey: nil,
                activeProtocolError: nil
            )
        }

        // Unknown / unparseable server version
        if let err = effectiveError {
            if hasAppUpdateAvailable {
                return DesktopCompatibilityAssessment(
                    action: .recommendMobileUpgrade(
                        serverVersion: normalizedVersion,
                        latestAppVersion: normalizedLatestApp,
                        triggerError: err
                    ),
                    isBlocking: false,
                    serverVersion: normalizedVersion,
                    range: range,
                    dismissKey: "mobile-upgrade:unknown:\(normalizedLatestApp ?? "update")",
                    activeProtocolError: err
                )
            }
            return DesktopCompatibilityAssessment(
                action: .verifyBothSides(serverVersion: normalizedVersion, errorSummary: err),
                isBlocking: false,
                serverVersion: normalizedVersion,
                range: range,
                dismissKey: "verify-both:unknown",
                activeProtocolError: err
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
                dismissKey: "pc-upgrade:unknown:\(missingCapabilities.map(\.rawValue).sorted().joined(separator: ","))",
                activeProtocolError: nil
            )
        }

        return DesktopCompatibilityAssessment(
            action: .compatible,
            isBlocking: false,
            serverVersion: normalizedVersion,
            range: range,
            dismissKey: nil,
            activeProtocolError: nil
        )
    }

    /// Returns `true` when an assessment should surface a non-blocking banner in chat.
    /// - `.compatible`: never shown.
    /// - `.recommendMobileUpgrade`: only created on a real runtime protocol error when an app update exists.
    /// - `.requireDesktopUpgrade`: only shown if not dismissed for this version pair, or when a real protocol error occurred.
    public static func shouldPresent(
        _ assessment: DesktopCompatibilityAssessment,
        dismissedKeys: Set<String>
    ) -> Bool {
        switch assessment.action {
        case .compatible:
            return false
        case .recommendMobileUpgrade:
            if let key = assessment.dismissKey {
                return !dismissedKeys.contains(key)
            }
            return true
        case .requireDesktopUpgrade:
            if assessment.activeProtocolError != nil {
                return true
            }
            guard let key = assessment.dismissKey else { return true }
            return !dismissedKeys.contains(key)
        case .recommendDesktopUpgrade, .verifyBothSides:
            guard let key = assessment.dismissKey else { return true }
            return !dismissedKeys.contains(key)
        }
    }
}
