package dev.antigravity.android

import dev.antigravity.android.core.ui.haptics.AntigravityHaptics

/** Writes down what would be felt. Goes into `LocalAntigravityHaptics`. */
internal class HapticsSpy : AntigravityHaptics {
    val felt = mutableListOf<String>()

    override fun changed(isOn: Boolean?) {
        felt += when (isOn) {
            null -> "changed"
            true -> "on"
            false -> "off"
        }
    }

    override fun sent() {
        felt += "sent"
    }

    override fun worked() {
        felt += "worked"
    }

    override fun failed() {
        felt += "failed"
    }

    override fun needsYou() {
        felt += "needsYou"
    }
}
