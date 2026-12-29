package dev.antigravity.android.ui

import android.os.SystemClock
import android.util.Log
import dev.antigravity.android.core.platform.CloudRelayCookieBridge
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.ui.pairing.CloudRelayCapturedSession
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.SapisidHashGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun retryCloudRelayConnection(
    coordinator: AntigravityCoreCoordinator,
    targetStr: String,
    haptics: AntigravityHaptics,
    currentRoute: () -> AppRoute,
    setUserExplicitlyOpenedPairing: (Boolean) -> Unit,
    navigateTo: (AppRoute) -> Unit,
) {
    val parsedTarget = RemoteHostInstance.parseRemoteControlTarget(targetStr)
    val canonicalUrl = parsedTarget?.canonicalRelayUrlString ?: targetStr
    val relayHost = (parsedTarget?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN)
        .removePrefix("https://")
        .removePrefix("http://")
    val existingCookie = withContext(Dispatchers.IO) {
        CloudRelayCookieBridge.extractSessionCookieHeaderForHost(relayHost)
    }
    if (existingCookie.isNullOrBlank()) {
        navigateTo(AppRoute.CloudRelaySignIn(canonicalUrl))
        return
    }
    coordinator.beginOptimisticConnectingSession(
        hostName = parsedTarget?.instanceId.orEmpty(),
        channel = RemoteConnectionChannel.CLOUD_RELAY,
        endpointUrlString = canonicalUrl,
        instanceId = parsedTarget?.instanceId,
    )
    setUserExplicitlyOpenedPairing(false)
    navigateTo(AppRoute.NewConversationHome)
    val askedAtMs = SystemClock.elapsedRealtime()
    val result = runCatching {
        coordinator.connectCloudRelay(
            relayUrlString = canonicalUrl,
            sessionCookie = existingCookie,
            authUser = parsedTarget?.authUser,
        )
    }
    val failure = result.exceptionOrNull()
    val isApiKeyFailure = failure is AntigravityRpcError.HttpError &&
        SapisidHashGenerator.isInvalidApiKeyError(failure.statusCode, failure.body)
    if (result.isSuccess) {
        haptics.ended(hasWorked = true, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
        if (currentRoute() is AppRoute.Pairing) {
            navigateTo(AppRoute.NewConversationHome)
        }
    } else if (failure is AntigravityRpcError.Unauthorized || isApiKeyFailure) {
        navigateTo(AppRoute.CloudRelaySignIn(canonicalUrl))
    } else {
        haptics.connectingFailed(failure, coordinator.connectionState.value)
        if (!coordinator.connectionState.value.hasPairedBackend) {
            navigateTo(AppRoute.Pairing)
        }
    }
}

internal suspend fun handleCloudRelayAuthenticated(
    coordinator: AntigravityCoreCoordinator,
    routeTargetRelayUrl: String,
    captured: CloudRelayCapturedSession,
    haptics: AntigravityHaptics,
    pageBehindSignIn: AppRoute?,
    currentRoute: () -> AppRoute,
    setLastCloudRelayTargetUrl: (String) -> Unit,
    setUserExplicitlyOpenedPairing: (Boolean) -> Unit,
    navigateTo: (AppRoute) -> Unit,
) {
    val effectiveUrl = RemoteHostInstance.resolveEffectiveRelayTarget(
        scannedInput = routeTargetRelayUrl,
        webViewFinalUrl = captured.finalUrl,
    )
    setLastCloudRelayTargetUrl(effectiveUrl)
    val parsedTarget = RemoteHostInstance.parseRemoteControlTarget(effectiveUrl)
    val ckSummary = SapisidHashGenerator.summarizeCookieNames(captured.cookieHeader)
    val keySummary = captured.relayApiKey?.let { "len:${it.length}" } ?: "none"
    Log.i(
        "CloudRelay",
        "Android handshake start target=$effectiveUrl authUser=${captured.authUser ?: "auto"} key=$keySummary ck=$ckSummary",
    )
    coordinator.beginOptimisticConnectingSession(
        hostName = parsedTarget?.instanceId.orEmpty(),
        channel = RemoteConnectionChannel.CLOUD_RELAY,
        endpointUrlString = effectiveUrl,
        instanceId = parsedTarget?.instanceId,
    )
    setUserExplicitlyOpenedPairing(false)
    navigateTo(pageBehindSignIn ?: AppRoute.NewConversationHome)
    val askedAtMs = SystemClock.elapsedRealtime()
    val result = runCatching {
        coordinator.connectCloudRelay(
            relayUrlString = effectiveUrl,
            sessionCookie = captured.cookieHeader,
            authUser = captured.authUser,
            relayApiKey = captured.relayApiKey,
        )
    }
    if (result.isSuccess) {
        haptics.ended(hasWorked = true, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
        val hs = result.getOrNull()
        Log.i(
            "CloudRelay",
            "Android handshake OK host=${hs?.resolvedHostname} instances=${hs?.availableRelayInstances?.size} latencyMs=${hs?.latencyMs}",
        )
        if (currentRoute() is AppRoute.Pairing) {
            navigateTo(AppRoute.NewConversationHome)
        }
    } else {
        Log.w(
            "CloudRelay",
            "Android handshake failed: ${result.exceptionOrNull()?.message}",
        )
        haptics.connectingFailed(result.exceptionOrNull(), coordinator.connectionState.value)
        if (!coordinator.connectionState.value.hasPairedBackend) {
            navigateTo(AppRoute.Pairing)
        }
    }
}

internal suspend fun submitRemoteControlLink(
    coordinator: AntigravityCoreCoordinator,
    rawLink: String,
    haptics: AntigravityHaptics,
    currentRoute: () -> AppRoute,
    setLastCloudRelayTargetUrl: (String) -> Unit,
    setUserExplicitlyOpenedPairing: (Boolean) -> Unit,
    navigateTo: (AppRoute) -> Unit,
) {
    val trimmed = rawLink.trim()
    val relayTarget = RemoteHostInstance.parseRemoteControlTarget(trimmed)
    if (relayTarget != null) {
        setLastCloudRelayTargetUrl(relayTarget.canonicalRelayUrlString)
        val relayHost = relayTarget.relayOrigin
            .removePrefix("https://")
            .removePrefix("http://")
        val existingCookie = withContext(Dispatchers.IO) {
            CloudRelayCookieBridge.extractSessionCookieHeaderForHost(relayHost)
        }
        if (existingCookie.isNullOrBlank()) {
            navigateTo(AppRoute.CloudRelaySignIn(relayTarget.canonicalRelayUrlString))
            return
        }
        coordinator.beginOptimisticConnectingSession(
            hostName = relayTarget.instanceId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrlString = relayTarget.canonicalRelayUrlString,
            instanceId = relayTarget.instanceId,
        )
        setUserExplicitlyOpenedPairing(false)
        navigateTo(AppRoute.NewConversationHome)
        val connect: suspend () -> Unit = {
            coordinator.connectCloudRelay(
                relayUrlString = relayTarget.canonicalRelayUrlString,
                sessionCookie = existingCookie,
                authUser = relayTarget.authUser,
            )
        }
        val askedAtMs = SystemClock.elapsedRealtime()
        val result = runCatching { connect() }
        if (result.isSuccess) {
            haptics.ended(hasWorked = true, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
            if (currentRoute() is AppRoute.Pairing) {
                navigateTo(AppRoute.NewConversationHome)
            }
        } else if (result.exceptionOrNull() is AntigravityRpcError.Unauthorized) {
            navigateTo(AppRoute.CloudRelaySignIn(relayTarget.canonicalRelayUrlString))
        } else if (coordinator.connectionState.value.hasPairedBackend) {
            // The toast is felt by itself.
            result.exceptionOrNull()?.let { coordinator.sayPairingLinkFailed(it, again = connect) }
        } else {
            haptics.connectingFailed(result.exceptionOrNull(), coordinator.connectionState.value)
            navigateTo(AppRoute.Pairing)
        }
    } else {
        val askedAtMs = SystemClock.elapsedRealtime()
        if (coordinator.openPairingLink(trimmed)) {
            haptics.ended(hasWorked = true, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
            navigateTo(AppRoute.NewConversationHome)
        } else if (!coordinator.connectionState.value.hasPairedBackend) {
            // The page to pair on says why. Beside a paired computer a toast does, and is felt by itself.
            haptics.connectingFailed(null, coordinator.connectionState.value)
        }
    }
}
