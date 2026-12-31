package dev.antigravity.android.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityRpcError
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ChatCloudOfflineStateTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun seedCloudChat(
        isConnecting: Boolean = false,
        isCloudOnline: Boolean = false,
    ): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = RemoteHostInstance(
            instanceId = "demo-mac-cloud-test",
            hostname = "Demo Mac",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/demo-mac-cloud-test",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            isCloudOnline = isCloudOnline,
            isConnecting = isConnecting,
        )
        val cloudSummary = CascadeSummary(
            cascadeId = "v1/default/jetski_remote_agents/cloud-session-1",
            title = "Cloud Architecture Review",
            projectSlug = "PocketIon",
            workspaceUri = "cloud://demo/PocketIon",
            branchName = "main",
            status = CortexStepStatus.DONE,
            stepCount = 4,
            currentStepIndex = 4,
            totalSteps = 4,
            updatedAtEpochMs = 1_740_000_000_000L,
            isCloud = true,
            originHostName = "Antigravity",
            hasResolvedTitle = true,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(cloudSummary),
        )
        coordinator.chatStore.setActiveCascade(cloudSummary.cascadeId)
        return coordinator
    }

    @Test
    fun enteringCloudConversationWhileConnectingOrUnprobedNeverShowsOfflineCardOrRedDot() {
        val coordinator = seedCloudChat(isConnecting = true, isCloudOnline = false)
        composeRule.setContent {
            AntigravityTheme {
                CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    onRetryLoadSteps = {},
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("chat-offline-card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("btn-chat-header-reconnect").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-chat-header-host-info").assertIsDisplayed()
    }

    @Test
    fun expiredGoogleSignInOnCloudConversationShowsSignInToGoogleInsteadOfCloudIsOffline() {
        val coordinator = seedCloudChat(isConnecting = false, isCloudOnline = false)
        coordinator.connectionStore.markAllChannelHostsOffline(
            error = AntigravityRpcError.Unauthorized("Session expired"),
            preserveCloudOnline = false,
        )
        composeRule.setContent {
            AntigravityTheme {
                CompositionLocalProvider(LocalGoogleSignIn provides {}) {
                    CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                        onRetryLoadSteps = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat-offline-card").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to Google").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-empty-history-card").fetchSemanticsNodes().size)
    }

    @Test
    fun unsentCloudDraftWhileConnectingOrUnprobedNeverShowsCloudIsOffline() {
        val coordinator = seedCloudChat(isConnecting = false, isCloudOnline = false)
        coordinator.chatStore.setActiveCascade("")
        coordinator.chatStore.setPendingDraftConversation(
            draft = PendingDraftConversation(
                projectId = "PocketIon",
                projectName = "PocketIon",
                workspaceUri = "cloud://demo/PocketIon",
                isCloud = true,
                originHostName = "Antigravity",
                title = "New conversation",
            ),
            workflowCommand = null,
            draftText = "Check sync status",
        )
        composeRule.setContent {
            AntigravityTheme {
                CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    onRetryLoadSteps = {},
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("chat-offline-card").fetchSemanticsNodes().size)
        assertEquals(
            0,
            composeRule.onAllNodesWithText("Cloud is offline", substring = true, ignoreCase = true, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .size,
        )
    }
}
