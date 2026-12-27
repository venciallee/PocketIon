package dev.antigravity.android.core.ui.haptics

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import dev.antigravity.shared.model.UeSpec

/**
 * What you feel, named after what happened (`docs/ue/STANDARD.md`, Under the finger). One per act.
 *
 * A tap on a button, a row or a link plays nothing, and the system plays its own for a long press.
 */
interface AntigravityHaptics {
    /** Another value: a switch that is now [isOn], a segment, a step of a slider. */
    fun changed(isOn: Boolean? = null)

    /** Sent or stopped, or speaking starts or ends. */
    fun sent()

    /** It worked, after you waited. */
    fun worked()

    /** It failed: once, when the line with Retry appears. */
    fun failed()

    /** Something needs you while the app is open. Silent here: the notification does it. */
    fun needsYou()
}

/** What the end of an act feels like. Quicker than a wait shows was no wait: you see it, and feel nothing. */
fun AntigravityHaptics.ended(hasWorked: Boolean, waitedMs: Long) {
    if (!hasWorked) {
        failed()
    } else if (waitedMs >= UeSpec.Wait.SHOW) {
        worked()
    }
}

/** A test puts its own here. `null`: those of the phone. */
val LocalAntigravityHaptics = staticCompositionLocalOf<AntigravityHaptics?> { null }

@Composable
fun rememberAntigravityHaptics(): AntigravityHaptics {
    val view = LocalView.current
    return LocalAntigravityHaptics.current ?: remember(view) { ViewHaptics(view) }
}

/** The view asks the phone's settings itself. An Android version that doesn't know a constant stays silent. */
private class ViewHaptics(private val view: View) : AntigravityHaptics {
    override fun changed(isOn: Boolean?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        view.performHapticFeedback(
            when (isOn) {
                null -> HapticFeedbackConstants.SEGMENT_TICK
                true -> HapticFeedbackConstants.TOGGLE_ON
                false -> HapticFeedbackConstants.TOGGLE_OFF
            },
        )
    }

    override fun sent() {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    override fun worked() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    override fun failed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        view.performHapticFeedback(HapticFeedbackConstants.REJECT)
    }

    override fun needsYou() = Unit
}
