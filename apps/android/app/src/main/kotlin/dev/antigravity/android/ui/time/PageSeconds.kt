package dev.antigravity.android.ui.time

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.UeTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** The seconds of a page: one loop for all its running clocks, and only while one of them is on the screen. */
@Stable
internal class PageSeconds(private val clock: () -> Long) {
    private var clocks by mutableIntStateOf(0)
    private var counted by mutableStateOf<Long?>(null)

    /** Read directly while nothing counts yet, so that the first picture of a clock is right. */
    val now: Long get() = counted ?: clock().floorDiv(1_000L)

    val isCounting: Boolean get() = counted != null

    suspend fun count() {
        try {
            snapshotFlow { clocks > 0 }.collectLatest { isShown ->
                if (!isShown) counted = null
                while (isShown) {
                    val ms = clock()
                    counted = ms.floorDiv(1_000L)
                    delay(1_000L - ms.mod(1_000L))
                }
            }
        } finally {
            counted = null
        }
    }

    @Composable
    fun CountWhileShown() {
        DisposableEffect(this) {
            clocks += 1
            onDispose { clocks -= 1 }
        }
    }
}

@Composable
internal fun rememberPageSeconds(): PageSeconds {
    val clock = LocalPageClock.current
    val seconds = remember(clock) { PageSeconds(clock) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(seconds, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { seconds.count() }
    }
    return seconds
}

/** How long a run has been going: `0:42`. TalkBack hears a length instead, `42 seconds`, then only whole minutes: `6 minutes`. */
@Composable
internal fun RunningClock(
    startedAtMs: Long?,
    seconds: PageSeconds,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = LocalPocketIonStyle.current.typography.bodySmall,
) {
    if (startedAtMs == null || startedAtMs <= 0L) return
    seconds.CountWhileShown()
    if (!UeTime.isKnown(startedAtMs, seconds.now * 1_000L)) return
    val elapsed = (seconds.now - startedAtMs.floorDiv(1_000L)).coerceAtLeast(0L)
    TimeLabel(
        text = UeTime.clock(elapsed),
        spoken = UeTime.took(elapsed, LocalAppLanguage.current, UeTime.Style.VOICE),
        modifier = modifier,
        textStyle = textStyle,
    )
}
