import Foundation

/// Whether an open conversation should present as connecting, offline, or ready to load.
///
/// Mirrors `ChatOfflinePresentation.kt`.
public struct ChatOfflinePresentation: Equatable, Sendable {
    /// Device itself has no network reachability.
    public let isNoInternet: Bool
    /// Google Cloud Relay sign-in has expired and must be renewed before requests can succeed.
    public let isGoogleSignInExpired: Bool
    /// The conversation's target host is not online yet, but the backend is actively connecting.
    public let isConnecting: Bool
    /// Whether the conversation should show offline chrome (header dot, empty-page offline card,
    /// or cached-messages offline line). Stays `false` while actively connecting and for Cloud
    /// Relay sessions with internet and valid sign-in so an unprobed/stale `isCloudOnline` flag
    /// never preempts Direct Cloud step loading with a spurious "Cloud is offline" card.
    public let isOfflineShown: Bool

    public init(
        isNoInternet: Bool,
        isGoogleSignInExpired: Bool,
        isConnecting: Bool,
        isOfflineShown: Bool
    ) {
        self.isNoInternet = isNoInternet
        self.isGoogleSignInExpired = isGoogleSignInExpired
        self.isConnecting = isConnecting
        self.isOfflineShown = isOfflineShown
    }

    public static func evaluate(
        isVerificationMode: Bool,
        hasPairedBackend: Bool,
        isDeviceNetworkReachable: Bool,
        isCloudConversation: Bool,
        isCloudRelayChannel: Bool,
        isActiveSessionHostOnline: Bool,
        isBackendConnecting: Bool,
        needsGoogleSignIn: Bool
    ) -> ChatOfflinePresentation {
        guard !isVerificationMode, hasPairedBackend else {
            return ChatOfflinePresentation(
                isNoInternet: false,
                isGoogleSignInExpired: false,
                isConnecting: false,
                isOfflineShown: false
            )
        }
        let isNoInternet = !isDeviceNetworkReachable
        let isGoogleSignInExpired = isDeviceNetworkReachable && needsGoogleSignIn
        let isConnecting = isDeviceNetworkReachable
            && !isGoogleSignInExpired
            && !isActiveSessionHostOnline
            && isBackendConnecting
        let isHostOffline = isDeviceNetworkReachable
            && !isGoogleSignInExpired
            && !isActiveSessionHostOnline
            && !isConnecting
            && (!isCloudConversation || !isCloudRelayChannel)
        let isOfflineShown = isNoInternet || isGoogleSignInExpired || isHostOffline
        return ChatOfflinePresentation(
            isNoInternet: isNoInternet,
            isGoogleSignInExpired: isGoogleSignInExpired,
            isConnecting: isConnecting,
            isOfflineShown: isOfflineShown
        )
    }
}
