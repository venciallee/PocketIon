package dev.antigravity.shared.domain

import dev.antigravity.shared.model.HostRemovalFailure
import dev.antigravity.shared.protocol.AntigravityRpcError

/** The computer is online or in use, so nothing was sent to the relay. */
internal class HostNotRemovableException(val failure: HostRemovalFailure) :
    IllegalStateException("Cannot remove this computer. ${failure.reasonEn}.")

/** What to tell the user about a failed removal. */
internal fun hostRemovalFailure(error: Throwable): HostRemovalFailure = when {
    error is HostNotRemovableException -> error.failure
    error is AntigravityRpcError.Unauthorized -> HostRemovalFailure.SignInExpired
    error is AntigravityRpcError.HttpError && error.statusCode !in TIMEOUT_STATUS_CODES ->
        HostRemovalFailure.ServerError(error.statusCode)
    else -> HostRemovalFailure.Unreachable
}

/** The RPC client also reports its own timeouts with these codes. */
private val TIMEOUT_STATUS_CODES = setOf(408, 504)
