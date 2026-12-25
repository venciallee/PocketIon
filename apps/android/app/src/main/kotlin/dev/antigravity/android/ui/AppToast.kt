package dev.antigravity.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.antigravity.android.core.ui.components.PocketIonToast
import dev.antigravity.android.core.ui.components.rememberIsScreenReaderOn
import dev.antigravity.shared.domain.AntigravityCoreCoordinator

/** The app's one toast. The coordinator keeps its time and its Undo; the screens only see [PocketIonToast]. */
@Composable
internal fun rememberPocketIonToast(coordinator: AntigravityCoreCoordinator): PocketIonToast {
    val scope = rememberCoroutineScope()
    val toast = remember(coordinator, scope) {
        PocketIonToast(
            scope = scope,
            onPost = coordinator::postActionFeedback,
            onAction = coordinator::invokeCurrentActionFeedbackAction,
            onDismiss = coordinator::dismissActionFeedback,
            onHold = coordinator::setActionFeedbackHeld,
        )
    }
    LaunchedEffect(toast) {
        coordinator.currentActionFeedback.collect(toast::update)
    }
    val isScreenReaderOn = rememberIsScreenReaderOn()
    LaunchedEffect(coordinator, isScreenReaderOn) {
        coordinator.setScreenReaderOn(isScreenReaderOn)
    }
    return toast
}
