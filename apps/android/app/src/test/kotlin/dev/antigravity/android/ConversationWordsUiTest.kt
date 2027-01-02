package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.ApprovalCheckButton
import dev.antigravity.android.ui.chat.GenericFallbackInteractionCard
import dev.antigravity.android.ui.chat.OfflineReconnectingLiveLine
import dev.antigravity.android.ui.chat.StepsRailWaitingRow
import dev.antigravity.android.ui.chat.UserInputStepView
import dev.antigravity.android.ui.pairing.WelcomeAndPairingScreen
import dev.antigravity.shared.domain.ApprovalCheckFailure
import dev.antigravity.shared.domain.ApprovalCheckProgress
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.EvidenceRowPosition
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.RequestedInteraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The words of a conversation: one word for one thing, the computer by its name, never a code, and readable at 200 %. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ConversationWordsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun show(language: AppLanguage, fontScale: Float = 2f, content: @Composable () -> Unit) {
        composeRule.setContent {
            AntigravityTheme(language = language) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), content = content)
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertNotCut(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        val hasDots = (0 until layout.lineCount).any(layout::isLineEllipsized)
        assertFalse("Cut: $text", layout.didOverflowHeight || hasDots)
    }

    private fun assertNowhere(vararg texts: String) = texts.forEach {
        composeRule.onAllNodesWithText(it, substring = true, ignoreCase = true, useUnmergedTree = true).assertCountEquals(0)
    }

    private fun assertBothWaysToAllow(
        language: AppLanguage,
        here: String,
        always: String,
        needsTwoRows: Boolean,
    ) {
        val requested = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.PERMISSION,
            permission = PermissionInteractionSpec(action = "command", target = "echo hello"),
            rawMemberKey = "permission",
        )
        val step = CascadeStep(
            cascadeId = "demo-chat",
            stepIndex = 7,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = requested,
        )
        show(language) { GenericFallbackInteractionCard(step = step, requested = requested, onResolve = {}) }
        // Nothing hides behind a long press.
        assertNotCut(here)
        assertNotCut(always)
        val first = composeRule.onNodeWithTag("menu-approval-allow-chat").fetchSemanticsNode().boundsInRoot
        val second = composeRule.onNodeWithTag("menu-approval-always-allow").fetchSemanticsNode().boundsInRoot
        if (needsTwoRows) {
            assertTrue("$always has its own row", second.top >= first.bottom)
        } else {
            assertTrue("$always stands beside it", second.left >= first.right && second.top == first.top)
        }
    }

    @Test
    fun `allow in this conversation has its own row beside always allow with the largest text`() =
        assertBothWaysToAllow(
            AppLanguage.ENGLISH,
            here = "Allow in this conversation",
            always = "Always allow",
            needsTwoRows = true,
        )

    @Test
    fun `both ways to allow are readable in full in Chinese`() =
        assertBothWaysToAllow(AppLanguage.ZH_HANS, here = "本对话内允许", always = "始终允许", needsTwoRows = false)

    @Test
    fun `the line that waits says what for in full with the largest text`() {
        val step = CascadeStep(
            cascadeId = "demo-chat",
            stepIndex = 9,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.PERMISSION,
                permission = PermissionInteractionSpec(action = "command", target = "echo hello"),
                rawMemberKey = "permission",
            ),
        )
        show(AppLanguage.ENGLISH) {
            Box(Modifier.width(200.dp)) { StepsRailWaitingRow(step, EvidenceRowPosition.ONLY) }
        }
        assertNotCut("Waiting for you · Run a command")
    }

    @Test
    fun `a command with a risk can be allowed here but not for ever`() {
        val requested = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.PERMISSION,
            permission = PermissionInteractionSpec(action = "unsandboxed", target = "make deploy"),
            rawMemberKey = "permission",
        )
        val step = CascadeStep(
            cascadeId = "demo-chat",
            stepIndex = 8,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = requested,
        )
        var answer: InteractionDecision? = null
        show(AppLanguage.ENGLISH, fontScale = 1f) {
            GenericFallbackInteractionCard(step = step, requested = requested, onResolve = { answer = it })
        }
        composeRule.onNodeWithTag("menu-approval-always-allow").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-approval-allow-chat").performClick()
        assertEquals(InteractionDecision.AllowInConversation, answer)
    }

    private fun showCheck(language: AppLanguage, computer: String?) = show(language) {
        ApprovalCheckButton(
            connectionLostText = null,
            progress = ApprovalCheckProgress(failure = ApprovalCheckFailure.HOST_UNREACHABLE),
            lang = language,
            computer = computer,
            onCheck = {},
        )
    }

    @Test
    fun `an approval that could not be checked names the computer`() {
        showCheck(AppLanguage.ENGLISH, "MacBook Pro in the study")
        assertNotCut("Couldn’t check · MacBook Pro in the study can’t be reached · Check status")
    }

    @Test
    fun `an approval that could not be checked names the computer in Chinese`() {
        showCheck(AppLanguage.ZH_HANS, "Desktop")
        assertNotCut("无法核对 · 连不上你的电脑 · 核对状态")
        assertNowhere("主机", "Desktop")
    }

    private fun showFailedSend(language: AppLanguage, errorMessage: String) = show(language) {
        UserInputStepView(
            step = CascadeStep(
                cascadeId = "demo-chat",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Check the nightly build",
            ),
            hostLabel = "MacBook Pro",
            failedSend = FailedSendRequest(
                cascadeId = "demo-chat",
                stepIndex = 0,
                message = "Check the nightly build",
                errorMessage = errorMessage,
            ),
        )
    }

    @Test
    fun `a message that was not sent says why without a code`() {
        showFailedSend(AppLanguage.ENGLISH, "HTTP 504: Request timed out (504). Check whether it arrived before retrying.")
        assertNotCut("Couldn’t send · MacBook Pro didn’t answer")
        assertNowhere("HTTP", "504", "host")
    }

    @Test
    fun `a message that was not sent says why in Chinese`() {
        showFailedSend(AppLanguage.ZH_HANS, "Host is offline")
        assertNotCut("无法发送 · MacBook Pro 已离线")
        assertNowhere("Host", "主机")
    }

    private fun showOffline(language: AppLanguage, status: dev.antigravity.shared.domain.HostStatusShown) = show(language) {
        OfflineReconnectingLiveLine(
            hostStatus = status,
            hostLabel = "Desktop",
            lastSyncedAtMs = null,
            animated = false,
        )
    }

    @Test
    fun `without internet the line says there is no internet connection`() {
        showOffline(
            AppLanguage.ENGLISH,
            dev.antigravity.shared.domain.HostStatusShown(
                dev.antigravity.shared.domain.HostShown.OFFLINE,
                dev.antigravity.shared.domain.HostStatusReason.NO_NETWORK,
            ),
        )
        assertNotCut("No internet connection")
        assertNowhere("showing state as of last sync")
    }

    @Test
    fun `a computer without a name is yours while it reconnects`() {
        showOffline(
            AppLanguage.ZH_HANS,
            dev.antigravity.shared.domain.HostStatusShown(
                dev.antigravity.shared.domain.HostShown.TRYING,
                dev.antigravity.shared.domain.HostStatusReason.RECONNECTING,
            ),
        )
        assertNotCut("正在重连你的电脑")
        assertNowhere("主机", "Desktop", "当前展示为上次同步时的状态")
    }

    private fun showWelcome(language: AppLanguage, errorText: String, isSessionExpired: Boolean = false) =
        show(language, fontScale = 1f) {
            WelcomeAndPairingScreen(errorText = errorText, isSessionExpired = isSessionExpired, onRetryConnection = {})
        }

    @Test
    fun `welcome says in words why there is no connection`() {
        showWelcome(AppLanguage.ENGLISH, "HTTP 503: upstream connect error")
        composeRule.onNodeWithTag("welcome-error-banner").assertIsDisplayed()
        assertNotCut("Couldn’t connect to your computer · The relay isn’t available right now")
        assertNotCut("Retry")
        assertNowhere("HTTP", "503")
    }

    @Test
    fun `welcome says it in Chinese too`() {
        showWelcome(AppLanguage.ZH_HANS, "instance not registered")
        assertNotCut("无法连接你的电脑 · 它已离线，或未开启 Remote Control")
        assertNotCut("重试")
        assertNowhere("registered", "会话", "主机")
    }

    @Test
    fun `a refused first pairing is not a Google sign-in that ran out`() {
        showWelcome(AppLanguage.ZH_HANS, "HTTP 401: unauthorized")
        assertNotCut("无法连接你的电脑 · 它拒绝了这部手机。请扫描新的配对二维码。")
        assertNowhere("Google", "HTTP", "自动重试")
    }

    @Test
    fun `a first pairing that got no answer does not say that it is tried again`() {
        showWelcome(AppLanguage.ZH_HANS, "Connection timed out")
        assertNotCut("无法连接你的电脑 · 它没有回应。请确认已开启 Remote Control，然后重试。")
        assertNowhere("自动", "timed out")
    }

    @Test
    fun `a code from somewhere else says so and never shows the link`() {
        showWelcome(AppLanguage.ENGLISH, "Invalid endpoint URL: https://shop.example/x?page=1")
        assertNotCut("This isn’t an Antigravity code")
        assertNowhere("shop.example", "interrupted")
    }

    @Test
    fun `a first sign-in to Google is not asked for again`() {
        showWelcome(AppLanguage.ENGLISH, "Missing Google session", isSessionExpired = true)
        composeRule.onNodeWithTag("badge-welcome-session-expired").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sign in to Google to connect", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Sign in with Google, or scan a new QR code.").assertIsDisplayed()
        assertNowhere("expired", "again")
    }
}
