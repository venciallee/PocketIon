package dev.antigravity.android

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.WORKING_RING_TEST_TAG
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.model.UeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real Android Emulator Instrumented E2E test suite executed on GitHub Actions `ubuntu-latest` KVM runners.
 * Routes via `pocketion://verify/<case>` deep links to validate live Activity startup, Compose rendering,
 * and interactive journeys across all aligned UE boards on a real Android 16 (API 36) runtime.
 */
@RunWith(AndroidJUnit4::class)
class AndroidEmulatorE2eTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun launchVerifyScene(sceneSlug: String): ActivityScenario<MainActivity> {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("pocketion://verify/$sceneSlug"),
            ApplicationProvider.getApplicationContext(),
            MainActivity::class.java,
        )
        return ActivityScenario.launch(intent)
    }

    /** The process of the tests runs already, so it is told that it has just started for this page. */
    @Test
    fun emulatorStartFromTheIconOpensThePageUnderTheLaunchPictureAndOnlyOnce() {
        val fromIcon = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
        fun isShown(tag: String): Boolean =
            composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

        AppGraph.launchGate.processStarted(isForPage = true)
        composeRule.mainClock.autoAdvance = false
        ActivityScenario.launch<MainActivity>(fromIcon).use {
            assertTrue("The first picture is the launch picture", isShown("launch-overlay"))
            composeRule.mainClock.autoAdvance = true
            composeRule.waitUntil(20_000) { !isShown("launch-overlay") }
            assertTrue("Home or Welcome is there", isShown("btn-sidebar") || isShown("welcome-pairing-screen"))
        }
        composeRule.mainClock.autoAdvance = false
        ActivityScenario.launch<MainActivity>(fromIcon).use {
            assertTrue("Coming back shows the page at once", !isShown("launch-overlay"))
        }
    }

    @Test
    fun emulatorLaunchNewConversationHomeAndOpenSidebarDrawer() {
        launchVerifyScene("UE01_AGENTS_HOME").use {
            composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed()
            composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed()
            composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
            composeRule.onNodeWithTag("home-composer-card").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
            composeRule.onNodeWithTag("drawer-automations").assertIsDisplayed()
        }
    }

    @Test
    fun emulatorChatTaskCardAndBiometricGate() {
        launchVerifyScene("UE07_CHAT_AND_COMPOSER").use {
            // UE v3 Simple (#543): the +/- diff pill moved into the ••• overflow menu and the
            // task-progress card is no longer a top-level focus; mirror AndroidInteractiveE2eTest.
            composeRule.onNodeWithTag("chat-diff-pill").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-chat-more").assertIsDisplayed()
            composeRule.onNodeWithTag("card-artifact-plan").assertIsDisplayed()
            composeRule.onNodeWithTag("card-command-approval").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed()
            val primaryActionTags = listOf("composer-btn-send", "composer-btn-stop")
            assertTrue(
                "Composer must expose its primary Send/Stop action",
                primaryActionTags.any { composeRule.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() },
            )
        }
    }

    /** Turning the phone makes the page again. Automations, a conversation and the sheet over it are still open. */
    @Test
    fun emulatorTurningThePhoneKeepsWhatIsOpen() {
        fun waitFor(tag: String) = composeRule.waitUntil(20_000) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        fun ActivityScenario<MainActivity>.turn(to: Int) {
            onActivity { it.requestedOrientation = to }
            val turned = if (to == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            composeRule.waitUntil(20_000) {
                var now = Configuration.ORIENTATION_UNDEFINED
                onActivity { now = it.resources.configuration.orientation }
                now == turned
            }
            composeRule.waitForIdle()
        }

        launchVerifyScene("UE01_AGENTS_HOME").use { scenario ->
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.onNodeWithTag("drawer-automations").performClick()
            waitFor("btn-new-automation")
            scenario.turn(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
            waitFor("btn-new-automation")
            scenario.turn(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
            waitFor("btn-new-automation")
        }
        launchVerifyScene("UE01_AGENTS_HOME").use { scenario ->
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performClick()
            waitFor("chat-steps-list")
            composeRule.onNodeWithTag("btn-chat-more").performClick()
            composeRule.onNodeWithTag("btn-chat-overview").performClick()
            waitFor("sheet-conversation-overview")
            scenario.turn(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
            waitFor("sheet-conversation-overview")
            waitFor("chat-steps-list")
        }
    }

    /** Above the oldest message there is one place, never lower than 44, whatever it says. */
    @Test
    fun emulatorTheTopOfAChatKeepsItsPlace() {
        launchVerifyScene("UE07_CHAT_AND_COMPOSER").use {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("chat-history-top-status-slot"))
            composeRule.onNodeWithTag("chat-history-top-status-slot")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(UeSpec.Top.PLACE.dp)
            composeRule.onNodeWithTag("chat-history-top-loading", useUnmergedTree = true).assertDoesNotExist()
        }
    }

    @Test
    fun emulatorComposerSlashAndMentionFloatingPopups() {
        // 1. Home composer: `/` Actions + Skills and `@` Browse Rules -> chip attach & removal on real runtime
        launchVerifyScene("UE01_AGENTS_HOME").use {
            composeRule.onNodeWithTag("home-composer-input").assertIsDisplayed()

            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/pl")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("composer-slash-item-plan").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-slash-item-plan").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("composer-slash-popup").fetchSemanticsNodes().isEmpty()
            }
            composeRule.onNodeWithTag("home-composer-input").assertTextContains("/plan", substring = true)

            composeRule.onNodeWithTag("home-composer-input").performTextInput("/go")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("composer-slash-item-go-testing").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("composer-slash-item-go-testing").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("composer-slash-popup").fetchSemanticsNodes().isEmpty()
            }
            composeRule.onNodeWithTag("home-composer-input").assertTextContains("go-testing", substring = true)

            composeRule.onNodeWithTag("home-composer-input").performTextInput("@")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("composer-mention-popup").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("composer-mention-hint").assertIsDisplayed()

            // The flat list puts files and conversations first, so rules start below the fold: type to narrow to one.
            composeRule.onNodeWithTag("home-composer-input").performTextInput("AGENTS")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-rule:AGENTS.md").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-row-rule:AGENTS.md").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("composer-mention-popup").fetchSemanticsNodes().isEmpty()
            }
            composeRule.onNodeWithTag("home-composer-input").assertTextContains("AGENTS.md", substring = true)
        }

        // 2. Chat composer: `/compact` action and `@AGENTS` rule chip attach & removal
        launchVerifyScene("UE07_CHAT_AND_COMPOSER").use {
            composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()

            composeRule.onNodeWithTag("composer-text-input").performTextReplacement("/co")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("composer-slash-item-compact").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-slash-item-compact").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("composer-slash-popup").fetchSemanticsNodes().isEmpty()
            }

            composeRule.onNodeWithTag("composer-text-input").performTextReplacement("@AGENTS")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-rule:AGENTS.md").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-row-rule:AGENTS.md").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithContentDescription("Remove AGENTS.md").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription("Remove AGENTS.md").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithContentDescription("Remove AGENTS.md").fetchSemanticsNodes().isEmpty()
            }
        }
    }

    /** With the real keyboard: a tap on the input box brings it up, and the input box rests above it. */
    @Test
    fun emulatorTapOnTheInputBoxRestsItAboveTheKeyboard() {
        listOf(
            Triple("UE01_AGENTS_HOME", "home-composer-input", "host-switcher-pill"),
            Triple("UE07_CHAT_AND_COMPOSER", "composer-text-input", "btn-chat-more"),
        ).forEach { (scene, input, topBarButton) ->
            launchVerifyScene(scene).use { scenario ->
                composeRule.onNodeWithTag(input).performClick()
                composeRule.waitUntil("the keyboard is up on $scene", timeoutMillis = 20_000L) {
                    scenario.keyboardTopPx() != null
                }
                composeRule.waitUntil("the input box is above the keyboard on $scene", timeoutMillis = 5_000L) {
                    val keyboardTop = scenario.keyboardTopPx() ?: return@waitUntil false
                    val inputBottom = composeRule.onNodeWithTag(input).fetchSemanticsNode().boundsInWindow.bottom
                    inputBottom in 1f..keyboardTop.toFloat()
                }
                composeRule.onNodeWithTag(input).assertIsDisplayed()
                composeRule.onNodeWithTag(topBarButton).assertIsDisplayed()
            }
        }
    }

    /** Where the keyboard starts in the window, or null while it is down. */
    private fun ActivityScenario<MainActivity>.keyboardTopPx(): Int? {
        var top: Int? = null
        onActivity { activity ->
            val window = activity.window.decorView
            val keyboard = ViewCompat.getRootWindowInsets(window)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
            if (keyboard > 0) top = window.height - keyboard
        }
        return top
    }

    /** With real touches: a button that works shows its ring, keeps its size and its words, and lets no tap through. */
    @Test
    fun emulatorWorkingButtonKeepsItsSizeAndItsTaps() {
        var isWorking by mutableStateOf(false)
        var saves = 0
        var pageTaps = 0
        launchVerifyScene("UE01_AGENTS_HOME").use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    AntigravityTheme {
                        Box(Modifier.fillMaxSize().clickable { pageTaps += 1 }, contentAlignment = Alignment.Center) {
                            PocketIonPrimaryButton(
                                text = "Save",
                                onClick = { saves += 1 },
                                isLoading = isWorking,
                                modifier = Modifier.testTag("working-button"),
                            )
                        }
                    }
                }
            }
            val button = composeRule.onNodeWithTag("working-button")
            val idle = button.assertIsDisplayed().getUnclippedBoundsInRoot()
            button.performClick()

            scenario.onActivity { isWorking = true }
            composeRule.waitUntil("the ring shows", timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(WORKING_RING_TEST_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            button.assertIsNotEnabled().assertTextEquals("Save").performClick()
            composeRule.waitForIdle()

            assertEquals(idle, button.getUnclippedBoundsInRoot())
            assertEquals("Only the tap before it worked counts", 1, saves)
            assertEquals("The page behind the button got its tap", 0, pageTaps)
        }
    }

    @Test
    fun emulatorPlanReviewAndTurnDiffScreens() {
        launchVerifyScene("UE11_PLAN_REVIEW").use {
            composeRule.onNodeWithTag("btn-back-from-plan").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-plan-proceed").assertIsDisplayed()
        }
        launchVerifyScene("UE12_TURN_DIFF_REVIEW").use {
            composeRule.onNodeWithTag("diff-summary-pill").assertIsDisplayed()
            composeRule.onNodeWithTag("diff-file-header-0").assertIsDisplayed()
            composeRule.onNodeWithTag("diff-line-29").assertIsDisplayed()
        }
    }

    /** One bar on every page: the way back at the left, beside it what the page is, on one line. */
    @Test
    fun emulatorEveryPageHasTheSameTopBar() {
        listOf(
            Triple("UE07_CHAT_AND_COMPOSER", "btn-chat-back", "chat-nav-title"),
            Triple("UE11_PLAN_REVIEW", "btn-back-from-plan", "page-bar-title"),
            Triple("UE12_TURN_DIFF_REVIEW", "btn-back-diff-review", "page-bar-title"),
            Triple("UE15_SETTINGS", "btn-settings-back", "page-bar-title"),
        ).forEach { (scene, backTag, titleTag) ->
            launchVerifyScene(scene).use {
                composeRule.onNodeWithTag(titleTag, useUnmergedTree = true).assertIsDisplayed()
                val back = boundsOf(backTag)
                val title = boundsOf(titleTag)
                assertTrue("$scene: the title is beside the way back", title.left >= back.right)
                assertTrue("$scene: the title is in the bar", title.top < back.bottom && title.bottom > back.top)
            }
        }
        // The name of an automation can be long, so it stands below the bar. The bar stays when the page scrolls.
        launchVerifyScene("UE06B_AUTOMATION_DETAIL").use {
            val back = boundsOf("btn-back")
            assertTrue("the name is below the bar", boundsOf("automation-detail-title").top >= back.bottom)
            composeRule.onNodeWithTag("btn-retry-run-3").performScrollTo()
            composeRule.onNodeWithTag("btn-back").assertIsDisplayed()
            assertEquals("the bar stays", back, boundsOf("btn-back"))
        }
    }

    private fun boundsOf(tag: String): Rect =
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow

    @Test
    fun emulatorLiveUpdatesNotificationShade() {
        launchVerifyScene("UE13_LIVE_ACTIVITY_SPEC").use {
            composeRule.onNodeWithTag("live-card-running").assertIsDisplayed()
            composeRule.onNodeWithTag("live-card-approval").assertIsDisplayed()
            composeRule.onNodeWithTag("live-card-cloud").assertIsDisplayed()
            composeRule.onNodeWithTag("live-card-done").assertIsDisplayed()
        }
    }

    @Test
    fun emulatorAutomationDetailRulesSkillsAndFlattenedSettings() {
        launchVerifyScene("UE06B_AUTOMATION_DETAIL").use {
            composeRule.onNodeWithTag("btn-automation-run-now").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-retry-run-3").assertIsDisplayed()
        }
        launchVerifyScene("UE14_RULES_AND_SKILLS").use {
            composeRule.onNodeWithTag("rules-token-budget-card").assertIsDisplayed()
            composeRule.onNodeWithTag("skill-row-go-testing").assertIsDisplayed()
        }
        launchVerifyScene("UE15_SETTINGS").use {
            composeRule.onNodeWithTag("row-settings-language").assertIsDisplayed()
            composeRule.onNodeWithTag("row-settings-hosts").performScrollTo().performClick()
            composeRule.onNodeWithTag("settings-subpage-hosts").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-scan-new-qr").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("btn-settings-subpage-back").performClick()
            composeRule.onNodeWithTag("row-settings-versions").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("row-settings-permissions").performScrollTo().performClick()
            composeRule.onNodeWithTag("settings-subpage-permissions").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-settings-subpage-back").performClick()
            composeRule.onNodeWithTag("row-settings-about").performScrollTo().performClick()
            composeRule.onNodeWithTag("screen-about-pocketion").assertIsDisplayed()
        }
    }

    @Test
    fun emulatorSyncToNotebookLmEntryPointsAndConnectSheet() {
        launchVerifyScene("UE07_CHAT_AND_COMPOSER").use {
            composeRule.onNodeWithTag("btn-chat-more").assertIsDisplayed().performClick()
            composeRule.onNodeWithTag("chat-menu-sync-notebooklm").assertIsDisplayed().performClick()
            composeRule.onNodeWithTag("sheet-notebooklm-sync").assertIsDisplayed()
            composeRule.onNodeWithTag("notebooklm-connect-title").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-notebooklm-connect").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-notebooklm-share-pdf").assertIsDisplayed()
        }
        launchVerifyScene("UE15_SETTINGS").use {
            composeRule.onNodeWithTag("row-settings-notebooklm").performScrollTo().performClick()
            composeRule.onNodeWithTag("settings-subpage-notebooklm").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-settings-notebooklm-connect").assertIsDisplayed()
        }
    }
}
