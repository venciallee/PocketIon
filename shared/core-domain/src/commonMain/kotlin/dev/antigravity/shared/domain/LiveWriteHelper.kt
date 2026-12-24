package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ComputerFailureWords
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.CancellationException

/**
 * Standardized live-backend capability write wrapper shared across KMP domain stores.
 *
 * - When `client == null` (offline/ESDD verification mode), returns `null` without rolling back
 *   optimistic state so deterministic local journeys succeed cleanly.
 * - When `client != null` (live host), invokes [block]. On any non-cancellation failure, executes
 *   [rollback] and surfaces an honest user-facing message via [onUnsupported] — using
 *   `profile.userFacingUnsupportedMessage(capability)` when the host does not implement the RPC.
 *   Never silently swallows live write errors.
 * - With a [language], that message is a sentence for the screen (see [failureSentence]). Without one it is the raw error.
 */
internal suspend fun <T> performLiveCapabilityWrite(
    client: AntigravityKmpRpcClient?,
    capability: HostCapability,
    onUnsupported: (String) -> Unit,
    rollback: () -> Unit,
    language: AppLanguage? = null,
    block: suspend (AntigravityKmpRpcClient) -> T,
): T? {
    if (client == null) return null
    return try {
        block(client)
    } catch (c: CancellationException) {
        throw c
    } catch (e: Throwable) {
        rollback()
        val message = when {
            language != null -> client.failureSentence(e, capability, language)
            ProtocolCompatibilityEngine.isMethodUnimplementedError(e) ->
                client.capabilityProfile().userFacingUnsupportedMessage(capability)
            else -> e.message ?: "${capability.displayTitle} failed"
        }
        onUnsupported(message)
        null
    }
}

/**
 * Why a call to this client failed, for the screen: that the computer needs a newer Antigravity, or what went wrong.
 * [computer] is the name of the computer that was asked, or `null` when it isn't certain which one it was.
 */
internal suspend fun AntigravityKmpRpcClient.failureSentence(
    error: Throwable,
    capability: HostCapability,
    language: AppLanguage,
    computer: String? = null,
): String = if (ProtocolCompatibilityEngine.isMethodUnimplementedError(error)) {
    capabilityProfile().userFacingUnsupportedMessage(capability, language)
} else {
    ComputerFailureWords.sentence(
        error = error,
        computer = computer,
        language = language,
        isCloudRelay = channel == RemoteConnectionChannel.CLOUD_RELAY,
    )
}
