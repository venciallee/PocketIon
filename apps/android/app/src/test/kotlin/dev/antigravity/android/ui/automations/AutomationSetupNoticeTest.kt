package dev.antigravity.android.ui.automations

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.AutomationSetupIssue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A new automation that the computer created, but did not finish setting up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AutomationSetupNoticeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun isShown(tag: String) = composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    /** Creates an automation on a computer that does not turn it on, and stops once the list says so. */
    private fun createRefused(relay: AutomationLiveHost) {
        relay.refusedActions = setOf("SIDECAR_ACTION_ENABLE")
        val isFormOpen = mutableStateOf(true)
        composeRule.setContent {
            AntigravityTheme {
                if (isFormOpen.value) {
                    AutomationNewScreen(relay.coordinator, onDismiss = {}, onCreated = { isFormOpen.value = false })
                } else {
                    AutomationsScreen(coordinator = relay.coordinator)
                }
            }
        }
        composeRule.onNodeWithTag("input-new-automation-prompt").performTextInput(PROMPT)
        composeRule.onNodeWithTag("btn-submit-new-automation").performClick()
        // Wait for both the notice banner and AutomationsScreen's mount-time GetSidecars read to settle
        // so subsequent readListAgain() calls never coalesce into the pre-update mount singleflight.
        composeRule.waitUntil(WAIT_MS) {
            isShown(NOTICE) && relay.coordinator.workspaceStore.state.value.hasLoadedAutomations
        }
    }

    private fun readListAgain(relay: AutomationLiveHost) = runBlocking { relay.coordinator.refreshAutomations(silent = true) }

    @Test
    fun `the list says that a new automation could not be turned on, until it is`() {
        val relay = AutomationLiveHost()
        try {
            createRefused(relay)
            assertFalse("It exists: creating it again would make a second one", isShown("input-new-automation-prompt"))
            val id = relay.coordinator.workspaceStore.state.value.automationSetupIssue?.automationId.orEmpty()
            relay.sidecars = """{"sidecars":[{"sidecarId":"$id","status":"SIDECAR_STATUS_STOPPED","config":{"builtin":"schedule",""" +
                """"displayName":"$PROMPT","args":["0 9 * * *","agentapi","new-conversation","--","$PROMPT"]},""" +
                """"userConfig":{"enabled":false}}]}"""
            readListAgain(relay)
            composeRule.waitForIdle()
            assertEquals(AutomationSectionKind.PAUSED, relay.coordinator.automation(id).section)
            composeRule.onNode(hasText("couldn’t turn it on", substring = true)).assertIsDisplayed()

            relay.refusedActions = emptySet()
            composeRule.onNodeWithText("Resume").performClick()
            composeRule.waitUntil(WAIT_MS) { !isShown(NOTICE) }
            assertEquals(AutomationSectionKind.SCHEDULED, relay.coordinator.automation(id).section)
        } finally {
            relay.close()
        }
    }

    @Test
    fun `the user can close the notice, and reading the list does not bring it back`() {
        val relay = AutomationLiveHost()
        try {
            createRefused(relay)
            readListAgain(relay)
            composeRule.waitForIdle()
            assertTrue("A list without the automation says nothing about it", isShown(NOTICE))

            composeRule.onNode(hasContentDescription("Close") and hasAnyAncestor(hasTestTag(NOTICE))).performClick()
            composeRule.waitUntil(WAIT_MS) { !isShown(NOTICE) }
            readListAgain(relay)
            composeRule.waitForIdle()
            assertFalse(isShown(NOTICE))
        } finally {
            relay.close()
        }
    }

    @Test
    fun `the notice names what is missing and how to get it`() {
        fun english(issue: AutomationSetupIssue, on: String? = "Mac Studio") = automationSetupMessage(issue, on, AppLanguage.ENGLISH)
        fun chinese(issue: AutomationSetupIssue, on: String? = "Mac Studio") = automationSetupMessage(issue, on, AppLanguage.ZH_HANS)
        val base = AutomationSetupIssue(automationId = "a", title = "Drink Water")

        val notOn = base.copy(isNotEnabled = true, detail = "{name} is busy.", detailZh = "{name} 正忙。")
        assertEquals(
            "“Drink Water” was created, but Mac Studio couldn’t turn it on, so it won’t run yet. " +
                "Tap Resume to retry.\nMac Studio is busy.",
            english(notOn),
        )
        assertEquals(
            "“Drink Water”已创建，但 Mac Studio 无法启用它，所以它还不会运行。点“恢复”重试。\nMac Studio 正忙。",
            chinese(notOn),
        )
        assertTrue(english(notOn, on = null), "but your computer couldn’t" in english(notOn, on = null))
        assertTrue(chinese(notOn, on = "Cloud"), "但云端无法启用它" in chinese(notOn, on = "Cloud"))

        val noProject = base.copy(missingProject = "ledger-svc")
        assertEquals(
            "“Drink Water” was created, but Mac Studio couldn’t link it to ledger-svc. Edit it to pick the project again.",
            english(noProject),
        )
        val neither = base.copy(missingProject = "All projects", isNotEnabled = true)
        assertTrue(english(neither), "link it to all projects or turn it on" in english(neither))
        assertTrue(chinese(neither), "关联到“所有项目”，也无法启用它" in chinese(neither))
    }

    @Test
    fun `an older slow refresh cannot overwrite a newer automation list`() {
        val slowHost = AutomationLiveHost()
        val fastHost = AutomationLiveHost()
        try {
            val id = "auto-newer-read-wins"
            val slowGate = CompletableDeferred<Unit>()
            slowHost.gate = slowGate
            slowHost.sidecars = "{}"
            fastHost.sidecars = """{"sidecars":[{"sidecarId":"$id","status":"SIDECAR_STATUS_STOPPED","config":{"builtin":"schedule",""" +
                """"displayName":"$PROMPT","args":["0 9 * * *","agentapi","new-conversation","--","$PROMPT"]},""" +
                """"userConfig":{"enabled":false}}]}"""
            val store = slowHost.coordinator.workspaceStore
            runBlocking {
                val slowClient = slowHost.coordinator.connectionStore.activeClient()
                val fastClient = fastHost.coordinator.connectionStore.activeClient()
                val slowOlder = async(Dispatchers.Default) {
                    store.refreshAutomations(client = slowClient, silent = false)
                }
                val startWaitMs = System.currentTimeMillis()
                while ("GetSidecars" !in slowHost.calls && System.currentTimeMillis() - startWaitMs < WAIT_MS) {
                    delay(10L)
                }
                assertTrue("GetSidecars" in slowHost.calls)

                // A newer refresh commits the automation before the older slow refresh finishes.
                store.refreshAutomations(client = fastClient, silent = false)
                assertEquals(AutomationSectionKind.PAUSED, slowHost.coordinator.automation(id).section)

                // Release the older slow refresh returning empty sidecars; it must be dropped.
                slowGate.complete(Unit)
                slowOlder.await()

                assertEquals(AutomationSectionKind.PAUSED, slowHost.coordinator.automation(id).section)
            }
        } finally {
            slowHost.close()
            fastHost.close()
        }
    }

    private companion object {
        const val PROMPT = "Check the build every morning"
        const val NOTICE = "banner-automation-setup-issue"
        const val WAIT_MS = 20_000L
    }
}
