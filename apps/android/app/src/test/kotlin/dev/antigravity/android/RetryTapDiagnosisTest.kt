package dev.antigravity.android

import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.components.PocketIonInkButton
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Temporary: says in the log of GitHub what a tap does that only writes state. Goes with the next commit. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class RetryTapDiagnosisTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val taps = AtomicInteger()
    private val asked = AtomicInteger()

    /** What Compose uses on a phone to tell a page that state has changed. */
    private fun manager(field: String): Any? = runCatching {
        val type = Class.forName("androidx.compose.ui.platform.GlobalSnapshotManager")
        type.getDeclaredField(field).apply { isAccessible = true }.get(null)
    }.getOrElse { it.toString() }

    private fun report(name: String, afterTheTap: () -> Unit = {}, button: @Composable (onClick: () -> Unit) -> Unit) {
        composeRule.setContent {
            AntigravityTheme {
                var attempt by remember { mutableIntStateOf(0) }
                LaunchedEffect(attempt) { if (attempt > 0) asked.incrementAndGet() }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    button {
                        taps.incrementAndGet()
                        attempt += 1
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val managerBefore = "started=${manager("started")} sent=${manager("sent")}"
        composeRule.onNodeWithTag("button").performClick()
        val rightAfter = "$managerBefore, right after the tap: sent=${manager("sent")} " +
            "mainLooperIdle=${shadowOf(Looper.getMainLooper()).isIdle}"
        afterTheTap()
        val seen = runCatching { composeRule.waitUntil(2_000) { asked.get() > 0 } }.isSuccess
        val before = "taps=${taps.get()} effectRan=$seen mainLooperIdle=${shadowOf(Looper.getMainLooper()).isIdle}"
        shadowOf(Looper.getMainLooper()).idle()
        val seenThen = runCatching { composeRule.waitUntil(2_000) { asked.get() > 0 } }.isSuccess
        fail("REPORT $name: before the tap: $rightAfter | $before | after one turn of the main looper: taps=${taps.get()} effectRan=$seenThen")
    }

    @Test
    fun nothingAfterTheTap() = report("nothing after the tap") { Retry(it) }

    @Test
    fun onlyTheMessageThatStateChanged() =
        report("only Snapshot.sendApplyNotifications", { Snapshot.sendApplyNotifications() }) { Retry(it) }

    @Test
    fun onlyTheLooper() = report("only the main looper", { shadowOf(Looper.getMainLooper()).idle() }) { Retry(it) }

    @Test
    fun waitForIdle() = report("waitForIdle", { composeRule.waitForIdle() }) { Retry(it) }

    @Composable
    private fun Retry(onClick: () -> Unit) = PocketIonInkButton("Retry", onClick, Modifier.testTag("button"))
}
