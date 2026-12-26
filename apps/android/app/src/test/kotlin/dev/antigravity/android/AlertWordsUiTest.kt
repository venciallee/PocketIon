package dev.antigravity.android

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.android.ui.automations.NIGHTLY
import dev.antigravity.android.ui.automations.automation
import dev.antigravity.android.ui.review.TurnDiffReviewScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.model.AlertWords
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.UeWords
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/** Whatever can't be undone asks with the same words from every place it is started, in both languages. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AlertWordsUiTest(private val language: AppLanguage) {

    @get:Rule
    val composeRule = createComposeRule()

    private fun open(
        scene: EsddVerifySceneCase,
        coordinator: AntigravityCoreCoordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
    ): AntigravityCoreCoordinator {
        coordinator.settingsStore.setAppLanguage(language)
        show { AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = scene) }
        return coordinator
    }

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent(content)
        composeRule.waitForIdle()
    }

    private fun tap(tag: String) {
        composeRule.onNodeWithTag(tag).performClick()
        composeRule.waitForIdle()
    }

    private fun assertAsks(words: AlertWords, dialogTag: String, confirmTag: String? = null, cancelTag: String? = null) {
        // In a window of its own. A sheet behind it is one too, so there can be two.
        composeRule.onNode(hasTestTag(dialogTag) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        listOf(words.title, words.message, words.action, UeWords.cancel(language)).forEach { text ->
            composeRule.onNode(hasText(text) and hasAnyAncestor(hasTestTag(dialogTag))).assertIsDisplayed()
        }
        confirmTag?.let { composeRule.onNodeWithTag(it).assertTextEquals(words.action) }
        cancelTag?.let { composeRule.onNodeWithTag(it).assertTextEquals(UeWords.cancel(language)) }
    }

    private fun assertClosesWithCancel(dialogTag: String) {
        composeRule.onNode(hasText(UeWords.cancel(language)) and hasAnyAncestor(hasTestTag(dialogTag))).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(dialogTag).assertDoesNotExist()
    }

    // region A conversation

    @Test
    fun conversationFromItsRow() {
        val coordinator = open(EsddVerifySceneCase.SIDEBAR_DRAWER)
        composeRule.onAllNodesWithTag("conversation-row-$CONVERSATION").onFirst().performTouchInput { longClick() }
        tap("chat-menu-delete")
        assertAsks(
            words = AlertWords.deleteConversation(language),
            dialogTag = "dialog-home-delete-conversation",
            confirmTag = "delete-dialog-confirm",
        )
        assertClosesWithCancel("dialog-home-delete-conversation")
        assertTrue(coordinator.syncState.value.summaries.any { it.cascadeId == CONVERSATION })
    }

    @Test
    fun conversationFromItsSheet() {
        open(EsddVerifySceneCase.CONTEXT_MENU_PIN)
        composeRule.onNodeWithTag("action-delete").performScrollTo()
        tap("action-delete")
        assertAsks(
            words = AlertWords.deleteConversation(language),
            dialogTag = "delete-conversation-dialog",
            confirmTag = "delete-dialog-confirm",
            cancelTag = "delete-dialog-cancel",
        )
        assertClosesWithCancel("delete-conversation-dialog")
    }

    @Test
    fun conversationFromItsPage() {
        open(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        tap("btn-chat-more")
        tap("chat-menu-delete")
        assertAsks(words = AlertWords.deleteConversation(language), dialogTag = "dialog-delete-conversation")
        assertClosesWithCancel("dialog-delete-conversation")
    }

    // endregion

    // region An automation

    private fun assertAsksForAutomation(coordinator: AntigravityCoreCoordinator) {
        assertAsks(
            words = AlertWords.deleteAutomation(coordinator.automation(NIGHTLY).title, language),
            dialogTag = "dialog-delete-automation",
            confirmTag = "btn-confirm-delete-automation",
            cancelTag = "btn-cancel-delete-automation",
        )
        assertClosesWithCancel("dialog-delete-automation")
        assertTrue(coordinator.workspaceStore.state.value.automations.any { it.id == NIGHTLY })
    }

    @Test
    fun automationFromTheList() {
        val coordinator = open(EsddVerifySceneCase.AUTOMATIONS)
        composeRule.onNodeWithTag("automation-card-$NIGHTLY").performTouchInput { longClick() }
        tap("menu-delete-automation")
        assertAsksForAutomation(coordinator)
    }

    @Test
    fun automationFromItsPage() {
        val coordinator = open(EsddVerifySceneCase.AUTOMATION_DETAIL)
        tap("btn-detail-overflow-automation")
        tap("menu-detail-delete-automation")
        assertAsksForAutomation(coordinator)
    }

    @Test
    fun automationFromTheEditor() {
        val coordinator = open(EsddVerifySceneCase.AUTOMATION_EDIT)
        composeRule.onNodeWithTag("btn-delete-automation").performScrollTo()
        tap("btn-delete-automation")
        assertAsksForAutomation(coordinator)
    }

    // endregion

    // region A computer

    private fun computer(id: String, channel: RemoteConnectionChannel, isOnline: Boolean) = RemoteHostInstance(
        instanceId = id,
        hostname = "MacBook Pro",
        channel = channel,
        endpointUrl = "https://antigravity.google.com/r/$id",
        isOnline = isOnline,
    )

    private fun assertAsksForComputer(channel: RemoteConnectionChannel) {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val online = computer("demo-online", RemoteConnectionChannel.CLOUD_RELAY, isOnline = true)
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = online,
            knownHosts = listOf(online, computer("demo-offline", channel, isOnline = false)),
            isCloudOnline = true,
        )
        open(EsddVerifySceneCase.SETTINGS, coordinator)
        tap("row-settings-hosts")
        composeRule.onNodeWithTag("btn-delete-host-demo-offline").performScrollTo()
        tap("btn-delete-host-demo-offline")
        val isPaired = channel == RemoteConnectionChannel.DIRECT_HOST
        assertAsks(
            words = AlertWords.removeComputer("MacBook Pro", isPaired = isPaired, language = language),
            dialogTag = "dialog-delete-host",
            confirmTag = "btn-confirm-delete-host",
        )
        assertClosesWithCancel("dialog-delete-host")
    }

    @Test
    fun computerOfTheAccount() = assertAsksForComputer(RemoteConnectionChannel.CLOUD_RELAY)

    @Test
    fun computerAddedWithItsCode() = assertAsksForComputer(RemoteConnectionChannel.DIRECT_HOST)

    // endregion

    // region A file and a message

    /** The changes page with one file, on a computer that has answered a git call before and refuses from now on. */
    private fun withOneChangedFile(check: (AutomationLiveHost) -> Unit) {
        val host = AutomationLiveHost()
        try {
            host.coordinator.settingsStore.setAppLanguage(language)
            host.coordinator.chatStore.setActiveCascade(CONVERSATION)
            host.coordinator.showOneChangedFile()
            runBlocking { checkNotNull(host.coordinator.connectionStore.activeClient()).gitDiscardFile(CONVERSATION, "a.go") }
            host.failsWith = HttpStatusCode.InternalServerError
            show {
                AntigravityTheme(language = language) {
                    AppToastTestHost(host.coordinator) { TurnDiffReviewScreen(coordinator = host.coordinator, onBack = {}) }
                }
            }
            composeRule.waitUntil(WAIT_MS) {
                composeRule.onAllNodesWithTag("btn-file-menu-0").fetchSemanticsNodes().isNotEmpty()
            }
            tap("btn-file-menu-0")
            composeRule.onNode(hasText(if (language.isChinese) "还原此文件" else "Revert file")).performClick()
            composeRule.waitForIdle()
            check(host)
        } finally {
            host.close()
        }
    }

    @Test
    fun fileInTheChanges() = withOneChangedFile { host ->
        assertAsks(
            words = AlertWords.revertFile("limiter.go", language),
            dialogTag = "dialog-revert-file",
            confirmTag = "btn-revert-confirm",
            cancelTag = "btn-revert-cancel",
        )
        assertClosesWithCancel("dialog-revert-file")
        assertEquals(1, host.coordinator.reviewStore.state.value.diffs.size)
    }

    /** That it didn't work, and why, is a toast with Retry, never a second alert. */
    @Test
    fun fileThatCannotBeReverted() = withOneChangedFile { host ->
        tap("btn-revert-confirm")
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodesWithTag("action-feedback-snackbar-action").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(isDialog()).assertDoesNotExist()
        val computer = checkNotNull(host.coordinator.connectionStore.state.value.activeHost).hostname
        val said = if (language.isChinese) {
            "无法还原 limiter.go · $computer 返回了错误。"
        } else {
            "Couldn’t revert limiter.go · $computer answered with an error."
        }
        composeRule.onNode(hasText(said)).assertIsDisplayed()
        composeRule.onNodeWithTag("action-feedback-snackbar-action").assertTextEquals(UeWords.retry(language))
        assertEquals(1, host.coordinator.reviewStore.state.value.diffs.size)
    }

    private fun AntigravityCoreCoordinator.showOneChangedFile() = reviewStore.seedFixture(
        artifacts = emptyList(),
        planChanges = emptyList(),
        planComments = emptyList(),
        diffs = listOf(
            FilePatchDiff(
                filePath = "internal/limiter.go",
                additions = 1,
                deletions = 0,
                lines = FilePatchDiff.parseUnifiedDiffText("@@ -1,1 +1,2 @@\n package limiter\n+const burst = 20"),
            ),
        ),
    )

    @Test
    fun messageInTheConversation() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val message = EsddVerificationFixtures.rateLimiterSteps.first()
        coordinator.chatStore.seedFixtureSteps(stepsByCascade = mapOf(message.cascadeId to listOf(message)), questions = emptyList())
        open(EsddVerifySceneCase.CHAT_AND_COMPOSER, coordinator)
        composeRule.onAllNodes(hasText("token-bucket rate limiter", substring = true)).onFirst().performTouchInput { longClick() }
        composeRule.waitForIdle()
        tap("menu-user-rewind-${message.stepIndex}")
        assertAsks(
            words = AlertWords.revertConversation(language),
            dialogTag = "dialog-confirm-user-revert",
            confirmTag = "btn-confirm-user-revert",
            cancelTag = "btn-cancel-user-revert",
        )
        composeRule.onNodeWithTag("toggle-revert-files").assertIsDisplayed()
        assertClosesWithCancel("dialog-confirm-user-revert")
    }

    // endregion

    companion object {
        private const val CONVERSATION = "cas-flaky-settlement"
        private const val WAIT_MS = 5_000L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages(): List<Array<Any>> = listOf(arrayOf(AppLanguage.ENGLISH), arrayOf(AppLanguage.ZH_HANS))
    }
}
