package dev.antigravity.android.ui.automations

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import dev.antigravity.android.AppToastTestHost
import dev.antigravity.android.HapticsSpy
import dev.antigravity.android.core.ui.haptics.LocalAntigravityHaptics
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.protocol.ProtobufStepCodec
import io.ktor.http.HttpStatusCode
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** What the automations page says when something went wrong: once, and for as long as it is worth it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AutomationMessagesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val haptics = HapticsSpy()

    private fun show(relay: AutomationLiveHost, content: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalAntigravityHaptics provides haptics) {
                AntigravityTheme { AppToastTestHost(relay.coordinator, content) }
            }
        }
    }

    private fun openList(relay: AutomationLiveHost) {
        show(relay) { AutomationsScreen(coordinator = relay.coordinator) }
        composeRule.waitUntil(WAIT_MS) { isShown(CARD) }
    }

    /** Waits until something more is felt, and then for all of it. */
    private fun awaitFelt(vararg expected: String) {
        composeRule.waitUntil(WAIT_MS) { haptics.felt.size >= expected.size }
        composeRule.waitForIdle()
        assertEquals(expected.toList(), haptics.felt)
    }

    private fun isShown(tag: String) = composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `an action the computer refuses is said by the page, and by a toast only where no page says it`() {
        val relay = AutomationLiveHost()
        try {
            relay.sidecars = SIDECARS
            relay.refusedActions = setOf("SIDECAR_ACTION_DISABLE")
            openList(relay)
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

    @Test
    fun `what the computer refuses on the page of an automation is felt once each`() {
        val relay = AutomationLiveHost()
        try {
            relay.failsWith = HttpStatusCode.InternalServerError
            show(relay) { AutomationDetailScreen(coordinator = relay.coordinator, automationId = NIGHTLY, onBack = {}, onEdit = {}) }
            composeRule.onNodeWithTag("btn-automation-pause-resume").performClick()
            awaitFelt("off", "failed")
            composeRule.onNodeWithTag("btn-automation-run-now").performClick()
            awaitFelt("off", "failed", "failed")
            composeRule.onNodeWithTag("btn-retry-run-3").performScrollTo().performClick()
            awaitFelt("off", "failed", "failed", "failed")
        } finally {
            relay.close()
        }
    }

    @Test
    fun `a sign-in for the cloud that has no page is felt`() {
        val relay = AutomationLiveHost()
        try {
            relay.sidecars = SIDECARS
            relay.cloudAnswers["ListTriggerOptions"] = SIGN_IN_WITHOUT_A_PAGE
            openList(relay)
            composeRule.waitUntil(WAIT_MS) { isShown("btn-cloud-trigger-oauth-connect") }
            composeRule.onNodeWithTag("btn-cloud-trigger-oauth-connect").performClick()
            awaitFelt("failed")
            composeRule.onNodeWithTag("banner-cloud-trigger-auth-notice").assertIsDisplayed()
        } finally {
            relay.close()
        }
    }

    @Test
    fun `credentials that are refreshed after a wait are felt once`() {
        val relay = AutomationLiveHost()
        try {
            relay.sidecars = SIDECARS
            relay.cloudAnswers["ListTriggers"] = ONE_WITH_EXPIRED_CREDENTIALS
            relay.cloudAnswers["RenewTriggerCredentials"] = ONE_OF_ONE_RENEWED
            openList(relay)
            composeRule.waitUntil(WAIT_MS) { isShown("btn-cloud-trigger-renew-credentials") }
            val gate = CompletableDeferred<Unit>()
            relay.gate = gate
            composeRule.onNodeWithTag("btn-cloud-trigger-renew-credentials").performClick()
            composeRule.waitUntil(WAIT_MS) { "RenewTriggerCredentials" in relay.calls }
            ShadowSystemClock.advanceBy(Duration.ofMillis(UeSpec.Wait.SHOW))
            relay.gate = null
            gate.complete(Unit)
            awaitFelt("worked")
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
        val SIDECARS = """{"sidecars":[{"sidecarId":"$NIGHTLY","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule",""" +
            """"displayName":"Nightly audit","args":["0 9 * * *","agentapi","new-conversation","--","Audit"]},""" +
            """"userConfig":{"enabled":true}}]}"""

        /** A field of a protobuf message, for less than 128 bytes. */
        fun field(number: Int, value: ByteArray): ByteArray = byteArrayOf((number * 8 + 2).toByte(), value.size.toByte()) + value
        fun field(number: Int, value: String): ByteArray = field(number, value.encodeToByteArray())

        /** `ListTriggers`: one automation of the Cloud. Its credentials ended in 2001. */
        val ONE_WITH_EXPIRED_CREDENTIALS = field(
            1,
            field(1, "trig-nightly") + byteArrayOf(0x18, 1) + field(4, "Nightly in the Cloud") + field(5, "Audit") + field(11, "cron") +
                field(14, byteArrayOf(0x08) + ProtobufStepCodec.encodeVarint(1_000_000_000uL)),
        )

        /** `RenewTriggerCredentials`: one of one. */
        val ONE_OF_ONE_RENEWED = byteArrayOf(0x08, 1, 0x10, 1)

        /** `ListTriggerOptions`: a sign-in is needed, and the address of its page is missing. */
        val SIGN_IN_WITHOUT_A_PAGE = field(1, field(1, "cron") + field(2, "Schedule")) + byteArrayOf(0x10, 1)

        const val CARD = "automation-card-$NIGHTLY"
        const val BANNER = "automations-error-banner"
        const val TOAST = "action-feedback-snackbar"
        const val WAIT_MS = 20_000L
    }
}
