package dev.antigravity.android

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The offline demo goes on like the real app: what somebody does in it has an effect. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-w412dp-h915dp-xhdpi")
class OfflineDemoUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)

    /** Home's rows under "Needs you", without the number beside the words. */
    private val asksOnHome = SemanticsMatcher("asks on Home") {
        val tag = it.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
        tag == "home-needs-approval-banner" || tag.startsWith("home-needs-approval-item-")
    }

    @Before
    fun setUp() = coordinator.enterInteractiveDemoMode()

    @After
    fun tearDown() = runBlocking { coordinator.close() }

    private fun show() {
        composeRule.setContent { AntigravityAppRoot(coordinator = coordinator) }
        waitFor("home-composer-card")
    }

    private fun isThere(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil(WAIT_MS) { isThere(tag) }

    private fun tap(tag: String) {
        waitFor(tag)
        composeRule.onNodeWithTag(tag).performClick()
        composeRule.waitForIdle()
    }

    private fun openFromSidebar(cascadeId: String) {
        tap("btn-sidebar")
        waitFor("conversation-row-$cascadeId")
        composeRule.onNodeWithTag("conversation-row-$cascadeId").performScrollTo()
        tap("conversation-row-$cascadeId")
        waitFor("chat-steps-list")
    }

    @Test
    fun allowInAConversationTakesItOutOfNeedsYouAndStopEndsIt() {
        show()
        val before = composeRule.onAllNodes(asksOnHome).fetchSemanticsNodes().size
        assertTrue("Home asks for something", before > 0)

        openFromSidebar(ASKING)
        tap("btn-command-allow-biometric")
        waitFor("composer-btn-stop")
        tap("composer-btn-stop")
        composeRule.waitUntil(WAIT_MS) { !isThere("composer-btn-stop") }
        assertFalse(coordinator.isCascadeActivelyStreaming(ASKING))

        tap("btn-chat-back")
        waitFor("home-composer-card")
        composeRule.waitUntil(WAIT_MS) { composeRule.onAllNodes(asksOnHome).fetchSemanticsNodes().size == before - 1 }
    }

    @Test
    fun aMessageFromHomeOpensAConversationOfItsOwn() {
        coordinator.selectProjectForCurrentScope("web-console")
        show()
        composeRule.onNodeWithTag("home-composer-input").performTextInput(MESSAGE)
        tap("btn-home-send")
        waitFor("chat-steps-list")

        val opened = coordinator.chatState.value.activeCascadeId
        val row = coordinator.syncState.value.summaries.first { it.cascadeId == opened }
        assertTrue("It landed in $opened", opened.startsWith("demo-"))
        assertEquals("web-console", row.projectSlug)
        assertTrue(row.isCloud)
        composeRule.waitUntil(WAIT_MS) { composeRule.onAllNodes(hasText(MESSAGE)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aConversationThatIsDoneIsNotEmpty() {
        show()
        openFromSidebar("cas-upgrade-go")
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodes(hasText("Upgrade ledger-svc to Go 1.25", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun projectFilesAreThoseOfTheChosenProjectAndNoneIsTicked() {
        coordinator.selectProjectForCurrentScope("web-console")
        // The last conversation was in the other project.
        coordinator.chatStore.setActiveCascade(ASKING)
        show()
        tap("btn-add-context")
        tap("ctx-menu-files")
        waitFor("context-candidate-ctx-tokens")
        assertFalse(isThere("context-candidate-ctx-ratelimit"))
        tap("context-candidate-ctx-tokens")
        tap("btn-add-context-apply")
        assertEquals(listOf("@tokens.ts"), coordinator.workspaceStore.state.value.attachedComposerChips.map { it.label })
    }

    @Test
    fun allComputersIsWhatTheButtonSaysAfterwards() {
        show()
        tap("host-switcher-pill")
        tap("host-option-all")
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodes(hasText("All computers")).fetchSemanticsNodes().isNotEmpty() && !isThere("host-option-all")
        }
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val ASKING = "cas-rate-limiter"
        const val MESSAGE = "Make the header smaller"
    }
}
