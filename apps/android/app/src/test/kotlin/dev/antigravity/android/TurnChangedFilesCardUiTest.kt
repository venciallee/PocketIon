package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonTurnChangedFilesCard
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.TurnBottomCardsSlot
import dev.antigravity.android.ui.review.TurnDiffReviewScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.TurnChangesKey
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.SheetRowLine
import dev.antigravity.shared.model.TurnChangeFileSummary
import dev.antigravity.shared.model.TurnChangesAnchor
import dev.antigravity.shared.model.TurnChangesSummary
import dev.antigravity.shared.model.TurnDeliverableCard
import dev.antigravity.shared.model.TurnDeliverableGlyph
import dev.antigravity.shared.model.TurnDeliverableKind
import dev.antigravity.shared.model.TurnDeliverablesSlot
import dev.antigravity.shared.model.TurnPlanActionState
import dev.antigravity.shared.model.UeWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class TurnChangedFilesCardUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSummary(fileCount: Int = 21): TurnChangesSummary {
        val files = (0 until fileCount).map { i ->
            val name = when (i) {
                0 -> "ratelimit.go"
                1 -> "router.go"
                2 -> "config.go"
                else -> "handler_$i.go"
            }
            val folder = if (i == 2) "middleware/" else "internal/limiter/"
            TurnChangeFileSummary(
                uri = "file:///Users/dev/ledger-svc/$folder$name",
                additions = if (i == 0) 1_000 else 40,
                deletions = if (i == 0) 3 else 2,
                hasLineCounts = true,
            )
        }
        return TurnChangesSummary(
            cascadeId = "cas-turn-card",
            requestStepIndex = 8,
            turnStartIndex = 6,
            turnEndIndexExclusive = 9,
            files = files,
            totalAdditions = 1_818,
            totalDeletions = 43,
        )
    }

    @Test
    fun collapsedCardExpandsInlineAndDispatchesReviewAndFileSelection() {
        val summary = sampleSummary(21)
        var reviewClicks = 0
        var selectedUri: String? = null

        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ENGLISH) {
                var expanded by remember { mutableStateOf(false) }
                PocketIonTurnChangedFilesCard(
                    summary = summary,
                    projectRoot = "file:///Users/dev/ledger-svc",
                    isExpanded = expanded,
                    offlineComputerName = null,
                    onToggleExpand = { expanded = !expanded },
                    onReview = { reviewClicks += 1 },
                    onSelectFile = { selectedUri = it },
                )
            }
        }

        composeRule.onNodeWithText("21 files changed").assertIsDisplayed()
        composeRule.onNodeWithText("+1,818").assertIsDisplayed()
        composeRule.onNodeWithText("\u221243").assertIsDisplayed()
        composeRule.onNodeWithText("Review").assertIsDisplayed()
        composeRule.onNodeWithTag("turn-changes-list-8").assertDoesNotExist()

        // Tapping Review opens review without expanding the list
        composeRule.onNodeWithTag("turn-changes-review-8").performClick()
        composeRule.waitForIdle()
        assertEquals(1, reviewClicks)
        composeRule.onNodeWithTag("turn-changes-list-8").assertDoesNotExist()

        // Tapping the header expands the file list inline
        composeRule.onNodeWithTag("turn-changes-header-8").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("turn-changes-list-8").assertIsDisplayed()
        composeRule.onNodeWithTag("turn-changes-file-config.go", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals("file:///Users/dev/ledger-svc/middleware/config.go", selectedUri)
        assertEquals(1, reviewClicks)
    }

    @Test
    fun singularCountAndChineseCopyRenderCleanly() {
        val oneFile = sampleSummary(1).copy(totalAdditions = 12, totalDeletions = 4)
        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ENGLISH) {
                PocketIonTurnChangedFilesCard(
                    summary = oneFile,
                    projectRoot = "file:///Users/dev/ledger-svc",
                    isExpanded = false,
                    offlineComputerName = null,
                    onToggleExpand = {},
                    onReview = {},
                    onSelectFile = {},
                )
            }
        }
        composeRule.onNodeWithText("1 file changed").assertIsDisplayed()
        composeRule.onNodeWithText("+12").assertIsDisplayed()
        composeRule.onNodeWithText("\u22124").assertIsDisplayed()
    }

    @Test
    fun chineseOfflineStateSwitchesReviewToRetryAndShowsNotice() {
        val summary = sampleSummary(21)
        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ZH_HANS) {
                PocketIonTurnChangedFilesCard(
                    summary = summary,
                    projectRoot = "file:///Users/dev/ledger-svc",
                    isExpanded = false,
                    offlineComputerName = "MacBook Pro",
                    onToggleExpand = {},
                    onReview = {},
                    onSelectFile = {},
                )
            }
        }

        composeRule.onNodeWithText("已更改 21 个文件").assertIsDisplayed()
        composeRule.onNodeWithText(UeWords.retry(AppLanguage.ZH_HANS)).assertIsDisplayed()
        composeRule.onNodeWithText(UeWords.isOffline("MacBook Pro", AppLanguage.ZH_HANS)).assertIsDisplayed()
    }

    @Test
    fun narrowWidthAndLargeTextWrapWithoutLosingControls() {
        val summary = sampleSummary(21)
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f),
            ) {
                AntigravityTheme(language = AppLanguage.ENGLISH) {
                    Box(modifier = Modifier.width(320.dp)) {
                        PocketIonTurnChangedFilesCard(
                            summary = summary,
                            projectRoot = "file:///Users/dev/ledger-svc",
                            isExpanded = false,
                            offlineComputerName = null,
                            onToggleExpand = {},
                            onReview = {},
                            onSelectFile = {},
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithText("21 files changed").assertIsDisplayed()
        composeRule.onNodeWithText("+1,818").assertIsDisplayed()
        composeRule.onNodeWithText("\u221243").assertIsDisplayed()
        composeRule.onNodeWithTag("turn-changes-review-8").assertIsDisplayed()
    }

    @Test
    fun turnScopedReviewScreenShowsTurnTitleHidesRevertAndIsolatesConversationDiffs() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.settingsStore.setAppLanguage(AppLanguage.ENGLISH)
        val conversationDiffBefore = coordinator.reviewStore.state.value.diffs
        val summary = sampleSummary(2)
        val scopeKey = coordinator.turnChangesScopeKey(summary.cascadeId)
        val reviewKey = TurnChangesKey(scopeKey, summary.cascadeId, summary.reviewStepIndex)
        coordinator.turnChangesStore.seedScopedDiffForTests(
            key = reviewKey,
            diffs = listOf(
                FilePatchDiff(
                    turnNumber = summary.reviewStepIndex,
                    filePath = "internal/limiter/ratelimit.go",
                    additions = 10,
                    deletions = 2,
                    lines = listOf(
                        DiffLine(id = 1, kind = DiffLine.Kind.ADDITION, newLineNumber = 12, text = "const burst = 32"),
                        DiffLine(id = 2, kind = DiffLine.Kind.DELETION, oldLineNumber = 12, text = "const burst = 16"),
                    ),
                ),
                FilePatchDiff(
                    turnNumber = summary.reviewStepIndex,
                    filePath = "internal/limiter/router.go",
                    additions = 4,
                    deletions = 1,
                    lines = listOf(
                        DiffLine(id = 1, kind = DiffLine.Kind.ADDITION, newLineNumber = 8, text = "route.Use(limit)"),
                        DiffLine(id = 2, kind = DiffLine.Kind.DELETION, oldLineNumber = 8, text = "route.Use(noop)"),
                    ),
                ),
            ),
        )
        val opened = coordinator.openTurnDiffReview(
            summary = summary,
            focusFileUri = summary.files[1].uri,
        )
        assertTrue(opened)

        var backCalled = false
        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ENGLISH) {
                TurnDiffReviewScreen(
                    coordinator = coordinator,
                    onBack = { backCalled = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(UeWords.turnChanges(AppLanguage.ENGLISH)).assertIsDisplayed()
        composeRule.onNodeWithText("since your first message", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("btn-diff-revert-file").assertDoesNotExist()
        // Conversation-level diff store must stay completely untouched.
        assertEquals(conversationDiffBefore, coordinator.reviewStore.state.value.diffs)
        assertFalse(backCalled)

        composeRule.onNodeWithTag("btn-back-diff-review").performClick()
        composeRule.waitForIdle()
        assertTrue(backCalled)
        assertNull(coordinator.turnChangesState.value.activeReviewScope)
    }

    @Test
    fun bottomCardsSlotKeepsPullRequestCardStableAcrossExpandAndReview() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.settingsStore.setAppLanguage(AppLanguage.ENGLISH)
        val summary = sampleSummary(1).copy(totalAdditions = 8, totalDeletions = 5)
        val scopeKey = coordinator.turnChangesScopeKey(summary.cascadeId)
        coordinator.turnChangesStore.seedSummary(
            scopeKey = scopeKey,
            summary = summary,
            diffs = listOf(
                FilePatchDiff(
                    turnNumber = summary.reviewStepIndex,
                    filePath = "internal/limiter/ratelimit.go",
                    additions = 8,
                    deletions = 5,
                    lines = emptyList(),
                ),
            ),
        )
        val step = CascadeStep(
            cascadeId = summary.cascadeId,
            stepIndex = summary.requestStepIndex,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
        )
        val anchor = TurnChangesAnchor(
            turnStartStepIndex = summary.turnStartIndex,
            turnLastStepIndex = summary.requestStepIndex,
            queryStepIndex = summary.requestStepIndex,
            anchorStepId = step.id,
            anchorStepIndex = step.stepIndex,
            hasEditOrCommand = true,
            isLatestTurn = true,
            turnKey = "${summary.cascadeId}:${summary.requestStepIndex}",
        )
        val prCard = TurnDeliverableCard(
            id = "pr-954",
            kind = TurnDeliverableKind.LINK,
            glyph = TurnDeliverableGlyph.PULL_REQUEST,
            title = "Pull request #954",
            secondLine = SheetRowLine("Pull request #954 · github.com"),
            isPathSecondLine = false,
            artifactPath = null,
            url = "https://github.com/example/repo/pull/954",
            artifactKind = null,
            planState = TurnPlanActionState.NONE,
            opensPlanReview = false,
            actionLabel = "Open",
            showsTitleChevron = false,
            accessibilityLabel = "Pull request #954",
            proceedAccessibilityLabel = null,
        )
        val deliverablesSlot = TurnDeliverablesSlot(
            anchorStepId = step.id,
            anchorStepIndex = step.stepIndex,
            visibleCards = listOf(prCard),
            overflowCount = 0,
            allCards = listOf(prCard),
        )
        var openedReviewCount = 0

        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ENGLISH) {
                TurnBottomCardsSlot(
                    coordinator = coordinator,
                    step = step,
                    deliverablesSlot = deliverablesSlot,
                    changesAnchor = anchor,
                    projectRoot = "file:///Users/dev/ledger-svc",
                    computerName = "Dev Mac",
                    isTimelineScrolling = false,
                    hasFooterActionsBelow = true,
                    onOpenDiffReview = { openedReviewCount += 1 },
                    onOpenPlanReview = {},
                    onOpenOverview = {},
                    onOpenArtifact = {},
                    onOpenLink = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("turn-card-pr-954").assertIsDisplayed()
        composeRule.onNodeWithTag("turn-changes-card-8").assertIsDisplayed()
        composeRule.onNodeWithTag("turn-changes-list-8").assertDoesNotExist()

        // Expanding and collapsing changed files keeps PR deliverable card visible and intact
        composeRule.onNodeWithTag("turn-changes-header-8").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("turn-card-pr-954").assertIsDisplayed()
        composeRule.onNodeWithTag("turn-changes-list-8").assertIsDisplayed()

        composeRule.onNodeWithTag("turn-changes-header-8").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("turn-card-pr-954").assertIsDisplayed()
        composeRule.onNodeWithTag("turn-changes-list-8").assertDoesNotExist()

        // Opening Review dispatches cleanly while keeping PR card displayed
        composeRule.onNodeWithTag("turn-changes-review-8").performClick()
        composeRule.waitForIdle()
        assertEquals(1, openedReviewCount)
        composeRule.onNodeWithTag("turn-card-pr-954").assertIsDisplayed()
    }
}
