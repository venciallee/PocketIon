package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.shared.domain.FailedSendRequest

/**
 * Plays `failed` when a message in the open conversation gets its line with Retry: once for each message, however often
 * it is tried. One that had failed before the conversation was opened is only seen.
 */
@Composable
internal fun FailedMessageHaptic(cascadeId: String, failedSend: FailedSendRequest?) {
    val haptics = rememberAntigravityHaptics()
    val felt = remember(cascadeId) { mutableSetOf(failedSend?.messageKey) }
    LaunchedEffect(cascadeId, failedSend) {
        if (failedSend != null && felt.add(failedSend.messageKey)) haptics.failed()
    }
}

private val FailedSendRequest.messageKey: String
    get() = clientMessageId ?: "$stepIndex|$message"
