package dev.antigravity.android

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.rememberPocketIonLoadingState
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Temporary: which small composition crashes like the chat does. Goes with the next commit. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class MergeDiagnosisTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var id by mutableIntStateOf(0)
    private var isOpen by mutableStateOf(false)

    @Composable
    private fun Dot() = Box(Modifier.size(10.dp))

    /** What is new for every [id], then a box that is always there, [between], and one that comes with [isOpen]. */
    private fun report(
        name: String,
        first: @Composable (Int) -> Unit,
        between: @Composable BoxScope.() -> Unit = {},
        direct: Boolean = false,
    ) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                if (direct) {
                    Box {
                        val state = key(id) { rememberPocketIonLoadingState(isLoading = false) }
                        Box(Modifier.size(if (state.isWaiting) 5.dp else 10.dp)) { Dot() }
                        AnimatedVisibility(visible = !isOpen) { Dot() }
                        if (!isOpen) Dot()
                        if (isOpen) {
                            Dot()
                            Dot()
                        }
                    }
                } else {
                    Box {
                        first(id)
                        Box(Modifier.size(10.dp)) { Dot() }
                        between()
                        if (isOpen) Dot()
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val steps = listOf("open" to { id++; isOpen = true }, "close" to { id++; isOpen = false }, "open again" to { id++; isOpen = true })
        val told = StringBuilder()
        for ((step, change) in steps) {
            val error = runCatching {
                composeRule.runOnIdle { change() }
                composeRule.waitForIdle()
            }.exceptionOrNull()
            told.append(" $step=").append(error?.toString()?.take(90) ?: "fine")
            if (error != null) break
        }
        fail("REPORT $name:$told")
    }

    @Test
    fun keyWithRemember() = report("key { remember }", first = { key(it) { remember { Any() } } })

    @Test
    fun keyWithScope() = report("key { rememberCoroutineScope }", first = { key(it) { rememberCoroutineScope() } })

    @Test
    fun keyWithState() = report("key { rememberPocketIonLoadingState }", first = { key(it) { rememberPocketIonLoadingState(false) } })

    @Test
    fun keyAndHidden() = report(
        "key, then a hidden AnimatedVisibility",
        first = { key(it) { rememberPocketIonLoadingState(false) } },
        between = { AnimatedVisibility(visible = false) { Dot() } },
    )

    @Test
    fun keyAndLeaving() = report(
        "key, then a leaving AnimatedVisibility",
        first = { key(it) { rememberPocketIonLoadingState(false) } },
        between = { AnimatedVisibility(visible = !isOpen) { Dot() } },
    )

    @Test
    fun keyAndGone() = report(
        "key, then a box that goes",
        first = { key(it) { rememberPocketIonLoadingState(false) } },
        between = { if (!isOpen) Dot() },
    )

    @Test
    fun direct() = report("as the chat has it", first = {}, direct = true)
}
