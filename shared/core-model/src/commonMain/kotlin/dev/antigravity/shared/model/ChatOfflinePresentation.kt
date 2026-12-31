package dev.antigravity.shared.model

/**
 * Whether an open conversation should present as connecting, offline, or ready to load.
 *
 * Mirrored by `ChatOfflinePresentation.swift`.
 */
public data class ChatOfflinePresentation(
    /** Device itself has no network reachability. */
    public val isNoInternet: Boolean,
    /** Google Cloud Relay sign-in has expired and must be renewed before requests can succeed. */
    public val isGoogleSignInExpired: Boolean,
    /** The conversation's target host is not online yet, but the backend is actively connecting. */
    public val isConnecting: Boolean,
    /**
     * Whether the conversation should show offline chrome (header dot, empty-page offline card,
     * or cached-messages offline line). Stays `false` while actively connecting and for Cloud
     * Relay sessions with internet and valid sign-in so an unprobed/stale `isCloudOnline` flag
     * never preempts Direct Cloud step loading with a spurious "Cloud is offline" card.
     */
    public val isOfflineShown: Boolean,
) {
    public companion object {
        public fun evaluate(
            isVerificationMode: Boolean,
            hasPairedBackend: Boolean,
            isDeviceNetworkReachable: Boolean,
            isCloudConversation: Boolean,
            isCloudRelayChannel: Boolean,
            isActiveSessionHostOnline: Boolean,
            isBackendConnecting: Boolean,
            needsGoogleSignIn: Boolean,
        ): ChatOfflinePresentation {
            if (isVerificationMode || !hasPairedBackend) {
                return ChatOfflinePresentation(
                    isNoInternet = false,
                    isGoogleSignInExpired = false,
                    isConnecting = false,
                    isOfflineShown = false,
                )
            }
            val isNoInternet = !isDeviceNetworkReachable
            val isGoogleSignInExpired = isDeviceNetworkReachable && needsGoogleSignIn
            val isConnecting = isDeviceNetworkReachable &&
                !isGoogleSignInExpired &&
                !isActiveSessionHostOnline &&
                isBackendConnecting
            val isHostOffline = isDeviceNetworkReachable &&
                !isGoogleSignInExpired &&
                !isActiveSessionHostOnline &&
                !isConnecting &&
                (!isCloudConversation || !isCloudRelayChannel)
            val isOfflineShown = isNoInternet || isGoogleSignInExpired || isHostOffline
            return ChatOfflinePresentation(
                isNoInternet = isNoInternet,
                isGoogleSignInExpired = isGoogleSignInExpired,
                isConnecting = isConnecting,
                isOfflineShown = isOfflineShown,
            )
        }
    }
}
