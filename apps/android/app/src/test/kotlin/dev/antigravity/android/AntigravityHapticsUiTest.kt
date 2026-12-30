package dev.antigravity.android

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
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
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.antigravity.android.core.ui.components.AntigravityFloatingLoadingPill
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonChoiceMenuItem
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.PocketIonToast
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.haptics.LocalAntigravityHaptics
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.chat.AgentQuestionOptionRow
import dev.antigravity.android.ui.chat.DraftTargetSelectorBar
import dev.antigravity.android.ui.chat.FailedMessageHaptic
import dev.antigravity.android.ui.chat.ParsedQuestionOption
import dev.antigravity.android.ui.chat.QueuedInlineCaptionRow
import dev.antigravity.android.ui.chat.UserInputStepView
import dev.antigravity.android.ui.chat.VoiceLanguageDropdownMenu
import dev.antigravity.android.ui.connectingFailed
import dev.antigravity.android.ui.home.BranchRow
import dev.antigravity.android.ui.home.DisplayOptionsSheet
import dev.antigravity.android.ui.pairing.SettingsAndCustomizationsScreen
import dev.antigravity.android.ui.projects.ProjectRulesAndSkillsScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.domain.HostStatusShown
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackNeed
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.CustomizationsCatalog
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.PluginCatalogItem
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchInfo
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.VoiceDictationLanguage
import dev.antigravity.shared.platform.NetworkReachabilityStatus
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
@OptIn(ExperimentalTestApi::class)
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

    private fun show(
        setContent: (@Composable () -> Unit) -> Unit = composeRule::setContent,
        content: @Composable () -> Unit,
    ) {
        setContent {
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
        composeRule.onNodeWithText("Archived only").performClick()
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

    private lateinit var appToast: PocketIonToast

    private fun showToasts(
        coordinator: AntigravityCoreCoordinator,
        setContent: (@Composable () -> Unit) -> Unit = composeRule::setContent,
        content: @Composable () -> Unit = {},
    ) = show(setContent) {
        AppToastTestHost(coordinator) {
            appToast = LocalPocketIonToast.current
            Box(Modifier.fillMaxSize())
            content()
        }
    }

    private fun AntigravityCoreCoordinator.post(
        text: String,
        tone: ActionFeedbackTone,
        kind: ActionFeedbackKind = ActionFeedbackKind.ARCHIVE,
    ) = composeRule.runOnIdle {
        postActionFeedback(ActionFeedback(id = text, kind = kind, textEn = text, textZh = text, tone = tone))
    }

    @Test
    fun aToastIsFeltWhenItEndsAWaitOrAFailure() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        showToasts(coordinator)
        // Quick: what you see is enough.
        coordinator.post("pinned", ActionFeedbackTone.SUCCESS)
        assertFelt()
        // You waited for it.
        coordinator.post("ring", ActionFeedbackTone.PROGRESS)
        assertFelt()
        coordinator.post("archived", ActionFeedbackTone.SUCCESS)
        assertFelt("worked")
        coordinator.post("not archived", ActionFeedbackTone.ERROR)
        assertFelt("worked", "failed")
    }

    @Test
    fun aToastUnderASheetIsFeltOnceItIsSeen() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        var isSheetOpen by mutableStateOf(true)
        showToasts(coordinator) {
            if (isSheetOpen) {
                PocketIonModalSheet(kind = SheetKind.Short, header = SheetHeader.Title("Sheet"), onDismiss = {}) {
                    section { item { Text("Row") } }
                }
            }
        }
        coordinator.post("not archived", ActionFeedbackTone.ERROR)
        assertFelt()
        isSheetOpen = false
        assertFelt("failed")
        isSheetOpen = true
        composeRule.waitForIdle()
        isSheetOpen = false
        assertFelt("failed")
    }

    @Test
    fun aToastIsNotFeltAgainAfterThePhoneWasTurned() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val phone = StateRestorationTester(composeRule)
        showToasts(coordinator, phone::setContent)
        coordinator.post("not archived", ActionFeedbackTone.ERROR)
        assertFelt("failed")
        phone.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("not archived").assertIsDisplayed()
        assertFelt("failed")
    }

    @Test
    fun whatFailsAgainAfterRetryIsTheSameAct() {
        showToasts(AntigravityCoreCoordinator.createEsddVerificationCoordinator())
        fun share() = composeRule.runOnIdle { appToast.attempt(whatEn = "share this table", whatZh = "分享这个表格") { false } }
        share()
        assertFelt("failed")
        repeat(2) {
            tap("action-feedback-snackbar-action")
            composeRule.onNodeWithText("Couldn’t share this table").assertIsDisplayed()
            assertFelt("failed")
        }
        share()
        assertFelt("failed", "failed")
    }

    @Test
    fun whatCantWorkNowIsNoFailure() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        try {
            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            showToasts(coordinator)
            coordinator.post("offline", ActionFeedbackTone.ERROR)
            assertFelt()
            composeRule.runOnIdle { appToast.showError("not checked", "not checked", needs = ActionFeedbackNeed.NETWORK) }
            assertFelt()
            coordinator.post("not copied", ActionFeedbackTone.ERROR, ActionFeedbackKind.GENERAL)
            assertFelt("failed")
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    @Test
    fun aWaitingMessageThatIsSentNowIsFelt() {
        var sent = 0
        show {
            Column {
                QueuedInlineCaptionRow(
                    isEditing = false,
                    isHostOnline = true,
                    hostDisplayName = "MacBook Pro",
                    onSendAllNow = { sent += 1 },
                )
                UserInputStepView(
                    step = CascadeStep(
                        cascadeId = CHAT,
                        stepIndex = 4,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.PENDING,
                        userInput = "Add a test",
                        isQueuedInOutbox = true,
                    ),
                    isBackendOnline = true,
                    onFlushQueuedOutbox = { sent += 1 },
                )
            }
        }
        tap("btn-queued-send-now")
        assertFelt("sent")
        tap("btn-user-queued-send-now")
        assertFelt("sent", "sent")
        assertEquals(2, sent)
    }

    @Test
    fun aPluginIsFeltWhenItChangesAndNotWhenItAsks() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        fun plugin(id: String, isEnabled: Boolean) =
            PluginCatalogItem(id = id, name = id, summary = "Made up", isInstalled = true, isEnabled = isEnabled, directoryName = id)
        try {
            show {
                ProjectRulesAndSkillsScreen(coordinator = coordinator, projectName = "", isGlobalCustomizations = true, onBack = {})
            }
            // After the page has asked its (missing) host, which would replace what is seeded
            coordinator.settingsStore.seedVerificationCustomizations(
                catalog = CustomizationsCatalog(
                    plugins = listOf(plugin("github-tools", isEnabled = false), plugin("doc-tools", isEnabled = true)),
                    loadedTokensLabel = "",
                    supportsPluginToggle = true,
                ),
                hostName = "Dev MacBook",
                scopeKey = "global",
            )
            composeRule.waitForIdle()
            tap("switch-plugin-github-tools")
            tap("btn-cancel-enable-plugin")
            tap("switch-plugin-github-tools")
            assertFelt()
            tap("btn-confirm-enable-plugin")
            assertFelt("on")
            tap("switch-plugin-doc-tools")
            assertFelt("on", "off")
        } finally {
            runBlocking { coordinator.close() }
        }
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
        show {
            AntigravityFloatingLoadingPill(
                title = "Connecting to MacBook Pro",
                showsTitle = true,
                animated = false,
                onRetry = { retries += 1 },
            )
        }
        composeRule.onNodeWithText("Connecting to MacBook Pro").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-pill-retry").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, retries)
        // A tap on a button.
        assertFelt()
    }

    @Test
    fun aPillWithOnlyItsRingSaysItsWordsAloud() {
        var showsTitle by mutableStateOf(false)
        show {
            AntigravityFloatingLoadingPill(
                title = "Connecting to MacBook Pro",
                showsTitle = showsTitle,
                animated = false,
                modifier = Modifier.testTag("floating-loading-pill"),
            )
        }
        composeRule.onNodeWithText("Connecting to MacBook Pro").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Connecting to MacBook Pro").assertIsDisplayed()
        val ringOnlyBounds = composeRule.onNodeWithTag("floating-loading-pill").getUnclippedBoundsInRoot()
        assertEquals(
            "Ring-only loading pill must be circular (width == height)",
            ringOnlyBounds.height.value,
            ringOnlyBounds.width.value,
            0.5f,
        )
        // The words say it themselves, once.
        showsTitle = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Connecting to MacBook Pro").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Connecting to MacBook Pro").assertDoesNotExist()
        val titledBounds = composeRule.onNodeWithTag("floating-loading-pill").getUnclippedBoundsInRoot()
        assertTrue(
            "Titled loading pill must expand horizontally past its circular ring-only width",
            titledBounds.width > titledBounds.height,
        )
        assertEquals(
            "Expanding from ring-only to titled pill must preserve height",
            ringOnlyBounds.height.value,
            titledBounds.height.value,
            0.5f,
        )
    }

    @Test
    fun aPillWithBlankTitleStaysCircular() {
        show {
            AntigravityFloatingLoadingPill(
                title = "",
                showsTitle = true,
                animated = false,
                modifier = Modifier.testTag("floating-loading-pill"),
            )
        }
        val bounds = composeRule.onNodeWithTag("floating-loading-pill").getUnclippedBoundsInRoot()
        assertEquals(
            "Blank title must collapse to the circular ring-only pill",
            bounds.height.value,
            bounds.width.value,
            0.5f,
        )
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

    private companion object {
        const val CHAT = "cas-demo"
    }
}
