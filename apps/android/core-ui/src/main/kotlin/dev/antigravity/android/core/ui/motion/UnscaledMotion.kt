package dev.antigravity.android.core.ui.motion

import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext

private object UnscaledMotion : MotionDurationScale {
    override val scaleFactor: Float get() = 1f
}

/**
 * Remove animations sets the system's animator scale to 0, and Compose then skips every animation.
 * The 200 ms fade that takes the place of movement has to keep its length.
 */
suspend fun <T> withUnscaledMotion(block: suspend CoroutineScope.() -> T): T =
    withContext(UnscaledMotion, block)
