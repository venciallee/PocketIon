package dev.antigravity.android

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.AntigravityFloatingLoadingPill
import dev.antigravity.android.core.ui.components.PocketIonChoiceMenuItem
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.haptics.LocalAntigravityHaptics
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.ToastHaptics
import dev.antigravity.android.ui.chat.AgentQuestionOptionRow
import dev.antigravity.android.ui.chat.DraftTargetSelectorBar
import dev.antigravity.android.ui.chat.FailedMessageHaptic
import dev.antigravity.android.ui.chat.ParsedQuestionOption
import dev.antigravity.android.ui.chat.VoiceLanguageDropdownMenu
import dev.antigravity.android.ui.connectingFailed
import dev.antigravity.android.ui.home.BranchRow
import dev.antigravity.android.ui.home.DisplayOptionsSheet
import dev.antigravity.android.ui.isComputerThere
import dev.antigravity.android.ui.pairing.SettingsAndCustomizationsScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.domain.HostStatusShown
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchInfo
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.VoiceDictationLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** What you feel means something: one per act, and nothing for a tap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class AntigravityHapticsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val spy = HapticsSpy()

    /** Also what a screen would play past the five calls. */
    private val pastTheFiveCalls = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            spy.felt += "Compose: $hapticFeedbackType"
        }
    }

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAntigravityHaptics provides spy,
                LocalHapticFeedback provides pastTheFiveCalls,
            ) {
                AntigravityTheme(content = content)
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertFelt(vararg expected: String) {
        composeRule.waitForIdle()
        assertEquals(expected.toList(), spy.felt)
    }

    private fun tap(tag: String) {
        composeRule.onNodeWithTag(tag).performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun openingTenConversationsPlaysNothing() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        show { AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME) }
        repeat(10) { turn ->
            tap("btn-sidebar")
            tap(if (turn % 2 == 0) "conversation-row-cas-rate-limiter" else "conversation-row-cas-release-checklist")
            composeRule.onNodeWithTag("btn-chat-back").assertIsDisplayed()
            tap("btn-chat-back")
        }
        assertFelt()
    }

    @Test
    fun aSwitchPlaysOnceForEachWay() {
        var isOn by mutableStateOf(false)
        show { PocketIonSwitch(checked = isOn, onCheckedChange = { isOn = it }, modifier = Modifier.testTag("switch")) }
        tap("switch")
        assertFelt("on")
        tap("switch")
        assertFelt("on", "off")
    }

    @Test
    fun aRowWithASwitchPlaysOnceWhereverItIsTapped() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        show { DisplayOptionsSheet(coordinator = coordinator, onDismiss = {}) }
        composeRule.onNodeWithTag("switch-archived-only").assertIsOff()
        composeRule.onNodeWithText("Show archived").performClick()
        composeRule.onNodeWithTag("switch-archived-only").assertIsOn()
        assertFelt("on")
        tap("switch-archived-only")
        assertFelt("on", "off")
    }

    @Test
    fun aSegmentPlaysWhenItIsAnotherOne() {
        var selected by mutableStateOf("Dark")
        show {
            PocketIonSegmentedControl(
                options = listOf("Dark", "Light", "System"),
                selectedOption = selected,
                labelFor = { it },
                onSelect = { selected = it },
            )
        }
        composeRule.onNodeWithText("Dark").performClick()
        assertFelt()
        composeRule.onNodeWithText("Light").performClick()
        assertFelt("changed")
    }

    @Test
    fun aMenuPlaysWhenAnotherValueIsTaken() {
        show {
            Column {
                PocketIonChoiceMenuItem(label = "Every day", selected = true, onClick = {})
                PocketIonChoiceMenuItem(label = "Every week", selected = false, onClick = {}, modifier = Modifier.testTag("another"))
            }
        }
        composeRule.onNodeWithText("Every day").performClick()
        assertFelt()
        tap("another")
        assertFelt("changed")
    }

    @Test
    fun aBranchPlaysWhenItIsAnotherOne() {
        show {
            Column {
                listOf("main", "docs").forEach { name ->
                    BranchRow(
                        branch = RepoBranchInfo(name = name),
                        query = "",
                        isChosen = name == "main",
                        canBeChosen = true,
                        time = null,
                        spokenTime = null,
                        onClick = {},
                    )
                }
            }
        }
        tap("home-branch-option-main")
        assertFelt()
        tap("home-branch-option-docs")
        assertFelt("changed")
    }

    @Test
    fun theComputerOfADraftPlaysWhenItIsAnotherOne() {
        show {
            DraftTargetSelectorBar(
                draft = PendingDraftConversation(originInstanceUuid = "mbp"),
                selectableProjects = emptyList(),
                pairedLocalHosts = listOf(computer("mbp", "MacBook Pro"), computer("mini", "Mac mini")),
                hostName = "MacBook Pro",
                pickedHostStatus = HostStatusShown(HostShown.ONLINE),
                hostStatus = { HostStatusShown(HostShown.ONLINE) },
                onSelectProject = {},
                onSelectHost = {},
            )
        }
        tap("draft-host-selector")
        tap("draft-host-option-mbp")
        assertFelt()
        tap("draft-host-selector")
        tap("draft-host-option-mini")
        assertFelt("changed")
    }

    @Test
    fun theLanguageYouSpeakPlaysWhenItIsAnotherOne() {
        show {
            VoiceLanguageDropdownMenu(expanded = true, selectedLanguage = VoiceDictationLanguage.EN_US, onDismiss = {}, onSelect = {})
        }
        composeRule.onNodeWithText(VoiceDictationLanguage.EN_US.localizedTitle(AppLanguage.ENGLISH)).performClick()
        assertFelt()
        composeRule.onNodeWithText(VoiceDictationLanguage.ZH_CN.localizedTitle(AppLanguage.ENGLISH)).performClick()
        assertFelt("changed")
    }

    @Test
    fun anAnswerPlaysWhenTheChoiceChanges() {
        var isMultiSelect by mutableStateOf(false)
        var isSending by mutableStateOf(false)
        show {
            AgentQuestionOptionRow(
                parsed = ParsedQuestionOption(rawOption = "Tests", title = "Tests", subtitle = null, isRecommended = false),
                isSelected = true,
                isMultiSelect = isMultiSelect,
                onClick = {},
                modifier = Modifier.testTag("option"),
                enabled = !isSending,
            )
        }
        tap("option")
        assertFelt()
        // Here a second tap takes it away again.
        isMultiSelect = true
        tap("option")
        assertFelt("changed")
        isSending = true
        tap("option")
        assertFelt("changed")
    }

    @Test
    fun theComputerOfTheListPlaysWhenItIsAnotherOne() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        show { AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME) }
        tap("host-switcher-pill")
        tap("host-option-cloud")
        assertFelt("changed")
        tap("host-switcher-pill")
        tap("host-option-cloud")
        assertFelt("changed")
    }

    @Test
    fun aSettingWithRowsPlaysWhenItIsAnotherOne() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        show { SettingsAndCustomizationsScreen(coordinator = coordinator, onOpenPairing = {}) }
        composeRule.onNodeWithTag("row-settings-midturn").performScrollTo()
        tap("row-settings-midturn")
        assertFelt()
        tap("option-midturn-queue")
        assertFelt()
        tap("option-midturn-steer")
        assertFelt("changed")
    }

    @Test
    fun aMessageThatFailsPlaysOnceHoweverOftenItIsTried() {
        var failed by mutableStateOf<FailedSendRequest?>(null)
        show { FailedMessageHaptic(cascadeId = CHAT, failedSend = failed) }
        assertFelt()

        failed = failedSend(attempts = 1)
        assertFelt("failed")
        failed = failedSend(attempts = 2)
        assertFelt("failed")
        // Retry takes the line away, and the next failure brings it back.
        failed = null
        composeRule.waitForIdle()
        failed = failedSend(attempts = 3)
        assertFelt("failed")

        failed = failedSend(attempts = 1, message = "Another one")
        assertFelt("failed", "failed")
    }

    @Test
    fun aMessageThatHadFailedBeforeIsOnlySeen() {
        var chat by mutableStateOf("cas-other")
        show { FailedMessageHaptic(cascadeId = chat, failedSend = failedSend(attempts = 1).takeIf { chat == CHAT }) }
        chat = CHAT
        assertFelt()
    }

    @Test
    fun aToastIsFeltWhenItEndsAWaitOrAFailure() {
        var toast by mutableStateOf<ActionFeedback?>(null)
        show { ToastHaptics(toast = toast, isComputerThere = true) }

        // Quick: what you see is enough.
        toast = toast("pinned", ActionFeedbackTone.SUCCESS)
        assertFelt()
        // You waited for it.
        toast = toast("ring", ActionFeedbackTone.PROGRESS)
        assertFelt()
        val done = toast("archived", ActionFeedbackTone.SUCCESS)
        toast = done
        assertFelt("worked")
        // A sheet covered it for a moment.
        toast = null
        composeRule.waitForIdle()
        toast = done
        assertFelt("worked")
        toast = toast("not archived", ActionFeedbackTone.ERROR)
        assertFelt("worked", "failed")
    }

    @Test
    fun withoutTheComputerAnActIsNoFailure() {
        var toast by mutableStateOf<ActionFeedback?>(null)
        show { ToastHaptics(toast = toast, isComputerThere = false) }
        toast = toast("offline", ActionFeedbackTone.ERROR)
        assertFelt()
        toast = toast("not copied", ActionFeedbackTone.ERROR, ActionFeedbackKind.GENERAL)
        assertFelt("failed")
    }

    @Test
    fun connectingThatFailsIsFeltWhereItWasATry() {
        val refused = IllegalStateException("refused")
        val said = ConnectionState(errorText = "MacBook Pro didn’t answer")
        spy.connectingFailed(CancellationException("Cancel"), said)
        spy.connectingFailed(refused, said.copy(isDeviceNetworkReachable = false))
        // Nothing on the screen says so.
        spy.connectingFailed(refused, said.copy(errorText = null))
        assertEquals(emptyList<String>(), spy.felt)
        spy.connectingFailed(refused, said)
        assertEquals(listOf("failed"), spy.felt)
    }

    @Test
    fun theComputerIsThereWhileItIsConnected() {
        assertTrue(AntigravityCoreCoordinator.createEsddVerificationCoordinator().isComputerThere)
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        try {
            coordinator.isVerificationMode = false
            assertFalse(coordinator.isComputerThere)
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    @Test
    fun anActThatEndsBeforeAWaitShowsIsOnlySeen() {
        spy.ended(hasWorked = true, waitedMs = UeSpec.Wait.SHOW - 1)
        assertEquals(emptyList<String>(), spy.felt)
        spy.ended(hasWorked = true, waitedMs = UeSpec.Wait.SHOW)
        spy.ended(hasWorked = false, waitedMs = 0L)
        assertEquals(listOf("worked", "failed"), spy.felt)
    }

    @Test
    fun thePillHasRetryUnderItsWords() {
        var retries = 0
        show { AntigravityFloatingLoadingPill(title = "Connecting to MacBook Pro", animated = false, onRetry = { retries += 1 }) }
        composeRule.onNodeWithText("Connecting to MacBook Pro").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-pill-retry").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, retries)
        // A tap on a button.
        assertFelt()
    }

    @Test
    fun eachCallIsAConstantOfThePhone() {
        val phone = phoneHaptics()
        assertPlays(HapticFeedbackConstants.SEGMENT_TICK) { phone.changed() }
        assertPlays(HapticFeedbackConstants.TOGGLE_ON) { phone.changed(isOn = true) }
        assertPlays(HapticFeedbackConstants.TOGGLE_OFF) { phone.changed(isOn = false) }
        assertPlays(HapticFeedbackConstants.VIRTUAL_KEY) { phone.sent() }
        assertPlays(HapticFeedbackConstants.CONFIRM) { phone.worked() }
        assertPlays(HapticFeedbackConstants.REJECT) { phone.failed() }
        // The notification does it.
        assertPlays(HapticFeedbackConstants.REJECT) { phone.needsYou() }
    }

    @Test
    fun anOlderAndroidWithoutTheConstantStaysSilent() {
        val phone = phoneHaptics()
        assertPlays(HapticFeedbackConstants.VIRTUAL_KEY) { phone.sent() }
        onAndroid(Build.VERSION_CODES.TIRAMISU) {
            assertPlays(HapticFeedbackConstants.VIRTUAL_KEY) {
                phone.changed()
                phone.changed(isOn = true)
            }
            assertPlays(HapticFeedbackConstants.CONFIRM) { phone.worked() }
        }
        onAndroid(Build.VERSION_CODES.Q) {
            assertPlays(HapticFeedbackConstants.VIRTUAL_KEY) {
                phone.sent()
                phone.worked()
                phone.failed()
            }
        }
    }

    private lateinit var view: View

    private fun phoneHaptics(): AntigravityHaptics {
        lateinit var phone: AntigravityHaptics
        composeRule.setContent {
            view = LocalView.current
            phone = rememberAntigravityHaptics()
        }
        composeRule.waitForIdle()
        return phone
    }

    private fun assertPlays(constant: Int, act: () -> Unit) {
        composeRule.runOnUiThread(act)
        assertEquals(constant, shadowOf(view).lastHapticFeedbackPerformed())
    }

    private fun onAndroid(version: Int, block: () -> Unit) {
        val before = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", version)
        try {
            block()
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", before)
        }
    }

    private fun failedSend(attempts: Int, message: String = "Add a test") = FailedSendRequest(
        cascadeId = CHAT,
        stepIndex = 4,
        message = message,
        errorMessage = "MacBook Pro is offline",
        attemptCount = attempts,
        clientMessageId = "message-$message",
    )

    private fun computer(id: String, name: String) =
        RemoteHostInstance(instanceId = id, hostname = name, endpointUrl = "https://antigravity.google.com/r/$id")

    private fun toast(text: String, tone: ActionFeedbackTone, kind: ActionFeedbackKind = ActionFeedbackKind.ARCHIVE) =
        ActionFeedback(id = text, kind = kind, textEn = text, textZh = text, tone = tone)

    private companion object {
        const val CHAT = "cas-demo"
    }
}
