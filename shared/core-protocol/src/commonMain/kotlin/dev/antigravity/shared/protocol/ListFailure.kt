package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.SheetListFailure

/**
 * Why a read gave nothing. `null` when the computer doesn't have this request at all.
 *
 * @param channel how the computer is reached. Through the relay a rejected sign-in is the Google one.
 */
public fun Throwable.toListFailure(channel: RemoteConnectionChannel? = null): SheetListFailure? {
    val code = (this as? AntigravityRpcError.HttpError)?.statusCode
    val kind = when {
        this is AntigravityRpcError.Unauthorized || code == 401 || code == 403 -> SheetListFailure.Kind.SIGN_IN
        ProtocolCompatibilityEngine.isMethodUnimplementedError(this) -> return null
        this !is AntigravityRpcError || code in noAnswerCodes -> SheetListFailure.Kind.NO_ANSWER
        else -> SheetListFailure.Kind.OTHER
    }
    return SheetListFailure(kind, message.orEmpty(), isHostRefusal = channel != RemoteConnectionChannel.CLOUD_RELAY)
}

/** -1: the connection broke. */
private val noAnswerCodes = setOf(-1, 408, 502, 503, 504)
