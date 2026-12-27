package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpRect
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.ConversationActivitySheet
import dev.antigravity.android.ui.chat.SwarmHierarchyTreeSection
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ConversationActivityTab
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.SwarmMemberItem
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The marks in the activity sheet: only what waits for you or failed has a dot. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ActivitySwarmMarkUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var view: View

    // Light, because there the words have a darker colour than the dots.
    private val colors = AntigravityDesignTokens.extendedColors(darkTheme = false)
    private val dots = mapOf("amber" to colors.slotAmber, "coral" to colors.slotCoral, "green" to colors.slotEmerald)
    private var board by mutableStateOf(board())

    private fun board(vararg statuses: CortexStepStatus) = SwarmBoardPayload(
        swarmId = "swarm-1",
        title = "Rate limiter",
        members = statuses.mapIndexed { index, status -> SwarmMemberItem(name = "agent-$index", role = "Go", status = status) },
    )

    private fun show(language: AppLanguage = AppLanguage.ENGLISH) = composeRule.setContent {
        view = LocalView.current
        AntigravityTheme(darkTheme = false, language = language) {
            Box(Modifier.fillMaxWidth().testTag("tree")) {
                SwarmHierarchyTreeSection(
                    board = board,
                    waitingCount = board.members.count { it.status == CortexStepStatus.WAITING },
                    onOpenWorker = {},
                )
            }
        }
    }

    /** The dots that are drawn in a part of the page. */
    private fun dotsIn(bounds: DpRect): Set<String> {
        val picture = composeRule.runOnIdle {
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        val scale = view.resources.displayMetrics.density
        fun has(color: Color): Boolean {
            val wanted = color.toArgb()
            for (y in (bounds.top.value * scale).toInt() until (bounds.bottom.value * scale).toInt()) {
                for (x in (bounds.left.value * scale).toInt() until (bounds.right.value * scale).toInt()) {
                    val actual = picture.getPixel(x, y)
                    if (listOf(16, 8, 0).all { abs((wanted shr it and 0xFF) - (actual shr it and 0xFF)) <= 2 }) return true
                }
            }
            return false
        }
        return dots.filterValues(::has).keys
    }

    private fun workerDots(index: Int) = dotsIn(composeRule.onNodeWithTag("swarm-member-agent-$index").getUnclippedBoundsInRoot())

    /** Everything above the agents: the orchestrator's card. */
    private fun orchestratorDots(): Set<String> {
        val tree = composeRule.onNodeWithTag("tree").getUnclippedBoundsInRoot()
        val firstWorker = composeRule.onNodeWithTag("swarm-member-agent-0").getUnclippedBoundsInRoot()
        return dotsIn(DpRect(tree.left, tree.top, tree.right, firstWorker.top))
    }

    private fun assertWord(index: Int, word: String) {
        composeRule.onNode(
            hasText(word) and hasAnyAncestor(hasTestTag("swarm-member-agent-$index")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
    }

    @Test
    fun aFinishedAgentHasNoDotAndStillSaysDone() {
        board = board(CortexStepStatus.DONE, CortexStepStatus.DONE, CortexStepStatus.DONE)
        show()
        for (index in 0..2) {
            assertEquals(emptySet<String>(), workerDots(index))
            assertWord(index, "Done")
        }
        assertEquals("All done, and nobody has to read it", emptySet<String>(), orchestratorDots())
    }

    @Test
    fun aFinishedAgentSaysDoneInChinese() {
        board = board(CortexStepStatus.DONE, CortexStepStatus.WAITING, CortexStepStatus.ERROR)
        show(AppLanguage.ZH_HANS)
        assertEquals(emptySet<String>(), workerDots(0))
        listOf("已完成", "需要确认", "失败").forEachIndexed(::assertWord)
    }

    @Test
    fun whatWaitsIsAmberAndWhatFailedIsCoral() {
        board = board(CortexStepStatus.WAITING, CortexStepStatus.ERROR, CortexStepStatus.IN_PROGRESS)
        show()
        assertEquals(setOf("amber"), orchestratorDots())
        assertEquals(setOf("amber"), workerDots(0))
        assertEquals(setOf("coral"), workerDots(1))
        assertEquals(emptySet<String>(), workerDots(2))
        listOf("Needs you", "Failed", "Running").forEachIndexed(::assertWord)

        composeRule.runOnIdle { board = board(CortexStepStatus.ERROR, CortexStepStatus.CANCELLED) }
        assertEquals(emptySet<String>(), orchestratorDots())
        assertEquals(emptySet<String>(), workerDots(1))
        assertWord(1, "Stopped")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun picture(dark: Boolean, language: AppLanguage, name: String) {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val agents = board(CortexStepStatus.WAITING, CortexStepStatus.IN_PROGRESS, CortexStepStatus.DONE, CortexStepStatus.ERROR)
        coordinator.orchestrationStore.seedFixture(
            overview = coordinator.orchestrationStore.state.value.overview,
            swarmBoard = agents.copy(coordinatorConversationId = coordinator.chatState.value.activeCascadeId),
        )
        composeRule.setContent {
            AntigravityTheme(darkTheme = dark, language = language) {
                ConversationActivitySheet(
                    coordinator = coordinator,
                    onDismiss = {},
                    initialTab = ConversationActivityTab.SWARM,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("swarm-member-agent-2").assertIsDisplayed()
        captureScreenRoboImage("build/outputs/android_ue/SWARM_$name.png")
    }

    @Test
    fun sheetDark() = picture(dark = true, AppLanguage.ENGLISH, "SHEET")

    @Test
    fun sheetLightInChinese() = picture(dark = false, AppLanguage.ZH_HANS, "SHEET_LIGHT_ZH")
}
