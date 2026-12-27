package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RequestedInteraction.MemberKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Nothing can be allowed on the computer that the request doesn't say, and all of what it says can be read before Allow. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ApprovalCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var request by mutableStateOf(RequestedInteraction(kind = MemberKind.PERMISSION))
    private var stepIndex by mutableStateOf(4)

    /** @param room what the composer and the keyboard leave, or null in the conversation, where the page scrolls. */
    private fun show(asked: RequestedInteraction, room: Dp? = null, fontScale: Float = 1f) {
        request = asked
        composeRule.setContent {
            AntigravityTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Box(Modifier.heightIn(max = room ?: Dp.Infinity)) {
                        GenericFallbackInteractionCard(
                            step = CascadeStep(
                                cascadeId = "chat-that-asks",
                                stepIndex = stepIndex,
                                type = CortexStepType.GENERIC,
                                status = CortexStepStatus.WAITING,
                                requestedInteraction = request,
                            ),
                            requested = request,
                            isRoomLimited = room != null,
                            onResolve = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun permission(action: String, target: String, pattern: String? = null, reason: String? = null) = RequestedInteraction(
        kind = MemberKind.PERMISSION,
        permission = PermissionInteractionSpec(action = action, target = target, suggestedPersistPattern = pattern, reason = reason),
        rawMemberKey = "permission",
    )

    private fun node(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true)

    private fun assertOffers(here: Boolean, always: Boolean) {
        node("btn-generic-gate-allow-4").assertExists()
        node("menu-approval-allow-chat").run { if (here) assertExists() else assertDoesNotExist() }
        node("menu-approval-always-allow").run { if (always) assertExists() else assertDoesNotExist() }
    }

    private fun assertRemembers(pattern: String) {
        composeRule.onNode(hasText(pattern) and hasAnyAncestor(hasTestTag("approval-remembers")), useUnmergedTree = true)
            .assertIsDisplayed()
            .assertNotCut()
    }

    @Test
    fun `a command with a risk says what is remembered in this conversation`() {
        show(permission("command", "rm -rf build", pattern = "rm *"))
        node("approval-risk-line").assertIsDisplayed()
        assertOffers(here = true, always = false)
        assertRemembers("rm *")
    }

    @Test
    fun `a long pattern is shown to its end`() {
        val pattern = "docker compose --file deploy/compose.yaml --project-name orders run --rm migrate " +
            "--source /srv/orders/migrations --target /srv/orders/data --verbose *"
        show(permission("command", "docker compose ps", pattern = pattern))
        assertOffers(here = true, always = true)
        assertRemembers(pattern)
    }

    @Test
    fun `nothing is said to be remembered beyond the command itself`() {
        show(permission("command", "go test ./internal", pattern = "go test ./internal"))
        assertOffers(here = true, always = true)
        node("approval-remembers").assertDoesNotExist()
    }

    @Test
    fun `an answer that only says yes or no offers nothing that lasts longer`() {
        show(RequestedInteraction(kind = MemberKind.RUN_COMMAND))
        listOf(
            MemberKind.RUN_COMMAND,
            MemberKind.MCP,
            MemberKind.READ_URL_CONTENT,
            MemberKind.OPEN_BROWSER_URL,
            MemberKind.BROWSER_ACTION,
        ).forEach { kind ->
            request = RequestedInteraction(kind = kind, rawMemberKey = kind.wireKey)
            composeRule.waitForIdle()
            assertOffers(here = false, always = false)
        }
        request = RequestedInteraction(kind = MemberKind.FILE_PERMISSION, rawMemberKey = "filePermission")
        composeRule.waitForIdle()
        assertOffers(here = true, always = true)
    }

    @Test
    fun `the reason of the computer is the line of risk, and is asked about every time`() {
        show(permission("write_file", "/srv/orders/config.yaml", reason = "Outside of the workspace"))
        composeRule.onNodeWithText("Outside of the workspace", useUnmergedTree = true).assertIsDisplayed()
        assertOffers(here = true, always = false)

        request = permission("write_file", "/srv/orders/config.yaml", reason = " ")
        composeRule.waitForIdle()
        node("approval-risk-line").assertDoesNotExist()
        assertOffers(here = true, always = true)
    }

    @Test
    fun `nine lines without room for them scroll`() {
        show(permission("command", (1..9).joinToString("\n") { "echo step $it" }), room = 340.dp)
        node("btn-approval-expand-4").assertDoesNotExist()
        assertTrue("it scrolls", composeRule.assertWholeCommandCanBeRead(4) > 0f)
        node("btn-generic-gate-allow-4").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `with next to no room the card scrolls and the command comes before Allow`() {
        show(permission("command", "rm -rf build", pattern = "rm *"), room = 200.dp, fontScale = 2f)
        composeRule.assertWholeCommandCanBeRead(4)
        val command = node("approval-command-scroll-4").getUnclippedBoundsInRoot()
        assertTrue("a line of it at least", command.bottom - command.top >= 38.dp)
        assertTrue("above Allow", command.bottom <= node("btn-generic-gate-allow-4").getUnclippedBoundsInRoot().top)
        node("approval-command-scroll-4").performScrollTo().assertIsDisplayed()
        listOf("btn-generic-gate-allow-4", "menu-approval-allow-chat", "approval-remembers").forEach {
            node(it).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `Deny and Allow stay at the foot while the rest scrolls under them`() {
        show(permission("command", (1..60).joinToString("\n") { "echo step $it" }), room = 280.dp, fontScale = 2f)
        val before = node("btn-generic-gate-allow-4").getUnclippedBoundsInRoot()
        assertEquals("the margin under them", 16f, (280.dp - before.bottom).value, 1f)
        node("approval-card-scroll").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 40f) }
        composeRule.waitForIdle()
        assertTrue("the rest is moved", composeRule.verticalScroll("approval-card-scroll").value() > 0f)
        assertEquals(before, node("btn-generic-gate-allow-4").getUnclippedBoundsInRoot())
    }

    @Test
    fun `without room for the command over them the buttons scroll along`() {
        show(permission("command", "rm -rf build", pattern = "rm *"), room = 120.dp, fontScale = 2f)
        val command = node("approval-command-scroll-4").getUnclippedBoundsInRoot()
        assertTrue("under the command", command.bottom <= node("btn-generic-gate-allow-4").getUnclippedBoundsInRoot().top)
        listOf("approval-command-scroll-4", "btn-generic-gate-allow-4", "menu-approval-allow-chat").forEach {
            node(it).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `the next request starts at its first line`() {
        fun command(name: String) = permission("command", (1..60).joinToString("\n") { "echo $name $it" })
        show(command("first"), room = 200.dp)
        listOf("approval-card-scroll", "approval-command-scroll-4").forEach { tag ->
            node(tag).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 40f) }
            composeRule.waitForIdle()
            assertTrue("$tag is moved", composeRule.verticalScroll(tag).value() > 0f)
        }
        stepIndex = 5
        request = command("second")
        composeRule.waitForIdle()
        listOf("approval-card-scroll", "approval-command-scroll-5").forEach { tag ->
            assertEquals(tag, 0f, composeRule.verticalScroll(tag).value())
        }
    }
}

internal fun ComposeTestRule.verticalScroll(tag: String) =
    onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]

/** All of the command is in the well: none of it is cut off, and what isn't in sight is reached by scrolling. Returns how far that is. */
internal fun ComposeTestRule.assertWholeCommandCanBeRead(stepIndex: Int): Float {
    val well = "approval-command-scroll-$stepIndex"
    val command = onNode(hasAnyAncestor(hasTestTag(well)) and keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .assertNotCut()
    val inSight = onNodeWithTag(well, useUnmergedTree = true).fetchSemanticsNode().size.height
    val further = verticalScroll(well).maxValue()
    assertTrue("the end is out of reach", inSight + further >= command.size.height)
    return further
}

private fun SemanticsNodeInteraction.assertNotCut(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    val layout = layouts.single()
    assertFalse("cut: ${layout.layoutInput.text}", layout.didOverflowHeight || (0 until layout.lineCount).any(layout::isLineEllipsized))
    return layout
}
