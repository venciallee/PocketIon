package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonTurnDeliverableCard
import dev.antigravity.android.core.ui.components.PocketIonTurnDeliverablesMoreRow
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.android.ui.review.ImplementationPlanReviewScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.SheetRowLine
import dev.antigravity.shared.model.TurnDeliverableCard
import dev.antigravity.shared.model.TurnDeliverableGlyph
import dev.antigravity.shared.model.TurnDeliverableKind
import dev.antigravity.shared.model.TurnPlanActionState
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class TurnDeliverableCardsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun waitingPlanCard(language: AppLanguage = AppLanguage.ENGLISH) = TurnDeliverableCard(
        id = "doc:/brain/implementation_plan.md",
        kind = TurnDeliverableKind.DOCUMENT,
        glyph = TurnDeliverableGlyph.DOCUMENT,
        title = UeWords.implementationPlan(language),
        secondLine = SheetRowLine(
            listOf(
                SheetRowLine.Part(language.t("Draft", "草稿")),
                SheetRowLine.Part(UeWords.needsReview(language), tone = SheetRowLine.Tone.NEEDS_YOU),
            ),
        ),
        isPathSecondLine = false,
        artifactPath = "/brain/implementation_plan.md",
        url = null,
        artifactKind = ArtifactKind.IMPLEMENTATION_PLAN,
        planState = TurnPlanActionState.WAITING_PROCEED,
        opensPlanReview = true,
        actionLabel = UeWords.proceed(language),
        showsTitleChevron = true,
        accessibilityLabel = "${UeWords.implementationPlan(language)}, ${language.t("Draft", "草稿")} · ${UeWords.needsReview(language)}",
        proceedAccessibilityLabel = UeWords.proceed(language),
    )

    private fun htmlPageCard(
        title: String = "Latency report",
        path: String = "reports/latency.html",
        language: AppLanguage = AppLanguage.ENGLISH,
    ) = TurnDeliverableCard(
        id = "page:/brain/$path",
        kind = TurnDeliverableKind.PAGE,
        glyph = TurnDeliverableGlyph.GLOBE,
        title = title,
        secondLine = SheetRowLine(path),
        isPathSecondLine = true,
        artifactPath = "/brain/$path",
        url = null,
        artifactKind = ArtifactKind.GENERATIVE_UI_HTML,
        planState = TurnPlanActionState.NONE,
        opensPlanReview = false,
        actionLabel = UeWords.open(language),
        showsTitleChevron = false,
        accessibilityLabel = "$title, $path",
        proceedAccessibilityLabel = null,
    )

    @Test
    fun waitingPlanHasTwoSiblingActionsAndSingleOpenCardHasOneStop() {
        var openPlanClicks = 0
        var proceedClicks = 0
        var openPageClicks = 0
        var moreClicks = 0

        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ENGLISH) {
                androidx.compose.foundation.layout.Column {
                    PocketIonTurnDeliverableCard(
                        card = waitingPlanCard(),
                        onOpen = { openPlanClicks += 1 },
                        onProceed = { proceedClicks += 1 },
                    )
                    PocketIonTurnDeliverableCard(
                        card = htmlPageCard(),
                        onOpen = { openPageClicks += 1 },
                        onProceed = {},
                    )
                    PocketIonTurnDeliverablesMoreRow(
                        overflowCount = 2,
                        onClick = { moreClicks += 1 },
                    )
                }
            }
        }

        // Plan card has two independent actions: body opens plan, Proceed starts plan.
        composeRule.onNodeWithTag("card-artifact-plan").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("btn-turn-card-proceed").assertIsDisplayed().performClick()
        assertEquals(1, openPlanClicks)
        assertEquals(1, proceedClicks)

        // Single-action HTML page card opens on tap.
        composeRule.onNodeWithTag("turn-card-page:/brain/reports/latency.html").assertIsDisplayed().performClick()
        assertEquals(1, openPageClicks)

        // Overflow row displays "2 more" and invokes Artifacts callback.
        composeRule.onNodeWithText("2 more").assertIsDisplayed()
        composeRule.onNodeWithTag("turn-cards-more").performClick()
        assertEquals(1, moreClicks)
    }

    @Test
    fun narrowWidthsLargeTextAndLongNamesRenderWithoutClipping() {
        val longTitle = "Implementation plan for per-tenant token bucket rate limiting across multi-region ledger services"
        val longPath = "services/billing/edge/gateway/v2/middleware/throttling/reports/2026-12-30/per_tenant_latency_benchmark_report.html"
        val longPlan = waitingPlanCard(AppLanguage.ENGLISH).copy(title = longTitle)
        val longPage = htmlPageCard(title = longTitle, path = longPath, language = AppLanguage.ENGLISH)

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f),
            ) {
                AntigravityTheme(language = AppLanguage.ENGLISH) {
                    Box(modifier = Modifier.width(320.dp)) {
                        androidx.compose.foundation.layout.Column {
                            PocketIonTurnDeliverableCard(card = longPlan, onOpen = {}, onProceed = {})
                            PocketIonTurnDeliverableCard(card = longPage, onOpen = {}, onProceed = {})
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithTag("btn-turn-card-proceed").assertIsDisplayed()
        composeRule.onNodeWithText("Needs review", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("turn-card-page:/brain/$longPath").assertIsDisplayed()
    }

    @Test
    fun chinesePlanReviewScreenUsesProceedCopyAndDoubleTapGuardSendsOnce() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.settingsStore.setAppLanguage(AppLanguage.ZH_HANS)

        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ZH_HANS) {
                ImplementationPlanReviewScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onProceed = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(UeWords.proceed(AppLanguage.ZH_HANS)).assertIsDisplayed()
        composeRule.onNodeWithText("批准计划").assertDoesNotExist()

        // Shared proceedArtifactPlan double-tap guard returns true once, false on second call.
        val first = runBlocking {
            coordinator.proceedArtifactPlan("cas-flaky-settlement", "/brain/implementation_plan.md")
        }
        val second = runBlocking {
            coordinator.proceedArtifactPlan("cas-flaky-settlement", "/brain/implementation_plan.md")
        }
        assertTrue(first)
        assertFalse(second)
    }

    @Test
    fun asksOnlyForReviewHasNoDockedPanelWhileWaitingCommandBesidePlanKeepsPanel() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.isVerificationMode = false
        val cid = "cas-plan-panel"
        val planOnlySteps = listOf(
            CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Plan it"),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.WAITING,
                plannerResponse = PlannerResponsePayload(
                    response = "Ready for your review.",
                    referencedFiles = listOf("/brain/implementation_plan.md"),
                ),
                requestedInteraction = RequestedInteraction(kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION),
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.applyLiveSteps(cid, planOnlySteps)
        coordinator.reviewStore.seedFixture(
            artifacts = listOf(
                ArtifactSnapshot(
                    artifactPath = "/brain/implementation_plan.md",
                    title = "Implementation plan",
                    summary = "Bucket plan",
                    kind = ArtifactKind.IMPLEMENTATION_PLAN,
                    content = "# Plan",
                    requestFeedback = true,
                ),
            ),
            planChanges = emptyList(),
            planComments = emptyList(),
            diffs = emptyList(),
            selectedArtifactPath = "/brain/implementation_plan.md",
        )
        coordinator.conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = cid,
                title = "Plan test",
                workspaceUri = "/workspace",
                status = CortexStepStatus.WAITING,
                stepCount = planOnlySteps.size,
            ),
        )

        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ENGLISH) {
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
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }
        composeRule.waitForIdle()

        // Plan waiting alone: inline Proceed card is shown, NO bottom docked approval panel!
        composeRule.onNodeWithTag("card-artifact-plan").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-turn-card-proceed").assertIsDisplayed()
        composeRule.onNodeWithTag("card-generic-gate-1").assertDoesNotExist()
        composeRule.onNodeWithTag("card-command-approval").assertDoesNotExist()

        // Adding a waiting command beside the plan keeps the command's bottom docked panel!
        val withCommandSteps = planOnlySteps + CascadeStep(
            cascadeId = cid,
            stepIndex = 2,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
            runCommand = RunCommandPayload(commandId = "cmd-2", commandLine = "go test ./...", cwd = "/workspace"),
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                runCommand = RunCommandInteractionSpec(proposedCommandLine = "go test ./...", cwd = "/workspace"),
            ),
        )
        coordinator.chatStore.applyLiveSteps(cid, withCommandSteps)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("card-generic-gate-2").assertIsDisplayed()
        composeRule.onNodeWithTag("card-generic-gate-1").assertDoesNotExist()
    }

    @Test
    fun pullRequestFiveStatesAndUnnamedCardRenderWithLocalizedCopyAndSpokenLabel() {
        val steps = listOf(
            CascadeStep(cascadeId = "c-pr", stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Ship"),
            CascadeStep(
                cascadeId = "c-pr",
                stepIndex = 1,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(
                    response = listOf(
                        "https://github.com/acme/pocketion/pull/42",
                        "https://github.com/acme/pocketion/pull/41",
                        "https://github.com/acme/pocketion/pull/40",
                        "https://github.com/acme/pocketion/pull/38",
                        "https://github.com/acme/pocketion/pull/37",
                        "https://github.com/acme/pocketion/pull/36",
                    ).joinToString(" "),
                ),
            ),
        )
        val prs = listOf(
            dev.antigravity.shared.model.GitHubPullRequestInfo(42, "Rate limits per tenant", "https://github.com/acme/pocketion/pull/42", state = "OPEN", checksStatus = "", ownerRepo = "acme/pocketion"),
            dev.antigravity.shared.model.GitHubPullRequestInfo(41, "Retry with a delay", "https://github.com/acme/pocketion/pull/41", state = "MERGED", checksStatus = "", ownerRepo = "acme/pocketion"),
            dev.antigravity.shared.model.GitHubPullRequestInfo(40, "Limits in the config", "https://github.com/acme/pocketion/pull/40", state = "DRAFT", checksStatus = "", ownerRepo = "acme/pocketion"),
            dev.antigravity.shared.model.GitHubPullRequestInfo(38, "One bucket for all", "https://github.com/acme/pocketion/pull/38", state = "CLOSED", checksStatus = "", ownerRepo = "acme/pocketion"),
            dev.antigravity.shared.model.GitHubPullRequestInfo(37, "Pending state", "https://github.com/acme/pocketion/pull/37", state = "UNKNOWN", checksStatus = "", ownerRepo = "acme/pocketion"),
            dev.antigravity.shared.model.GitHubPullRequestInfo(36, "", "https://github.com/acme/pocketion/pull/36", state = "OPEN", checksStatus = "", ownerRepo = "acme/pocketion"),
        )
        val cards = dev.antigravity.shared.model.TurnDeliverableResolver.resolve(
            steps = steps,
            remoteArtifacts = emptyList(),
            overviewPullRequests = prs,
            language = AppLanguage.ENGLISH,
        )[steps[1].id]!!.allCards

        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ENGLISH) {
                androidx.compose.foundation.layout.Column {
                    cards.forEach { card ->
                        PocketIonTurnDeliverableCard(card = card, onOpen = {}, onProceed = {})
                    }
                }
            }
        }

        composeRule.onNodeWithText("Open · acme/pocketion #42", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Merged · acme/pocketion #41", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Draft · acme/pocketion #40", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Closed · acme/pocketion #38", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("acme/pocketion #37", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Pull request #36", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Open · acme/pocketion", useUnmergedTree = true).assertIsDisplayed()
    }
}
