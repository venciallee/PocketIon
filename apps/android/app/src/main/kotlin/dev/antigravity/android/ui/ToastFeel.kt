package dev.antigravity.android.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone

/** Plays how a toast ends an act, when [toast] is on the screen. [isComputerThere]: the act could work at all. */
@Composable
internal fun ToastHaptics(toast: ActionFeedback?, isComputerThere: Boolean) {
    val haptics = rememberAntigravityHaptics()
    val last = remember { LastToast() }
    LaunchedEffect(toast) {
        // A sheet that covered it is closed: the same one comes back.
        if (toast != null && toast !== last.played) {
            haptics.play(toast, replacing = last.shown, isComputerThere = isComputerThere)
            last.played = toast
        }
        last.shown = toast
    }
}

private class LastToast(var played: ActionFeedback? = null, var shown: ActionFeedback? = null)

/** `failed` for the one that says so, `worked` for the one that takes the place of a ring. The others are only seen. */
internal fun AntigravityHaptics.play(toast: ActionFeedback, replacing: ActionFeedback?, isComputerThere: Boolean) {
    when (toast.tone) {
        // Without the computer it was no try: the toast only says why it can't work now.
        ActionFeedbackTone.ERROR -> if (isComputerThere || !toast.kind.needsComputer) failed()
        ActionFeedbackTone.SUCCESS -> if (replacing?.tone == ActionFeedbackTone.PROGRESS) worked()
        ActionFeedbackTone.NEUTRAL, ActionFeedbackTone.PROGRESS -> Unit
    }
}

private val ActionFeedbackKind.needsComputer: Boolean
    get() = when (this) {
        ActionFeedbackKind.PIN, ActionFeedbackKind.UNPIN,
        ActionFeedbackKind.ARCHIVE, ActionFeedbackKind.UNARCHIVE,
        ActionFeedbackKind.MARK_READ, ActionFeedbackKind.SYNC,
        -> true
        ActionFeedbackKind.COPY_ID, ActionFeedbackKind.GENERAL -> false
    }

/** With TalkBack a toast with a button stays until it is closed. */
@Composable
internal fun ToastsWaitForScreenReader(coordinator: AntigravityCoreCoordinator) {
    val context = LocalContext.current
    DisposableEffect(coordinator, context) {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val listener = AccessibilityManager.TouchExplorationStateChangeListener(coordinator::setScreenReaderOn)
        coordinator.setScreenReaderOn(manager?.isTouchExplorationEnabled == true)
        manager?.addTouchExplorationStateChangeListener(listener)
        onDispose {
            manager?.removeTouchExplorationStateChangeListener(listener)
            coordinator.setScreenReaderOn(false)
        }
    }
}
