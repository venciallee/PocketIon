package dev.antigravity.android

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics
import dev.antigravity.android.core.ui.components.keepsEndInView
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EsddVerifySceneCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A tap on the input box brings up the keyboard, which moves the page on every frame of its animation. That may
 * lay the page out again, but must not compose it again: composing Home or a conversation takes longer than a frame.
 */
@OptIn(InternalComposeTracingApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class KeyboardRecompositionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var isCounting = false
    private val composed = mutableMapOf<String, Int>()

    @After
    fun stopCounting() {
        isCounting = false
    }

    @Test
    fun theKeyboardOnHomeOnlyLaysThePageOutAgain() {
        checkKeyboard(EsddVerifySceneCase.AGENTS_HOME, input = "home-composer-input", page = "AgentsHomeScreen.kt")
    }

    @Test
    fun theKeyboardInChatOnlyLaysThePageOutAgain() {
        checkKeyboard(EsddVerifySceneCase.CHAT_AND_COMPOSER, input = "composer-text-input", page = "CascadeChatScreen.kt")
    }

    @Test
    fun aListAtItsEndMovesWithTheKeyboardInTheSameFrame() {
        val listState = LazyListState()
        val seen = mutableListOf<Int>()
        composeRule.setContent {
            Column(Modifier.fillMaxSize().imePadding()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onGloballyPositioned {
                            seen += AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(listState.layoutInfo)
                        }
                        .keepsEndInView(listState) { true },
                ) {
                    items(count = 60) { Box(Modifier.fillMaxWidth().height((40 + it % 7 * 30).dp)) }
                }
                Box(Modifier.fillMaxWidth().height(56.dp))
            }
        }
        composeRule.runOnIdle { listState.requestScrollToItem(59) }
        composeRule.waitForIdle()
        assertEquals(0, AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(listState.layoutInfo))

        seen.clear()
        (1..FRAMES).forEach { frame ->
            setKeyboardHeight(KEYBOARD_PX * frame / FRAMES)
            composeRule.waitForIdle()
        }
        (FRAMES - 1 downTo 0).forEach { frame ->
            setKeyboardHeight(KEYBOARD_PX * frame / FRAMES)
            composeRule.waitForIdle()
        }
        assertTrue("Each keyboard frame must lay the list out: $seen", seen.size >= FRAMES * 2)
        assertEquals("The end must be in view in every frame: $seen", setOf(0), seen.toSet())
    }

    private fun checkKeyboard(scene: EsddVerifySceneCase, input: String, page: String) {
        Composer.setTracer(
            object : CompositionTracer {
                override fun isTraceInProgress(): Boolean = isCounting
                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                    composed.merge(info, 1, Int::plus)
                }
                override fun traceEventEnd() = Unit
            },
        )
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
                initialVerifyScene = scene,
            )
        }
        composeRule.waitForIdle()

        isCounting = true
        composeRule.onNodeWithTag(input).performClick()
        composeRule.waitForIdle()
        // The input box itself opens; what stands around it stays as it is.
        val composedByTap = composed.values.sum()
        assertTrue("A tap on the input box composed too much: ${top()}", composedByTap in 1..400)

        val composedByFrame = (1..FRAMES).map { frame ->
            composed.clear()
            setKeyboardHeight(KEYBOARD_PX * frame / FRAMES)
            composeRule.waitForIdle()
            composed.filterKeys { page in it }.values.sum()
        }
        // The first frame may bring in "scroll to the end". No frame after it may compose the page.
        assertEquals("Composed per keyboard frame: $composedByFrame, last: ${top()}", 0, composedByFrame.drop(1).sum())
    }

    private fun top(): String = composed.entries.sortedByDescending { it.value }.take(12).joinToString { "${it.value}x ${it.key}" }

    private fun setKeyboardHeight(px: Int) {
        composeRule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px))
                .setVisible(WindowInsetsCompat.Type.ime(), px > 0)
                .build()
            ViewCompat.dispatchApplyWindowInsets(checkNotNull(composeRule.activity.window.decorView.composeView()), insets)
        }
    }

    private fun View.composeView(): View? {
        if (javaClass.simpleName == "AndroidComposeView") return this
        val group = this as? ViewGroup ?: return null
        return (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).composeView() }
    }

    private companion object {
        const val FRAMES = 6
        const val KEYBOARD_PX = 900
    }
}
