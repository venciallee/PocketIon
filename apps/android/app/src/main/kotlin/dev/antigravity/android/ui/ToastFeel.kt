package dev.antigravity.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.ActionFeedbackFeel
import kotlinx.coroutines.CancellationException

/** Plays how a toast ends its act, once it can be seen. [coordinator] says how, and that it wasn't played yet. */
@Composable
internal fun ToastHaptics(coordinator: AntigravityCoreCoordinator) {
    val haptics = rememberAntigravityHaptics()
    val toast = LocalPocketIonToast.current.visible
    LaunchedEffect(toast) {
        when (toast?.let { coordinator.takeActionFeedbackFeel(it.id) }) {
            ActionFeedbackFeel.WORKED -> haptics.worked()
            ActionFeedbackFeel.FAILED -> haptics.failed()
            null -> Unit
        }
    }
}

/**
 * Connecting, which somebody asked for, ended with [error]. Not felt when it was stopped by hand, when there is no
 * network, or when nothing on the screen says that it failed.
 */
internal fun AntigravityHaptics.connectingFailed(error: Throwable?, connection: ConnectionState) {
    if (error is CancellationException || connection.errorText.isNullOrBlank() || !connection.isDeviceNetworkReachable) return
    failed()
}
