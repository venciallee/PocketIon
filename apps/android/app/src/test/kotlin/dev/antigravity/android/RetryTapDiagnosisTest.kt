package dev.antigravity.android

import android.os.Looper
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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

    private fun report(name: String, button: @Composable (onClick: () -> Unit) -> Unit) {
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
        composeRule.onNodeWithTag("button").performClick()
        val seen = runCatching { composeRule.waitUntil(2_000) { asked.get() > 0 } }.isSuccess
        val before = "taps=${taps.get()} effectRan=$seen mainLooperIdle=${shadowOf(Looper.getMainLooper()).isIdle}"
        shadowOf(Looper.getMainLooper()).idle()
        val seenThen = runCatching { composeRule.waitUntil(2_000) { asked.get() > 0 } }.isSuccess
        fail("REPORT $name: $before | after one turn of the main looper: taps=${taps.get()} effectRan=$seenThen")
    }

    @Test
    fun theNewButton() = report("new button") { onClick -> PocketIonInkButton("Retry", onClick, Modifier.testTag("button")) }

    @Test
    fun aPlainSurface() = report("plain surface") { onClick -> Surface(onClick, Modifier.testTag("button")) { Text("Retry") } }

    @Test
    fun aSurfaceWithTheOldPress() = report("surface that is composed again while it is pressed") { onClick ->
        val source = remember { MutableInteractionSource() }
        val isPressed by source.collectIsPressedAsState()
        val scale = if (isPressed) 0.97f else 1f
        Surface(
            onClick = onClick,
            interactionSource = source,
            modifier = Modifier.testTag("button").graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        ) { Text("Retry") }
    }
}
