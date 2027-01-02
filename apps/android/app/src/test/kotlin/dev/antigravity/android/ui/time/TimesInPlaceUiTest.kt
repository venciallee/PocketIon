package dev.antigravity.android.ui.time

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.chat.ApprovalCommandDetailBottomSheet
import dev.antigravity.android.ui.chat.ApprovalCommandDetailPreview
import dev.antigravity.android.ui.chat.CascadeStepItemView
import dev.antigravity.android.ui.chat.CommandOutputFullScreenPreview
import dev.antigravity.android.ui.chat.ContextCandidateSubtitle
import dev.antigravity.android.ui.chat.OfflineReconnectingLiveLine
import dev.antigravity.android.ui.chat.SwarmPostTime
import dev.antigravity.android.ui.feedback.FeedbackIssueSheet
import dev.antigravity.android.ui.review.ArtifactVersionCaption
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.FeedbackEnvironmentSnapshot
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.SwarmBoardPost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The places that show a time or a length between other words. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class TimesInPlaceUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val now = PageNow(nowMs = 1_790_000_000_000L, utcOffsetSeconds = 0)

    private fun show(language: AppLanguage = AppLanguage.ENGLISH, content: @Composable () -> Unit) = composeRule.setContent {
        AntigravityTheme(darkTheme = true, language = language) {
            CompositionLocalProvider(LocalPageNow provides now, content = content)
        }
    }

    @Test
    fun aBoardPostShowsItsTimeThenTheComputersTextThenNothing() {
        var post by mutableStateOf(
            SwarmBoardPost(id = "p1", author = "reviewer", body = "Done.", timestampLabel = "10:42", createdAtEpochMs = now.nowMs - 300_000),
        )
        show { SwarmPostTime(post) }
        val time = composeRule.onNodeWithTag("swarm-post-time-p1")
        time.assertTextEquals("5m").assertContentDescriptionEquals("5 minutes ago")

        post = post.copy(createdAtEpochMs = 0L)
        composeRule.waitForIdle()
        time.assertTextEquals("10:42")

        post = post.copy(timestampLabel = "")
        composeRule.waitForIdle()
        time.assertDoesNotExist()
    }

    private fun showStep(step: () -> CascadeStep, language: AppLanguage = AppLanguage.ENGLISH) = show(language) {
        CascadeStepItemView(
            step = step(), isThinkingExpanded = false, onToggleThinking = {}, onOpenPlanReview = {}, onOpenSwarmBoard = {},
            onApproveCommand = {}, onDenyCommand = {}, onStopSubagent = {}, isSessionStreaming = false, showFooterActions = true,
        )
    }

    @Test
    fun aReplySaysHowOldItIs() {
        var step by mutableStateOf(
            CascadeStep(
                cascadeId = "cas-1", stepIndex = 3, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE,
                createdAtEpochMs = now.nowMs - 120_000, plannerResponse = PlannerResponsePayload(response = "Tests pass."),
            ),
        )
        showStep({ step })
        val time = composeRule.onNodeWithTag("reply-time-3", useUnmergedTree = true)
        time.assertTextEquals("2m ago").assertContentDescriptionEquals("2 minutes ago")

        step = step.copy(createdAtEpochMs = 0L)
        composeRule.waitForIdle()
        time.assertDoesNotExist()
        composeRule.onNodeWithText("Tests pass.", substring = true, useUnmergedTree = true).assertExists()
    }

    @Test
    fun anAnsweredRequestSaysWhenOrOnlyTheAnswer() {
        var step by mutableStateOf(
            CascadeStep(
                cascadeId = "cas-1", stepIndex = 4, type = CortexStepType.GENERIC, status = CortexStepStatus.DONE,
                createdAtEpochMs = now.nowMs - 120_000,
                requestedInteraction = RequestedInteraction(kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION),
            ),
        )
        showStep({ step }, AppLanguage.ZH_HANS)
        val row = composeRule.onNodeWithTag("row-ask-history-4", useUnmergedTree = true).onChildren().onFirst()
        row.assertTextContains(" · 2 分钟前", substring = true)

        step = step.copy(createdAtEpochMs = 0L)
        composeRule.waitForIdle()
        row.assert(!hasText("·", substring = true))
    }

    @Test
    fun aCommandSaysHowLongItTook() {
        var command by mutableStateOf(
            CommandOutputFullScreenPreview(
                sentence = "Ran the tests", commandLine = "go test ./...", output = "ok", exitCode = 0, durationMs = 42_000,
                hostLabel = null, isRunning = false,
            ),
        )
        show { ApprovalCommandDetailBottomSheet(ApprovalCommandDetailPreview.fromCommandOutput(command), onDismiss = {}) }
        composeRule.onNodeWithText("Ran the tests").assertIsDisplayed()
        composeRule.onNodeWithText("Finished in 42s").assertIsDisplayed()

        command = command.copy(durationMs = 372_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Finished in 6m").assertIsDisplayed()

        command = command.copy(exitCode = null, isRunning = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Running…").assertIsDisplayed()
        composeRule.onNodeWithText("6:12", substring = true).assertDoesNotExist()

        command = command.copy(sentence = "", exitCode = 0, durationMs = null, isRunning = false)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("6m", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("0s", substring = true).assertDoesNotExist()
    }

    @Test
    fun aCommandNobodyNamedIsNamedInTheLanguageOfTheApp() {
        val command = CommandOutputFullScreenPreview(
            sentence = "", commandLine = "", output = "ok", exitCode = 0, durationMs = null, hostLabel = null, isRunning = false,
        )
        show(AppLanguage.ZH_HANS) {
            ApprovalCommandDetailBottomSheet(ApprovalCommandDetailPreview.fromCommandOutput(command), onDismiss = {})
        }
        composeRule.onNodeWithText("Command").assertDoesNotExist()
        composeRule.onAllNodesWithText("命令").onFirst().assertIsDisplayed()
    }

    @Test
    fun aConversationToAddSaysItsProjectAndWhenItChanged() {
        var language by mutableStateOf(AppLanguage.ENGLISH)
        var item by mutableStateOf(
            ContextCandidateItem(
                id = "conv:cas-1", category = ContextCandidateCategory.MENTIONS, title = "Add rate limiter", subtitle = "ledger-svc",
                chipLabel = "Add rate limiter", updatedAtEpochMs = now.nowMs - 7_200_000,
            ),
        )
        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = language) {
                CompositionLocalProvider(LocalPageNow provides now) { ContextCandidateSubtitle(item) }
            }
        }
        composeRule.onNodeWithText("ledger-svc · 2h ago").assertContentDescriptionEquals("ledger-svc · 2 hours ago")

        language = AppLanguage.ZH_HANS
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ledger-svc · 2 小时前").assertIsDisplayed()

        item = item.copy(updatedAtEpochMs = 0L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ledger-svc").assertIsDisplayed()

        item = item.copy(subtitle = "")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ledger-svc", substring = true).assertDoesNotExist()
    }

    @Test
    fun aChatWhoseComputerIsAwaySaysWhenItWasLastInSync() {
        var language by mutableStateOf(AppLanguage.ENGLISH)
        var syncedAtMs by mutableStateOf<Long?>(now.nowMs - 300_000)
        var hostStatus by mutableStateOf(
            dev.antigravity.shared.domain.HostStatusShown(
                dev.antigravity.shared.domain.HostShown.TRYING,
                dev.antigravity.shared.domain.HostStatusReason.RECONNECTING,
            ),
        )
        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = language) {
                CompositionLocalProvider(LocalPageNow provides now) {
                    OfflineReconnectingLiveLine(
                        hostStatus = hostStatus,
                        hostLabel = "MacBook Pro",
                        lastSyncedAtMs = syncedAtMs,
                        animated = false,
                    )
                }
            }
        }
        composeRule.onNodeWithText("Reconnecting to MacBook Pro · last synced 5m ago", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("chat-offline-live-line")
            .assertContentDescriptionEquals("Reconnecting to MacBook Pro · last synced 5 minutes ago")

        hostStatus = dev.antigravity.shared.domain.HostStatusShown(dev.antigravity.shared.domain.HostShown.OFFLINE)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MacBook Pro is offline · last synced 5m ago", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("chat-offline-live-line")
            .assertContentDescriptionEquals("MacBook Pro is offline · last synced 5 minutes ago")

        language = AppLanguage.ZH_HANS
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MacBook Pro 已离线 · 上次同步 5 分钟前", useUnmergedTree = true).assertIsDisplayed()

        syncedAtMs = null
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MacBook Pro 已离线", useUnmergedTree = true).assertIsDisplayed()

        syncedAtMs = now.nowMs - 300_000
        hostStatus = dev.antigravity.shared.domain.HostStatusShown(
            dev.antigravity.shared.domain.HostShown.OFFLINE,
            dev.antigravity.shared.domain.HostStatusReason.NO_NETWORK,
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("无网络连接 · 上次同步 5 分钟前", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aPlanSaysItsVersionAndWhenItChanged() {
        var updatedAtMs by mutableStateOf<Long?>(now.nowMs - 300_000)
        show { ArtifactVersionCaption(version = 2, updatedAtMs = updatedAtMs, textStyle = LocalPocketIonStyle.current.typography.bodySmall) }
        composeRule.onNodeWithText("v2 · 5m ago").assertContentDescriptionEquals("v2 · 5 minutes ago")

        updatedAtMs = 0L
        composeRule.waitForIdle()
        composeRule.onNodeWithText("v2").assertIsDisplayed()
    }

    /** The report goes to the people who write the app, so it stays in English. */
    @Test
    fun aReportSaysInEnglishWhenTheLastErrorWas() {
        show(AppLanguage.ZH_HANS) {
            FeedbackIssueSheet(
                environment = FeedbackEnvironmentSnapshot(
                    deviceModel = "Pixel", osVersion = "Android 16", appVersion = "1.0", appBuild = "1", lastErrorCode = "HTTP 503",
                ),
                lastErrorAtMs = now.nowMs - 7_200_000,
                onDismiss = {},
            )
        }
        composeRule.onNodeWithText("HTTP 503 · 2h ago", substring = true, useUnmergedTree = true).assertExists()
    }
}
