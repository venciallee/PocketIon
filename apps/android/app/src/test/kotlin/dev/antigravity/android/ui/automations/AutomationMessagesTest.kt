package dev.antigravity.android.ui.automations

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.antigravity.android.AppToastTestHost
import dev.antigravity.android.HapticsSpy
import dev.antigravity.android.core.ui.haptics.LocalAntigravityHaptics
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.model.UeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the automations page says when something went wrong: once, and for as long as it is worth it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AutomationMessagesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun isShown(tag: String) = composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `an action the computer refuses is said by the page, and by a toast only where no page says it`() {
        val relay = AutomationLiveHost()
        val haptics = HapticsSpy()
        try {
            relay.sidecars = """{"sidecars":[{"sidecarId":"$NIGHTLY","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule",""" +
                """"displayName":"Nightly audit","args":["0 9 * * *","agentapi","new-conversation","--","Audit"]},""" +
                """"userConfig":{"enabled":true}}]}"""
            relay.refusedActions = setOf("SIDECAR_ACTION_DISABLE")
            composeRule.setContent {
                CompositionLocalProvider(LocalAntigravityHaptics provides haptics) {
                    AntigravityTheme { AppToastTestHost(relay.coordinator) { AutomationsScreen(coordinator = relay.coordinator) } }
                }
            }
            composeRule.waitUntil(WAIT_MS) { isShown(CARD) }
            composeRule.onNodeWithTag(CARD).performTouchInput { longClick() }
            composeRule.onNodeWithTag("menu-pause-automation").performClick()
            composeRule.waitUntil(WAIT_MS) { isShown(BANNER) }
            composeRule.waitUntil(WAIT_MS) { haptics.felt.isNotEmpty() }
            assertEquals(listOf("failed"), haptics.felt)

            val reason = checkNotNull(relay.coordinator.workspaceStore.state.value.anyAutomationActionError)
            composeRule.onNode(hasText(reason) and hasAnyAncestor(hasTestTag(BANNER))).assertIsDisplayed()
            composeRule.onNodeWithTag(TOAST).assertDoesNotExist()

            composeRule.runOnIdle { relay.coordinator.presentAutomationActionError(NIGHTLY) }
            composeRule.waitForIdle()
            composeRule.onNode(hasText(reason) and hasAnyAncestor(hasTestTag(TOAST))).assertIsDisplayed()
            assertNull(relay.coordinator.workspaceStore.state.value.anyAutomationActionError)
        } finally {
            relay.close()
        }
    }

    private var closed = 0

    private fun showNotice(text: String, isError: Boolean) {
        composeRule.setContent {
            AntigravityTheme { CloudTriggerAuthNoticeBanner(notice = text, isError = isError, onDismiss = { closed += 1 }) }
        }
        composeRule.waitForIdle()
    }

    private fun letPass(millis: Long) {
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.waitForIdle()
    }

    @Test
    fun `an account that was not connected is a notice and leaves by itself`() {
        showNotice("Account connection was not completed.", isError = false)
        letPass(UeSpec.Toast.NOTICE - 500)
        assertEquals(0, closed)
        letPass(1_000)
        assertEquals(1, closed)
    }

    @Test
    fun `a sign-in that could not be refreshed stays until it is closed`() {
        showNotice("Failed to refresh credentials", isError = true)
        letPass(UeSpec.Toast.NOTICE * 2)
        assertEquals(0, closed)
        composeRule.onNodeWithTag("btn-cloud-trigger-auth-notice-dismiss").performClick()
        assertEquals(1, closed)
    }

    private companion object {
        const val CARD = "automation-card-$NIGHTLY"
        const val BANNER = "automations-error-banner"
        const val TOAST = "action-feedback-snackbar"
        const val WAIT_MS = 20_000L
    }
}
