package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ComputerFailureWords
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.CancellationException

/**
 * How to say that a write failed: "Couldn’t [couldnt] · why". [computer] is the name of the one that was asked, if it is
 * known, and [instanceUuid] its id when it may be another one than the connected computer.
 */
internal class FailedWrite(
    val couldnt: String,
    val computer: String?,
    val language: AppLanguage,
    val instanceUuid: String? = null,
    /**
     * Said in place of the reason, unless the reason tells what to do: sign in again, update Antigravity, or look whether
     * it worked. Anything else a computer answers helps nobody.
     */
    val withoutReason: String? = null,
)

/**
 * Standardized live-backend capability write wrapper shared across KMP domain stores.
 *
 * - When `client == null` (offline/ESDD verification mode), returns `null` without rolling back
 *   optimistic state so deterministic local journeys succeed cleanly.
 * - When `client != null` (live host), invokes [block]. On any non-cancellation failure, executes
 *   [rollback] and surfaces an honest user-facing message via [onUnsupported] — using
 *   `profile.userFacingUnsupportedMessage(capability)` when the host does not implement the RPC.
 *   Never silently swallows live write errors.
 * - With [failed], that message is a sentence for the screen (see [failureSentence]). Without it, it is the raw error.
 * - A cancelled write is rolled back too: nobody knows whether it arrived, so nothing may say that it did.
 * - [onError] gets what was thrown, for the log.
 */
internal suspend fun <T> performLiveCapabilityWrite(
    client: AntigravityKmpRpcClient?,
    capability: HostCapability,
    onUnsupported: (String) -> Unit,
    rollback: () -> Unit,
    failed: FailedWrite? = null,
    onError: (Throwable) -> Unit = {},
    block: suspend (AntigravityKmpRpcClient) -> T,
): T? {
    if (client == null) return null
    return try {
        block(client)
    } catch (c: CancellationException) {
        rollback()
        throw c
    } catch (e: Throwable) {
        rollback()
        onError(e)
        val message = when {
            failed != null -> client.failureSentence(e, capability, failed)
            ProtocolCompatibilityEngine.isMethodUnimplementedError(e) ->
                client.capabilityProfile().userFacingUnsupportedMessage(capability)
            else -> e.message ?: "${capability.title(AppLanguage.ENGLISH)} failed"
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
    capabilityProfile().userFacingUnsupportedMessage(capability, language, computer)
} else {
    ComputerFailureWords.sentence(
        error = error,
        computer = computer,
        language = language,
        isCloudRelay = channel == RemoteConnectionChannel.CLOUD_RELAY,
    )
}

/** The same about a write, starting with what didn't work. */
internal suspend fun AntigravityKmpRpcClient.failureSentence(
    error: Throwable,
    capability: HostCapability,
    failed: FailedWrite,
): String = if (ProtocolCompatibilityEngine.isMethodUnimplementedError(error)) {
    capabilityProfile(failed.instanceUuid).userFacingUnsupportedMessage(capability, failed.language, failed.computer)
} else {
    failed.withoutReason?.takeUnless { error.tellsWhatToDo } ?: ComputerFailureWords.couldnt(
        what = failed.couldnt,
        error = error,
        computer = failed.computer,
        language = failed.language,
        isCloudRelay = channel == RemoteConnectionChannel.CLOUD_RELAY,
    )
}

private val Throwable.tellsWhatToDo: Boolean
    get() = this is AntigravityRpcError.Unauthorized ||
        (this is AntigravityRpcError.HttpError && (statusCode == 401 || statusCode == 403 || isUnconfirmedWrite))
