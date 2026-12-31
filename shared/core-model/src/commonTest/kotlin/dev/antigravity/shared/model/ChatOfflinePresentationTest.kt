package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatOfflinePresentationTest {
    @Test
    fun cloudRelaySessionWithInternetNeverFlashesOfflineWhileConnectingOrUnprobed() {
        val connecting = ChatOfflinePresentation.evaluate(
            isVerificationMode = false,
            hasPairedBackend = true,
            isDeviceNetworkReachable = true,
            isCloudConversation = true,
            isCloudRelayChannel = true,
            isActiveSessionHostOnline = false,
            isBackendConnecting = true,
            needsGoogleSignIn = false,
        )
        assertTrue(connecting.isConnecting)
        assertFalse(connecting.isOfflineShown)
        assertFalse(connecting.isNoInternet)
        assertFalse(connecting.isGoogleSignInExpired)

        val unprobedCloud = ChatOfflinePresentation.evaluate(
            isVerificationMode = false,
            hasPairedBackend = true,
            isDeviceNetworkReachable = true,
            isCloudConversation = true,
            isCloudRelayChannel = true,
            isActiveSessionHostOnline = false,
            isBackendConnecting = false,
            needsGoogleSignIn = false,
        )
        assertFalse(unprobedCloud.isConnecting)
        assertFalse(unprobedCloud.isOfflineShown)
    }

    @Test
    fun localHostDoesNotShowOfflineWhileActivelyConnectingThenShowsOfflineOnceSettled() {
        val connecting = ChatOfflinePresentation.evaluate(
            isVerificationMode = false,
            hasPairedBackend = true,
            isDeviceNetworkReachable = true,
            isCloudConversation = false,
            isCloudRelayChannel = true,
            isActiveSessionHostOnline = false,
            isBackendConnecting = true,
            needsGoogleSignIn = false,
        )
        assertTrue(connecting.isConnecting)
        assertFalse(connecting.isOfflineShown)

        val offline = ChatOfflinePresentation.evaluate(
            isVerificationMode = false,
            hasPairedBackend = true,
            isDeviceNetworkReachable = true,
            isCloudConversation = false,
            isCloudRelayChannel = true,
            isActiveSessionHostOnline = false,
            isBackendConnecting = false,
            needsGoogleSignIn = false,
        )
        assertFalse(offline.isConnecting)
        assertTrue(offline.isOfflineShown)
        assertFalse(offline.isNoInternet)
        assertFalse(offline.isGoogleSignInExpired)
    }

    @Test
    fun expiredGoogleSignInSurfacesAsOfflineReauthEvenForCloudConversations() {
        val expired = ChatOfflinePresentation.evaluate(
            isVerificationMode = false,
            hasPairedBackend = true,
            isDeviceNetworkReachable = true,
            isCloudConversation = true,
            isCloudRelayChannel = true,
            isActiveSessionHostOnline = false,
            isBackendConnecting = true,
            needsGoogleSignIn = true,
        )
        assertTrue(expired.isGoogleSignInExpired)
        assertTrue(expired.isOfflineShown)
        assertFalse(expired.isConnecting)
        assertFalse(expired.isNoInternet)
    }

    @Test
    fun noInternetAlwaysShowsOfflineForCloudAndLocal() {
        val cloudNoNet = ChatOfflinePresentation.evaluate(
            isVerificationMode = false,
            hasPairedBackend = true,
            isDeviceNetworkReachable = false,
            isCloudConversation = true,
            isCloudRelayChannel = true,
            isActiveSessionHostOnline = false,
            isBackendConnecting = true,
            needsGoogleSignIn = false,
        )
        assertTrue(cloudNoNet.isNoInternet)
        assertTrue(cloudNoNet.isOfflineShown)
        assertFalse(cloudNoNet.isConnecting)
    }

    @Test
    fun directHostCloudConversationShowsOfflineWhenDirectHostIsOffline() {
        val directOffline = ChatOfflinePresentation.evaluate(
            isVerificationMode = false,
            hasPairedBackend = true,
            isDeviceNetworkReachable = true,
            isCloudConversation = true,
            isCloudRelayChannel = false,
            isActiveSessionHostOnline = false,
            isBackendConnecting = false,
            needsGoogleSignIn = false,
        )
        assertTrue(directOffline.isOfflineShown)
        assertFalse(directOffline.isNoInternet)
        assertFalse(directOffline.isGoogleSignInExpired)
    }

    @Test
    fun verificationAndUnpairedModeNeverShowOffline() {
        val verify = ChatOfflinePresentation.evaluate(
            isVerificationMode = true,
            hasPairedBackend = true,
            isDeviceNetworkReachable = false,
            isCloudConversation = false,
            isCloudRelayChannel = true,
            isActiveSessionHostOnline = false,
            isBackendConnecting = false,
            needsGoogleSignIn = true,
        )
        assertFalse(verify.isOfflineShown)
        assertFalse(verify.isNoInternet)
        assertFalse(verify.isGoogleSignInExpired)
        assertFalse(verify.isConnecting)
    }
}
