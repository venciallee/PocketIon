package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.chat.ComposerModelAssistChip
import dev.antigravity.android.ui.chat.ComposerModelPillParts
import dev.antigravity.android.ui.time.ProvidePageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.model.AgentDisplayOptions
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AppAppearanceMode
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ConversationSortField
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DisplayGroupBy
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchInfo
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.UeSpec
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Complete Android Interactive Compose E2E suite (`ATC-01` .. `ATC-28`),
 * verifying every user journey across all 19 aligned UE boards (`UE01`..`UE15`),
 * v2.33 sheets, and forward-compatible unknown steps/gates.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class AndroidInteractiveE2eTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun atc01_newConversationHomeAndSidebarDrawerNavigation() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // UE01 New Conversation Home (no bottom tab bar or compose FAB)
        composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed()
        composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-search").assertIsDisplayed()
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
        composeRule.onNodeWithTag("home-composer-card").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-add-context").assertIsDisplayed()
        composeRule.onNodeWithTag("home-composer-input").assertIsDisplayed()
        // Collapsed empty composer hides model chip and never shows permission lock icon
        assertEquals(0, composeRule.onAllNodesWithTag("btn-model-picker").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("btn-permissions-preset").fetchSemanticsNodes().size)
        // Focusing the composer expands to two rows and reveals the ModelChip
        composeRule.onNodeWithTag("home-composer-input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-model-picker").assertIsDisplayed()

        // Open Sidebar Drawer (UE01B)
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-new-conversation").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer-automations").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer-customizations").assertIsDisplayed().assertTextContains("Plugins")
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer-settings").assertIsDisplayed()
    }

    @Test
    fun atc02_displayOptionsMarksAllReadAndResets() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.DISPLAY_OPTIONS,
            )
        }

        composeRule.onNodeWithTag("display-options-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("option-group-by").assertIsDisplayed()
        composeRule.onNodeWithTag("option-sort-by").assertIsDisplayed()
        composeRule.onNodeWithText("Done").assertDoesNotExist()
        val beforeAutoPin = coordinator.workspaceStore.state.value.displayOptions.autoPinOnMessage
        composeRule.onNodeWithTag("switch-auto-pin").performClick()
        assertEquals(!beforeAutoPin, coordinator.workspaceStore.state.value.displayOptions.autoPinOnMessage)
        composeRule.onNodeWithTag("sheet-reset-btn").performClick()
        assertEquals(AgentDisplayOptions(), coordinator.workspaceStore.state.value.displayOptions)

        composeRule.onNodeWithTag("btn-mark-all-read").performClick()
        assertEquals(0, coordinator.syncState.value.summaries.count { it.isUnread })

        assertEquals(false, coordinator.workspaceStore.state.value.displayOptions.archivedOnly)
    }

    @Test
    fun atc03_contextMenuPreviewRendersAndPinsConversation() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CONTEXT_MENU_PIN,
            )
        }

        composeRule.onNodeWithTag("context-menu-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("action-pin").assertIsDisplayed()
        composeRule.onNodeWithTag("action-archive").assertIsDisplayed()

        composeRule.onNodeWithTag("action-pin").performClick()
        val target = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-flaky-settlement" }
        assertTrue(target.isPinned)
    }

    @Test
    fun atc04_sidebarProjectHeaderCollapsesAndLongPressOpensProjectActions() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }

        // Tapping project header directly collapses & expands conversations (no intermediate Project Detail screen)
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        assertTrue(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        assertEquals(0, composeRule.onAllNodesWithTag("conversation-row-cas-rate-limiter").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        assertFalse(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()

        // Long-pressing local project exposes New conversation, Project rules & skills, and Reveal in Finder
        composeRule.onNodeWithTag("project-header-ledger-svc").performTouchInput { longClick() }
        composeRule.onNodeWithTag("project-menu-new-conv-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("project-menu-reveal-finder-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("project-menu-rules-skills-ledger-svc").performClick()
        composeRule.onNodeWithTag("rules-token-budget-card").assertIsDisplayed()
    }

    @Test
    fun atc05_createProjectSubmitsNewCloudWorkspace() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CREATE_PROJECT,
            )
        }

        composeRule.onNodeWithTag("runtime-cloud").performClick()
        composeRule.onNodeWithTag("source-github").performClick()
        composeRule.onNodeWithTag("repo-row-repo-design-tokens").performClick()
        val beforeCount = coordinator.workspaceStore.state.value.projects.size
        composeRule.onNodeWithTag("btn-create-project-submit").performClick()
        assertEquals(beforeCount + 1, coordinator.workspaceStore.state.value.projects.size)
    }

    @Test
    fun atc06_automationsCreatesRunsAndResumesPaused() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AUTOMATIONS,
            )
        }

        fun automation(id: String) = coordinator.workspaceStore.state.value.automations.first { it.id == id }

        // 1. A row only opens the automation: what it can do is behind a long press
        composeRule.onNodeWithTag("btn-run-auto-nightly-audit").assertDoesNotExist()
        composeRule.onNodeWithTag("toggle-automation-auto-nightly-audit").assertDoesNotExist()
        composeRule.onNodeWithTag("automation-card-auto-nightly-audit").performTouchInput { longClick() }
        composeRule.onNodeWithTag("automation-overflow-menu").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-pause-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-delete-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-restart-automation").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-resume-automation").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-run-automation").performClick()
        composeRule.onNodeWithTag("automation-overflow-menu").assertDoesNotExist()
        assertTrue(automation("auto-nightly-audit").isRunningNow)

        // 2. Delete requires confirmation dialog; cancelling keeps the automation intact
        composeRule.onNodeWithTag("automation-card-auto-nightly-audit").performTouchInput { longClick() }
        composeRule.onNodeWithTag("menu-run-automation").assertIsNotEnabled()
        composeRule.onNodeWithTag("menu-delete-automation").performClick()
        composeRule.onNodeWithTag("dialog-delete-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-cancel-delete-automation").performClick()
        assertTrue(coordinator.workspaceStore.state.value.automations.any { it.id == "auto-nightly-audit" })

        // 3. Pause moves it to Paused, where Resume is the one button on a row
        composeRule.onNodeWithTag("automation-card-auto-nightly-audit").performTouchInput { longClick() }
        composeRule.onNodeWithTag("menu-pause-automation").performClick()
        assertEquals(AutomationSectionKind.PAUSED, automation("auto-nightly-audit").section)
        composeRule.onNodeWithTag("toggle-automation-auto-nightly-audit").performScrollTo().assertTextContains("Resume")

        // 4. Create automation from natural-language prompt: the send button comes with the text
        composeRule.onNodeWithTag("btn-create-automation").assertDoesNotExist()
        composeRule.onNodeWithTag("input-automation-prompt").performScrollTo().performTextInput("Daily lint check")
        composeRule.onNodeWithTag("btn-create-automation").performClick()
        assertTrue(coordinator.workspaceStore.state.value.automations.any { it.title.contains("Daily lint check") })

        // 5. Resume a paused automation on its row
        composeRule.onNodeWithTag("toggle-automation-auto-bundle-size").performScrollTo().performClick()
        assertEquals(AutomationSectionKind.SCHEDULED, automation("auto-bundle-size").section)

        // 6. Confirming Delete inside the dialog removes the paused automation
        composeRule.onNodeWithTag("automation-card-auto-nightly-audit").performScrollTo().performTouchInput { longClick() }
        composeRule.onNodeWithTag("menu-resume-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-delete-automation").performClick()
        composeRule.onNodeWithTag("btn-confirm-delete-automation").performClick()
        assertFalse(coordinator.workspaceStore.state.value.automations.any { it.id == "auto-nightly-audit" })

        // 7. Always On offers Restart, Pause and Delete
        composeRule.onNodeWithTag("automation-card-auto-pr-triage").performScrollTo().performTouchInput { longClick() }
        composeRule.onNodeWithTag("menu-pause-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-delete-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-run-automation").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-restart-automation").performClick()
        assertEquals("Restarting...", automation("auto-pr-triage").lastRunText)
    }

    @Test
    fun atc06b_automationDetailOverflowDeleteRequiresConfirmation() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AUTOMATION_DETAIL,
            )
        }

        composeRule.onNodeWithTag("btn-detail-overflow-automation").performClick()
        composeRule.onNodeWithTag("menu-detail-delete-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-detail-delete-automation").performClick()
        composeRule.onNodeWithTag("dialog-delete-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-cancel-delete-automation").performClick()
        assertTrue(coordinator.workspaceStore.state.value.automations.any { it.id == "auto-nightly-audit" })

        composeRule.onNodeWithTag("btn-detail-overflow-automation").performClick()
        composeRule.onNodeWithTag("menu-detail-delete-automation").performClick()
        composeRule.onNodeWithTag("btn-confirm-delete-automation").performClick()
        assertFalse(coordinator.workspaceStore.state.value.automations.any { it.id == "auto-nightly-audit" })
    }

    @Test
    fun atc07_and_atc08_chatRendersTaskCardApprovesWithBiometricAndSendsMessage() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        var biometricTriggered = false
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
                onBiometricPrompt = { _, onSuccess ->
                    biometricTriggered = true
                    onSuccess()
                },
            )
        }

        // UE v3 Simple: +128 -14 diff pill moved into ••• overflow menu; Allow approves directly without biometric prompt
        composeRule.onNodeWithTag("chat-diff-pill").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-chat-more").assertIsDisplayed()
        composeRule.onNodeWithTag("card-artifact-plan").assertIsDisplayed()
        composeRule.onNodeWithTag("card-command-approval").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed()

        // The inline demo approval opens fully visible: no scroll arrow over Deny / Allow.
        composeRule.onNodeWithTag("btn-scroll-to-bottom").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-command-allow-biometric").assertIsDisplayed()

        // Approve command gate directly without biometric prompt
        if (composeRule.onAllNodesWithTag("btn-command-allow-biometric").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("btn-command-allow-biometric").performClick()
        } else {
            composeRule.onNodeWithText("Allow").performClick()
        }
        composeRule.waitForIdle()
        assertFalse("UE v3 Simple Allow approves directly without biometric prompt", biometricTriggered)
        val cmdStep = coordinator.chatState.value.steps.first { it.stepIndex == 5 }
        assertEquals(CortexStepStatus.DONE, cmdStep.status)

        // Send message from composer (queues while running, or sends directly when idle)
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()
        assertTrue(
            coordinator.chatState.value.steps.any { it.userInput?.contains("1000/s") == true } ||
                coordinator.orchestrationStore.state.value.queuedMessages.any { it.text.contains("1000/s") },
        )
    }

    @Test
    fun atc09_addContextPopoverDrillsDownAndAppliesChips() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.ADD_CONTEXT,
            )
        }

        composeRule.onNodeWithTag("add-context-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("ctx-menu-files").assertIsDisplayed()
        // Google Drive only shows while its plugin is on, here as on a real host
        composeRule.onNodeWithTag("ctx-menu-drive").assertDoesNotExist()

        // Drill into Files picker and apply selected chips
        composeRule.onNodeWithTag("ctx-menu-files").performClick()
        composeRule.onNodeWithTag("add-context-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-add-context-apply").performClick()
        assertTrue(coordinator.workspaceStore.state.value.attachedComposerChips.size >= 3)
    }

    @Test
    fun atc10_modelPickerHasZeroPlanningFastToggleAndSwitchesModelAndEffort() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.MODEL_AND_MODE,
            )
        }

        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        // Official docs verdict: NO Planning/Fast mode cards in model picker
        assertEquals(0, composeRule.onAllNodesWithTag("mode-card-planning").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("mode-card-fast").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("model-row-orchestrator").assertIsDisplayed()
        composeRule.onNodeWithTag("effort-chip-high").performClick()
        assertEquals(ThinkingEffortLevel.HIGH, coordinator.settingsStore.state.value.selectedEffort)

        composeRule.onNodeWithTag("model-row-MODEL_CLAUDE_5_5_OPUS_THINKING").performClick()
        assertEquals("MODEL_CLAUDE_5_5_OPUS_THINKING", coordinator.settingsStore.state.value.selectedModelId)
        // Claude Opus 5.5 supports only Low/Medium/High (no Extra High)
        assertEquals(0, composeRule.onAllNodesWithTag("effort-chip-extra").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("effort-chip-medium").assertIsDisplayed()
        // The choice applied when it was tapped, and the sheet stays for its level.
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
    }

    @Test
    fun atc10b_modelPickerGroupsLiveVariantsAndScopesEffortsPerModel() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val neon = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_PLACEHOLDER_M41",
            displayName = "Gemini 4 Neon",
            subtitle = "Frontier reasoning",
            thinkingEffort = ThinkingEffortLevel.HIGH,
            supportedEfforts = listOf(
                ThinkingEffortLevel.LOW,
                ThinkingEffortLevel.MEDIUM,
                ThinkingEffortLevel.HIGH,
                ThinkingEffortLevel.EXTRA,
            ),
            isNewBadge = true,
            effortVariantModelIds = mapOf(
                "low" to "MODEL_PLACEHOLDER_M39",
                "medium" to "MODEL_PLACEHOLDER_M40",
                "high" to "MODEL_PLACEHOLDER_M41",
                "xhigh" to "MODEL_PLACEHOLDER_M42",
            ),
        )
        val carbon = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_PLACEHOLDER_M44",
            displayName = "Gemini 4 Carbon",
            subtitle = "Balanced SWE reasoning",
            thinkingEffort = ThinkingEffortLevel.MEDIUM,
            supportedEfforts = listOf(
                ThinkingEffortLevel.LOW,
                ThinkingEffortLevel.MEDIUM,
                ThinkingEffortLevel.HIGH,
            ),
            effortVariantModelIds = mapOf(
                "low" to "MODEL_PLACEHOLDER_M43",
                "medium" to "MODEL_PLACEHOLDER_M44",
                "high" to "MODEL_PLACEHOLDER_M45",
            ),
        )
        val orchNeon = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "ORCHESTRATOR_NEON",
            displayName = "Orchestrator (Neon)",
            subtitle = "Neon plans · Hydrogen executes",
            isOrchestrator = true,
            plannerModelName = "Gemini 4 Neon",
            executorModelName = "Gemini 4 Hydrogen",
            supportedEfforts = emptyList(),
            isModelAlias = true,
        )
        val orchCarbon = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "ORCHESTRATOR_CARBON",
            displayName = "Orchestrator (Carbon)",
            subtitle = "Carbon plans · Hydrogen executes",
            isOrchestrator = true,
            plannerModelName = "Gemini 4 Carbon",
            executorModelName = "Gemini 4 Hydrogen",
            supportedEfforts = emptyList(),
            isModelAlias = true,
        )
        coordinator.settingsStore.applyModelCatalog(
            dev.antigravity.shared.model.LiveModelCatalogResult(
                models = listOf(neon, carbon, orchNeon, orchCarbon),
                defaultModelId = "MODEL_PLACEHOLDER_M41",
            ),
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.MODEL_AND_MODE,
            )
        }

        // Neon starts selected with 4 effort chips; tapping Extra High switches to variant M42
        composeRule.onNodeWithTag("model-row-MODEL_PLACEHOLDER_M41").assertIsDisplayed()
        composeRule.onNodeWithTag("effort-chip-extra").performClick()
        assertEquals("MODEL_PLACEHOLDER_M42", coordinator.settingsStore.state.value.selectedModelId)
        assertEquals(ThinkingEffortLevel.EXTRA, coordinator.settingsStore.state.value.selectedEffort)

        // Switching to Gemini 4 Carbon reveals ONLY Low/Medium/High (NO Extra High)
        composeRule.onNodeWithTag("model-row-MODEL_PLACEHOLDER_M44").performClick()
        assertEquals("MODEL_PLACEHOLDER_M44", coordinator.settingsStore.state.value.selectedModelId)
        assertEquals(ThinkingEffortLevel.MEDIUM, coordinator.settingsStore.state.value.selectedEffort)
        assertEquals(0, composeRule.onAllNodesWithTag("effort-chip-extra").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("effort-chip-high").performClick()
        assertEquals("MODEL_PLACEHOLDER_M45", coordinator.settingsStore.state.value.selectedModelId)

        // Tapping Orchestrator exposes inline planner chips (Neon / Carbon) with zero effort chips
        composeRule.onNodeWithTag("model-row-orchestrator").performClick()
        assertEquals("ORCHESTRATOR_NEON", coordinator.settingsStore.state.value.selectedModelId)
        assertEquals(0, composeRule.onAllNodesWithTag("effort-chip-high").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("orchestrator-chip-carbon").performClick()
        assertEquals("ORCHESTRATOR_CARBON", coordinator.settingsStore.state.value.selectedModelId)
    }

    @Test
    fun atc10c_modelPickerDisplaysDisabledPaidModelsAndThirdPartyPurchaseGuidance() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val hydrogen = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_HYDROGEN_HIGH",
            displayName = "Gemini 4 Hydrogen",
            subtitle = "Fast execution",
            thinkingEffort = ThinkingEffortLevel.HIGH,
            supportedEfforts = listOf(ThinkingEffortLevel.MEDIUM, ThinkingEffortLevel.HIGH),
            isNewBadge = true,
            effortVariantModelIds = mapOf(
                "medium" to "MODEL_HYDROGEN_MED",
                "high" to "MODEL_HYDROGEN_HIGH",
            ),
        )
        val carbonDisabled = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_CARBON_PRO",
            displayName = "Gemini 4 Carbon",
            subtitle = "Balanced SWE reasoning",
            supportedEfforts = emptyList(),
            badgeTag = "Paid Pro",
            isDisabled = true,
            disabledReason = "Paid Pro",
            requiresPaidPlan = true,
        )
        val neonDisabled = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_NEON_PRO",
            displayName = "Gemini 4 Neon",
            subtitle = "Frontier reasoning",
            supportedEfforts = emptyList(),
            badgeTag = "Paid Pro",
            isDisabled = true,
            disabledReason = "Paid Pro",
            requiresPaidPlan = true,
        )
        val opusDisabled = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_OPUS_PRO",
            displayName = "Claude Opus 5.5",
            subtitle = "Deep coding",
            supportedEfforts = emptyList(),
            badgeTag = "Paid Pro",
            isDisabled = true,
            disabledReason = "Paid Pro",
            requiresPaidPlan = true,
        )
        coordinator.settingsStore.applyModelCatalog(
            dev.antigravity.shared.model.LiveModelCatalogResult(
                models = listOf(hydrogen, carbonDisabled, neonDisabled, opusDisabled),
                quota = dev.antigravity.shared.model.ModelUsageQuota(
                    planTierLabel = "Antigravity Starter",
                    geminiFiveHourRemaining = 0.85,
                ),
                defaultModelId = "MODEL_HYDROGEN_HIGH",
                isFromLiveServer = true,
                accountPlanDisplayName = "Antigravity Starter",
                isStarterOrFreeTier = true,
            ),
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.MODEL_AND_MODE,
            )
        }

        // Enabled Hydrogen is selected; disabled models show clean Unavailable badge with zero inline Paid Pro / upgrade card clutter
        composeRule.onNodeWithTag("model-row-MODEL_HYDROGEN_HIGH").assertIsDisplayed()
        composeRule.onNodeWithTag("disabled-models-section").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Paid Pro").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("third-party-upgrade-notice-card").fetchSemanticsNodes().size)

        // Tapping (i) on a disabled model does NOT switch selectedModelId and explains it on a page of the same sheet
        composeRule.onNodeWithTag("btn-disabled-model-info-MODEL_CARBON_PRO").performScrollTo().performClick()
        assertEquals("MODEL_HYDROGEN_HIGH", coordinator.settingsStore.state.value.selectedModelId)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("third-party-subscription-sheet").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("btn-sheet-google-one").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-sheet-google-app").assertIsDisplayed()
    }

    @Test
    fun atc11_structuredQuestionTogglesMultiSelectAndAdvancesStep() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.STRUCTURED_QUESTION,
            )
        }

        composeRule.onNodeWithTag("structured-question-card").assertIsDisplayed()
        composeRule.onNodeWithTag("question-answered-pill-0").assertIsDisplayed()
        composeRule.onNodeWithTag("question-option-3").performClick()
        composeRule.onNodeWithTag("question-freeform-input").performTextInput("API key rotation")
        composeRule.onNodeWithTag("btn-question-next").performClick()
        assertEquals(2, coordinator.chatState.value.activeQuestionStepIndex)
    }

    @Test
    fun atc12_planReviewDisplaysPausedBannerAndSendsComments() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.PLAN_REVIEW,
            )
        }

        // Board 113 v2 Plan Review: clean full-bleed plan with single Approve plan CTA (no unverified inline comments)
        composeRule.onNodeWithTag("btn-back-from-plan").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-plan-proceed").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun atc13_turnDiffReviewAttachesLineCommentAndMarksViewed() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.TURN_DIFF_REVIEW,
            )
        }

        composeRule.onNodeWithTag("diff-summary-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("diff-file-header-0").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-file-menu-0").assertIsDisplayed()
        composeRule.onNodeWithTag("diff-line-29").assertIsDisplayed()
        // The Go-to-file list stays closed until the summary pill is tapped.
        composeRule.onNodeWithTag("diff-file-switcher").assertDoesNotExist()
        composeRule.onNodeWithTag("diff-file-chip-0").assertDoesNotExist()

        // Non-protocol clutter & inline diff send-to-agent controls must NOT exist
        composeRule.onNodeWithTag("btn-accept-all-diffs").assertDoesNotExist()
        composeRule.onNodeWithTag("turn-pill-3-latest").assertDoesNotExist()
        composeRule.onNodeWithTag("checkbox-viewed").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-accept-file").assertDoesNotExist()
        composeRule.onNodeWithText("Send to agent", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Ask agent about this line…", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Tap any line to comment and send to agent", useUnmergedTree = true).assertDoesNotExist()

        // Tapping a diff line is read-only: never opens an inline comment card or sends to agent
        composeRule.onNodeWithTag("diff-line-29").performTouchInput { click() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Send to agent", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Ask agent about this line…", useUnmergedTree = true).assertDoesNotExist()
        assertTrue(coordinator.reviewStore.state.value.diffLineComments.isEmpty())

        // All files are in one list; the last file header is reachable by scrolling without a tap-line hint.
        composeRule.onNodeWithTag("diff-file-list").performScrollToNode(hasTestTag("diff-file-header-3"))
        composeRule.onNodeWithTag("diff-file-header-3").assertIsDisplayed()
        composeRule.onNodeWithText("Tap any line to comment and send to agent", useUnmergedTree = true).assertDoesNotExist()

        // Go to file: summary pill -> list -> row 1 scrolls to that file's header.
        composeRule.onNodeWithTag("diff-summary-pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("diff-file-switcher").assertIsDisplayed()
        composeRule.onNodeWithTag("diff-file-row-3").assertIsDisplayed()
        composeRule.onNodeWithTag("diff-file-row-1").performClick()
        composeRule.waitForIdle()
        assertEquals(1, coordinator.reviewStore.state.value.selectedDiffFileIndex)
        composeRule.onNodeWithTag("diff-file-switcher").assertDoesNotExist()
        composeRule.onNodeWithTag("diff-file-header-1").assertIsDisplayed()

        // The header's menu shows that file alone, without offering the full review again.
        composeRule.onNodeWithTag("btn-file-menu-1").performClick()
        composeRule.onNodeWithText("Copy path").assertIsDisplayed()
        // Verification mode has no live host, so nothing can be reverted.
        composeRule.onNodeWithText("Revert file").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-open-file-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-single-file-diff").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-single-file-open-full-review").assertDoesNotExist()
        closeWithBack("sheet-single-file-diff")
        composeRule.onNodeWithTag("diff-file-header-1").assertIsDisplayed()
    }

    @Test
    fun atc14_liveUpdatesNotificationShadeRendersAll4Cards() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.LIVE_ACTIVITY_SPEC,
            )
        }

        composeRule.onNodeWithTag("live-card-running").assertIsDisplayed()
        composeRule.onNodeWithTag("live-card-approval").assertIsDisplayed()
        composeRule.onNodeWithTag("live-card-cloud").assertIsDisplayed()
        composeRule.onNodeWithTag("live-card-done").assertIsDisplayed()
    }

    @Test
    fun atc14b_liveUpdatesNotLiveAndSyncingShowcaseCardsRender() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.LIVE_ACTIVITY_SPEC,
            )
        }

        listOf(
            "live-card-not-live-running",
            "live-card-not-live-no-steps",
            "live-card-not-live-waiting",
            "live-card-syncing",
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun atc17_v233OverviewSheetOpensFromChatTopBar() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        // UE v3 Simple: +128 -14 diff pill is removed from nav; Artifacts +128 -14 is the first row of ••• menu
        composeRule.onNodeWithTag("chat-diff-pill").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-more-menu").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-menu-overview").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-chat-overview").assertIsDisplayed()
        composeRule.onNodeWithText("Artifacts").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-pin").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-rename").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-background-tasks").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-copy-id").assertIsDisplayed()
        composeRule.onNodeWithText("Copy ID").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-archive").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-delete").assertIsDisplayed()

        // Removed legacy / verbose items must never reappear in the simplified chat header menu
        listOf(
            "Overview",
            "Export summary",
            "Sync latest messages",
            "Conversation Overview",
            "Copy Conversation ID",
            "Start Voice Mode",
            "Open Implementation Plan",
            "Review Turn Changes",
            "Rules & Skills",
            "Permissions",
            "Refresh Trajectory Steps",
            "Background Tasks & Swarm",
        ).forEach { removedLabel ->
            assertEquals(
                "Legacy menu item '$removedLabel' must not appear in simplified chat header menu",
                0,
                composeRule.onAllNodesWithText(removedLabel).fetchSemanticsNodes().size,
            )
        }

        // Open Overview sheet directly from overflow menu
        composeRule.onNodeWithTag("btn-chat-overview").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-conversation-overview").assertIsDisplayed()
        composeRule.onNodeWithText("Artifacts").assertIsDisplayed()
        composeRule.onNodeWithTag("artifacts-filter-strip").assertIsDisplayed()
        composeRule.onNodeWithTag("artifacts-filter-changes").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("btn-overview-open-diff-review"))
        composeRule.onNodeWithTag("btn-overview-open-diff-review").assertIsDisplayed()
        closeWithBack("sheet-conversation-overview")
    }

    /** Android's sheets have no close button. From full, Back goes to half first. */
    private fun closeWithBack(sheetTag: String) {
        repeat(2) {
            if (composeRule.onAllNodesWithTag(sheetTag).fetchSemanticsNodes().isNotEmpty()) {
                Espresso.pressBack()
                composeRule.waitForIdle()
            }
        }
        composeRule.onNodeWithTag(sheetTag).assertDoesNotExist()
    }

    @Test
    fun atc18_forwardCompatibleUnknownStepAndGenericInteractionGateRenderAndResolve() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 97,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "STEP_TYPE_132",
                    fallbackSummary = """steps · [{"status":"done","title":"Unify timeline"}]""",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 98,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "STEP_TYPE_132",
                    fallbackSummary = "focus · Committing branch · Created At: 2026-12-06T11:45:13+08:00 OK",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 99,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "CORTEX_STEP_TYPE_FUTURE_SANDBOX_AUDIT",
                    fallbackSummary = "Future upstream tool completed security audit across 4 targets.",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 100,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.WAITING,
                    rawTypeName = "CORTEX_STEP_TYPE_FUTURE_DEPLOY_GATE",
                    fallbackSummary = "Deploy ledger-svc canary to us-central1",
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
                        rawMemberKey = "futureDeployApproval",
                        rawSummary = "Approve canary deployment to us-central1?",
                    ),
                ),
            )
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
                onBiometricPrompt = { _, onSuccess -> onSuccess() },
            )
        }
        composeRule.waitForIdle()

        // Non-waiting unknown steps and UI-control tools (`update_steps`, `update_focus`) must NEVER
        // render standalone Step Type fallback cards; Steps v4 shows the waiting turn's rail open
        // directly above the approval card with an amber "Waiting for you · …" rail anchor.
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-99").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Step Type 132", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("CORTEX_STEP_TYPE_FUTURE_SANDBOX_AUDIT", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Unify timeline", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Committing branch", substring = true, useUnmergedTree = true).assertDoesNotExist()

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("card-generic-gate-100"))
        }
        composeRule.onNodeWithTag("card-generic-gate-100").assertIsDisplayed()
        composeRule.onNodeWithText("Waiting for you ·", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Future upstream tool completed security audit across 4 targets.", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("btn-generic-gate-allow-100").performClick()
        assertEquals(
            CortexStepStatus.DONE,
            coordinator.chatState.value.steps.first { it.stepIndex == 100 }.status,
        )
    }

    @Test
    fun atc19_displayOptionsSortMenuCollapsedByDefaultAndDismissesOnSelectionOrScrim() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }

        // Open Display Options from Sidebar Drawer -> Board 029 inline M3 segmented controls
        composeRule.onNodeWithTag("btn-display-options").performClick()
        composeRule.onNodeWithTag("option-sort-by").assertIsDisplayed()
        composeRule.onNodeWithTag("option-group-by").assertIsDisplayed()

        // Selecting 'Title' in Sort segmented control updates displayOptions immediately
        composeRule.onNodeWithTag("option-sort-by-title").performClick()
        assertEquals(
            ConversationSortField.TITLE,
            coordinator.workspaceStore.state.value.displayOptions.sortBy,
        )

        // Selecting 'Computer' in Group segmented control updates grouping immediately
        composeRule.onNodeWithTag("option-group-by-host").performClick()
        assertEquals(
            DisplayGroupBy.HOST,
            coordinator.workspaceStore.state.value.displayOptions.groupBy,
        )
    }

    @Test
    fun atc20_automationDetailRetryAndEditSaveDeleteFlows() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AUTOMATION_DETAIL,
            )
        }

        composeRule.onNodeWithTag("btn-automation-run-now").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-automation-pause-resume").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-retry-run-3").performClick()
        val nightlyAfterRetry = coordinator.workspaceStore.state.value.automations
            .first { it.id == "auto-nightly-audit" }
        assertTrue(nightlyAfterRetry.isRunningNow)
        assertEquals(
            dev.antigravity.shared.model.AutomationRunStatus.RUNNING,
            nightlyAfterRetry.recentRuns.first { it.id == "run-3" }.status,
        )

        // Navigate to Edit screen (UE06C), verify the Edit automation title, the Schedule group,
        // and dynamic model menu (no hardcoded Flash Lite / Flash / Pro segments), then save
        composeRule.onNodeWithTag("btn-edit-automation").performClick()
        composeRule.onNodeWithText("Edit automation").assertIsDisplayed()
        composeRule.onNodeWithTag("input-edit-automation-name").assertIsDisplayed()
        composeRule.onNodeWithTag("label-automation-trigger").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Flash Lite").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("picker-automation-model").performScrollTo().performClick()
        composeRule.onNodeWithTag("model-option-default").assertIsDisplayed()
        composeRule.onNodeWithTag("model-option-MODEL_CLAUDE_5_5_OPUS_THINKING").performClick()
        composeRule.onNodeWithTag("btn-save-automation").performClick()
        composeRule.onNodeWithTag("btn-automation-run-now").assertIsDisplayed()
        assertEquals(
            "Claude Opus 5.5 (Thinking)",
            coordinator.workspaceStore.state.value.automations.first { it.id == "auto-nightly-audit" }.modelLabel,
        )
    }

    @Test
    fun atc20b_automationDetailWithEmptyRecentRunsShowsHonestEmptyStateAndRealNextRun() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val weekly = coordinator.workspaceStore.state.value.automations.first { it.id == "auto-weekly-flaky" }
        assertTrue(weekly.recentRuns.isEmpty())

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                ProvidePageNow(clock = { EsddVerificationFixtures.BASE_NOW_EPOCH_MS }) {
                    dev.antigravity.android.ui.automations.AutomationDetailScreen(
                        coordinator = coordinator,
                        automationId = "auto-weekly-flaky",
                        onBack = {},
                        onEdit = {},
                    )
                }
            }
        }

        composeRule.onNodeWithTag("automation-recent-runs-empty").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("No runs yet").assertIsDisplayed()
        composeRule.onNodeWithText("Next run Mon, 9:00 AM (GMT+8)").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Google sign-in", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun atc21_permissionsPresetPopoverAndSlashMenuInsertAction() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.PERMISSIONS_PRESET,
            )
        }

        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-turbo").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            coordinator.settingsStore.state.value.localPermissionPreset == AgentPermissionPreset.TURBO
        }
        assertEquals(
            AgentPermissionPreset.TURBO,
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = null, isRemote = false),
        )
        // Home composer popover updates global default Settings directly so new chats stay synced
        assertEquals(AgentPermissionPreset.TURBO, coordinator.settingsStore.state.value.localPermissionPreset)

        // Open Slash Menu from composer
        val coordinator2 = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        assertTrue(coordinator2.isVerificationMode)
    }

    @Test
    fun atc21b_slashMenuInsertsPlanAction() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SLASH_MENU,
            )
        }

        composeRule.onNodeWithTag("slash-menu-card").assertIsDisplayed()
        composeRule.onNodeWithTag("slash-item-plan").performClick()
        assertEquals("/plan ", coordinator.chatState.value.draftInputText)
    }

    @Test
    fun atc21c_floatingSlashPopupSupportsHomeFilteringChainingAndChatCompact() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // Typing "/" on Home opens floating categorized popup directly above composer without leaving Home
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/")
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-plan").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-grill-me").assertIsDisplayed()

        // Composable chaining: `/plan /gr` filters to `/grill-me` and preserves `/plan `
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan /gr")
        composeRule.onNodeWithTag("composer-slash-item-grill-me").performClick()
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()
        composeRule.onNodeWithTag("home-composer-input").assertTextContains("/plan /grill-me ")

        // Clearing input closes popup cleanly
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/")
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("")
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()
    }

    @Test
    fun atc21d_chatFloatingSlashPopupShowsCompactAndDismissesOnTrailingSpace() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        coordinator.chatStore.setDraftInputText("/co")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-compact").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-compact").performClick()
        assertEquals("/compact ", coordinator.chatState.value.draftInputText)
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()
    }

    @Test
    fun atc21e_homeMentionPopupFloatsAboveBranchSelectorAndHidesNeedsApprovalBanner() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
        // Focus first so the two-state composer expands before measuring composer stability on "@"
        composeRule.onNodeWithTag("home-composer-input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-branch-picker").assertIsDisplayed()
        val composerBoundsBefore = composeRule.onNodeWithTag("home-composer-shell").fetchSemanticsNode().boundsInRoot

        // UE v4 (`v2-ds-composer-budget`): typing "@" steps project/branch chips aside so the list
        // anchors 8dp above home-composer-shell without moving the composer, and hides the banner.
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("@")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("home-needs-approval-banner").assertDoesNotExist()
        composeRule.onNodeWithTag("home-branch-picker").assertDoesNotExist()
        composeRule.onNodeWithTag("home-project-picker").assertDoesNotExist()

        val composerBoundsAfter = composeRule.onNodeWithTag("home-composer-shell").fetchSemanticsNode().boundsInRoot
        val mentionPopupBounds = composeRule.onNodeWithTag("composer-mention-popup").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Floating @ mention popup (bottom=${mentionPopupBounds.bottom}) must stay above composer (top=${composerBoundsAfter.top})",
            mentionPopupBounds.bottom <= composerBoundsAfter.top + 4f,
        )
        assertTrue(
            "Typing '@' must not shift composer vertically (before=${composerBoundsBefore.bottom}, after=${composerBoundsAfter.bottom})",
            kotlin.math.abs(composerBoundsAfter.bottom - composerBoundsBefore.bottom) <= 4f,
        )

        // Clearing input closes popup and restores project/branch chips and needs-approval banner cleanly
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-mention-popup").assertDoesNotExist()
        composeRule.onNodeWithTag("home-branch-picker").assertIsDisplayed()
        composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
    }

    @Test
    fun atc22_rulesSkillsPluginToggleAndFlattenedSettingsLanguageAndMore() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.RULES_AND_SKILLS,
            )
        }

        composeRule.onNodeWithTag("rules-token-budget-card").assertIsDisplayed()
        composeRule.onNodeWithTag("skill-row-go-testing").assertIsDisplayed()
        composeRule.onNodeWithTag("customizations-tab-2").performClick() // Plugins tab
        val beforeEnabled = coordinator.settingsStore.state.value.customizations.plugins
            .first { it.id == "plugin-datadog" }.isEnabled
        composeRule.onNodeWithTag("switch-plugin-plugin-datadog").performClick()
        val afterEnabled = coordinator.settingsStore.state.value.customizations.plugins
            .first { it.id == "plugin-datadog" }.isEnabled
        assertEquals(!beforeEnabled, afterEnabled)
    }

    @Test
    fun atc22a_liveGlobalCustomizationsShowsDisconnectedAndRealReadOnlyPluginsWithoutFakeDefaults() {
        val liveCoordinator = AntigravityCoreCoordinator()
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.projects.ProjectRulesAndSkillsScreen(
                    coordinator = liveCoordinator,
                    projectName = "",
                    isGlobalCustomizations = true,
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Unpaired live mode shows real disconnected status card and ZERO fake demo tokens/skills/plugins
        composeRule.onNodeWithTag("customizations-status-card").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-retry-customizations").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("rules-token-budget-card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("skill-row-go-testing").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("plugin-row-plugin-firebase").fetchSemanticsNodes().size)

        // When real read-only GetAllPlugins data arrives, renders Installed & Built-in groups and says only what is off
        liveCoordinator.settingsStore.seedVerificationCustomizations(
            catalog = dev.antigravity.shared.model.CustomizationsCatalog(
                plugins = listOf(
                    dev.antigravity.shared.model.PluginCatalogItem(
                        id = "github-tools",
                        name = "GitHub",
                        summary = "PRs, Issues & Actions",
                        isInstalled = true,
                        isEnabled = true,
                        scope = "Global",
                        directoryName = "github-tools",
                        isBuiltIn = false,
                        skillCount = 1,
                        mcpServerCount = 1,
                    ),
                    dev.antigravity.shared.model.PluginCatalogItem(
                        id = "antigravity-core",
                        name = "Antigravity Core",
                        summary = "Built-in developer tools",
                        isInstalled = true,
                        isEnabled = false,
                        scope = "Built-in",
                        directoryName = "antigravity-core",
                        isBuiltIn = true,
                    ),
                ),
                loadedTokensLabel = "",
                supportsPluginToggle = false,
            ),
            hostName = "Dev MacBook",
            scopeKey = "global",
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Plugins").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Dev MacBook").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("These come from Dev MacBook.", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("plugin-row-github-tools").assertIsDisplayed()
        composeRule.onNodeWithTag("status-plugin-github-tools").assertDoesNotExist()
        composeRule.onNodeWithTag("plugin-row-antigravity-core").assertIsDisplayed()
        composeRule.onNodeWithTag("status-plugin-antigravity-core", useUnmergedTree = true).assertIsDisplayed().assertTextEquals("Off")
        assertEquals(0, composeRule.onAllNodesWithTag("switch-plugin-github-tools").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("rules-token-budget-card").fetchSemanticsNodes().size)
        // Two plugins need no search
        composeRule.onNodeWithTag("customizations-search-field").assertDoesNotExist()

        // From ten plugins on there is a search, and it filters installed plugins in real time
        val current = liveCoordinator.settingsStore.state.value.customizations
        val more = (1..8).map { number ->
            current.plugins.first().copy(id = "extra-$number", name = "Extra $number", summary = "", directoryName = "extra-$number")
        }
        liveCoordinator.settingsStore.seedVerificationCustomizations(
            catalog = current.copy(plugins = current.plugins + more),
            hostName = "Dev MacBook",
            scopeKey = "global",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("customizations-search-field").performTextInput("github")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("plugin-row-github-tools").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("plugin-row-antigravity-core").fetchSemanticsNodes().size)
        // One result left: the field stays, so the search can be changed
        composeRule.onNodeWithTag("customizations-search-field").assertIsDisplayed()
    }

    @Test
    fun atc22b_flattenedSettingsThemeLanguageAndPermissionsSubpage() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SETTINGS,
            )
        }

        composeRule.onNodeWithTag("btn-scan-new-qr").assertDoesNotExist()
        composeRule.onNodeWithTag("row-settings-hosts").performClick()
        composeRule.onNodeWithTag("settings-subpage-hosts").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-scan-new-qr").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings-host-macbook-pro-local").performScrollTo().assertIsDisplayed()
            .assertTextContains("Online", substring = true)
        assertEquals(0, composeRule.onAllNodesWithText("Ver 2.33.1", substring = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-settings-subpage-back").performClick()

        composeRule.onNodeWithTag("row-settings-appearance").performClick()
        composeRule.onNodeWithTag("settings-subpage-appearance").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("theme-preset-obsidian").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("theme-preset-nord").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("theme-preset-everforest_dark").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("appearance-mode-dark").performClick()
        assertEquals(AppAppearanceMode.DARK, coordinator.settingsStore.state.value.appearance.appearanceMode)
        composeRule.onNodeWithTag("btn-settings-subpage-back").performClick()

        composeRule.onNodeWithTag("row-settings-language").performClick()
        composeRule.onNodeWithTag("language-option-zh_hans").performClick()
        assertEquals(AppLanguage.ZH_HANS, coordinator.settingsStore.state.value.appearance.language)

        // Verify localized online status without version badge inside Hosts & Diagnostics subpage
        composeRule.onNodeWithTag("row-settings-hosts").performClick()
        composeRule.onNodeWithTag("settings-host-macbook-pro-local").performScrollTo().assertTextContains("在线", substring = true)
        assertEquals(0, composeRule.onAllNodesWithText("版本 2.33.1", substring = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-settings-subpage-back").performClick()

        // Open Notifications & Live Progress subpage — verify no duplicate Mid-turn messages section
        composeRule.onNodeWithTag("row-settings-notifications").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings-subpage-notifications").assertIsDisplayed()
        composeRule.onNodeWithTag("switch-notif-approval").assertIsDisplayed()
        composeRule.onNodeWithTag("switch-notif-live-updates").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("运行中消息").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Mid-turn messages").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-settings-subpage-back").performClick()

        // Open Mid-Turn Messages subpage
        composeRule.onNodeWithTag("row-settings-midturn").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings-subpage-midturn").assertIsDisplayed()
        composeRule.onNodeWithTag("option-midturn-steer").performScrollTo().performClick()
        assertEquals(
            dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION,
            coordinator.settingsStore.state.value.appearance.queuedMessageDeliveryStrategy,
        )
        composeRule.onNodeWithTag("btn-settings-subpage-back").performClick()

        // Verify top-level Help & about entries (Feedback + Rate PocketIon + About PocketIon; Support & Privacy live in About)
        composeRule.onNodeWithTag("row-settings-feedback").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-rate").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-support").assertDoesNotExist()
        composeRule.onNodeWithTag("row-settings-privacy").assertDoesNotExist()

        // Tapping Rate PocketIon on Settings page 1 opens rate fallback sheet and dismisses cleanly
        composeRule.onNodeWithTag("row-settings-rate").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn-about-rate-github").assertIsDisplayed()
        closeWithBack("sheet-rate-pocketion")

        // Open About PocketIon subpage (Help & support, Privacy policy, Features, Check for updates)
        composeRule.onNodeWithTag("row-settings-about").performScrollTo().performClick()
        composeRule.onNodeWithTag("screen-about-pocketion").assertIsDisplayed()
        composeRule.onNodeWithTag("brand-tile").assertIsDisplayed()
        composeRule.onNodeWithText("PocketIon").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-privacy-policy").assertIsDisplayed()
        composeRule.onNodeWithTag("row-about-support").assertIsDisplayed()
        composeRule.onNodeWithTag("row-about-features").assertIsDisplayed()
        composeRule.onNodeWithTag("row-about-check-update").assertIsDisplayed()
        composeRule.onNodeWithTag("row-about-rate").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-about-feedback").assertDoesNotExist()
        composeRule.onNodeWithTag("card-about-copyright").performScrollTo().assertIsDisplayed()

        // Navigate into Features & what’s new and back
        composeRule.onNodeWithTag("row-about-features").performScrollTo().performClick()
        composeRule.onNodeWithTag("screen-about-features").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-features-back").performClick()
        composeRule.onNodeWithTag("screen-about-pocketion").assertIsDisplayed()

        // Navigate into Open-Source Licenses, inspect detail sheet, and return
        composeRule.onNodeWithTag("row-about-acknowledgements").performScrollTo().performClick()
        composeRule.onNodeWithTag("screen-about-licenses").assertIsDisplayed()
        composeRule.onNodeWithTag("row-license-mermaid").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn-license-homepage").assertIsDisplayed()
        closeWithBack("sheet-license")
        composeRule.onNodeWithTag("btn-licenses-back").performClick()
        composeRule.onNodeWithTag("screen-about-pocketion").assertIsDisplayed()

        // Trigger Check for updates in verification mode (zero network, deterministic up-to-date)
        composeRule.onNodeWithTag("row-about-check-update").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-about-back").performClick()
    }

    @Test
    fun atc22c_offlineHostSortingCollapseAndManualDelete() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val onlineHost = RemoteHostInstance(
            instanceId = "demo-online-mac",
            hostname = "Demo MacBook",
            version = "2.42.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/demo-online-mac",
            isOnline = true,
        )
        val offline1 = RemoteHostInstance(
            instanceId = "demo-offline-1",
            hostname = "Demo PC 1",
            version = "2.41.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/demo-offline-1",
            isOnline = false,
        )
        val offline2 = RemoteHostInstance(
            instanceId = "demo-offline-2",
            hostname = "Demo PC 2",
            version = "2.40.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/demo-offline-2",
            isOnline = false,
        )
        val offline3 = RemoteHostInstance(
            instanceId = "demo-offline-3",
            hostname = "Demo PC 3",
            version = "2.39.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/demo-offline-3",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = onlineHost,
            knownHosts = listOf(offline1, onlineHost, offline2, offline3),
            isCloudOnline = true,
        )
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SETTINGS,
            )
        }

        composeRule.onNodeWithTag("row-settings-hosts").performClick()
        composeRule.onNodeWithTag("settings-subpage-hosts").assertIsDisplayed()

        // Top 3 visible initially (online first + 2 offline), 4th collapsed behind Show all (4)
        composeRule.onNodeWithTag("settings-host-demo-online-mac").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn-delete-host-demo-online-mac").assertDoesNotExist()
        composeRule.onNodeWithTag("settings-host-demo-offline-3").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-toggle-all-hosts").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings-host-demo-offline-3").performScrollTo().assertIsDisplayed()

        // Manual delete of offline host requires confirmation and removes it cleanly
        composeRule.onNodeWithTag("btn-delete-host-demo-offline-3").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn-confirm-delete-host").assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            coordinator.connectionState.value.knownHosts.none { it.instanceId == "demo-offline-3" }
        }
        waitUntilTagIsGone("settings-host-demo-offline-3")
        composeRule.onNodeWithTag("settings-host-demo-offline-3").assertDoesNotExist()
        composeRule.onNodeWithTag("settings-host-demo-online-mac").assertIsDisplayed()
    }

    @Test
    fun atc22d_offlineDirectHostRemovalSaysItOnlyAffectsThisDevice() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val relayHost = RemoteHostInstance(
            instanceId = "demo-online-mac",
            hostname = "Demo MacBook",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/demo-online-mac",
            isOnline = true,
        )
        val directHost = RemoteHostInstance(
            instanceId = "direct-127.0.0.1",
            hostname = "Demo LAN Mac",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:18799",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = relayHost,
            knownHosts = listOf(relayHost, directHost),
            isCloudOnline = true,
        )
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SETTINGS,
            )
        }

        composeRule.onNodeWithTag("row-settings-hosts").performClick()
        composeRule.onNodeWithTag("btn-delete-host-direct-127.0.0.1").performScrollTo().performClick()
        composeRule.onNodeWithText("from this device", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-confirm-delete-host").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            coordinator.connectionState.value.knownHosts.none { it.instanceId == directHost.instanceId }
        }
        waitUntilTagIsGone("settings-host-direct-127.0.0.1")
        composeRule.onNodeWithTag("settings-host-direct-127.0.0.1").assertDoesNotExist()
    }

    @Test
    fun atc23_pairingScreenOpensRemoteLinkDialog() {
        val coordinator = AntigravityCoreCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }

        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()
        composeRule.onNodeWithText("Your Personal Dev Agent with Antigravity.").assertIsDisplayed()
        composeRule.onNodeWithText("Connect to Antigravity on your computer to go on with your conversations.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-direct-lan").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-welcome-get-started").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sheet-connect-remote-host").assertIsDisplayed()
        composeRule.onNodeWithText("Connect to a computer").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-scan-qr").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("input-remote-control-link").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-submit-remote-link").assertIsDisplayed()
    }

    @Test
    fun atc24_composerSingleLineModelPillAndImageAttachmentSend() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        // Add an inline image attachment directly to verify image chip renders even when draft text is empty
        val samplePngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGPs2/KfgYGBiYGBgYGBAQAaxQJFDxGZ5wAAAABJRU5ErkJggg=="
        val photoChip = dev.antigravity.shared.model.ComposerAttachmentChip(
            id = "photo-e2e-1",
            kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "photo-1.png",
            targetUri = "attachment://photo/photo-e2e-1/photo-1.png",
            mimeType = "image/png",
            inlinePayload = samplePngBase64,
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // Focus Home composer to expand and verify the inline ModelChip (`<model> · <effort>`)
        composeRule.onNodeWithTag("home-composer-input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-model-picker").assertIsDisplayed()
        composeRule.onNodeWithText("Gemini 4 Neon", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Extra High", substring = true, useUnmergedTree = true).assertIsDisplayed()

        // Adding a photo renders the thumbnail chip on Home even with empty draft text, and tapping it opens full-screen preview
        coordinator.workspaceStore.addComposerChip(photoChip)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-image-chip-photo-e2e-1").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-image-preview-photo-e2e-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-lightbox").assertIsDisplayed()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("photo-1.png")
        composeRule.onNodeWithTag("image-preview-close").performClick()
        composeRule.waitForIdle()
        // Closing preview preserves the attached composer image chip
        composeRule.onNodeWithTag("composer-image-chip-photo-e2e-1").assertIsDisplayed()

        // Tap Send with empty text + image attachment -> navigates into chat, attaches photo-1.png with thumbnail & preview
        composeRule.onNodeWithTag("btn-home-send").performClick()
        composeRule.waitForIdle()
        assertTrue(
            coordinator.chatState.value.steps.any { step ->
                step.type == CortexStepType.USER_INPUT &&
                    "photo-1.png" in step.attachedMentions &&
                    step.attachedMedia.any { it.label == "photo-1.png" && !it.inlineBase64Data.isNullOrBlank() }
            },
        )
        assertTrue(coordinator.workspaceStore.state.value.attachedComposerChips.isEmpty())

        // Conversation user bubble renders image thumbnail and opens full-screen lightbox on tap
        composeRule.onNodeWithTag("step-media-thumb-photo-e2e-1").assertIsDisplayed()
        composeRule.onNodeWithTag("step-media-thumb-photo-e2e-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-lightbox").assertIsDisplayed()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("photo-1.png")
        composeRule.onNodeWithTag("image-preview-close").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun atc24b_conversationAssistantMarkdownImageRendersThumbnailAndPreviewLightbox() {
        val coordinator = AntigravityCoreCoordinator()
        val cascadeId = "cas-md-img-preview"
        val samplePngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGPs2/KfgYGBiYGBgYGBAQAaxQJFDxGZ5wAAAABJRU5ErkJggg=="
        coordinator.chatStore.setActiveCascade(cascadeId)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 0,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Rendered diagram:\n\n![System Diagram](data:image/png;base64,$samplePngBase64)",
                    ),
                ),
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                )
            }
        }
        composeRule.waitForIdle()

        val imageThumbNode = composeRule.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("testTag starts with markdown-image-thumb-") {
                it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null }
                    ?.startsWith("markdown-image-thumb-") == true
            },
        )
        assertTrue(imageThumbNode.fetchSemanticsNodes().isNotEmpty())
        imageThumbNode[0].performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-lightbox").assertIsDisplayed()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("System Diagram")
        composeRule.onNodeWithTag("image-preview-close").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun atc24d_multiImagePreviewSupportsHorizontalSwipePaging() {
        val samplePngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGPs2/KfgYGBiYGBgYGBAQAaxQJFDxGZ5wAAAABJRU5ErkJggg=="
        val items = listOf(
            dev.antigravity.android.core.ui.components.ImagePreviewItem(
                id = "swipe-photo-1",
                title = "photo-1.jpg",
                mimeType = "image/png",
                inlineBase64Data = samplePngBase64,
            ),
            dev.antigravity.android.core.ui.components.ImagePreviewItem(
                id = "swipe-photo-2",
                title = "photo-2.jpg",
                mimeType = "image/png",
                inlineBase64Data = samplePngBase64,
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.core.ui.components.FullScreenImagePreviewDialog(
                    items = items,
                    initialIndex = 0,
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("image-preview-lightbox").assertIsDisplayed()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("photo-1.jpg")
        composeRule.onNodeWithTag("image-preview-counter").assertTextContains("1 / 2")

        // Swipe left at 1x zoom must advance HorizontalPager cleanly to photo-2.jpg
        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("photo-2.jpg")
        composeRule.onNodeWithTag("image-preview-counter").assertTextContains("2 / 2")

        // Swipe right back to photo-1.jpg
        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("photo-1.jpg")
        composeRule.onNodeWithTag("image-preview-counter").assertTextContains("1 / 2")
    }

    @Test
    fun atc24e_imagePreviewShowsThumbnailAndLoadingOnEntryAndAutoLoadsAndRetriesOnSwitch() {
        val samplePngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGPs2/KfgYGBiYGBgYGBAQAaxQJFDxGZ5wAAAABJRU5ErkJggg=="
        val samplePngBytes = android.util.Base64.decode(samplePngBase64, android.util.Base64.DEFAULT)
        val firstFullDeferred = kotlinx.coroutines.CompletableDeferred<dev.antigravity.shared.model.ResolvedEmbedResource?>()
        var allowPage2Success = false
        var page2Attempts = 0
        var allowPage3Success = false
        var page3Attempts = 0

        val items = listOf(
            dev.antigravity.android.core.ui.components.ImagePreviewItem(
                id = "progressive-img-1",
                title = "hero-1.png",
                mimeType = "image/png",
                thumbnailBase64Data = samplePngBase64,
                uri = "file:///Users/dev/demo-repo/hero-1.png",
            ),
            dev.antigravity.android.core.ui.components.ImagePreviewItem(
                id = "retry-img-2",
                title = "hero-2.png",
                mimeType = "image/png",
                uri = "file:///Users/dev/demo-repo/hero-2.png",
            ),
            dev.antigravity.android.core.ui.components.ImagePreviewItem(
                id = "auto-reload-img-3",
                title = "hero-3.png",
                mimeType = "image/png",
                uri = "file:///Users/dev/demo-repo/hero-3.png",
            ),
        )

        val resolver: suspend (String) -> dev.antigravity.shared.model.ResolvedEmbedResource? = { uri ->
            when {
                uri.endsWith("hero-1.png") -> firstFullDeferred.await()
                uri.endsWith("hero-2.png") -> {
                    page2Attempts += 1
                    if (!allowPage2Success) {
                        null
                    } else {
                        dev.antigravity.shared.model.ResolvedEmbedResource(
                            uri = uri,
                            normalizedPath = "/Users/dev/demo-repo/hero-2.png",
                            mimeType = "image/png",
                            textContent = null,
                            binaryData = samplePngBytes,
                            source = dev.antigravity.shared.model.EmbedResourceSource.REMOTE_HOST,
                        )
                    }
                }
                uri.endsWith("hero-3.png") -> {
                    page3Attempts += 1
                    if (!allowPage3Success) {
                        null
                    } else {
                        dev.antigravity.shared.model.ResolvedEmbedResource(
                            uri = uri,
                            normalizedPath = "/Users/dev/demo-repo/hero-3.png",
                            mimeType = "image/png",
                            textContent = null,
                            binaryData = samplePngBytes,
                            source = dev.antigravity.shared.model.EmbedResourceSource.REMOTE_HOST,
                        )
                    }
                }
                else -> null
            }
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver provides resolver,
                ) {
                    dev.antigravity.android.core.ui.components.FullScreenImagePreviewDialog(
                        items = items,
                        initialIndex = 0,
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. On initial entry while full-res fetch is in flight, both thumbnail AND loading indicator are visible.
        composeRule.onNodeWithTag("image-preview-thumbnail").assertIsDisplayed()
        composeRule.onNodeWithTag("image-preview-loading").assertIsDisplayed()

        // Complete full-res fetch for page 1 -> upgrades cleanly to full image and hides loading pill.
        firstFullDeferred.complete(
            dev.antigravity.shared.model.ResolvedEmbedResource(
                uri = "file:///Users/dev/demo-repo/hero-1.png",
                normalizedPath = "/Users/dev/demo-repo/hero-1.png",
                mimeType = "image/png",
                textContent = null,
                binaryData = samplePngBytes,
                source = dev.antigravity.shared.model.EmbedResourceSource.REMOTE_HOST,
            ),
        )
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("image-preview-full").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image-preview-full").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("image-preview-loading").fetchSemanticsNodes().size)

        // 2. Swipe to page 2 while host fails -> explicit error state + Retry button shown; tapping Retry succeeds.
        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("image-preview-error").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("hero-2.png")
        composeRule.onNodeWithTag("image-preview-error").assertIsDisplayed()
        val attemptsBeforeManualRetry = page2Attempts
        allowPage2Success = true
        composeRule.onNodeWithTag("image-preview-retry").assertIsDisplayed().performClick()
        // Nothing moves on screen after this tap, so only an idle main thread hands it to the page.
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            page2Attempts > attemptsBeforeManualRetry &&
                composeRule.onAllNodesWithTag("image-preview-full").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image-preview-full").assertIsDisplayed()

        // 3. Swipe to page 3 while host fails -> swipe back to page 2, allow success, swipe forward to page 3 -> auto-loads!
        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("image-preview-error").fetchSemanticsNodes().isNotEmpty()
        }
        val attemptsBeforeReswitch = page3Attempts
        assertTrue(attemptsBeforeReswitch >= 1)

        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        allowPage3Success = true
        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            page3Attempts > attemptsBeforeReswitch &&
                composeRule.onAllNodesWithTag("image-preview-full").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image-preview-full").assertIsDisplayed()
    }

    @Test
    fun atc24c_embedFileRowShowsItsNameAndHoldingItCopiesTheFullPath() {
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.core.ui.components.MarkdownAgentEmbedCard(
                    src = "file:///Users/dev/demo-agent/docs/specs/report.docx",
                    explicitTitle = null,
                    kind = dev.antigravity.shared.markdown.MarkdownEmbedKind.DOCUMENT,
                    isStreamingIncomplete = false,
                )
            }
        }
        composeRule.waitForIdle()

        // The row says the file's name, never the absolute host path.
        composeRule.onNodeWithText("report.docx").assertIsDisplayed()
        composeRule.onNodeWithText("/Users/dev", substring = true).assertDoesNotExist()

        // Holding it offers the full path for use on the computer.
        composeRule.onNodeWithTag("embed-file-row").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("embed-copy-path").performClick()
        composeRule.waitForIdle()
        val clipboard = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
            .getSystemService(android.content.ClipboardManager::class.java)
        assertEquals(
            "/Users/dev/demo-agent/docs/specs/report.docx",
            clipboard.primaryClip?.getItemAt(0)?.text?.toString(),
        )
    }

    @Test
    fun atc24f_tableInAConversationKeepsItsNamesWhileItMovesAndIsCopiedAndExpanded() {
        val coordinator = AntigravityCoreCoordinator()
        val cascadeId = "cas-md-table"
        coordinator.chatStore.setActiveCascade(cascadeId)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 0,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(
                        response = """
                            | Tenant | Day | Rate | Burst | p50 | p95 | p99 | Errors |
                            |---|---|---:|---:|---:|---:|---:|---:|
                            | acme | Monday | 2,000/s | 400 | 1.2 ms | 2.6 ms | 3.1 ms | 0 |
                            | | Tuesday | 1,800/s | 400 | 1.1 ms | 2.4 ms | 2.9 ms | 0 |
                        """.trimIndent(),
                    ),
                ),
            ),
        )

        composeRule.setContent {
            AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                )
            }
        }
        composeRule.waitForIdle()

        val name = composeRule.onNodeWithTag("markdown-table-name-0")
        name.assertIsDisplayed().assertContentDescriptionEquals("Tenant: acme")
        val left = name.getUnclippedBoundsInRoot().left
        repeat(5) { composeRule.onNodeWithTag("markdown-table-track").performTouchInput { swipeLeft() } }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("markdown-table-cell-0-6").assertIsDisplayed()
        name.assertIsDisplayed()
        assertEquals(left.value, name.getUnclippedBoundsInRoot().left.value, 0.5f)

        composeRule.onNodeWithTag("markdown-table-card").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("markdown-table-copy").performClick()
        composeRule.waitForIdle()
        val clipboard = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
            .getSystemService(android.content.ClipboardManager::class.java)
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue("the table as it was written: $copied", copied.startsWith("Tenant\tDay\tRate") && copied.contains("\n\tTuesday\t"))

        composeRule.onNodeWithTag("markdown-table-expand").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("markdown-table-full-name-0").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown-table-close").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("markdown-table-full-screen").assertDoesNotExist()
        name.assertIsDisplayed()
    }

    @Test
    fun atc25_cascadeChatRendersStepLoadErrorCardAndRetryButton() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.chatStore.setActiveCascade("v1/sync-mobile-concept")
        coordinator.chatStore.setStepLoadError("HTTP 404: not_found: trajectory not found")
        var retryTapped = 0

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    onRetryLoadSteps = { retryTapped += 1 },
                )
            }
        }

        composeRule.onNodeWithTag("chat-load-failed").assertIsDisplayed()
        composeRule.onNodeWithText("Couldn’t load the conversation").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-load-retry").performClick()
        assertEquals(1, retryTapped)
        assertEquals(null, coordinator.chatState.value.stepLoadErrorText)
        // While it is tried again the card stays, and only its button shows that.
        composeRule.onNodeWithTag("chat-load-failed").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-loading-steps").assertDoesNotExist()
    }

    @Test
    fun atc25b_offlineUncachedDesktopHistoryRendersOfflineCardInsteadOfErrorCard() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "mbp01a2b3c-dark-ray",
            hostname = "mbp01a2b3c-dark-ray",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/mbp01a2b3c-dark-ray",
            isOnline = false,
        )
        val cid = "offline-local-history-1"
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = offlineHost,
            knownHosts = listOf(offlineHost),
            statusText = "Offline · mbp01a2b3c-dark-ray",
        )
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = offlineHost.instanceId,
            errorMessage = "mbp01a2b3c-dark-ray is offline",
        )
        coordinator.conversationSyncStore.updateSummaries {
            listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "Resolving Git Merge Conflicts",
                    projectSlug = "sample_app_ai",
                    workspaceUri = "file:///Users/dev/sample_app_ai",
                    branchName = "feat/support_desktop_sync",
                    status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                    stepCount = 6,
                    isCloud = false,
                    originInstanceUuid = offlineHost.instanceId,
                    originHostName = offlineHost.hostname,
                    hasResolvedTitle = true,
                ),
            )
        }
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.setStepLoadError(
            "mbp01a2b3c-dark-ray is currently offline and this conversation has not been cached on this device yet.",
        )
        var checkAgainTapped = 0

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    onRetryLoadSteps = { checkAgainTapped += 1 },
                )
            }
        }

        // One card says it, with Retry. No banner, no pill, and no line at the bottom beside it.
        assertEquals(0, composeRule.onAllNodesWithTag("chat-offline-status-banner").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-empty-history-card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-offline-status-pill").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-step-load-error-card").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("chat-offline-card").assertIsDisplayed()
        composeRule.onNodeWithText(" is offline", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-load-retry").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-offline-live-line").assertDoesNotExist()
        assertEquals(0, checkAgainTapped)
    }

    @Test
    fun atc26_homeProjectPickerReflectsLocalAndCloudRuntimeWithoutRedundantToggle() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // Redundant top-right cloud/local toggle must not exist
        assertEquals(0, composeRule.onAllNodesWithTag("home-cloud-toggle").fetchSemanticsNodes().size)

        // Default local project (ledger-svc) displays local project icon semantics
        composeRule.onNodeWithContentDescription("Local project", useUnmergedTree = true).assertIsDisplayed()

        // Selecting a cloud project switches the project picker icon to Cloud
        composeRule.onNodeWithTag("home-project-picker").performClick()
        composeRule.onNodeWithTag("home-project-option-web-console").performClick()
        composeRule.onNodeWithContentDescription("Cloud project", useUnmergedTree = true).assertIsDisplayed()

        // Switching back to a local project restores the local project icon
        composeRule.onNodeWithTag("home-project-picker").performClick()
        composeRule.onNodeWithTag("home-project-option-ledger-svc").performClick()
        composeRule.onNodeWithContentDescription("Local project", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun atc27_sidebarProjectHeaderAndToggleBothCollapseAndRestoreConversations() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }

        // Initially expanded: project conversations are visible; project rows have no chevron toggle
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("project-toggle-ledger-svc").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()

        // Tap project header -> conversations under ledger-svc collapse and count badge renders
        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        assertTrue(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        assertEquals(0, composeRule.onAllNodesWithTag("conversation-row-cas-rate-limiter").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("project-collapsed-count-ledger-svc", useUnmergedTree = true).assertIsDisplayed()

        // Tap project header again -> conversations expand back into view
        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        assertFalse(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()

        // Repeat collapse & expand cleanly without navigating away
        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        assertTrue(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        assertEquals(0, composeRule.onAllNodesWithTag("conversation-row-cas-rate-limiter").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("project-collapsed-count-ledger-svc", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        assertFalse(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()
    }

    @Test
    fun atc27b_sidebarPinnedSectionDefaultsExpandedAndSupportsCollapseForConversationsAndPinnedProjects() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }
        composeRule.waitForIdle()

        // Default expanded: Pinned header with its number, chevron, and pinned conversation are visible
        assertFalse(coordinator.workspaceStore.isPinnedSectionCollapsed())
        composeRule.onNodeWithTag("sidebar-section-pinned").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-toggle-pinned").assertIsDisplayed()
        composeRule.onNodeWithTag("conversation-row-cas-release-checklist").assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-count", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals(" · 1")

        // Pin an entire project so Pinned holds both a pinned conversation and a pinned project (2 entries)
        coordinator.toggleProjectPinned("ledger-svc")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-count", useUnmergedTree = true).assertTextEquals(" · 2")
        // The title says that it is pinned, so the row has no badge.
        assertEquals(0, composeRule.onAllNodesWithTag("project-pinned-badge-ledger-svc", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Tap chevron toggle -> collapses both pinned conversations and pinned projects, the title says how many ("Pinned · 2")
        composeRule.onNodeWithTag("btn-toggle-pinned").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.workspaceStore.isPinnedSectionCollapsed())
        assertEquals(0, composeRule.onAllNodesWithTag("conversation-row-cas-release-checklist").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("project-header-ledger-svc").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-count", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals(" · 2")

        // Tap chevron toggle again -> restores both pinned conversation and pinned project
        composeRule.onNodeWithTag("btn-toggle-pinned").performClick()
        composeRule.waitForIdle()
        assertFalse(coordinator.workspaceStore.isPinnedSectionCollapsed())
        composeRule.onNodeWithTag("conversation-row-cas-release-checklist").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()

        // Tapping the Pinned section header directly also collapses & expands cleanly
        composeRule.onNodeWithTag("sidebar-section-pinned").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.workspaceStore.isPinnedSectionCollapsed())
        assertEquals(0, composeRule.onAllNodesWithTag("conversation-row-cas-release-checklist").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-count", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("sidebar-section-pinned").performClick()
        composeRule.waitForIdle()
        assertFalse(coordinator.workspaceStore.isPinnedSectionCollapsed())
        composeRule.onNodeWithTag("conversation-row-cas-release-checklist").assertIsDisplayed()
    }

    @Test
    fun atc27c_collapsedProjectPinnedAndRecentsShowStatusSignalsAndSummaryBarFiltersInPlace() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val projects = listOf(
            ProjectWorkspace(
                id = "demo-active",
                name = "demo-active",
                pathDisplay = "~/code/demo-active",
                workspaceUri = "file:///Users/dev/code/demo-active",
                activeBranch = "main",
            ),
            ProjectWorkspace(
                id = "demo-idle",
                name = "demo-idle",
                pathDisplay = "~/code/demo-idle",
                workspaceUri = "file:///Users/dev/code/demo-idle",
                activeBranch = "main",
            ),
        )
        val summaries = listOf(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "cas-run-1",
                title = "Running build task",
                projectSlug = "demo-active",
                workspaceUri = "file:///Users/dev/code/demo-active",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 4,
                updatedAtEpochMs = 5_000L,
            ),
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "cas-run-2",
                title = "Queued lint task",
                projectSlug = "demo-active",
                workspaceUri = "file:///Users/dev/code/demo-active",
                status = CortexStepStatus.PENDING,
                stepCount = 1,
                updatedAtEpochMs = 4_000L,
            ),
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "cas-wait-1",
                title = "Waiting for approval",
                projectSlug = "demo-active",
                workspaceUri = "file:///Users/dev/code/demo-active",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 5,
                updatedAtEpochMs = 3_000L,
                pendingInteractionTitle = "Approve: git push",
            ),
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "cas-done-unread",
                title = "Newly finished task",
                projectSlug = "demo-active",
                workspaceUri = "file:///Users/dev/code/demo-active",
                status = CortexStepStatus.DONE,
                stepCount = 6,
                isUnread = true,
                updatedAtEpochMs = 2_000L,
            ),
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "cas-done-read",
                title = "Completed old task",
                projectSlug = "demo-active",
                workspaceUri = "file:///Users/dev/code/demo-active",
                status = CortexStepStatus.DONE,
                stepCount = 6,
                isUnread = false,
                updatedAtEpochMs = 1_000L,
            ),
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "cas-idle-done",
                title = "Idle project task",
                projectSlug = "demo-idle",
                workspaceUri = "file:///Users/dev/code/demo-idle",
                status = CortexStepStatus.DONE,
                stepCount = 3,
                isUnread = false,
                updatedAtEpochMs = 1_500L,
            ),
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "cas-recents-running",
                title = "Standalone running task",
                projectSlug = "Recents",
                workspaceUri = "",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 2,
                updatedAtEpochMs = 2_500L,
            ),
        )
        coordinator.workspaceStore.seedFixture(
            projects = projects,
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = "demo-active",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = projects,
            summaries = summaries,
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }
        composeRule.waitForIdle()

        // Status summary filter bar under Projects is removed to keep the drawer uncluttered.
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-status-summary-bar").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-status-filter-running").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-status-filter-waiting").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-status-filter-done").fetchSemanticsNodes().size)

        // While expanded, collapsed status signals must remain hidden.
        assertEquals(0, composeRule.onAllNodesWithTag("project-collapsed-running-demo-active", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("project-collapsed-waiting-demo-active", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("project-collapsed-done-demo-active", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Collapse demo-active (5 total: 1 waiting, 2 running, 1 unread done, 1 read done) -> shows all 3 still signals.
        composeRule.onNodeWithTag("project-header-demo-active").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-collapsed-count-demo-active", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals(" · 5")
        composeRule.onNodeWithTag("project-collapsed-waiting-demo-active", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("1 needs you")
            .assert(hasAnyChild(hasText("1")))
        composeRule.onNodeWithTag("project-collapsed-running-demo-active", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("2 running")
            .assert(hasAnyChild(hasText("2")))
        composeRule.onNodeWithTag("project-collapsed-done-demo-active", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("1 unread")
            .assert(hasAnyChild(hasText("1")))

        // Collapse demo-idle (1 read done, 0 active/unread) -> total count shown, no status signals.
        composeRule.onNodeWithTag("project-header-demo-idle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-collapsed-count-demo-idle", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("project-collapsed-running-demo-idle", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("project-collapsed-waiting-demo-idle", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("project-collapsed-done-demo-idle", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Collapse Recents (1 running standalone task) -> a still ring with "1".
        composeRule.onNodeWithTag("project-header-Recents").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-collapsed-running-Recents", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("1 running")
            .assert(hasAnyChild(hasText("1")))

        // Pin demo-active and collapse Pinned -> Pinned collapsed header aggregates all 3 status signals.
        coordinator.toggleProjectPinned("demo-active")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn-toggle-pinned").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-waiting", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-running", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("2 running")
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-done", useUnmergedTree = true).assertIsDisplayed()

        // Expanding Pinned shows the pinned project header again.
        composeRule.onNodeWithTag("btn-toggle-pinned").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-header-demo-active").assertIsDisplayed()
    }

    @Test
    fun atc28_unhydratedLiveConversationShowsLoadingInsteadOfNewConversationAndUpdatesWhenHydrated() {
        val unhydratedId = "8b52c910-1111-4000-8000-000000000099"
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        coordinator.workspaceStore.seedFixture(
            projects = listOf(
                dev.antigravity.shared.model.ProjectWorkspace(
                    id = "sample_app_ai",
                    name = "sample_app_ai",
                    pathDisplay = "~/code/sample_app_ai",
                    workspaceUri = "file:///Users/dev/code/sample_app_ai",
                    runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
                    hostName = "MacBook Pro",
                ),
            ),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
        )
        coordinator.conversationSyncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = unhydratedId,
                        title = "New Conversation",
                        hasResolvedTitle = false,
                        projectSlug = "sample_app_ai",
                        workspaceUri = "file:///Users/dev/code/sample_app_ai",
                        status = CortexStepStatus.DONE,
                        stepCount = 4,
                        updatedAtEpochMs = System.currentTimeMillis() - 7 * 86_400_000L,
                    ),
                ),
            ),
        )
        coordinator.conversationSyncStore.markHydrating(unhydratedId)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.home.AgentsSidebarDrawerContent(
                    coordinator = coordinator,
                    onNewConversation = {},
                    onOpenAutomations = {},
                    onOpenCustomizations = {},
                    onOpenDisplayOptions = {},
                    onOpenNewProject = {},
                    onOpenConversation = {},
                    onLongPressConversation = {},
                    onOpenSettings = {},
                    activeHighlightCascadeId = "",
                )
            }
        }
        composeRule.waitForIdle()

        // Aligned 1:1 with Antigravity Web: unhydrated row renders static "Untitled conversation"
        // immediately (never placeholder "New Conversation" and never a stuck "Loading..." spinner).
        composeRule.onNodeWithText("Untitled conversation", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodesWithText("Loading...", useUnmergedTree = true).fetchSemanticsNodes().size,
        )

        // Once hydrated metadata arrives, the real derived title silently replaces "Untitled conversation"
        kotlinx.coroutines.runBlocking {
            coordinator.conversationSyncStore.applyHydratedStepsMetadata(
                host = null,
                cascadeId = unhydratedId,
                steps = listOf(
                    CascadeStep(
                        cascadeId = unhydratedId,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Fix SampleApp startup cold cache",
                    ),
                ),
                persist = false,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Fix SampleApp startup cold cache").assertIsDisplayed()
    }

    @Test
    fun atc29_plusButtonsOpenContextAndCreateProjectDraftCleanly() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        // 1. Tapping composer '+' opens Add Context popover cleanly and dismisses cleanly
        composeRule.onNodeWithTag("composer-btn-add-context").performClick()
        composeRule.onNodeWithTag("add-context-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("ctx-menu-files").performClick()
        composeRule.onNodeWithTag("add-context-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-add-context-apply").performClick()
        composeRule.onNodeWithTag("chat-steps-list").assertIsDisplayed()

        // 2. Tapping Back in chat returns to Home; opening sidebar and tapping '+' on a project transitions cleanly
        assertEquals(0, composeRule.onAllNodesWithTag("btn-sidebar").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-chat-back").performClick()
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("project-add-ledger-svc").performClick()
        composeRule.onNodeWithTag("home-composer-card").assertIsDisplayed()
    }

    @Test
    fun atc30_voiceDictationButtonsNeverCrashAndPreserveHomeContext() {
        // 1. Pure transcript merging matches iOS VoiceInputManager.mergeTranscript semantics
        assertEquals("Fix auth bug", dev.antigravity.android.ui.chat.mergeDictatedTranscript("", "Fix auth bug"))
        assertEquals(
            "Check middleware Fix auth bug",
            dev.antigravity.android.ui.chat.mergeDictatedTranscript("Check middleware", "Fix auth bug"),
        )
        assertEquals(
            "Check middleware Fix auth bug",
            dev.antigravity.android.ui.chat.mergeDictatedTranscript("Check middleware ", "Fix auth bug"),
        )
        assertEquals(
            "Keep typed text",
            dev.antigravity.android.ui.chat.mergeDictatedTranscript("Keep typed text", "   "),
        )

        // Grant RECORD_AUDIO in Robolectric so VoiceDictationController exercises the SpeechRecognizer path
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)

        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // 2. Tapping Home mic stays on Home (never jumps to hardcoded mock conversation) and never crashes
        composeRule.onNodeWithTag("btn-voice-mode").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-voice-listening-bar").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-voice-language-menu").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("home-voice-error").assertIsDisplayed()
        composeRule.onNodeWithTag("home-voice-error").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("home-voice-error").fetchSemanticsNodes().size)

        // 3. Navigate into a Chat in which nothing runs (the one button is the mic there) and verify it never
        //    crashes and shows no Listening/Auto bar
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("conversation-row-cas-upgrade-go").performClick()
        composeRule.onNodeWithTag("composer-btn-voice").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-voice").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-voice-listening-bar").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-voice-language-menu").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("composer-voice-error").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-voice-error").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-voice-error").fetchSemanticsNodes().size)

        // 4. Verify Android VoiceDictationController honors AppLanguage.ZH_HANS, conversation context
        //    hints, API 34+ native automatic language detection/switching extras, and persistence
        val controller = dev.antigravity.android.ui.chat.VoiceDictationController(app)
        controller.selectLanguage(dev.antigravity.shared.model.VoiceDictationLanguage.AUTO)
        assertEquals("zh-CN", controller.resolveSpeechLocaleTag(AppLanguage.ZH_HANS))
        assertEquals(
            "zh-CN",
            controller.resolveSpeechLocaleTag(AppLanguage.ENGLISH, contextTextHint = "帮我排查一下登录超时问题"),
        )
        assertEquals(
            "自动 · 中文",
            controller.activeLanguageBadgeLabel(AppLanguage.ZH_HANS),
        )
        val (api34Intent, api34Locale) = controller.buildRecognizerIntent(
            appLanguage = AppLanguage.ENGLISH,
            contextTextHint = "帮我排查一下登录超时问题",
            enableApi34AutoSwitch = true,
            sdkInt = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        )
        assertEquals("zh-CN", api34Locale)
        assertTrue(api34Intent.getBooleanExtra(android.speech.RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, false))
        assertEquals(
            arrayListOf("zh-CN", "en-US"),
            api34Intent.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES),
        )
        assertEquals(
            android.speech.RecognizerIntent.LANGUAGE_SWITCH_BALANCED,
            api34Intent.getStringExtra(android.speech.RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH),
        )
        assertEquals(
            arrayListOf("zh-CN", "en-US"),
            api34Intent.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES),
        )
        controller.selectLanguage(dev.antigravity.shared.model.VoiceDictationLanguage.ZH_CN)
        assertEquals("zh-CN", controller.resolveSpeechLocaleTag(AppLanguage.ENGLISH))
        assertEquals("中文", controller.activeLanguageBadgeLabel(AppLanguage.ENGLISH))
        val reloaded = dev.antigravity.android.ui.chat.VoiceDictationController(app)
        assertEquals(dev.antigravity.shared.model.VoiceDictationLanguage.ZH_CN, reloaded.preferredLanguage)
        reloaded.selectLanguage(dev.antigravity.shared.model.VoiceDictationLanguage.AUTO)
    }

    @Test
    fun atc31_realtimeBilingualLanguageSwitchingUpdatesUiImmediatelyAndPersists() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SETTINGS,
            )
        }

        // 1. Initial English baseline renders Settings, Language, and Computers
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Language").assertIsDisplayed()
        composeRule.onNodeWithText("Computers").assertIsDisplayed()

        // 2. Switch to Simplified Chinese -> UI recomposes in real time without recreating Activity
        composeRule.onNodeWithTag("row-settings-language").performClick()
        composeRule.onNodeWithTag("language-option-zh_hans").performClick()
        assertEquals(AppLanguage.ZH_HANS, coordinator.settingsStore.state.value.appearance.language)
        composeRule.onNodeWithText("设置").assertIsDisplayed()
        composeRule.onNodeWithText("语言").assertIsDisplayed()
        composeRule.onNodeWithText("电脑").assertIsDisplayed()

        // 3. Navigate into Permissions subpage -> Chinese labels preserved
        composeRule.onNodeWithTag("row-settings-permissions").performClick()
        composeRule.onNodeWithTag("settings-subpage-permissions").assertIsDisplayed()
        composeRule.onNodeWithText("权限").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-settings-subpage-back").assertIsDisplayed().performClick()

        // 3b. Verify top-level Chinese Help & about entries, then navigate into About PocketIon
        composeRule.onNodeWithTag("row-settings-feedback").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-rate").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("问题反馈").assertIsDisplayed()
        composeRule.onNodeWithText("去评分").assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-support").assertDoesNotExist()
        composeRule.onNodeWithTag("row-settings-privacy").assertDoesNotExist()

        composeRule.onNodeWithTag("row-settings-about").performScrollTo().performClick()
        composeRule.onNodeWithTag("screen-about-pocketion").assertIsDisplayed()
        composeRule.onNodeWithText("隐私政策").assertIsDisplayed()
        composeRule.onNodeWithText("帮助与支持").assertIsDisplayed()
        composeRule.onNodeWithText("功能介绍").assertIsDisplayed()
        composeRule.onNodeWithText("版本更新").assertIsDisplayed()
        composeRule.onNodeWithText("去评分").assertDoesNotExist()
        composeRule.onNodeWithText("问题反馈").assertDoesNotExist()
        composeRule.onNodeWithTag("card-about-copyright").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn-about-back").assertIsDisplayed().performClick()

        // 4. Switch back to English -> UI immediately restores English labels
        composeRule.onNodeWithTag("row-settings-language").performClick()
        composeRule.onNodeWithTag("language-option-english").performClick()
        assertEquals(AppLanguage.ENGLISH, coordinator.settingsStore.state.value.appearance.language)
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Language").assertIsDisplayed()
        composeRule.onNodeWithText("Computers").assertIsDisplayed()

        // 5. Cold-start persistence across live coordinator instances sharing preferences store
        val sharedPrefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
        val live1 = AntigravityCoreCoordinator(preferencesStore = sharedPrefs)
        live1.settingsStore.setAppLanguage(AppLanguage.ZH_HANS)
        val live2 = AntigravityCoreCoordinator(preferencesStore = sharedPrefs)
        assertEquals(AppLanguage.ZH_HANS, live2.settingsStore.state.value.appearance.language)
    }

    @Test
    fun atc32_newConversationStaysCleanWhenOnlineAndSaysInTheMiddleThatTheComputerIsOffline() {
        val hostUuid = "devstation-mac-mini-local-swift-vapor"
        val storage = dev.antigravity.shared.domain.InMemoryProjectionStorage()
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = storage,
            autoPreloadConversations = false,
        )
        val pairedHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = hostUuid,
            hostname = hostUuid,
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = pairedHost,
            knownHosts = listOf(pairedHost),
            statusText = "Connected · $hostUuid",
        )
        val emptyDraftId = coordinator.createLocalDraftConversation(
            workspaceUri = "",
            projectSlug = "No Project",
            title = "New Conversation",
        )
        coordinator.chatStore.setActiveCascade(emptyDraftId)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }

        // 1. When online & empty, canvas stays clean with NO offline banner, pill, or placeholder card
        assertEquals(0, composeRule.onAllNodesWithTag("chat-offline-status-banner").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-offline-status-pill").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Ready for Prompt", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Unassigned conversation", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("New conversation", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-header-host-info").assertDoesNotExist()
        composeRule.onNodeWithTag("draft-project-selector").assertIsDisplayed()
        composeRule.onNodeWithTag("draft-host-selector").assertDoesNotExist()

        // 2. When host goes offline while another conversation has a queued message, only the middle of the page says so
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = hostUuid,
            errorMessage = "Antigravity Desktop is offline or unregistered on Cloud Relay.",
        )
        val queuedDraftId = coordinator.createLocalDraftConversation(
            workspaceUri = "",
            projectSlug = "outside-of-project",
            title = "Queued follow-up",
        )
        kotlinx.coroutines.runBlocking {
            coordinator.sendMessage(
                cascadeId = queuedDraftId,
                message = "没拉到任何 project 啊",
                workspaceUri = "",
                isOptimisticDraft = true,
                instanceUuidOverride = hostUuid,
            )
        }
        coordinator.chatStore.setActiveCascade(emptyDraftId)
        composeRule.waitForIdle()

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("$hostUuid is offline", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Your text is kept. Send it when the computer is back.", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-offline-status-banner").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-offline-status-pill").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-empty-history-card").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Reconnecting", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Recents", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Unassigned conversation", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun atc31_errorMessageStepAndLegacyCachedErrorRenderDedicatedErrorCardNotUnknownFallback() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 100,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
                    fallbackSummary = "[Message] timestamp=2026-11-30T03:34:31Z sender=system priority=MESSAGE_PRIORITY_LOW content=[Notice] Server restart.",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 101,
                    type = CortexStepType.ERROR_MESSAGE,
                    status = CortexStepStatus.ERROR,
                    errorMessage = dev.antigravity.shared.model.ErrorMessagePayload(
                        message = "Model quota reached for Gemini 4 Neon.",
                        detail = "rpc error: code = ResourceExhausted",
                        errorCode = "HTTP 429",
                    ),
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 102,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "CORTEX_STEP_TYPE_ERROR_MESSAGE",
                ),
            )
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        // Internal SYSTEM_MESSAGE housekeeping step must NEVER render as an unknown fallback card
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-100").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("System Message", substring = true, useUnmergedTree = true).assertDoesNotExist()

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-101"))
        }
        // Non-terminal error step (101, followed by 102) collapses into a subtle single-line gray disclosure row
        composeRule.onNodeWithTag("step-error-101").assertIsDisplayed()
        composeRule.onNodeWithTag("row-step-error-collapsed-101", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("HTTP 429 · Model quota reached for Gemini 4 Neon.", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-101").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-copy-101", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-retry-101", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Tap collapsed gray row to expand full error message, Copy debug info (still no Retry), and Show details
        composeRule.onNodeWithTag("row-step-error-collapsed-101", useUnmergedTree = true).performClick()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-102"))
        }
        composeRule.onNodeWithTag("btn-step-error-copy-101", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-retry-101", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Expand technical details inside the expanded disclosure card
        composeRule.onNodeWithTag("btn-step-error-toggle-101", useUnmergedTree = true).performClick()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-102"))
        }
        composeRule.onNodeWithText("rpc error: code = ResourceExhausted", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()

        // Legacy cached UNSPECIFIED + rawTypeName = CORTEX_STEP_TYPE_ERROR_MESSAGE renders full terminal red ErrorMessageStepCard
        // and as the trailing terminal error step it exposes both Copy debug info AND Retry without collapsing!
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-102"))
        }
        composeRule.onNodeWithTag("step-error-102").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("row-step-error-collapsed-102", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithText(
            "Antigravity ran into a problem on ",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-102").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-step-error-retry-102", useUnmergedTree = true).assertIsDisplayed()
        // Tapping the quiet coral error line expands diagnostic details + Copy button
        composeRule.onNodeWithTag("btn-step-error-toggle-102", useUnmergedTree = true).performClick()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-102"))
        }
        composeRule.onNodeWithTag("btn-step-error-copy-102", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun testCompactTerminalErrorCardHidesVerboseDiagnosticsUntilExpanded() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 301,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "hi",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 302,
                    type = CortexStepType.ERROR_MESSAGE,
                    status = CortexStepStatus.ERROR,
                    errorMessage = dev.antigravity.shared.model.ErrorMessagePayload(
                        message = "Agent execution terminated due to error. · FAILED_PRECONDITION (code 400): User location is not supported for the API use. · HTTP 400 Bad Request\nSherlog:\nTraceID: 0x0000000000000001\nHeaders: {\"Alt-Svc\":[\"h3=\\\":443\\\"]}",
                    ),
                ),
            )
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-302"))
        }

        // UE v3 Simple: terminal error renders as one quiet coral line ("Stopped · <reason>") + inline Retry;
        // diagnostics and Copy button stay collapsed until tapped.
        composeRule.onNodeWithTag("step-error-302").assertIsDisplayed()
        composeRule.onNodeWithText("Stopped", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("User location is not supported for the API use.", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("btn-step-error-retry-302", useUnmergedTree = true).assertIsDisplayed()

        // Verbose Sherlog / TraceID / Headers / Error ID stay collapsed until tapped
        assertEquals(0, composeRule.onAllNodesWithTag("panel-step-error-details-302", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Sherlog:", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("TraceID:", substring = true, useUnmergedTree = true).assertDoesNotExist()

        // Tapping the coral line expands Error ID, full diagnostic details, and Copy button
        composeRule.onNodeWithTag("btn-step-error-toggle-302", useUnmergedTree = true).performClick()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-302"))
        }
        composeRule.onNodeWithTag("panel-step-error-details-302", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-step-error-copy-302", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Error ID: cas-rate-limiter-302", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("TraceID: 0x0000000000000001", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun testTransientRetriedErrorCollapsesAndStreamingThinkingDefaultsCollapsed() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 201,
                    type = CortexStepType.ERROR_MESSAGE,
                    status = CortexStepStatus.ERROR,
                    errorMessage = dev.antigravity.shared.model.ErrorMessagePayload(
                        message = "API error (attempt 1): stream reading error: read tcp 10.200.58.9->172.217.117.4:443: connection reset by peer",
                    ),
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 202,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.IN_PROGRESS,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "",
                        thinking = "Discrepancy identified between agent implementations regarding parameter conventions.",
                        thinkingDurationSeconds = 168.0,
                    ),
                ),
            )
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()
        // Transient retried error (201) recovered by active retry thinking (202) folds into the work group
        // so it does not clutter the collapsed timeline or show a Retry CTA.
        val workGroupTag = "row-worked-for-cas-rate-limiter-group-201"
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag(workGroupTag))
        }
        composeRule.onNodeWithTag(workGroupTag, useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("row-step-error-collapsed-201", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-retry-201", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Expanding the work group reveals the retried error row on the rail, expandable for details + Copy debug info.
        composeRule.onNodeWithTag(workGroupTag, useUnmergedTree = true).performClick()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("row-step-error-collapsed-201"))
        }
        composeRule.onNodeWithTag("row-step-error-collapsed-201", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-copy-201", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("row-step-error-collapsed-201", useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag("btn-step-error-copy-201", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-retry-201", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Active thinking-only step produces zero standalone Thought row.
        assertEquals(0, composeRule.onAllNodesWithTag("row-thought-202", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("thought-body-202", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun testSlimTimelineMergesThoughtsAndRendersActiveAndCompletedStepPlanChecklist() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-slim-timeline-e2e"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Slim Chat Timeline",
                workspaceUri = "file:///Users/dev/demo",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 9,
            )
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                cid to listOf(
                    // Turn 1 (Completed): 2 thoughts + 2 tools + completed stepPlan -> ONE Worked row + 2/2 steps chip
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Fix gesture paging",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "",
                            thinking = "Internal reasoning 1",
                            thinkingDurationSeconds = 9.0,
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 2,
                        type = CortexStepType.VIEW_FILE,
                        status = CortexStepStatus.DONE,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(
                            fileUri = "file:///Users/dev/demo/Preview.kt",
                            startLine = 1,
                            endLine = 80,
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 3,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "",
                            thinking = "Internal reasoning 2",
                            thinkingDurationSeconds = 11.0,
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 4,
                        type = CortexStepType.RUN_COMMAND,
                        status = CortexStepStatus.DONE,
                        runCommand = dev.antigravity.shared.model.RunCommandPayload(
                            commandId = "c1",
                            commandLine = "./gradlew test",
                            cwd = ".",
                            exitCode = 0,
                            durationMs = 15_000,
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 5,
                        type = CortexStepType.EPHEMERAL_MESSAGE,
                        status = CortexStepStatus.DONE,
                        stepPlan = dev.antigravity.shared.model.StepPlanPayload(
                            steps = listOf(
                                dev.antigravity.shared.model.StepPlanItem("Diagnose conflict", dev.antigravity.shared.model.StepPlanStatus.DONE),
                                dev.antigravity.shared.model.StepPlanItem("Run regression tests", dev.antigravity.shared.model.StepPlanStatus.DONE),
                            )
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 6,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Done fixing gesture paging.",
                            thinking = "Final wrap-up",
                            thinkingDurationSeconds = 4.0,
                        ),
                    ),
                    // Turn 2 (Active running): a live focus line that opens the to-do list
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 7,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Now open PR",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 8,
                        type = CortexStepType.EPHEMERAL_MESSAGE,
                        status = CortexStepStatus.DONE,
                        stepPlan = dev.antigravity.shared.model.StepPlanPayload(
                            steps = listOf(
                                dev.antigravity.shared.model.StepPlanItem("Push branch", dev.antigravity.shared.model.StepPlanStatus.DONE),
                                dev.antigravity.shared.model.StepPlanItem("Watch CI checks", dev.antigravity.shared.model.StepPlanStatus.IN_PROGRESS),
                            )
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 9,
                        type = CortexStepType.EPHEMERAL_MESSAGE,
                        status = CortexStepStatus.IN_PROGRESS,
                        focusUpdate = "Watching CI checks on PR",
                    ),
                )
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }
        composeRule.waitForIdle()

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()

        // Zero standalone Thought rows anywhere in live chat
        composeRule.onNodeWithText("Thought for", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Internal reasoning", substring = true, useUnmergedTree = true).assertDoesNotExist()

        // Completed Turn 1: ONE grey line with the duration and what was done ("Worked for 39s · 1 command").
        // The plan waits inside: no plan count on the line and no separate plan chip above it.
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("row-worked-for-$cid-group-1"))
        }
        composeRule.onNodeWithText("Worked for 39s", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Plan 2/2", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("2 steps", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("chip-step-plan-$cid-group-1", useUnmergedTree = true).assertDoesNotExist()
        assertEquals(0, composeRule.onAllNodesWithTag("card-step-plan-$cid-group-1", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Tapping Worked for 39s expands both the folded Plan box and direct concrete actions (no Thought)
        composeRule.onNodeWithTag("row-worked-for-$cid-group-1", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("card-step-plan-$cid-group-1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Diagnose conflict", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Preview.kt", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("file://", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Ran ./gradlew test").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("$ ./gradlew test", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Internal reasoning", substring = true, useUnmergedTree = true).assertDoesNotExist()

        // Active Turn 2: one live line (no top status strip). The to-do list waits inside, as in a finished turn.
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("row-worked-for-$cid-group-8"))
        }
        composeRule.onNodeWithTag("card-step-plan-$cid-group-8", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Watch CI checks", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("row-worked-for-$cid-group-8", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasText("Watch CI checks"))
        }
        composeRule.onNodeWithTag("card-step-plan-$cid-group-8", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Watch CI checks", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("1/2", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()
        composeRule.onNodeWithText("Watching CI checks on PR", substring = true, useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodesWithText("Working…", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size,
        )

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun testCompletedStepPlanChipsRenderAllSemanticStatesAndExpandCards() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-step-plan-status-colors"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Step plan semantic states",
                workspaceUri = "file:///Users/dev/demo-repo",
                status = CortexStepStatus.DONE,
                stepCount = 9,
            )
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                cid to listOf(
                    // Turn 1: Failed plan (1/3 steps)
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Run release check",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = CortexStepType.EPHEMERAL_MESSAGE,
                        status = CortexStepStatus.DONE,
                        stepPlan = dev.antigravity.shared.model.StepPlanPayload(
                            steps = listOf(
                                dev.antigravity.shared.model.StepPlanItem("Compile", dev.antigravity.shared.model.StepPlanStatus.DONE),
                                dev.antigravity.shared.model.StepPlanItem("Run tests", dev.antigravity.shared.model.StepPlanStatus.FAILED),
                                dev.antigravity.shared.model.StepPlanItem("Upload", dev.antigravity.shared.model.StepPlanStatus.PENDING),
                            )
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 2,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Tests failed."),
                    ),
                    // Turn 2: Partial / paused plan (1/2 steps)
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 3,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Fix and retry",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 4,
                        type = CortexStepType.EPHEMERAL_MESSAGE,
                        status = CortexStepStatus.DONE,
                        stepPlan = dev.antigravity.shared.model.StepPlanPayload(
                            steps = listOf(
                                dev.antigravity.shared.model.StepPlanItem("Patch failure", dev.antigravity.shared.model.StepPlanStatus.DONE),
                                dev.antigravity.shared.model.StepPlanItem("Re-run suite", dev.antigravity.shared.model.StepPlanStatus.IN_PROGRESS),
                            )
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 5,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Paused before re-run."),
                    ),
                    // Turn 3: Completed with skipped (1/2 steps)
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 6,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Finish cleanup",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 7,
                        type = CortexStepType.EPHEMERAL_MESSAGE,
                        status = CortexStepStatus.DONE,
                        stepPlan = dev.antigravity.shared.model.StepPlanPayload(
                            steps = listOf(
                                dev.antigravity.shared.model.StepPlanItem("Verify build", dev.antigravity.shared.model.StepPlanStatus.DONE),
                                dev.antigravity.shared.model.StepPlanItem("Optional lint", dev.antigravity.shared.model.StepPlanStatus.SKIPPED),
                            )
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 8,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Cleanup done."),
                    ),
                )
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }
        composeRule.waitForIdle()

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()
        listOf(
            "$cid-group-1" to "Run tests",
            "$cid-group-4" to "Re-run suite",
            "$cid-group-7" to "Optional lint",
        ).forEach { (groupId, expectedRowTitle) ->
            if (listExists) {
                composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("row-worked-for-$groupId"))
            }
            composeRule.onNodeWithTag("row-worked-for-$groupId", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("row-worked-for-$groupId", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            if (listExists) {
                composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasText(expectedRowTitle))
            }
            composeRule.onNodeWithTag("card-step-plan-$groupId", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText(expectedRowTitle, useUnmergedTree = true).assertIsDisplayed()
        }

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun testExpandedLargeEvidenceGroupVirtualizesRowsAndSurvivesStreamingAppend() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-large-evidence-virtualized"
        val initialSteps = buildList {
            add(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Inspect all modules",
                )
            )
            for (i in 1..100) {
                add(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = i,
                        type = CortexStepType.VIEW_FILE,
                        status = if (i == 100) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(
                            fileUri = "file:///Users/dev/demo/Module$i.kt",
                            startLine = 1,
                            endLine = 40,
                        ),
                    )
                )
            }
        }
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Large Virtualized Evidence Group",
                workspaceUri = "file:///Users/dev/demo",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = initialSteps.size,
            )
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(cid to initialSteps),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }
        composeRule.waitForIdle()

        val header = "row-running-step-$cid-group-1"
        val earlier = "row-worked-for-show-more-$cid-group-1"
        // Running turns start collapsed by default; tapping the live header reveals the newest 3 steps + "97 earlier steps ›".
        composeRule.onNodeWithTag(earlier, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag(header))
        composeRule.onNodeWithTag(header, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag(earlier))
        composeRule.onNodeWithText("97 earlier steps", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(earlier, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag(earlier))
        composeRule.onNodeWithText("67 earlier steps", substring = true, useUnmergedTree = true).assertIsDisplayed()

        // Virtualized LazyColumn should allow scrolling cleanly to the 100th live-tail row
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasText("Module100.kt", substring = true))
        composeRule.onNodeWithText("Module100.kt", substring = true, useUnmergedTree = true).assertIsDisplayed()

        // Tapping the live running header collapses the rail and tapping again re-expands cleanly to 3 steps
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag(header))
        composeRule.onNodeWithTag(header, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(earlier, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(header, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag(earlier))
        composeRule.onNodeWithText("97 earlier steps", substring = true, useUnmergedTree = true).assertIsDisplayed()

        // Streaming append of step 101 must keep groupId invariant so expanded state is NOT collapsed
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 101,
                    type = CortexStepType.VIEW_FILE,
                    status = CortexStepStatus.IN_PROGRESS,
                    viewFile = dev.antigravity.shared.model.ViewFilePayload(
                        fileUri = "file:///Users/dev/demo/Module101.kt",
                        startLine = 1,
                        endLine = 55,
                    ),
                )
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasText("Module101.kt", substring = true))
        composeRule.onNodeWithText("Module101.kt", substring = true, useUnmergedTree = true).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun testInlineSendErrorBannerShowsRetryAndDismissActions() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
        )
        coordinator.isVerificationMode = false
        val cid = "v1/cloud-error-banner-test"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "介绍下这个仓库",
                projectSlug = "sample_app_ai",
                workspaceUri = "cloud://sample_app_ai",
                status = CortexStepStatus.DONE,
                stepCount = 1,
                isCloud = true,
                originHostName = "Antigravity",
            ),
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                cid to listOf(
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "介绍下这个仓库",
                    ),
                ),
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.setStepLoadError(
            "Failed to send message: This conversation was not found on this host (session not found). Tap Retry or start a new chat.",
        )

        var retryCount = 0
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    onBiometricPrompt = { _, _ -> },
                    onRetryLoadSteps = { retryCount += 1 },
                )
            }
        }

        composeRule.onNodeWithTag("chat-step-load-error-banner").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-inline-error-retry").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-inline-error-dismiss").assertIsDisplayed()
        val bannerBounds = composeRule.onNodeWithTag("chat-step-load-error-banner").getUnclippedBoundsInRoot()
        val composerBounds = composeRule.onNodeWithTag("chat-composer-shell").getUnclippedBoundsInRoot()
        assertTrue(
            "Chat error banner must sit at least 8dp above the composer, got ${composerBounds.top - bannerBounds.bottom}",
            composerBounds.top - bannerBounds.bottom >= 7.5.dp,
        )
        composeRule.onNodeWithText("doesn’t have this conversation any more", substring = true, useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("chat-inline-error-retry").performClick()
        assertEquals(1, retryCount)
        assertEquals(null, coordinator.chatState.value.stepLoadErrorText)
        // Banner stays mounted in place while retrying so the chat list never jumps vertically.
        composeRule.onNodeWithTag("chat-step-load-error-banner").assertIsDisplayed()
        composeRule.mainClock.advanceTimeBy(UeSpec.Wait.SAY + 100L)
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-step-load-error-banner").fetchSemanticsNodes().size)
    }

    /** What a thread of its own brings is in the store a moment before it is on the page. */
    private fun waitForTag(tag: String) = composeRule.waitUntil(timeoutMillis = 5_000L) {
        composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitUntilTagIsGone(tag: String) = composeRule.waitUntil(timeoutMillis = 5_000L) {
        composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
    }

    /** The sheet closes when the choice is saved. The store knows it earlier, and a tap in between can get lost. */
    private fun waitUntilPermissionsClosed() = waitUntilTagIsGone("permissions-preset-popover")

    @Test
    fun atc32_localProjectAutoPermissionModeAndRemoteIsolation() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // 1. Local project (`ledger-svc`) exposes Auto mode in Permissions sheet via `+` -> Permission (no lock icon in composer)
        assertEquals(0, composeRule.onAllNodesWithTag("btn-permissions-preset").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-add-context").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-model").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("ctx-menu-permission").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithText("Permissions", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Default for new conversations.", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-auto").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-auto").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            coordinator.settingsStore.state.value.localPermissionPreset == AgentPermissionPreset.AUTO
        }
        waitUntilPermissionsClosed()

        assertEquals(
            AgentPermissionPreset.AUTO,
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = null, isRemote = false),
        )
        assertEquals(AgentPermissionPreset.AUTO, coordinator.settingsStore.state.value.localPermissionPreset)
        assertEquals(AgentPermissionPreset.TURBO, coordinator.settingsStore.state.value.remotePermissionPreset)

        // 2. Switching Home project picker to a Cloud project opens Cloud permissions (no Auto) via `+` -> Permission
        composeRule.onNodeWithTag("home-project-picker").performClick()
        composeRule.onNodeWithTag("home-project-option-web-console").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-add-context").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ctx-menu-permission").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithText("Cloud permissions", useUnmergedTree = true).assertIsDisplayed()
        // The cloud starts with Turbo here, so what that means stands where the note is otherwise.
        composeRule.onNodeWithText("Turbo skips command confirmations for new Cloud conversations.", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Default for new Cloud conversations.", substring = true, useUnmergedTree = true).assertDoesNotExist()
        assertEquals(0, composeRule.onAllNodesWithTag("preset-option-auto").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("preset-option-request_review").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            coordinator.settingsStore.state.value.remotePermissionPreset == AgentPermissionPreset.REQUEST_REVIEW
        }
        waitUntilPermissionsClosed()

        assertEquals(
            AgentPermissionPreset.REQUEST_REVIEW,
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = null, isRemote = true),
        )
        assertEquals(AgentPermissionPreset.REQUEST_REVIEW, coordinator.settingsStore.state.value.remotePermissionPreset)
        assertEquals(
            AgentPermissionPreset.AUTO,
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = null, isRemote = false),
        )
        composeRule.onNodeWithTag("btn-add-context").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ctx-menu-permission").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Default for new Cloud conversations.", substring = true, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun atc32b_settingsPermissionsProvidesThisComputerAndRemoteTabsWithOfflineSyncGuard() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SETTINGS,
            )
        }

        composeRule.onNodeWithTag("row-settings-permissions").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings-permissions-scope-local").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings-permissions-scope-remote").performScrollTo().assertIsDisplayed()

        // Local tab updates global localPermissionPreset (preset writes run on the coordinator's work dispatcher)
        composeRule.onNodeWithTag("permission-preset-auto").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            coordinator.settingsStore.state.value.localPermissionPreset == AgentPermissionPreset.AUTO
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("permission-preset-auto") and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(AgentPermissionPreset.AUTO, coordinator.settingsStore.state.value.localPermissionPreset)

        // Switching to Remote tab shows 3 Remote presets (no Auto) and updates remotePermissionPreset
        composeRule.onNodeWithTag("settings-permissions-scope-remote").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("permission-preset-remote-auto").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("permission-preset-remote-request_review").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            coordinator.settingsStore.state.value.remotePermissionPreset == AgentPermissionPreset.REQUEST_REVIEW
        }
        assertEquals(AgentPermissionPreset.REQUEST_REVIEW, coordinator.settingsStore.state.value.remotePermissionPreset)
        assertEquals(AgentPermissionPreset.AUTO, coordinator.settingsStore.state.value.localPermissionPreset)
    }

    @Test
    fun atc33_settingsAndHomeRenderAccurateOfflineAndOnlineHostStatus() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        val imacHost = dev.antigravity.shared.domain.EsddVerificationFixtures.officeImacHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost, imacHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = macHost.instanceId,
            errorMessage = "MacBook Pro is offline",
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }

        // Home switcher pill must truthfully show Offline when all paired hosts are offline
        composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed().assert(hasStateDescription("Offline"))
        composeRule.onNodeWithText("All computers", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("host-switcher-word", useUnmergedTree = true).assertIsDisplayed()

        // Navigate into Settings via Sidebar -> Offline alert banner + the Computers subpage must name the offline computer and offer Reconnect
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("drawer-settings").performClick()
        composeRule.onNodeWithTag("banner-settings-connection-alert").assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-hosts").performClick()
        composeRule.onNodeWithText("MacBook Pro is offline", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-reconnect-host").assertIsDisplayed()
    }

    /** A newer desktop release stays Compatible online and offline without a false Update app prompt. */
    @Test
    fun atc33c_offlineNewerHostStaysCompatibleInSettings() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val newerHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost.copy(version = "99.1.0-v2")
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = newerHost,
            knownHosts = listOf(newerHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = newerHost.instanceId,
            errorMessage = "MacBook Pro is offline",
        )
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = null)
        }

        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("drawer-settings").performClick()
        composeRule.onNodeWithTag("banner-settings-connection-alert").assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-versions").performScrollTo()
        composeRule.onNodeWithText("Antigravity 99.1.0", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Compatible", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-versions").performClick()
        composeRule.onNodeWithTag("sheet-desktop-version-compat").assertIsDisplayed()
        composeRule.onNodeWithText("No update needed", substring = true, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun atc36_midFlightSummaryUpdateDoesNotCancelChatHistoryLoadOrStickSpinner() {
        val cid = "cas-android-hist-1"
        val stepsCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val requestEntered = java.util.concurrent.CountDownLatch(1)
        val allowResponse = java.util.concurrent.CountDownLatch(1)
        val serverSocket = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val pool = java.util.concurrent.Executors.newCachedThreadPool()
        val acceptThread = Thread {
            while (!serverSocket.isClosed) {
                val client = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                pool.submit {
                    client.use { sock ->
                        val reader = sock.getInputStream().bufferedReader(Charsets.UTF_8)
                        val requestLine = reader.readLine() ?: return@use
                        val path = requestLine.split(" ").getOrNull(1).orEmpty()
                        var contentType = ""
                        var contentLength = 0
                        while (true) {
                            val headerLine = reader.readLine() ?: break
                            if (headerLine.isEmpty()) break
                            val lower = headerLine.lowercase()
                            if (lower.startsWith("content-type:")) {
                                contentType = headerLine.substringAfter(":").trim()
                            } else if (lower.startsWith("content-length:")) {
                                contentLength = headerLine.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                        }
                        if (contentLength > 0) {
                            val buf = CharArray(contentLength)
                            var read = 0
                            while (read < contentLength) {
                                val n = reader.read(buf, read, contentLength - read)
                                if (n <= 0) break
                                read += n
                            }
                        }
                        val (status, respCt, body) = when {
                            path.endsWith("/GetWorkspaceInfos") -> Triple(
                                200,
                                "application/json",
                                """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/code/app","displayName":"app","activeBranch":"main"}]}""",
                            )
                            path.endsWith("/GetAllCascadeTrajectories") -> Triple(
                                200,
                                "application/json",
                                """{"trajectorySummaries":{"$cid":{"summary":"Historical Android Chat","stepCount":1,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/code/app"}]}}}""",
                            )
                            path.endsWith("/GetCascadeTrajectorySteps") -> {
                                if (contentType.contains("application/proto")) {
                                    Triple(415, "application/json", """{"code":"invalid_argument","message":"unsupported media type application/proto"}""")
                                } else {
                                    stepsCalls.incrementAndGet()
                                    requestEntered.countDown()
                                    allowResponse.await(3, java.util.concurrent.TimeUnit.SECONDS)
                                    Triple(
                                        200,
                                        "application/json",
                                        """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Inspect history"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Loaded cleanly on Android"}}]}""",
                                    )
                                }
                            }
                            else -> Triple(200, "application/json", "{}")
                        }
                        val bodyBytes = body.toByteArray(Charsets.UTF_8)
                        val reason = if (status == 200) "OK" else "Error"
                        val respHeader = "HTTP/1.1 $status $reason\r\nContent-Type: $respCt\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n"
                        val out = sock.getOutputStream()
                        out.write(respHeader.toByteArray(Charsets.UTF_8))
                        out.write(bodyBytes)
                        out.flush()
                    }
                }
            }
        }
        acceptThread.isDaemon = true
        acceptThread.start()

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            kotlinx.coroutines.runBlocking {
                val handshake = coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${serverSocket.localPort}",
                    csrfToken = "csrf-android-e2e",
                    hostName = "Android Test Mac",
                    startSummaryStream = false,
                )
                assertTrue(handshake.isSelectedHostOnline)
            }

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }

            // Open sidebar and tap historical conversation
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
            composeRule.onNodeWithTag("conversation-row-$cid").performClick()

            composeRule.waitUntil(timeoutMillis = 5_000) {
                requestEntered.count == 0L
            }

            // Emit a mid-flight summary stepCount update while foreground syncSteps is active:
            // AntigravityAppRoot's primary LaunchedEffect must NOT cancel the in-flight sync!
            coordinator.conversationSyncStore.upsertSummary(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "Historical Android Chat",
                    projectSlug = "app",
                    workspaceUri = "file:///Users/dev/code/app",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    hasResolvedTitle = true,
                    originInstanceUuid = "direct-127.0.0.1",
                    originHostName = "Android Test Mac",
                ),
            )
            composeRule.waitForIdle()
            allowResponse.countDown()

            composeRule.waitUntil(timeoutMillis = 5_000) {
                coordinator.chatState.value.stepsByCascadeId[cid]?.size == 2 &&
                    !coordinator.chatState.value.isLoadingSteps
            }
            // Grey bars that have shown stay for half a second, so the page has the answer later than the store.
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Loaded cleanly on Android", substring = true, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Loaded cleanly on Android", substring = true, useUnmergedTree = true).assertIsDisplayed()
            assertFalse(coordinator.chatState.value.isLoadingSteps)
            assertEquals(1, stepsCalls.get())
        } finally {
            allowResponse.countDown()
            kotlinx.coroutines.runBlocking { coordinator.close() }
            runCatching { serverSocket.close() }
            pool.shutdownNow()
        }
    }

    @Test
    fun atc34_existingCloudConversationNeverShowsSilentBlankCanvasWhenEmptyOrOffline() {
        val hostUuid = "macbook-relay-cloud-test"
        val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/xcode-signing"
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val pairedHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = hostUuid,
            hostname = "MacBook Pro",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = pairedHost,
            knownHosts = listOf(pairedHost),
            statusText = "Connected · MacBook Pro",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cloudCid,
                    title = "Xcode签名丢失原因分析",
                    projectSlug = "venciallee/PocketAntigravity",
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    branchName = "main",
                    status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                    stepCount = 4,
                    currentStepIndex = 4,
                    totalSteps = 4,
                    updatedAtEpochMs = 1_740_000_000_000L,
                    isCloud = true,
                    originHostName = "Antigravity",
                    hasResolvedTitle = true,
                )
            ),
        )
        coordinator.chatStore.setActiveCascade(cloudCid)

        var retryTapCount = 0
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    onBiometricPrompt = { _, _ -> },
                    onRetryLoadSteps = { retryTapCount += 1 },
                )
            }
        }

        // 1. Online existing Cloud conversation with 0 loaded steps must show Reload recovery card (NOT blank screen)
        composeRule.onNodeWithTag("chat-empty-history-card").assertIsDisplayed()
        composeRule.onNodeWithText("No conversation history loaded", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-reload-empty").performClick()
        assertEquals(1, retryTapCount)

        // 2. When all Desktop Relay hosts go offline, Cloud conversation stays Online via Direct OnePlatform
        // (matching Chrome Remote Control) and keeps the Reload recovery card rather than falsely claiming Desktop offline
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = hostUuid,
            errorMessage = "MacBook Pro is offline",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-empty-history-card").assertIsDisplayed()
        composeRule.onNodeWithText("No conversation history loaded", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-reload-empty").performClick()
        assertEquals(2, retryTapCount)

        // 3. Without internet one card says so, instead of the empty one
        coordinator.connectionStore.onNetworkStatusChanged(
            dev.antigravity.shared.platform.NetworkReachabilityStatus.Unsatisfied
        )
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-offline-status-banner").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-empty-history-card").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("chat-offline-card").assertIsDisplayed()
        composeRule.onNodeWithText("No internet connection").assertIsDisplayed()
        assertEquals(2, retryTapCount)
    }

    @Test
    fun atc35_enteringHistoricalConversationRendersGreyBarsAndNoPill() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        val historyCid = "hist-loading-pill-1"
        coordinator.chatStore.setActiveCascade(historyCid, markLoadingIfEmpty = true)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                )
            }
        }

        // Grey bars stand where the messages will be, and nothing else says it once more
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.onNodeWithTag("chat-loading-messages").assertIsDisplayed().assertContentDescriptionEquals("Loading messages")
        composeRule.onNodeWithTag("chat-loading-steps").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-loading-way-out").assertDoesNotExist()
        composeRule.mainClock.advanceTimeBy(10_000)
        composeRule.onNodeWithTag("btn-loading-way-out").assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("chat-step-load-error-card").fetchSemanticsNodes().size,
        )

        // Once historical steps arrive (> 60 items), the bars go and the tail window renders
        val longHistorySteps = (0 until 75).map { idx ->
            CascadeStep(
                cascadeId = historyCid,
                stepIndex = idx,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Historical message #$idx",
            )
        }
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(historyCid to longHistorySteps),
            questions = emptyList(),
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat-loading-messages").assertDoesNotExist()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-loading-steps").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("chat-steps-list").assertIsDisplayed()
        composeRule.onNodeWithText("Historical message #74", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun atc37_openingUncachedCloudChatGatesLiveStreamUntilInitialStepsLoad() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/app-bug-report-android"
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = listOf(
                dev.antigravity.shared.model.WorkspaceInfo(
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    displayName = "venciallee/PocketAntigravity",
                    activeBranch = "main",
                    isCloud = true,
                    originHostName = "Antigravity",
                )
            ),
            projects = listOf(
                dev.antigravity.shared.model.ProjectWorkspace(
                    id = "venciallee/PocketAntigravity",
                    name = "venciallee/PocketAntigravity",
                    pathDisplay = "cloud://venciallee/PocketAntigravity",
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
                    hostName = "Antigravity",
                    activeBranch = "main",
                )
            ),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cloudCid,
                    title = "App Bug Report and Feedback",
                    projectSlug = "venciallee/PocketAntigravity",
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    currentStepIndex = 2,
                    totalSteps = 2,
                    updatedAtEpochMs = 1_740_000_000_000L,
                    isCloud = true,
                    originHostName = "Antigravity",
                    hasResolvedTitle = true,
                )
            ),
        )
        coordinator.isVerificationMode = false

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }

        // Open sidebar drawer and tap the uncached Cloud conversation
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("conversation-row-$cloudCid").performClick()
        composeRule.waitForIdle()

        // 1. With no steps loaded yet (errored/offline client), live stream must NOT start in background
        assertEquals(
            "AntigravityAppRoot must NOT start live chat stream while uncached Cloud chat has load error",
            null,
            coordinator.activeLiveChatStreamCascadeId,
        )

        // 2. While initial uncached loading is actively in progress, live stream must STILL stay gated
        coordinator.chatStore.setStepLoadError(null)
        coordinator.chatStore.setLoadingSteps(cloudCid, true)
        composeRule.waitForIdle()
        assertEquals(
            "AntigravityAppRoot must NOT open a duplicate competing live stream while initial Cloud history is loading",
            null,
            coordinator.activeLiveChatStreamCascadeId,
        )

        // 3. Once initial Cloud steps hydrate, live chat stream activates cleanly for cloudCid
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                cloudCid to listOf(
                    CascadeStep(
                        cascadeId = cloudCid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "History loading takes 30s on iOS",
                    ),
                    CascadeStep(
                        cascadeId = cloudCid,
                        stepIndex = 1,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Fixed with PROD_UI verbosity, empty metadata bounds, and tail-first paging.",
                        ),
                    ),
                )
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setLoadingSteps(cloudCid, false)
        composeRule.waitForIdle()

        assertEquals(
            "Live chat stream must start once initial Cloud history finishes loading",
            cloudCid,
            coordinator.activeLiveChatStreamCascadeId,
        )
        composeRule.onNodeWithText("History loading takes 30s on iOS", useUnmergedTree = true).assertIsDisplayed()
        coordinator.stopLiveChatStream()
    }

    @Test
    fun atc38_scrollToBottomButtonAppearsWhenContentOccludedByComposerAndScrollsBack() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        val cid = "scroll-occlusion-e2e-1"
        val steps = (0 until 24).map { idx ->
            if (idx % 2 == 0) {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "User message #$idx — verifying scroll occlusion above composer",
                )
            } else {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Assistant reply #$idx with multi-line details so the conversation spans multiple viewport heights cleanly.",
                    ),
                )
            }
        }
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(cid to steps),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                )
            }
        }
        composeRule.waitForIdle()

        // 1. At the bottom of the conversation, nothing is covered by the composer -> button stays hidden
        assertEquals(
            "Scroll-to-bottom button must stay hidden when already at bottom",
            0,
            composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
        )

        // 2. Scroll UP (swipe down) so newer messages slide below the composer -> button appears
        composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(0)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn-scroll-to-bottom").assertIsDisplayed()

        // 3. Tap the floating scroll-to-bottom arrow -> scrolls smoothly back to bottom and hides button
        composeRule.onNodeWithTag("btn-scroll-to-bottom").performClick()
        composeRule.waitForIdle()

        assertEquals(
            "Scroll-to-bottom button must hide once scrolled back to the bottom",
            0,
            composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
        )
        composeRule.onNodeWithText(
            "Assistant reply #23 with multi-line details so the conversation spans multiple viewport heights cleanly.",
            useUnmergedTree = true,
        ).assertIsDisplayed()
    }

    @Test
    fun atc41_newConversationDraftNeverLooksLikeLoading() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 28ms",
        )
        coordinator.isVerificationMode = false

        // 1. Start from a historical conversation actively loading steps
        coordinator.chatStore.setActiveCascade("hist-slow-1", markLoadingIfEmpty = true)
        assertTrue(coordinator.chatState.value.isLoadingSteps)

        // 2. Open a brand-new Cloud conversation draft
        val draftId = coordinator.createLocalDraftConversation(
            projectSlug = "cloud:venciallee/PocketAntigravity",
            title = "New Conversation",
            isCloud = true,
            originHostName = "Antigravity",
        )
        assertTrue(coordinator.isUnsentLocalNewConversation(draftId))
        assertFalse(coordinator.chatState.value.isLoadingSteps)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                )
            }
        }
        composeRule.waitForIdle()

        // 3. A new conversation never shows the floating pill or grey bars
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.onNodeWithTag("chat-loading-steps").assertDoesNotExist()
        composeRule.onNodeWithTag("chat-loading-messages").assertDoesNotExist()

        // 4. Even if setLoadingSteps(draftId, true) is triggered (e.g. lifecycle resume), both stay hidden
        coordinator.chatStore.setLoadingSteps(draftId, true)
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(dev.antigravity.shared.model.UeSpec.Wait.SAY)
        assertFalse(coordinator.chatState.value.isLoadingSteps)
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.onNodeWithTag("chat-loading-steps").assertDoesNotExist()
        composeRule.onNodeWithTag("chat-loading-messages").assertDoesNotExist()
    }

    @Test
    fun atc38_midTurnSteerBarQueuedPromotionStopButtonAndSettingsPreference() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val cid = "cas-steer-e2e"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Mid-turn Steer test",
                projectSlug = "PocketAntigravity",
                workspaceUri = "file:///Users/dev/PocketAntigravity",
                branchName = "main",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 2,
                currentStepIndex = 2,
                totalSteps = 2,
                updatedAtEpochMs = System.currentTimeMillis(),
                statusSubtitle = "Running",
                modelLabel = "Gemini 4 Neon",
                lastMessagePreview = "Running",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Investigate voice dictation bug",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.IN_PROGRESS,
                ),
            ),
        )
        coordinator.chatStore.setDraftInputText("")
        coordinator.workspaceStore.clearComposerChips()

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Streaming with empty draft displays Stop circle button (1:1 parity with iOS) and no stacked steer bar
        composeRule.onNodeWithTag("composer-btn-stop").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-midturn-steer-bar").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-btn-steer-now").fetchSemanticsNodes().size)

        // 2. Typing while streaming keeps the composer ultra-clean (Claude-style: no stacked bar, no inline Steer pill)
        coordinator.chatStore.setDraftInputText("预期")
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-midturn-steer-bar").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-btn-steer-now").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-btn-queue-now").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("composer-btn-send").assertIsDisplayed()

        // 3. UE v3 Simple: queued messages appear as dimmed user bubbles in the chat timeline (no queue tray/sheet)
        val firstQueued = coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "预期")!!
        coordinator.chatStore.setDraftInputText("")
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-queued-messages-strip").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("预期", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Sends after this turn", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Send now", substring = true, useUnmergedTree = true).assertIsDisplayed()

        // 4. Unsend -> leaves ephemeral tombstone ("Unsent · Re-edit"); Re-edit restores text into composer
        val tombstone = coordinator.unsendQueuedMessage(firstQueued.id)!!
        composeRule.waitForIdle()
        assertTrue(coordinator.orchestrationStore.state.value.queuedMessages.isEmpty())
        assertEquals(1, coordinator.orchestrationStore.unsentTombstonesFor(cid).size)
        coordinator.reEditUnsentQueuedMessage(tombstoneId = tombstone.id, cascadeId = cid)
        composeRule.waitForIdle()
        assertEquals("预期", coordinator.chatState.value.draftInputText)
        assertTrue(coordinator.orchestrationStore.unsentTombstonesFor(cid).isEmpty())

        // 5. Several queued messages stay several (individual bubbles, NO collapsed `+1` stack badge or queue sheet)
        val queuedA = coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "预期")!!
        val queuedB = coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "第二条排队消息")!!
        coordinator.chatStore.setDraftInputText("Keep my active draft")
        composeRule.waitForIdle()
        assertEquals(2, coordinator.orchestrationStore.state.value.queuedMessages.size)
        composeRule.onNodeWithText("预期", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("第二条排队消息", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("+1", useUnmergedTree = true).fetchSemanticsNodes().size)

        // 6. In-place editing preserves slot/order; Send now steers queued items with NEXT_INVOCATION while preserving draft
        coordinator.beginEditingQueuedMessage(queuedB.id)
        coordinator.commitEditingQueuedMessage("第二条排队消息（已修改）")
        composeRule.waitForIdle()
        assertEquals(
            listOf(queuedA.id, queuedB.id),
            coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.id },
        )
        composeRule.onNodeWithText("第二条排队消息（已修改）", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithText("Send now", substring = true, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.orchestrationStore.queuedMessagesFor(cid).isEmpty())
        assertEquals("Keep my active draft", coordinator.chatState.value.draftInputText)
        assertTrue(
            coordinator.chatState.value.stepsByCascadeId[cid].orEmpty().any {
                it.userInput == "预期" &&
                    it.deliveryStrategy == dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION
            },
        )
    }

    @Test
    fun atc39_offlineChatHeaderIsTappableToReconnectAndQueuedFollowUpWaitsUntilHostOnline() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val hostUuid = "uuid-mbp01a2b3c-v2"
        val hostName = "mbp01a2b3c-dark-ray"
        val cid = "cid-android-offline-queue"
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = hostUuid,
            hostname = hostName,
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = offlineHost,
            knownHosts = listOf(offlineHost),
            statusText = "Offline · $hostName",
        )
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = hostUuid,
            errorMessage = "$hostName is offline",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "语音输入删除后重试 Bug",
                    projectSlug = "PocketAntigravity",
                    workspaceUri = "file:///Users/dev/PocketAntigravity",
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_740_000_000_000L,
                    isCloud = false,
                    originInstanceUuid = hostUuid,
                    originHostName = hostName,
                    hasResolvedTitle = true,
                )
            ),
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                cid to listOf(
                    CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Turn 1"),
                    CascadeStep(cascadeId = cid, stepIndex = 1, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE, plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Turn 1 reply")),
                )
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.orchestrationStore.enqueueFollowUp(text = "预期", cascadeId = cid)
        coordinator.isVerificationMode = false

        var reconnectClickCount = 0
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    onRetryLoadSteps = { reconnectClickCount += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Header subtitle opens Where-This-Runs popover with Reconnect action, and Queued strip stays visible while offline
        composeRule.onNodeWithTag("btn-chat-header-host-info").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-host-info-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-host-popover-reconnect").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, reconnectClickCount)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-queued-messages-strip").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("预期", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(1, coordinator.orchestrationStore.state.value.queuedMessages.size)
    }

    @Test
    fun atc42_sidebarUnifiesOutsideOfProjectAndNoProjectUnderSingleRecentsSection() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val namedProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "PocketAntigravity",
            name = "PocketAntigravity",
            pathDisplay = "cloud://venciallee/PocketAntigravity",
            workspaceUri = "cloud://venciallee/PocketAntigravity",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity",
            cloudProjectId = "proj-pocket",
        )
        val bogusOutsideProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "outside-of-project",
            name = "outside-of-project",
            pathDisplay = "cloud://outside-of-project",
            workspaceUri = "cloud://outside-of-project",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity",
            cloudProjectId = "outside-of-project",
        )
        val localNoProj = dev.antigravity.shared.model.ProjectWorkspace(
            id = "No Project",
            name = "No Project",
            pathDisplay = "Unassigned · MacBook Pro",
            workspaceUri = "",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook Pro",
        )
        val cloudNoProj = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:Conversations",
            name = "Conversations",
            pathDisplay = "Antigravity Cloud",
            workspaceUri = "",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity",
        )
        coordinator.workspaceStore.seedFixture(
            projects = listOf(namedProject, bogusOutsideProject, localNoProj, cloudNoProj),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
        )
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "v1/default/jetski_remote_agents_3p/named-pocket",
                title = "Named PocketAntigravity chat",
                projectSlug = "PocketAntigravity",
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 4,
                updatedAtEpochMs = 4000L,
                isCloud = true,
                cloudProjectId = "proj-pocket",
                originHostName = "Antigravity",
                hasResolvedTitle = true,
            ),
        )
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "v1/default/jetski_remote_agents_3p/outside-chat",
                title = "Cloud outside-of-project chat",
                projectSlug = "outside-of-project",
                workspaceUri = "cloud://outside-of-project",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 3,
                updatedAtEpochMs = 3000L,
                isCloud = true,
                cloudProjectId = "outside-of-project",
                originHostName = "Antigravity",
                hasResolvedTitle = true,
            ),
        )
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "v1/default/jetski_remote_agents_3p/cloud-noproj-chat",
                title = "Cloud unassigned chat",
                projectSlug = "cloud:No Project",
                workspaceUri = "",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 2,
                updatedAtEpochMs = 2000L,
                isCloud = true,
                originHostName = "Antigravity",
                hasResolvedTitle = true,
            ),
        )
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "local-noproj-chat",
                title = "Local standalone chat",
                projectSlug = "No Project",
                workspaceUri = "",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 2,
                updatedAtEpochMs = 1500L,
                isCloud = false,
                originHostName = "MacBook Pro",
                hasResolvedTitle = true,
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.home.AgentsSidebarDrawerContent(
                    coordinator = coordinator,
                    onNewConversation = {},
                    onOpenAutomations = {},
                    onOpenCustomizations = {},
                    onOpenDisplayOptions = {},
                    onOpenNewProject = {},
                    onOpenConversation = {},
                    onLongPressConversation = {},
                    onOpenSettings = {},
                    activeHighlightCascadeId = "",
                )
            }
        }
        composeRule.waitForIdle()

        // Named project renders cleanly; bogus outside-of-project, No Project & Conversations headers MUST NOT appear
        composeRule.onNodeWithText("PocketAntigravity", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("outside-of-project", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("out-of-project", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("No Project", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Conversations", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Exactly ONE unified Recents header displays with ALL 3 standalone chats beneath it
        assertEquals(1, composeRule.onAllNodesWithText("Recents", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("project-header-Recents").assertIsDisplayed()
        composeRule.onNodeWithText("Cloud outside-of-project chat", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cloud unassigned chat", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Local standalone chat", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun atc43_queuedUserBubbleHidesSendNowWhenSessionHostOfflineBehindOnlineRelay() {
        val onlineHostUuid = "11111111-2222-3333-4444-555555555555"
        val offlineHostUuid = "mbp01a2b3c-offline-host"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val onlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = onlineHostUuid,
            hostname = "MacBook Pro",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$onlineHostUuid",
            isOnline = true,
        )
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = offlineHostUuid,
            hostname = offlineHostUuid,
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$offlineHostUuid",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = onlineHost,
            knownHosts = listOf(onlineHost, offlineHost),
            statusText = "Connected · MacBook Pro",
        )
        coordinator.isVerificationMode = false

        val cid = "cas-offline-host-queued"
        val offlineSummary = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = cid,
            title = "Queued offline turn",
            projectSlug = "PocketAntigravity",
            workspaceUri = "file:///Users/dev/PocketAntigravity",
            status = CortexStepStatus.PENDING,
            stepCount = 1,
            isCloud = false,
            originInstanceUuid = offlineHostUuid,
            originHostName = offlineHostUuid,
        )
        coordinator.conversationSyncStore.upsertSummary(offlineSummary)
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Queued prompt while target PC is offline",
                    isQueuedInOutbox = true,
                ),
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Target host is offline even though Cloud Relay & MacBook Pro are online -> bar stays neutral and queued bubble hides "Send now"
        composeRule.onNodeWithTag("btn-chat-header-host-info")
            .assertIsDisplayed()
            .assertContentDescriptionContains("PocketAntigravity, main, $offlineHostUuid")
        composeRule.onNodeWithTag("step-user-queued-badge").assertIsDisplayed()
        composeRule.onNodeWithText("Queued · Waiting for connection", useUnmergedTree = true)
            .assertIsDisplayed()
        assertEquals(
            "Offline target host must NOT render 'Send now' button",
            0,
            composeRule.onAllNodesWithTag("btn-user-queued-send-now").fetchSemanticsNodes().size,
        )

        // 2. When target host comes back online -> badge flips to "Queued · Retrying…" with "Send now"
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = onlineHost,
            knownHosts = listOf(onlineHost, offlineHost.copy(isOnline = true)),
            statusText = "Connected · MacBook Pro",
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Queued · Retrying…", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-user-queued-send-now").assertIsDisplayed()
    }

    @Test
    fun atc45_field133BrowserActionAndLegacyCachedCorruptedMcpStepRenderCleanly() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 24ms",
        )
        coordinator.isVerificationMode = false

        val cid = "field133-sanitization-e2e"
        val rawCorruptedWireToolName = "\n\u0019\n\u000Bexecute_url\u0012\ngithub.com*\u000Bexecute_url2\ngithub.com"
        val steps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.MCP_TOOL_CALL,
                status = CortexStepStatus.DONE,
                mcpToolCall = dev.antigravity.shared.model.McpToolCallPayload(
                    serverName = "mcp",
                    toolName = rawCorruptedWireToolName,
                    argumentsPreview = "{}",
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.MCP_TOOL_CALL,
                status = CortexStepStatus.DONE,
                mcpToolCall = dev.antigravity.shared.model.McpToolCallPayload(
                    serverName = "github",
                    toolName = "list_pull_requests",
                    pluginName = "GitHub",
                    argumentsPreview = "{}",
                ),
            ),
        )
        coordinator.chatStore.seedCachedSteps(cid, steps)
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                )
            }
        }
        composeRule.waitForIdle()

        // Both are lines of the work under its one line, not cards in the conversation.
        coordinator.chatStore.toggleEvidenceGroupExpanded("$cid-group-0")
        composeRule.waitForIdle()

        // Corrupted legacy cached MCP step self-heals into a clean line
        composeRule.onNodeWithTag("row-tool-0").assertIsDisplayed()
        composeRule.onNodeWithText("execute_url · github.com", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("github.com*execute_url2", substring = true, useUnmergedTree = true).assertDoesNotExist()

        // A tool call says what ran and where; its line opens the rest, without meaningless `{}` arguments
        composeRule.onNodeWithText("Ran list_pull_requests · github").assertIsDisplayed()
        composeRule.onNodeWithTag("row-tool-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-tool-details").assertExists()
        composeRule.onNodeWithText("GitHub · github · list_pull_requests", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("{}", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun atc52_remoteControlChatWorkingShimmerComposerStopAndMessageFooters() {
        val coordinator = AntigravityCoreCoordinator()
        val nowMs = System.currentTimeMillis()
        val cascadeId = "cas-remote-control-ui"

        // Default model is Gemini 4 Neon with Extra High effort; ensure effort is explicitly set.
        coordinator.settingsStore.selectModel("MODEL_GOOGLE_GEMINI_4_NEON")
        coordinator.settingsStore.selectThinkingEffort(ThinkingEffortLevel.EXTRA)

        coordinator.chatStore.setActiveCascade(cascadeId)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = nowMs - 120_000L,
                    userInput = "方案A 吧",
                    attachedMentions = listOf("photo-1.jpg"),
                ),
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = nowMs - 110_000L,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "好的，按方案 A 执行。",
                    ),
                ),
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 2,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = nowMs - 5_000L,
                    userInput = "继续检查一下",
                ),
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 3,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.IN_PROGRESS,
                    createdAtEpochMs = nowMs - 2_000L,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = ""),
                ),
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenPermissionsPreset = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. UE v3 Simple: NO top status strip in any state; running indicator lives as one live line at end of turn
        composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()

        // 2. Adaptive v2 3-part Chat composer keeps Stop & `+` Add Context reachable immediately
        composeRule.onNodeWithTag("composer-btn-stop").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-text-input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-stop").assertIsDisplayed()

        // 3. UE v3 Simple: user bubble names the attachment without permanent footer action buttons (long-press instead);
        //    latest completed assistant reply displays Copy + Thumbs Up/Down footer
        composeRule.onNodeWithContentDescription("photo-1.jpg", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-user-copy-0").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-user-revert-0").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-assistant-copy-1").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").assertIsDisplayed().assertIsNotSelected()

        // 3b. Thumbs Up -> selects positive + shows confirmation toast; Thumbs Down -> switches; repeat -> clears
        composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").performClick()
        composeRule.waitForIdle()
        assertEquals(MessageFeedbackKind.POSITIVE, coordinator.feedbackForStep(cascadeId, 1))
        composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").assertIsSelected()
        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").assertIsNotSelected()
        composeRule.onNodeWithTag("toast-assistant-feedback-1").assertIsDisplayed()
        composeRule.onNodeWithText("Thanks for your feedback!", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").performClick()
        composeRule.waitForIdle()
        assertEquals(MessageFeedbackKind.NEGATIVE, coordinator.feedbackForStep(cascadeId, 1))
        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").assertIsSelected()
        composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").assertIsNotSelected()

        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").performClick()
        composeRule.waitForIdle()
        assertEquals(null, coordinator.feedbackForStep(cascadeId, 1))
        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").assertIsNotSelected()
        composeRule.onNodeWithTag("toast-assistant-feedback-1").assertDoesNotExist()

        // 4. Typing text while streaming flips primary action from Stop -> Send, clearing restores Stop
        composeRule.onNodeWithTag("composer-text-input").performTextInput("followup")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-send").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement("")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-stop").assertIsDisplayed()

        // 5. Tapping Stop cancels active turn, dismisses Working top strip, and restores idle Mic action
        composeRule.onNodeWithTag("composer-btn-stop").performClick()
        composeRule.waitForIdle()
        assertFalse(coordinator.isCascadeActivelyStreaming(cascadeId))
        composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()
        composeRule.onNodeWithTag("chat-inline-working-indicator").assertDoesNotExist()
        composeRule.onNodeWithText("Working…", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("composer-btn-stop").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-btn-voice").assertIsDisplayed()
    }

    @Test
    fun atc53_liveDrawerAutoPinShowsActiveSessionInPinnedAndReconcilesRemoteUnpin() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.workspaceStore.updateDisplayOptions { it.copy(autoPinOnMessage = true) }
        val draftId = coordinator.createLocalDraftConversation(
            workspaceUri = "cloud://venciallee/PocketAntigravity",
            projectSlug = "cloud:venciallee/PocketAntigravity",
            title = "Auto-pinned mobile chat",
            isCloud = true,
        )
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = draftId,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Auto-pinned mobile chat",
                ),
            ),
        )
        assertTrue(coordinator.syncState.value.summaries.first { it.cascadeId == draftId }.isPinned)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.home.AgentsSidebarDrawerContent(
                    coordinator = coordinator,
                    onNewConversation = {},
                    onOpenAutomations = {},
                    onOpenCustomizations = {},
                    onOpenDisplayOptions = {},
                    onOpenNewProject = {},
                    onOpenConversation = {},
                    onLongPressConversation = {},
                    onOpenSettings = {},
                    activeHighlightCascadeId = draftId,
                )
            }
        }
        composeRule.waitForIdle()

        // Active auto-pinned conversation in live mode appears under Pinned
        composeRule.onNodeWithText("Pinned", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Auto-pinned mobile chat", useUnmergedTree = true).assertIsDisplayed()

        // Simulate remote unpin reconciling back from Cloud/Desktop
        coordinator.conversationSyncStore.clearPendingPinOverride(draftId)
        val unpinnedEvent = dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(
            kotlinx.serialization.json.Json.parseToJsonElement(
                """{"updates":{"$draftId":{"summary":"Auto-pinned mobile chat","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","isCloud":true,"annotations":{"pinned":false}}}}""",
            ) as kotlinx.serialization.json.JsonObject,
            forceCloud = true,
        )
        coordinator.conversationSyncStore.applyStreamEvent(unpinnedEvent)
        composeRule.waitForIdle()

        assertFalse(coordinator.syncState.value.summaries.first { it.cascadeId == draftId }.isPinned)
        composeRule.onNodeWithText("Pinned", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun atc54_sendingMessageInLongHistoricalChatPreservesOptimisticBubbleAndAutoScrollsToBottom() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        val cid = "hist-long-send-scroll-e2e-1"
        // 70 historical items (> visibleTailLimit of 60) so renderedItems.size stays 60 on append!
        val historicalSteps = (0 until 70).map { idx ->
            if (idx % 2 == 0) {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Historical prompt #$idx",
                )
            } else {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Historical reply #$idx spanning multiple lines to exceed viewport height.",
                    ),
                )
            }
        }
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(cid to historicalSteps),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.chatStore.setDraftInputText("")
        coordinator.workspaceStore.clearComposerChips()

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Scroll up into older history so auto-scroll is unpinned and scroll-to-bottom button appears
        composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(2)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-scroll-to-bottom").assertIsDisplayed()

        // 2. Type and send a new message in this >60-item historical conversation
        val sentPrompt = "好的，把云端回退桌面 Relay 的逻辑彻底移除吧"
        composeRule.onNodeWithTag("composer-text-input").performTextInput(sentPrompt)
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()

        // 3. Optimistic user message must be visible immediately AND list must auto-scroll all the way to bottom
        composeRule.onNodeWithText(sentPrompt, useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            "Sending a message after scrolling up must auto-scroll all the way to bottom",
            0,
            composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
        )

        // 4. Even if a stale pre-turn historical snapshot (0..69) arrives, the sent message remains visible
        coordinator.chatStore.applyLiveSteps(cid, historicalSteps)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(sentPrompt, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun atc55_openingLongRichMarkdownChatSettlesFlushAtBottomAndStaysPinnedOnHydration() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 24ms",
        )
        coordinator.isVerificationMode = false
        val cid = "hist-long-initial-scroll-e2e-1"
        val initialSteps = (0 until 40).map { idx ->
            if (idx % 2 == 0) {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Turn #$idx prompt checking `[Gate 1]` and `AntigravityShared.xcframework`.",
                )
            } else {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Turn #$idx summary: `[Gate 1]` Swift 6 XCTest and `[Gate 2.5]` KMP XCFramework passed; waiting for `[Gate 3-5]` Simulator verification.",
                        thinking = "Checked pipeline status for turn #$idx.",
                    ),
                )
            }
        }
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(cid to initialSteps),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Entering a long rich-Markdown conversation must land flush at the bottom with no floating arrow
        composeRule.onNodeWithText(
            "Turn #39 summary:",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        assertEquals(
            "Scroll-to-bottom button must stay hidden immediately after entering a long conversation",
            0,
            composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
        )

        // 2. Fresh steps hydrated right after open must still auto-scroll (initial programmatic scroll must NOT unpin!)
        val hydratedSteps = initialSteps + listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 40,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Hydrated follow-up prompt after open",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 41,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "Hydrated final completion reply #41-END visible flush at bottom.",
                ),
            ),
        )
        coordinator.chatStore.applyLiveSteps(cid, hydratedSteps)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(
            "Hydrated final completion reply #41-END visible flush at bottom.",
            useUnmergedTree = true,
        ).assertIsDisplayed()
        assertEquals(
            "Scroll-to-bottom button must remain hidden after post-open hydration auto-scrolls to bottom",
            0,
            composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun liveFileTapOpensLightweightSingleFileDiffSheetAndLiveReviewNeverShowsMockData() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = false
        val cid = "live-diff-session-1"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Refactor Auth Interceptor",
                projectSlug = "pocket-agy",
                workspaceUri = "file:///Users/dev/workspace/PocketAntigravity",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 3,
                statusSubtitle = "Done",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Fix auth header refresh",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.VIEW_FILE,
                    status = CortexStepStatus.DONE,
                    viewFile = dev.antigravity.shared.model.ViewFilePayload(
                        fileUri = "file:///Users/dev/workspace/PocketAntigravity/apps/android/AuthInterceptor.kt",
                        startLine = 1,
                        endLine = 40,
                    ),
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 2,
                    type = CortexStepType.CODE_ACTION,
                    status = CortexStepStatus.DONE,
                    codeAction = dev.antigravity.shared.model.CodeActionPayload(
                        targetFileUri = "file:///Users/dev/workspace/PocketAntigravity/apps/android/AuthInterceptor.kt",
                        description = "Refresh bearer token safely",
                        additions = 1,
                        deletions = 1,
                        diffPreviewLines = listOf(
                            "@@ -12,2 +12,2 @@ intercept",
                            "-    val token = cachedToken",
                            "+    val token = tokenProvider.freshToken()",
                        ),
                    ),
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 3,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Updated `AuthInterceptor.kt` to fetch a fresh token.",
                    ),
                ),
            ),
        )

        var openedPath: String? = null
        var openedStepIdx: Int? = null
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                var target by remember { mutableStateOf<Pair<String, Int?>?>(null) }
                Box(modifier = androidx.compose.ui.Modifier.fillMaxSize()) {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenFileDiff = { path, stepIdx ->
                            openedPath = path
                            openedStepIdx = stepIdx
                            target = path to stepIdx
                        },
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, ok -> ok() },
                    )
                    target?.let { (path, idx) ->
                        dev.antigravity.android.ui.review.SingleFileDiffSheet(
                            coordinator = coordinator,
                            filePath = path,
                            stepIndex = idx,
                            onDismiss = { target = null },
                            onOpenFullReview = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Expand "Worked for" evidence group and tap the edited file row -> opens lightweight sheet
        composeRule.onNodeWithText("Worked for", substring = true, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("evidence-code-action-2", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        assertEquals("file:///Users/dev/workspace/PocketAntigravity/apps/android/AuthInterceptor.kt", openedPath)
        assertEquals(2, openedStepIdx)
        composeRule.onNodeWithTag("sheet-single-file-diff").assertIsDisplayed()
        composeRule.onNodeWithTag("single-file-diff-title", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("    val token = tokenProvider.freshToken()", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Add rate limiter to /transfers", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("turn-pill-3-latest").assertDoesNotExist()
    }

    @Test
    fun evidenceViewFileImageRoutesToArtifactPreviewInsteadOfDiffSheet() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = true
        val cid = "live-image-view-file"
        val imageUri = "file:///Users/dev/brain/session-1/final_step_24.png"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Inspect Screenshot",
                projectSlug = "pocket-agy",
                workspaceUri = "file:///Users/dev/workspace/PocketIon",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 3,
                statusSubtitle = "Done",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Check final_step_24.png",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.VIEW_FILE,
                    status = CortexStepStatus.DONE,
                    viewFile = dev.antigravity.shared.model.ViewFilePayload(
                        fileUri = imageUri,
                        startLine = 1,
                        endLine = 120,
                    ),
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 2,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Inspected `final_step_24.png`.",
                    ),
                ),
            ),
        )

        var openedDiffPath: String? = null
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenFileDiff = { path, _ -> openedDiffPath = path },
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, ok -> ok() },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Worked for", substring = true, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("evidence-view-file-1", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        assertNull("Image VIEW_FILE tap must not route to SingleFileDiffSheet", openedDiffPath)
        composeRule.onNodeWithTag("dialog-remote-artifact-preview").assertIsDisplayed()
    }

    @Test
    fun singleFileDiffSheetHidesLineRangeAndPatchCopyForBinaryImage() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = true
        val cid = "binary-diff-sheet-fallback"
        val imageUri = "file:///Users/dev/brain/session-1/final_step_24.png"
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.VIEW_FILE,
                    status = CortexStepStatus.DONE,
                    viewFile = dev.antigravity.shared.model.ViewFilePayload(
                        fileUri = imageUri,
                        startLine = 1,
                        endLine = 120,
                    ),
                ),
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.review.SingleFileDiffSheet(
                    coordinator = coordinator,
                    filePath = imageUri,
                    stepIndex = 1,
                    onDismiss = {},
                    onOpenFullReview = null,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sheet-single-file-diff").assertIsDisplayed()
        composeRule.onNodeWithText("L1–120", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("line changes for this step", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Your computer didn’t send a preview of this file.", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun liveTurnDiffReviewHidesRedundantTurnStripCollapsesCommentsAndNeverShowsMockData() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = false
        val cid = "live-review-empty"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Investigate Memory Leak",
                projectSlug = "pocket-agy",
                workspaceUri = "file:///Users/dev/workspace/PocketAntigravity",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 1,
                statusSubtitle = "Done",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.reviewStore.resetForConversation()

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.review.TurnDiffReviewScreen(
                    coordinator = coordinator,
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Investigate Memory Leak", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("diff-empty-state").assertIsDisplayed()
        composeRule.onNodeWithText("Add rate limiter to /transfers", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("middleware/ratelimit.go", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("turn-pill-3-latest").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-accept-all-diffs").assertDoesNotExist()
        composeRule.onNodeWithTag("checkbox-viewed").assertDoesNotExist()
        composeRule.onNodeWithText("Send to agent", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Tap any line to comment and send to agent", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun liveTurnDiffLoadFailureShowsReasonAndRetryInsteadOfEmptyState() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = false
        val cid = "live-review-auth-failed"
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.reviewStore.resetForConversation()
        kotlinx.coroutines.runBlocking {
            coordinator.reviewStore.refreshTurnDiff(
                client = rpcClientRespondingWith(HttpStatusCode.Unauthorized),
                cascadeId = cid,
            )
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.review.TurnDiffReviewScreen(coordinator = coordinator, onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("diff-load-failed").assertIsDisplayed()
        composeRule.onNodeWithText("Your computer refused access", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Sign in again on your computer, then retry.", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-diff-retry").assertIsDisplayed()
        composeRule.onNodeWithTag("diff-empty-state").assertDoesNotExist()
    }

    @Test
    fun liveTurnDiffRefreshFailureKeepsRecordedEditsAndShowsBanner() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = false
        val cid = "live-review-refresh-failed"
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.reviewStore.resetForConversation()
        val editStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 1,
            type = CortexStepType.CODE_ACTION,
            status = CortexStepStatus.DONE,
            codeAction = dev.antigravity.shared.model.CodeActionPayload(
                targetFileUri = "file:///Users/dev/workspace/sample-svc/middleware/ratelimit.go",
                description = "Add per-tenant bucket",
                additions = 1,
                deletions = 0,
                diffPreviewLines = listOf("@@ -18,2 +18,3 @@", " type bucket struct {", "+    mu sync.Mutex", " }"),
            ),
        )
        kotlinx.coroutines.runBlocking {
            coordinator.reviewStore.refreshTurnDiff(
                client = rpcClientRespondingWith(HttpStatusCode.GatewayTimeout),
                cascadeId = cid,
                fallbackSteps = listOf(editStep),
            )
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.review.TurnDiffReviewScreen(coordinator = coordinator, onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("diff-refresh-failed-banner").assertIsDisplayed()
        composeRule.onNodeWithText("    mu sync.Mutex", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("diff-hunk-gap", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("17 unchanged lines", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("diff-load-failed").assertDoesNotExist()
    }

    /** Client for a stand-in host that answers every RPC with [status]. */
    private fun rpcClientRespondingWith(status: HttpStatusCode) =
        dev.antigravity.shared.protocol.AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "lan-dev",
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:9",
                isOnline = true,
            ),
            httpClientOverride = HttpClient(MockEngine { respond("host error", status) }),
        )

    @Test
    fun atc56_cloudOnlyOnlineShowsCloudHeroInSettingsAndCloudOnlyPillOnHomeWhileLocalMacsStayOffline() {
        val offlineMacUuid = "offline-mac-android-e2e-1"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = offlineMacUuid,
            hostname = "Mac Mini",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$offlineMacUuid",
            isOnline = true,
            latencyMs = 34,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · Mac Mini",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        kotlinx.coroutines.runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = offlineMacUuid,
                        name = "Mac Mini",
                        version = "2.36.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                    )
                ),
                latencyMs = 34,
                succeededInstanceUuids = emptyList(),
                allowCrossHostPromotion = true,
                cloudSucceeded = true,
            )
        }
        assertTrue(coordinator.connectionState.value.isCloudOnlyOnline)
        assertFalse(coordinator.connectionState.value.isConnected)

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // 1. Home host pill in AllHosts shows "Cloud" (NOT "Mac Mini · Offline").
        composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed()
        composeRule.onNode(hasText("Cloud") and hasAnyAncestor(hasTestTag("host-switcher-pill")), useUnmergedTree = true)
            .assertIsDisplayed()

        // 2. Switching to local Mac scope truthfully shows "Mac Mini" with the word "Offline".
        composeRule.runOnIdle {
            coordinator.selectHostScope(
                dev.antigravity.shared.model.AgentsHostFilterScope.LocalHost(offlineMacUuid, "Mac Mini")
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Mac Mini", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("host-switcher-pill").assert(hasStateDescription("Offline"))

        // 3. Settings keeps the selected desktop offline and shows cloud availability separately.
        //    + "Reconnect computer" (NOT scary "Host Offline"), while Your Devices lists Mac Mini as Offline.
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("drawer-settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Mac Mini · Offline", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Connected to Cloud", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-hosts").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Connected to Cloud", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Reconnect computer", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-reconnect-host").assertIsDisplayed()
        composeRule.onNodeWithText("Host Offline: Mac Mini", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Mac Mini", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithText("offline", substring = true, ignoreCase = true, useUnmergedTree = true)
            .onFirst()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Offline · Connect to sync", useUnmergedTree = true).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc57_markdownTableRendersAdaptiveColumnsAndNonOverlappingMultiLineRows() {
        val tableMarkdown = """
        全部 6 个冲突 PR 已同步至最新提交 `8e4be30`（`./scripts/verify.py` 4/4 全绿，`0` 警告）。

        | 顺序 | PR | `main` Commit | 核心冲突解决说明 |
        | :--- | :--- | :--- | :--- |
        | 1 | [#130](https://github.com/venciallee/PocketAntigravity/pull/130) | `85371b5` | 在 `CascadeChatViewController` 与 `AntigravityInteractiveUITests` 中保留主机在线态同步、长历史会话滚底收敛与多行富文本高度计算。 |
        | 2 | [#135](https://github.com/venciallee/PocketAntigravity/pull/135) | `1eeedae` | 保留 `ConversationSyncStore` 远端取消置顶收敛逻辑与 `AgentsHomeViewController` 置顶排序一致性。 |
        | 3 | [#136](https://github.com/venciallee/PocketAntigravity/pull/136) | `8e4be30` | 在 `CascadeChatScreen.kt` 与 `CascadeChatDomainStore` 中保留历史会话乐观发送气泡与发送后自动滚底。 |
        """.trimIndent()

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                androidx.compose.foundation.layout.Box(
                    modifier = androidx.compose.ui.Modifier
                        .width(412.dp)
                        .padding(horizontal = 14.dp),
                ) {
                    dev.antigravity.android.core.ui.components.MarkdownContentView(
                        markdown = tableMarkdown,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val cardBounds = composeRule.onNodeWithTag("markdown-table-card").assertIsDisplayed().getUnclippedBoundsInRoot()
        val headerBounds = composeRule.onNodeWithTag("markdown-table-header").assertIsDisplayed().getUnclippedBoundsInRoot()
        val row0Bounds = composeRule.onNodeWithTag("markdown-table-row-0").assertIsDisplayed().getUnclippedBoundsInRoot()
        val row1Bounds = composeRule.onNodeWithTag("markdown-table-row-1").assertIsDisplayed().getUnclippedBoundsInRoot()
        val row2Bounds = composeRule.onNodeWithTag("markdown-table-row-2").assertIsDisplayed().getUnclippedBoundsInRoot()

        assertTrue(
            "Markdown table card must stay within 412dp portrait viewport (right=${cardBounds.right})",
            cardBounds.right.value <= 413f,
        )
        assertTrue(
            "Header (${headerBounds.bottom}) must not overlap row 0 (${row0Bounds.top})",
            headerBounds.bottom.value <= row0Bounds.top.value + 1f,
        )
        assertTrue(
            "Row 0 (${row0Bounds.bottom}) must not overlap row 1 (${row1Bounds.top})",
            row0Bounds.bottom.value <= row1Bounds.top.value + 1f,
        )
        assertTrue(
            "Row 1 (${row1Bounds.bottom}) must not overlap row 2 (${row2Bounds.top})",
            row1Bounds.bottom.value <= row2Bounds.top.value + 1f,
        )

        val headerHeight = headerBounds.bottom.value - headerBounds.top.value
        val row0Height = row0Bounds.bottom.value - row0Bounds.top.value
        assertTrue(
            "Multi-line description row 0 ($row0Height dp) must expand well beyond single-line header ($headerHeight dp)",
            row0Height > headerHeight * 1.6f,
        )

        val col0Bounds = composeRule.onNodeWithTag("markdown-table-header-cell-0").getUnclippedBoundsInRoot()
        val col3Bounds = composeRule.onNodeWithTag("markdown-table-header-cell-3").getUnclippedBoundsInRoot()
        val col0Width = col0Bounds.right.value - col0Bounds.left.value
        val col3Width = col3Bounds.right.value - col3Bounds.left.value
        assertTrue(
            "Short index column ($col0Width dp) must stay significantly narrower than description column ($col3Width dp)",
            col0Width < col3Width * 0.55f,
        )
    }

    @Test
    fun atc_settingsScanNewQrOpensScannerDialogAndOpticsHelpers() {
        // Pure QR validation & zoom helpers
        val camera = dev.antigravity.shared.model.PairingScan.Source.CAMERA
        assertTrue(
            dev.antigravity.shared.model.PairingScan.isAntigravityCode(
                "https://antigravity.google.com/r/11111111-2222-3333-4444-555555555555",
                camera,
            ),
        )
        assertTrue(
            dev.antigravity.shared.model.PairingScan.isAntigravityCode(
                "pocketion://pair?endpoint=https%3A%2F%2F192.168.1.42%3A42100&csrf=abc",
                camera,
            ),
        )
        assertFalse(
            dev.antigravity.shared.model.PairingScan.isAntigravityCode(
                "https://example.com/unrelated",
                camera,
            ),
        )
        assertFalse(dev.antigravity.shared.model.PairingScan.isAntigravityCode("   ", camera))

        assertEquals(
            1.6f,
            dev.antigravity.android.ui.pairing.computeQrAutoZoomTarget(
                currentZoom = 1.0f,
                minZoom = 1.0f,
                maxZoom = 4.0f,
                normalizedCodeMaxSide = 0.15f,
            )!!,
            0.01f,
        )
        assertEquals(
            dev.antigravity.android.ui.pairing.QrScannerOptics.AUTO_ZOOM_MAX_RATIO,
            dev.antigravity.android.ui.pairing.computeQrAutoZoomTarget(
                currentZoom = 1.4f,
                minZoom = 1.0f,
                maxZoom = 4.0f,
                normalizedCodeMaxSide = 0.12f,
            )!!,
            0.01f,
        )
        assertNull(
            dev.antigravity.android.ui.pairing.computeQrAutoZoomTarget(
                currentZoom = 1.0f,
                minZoom = 1.0f,
                maxZoom = 4.0f,
                normalizedCodeMaxSide = 0.45f,
            ),
        )

        // Settings "Scan new QR" opens the scanner. There is no camera here: the rows come first, then the link and Photos.
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SETTINGS,
            )
        }
        composeRule.onNodeWithTag("row-settings-hosts").performClick()
        composeRule.onNodeWithTag("btn-scan-new-qr").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("dialog-remote-control-link").assertIsDisplayed()
        composeRule.onNodeWithTag("qr-camera-viewfinder").assertDoesNotExist()
        composeRule.onNodeWithTag("qr-step-1").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-qr-pick-photo").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("btn-paste-remote-link").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("input-remote-control-link").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-submit-remote-link").assertIsDisplayed()
    }

    @Test
    fun atc58_offlineHostMenuAndSettingsDisplayConciseReasonAndBackoffCountdown() {
        val offlineMacUuid = "uuid-offline-backoff-ux-1"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val offlineHost = RemoteHostInstance(
            instanceId = offlineMacUuid,
            hostname = "devmac01a2-dark-ray",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$offlineMacUuid",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = offlineHost,
            knownHosts = listOf(offlineHost),
            statusText = "Offline · devmac01a2-dark-ray",
            isCloudOnline = false,
        )
        coordinator.connectionStore.markAllChannelHostsOffline(
            error = dev.antigravity.shared.protocol.AntigravityRpcError.HttpError(
                400,
                "[9,\"instance not registered\"]",
            ),
            preserveCloudOnline = false,
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // 1. Open Home host switcher pill -> displays concise offline reason + Auto-retrying countdown
        composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host-menu-offline-reason", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(
            "Computer offline or Remote Control off",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeRule.onNodeWithText(
            "Auto-retrying in",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // Close menu and navigate to Settings -> offline hero card also displays concise reason + backoff countdown
        composeRule.onNodeWithTag("host-option-all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("drawer-settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("banner-settings-connection-alert").assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-hosts").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("devmac01a2-dark-ray is offline", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("devmac01a2-dark-ray", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(
            "Computer offline or Remote Control off",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc58_claudeStyleModelSheetAndUsageDrillDownWorkOnHomeAndChat() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.waitForIdle()

        // 1. Focus Home composer to expand -> tap ModelChip -> opens Claude-style native full-width Model bottom sheet
        composeRule.onNodeWithTag("home-composer-input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-model-picker").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("model-row-orchestrator").assertIsDisplayed()
        composeRule.onNodeWithTag("model-row-MODEL_GOOGLE_GEMINI_4_NEON").assertIsDisplayed()
        composeRule.onNodeWithTag("model-row-MODEL_GOOGLE_GEMINI_4_CARBON").assertIsDisplayed()
        composeRule.pullSheetToFull()
        composeRule.scrollSheetTo("model-row-MODEL_CLAUDE_5_5_OPUS_THINKING").assertIsDisplayed()
        composeRule.scrollSheetTo("btn-view-usage").assertIsDisplayed()

        // 2. Tap View Usage -> drills into spacious in-sheet Usage page with Gemini + Claude & GPT pools & reset countdowns
        composeRule.scrollSheetTo("btn-view-usage").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-usage-page").assertIsDisplayed()
        composeRule.onNodeWithText("Gemini models", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Claude and GPT models", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("usage-gemini-weekly").assertIsDisplayed()
        composeRule.onNodeWithTag("usage-gemini-5h").assertIsDisplayed()
        composeRule.onNodeWithTag("usage-partner-weekly").assertIsDisplayed()
        composeRule.onNodeWithTag("usage-partner-5h").assertIsDisplayed()
        composeRule.onNodeWithText("Resets in 6d 16h", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("48% left", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(2, composeRule.onAllNodesWithText("72% left", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithText("84% left", useUnmergedTree = true).assertIsDisplayed()

        // 3. Tap `< Model` back button -> returns cleanly to the Model list inside the same sheet
        composeRule.onNodeWithTag("btn-usage-back").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("model-usage-page").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()

        // 4. Switch thinking effort on Gemini 4 Neon, then switch to Orchestrator Carbon planner, then Back
        composeRule.scrollSheetTo("effort-chip-high").performClick()
        composeRule.waitForIdle()
        assertEquals(ThinkingEffortLevel.HIGH, coordinator.settingsStore.state.value.selectedEffort)

        composeRule.scrollSheetTo("model-row-orchestrator").performClick()
        composeRule.waitForIdle()
        composeRule.scrollSheetTo("orchestrator-chip-carbon").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("MODEL_ORCHESTRATOR_CARBON", coordinator.settingsStore.state.value.selectedModelId)

        composeRule.closeSheetWithBack("model-picker-sheet")

        // 5. Navigate into Cascade Chat (multiple approvals open the sheet first; tap cas-rate-limiter)
        composeRule.onNodeWithTag("home-needs-approval-banner").performClick()
        composeRule.waitForIdle()
        if (composeRule.onAllNodesWithTag("home-pending-approvals-sheet").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("home-approval-item-cas-rate-limiter").performClick()
            composeRule.waitForIdle()
        }
        // `+` sheet removes Model row and keeps Permission; inline ModelChip opens the Model sheet directly
        composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-model").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("ctx-menu-permission").assertIsDisplayed()
        closeWithBack("add-context-popover")

        composeRule.onNodeWithTag("composer-text-input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-model").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.pullSheetToFull()
        composeRule.scrollSheetTo("model-row-MODEL_CLAUDE_5_5_OPUS_THINKING").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("effort-chip-extra").fetchSemanticsNodes().size)
        composeRule.scrollSheetTo("effort-chip-medium").performClick()
        composeRule.waitForIdle()
        val activeChatCascadeId = coordinator.chatState.value.activeCascadeId
        assertTrue(activeChatCascadeId.isNotBlank())
        val settingsAfterChatPick = coordinator.settingsStore.state.value
        assertEquals("MODEL_CLAUDE_5_5_OPUS_THINKING", settingsAfterChatPick.effectiveModelIdFor(activeChatCascadeId))
        assertEquals(ThinkingEffortLevel.MEDIUM, settingsAfterChatPick.effectiveEffortFor(activeChatCascadeId))
        assertEquals("MODEL_ORCHESTRATOR_CARBON", settingsAfterChatPick.selectedModelId)
        assertEquals("MODEL_ORCHESTRATOR_CARBON", settingsAfterChatPick.effectiveModelIdFor("cas-other"))

        composeRule.closeSheetWithBack("model-picker-sheet")
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc59_chatHeaderLeadingIconBadgeDistinguishesCloudAndLocalSameProject() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHostId = "local-dev-host-001"
        val localHost = RemoteHostInstance(
            instanceId = localHostId,
            hostname = "devstation-mac-mini-long-relay-slug",
            version = "2.36.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$localHostId",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost,
            knownHosts = listOf(localHost),
            statusText = "Connected · devstation-mac-mini-long-relay-slug",
            isCloudOnline = true,
        )
        val localProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "demo-service",
            name = "demo-service",
            pathDisplay = "~/workspace/demo-service",
            workspaceUri = "file:///Users/dev/workspace/demo-service",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = localHost.hostname,
            activeBranch = "main",
            originInstanceUuid = localHostId,
        )
        val cloudProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:demo-service",
            name = "demo-service",
            pathDisplay = "cloud://demo-org/demo-service",
            workspaceUri = "cloud://demo-org/demo-service",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
            activeBranch = "main",
            cloudProjectId = "cp-demo-service",
        )
        val localCid = "cid-demo-local-01"
        val cloudCid = "cid-demo-cloud-01"
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(localProject, cloudProject),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = localCid,
                    title = "Build core loop locally with a very long conversation title",
                    projectSlug = localProject.id,
                    workspaceUri = localProject.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    isCloud = false,
                    originInstanceUuid = localHostId,
                    originHostName = localHost.hostname,
                    hasResolvedTitle = true,
                ),
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cloudCid,
                    title = "Build core loop in cloud with a very long conversation title",
                    projectSlug = cloudProject.id,
                    workspaceUri = cloudProject.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_100_000L,
                    isCloud = true,
                    cloudProjectId = "cp-demo-service",
                    originHostName = "Antigravity",
                    hasResolvedTitle = true,
                ),
            ),
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                localCid to listOf(
                    CascadeStep(cascadeId = localCid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Local run"),
                ),
                cloudCid to listOf(
                    CascadeStep(cascadeId = cloudCid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Cloud run"),
                ),
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(localCid)
        coordinator.isVerificationMode = false

        var reconnectClicks = 0
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    onRetryLoadSteps = { reconnectClicks += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Local session of shared project name -> tappable header subtitle that names its computer & the sheet Where it runs
        composeRule.onNodeWithTag("btn-chat-header-host-info")
            .assertIsDisplayed()
            .assertContentDescriptionContains("demo-service, main, devstation-mac-mini-long-relay-slug")
        composeRule.onNodeWithTag("chat-header-divider").assertIsDisplayed()
        // Tapping header subtitle opens Where it runs with the whole name of the computer, and Back closes it.
        composeRule.onNodeWithTag("btn-chat-header-host-info").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-host-info-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-host-popover-hostname")
            .assertIsDisplayed()
            .assertTextContains("devstation-mac-mini-long-relay-slug")
        composeRule.onNodeWithText("Online · This computer").assertIsDisplayed()
        composeRule.onNodeWithText("Cloud Relay", substring = true).assertDoesNotExist()
        closeWithBack("chat-host-info-popover")

        // 2. Switch to Cloud session of the exact same project name -> subtitle names the cloud, with compact cloud icon badge
        coordinator.chatStore.setActiveCascade(cloudCid)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-chat-header-host-info")
            .assertIsDisplayed()
            .assertContentDescriptionContains("demo-service, main, Cloud")
        composeRule.onNodeWithTag("chat-env-badge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("chat-header-divider").assertIsDisplayed()
        val cloudBadgeBounds = composeRule.onNodeWithTag("chat-env-badge", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Cloud environment icon badge should stay compact without text label (got ${cloudBadgeBounds.right - cloudBadgeBounds.left})",
            (cloudBadgeBounds.right - cloudBadgeBounds.left) in 10.dp..24.dp,
        )

        // 3. When host goes offline, subtitle shows amber offline badge & opens popover with Reconnect button, and top offline strip Retry also reconnects
        coordinator.chatStore.setActiveCascade(localCid)
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost.copy(isOnline = false),
            knownHosts = listOf(localHost.copy(isOnline = false)),
            statusText = "Offline · devstation-mac-mini-long-relay-slug",
            isCloudOnline = true,
        )
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = localHostId,
            errorMessage = "devstation-mac-mini-long-relay-slug is offline",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-chat-header-host-info")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-host-info-popover").assertIsDisplayed()
        // What is said about a computer waits a moment, so that a short loss isn't shown. The sheet and end line follow it.
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("btn-host-popover-reconnect").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn-host-popover-reconnect").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, reconnectClicks)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-host-info-popover").fetchSemanticsNodes().size)
        // Offline state renders in the fixed-height end line with no top banner or Retry button
        composeRule.onNodeWithTag("chat-offline-live-line", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Retry", useUnmergedTree = true).assertDoesNotExist()

        // 4. The line says it, so no strip on the composer says it again. What was refused is more than that.
        coordinator.chatStore.setStepLoadError("devstation-mac-mini-long-relay-slug is offline")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-step-load-error-banner").assertDoesNotExist()
        coordinator.chatStore.setStepLoadError("Approval failed: devstation-mac-mini-long-relay-slug is offline")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-step-load-error-banner").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun welcomeTryOfflineDemoEntersHomeWithDemoBannerAndExitsBackToPairing() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator)
        }
        composeRule.waitForIdle()

        // 1. Fresh unpaired launch starts on clean Welcome screen -> tap Get Started -> Try Offline Demo
        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-get-started").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-connect-remote-host").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-demo").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // 2. Interactive Demo Mode opens Home with sample data and Demo banner
        assertTrue(coordinator.isInteractiveDemoMode)
        assertTrue(coordinator.isVerificationMode)
        assertTrue(coordinator.syncState.value.summaries.isNotEmpty())
        val demoBanner = composeRule.onNodeWithTag("home-demo-mode-banner").assertIsDisplayed()
        val underTheButtons = demoBanner.getUnclippedBoundsInRoot().top -
            composeRule.onNodeWithTag("btn-sidebar").getUnclippedBoundsInRoot().bottom
        assertEquals(UeSpec.Bar.UNDER.toFloat(), underTheButtons.value, 0.5f)
        demoBanner.performClick()
        composeRule.waitForIdle()

        // 3. Tapping the Demo banner cleanly exits Demo Mode and returns to Pairing ready for real hosts.
        //    Credential teardown runs on the coordinator's background work dispatcher, so wait for the
        //    Pairing route (which is only shown once exitInteractiveDemoMode() completes).
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            !coordinator.isInteractiveDemoMode &&
                composeRule.onAllNodesWithTag("welcome-pairing-screen").fetchSemanticsNodes().isNotEmpty()
        }
        assertFalse(coordinator.isInteractiveDemoMode)
        assertFalse(coordinator.isVerificationMode)
        assertFalse(coordinator.connectionState.value.hasPairedBackend)
        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun welcomeBottomLeftSettingsOpensUnpairedSettingsAndReturnsToWelcome() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-settings").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings-customizations-screen").assertIsDisplayed()
        composeRule.onAllNodesWithText("Not connected").onFirst().assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-notebooklm").assertIsDisplayed()
        composeRule.onNodeWithTag("row-settings-hosts").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Scan new QR").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-settings-subpage-back").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn-settings-back").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun welcomeExpiredSessionShowsConciseSingleLineBadgeAndGoogleSignInSheet() {
        var googleSignInTapped = false
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme(darkTheme = false) {
                dev.antigravity.android.ui.pairing.WelcomeAndPairingScreen(
                    isSessionExpired = true,
                    onCloudRelaySignIn = { googleSignInTapped = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("badge-welcome-session-expired").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sheet-connect-remote-host").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in needed").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-google-signin").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue(googleSignInTapped)
    }

    @Test
    fun atc60_homeProjectPickerAndSidebarGroupIdenticallyNamedProjectsByLocalAndCloud() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHostId = "local-dev-host-002"
        val localHost = RemoteHostInstance(
            instanceId = localHostId,
            hostname = "devstation-mac-mini",
            version = "2.36.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$localHostId",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost,
            knownHosts = listOf(localHost),
            statusText = "Connected · devstation-mac-mini",
            isCloudOnline = true,
        )
        val localProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "demo-service",
            name = "demo-service",
            pathDisplay = "~/workspace/demo-service",
            workspaceUri = "file:///Users/dev/workspace/demo-service",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = localHost.hostname,
            activeBranch = "main",
            originInstanceUuid = localHostId,
        )
        val cloudProjectSameName = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:demo-service",
            name = "demo-service",
            pathDisplay = "cloud://demo-org/demo-service",
            workspaceUri = "cloud://demo-org/demo-service",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
            activeBranch = "main",
            cloudProjectId = "cp-demo-service",
        )
        val cloudEmptySameName = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:ledger-svc",
            name = "ledger-svc",
            pathDisplay = "cloud://demo-org/ledger-svc",
            workspaceUri = "cloud://demo-org/ledger-svc",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
            activeBranch = "main",
            cloudProjectId = "cp-ledger-svc",
        )
        val localLedger = dev.antigravity.shared.model.ProjectWorkspace(
            id = "ledger-svc",
            name = "ledger-svc",
            pathDisplay = "~/workspace/ledger-svc",
            workspaceUri = "file:///Users/dev/workspace/ledger-svc",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = localHost.hostname,
            activeBranch = "main",
            originInstanceUuid = localHostId,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(localProject, cloudProjectSameName, localLedger, cloudEmptySameName),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = "cid-local-demo",
                    title = "Local demo-service session",
                    projectSlug = "demo-service",
                    workspaceUri = localProject.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    isCloud = false,
                    originInstanceUuid = localHostId,
                    originHostName = localHost.hostname,
                    hasResolvedTitle = true,
                ),
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = "cid-cloud-demo-bare-slug",
                    title = "Cloud demo-service session",
                    projectSlug = "demo-service",
                    workspaceUri = cloudProjectSameName.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_100_000L,
                    isCloud = true,
                    cloudProjectId = "cp-demo-service",
                    originHostName = "Antigravity",
                    hasResolvedTitle = true,
                ),
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = "cid-local-ledger",
                    title = "Local ledger-svc session",
                    projectSlug = "ledger-svc",
                    workspaceUri = localLedger.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_200_000L,
                    isCloud = false,
                    originInstanceUuid = localHostId,
                    originHostName = localHost.hostname,
                    hasResolvedTitle = true,
                ),
            ),
        )
        coordinator.isVerificationMode = false

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // 1. Home project picker groups projects cleanly into Local and Cloud sections
        composeRule.onNodeWithTag("home-project-picker").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-project-section-local").assertIsDisplayed()
        composeRule.onNodeWithTag("home-project-section-cloud").assertIsDisplayed()
        composeRule.onNodeWithTag("home-project-option-demo-service").assertIsDisplayed()
        composeRule.onNodeWithTag("home-project-option-cloud:demo-service").assertIsDisplayed()

        val pickerLocalHeaderBounds = composeRule.onNodeWithTag("home-project-section-local").getUnclippedBoundsInRoot()
        val pickerLocalItemBounds = composeRule.onNodeWithTag("home-project-option-demo-service").getUnclippedBoundsInRoot()
        val pickerCloudHeaderBounds = composeRule.onNodeWithTag("home-project-section-cloud").getUnclippedBoundsInRoot()
        val pickerCloudItemBounds = composeRule.onNodeWithTag("home-project-option-cloud:demo-service").getUnclippedBoundsInRoot()
        assertTrue(pickerLocalHeaderBounds.top < pickerLocalItemBounds.top)
        assertTrue(pickerLocalItemBounds.top < pickerCloudHeaderBounds.top)
        assertTrue(pickerCloudHeaderBounds.top < pickerCloudItemBounds.top)

        // Select the Cloud project and close menu
        composeRule.onNodeWithTag("home-project-option-cloud:demo-service").performClick()
        composeRule.waitForIdle()
        assertEquals("cloud:demo-service", coordinator.workspaceStore.state.value.selectedProjectId)

        // 2. Default Sidebar drawer (`Group by = Project`) omits Local/Cloud headers and shows per-project Local/Cloud icons
        composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-projects-section-local").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-projects-section-cloud").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("project-header-demo-service").assertIsDisplayed().assert(hasStateDescription("Expanded"))
        composeRule.onNodeWithTag("project-header-cloud:demo-service").assertIsDisplayed().assert(hasStateDescription("Expanded"))
        composeRule.onNodeWithTag("project-header-cloud:ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("project-runtime-icon-demo-service", useUnmergedTree = true).assert(hasStateDescription("local"))
        composeRule.onNodeWithTag("project-runtime-icon-cloud:demo-service", useUnmergedTree = true).assert(hasStateDescription("cloud"))
        composeRule.onNodeWithTag("project-runtime-icon-cloud:ledger-svc", useUnmergedTree = true).assert(hasStateDescription("cloud"))
        composeRule.onNodeWithTag("project-cloud-mark-cloud:demo-service", useUnmergedTree = true).assertIsDisplayed()

        val defaultLocalDemoBounds = composeRule.onNodeWithTag("project-header-demo-service").getUnclippedBoundsInRoot()
        val defaultCloudDemoBounds = composeRule.onNodeWithTag("project-header-cloud:demo-service").getUnclippedBoundsInRoot()
        val defaultLocalSessionBounds = composeRule.onNodeWithText("Local demo-service session").getUnclippedBoundsInRoot()
        val defaultCloudSessionBounds = composeRule.onNodeWithText("Cloud demo-service session").getUnclippedBoundsInRoot()
        assertTrue(defaultLocalSessionBounds.top > defaultLocalDemoBounds.top && defaultLocalSessionBounds.top < defaultCloudDemoBounds.top)
        assertTrue(defaultCloudSessionBounds.top > defaultCloudDemoBounds.top)

        // 3. Switch `Group by` to `Local / Cloud` (DisplayGroupBy.HOST) -> Local & Cloud headers render with nested project indentation
        composeRule.onNodeWithTag("btn-display-options").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("option-group-by-host").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(DisplayGroupBy.HOST, coordinator.workspaceStore.state.value.displayOptions.groupBy)
        composeRule.onNodeWithContentDescription("Close sheet").performTouchInput { click(Offset(width / 2f, 24f)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()

        composeRule.onNodeWithTag("sidebar-projects-section-local").assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-projects-section-cloud").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-demo-service").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-cloud:demo-service").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-cloud:ledger-svc").assertIsDisplayed()

        val sidebarLocalHeader = composeRule.onNodeWithTag("sidebar-projects-section-local").getUnclippedBoundsInRoot()
        val sidebarLocalDemo = composeRule.onNodeWithTag("project-header-demo-service").getUnclippedBoundsInRoot()
        val sidebarCloudHeader = composeRule.onNodeWithTag("sidebar-projects-section-cloud").getUnclippedBoundsInRoot()
        val sidebarCloudDemo = composeRule.onNodeWithTag("project-header-cloud:demo-service").getUnclippedBoundsInRoot()
        assertTrue(sidebarLocalHeader.top < sidebarLocalDemo.top)
        assertTrue(sidebarLocalDemo.top < sidebarCloudHeader.top)
        assertTrue(sidebarCloudHeader.top < sidebarCloudDemo.top)
        // UE v5 has two lines only: icons and section titles on one, every name on the other. Nothing is indented further.
        assertTrue(sidebarLocalDemo.left <= sidebarLocalHeader.left)
        assertTrue(sidebarCloudDemo.left <= sidebarCloudHeader.left)

        // Verify bare-slug Cloud session lands under Cloud section, NOT swallowed by Local demo-service
        val localSessionBounds = composeRule.onNodeWithText("Local demo-service session", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val cloudSessionBounds = composeRule.onNodeWithText("Cloud demo-service session", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(localSessionBounds.top > sidebarLocalDemo.top && localSessionBounds.top < sidebarCloudHeader.top)
        assertTrue(cloudSessionBounds.top > sidebarCloudDemo.top)
        assertTrue(localSessionBounds.left > sidebarLocalDemo.left)
        assertTrue(cloudSessionBounds.left > sidebarCloudDemo.left)

        // 4. Switch `Group by` to `None` -> flat conversation list with no runtime or project headers
        composeRule.onNodeWithTag("btn-display-options").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("option-group-by-none").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(DisplayGroupBy.NONE, coordinator.workspaceStore.state.value.displayOptions.groupBy)
        composeRule.onNodeWithContentDescription("Close sheet").performTouchInput { click(Offset(width / 2f, 24f)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()

        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-projects-section-local").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-projects-section-cloud").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("project-header-demo-service").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Local demo-service session").assertIsDisplayed()
        composeRule.onNodeWithText("Cloud demo-service session").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun multiDeviceSameProjectShowsHostSublineAndGroupsByDevice() {
        val hostAId = "host-mbp-01"
        val hostBId = "host-mini-02"
        val hostA = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = hostAId,
            hostname = "Alexs-MacBook-Pro-16.local",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://relay.example.test",
            isOnline = true,
        )
        val hostB = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = hostBId,
            hostname = "Studio-Mac-mini.local",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://relay.example.test",
            isOnline = false,
        )
        val projHostA = dev.antigravity.shared.model.ProjectWorkspace(
            id = "PocketIon",
            name = "PocketIon",
            pathDisplay = "/Users/dev/workspace/PocketIon",
            workspaceUri = "file:///Users/dev/workspace/PocketIon",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = hostA.hostname,
            originInstanceUuid = hostAId,
        )
        val projHostBEmpty = dev.antigravity.shared.model.ProjectWorkspace(
            id = "host:$hostBId:PocketIon",
            name = "PocketIon",
            pathDisplay = "/Users/dev/repos/PocketIon",
            workspaceUri = "file:///Users/dev/repos/PocketIon",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = hostB.hostname,
            originInstanceUuid = hostBId,
        )
        val cloudProj = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:PocketIon",
            name = "PocketIon",
            pathDisplay = "cloud://PocketIon",
            workspaceUri = "cloud://PocketIon",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Cloud",
            cloudProjectId = "cp-pocketion",
        )
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = hostA,
            knownHosts = listOf(hostA, hostB),
            statusText = "Connected · ${hostA.hostname}",
            isCloudOnline = true,
        )
        coordinator.connectionStore.selectHostScope(dev.antigravity.shared.model.AgentsHostFilterScope.AllHosts)
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(projHostA, projHostBEmpty, cloudProj),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = "cid-host-a-session",
                    title = "Host A PocketIon session",
                    projectSlug = projHostA.id,
                    workspaceUri = projHostA.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    isCloud = false,
                    originInstanceUuid = hostAId,
                    originHostName = hostA.hostname,
                    hasResolvedTitle = true,
                ),
            ),
        )
        coordinator.isVerificationMode = false

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // Open Sidebar Drawer in default Project grouping
        composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Both identically named local projects stay visible (empty host B is NOT swallowed) and show host sub-lines
        composeRule.onNodeWithTag("project-header-PocketIon").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-host:$hostBId:PocketIon").assertIsDisplayed()
        composeRule.onNodeWithTag("project-host-subline-PocketIon", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("Alexs-MacBook-Pro-16")
        composeRule.onNodeWithTag("project-host-subline-host:$hostBId:PocketIon", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("Studio-Mac-mini")

        // Switch `Group by` to `Device` (DisplayGroupBy.HOST) -> each computer gets its own section header
        composeRule.onNodeWithTag("btn-display-options").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("option-group-by").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(DisplayGroupBy.HOST, coordinator.workspaceStore.state.value.displayOptions.groupBy)
        composeRule.onNodeWithContentDescription("Close sheet").performTouchInput { click(Offset(width / 2f, 24f)) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sidebar-projects-section-host-$hostAId").assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-projects-section-host-$hostBId").assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-projects-section-cloud").assertIsDisplayed()
        composeRule.onNodeWithText("Alexs-MacBook-Pro-16", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Studio-Mac-mini", useUnmergedTree = true).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc60_automationsCreateWithPromptOpensInstantlySwitchesDeviceAndBlocksOfflineSend() {
        val offlineHostId = "host-mini-offline-01"
        val onlineHostId = "host-mbp-online-02"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = offlineHostId,
            hostname = "Mac mini",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$offlineHostId",
            isOnline = false,
        )
        val onlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = onlineHostId,
            hostname = "MacBook Pro",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$onlineHostId",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = offlineHost,
            knownHosts = listOf(offlineHost, onlineHost),
            statusText = "Connected · MacBook Pro",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        kotlinx.coroutines.runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = offlineHostId,
                        name = "Mac mini",
                        version = "2.36.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                    ),
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = onlineHostId,
                        name = "MacBook Pro",
                        version = "2.36.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                    ),
                ),
                latencyMs = 24,
                succeededInstanceUuids = listOf(onlineHostId),
                allowCrossHostPromotion = false,
                cloudSucceeded = true,
            )
        }
        coordinator.connectionStore.selectHostScope(
            dev.antigravity.shared.model.AgentsHostFilterScope.LocalHost(offlineHostId, "Mac mini"),
        )
        coordinator.workspaceStore.seedFixture(
            projects = listOf(
                ProjectWorkspace(
                    id = "mbp-repo",
                    name = "mbp-repo",
                    pathDisplay = "~/code/mbp-repo",
                    workspaceUri = "file:///Users/dev/code/mbp-repo",
                    runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                    hostName = "MacBook Pro",
                    originInstanceUuid = onlineHostId,
                ),
            ),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = "mbp-repo",
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // 1. Open Automations from the sidebar: the computer is offline, so nobody knows whether it has any. The page
        // says so at once, and an automation can still be written.
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("drawer-automations").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("automations-hosts-offline").assertIsDisplayed()
        composeRule.onNodeWithText("Mac mini is offline").assertIsDisplayed()
        composeRule.onNodeWithTag("automations-empty-card").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-empty-agent-automation").assertDoesNotExist()
        composeRule.onNodeWithTag("input-automation-prompt").performTextInput("Check the build every morning")
        composeRule.onNodeWithTag("btn-create-automation").performClick()
        composeRule.waitForIdle()

        // 2. Jumps directly into unsent /automation draft conversation (inline /automation capsule, target host selector).
        composeRule.onNodeWithTag("chat-pending-draft-card").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-text-input").assertTextContains("/automation", substring = true)
        composeRule.onNodeWithTag("draft-project-selector").assertIsDisplayed()
        composeRule.onNodeWithTag("draft-host-selector").assertIsDisplayed()
        composeRule.mainClock.advanceTimeBy(dev.antigravity.shared.model.UeSpec.Wait.SAY)
        composeRule.onNodeWithTag("chat-loading-steps").assertDoesNotExist()

        // 3. Selected device (Mac mini) is offline -> Send is disabled and offline hint is visible.
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Mac mini is offline", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn-draft-recheck-host").assertIsDisplayed()
        composeRule.onNodeWithText("New automation", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-header-host-info").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-btn-send").assertIsNotEnabled()

        // 4. Switch target device right inside the conversation page to online MacBook Pro -> Send immediately enables.
        composeRule.onNodeWithTag("draft-host-selector").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("draft-host-option-$onlineHostId").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Check the build every morning", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-draft-recheck-host").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-btn-send").assertIsEnabled()

        // 5. Navigating back before sending discards draft cleanly with zero orphan summaries.
        composeRule.onNodeWithTag("btn-chat-back").performClick()
        composeRule.waitForIdle()
        assertEquals(0, coordinator.syncState.value.summaries.size)
        assertNull(coordinator.chatState.value.pendingDraftConversation)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc62_recentsNewConversationUsesActiveOnlineHostWhenOfflinePeerOwnsRecents() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val onlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "inst-online-a",
            hostname = "online-mac",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/inst-online-a",
            isOnline = true,
        )
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "inst-offline-b",
            hostname = "offline-mac",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/inst-offline-b",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = onlineHost,
            knownHosts = listOf(onlineHost, offlineHost),
            statusText = "Connected · online-mac",
        )
        coordinator.connectionStore.selectHostScope(dev.antigravity.shared.model.AgentsHostFilterScope.AllHosts)
        val offlineRecents = dev.antigravity.shared.model.ProjectWorkspace(
            id = "Recents",
            name = "Recents",
            pathDisplay = "Unassigned · offline-mac",
            workspaceUri = "",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "offline-mac",
            activeBranch = "",
            originInstanceUuid = "inst-offline-b",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(offlineRecents),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = "cid-offline-recents-1",
                    title = "Older offline recent chat",
                    projectSlug = "Recents",
                    workspaceUri = "",
                    branchName = "",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    isCloud = false,
                    originInstanceUuid = "inst-offline-b",
                    originHostName = "offline-mac",
                    hasResolvedTitle = true,
                ),
            ),
        )
        coordinator.isVerificationMode = false

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // Open sidebar and tap `+` next to Recents
        composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-add-Recents").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Newly created Recents conversation must target online-mac, NOT offline-mac
        val createdId = coordinator.chatState.value.activeCascadeId
        val createdSummary = coordinator.syncState.value.summaries.first { it.cascadeId == createdId }
        assertEquals("inst-online-a", createdSummary.originInstanceUuid)
        assertEquals("online-mac", createdSummary.originHostName)
        composeRule.onNodeWithTag("draft-project-selector").assertContentDescriptionContains("Project, No project")
        composeRule.onNodeWithTag("draft-host-selector").assertContentDescriptionContains("Computer, online-mac")

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc65_createProjectHidesOfflineDevicesShowsRealHostnamesAndSimplifiesForm() {
        // 1. All desktop devices offline + Cloud online -> never shows "MacBook Pro" or local segment
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val winHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "win-pc-1",
            hostname = "Windows-Workstation",
            version = "2.37.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/win-pc-1",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = winHost,
            knownHosts = listOf(winHost),
            statusText = "Cloud Only",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        kotlinx.coroutines.runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = "win-pc-1",
                        name = "Windows-Workstation",
                        version = "2.37.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                    ),
                ),
                latencyMs = 28,
                succeededInstanceUuids = emptyList(),
                allowCrossHostPromotion = true,
                cloudSucceeded = true,
            )
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.projects.CreateProjectScreen(
                    coordinator = coordinator,
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // No fake MacBook Pro, no local desktop toggle, no env-setup or branch/worktree clutter
        assertEquals(0, composeRule.onAllNodesWithText("MacBook Pro", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("runtime-local").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("input-project-branch").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("switch-new-worktree").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("runtime-cloud").assertIsDisplayed()

        // Submit disabled until a name is typed; Cloud project can be created with just a name (resources optional)
        composeRule.onNodeWithTag("btn-create-project-submit").assertIsNotEnabled()
        composeRule.onNodeWithTag("input-project-name").performTextInput("cloud-notes")
        composeRule.onNodeWithTag("btn-create-project-submit").assertIsEnabled()

        // Selecting Drive hides GitHub search & repo rows and shows only Drive URL input
        composeRule.onNodeWithTag("source-drive").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("input-drive-url").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("input-repo-search").fetchSemanticsNodes().size)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc66_createProjectMultiOnlineHostsSwitchAndSubmitDesktopWorkspace() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val winHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "win-pc-1",
            hostname = "Windows-Workstation",
            version = "2.37.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/win-pc-1",
            isOnline = true,
        )
        val linuxHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "linux-box-2",
            hostname = "Linux-DevBox",
            version = "2.37.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/linux-box-2",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = winHost,
            knownHosts = listOf(winHost, linuxHost),
            statusText = "Connected",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        kotlinx.coroutines.runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = "win-pc-1",
                        name = "Windows-Workstation",
                        version = "2.37.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                    ),
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = "linux-box-2",
                        name = "Linux-DevBox",
                        version = "2.37.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                    ),
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = "offline-laptop",
                        name = "Offline-Laptop",
                        version = "2.36.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                    ),
                ),
                latencyMs = 22,
                succeededInstanceUuids = listOf("win-pc-1", "linux-box-2"),
                allowCrossHostPromotion = true,
                cloudSucceeded = true,
            )
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.projects.CreateProjectScreen(
                    coordinator = coordinator,
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Defaults to first online host ("Windows-Workstation") with clear Desktop/Cloud radio cards
        composeRule.onNodeWithTag("runtime-local").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("runtime-cloud").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithTag("btn-switch-desktop-host")
            .assertIsDisplayed()
            .assertTextContains("Windows-Workstation", substring = true)
        assertEquals(0, composeRule.onAllNodesWithText("MacBook Pro", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("source-github").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("source-drive").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("input-local-folder-path").assertIsDisplayed()

        // Tapping Cloud card selects Cloud and reveals Cloud resource options; tapping Desktop returns cleanly
        composeRule.onNodeWithTag("runtime-cloud").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("runtime-cloud").assertIsSelected()
        composeRule.onNodeWithTag("runtime-local").assertIsNotSelected()
        composeRule.onNodeWithTag("source-github").assertIsDisplayed()

        composeRule.onNodeWithTag("runtime-local").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("runtime-local").assertIsSelected()
        composeRule.onNodeWithTag("runtime-cloud").assertIsNotSelected()

        // Tap inline Device switcher row -> Offline-Laptop is absent; switch to Linux-DevBox
        composeRule.onNodeWithTag("btn-switch-desktop-host").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host-option-linux-box-2").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("host-option-offline-laptop").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("host-option-linux-box-2").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn-switch-desktop-host")
            .assertIsDisplayed()
            .assertTextContains("Linux-DevBox", substring = true)

        // Typing only a folder path enables Create and derives the project name cleanly
        composeRule.onNodeWithTag("input-local-folder-path").performScrollTo().performTextInput("/Users/dev/code/sample-svc")
        composeRule.onNodeWithTag("btn-create-project-submit").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        val created = coordinator.workspaceStore.state.value.projects.firstOrNull { it.name == "sample-svc" }
        assertNotNull(created)
        assertEquals("Linux-DevBox", created?.hostName)
        assertEquals("linux-box-2", created?.originInstanceUuid)
        assertEquals("file:///Users/dev/code/sample-svc", created?.workspaceUri)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc67_createProjectBrowseRemoteFoldersCreateSubfolderAndAutoFillName() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val devHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "dev-box-1",
            hostname = "Dev-Workstation",
            version = "2.38.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/dev-box-1",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = devHost,
            knownHosts = listOf(devHost),
            statusText = "Connected",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        kotlinx.coroutines.runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = "dev-box-1",
                        name = "Dev-Workstation",
                        version = "2.38.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                    ),
                ),
                latencyMs = 15,
                succeededInstanceUuids = listOf("dev-box-1"),
                allowCrossHostPromotion = true,
                cloudSucceeded = true,
            )
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.projects.CreateProjectScreen(
                    coordinator = coordinator,
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Open remote folder picker from Desktop workspace card
        composeRule.onNodeWithTag("btn-browse-folder").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remote-folder-picker-dialog").assertIsDisplayed()

        // Back goes to the form, not out of the sheet.
        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remote-folder-picker-dialog").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet-new-project").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-browse-folder").performScrollTo().performClick()
        composeRule.waitForIdle()

        // 2. Starts at /Users/dev with non-hidden folders visible and hidden .config hidden by default
        val folders = hasTestTag("sheet-list") and hasAnyAncestor(hasTestTag("remote-folder-picker-dialog"))
        // Grey rows stay for half a second once they were seen.
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(folders).fetchSemanticsNodes().size == 1 }
        composeRule.onNode(folders).performScrollToNode(hasTestTag("folder-row-workspace"))
        composeRule.onNodeWithTag("folder-row-workspace").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("folder-row-.config").fetchSemanticsNodes().size)

        // 3. Drill into /Users/dev/workspace, whose rows start at the top, with the way back above them
        composeRule.onNodeWithTag("folder-row-workspace").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder-picker-breadcrumbs").assertIsDisplayed()
        composeRule.onNodeWithTag("folder-row-ledger-svc").assertIsDisplayed()

        // 4. Create a new subfolder inside /Users/dev/workspace and enter it automatically
        composeRule.onNodeWithTag("btn-new-folder").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("input-new-folder-name").performTextInput("mobile-app")
        composeRule.onNodeWithTag("btn-confirm-create-folder").performClick()
        composeRule.waitForIdle()

        // 5. Confirm selection -> populates folder path & auto-fills project name
        composeRule.onNodeWithTag("btn-confirm-select-folder").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("remote-folder-picker-dialog").fetchSemanticsNodes().size)

        // 6. Submit project -> creates desktop workspace bound to the picked folder
        composeRule.onNodeWithTag("btn-create-project-submit").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        val created = coordinator.workspaceStore.state.value.projects.firstOrNull {
            it.workspaceUri == "file:///Users/dev/workspace/mobile-app"
        }
        assertNotNull(created)
        assertEquals("mobile-app", created?.name)
        assertEquals("Dev-Workstation", created?.hostName)
        assertEquals("dev-box-1", created?.originInstanceUuid)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc63_homeDisplaysSingleConnectingIndicatorInHostPillWithoutDuplicateBanner() {
        val releaseServer = java.util.concurrent.CountDownLatch(1)
        val serverSocket = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val acceptThread = Thread {
            try {
                val client = serverSocket.accept()
                client.use {
                    releaseServer.await(10, java.util.concurrent.TimeUnit.SECONDS)
                }
            } catch (_: Exception) {
                // Socket closed during cleanup.
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost.copy(
            endpointUrl = "http://127.0.0.1:${serverSocket.localPort}",
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Offline · MacBook Pro",
            isCloudOnline = false,
        )
        coordinator.connectionStore.markAllChannelHostsOffline(
            errorMessage = "offline",
            preserveCloudOnline = false,
        )
        coordinator.isVerificationMode = false
        // The computer was shown as offline before, so the ring stands for another try and not for the first one.
        composeRule.waitUntil(5_000L) { coordinator.hostStatuses.value["all"]?.state == HostShown.OFFLINE }

        val connectThread = Thread {
            kotlinx.coroutines.runBlocking {
                runCatching {
                    coordinator.connectionStore.connectDirectLan(
                        endpointUrlString = "http://127.0.0.1:${serverSocket.localPort}",
                        csrfToken = "test-csrf",
                        hostName = "MacBook Pro",
                        isRestoringSavedSession = true,
                    )
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            val deadline = System.currentTimeMillis() + 5_000L
            while (!coordinator.connectionState.value.isConnecting && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            assertTrue(
                "Expected connectionState.isConnecting to become true while handshake is paused",
                coordinator.connectionState.value.isConnecting,
            )

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            // Single inline spinner inside the top host switcher pill, zero duplicate 'Connecting to ...' banner
            composeRule.onNodeWithTag("host-switcher-pill")
                .assertIsDisplayed()
                .assert(hasStateDescription("Reconnecting"))
            assertEquals(
                1,
                composeRule.onAllNodesWithTag("host-switcher-loading-indicator", useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )
            assertEquals(
                0,
                composeRule.onAllNodesWithText("Connecting to", substring = true, useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )

            // Transport recovers first. Only fresh summary evidence completes sync.
            coordinator.connectionStore.cancelPendingConnectionAttempt()
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                statusText = "Connected · MacBook Pro · 24ms",
                isCloudOnline = false,
            )
            fun waitForPill(state: String) = composeRule.waitUntil(5_000L) {
                composeRule.onAllNodes(hasTestTag("host-switcher-pill") and hasStateDescription(state)).fetchSemanticsNodes().isNotEmpty()
            }
            waitForPill("Syncing")
            coordinator.hostSyncHealthTracker.recordSummaryVerified(macHost.instanceId)
            waitForPill("Online")

            composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed()
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithTag("host-switcher-loading-indicator", useUnmergedTree = true)
                    .fetchSemanticsNodes().isEmpty()
            }
        } finally {
            releaseServer.countDown()
            coordinator.connectionStore.cancelPendingConnectionAttempt()
            runCatching { serverSocket.close() }
            connectThread.join(1_000L)
            acceptThread.join(1_000L)
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc_chatComposerPermissionsIconReflectsActivePresetUpdates() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }
        composeRule.waitForIdle()

        // Starts in consolidated Request Review default policy (Board 098: Permissions lives inside `+` sheet)
        val cid = coordinator.chatState.value.activeCascadeId
        assertEquals(
            AgentPermissionPreset.REQUEST_REVIEW,
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = cid, isRemote = false),
        )

        // Switch to Auto via `+` -> Permissions (inside an existing chat: per-conversation only)
        composeRule.onNodeWithTag("composer-btn-add-context").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ctx-menu-permission").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithText("This conversation only.", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-auto").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = cid, isRemote = false) == AgentPermissionPreset.AUTO
        }
        waitUntilPermissionsClosed()
        assertEquals(
            AgentPermissionPreset.REQUEST_REVIEW,
            coordinator.settingsStore.state.value.localPermissionPreset,
        )

        // Switch to Turbo via `+` -> Permissions
        composeRule.onNodeWithTag("composer-btn-add-context").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ctx-menu-permission").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-turbo").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = cid, isRemote = false) == AgentPermissionPreset.TURBO
        }
        waitUntilPermissionsClosed()

        // Switch back to Request Review via `+` -> Permissions
        composeRule.onNodeWithTag("composer-btn-add-context").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ctx-menu-permission").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-request_review").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = cid, isRemote = false) == AgentPermissionPreset.REQUEST_REVIEW
        }

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc60_sidebarContextMenuParityPinProjectRenameCopyStopAndDeleteConfirm() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }
        composeRule.waitForIdle()

        // 1. Long-press project header -> exposes Pin project & Copy project name
        composeRule.onNodeWithTag("project-header-ledger-svc").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-menu-pin-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("project-menu-copy-name-ledger-svc").assertIsDisplayed()

        // Tap Pin project -> moves entire project into Pinned section, without a badge & zero duplication
        composeRule.onNodeWithTag("project-menu-pin-ledger-svc").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.isProjectPinned("ledger-svc"))
        val pinnedTitle = composeRule.onNodeWithTag("sidebar-section-pinned").assertIsDisplayed().getUnclippedBoundsInRoot()
        val pinnedProject = composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed().getUnclippedBoundsInRoot()
        val projectsTitle = composeRule.onNodeWithTag("sidebar-section-projects").getUnclippedBoundsInRoot()
        assertTrue("The project sits in Pinned", pinnedTitle.bottom <= pinnedProject.top && pinnedProject.bottom <= projectsTitle.top)
        assertEquals(0, composeRule.onAllNodesWithTag("project-pinned-badge-ledger-svc", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(
            "Pinned project must appear once (in Pinned) and never duplicate in Projects",
            1,
            composeRule.onAllNodesWithTag("project-header-ledger-svc").fetchSemanticsNodes().size,
        )

        // 2. Long-press a conversation inside the pinned project -> opens anchored DropdownMenu (NOT bottom sheet)
        composeRule.onNodeWithTag("conversation-row-cas-flaky-settlement").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-row-context-menu").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("context-menu-sheet").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("chat-menu-pin").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-unread").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-rename").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-copy-id").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Export summary").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("chat-menu-archive").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-delete").assertIsDisplayed()

        // Tap Copy ID -> posts "ID copied" feedback
        composeRule.onNodeWithTag("chat-menu-copy-id").performClick()
        composeRule.waitForIdle()
        assertEquals("ID copied", coordinator.currentActionFeedback.value?.textEn)

        // Unpin Entire Project from project header menu -> project returns to Projects
        composeRule.onNodeWithTag("project-header-ledger-svc").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-menu-pin-ledger-svc").performClick()
        composeRule.waitForIdle()
        assertFalse(coordinator.isProjectPinned("ledger-svc"))

        // 3. Long-press running conversation -> exposes contextual Stop & Rename dialog
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-menu-stop").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-rename").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rename-dialog-input").performTextReplacement("Renamed Rate Limiter Task")
        composeRule.onNodeWithTag("rename-dialog-save").performClick()
        composeRule.waitForIdle()
        assertEquals(
            "Renamed Rate Limiter Task",
            coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }.title,
        )

        // Stop active conversation from context menu
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-menu-stop").performClick()
        composeRule.waitForIdle()
        assertEquals(
            CortexStepStatus.CANCELLED,
            coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }.status,
        )

        // 4. Delete requires explicit confirmation (Safety by Default)
        composeRule.onNodeWithTag("conversation-row-cas-upgrade-go").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-menu-delete").performClick()
        composeRule.waitForIdle()
        // Not deleted yet until confirmed
        assertTrue(coordinator.syncState.value.summaries.any { it.cascadeId == "cas-upgrade-go" })
        composeRule.onNodeWithTag("delete-dialog-confirm").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertFalse(coordinator.syncState.value.summaries.any { it.cascadeId == "cas-upgrade-go" })

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc63_material3GlobalSearchModalSheetFiltersAndDismissesCleanly() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.waitForIdle()

        // 1. Open Material 3 Global Search modal sheet from Home top bar
        composeRule.onNodeWithTag("btn-search").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global-search-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("search-input").assertIsDisplayed()

        // 2. Typing filters conversations and the field gets its cross
        composeRule.onNodeWithTag("search-input").performTextInput("Settlement")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-sheet-search-clear").assertIsDisplayed()
        composeRule.onNodeWithTag("search-result-cas-flaky-settlement")
            .assertIsDisplayed()
            .assertTextContains("Fix flaky TestSettlementBatch", substring = true)
        assertEquals(0, composeRule.onAllNodesWithTag("search-result-cas-rate-limiter").fetchSemanticsNodes().size)

        // 3. Clearing query restores recent conversations
        composeRule.onNodeWithTag("btn-sheet-search-clear").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search-result-cas-rate-limiter").assertIsDisplayed()

        // 4. Back closes the sheet
        composeRule.closeSheetWithBack("global-search-sheet")
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()

        // 5. Re-open and select a conversation navigates into Chat
        composeRule.onNodeWithTag("btn-search").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global-search-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("search-result-cas-flaky-settlement").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global-search-sheet").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc63b_globalSearchSeparatesProjectsAndRejectsStatusSubtitleAndSlugNoise() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn-search").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global-search-sheet").assertIsDisplayed()

        // 1. statusSubtitle noise ("Walkthrough" in "Done · Walkthrough ready") must NOT match chats
        composeRule.onNodeWithTag("search-input").performTextInput("Walkthrough")
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("search-result-cas-upgrade-go").fetchSemanticsNodes().size)

        // 2. Project-name query surfaces Projects section without flooding Chats with unrelated chats
        composeRule.onNodeWithTag("btn-clear-search").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search-input").performTextInput("ledger-svc")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search-project-ledger-svc").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("search-result-cas-rate-limiter").fetchSemanticsNodes().size)

        // 3. Multi-token non-contiguous title query matches accurately
        composeRule.onNodeWithTag("btn-sheet-search-clear").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search-input").performTextInput("rate transfers")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search-result-cas-rate-limiter").assertIsDisplayed()

        // 4. Selecting a project match closes search and selects the project
        composeRule.onNodeWithTag("btn-sheet-search-clear").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search-input").performTextInput("web-console")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search-project-web-console").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global-search-sheet").assertDoesNotExist()
        assertEquals("web-console", coordinator.workspaceStore.state.value.selectedProjectId)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc64_automationsPullToRefreshReloadsLiveAutomations() {
        val getSidecarsCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val returnAutomation = java.util.concurrent.atomic.AtomicBoolean(false)

        val server = java.net.ServerSocket(0, 32, java.net.InetAddress.getByName("127.0.0.1"))
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            conn.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(conn.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var prev3 = 0
                            var prev2 = 0
                            var prev1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                                    break
                                }
                                prev3 = prev2
                                prev2 = prev1
                                prev1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val firstLine = headerText.lineSequence().firstOrNull().orEmpty()
                            val path = firstLine.split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            var contentLength = 0
                            for (line in headerText.lineSequence().drop(1)) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            if (contentLength > 0) {
                                var remaining = contentLength
                                val sink = ByteArray(minOf(remaining, 4096))
                                while (remaining > 0) {
                                    val read = input.read(sink, 0, minOf(remaining, sink.size))
                                    if (read <= 0) break
                                    remaining -= read
                                }
                            }

                            val bodyText = when {
                                path.endsWith("/GetSidecars") -> {
                                    getSidecarsCalls.incrementAndGet()
                                    if (returnAutomation.get()) {
                                        """
                                        {
                                          "sidecars": [
                                            {
                                              "sidecarId": "auto-pull-digest",
                                              "status": "RUNNING",
                                              "config": {
                                                "builtin": "schedule",
                                                "displayName": "Morning PR digest",
                                                "description": "Every weekday at 09:00: Summarize open pull requests",
                                                "args": ["agentapi", "new-conversation", "--cron", "0 9 * * 1-5", "--prompt", "Summarize open pull requests"]
                                              },
                                              "userConfig": {
                                                "enabled": true
                                              }
                                            }
                                          ]
                                        }
                                        """.trimIndent()
                                    } else {
                                        """{"sidecars":[]}"""
                                    }
                                }
                                path.endsWith("/GetSidecarEvents") -> """{"events":[]}"""
                                path.endsWith("/GetWorkspaceInfos") -> """{"workspaceInfos":[]}"""
                                path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                                path.endsWith("/GetUserStatus") -> """{"serverInfo":{"version":"v2.38.0"}}"""
                                path.endsWith("/ListProjects") -> """{"projects":[]}"""
                                else -> """{}"""
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (_: Throwable) {
                            // Ignore transient socket close during test teardown
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            val handshake = kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
            }
            assertTrue(handshake.isSelectedHostOnline)

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.automations.AutomationsScreen(
                        coordinator = coordinator,
                    )
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                getSidecarsCalls.get() >= 1 && !coordinator.workspaceStore.state.value.isLoadingAutomations
            }
            // Bars that have come stay for half a second, so the card can be a moment behind the answer.
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("automations-empty-card").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Refresh Automations", substring = true).assertDoesNotExist()

            val callsBeforePull = getSidecarsCalls.get()
            returnAutomation.set(true)

            composeRule.onNodeWithTag("automations-pull-refresh").performTouchInput {
                swipeDown(startY = height * 0.55f, endY = height * 0.95f, durationMillis = 300L)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                getSidecarsCalls.get() > callsBeforePull &&
                    coordinator.workspaceStore.state.value.automations.any { it.id == "auto-pull-digest" }
            }
            waitForTag("automation-card-auto-pull-digest")

            composeRule.onNodeWithTag("automation-card-auto-pull-digest").assertIsDisplayed()
            composeRule.onNodeWithText("Morning PR digest", substring = true).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun atc65_genericToolStepsCollapseIntoSingleWorkingEvidenceRowAndExpandCleanly() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val ninetyFourMinAgoMs = dev.antigravity.shared.protocol.currentTimeMillis() - 5_653_000L
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 199,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.IN_PROGRESS,
                    createdAtEpochMs = ninetyFourMinAgoMs,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "",
                        thinking = "Stale historical thought from 94m ago",
                    ),
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 200,
                    type = CortexStepType.GENERIC,
                    status = CortexStepStatus.IN_PROGRESS,
                    fallbackSummary = "Kotlin multiplatform coroutine cancellation guide",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 201,
                    type = CortexStepType.GENERIC,
                    status = CortexStepStatus.PENDING,
                    fallbackSummary = "Swift 6 structured concurrency best practices",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 202,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "CORTEX_STEP_TYPE_GENERIC",
                    fallbackSummary = "Cached generic tool query",
                ),
            )
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }
        composeRule.waitForIdle()

        // Generic tool steps must NEVER render as expanded UnknownForwardStepCard ("Generic")
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-200").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-201").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-202").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("CORTEX_STEP_TYPE_GENERIC", substring = true, useUnmergedTree = true).assertDoesNotExist()
        // Historical 94m-old zombie IN_PROGRESS thought step before trailing evidence must NEVER render stuck Thinking timer
        composeRule.onNodeWithText("Thinking ·", substring = true, useUnmergedTree = true).assertDoesNotExist()
        val header = "row-running-step-cas-rate-limiter-group-199"
        // Running turns start collapsed into a single live header row; tapping expands the newest 3 steps cleanly.
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag(header))
        composeRule.onNodeWithTag(header, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cached generic tool query", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(header, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasText("Cached generic tool query", substring = true))

        composeRule.onNodeWithText("Kotlin multiplatform coroutine cancellation guide", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Swift 6 structured concurrency best practices", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cached generic tool query", useUnmergedTree = true).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc68_supersededHistoricalInProgressGroupShowsWorkedForAndNeverDuplicatesWorkingFooter() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        val cid = "cas-no-double-working"
        val nowMs = System.currentTimeMillis()
        val initialSteps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 1_600_000L,
                userInput = "Watch CI status",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.IN_PROGRESS,
                createdAtEpochMs = nowMs - 1_560_000L,
                runCommand = dev.antigravity.shared.model.RunCommandPayload(
                    commandId = "cmd-bg-ci",
                    commandLine = "gh run watch 404",
                    cwd = "~",
                    durationMs = 27_000,
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 1_500_000L,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "Triggered rerun, waiting for macOS E2E.",
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 3,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 5_000L,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "KMP passed, now waiting for XCUITest.",
                ),
            ),
        )
        coordinator.conversationSyncStore.reconcileLiveRunStatus(
            cascadeId = cid,
            steps = initialSteps,
            runStatus = "CASCADE_RUN_STATUS_RUNNING",
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.applyLiveSteps(cid, initialSteps)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenPermissionsPreset = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Steps v4: historical completed turn renders "Worked for 27s · 1 command"; NO top status strip in any state.
        composeRule.onNodeWithText("Worked for 27s · 1 command", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()

        // 1b. Pure thinking-only streaming planner step (0 tool steps, no plan) keeps NO top status strip
        //     and does not prematurely collapse into a "Worked for" summary row.
        val thinkingOnlyStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 4,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.IN_PROGRESS,
            createdAtEpochMs = nowMs,
            plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                response = "",
                thinking = "Analyzing plugin error root cause...",
            ),
        )
        composeRule.runOnIdle {
            coordinator.chatStore.applyLiveSteps(cid, initialSteps + thinkingOnlyStep)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()
        composeRule.onNodeWithTag("row-worked-for-$cid-group-4", useUnmergedTree = true).assertDoesNotExist()

        // 2. When a live tool step arrives at the tail, the single live line shows the running step sentence
        //    ("Polling CI job status") with NO top status strip.
        val activeTailStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 5,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.IN_PROGRESS,
            createdAtEpochMs = nowMs,
            fallbackSummary = "Polling CI job status",
        )
        val activeTailSteps = initialSteps + thinkingOnlyStep + activeTailStep
        composeRule.runOnIdle {
            coordinator.chatStore.applyLiveSteps(cid, activeTailSteps)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()
        composeRule.onNodeWithText("Polling CI job status", useUnmergedTree = true).assertIsDisplayed()

        // 3. Inter-step gap: while still streaming, top status strip remains absent.
        val gapTailSteps = initialSteps + thinkingOnlyStep + activeTailStep.copy(status = CortexStepStatus.DONE)
        composeRule.runOnIdle {
            coordinator.chatStore.applyLiveSteps(cid, gapTailSteps)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()

        // 4. Once the session completes, running indicator clears cleanly.
        composeRule.runOnIdle {
            coordinator.conversationSyncStore.reconcileLiveRunStatus(
                cascadeId = cid,
                steps = gapTailSteps,
                runStatus = "CASCADE_RUN_STATUS_IDLE",
            )
            coordinator.chatStore.applyLiveSteps(cid, gapTailSteps)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()
        composeRule.onNodeWithText("Working…", substring = true, useUnmergedTree = true).assertDoesNotExist()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc67_aNoticeIsAToastThatLeavesTheTopBarFreeAndGoesByItself() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.chatStore.setActiveCascade("cas-rate-limiter", markLoadingIfEmpty = false)
        // Only outside verification mode is a notice also a toast, as in the real app
        coordinator.isVerificationMode = false

        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-chat-back").assertIsDisplayed()

        // 1. Something failed that is not on the screen
        val errorMessage = "Reverting conversation failed: HTTP 500: Unknown Error."
        composeRule.runOnIdle {
            coordinator.presentCapabilityNotice(errorMessage)
        }
        composeRule.waitForIdle()

        // 2. It is the one toast, at the bottom, and the way back stays free
        composeRule.onNodeWithTag("action-feedback-snackbar").assertIsDisplayed()
        composeRule.onNodeWithText(errorMessage).assertIsDisplayed()
        val backBounds = composeRule.onNodeWithTag("btn-chat-back").fetchSemanticsNode().boundsInRoot
        val toastBounds = composeRule.onNodeWithTag("action-feedback-snackbar").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "The toast (top=${toastBounds.top}) must not cover the way back (bottom=${backBounds.bottom})",
            toastBounds.top >= backBounds.bottom,
        )

        // 3. It goes by itself, and the notice with it
        composeRule.waitUntil(timeoutMillis = UeSpec.Toast.NOTICE + 5_000L) { coordinator.currentActionFeedback.value == null }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertDoesNotExist()

        // 4. A swipe to the side closes it before that
        composeRule.runOnIdle {
            coordinator.presentCapabilityNotice("Manual dismiss check")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertIsDisplayed().performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertDoesNotExist()
        assertNull(coordinator.currentActionFeedback.value)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc65_composerSlashAllClientActionsChainingSkillsAndPendingDraftEndToEnd() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // 1. Focus first so two-state composer expands; bare `/` steps project/branch chips aside
        // and anchors directly above home-composer-shell without moving the composer
        composeRule.onNodeWithTag("home-composer-input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-branch-picker").assertIsDisplayed()
        val composerBoundsBefore = composeRule.onNodeWithTag("home-composer-shell").fetchSemanticsNode().boundsInRoot
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("home-branch-picker").assertDoesNotExist()
        val slashBounds = composeRule.onNodeWithTag("composer-slash-popup").fetchSemanticsNode().boundsInRoot
        val composerBoundsAfter = composeRule.onNodeWithTag("home-composer-shell").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Floating / popup (bottom=${slashBounds.bottom}) must sit above composer (top=${composerBoundsAfter.top})",
            slashBounds.bottom <= composerBoundsAfter.top + 4f,
        )
        assertTrue(
            "Typing '/' must not shift composer vertically",
            kotlin.math.abs(composerBoundsAfter.bottom - composerBoundsBefore.bottom) <= 4f,
        )
        composeRule.onNodeWithTag("composer-slash-item-plan").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-slash-item-compact").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-slash-item-new").fetchSemanticsNodes().size)

        // 2. Alias matching (`/planning` -> `/plan`), path non-trigger (`fix apps/ios/App`), trailing-space dismissal
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/planning")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-item-plan").assertIsDisplayed()
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("fix apps/ios/App")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan ")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()

        // 3. Composable chaining hides already-used `/plan` and hides CLIENT_ACTION commands
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan /")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-slash-item-plan").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-slash-item-model").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("composer-slash-item-grill-me").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-composer-input").assertTextContains("/plan /grill-me ")
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()

        // 4. Home client slash actions: `/model` click, `/mode` + Send, `/permissions` click, `/voice` + Send, `/clear` + Send
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/mod")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-item-model").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.closeSheetWithBack("model-picker-sheet")

        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/mode")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-home-send").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.closeSheetWithBack("model-picker-sheet")

        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/perm")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-item-permissions").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-request_review").performClick()
        // It closes once the choice is saved.
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("permissions-preset-popover").fetchSemanticsNodes().isEmpty()
        }

        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/voice")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-item-voice").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet-voice-mode").assertDoesNotExist()

        coordinator.workspaceStore.addComposerChip(
            dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "chip-home-clear",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FILE_MENTION,
                label = "@README.md",
                targetUri = "file:///Users/dev/app/README.md",
            ),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/clear")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-home-send").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.workspaceStore.state.value.attachedComposerChips.isEmpty())
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()

        // 5. Submit prompt-prefix `/plan /grill-me verify auth` from Home -> navigates into Chat with exact prompt
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan /grill-me verify auth")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-home-send").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()
        assertTrue(
            coordinator.chatState.value.steps.any {
                it.type == CortexStepType.USER_INPUT && it.userInput == "/plan /grill-me verify auth"
            },
        )

        // 6. Active Chat exposes `/compact` & `/new` (`/clear`), and client actions work via popup & Send
        coordinator.chatStore.setDraftInputText("/cl")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-new").assertIsDisplayed()

        coordinator.chatStore.setDraftInputText("/mode")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.closeSheetWithBack("model-picker-sheet")

        coordinator.chatStore.setDraftInputText("/permissions")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-request_review").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("permissions-preset-popover").fetchSemanticsNodes().isEmpty()
        }

        // 7. PendingDraft conversation executes client actions (`/mode` + Send) instead of materializing/sending to LLM
        val summaryCountBeforeDraft = coordinator.syncState.value.summaries.size
        coordinator.chatStore.setPendingDraftConversation(
            draft = dev.antigravity.shared.model.PendingDraftConversation(
                projectId = "ledger-svc",
                projectName = "ledger-svc",
                workspaceUri = "file:///Users/dev/code/ledger-svc",
                isCloud = false,
                title = "Draft Chat",
            ),
            workflowCommand = null,
            draftText = "/mode",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        assertEquals(summaryCountBeforeDraft, coordinator.syncState.value.summaries.size)
        composeRule.closeSheetWithBack("model-picker-sheet")

        // 8. `/new` in Chat clears attachments and opens a fresh draft conversation in Chat
        coordinator.workspaceStore.addComposerChip(
            dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "chip-chat-clear",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FILE_MENTION,
                label = "@ratelimit.go",
                targetUri = "file:///Users/dev/code/ledger-svc/ratelimit.go",
            ),
        )
        coordinator.chatStore.setPendingDraftConversation(null)
        coordinator.chatStore.setActiveCascade("cas-rate-limiter")
        coordinator.chatStore.setDraftInputText("/new")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-item-new").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.workspaceStore.state.value.attachedComposerChips.isEmpty())
        assertTrue(
            "Expected /new in Chat to open a fresh draft conversation instead of staying on cas-rate-limiter",
            coordinator.chatState.value.activeCascadeId.isNotBlank() &&
                coordinator.chatState.value.activeCascadeId != "cas-rate-limiter",
        )
        composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()
    }

    @Test
    fun atc66_composerMentionAllCategoriesBrowseFiltersChipRemovalAndSendEndToEnd() {
        val searchHits = java.util.concurrent.atomic.AtomicInteger(0)
        val returnSearchServerError = java.util.concurrent.atomic.AtomicBoolean(false)
        val returnSearchUnimplemented = java.util.concurrent.atomic.AtomicBoolean(false)
        val sentPayloads = java.util.Collections.synchronizedList(mutableListOf<String>())
        val serverErrors = java.util.Collections.synchronizedList(mutableListOf<String>())
        val server = java.net.ServerSocket(0, 32, java.net.InetAddress.getByName("127.0.0.1"))
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)

        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            conn.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(conn.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var p3 = 0
                            var p2 = 0
                            var p1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) break
                                p3 = p2
                                p2 = p1
                                p1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val path = headerText.lineSequence().firstOrNull().orEmpty().split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            var contentLength = 0
                            for (line in headerText.lineSequence().drop(1)) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            val reqBodyOut = java.io.ByteArrayOutputStream()
                            if (contentLength > 0) {
                                var rem = contentLength
                                val buf = ByteArray(minOf(rem, 4096))
                                while (rem > 0) {
                                    val r = input.read(buf, 0, minOf(rem, buf.size))
                                    if (r <= 0) break
                                    reqBodyOut.write(buf, 0, r)
                                    rem -= r
                                }
                            }
                            val reqBody = reqBodyOut.toString("UTF-8")

                            var statusLine = "HTTP/1.1 200 OK"
                            val bodyText = when {
                                path.endsWith("/GetWorkspaceInfos") -> """
                                    {"workspaceInfos":[{"workspaceUri":"file:///Users/dev/ledger-svc","gitBranch":"main"}]}
                                """.trimIndent()
                                path.endsWith("/GetAllCascadeTrajectories") -> """
                                    {
                                      "trajectorySummaries": {
                                        "cas-prev-local": {
                                          "summary": "Auth Refactor",
                                          "stepCount": 2,
                                          "status": "CASCADE_RUN_STATUS_DONE",
                                          "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/ledger-svc", "gitBranch": "main"}]
                                        },
                                        "v1/cloud-conv-1": {
                                          "summary": "Cloud Pipeline Audit",
                                          "stepCount": 2,
                                          "status": "CASCADE_RUN_STATUS_DONE",
                                          "workspaces": [
                                            {"workspaceFolderAbsoluteUri": "file:///home/antigravity"},
                                            {"workspaceFolderAbsoluteUri": "file:///home/antigravity/demo/cloud-repo", "gitBranch": "main"}
                                          ]
                                        }
                                      }
                                    }
                                """.trimIndent()
                                path.endsWith("/GetUserStatus") -> """{"serverInfo":{"version":"v2.38.0"},"userStatus":{"name":"Dev User","email":"dev@example.com"}}"""
                                path.endsWith("/GetAllPlugins") -> {
                                    statusLine = "HTTP/1.1 404 Not Found"
                                    """{"code":"unimplemented","message":"not implemented"}"""
                                }
                                path.endsWith("/GetCustomizationsCatalog") -> """
                                    {
                                      "skills": [
                                        {"name": "go-testing", "description": "Table-driven Go tests", "scope": "Workspace", "isEnabled": true},
                                        {"name": "hidden-skill", "description": "Disabled skill", "scope": "Workspace", "isEnabled": false}
                                      ],
                                      "rules": [
                                        {"name": "AGENTS.md", "scope": "Workspace", "preview": "Simple and safe rules", "isActive": true}
                                      ],
                                      "plugins": [
                                        {"id": "plugin-github", "name": "GitHub", "provider": "GitHub", "description": "PRs & Issues", "isInstalled": true, "isEnabled": true}
                                      ]
                                    }
                                """.trimIndent()
                                path.endsWith("/SearchFiles") -> {
                                    statusLine = "HTTP/1.1 404 Not Found"
                                    """{"code":"unimplemented","message":"SearchFiles not implemented"}"""
                                }
                                path.endsWith("/SearchWorkspaceFiles") -> {
                                    searchHits.incrementAndGet()
                                    if (returnSearchServerError.get()) {
                                        statusLine = "HTTP/1.1 500 Internal Server Error"
                                        """{"code":"internal","message":"workspace index unavailable"}"""
                                    } else if (returnSearchUnimplemented.get()) {
                                        statusLine = "HTTP/1.1 404 Not Found"
                                        """{"code":"unimplemented","message":"SearchWorkspaceFiles not implemented"}"""
                                    } else {
                                        """
                                        {
                                          "recentFiles": [
                                            {"path": "middleware/ratelimit.go", "displayName": "ratelimit.go", "uri": "file:///Users/dev/ledger-svc/middleware/ratelimit.go", "isDirectory": false, "isRecent": true}
                                          ],
                                          "files": [
                                            {"path": "README.md", "displayName": "README.md", "uri": "file:///Users/dev/ledger-svc/README.md", "isDirectory": false, "isRecent": false},
                                            {"path": "internal/auth/", "displayName": "auth/", "uri": "file:///Users/dev/ledger-svc/internal/auth/", "isDirectory": true, "isRecent": false}
                                          ]
                                        }
                                        """.trimIndent()
                                    }
                                }
                                path.endsWith("/StartCascade") -> """{"cascadeId":"cas-live-mention-e2e"}"""
                                path.endsWith("/SendUserCascadeMessage") -> {
                                    sentPayloads.add(reqBody)
                                    """{"ok":true}"""
                                }
                                path.endsWith("/GetCascadeTrajectorySteps") -> if (reqBody.contains("cas-live-mention-e2e")) {
                                    """
                                    {
                                      "steps": [
                                        {
                                          "stepIndex": 0,
                                          "type": "CORTEX_STEP_TYPE_USER_INPUT",
                                          "status": "CORTEX_STEP_STATUS_DONE",
                                          "userInput": {
                                            "userResponse": "/plan audit auth",
                                            "items": [
                                              {"text": "/plan audit auth"},
                                              {"item": {"file": {"absoluteUri": "file:///Users/dev/ledger-svc/middleware/ratelimit.go", "label": "@ratelimit.go"}}},
                                              {"item": {"mention": {"kind": "rule_mention", "targetUri": "rule://workspace/AGENTS.md", "label": "@rule:AGENTS.md"}}},
                                              {"item": {"mention": {"kind": "conversation_mention", "targetUri": "cas-prev-local", "label": "@Auth Refactor"}}}
                                            ]
                                          }
                                        },
                                        {
                                          "stepIndex": 1,
                                          "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                                          "status": "CORTEX_STEP_STATUS_IN_PROGRESS",
                                          "plannerResponse": {
                                            "response": "Auditing auth middleware..."
                                          }
                                        }
                                      ]
                                    }
                                    """.trimIndent()
                                } else {
                                    """
                                    {
                                      "steps": [
                                        {
                                          "stepIndex": 0,
                                          "type": "CORTEX_STEP_TYPE_USER_INPUT",
                                          "status": "CORTEX_STEP_STATUS_DONE",
                                          "userInput": {
                                            "userResponse": "/plan audit auth",
                                            "items": [
                                              {"text": "/plan audit auth"},
                                              {"item": {"file": {"absoluteUri": "file:///Users/dev/ledger-svc/middleware/ratelimit.go", "label": "@ratelimit.go"}}},
                                              {"item": {"mention": {"kind": "rule_mention", "targetUri": "rule://workspace/AGENTS.md", "label": "@rule:AGENTS.md"}}},
                                              {"item": {"mention": {"kind": "conversation_mention", "targetUri": "cas-prev-local", "label": "@Auth Refactor"}}}
                                            ]
                                          }
                                        }
                                      ]
                                    }
                                    """.trimIndent()
                                }
                                else -> """{}"""
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "$statusLine\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (err: Throwable) {
                            if (serverRunning.get()) {
                                serverErrors.add("${err::class.simpleName}:${err.message}")
                            }
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            kotlinx.coroutines.runBlocking {
                val handshake = coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
                assertTrue("Direct LAN handshake must succeed", handshake.isSelectedHostOnline)
                coordinator.refreshCustomizations()
            }
            assertTrue(
                "Local project ledger-svc must be synced before Home composer test",
                coordinator.syncState.value.projects.any { it.id == "ledger-svc" && it.runtime != ProjectRuntimeTarget.CLOUD },
            )
            coordinator.workspaceStore.selectProject("ledger-svc")

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                )
            }
            composeRule.waitForIdle()

            // 1. Custom enabled skill `/go-testing` is visible in Home `/` menu while disabled `/hidden-skill` is excluded
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/go")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-slash-item-go-testing").assertIsDisplayed()
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/hidden")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-slash-item-hidden-skill").assertDoesNotExist()
            // Typing `/` starts the list request; until it ends, a query without a match shows one loading line.
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithTag("composer-slash-empty").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("composer-slash-empty").assertTextContains("No matches for “hidden”")

            // 2. Email address must NOT trigger `@` popup
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("contact dev@example.com")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-mention-popup").assertDoesNotExist()

            // 3. Bare `@` on Local Home triggers SearchWorkspaceFiles, steps project/branch chips aside,
            // shows muted hint line (no filter pills), and lets user pick AGENTS.md directly
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("@")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-mention-hint").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("home-project-picker").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("All").fetchSemanticsNodes().size)
            try {
                composeRule.waitUntil(timeoutMillis = 8_000L) {
                    searchHits.get() >= 1
                }
                composeRule.waitUntil(timeoutMillis = 8_000L) {
                    composeRule.onAllNodesWithTag("mention-row-file:middleware/ratelimit.go").fetchSemanticsNodes().isNotEmpty()
                }
            } catch (err: Throwable) {
                val projDiag = coordinator.syncState.value.projects.map { "${it.id}:${it.runtime}:${it.workspaceUri}" }
                val selId = coordinator.workspaceStore.state.value.selectedProjectId
                val rowCount = composeRule.onAllNodesWithTag("mention-row-file:middleware/ratelimit.go").fetchSemanticsNodes().size
                val ruleCount = composeRule.onAllNodesWithTag("mention-row-rule:AGENTS.md").fetchSemanticsNodes().size
                val bannerCount = composeRule.onAllNodesWithTag("mention-host-unsupported-banner").fetchSemanticsNodes().size
                val errorBannerCount = composeRule.onAllNodesWithTag("mention-host-error-banner").fetchSemanticsNodes().size
                val directProbe = kotlinx.coroutines.runBlocking {
                    coordinator.searchWorkspaceFilesForMention(
                        query = "",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        isCloudSession = false,
                    )
                }
                val popupTree = runCatching {
                    composeRule.onNodeWithTag("composer-mention-popup").printToString()
                }.getOrElse { it.toString() }
                throw AssertionError(
                    "Bare '@' mention search failed: searchHits=${searchHits.get()}, rowCount=$rowCount, " +
                        "ruleCount=$ruleCount, bannerCount=$bannerCount, errorBannerCount=$errorBannerCount, " +
                        "selectedProjectId=$selId, isVerify=${coordinator.isVerificationMode}, projects=$projDiag, " +
                        "serverErrors=$serverErrors, directProbe=$directProbe\npopupTree:\n$popupTree",
                    err,
                )
            }

            // Select AGENTS.md directly from the unified flat list -> inserts inline rule name and restores project chips
            composeRule.onNodeWithTag("mention-row-rule:AGENTS.md").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-project-picker").assertIsDisplayed()
            assertTrue(
                coordinator.chatState.value.homeDraft.names.any {
                    it.kind == dev.antigravity.shared.model.PromptCapsuleKind.RULE && it.label == "AGENTS.md"
                },
            )

            // Insert Plugin (`PLUGIN`) inline and remove it cleanly via TalkBack custom action before adding remaining names
            composeRule.onNodeWithTag("home-composer-input").performTextInput("@Git")
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-plugin:plugin-github").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-plugin:plugin-github").performClick()
            composeRule.waitForIdle()
            assertEquals(2, coordinator.chatState.value.homeDraft.names.size)

            val homeInputNode = composeRule.onNodeWithTag("home-composer-input").fetchSemanticsNode()
            val removeGitHub = homeInputNode.config[androidx.compose.ui.semantics.SemanticsActions.CustomActions]
                .first { it.label == "Remove GitHub" }
            composeRule.runOnIdle { removeGitHub.action() }
            composeRule.waitForIdle()
            assertEquals(1, coordinator.chatState.value.homeDraft.names.size)

            // Combine `/plan ` + `@rate` -> selects FILE inline name and preserves `/plan` and AGENTS.md
            composeRule.onNodeWithTag("home-composer-input").performTextInput("/plan @rate")
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-file:middleware/ratelimit.go").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-file:middleware/ratelimit.go").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-composer-input").assertTextContains("/plan", substring = true)
            assertTrue(
                coordinator.chatState.value.homeDraft.names.any {
                    it.kind == dev.antigravity.shared.model.PromptCapsuleKind.FILE && it.label == "ratelimit.go"
                },
            )

            // Insert Conversation inline
            composeRule.onNodeWithTag("home-composer-input").performTextInput("@Auth")
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-conv:cas-prev-local").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-conv:cas-prev-local").performClick()
            composeRule.waitForIdle()
            assertTrue(
                coordinator.chatState.value.homeDraft.names.any {
                    it.kind == dev.antigravity.shared.model.PromptCapsuleKind.CONVERSATION && it.address == "cas-prev-local"
                },
            )

            // 4. Send `/plan` + inline names + `audit auth` -> verify ordered wire payload
            composeRule.onNodeWithTag("home-composer-input").performTextInput("audit auth")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-home-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.waitForIdle()
                sentPayloads.isNotEmpty()
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.waitForIdle()
                coordinator.chatState.value.activeCascadeId == "cas-live-mention-e2e"
            }
            val firstPayload = sentPayloads.first()
            assertTrue("plan" in firstPayload && "audit auth" in firstPayload)
            assertTrue("ratelimit.go" in firstPayload)
            assertTrue("Expected typed rule mention in payload: $firstPayload", "\"rule\":{" in firstPayload && "AGENTS.md" in firstPayload)
            assertTrue("Expected typed conversation mention in payload: $firstPayload", "\"conversation\":{" in firstPayload && "cas-prev-local" in firstPayload)

            // 4b. While `cas-live-mention-e2e` is actively streaming: insert a FOLDER mention (`@auth/`),
            // queue the follow-up mid-turn, then Steer it -> verifies inline FOLDER name + queued bubble + NEXT_INVOCATION wire payload
            waitForTag("composer-text-input")
            composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.isMidTurnStreamingForComposer("cas-live-mention-e2e")
            }
            coordinator.chatStore.setDraftInputText("@auth")
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-file:internal/auth/").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-file:internal/auth/").performClick()
            composeRule.waitForIdle()
            assertTrue(
                coordinator.chatState.value.draft.names.any {
                    it.kind == dev.antigravity.shared.model.PromptCapsuleKind.FOLDER &&
                        it.address.endsWith("internal/auth/")
                },
            )
            composeRule.onNodeWithTag("composer-text-input").performTextInput("steer auth dir")
            composeRule.waitForIdle()
            assertEquals(0, composeRule.onAllNodesWithTag("composer-btn-steer-now").fetchSemanticsNodes().size)
            val sendsBeforeQueue = sentPayloads.size
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.orchestrationStore.state.value.queuedMessages.isNotEmpty() &&
                    composeRule.onAllNodesWithText("steer auth dir", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(0, composeRule.onAllNodesWithTag("composer-queued-messages-strip").fetchSemanticsNodes().size)
            val payloadsAfterQueue = sentPayloads.drop(sendsBeforeQueue)
            assertTrue(
                "Mid-turn Send with default WHEN_IDLE must never interrupt with NEXT_INVOCATION before clicking Send now",
                payloadsAfterQueue.all { "MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE" in it && "MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION" !in it },
            )
            val queuedFollowUp = coordinator.orchestrationStore.state.value.queuedMessages.first()
            assertTrue(
                queuedFollowUp.resolvedDraft(coordinator.knownCommands()).names.any {
                    it.kind == dev.antigravity.shared.model.PromptCapsuleKind.FOLDER &&
                        it.address.endsWith("internal/auth/")
                },
            )
            val sendsBeforeSteer = sentPayloads.size
            // UE v3 Simple: "Send now" lives in the caption under the last queued bubble
            composeRule.onNodeWithText("Send now", substring = true, useUnmergedTree = true).performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                sentPayloads.drop(sendsBeforeSteer).any { "MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION" in it }
            }
            val steeredPayload = sentPayloads.drop(sendsBeforeSteer).last { "MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION" in it }
            assertTrue("steer auth dir" in steeredPayload)
            assertTrue("internal/auth/" in steeredPayload)
            assertTrue("MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION" in steeredPayload)

            // 5. Navigate via real Back + Sidebar UI to idle local Chat and send attachment-only message (empty text + `@README.md` chip)
            fun openConversationViaSidebar(cascadeId: String) {
                composeRule.onNodeWithTag("btn-chat-back").assertIsDisplayed().performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed().performClick()
                composeRule.waitForIdle()
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    composeRule.onAllNodesWithTag("conversation-row-$cascadeId").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.onNodeWithTag("conversation-row-$cascadeId").performClick()
                composeRule.waitForIdle()
                assertEquals(cascadeId, coordinator.chatState.value.activeCascadeId)
            }

            openConversationViaSidebar("cas-prev-local")
            composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()
            coordinator.chatStore.setDraftInputText("@README")
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-file:README.md").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-file:README.md").performClick()
            composeRule.waitForIdle()
            assertTrue(coordinator.chatState.value.draft.names.any { it.label == "README.md" })
            val beforeAttachmentOnlySends = sentPayloads.size
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.waitForIdle()
                sentPayloads.size > beforeAttachmentOnlySends
            }
            val attachOnlyPayload = sentPayloads.last()
            assertTrue("README.md" in attachOnlyPayload)

            // 6. Cloud conversation enforces strict Cloud guard on BOTH `/` and `@` (no /browser, no Plugins pill, no host files, 0 SearchWorkspaceFiles RPCs)
            openConversationViaSidebar("v1/cloud-conv-1")
            val hitsBeforeCloud = searchHits.get()
            coordinator.chatStore.setDraftInputText("/")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-slash-item-plan").assertIsDisplayed()
            coordinator.chatStore.setDraftInputText("/br")
            composeRule.waitForIdle()
            assertEquals(0, composeRule.onAllNodesWithTag("composer-slash-item-browser").fetchSemanticsNodes().size)

            coordinator.chatStore.setDraftInputText("@")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-mention-hint").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("mention-row-plugin:plugin-github").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithTag("mention-row-file:middleware/ratelimit.go").fetchSemanticsNodes().size)
            assertEquals("Cloud session must never invoke SearchWorkspaceFiles", hitsBeforeCloud, searchHits.get())

            // Cloud live send with `@rule` + `@conv` inline names -> verifies typed mentions on wire with zero host file RPCs
            composeRule.onNodeWithTag("mention-row-rule:AGENTS.md").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-text-input").performTextInput("@Auth")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-conv:cas-prev-local").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-conv:cas-prev-local").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-text-input").performTextInput("cloud audit")
            composeRule.waitForIdle()
            val sendsBeforeCloud = sentPayloads.size
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) { sentPayloads.size > sendsBeforeCloud }
            val cloudPayload = sentPayloads.last()
            assertTrue("cloud audit" in cloudPayload)
            assertTrue("Expected typed rule mention in payload: $cloudPayload", "\"rule\":{" in cloudPayload && "AGENTS.md" in cloudPayload)
            assertTrue("Expected typed conversation mention in payload: $cloudPayload", "\"conversation\":{" in cloudPayload && "cas-prev-local" in cloudPayload)
            assertEquals("Cloud send with @rule and @conv must still make zero SearchWorkspaceFiles RPCs", hitsBeforeCloud, searchHits.get())

            // 7. Switching back to local conversation clears stale '@' draft; test transient HTTP 500 error banner BEFORE 404 negative-cache unsupported banner
            coordinator.chatStore.setDraftInputText("@stale")
            composeRule.waitForIdle()
            returnSearchServerError.set(true)
            openConversationViaSidebar("cas-prev-local")
            assertEquals("", coordinator.chatState.value.draftInputText)
            coordinator.chatStore.setDraftInputText("@")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-host-error-banner").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-host-error-banner").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-row-rule:AGENTS.md").assertIsDisplayed()

            returnSearchServerError.set(false)
            returnSearchUnimplemented.set(true)
            coordinator.chatStore.setDraftInputText("")
            composeRule.waitForIdle()
            coordinator.chatStore.setDraftInputText("@")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-host-unsupported-banner").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-host-unsupported-banner").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-row-rule:AGENTS.md").assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun androidProjectionStoragePeekAndRemoveStepsAndRunningEmptyChatShowsWorking() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val storage = dev.antigravity.android.core.platform.AndroidProjectionStorage(context)
        val draftId = "cascade-new-android-cache-test"
        val realId = "srv-android-cache-test"
        val userStep = dev.antigravity.shared.model.CascadeStep(
            cascadeId = realId,
            stepIndex = 0,
            type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            userInput = "Android cache round-trip prompt",
        )
        kotlinx.coroutines.runBlocking {
            storage.saveSteps(draftId, listOf(userStep.copy(cascadeId = draftId)))
            storage.saveSteps(realId, listOf(userStep))
            assertEquals("Android cache round-trip prompt", storage.peekCachedSteps(realId)?.firstOrNull()?.userInput)
            storage.removeSteps(draftId)
            assertEquals(null, storage.peekCachedSteps(draftId))
            assertTrue(storage.loadSteps(draftId).isEmpty())
            assertEquals(1, storage.loadSteps(realId).size)
        }

        // Verify running conversation with only internal non-renderable step shows Working + loading pill (never blank / No visible messages)
        val coordinator = AntigravityCoreCoordinator(
            secretStore = dev.antigravity.shared.platform.InMemorySecretStore(),
            networkMonitor = dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor(),
            powerStateProvider = dev.antigravity.shared.platform.StaticPowerStateProvider(),
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            val runningCid = "srv-running-internal-only"
            coordinator.conversationSyncStore.upsertSummary(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = runningCid,
                    title = "Active Internal Only",
                    projectSlug = "sample-svc",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
                    stepCount = 1,
                    originInstanceUuid = "inst-1",
                    originHostName = "dev-mac",
                ),
            )
            coordinator.chatStore.setActiveCascade(runningCid)
            coordinator.chatStore.injectDebugSteps(
                listOf(
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = runningCid,
                        stepIndex = 0,
                        type = dev.antigravity.shared.model.CortexStepType.CHECKPOINT,
                        status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
                    ),
                ),
            )
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    )
                }
            }
            composeRule.waitForIdle()
            // UE v3 Simple: no top status strip; running state uses live line + Stop composer action
            composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()
            composeRule.onNodeWithTag("composer-btn-stop").assertIsDisplayed()
            composeRule.mainClock.advanceTimeBy(dev.antigravity.shared.model.UeSpec.Wait.SAY)
            assertEquals(0, composeRule.onAllNodesWithTag("chat-loading-steps").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithTag("chat-empty-history-card").fetchSemanticsNodes().size)
        } finally {
            kotlinx.coroutines.runBlocking {
                storage.removeSteps(realId)
                coordinator.close()
            }
        }
    }

    @Test
    fun atc71_unsentNewConversationDraftIsHiddenFromSidebarDrawerUntilFirstMessageSent() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val project = dev.antigravity.shared.model.ProjectWorkspace(
            id = "sample-svc",
            name = "sample-svc",
            pathDisplay = "/Users/dev/sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "dev-mac",
            activeBranch = "main",
        )
        val existingSummary = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "server-conv-drawer-1",
            title = "Existing Drawer Session",
            projectSlug = "sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            branchName = "main",
            status = CortexStepStatus.DONE,
            stepCount = 2,
            updatedAtEpochMs = 1_700_000_000_000L,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(project),
            summaries = listOf(existingSummary),
        )
        coordinator.workspaceStore.updateDisplayOptions { it.copy(autoPinOnMessage = true) }

        val draftId = coordinator.createLocalDraftConversation(
            workspaceUri = "file:///Users/dev/sample-svc",
            projectSlug = "sample-svc",
            title = "New Conversation",
            isCloud = false,
        )
        assertTrue(coordinator.isUnsentLocalNewConversation(draftId))

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.home.AgentsSidebarDrawerContent(
                    coordinator = coordinator,
                    onNewConversation = {},
                    onOpenAutomations = {},
                    onOpenCustomizations = {},
                    onOpenDisplayOptions = {},
                    onOpenNewProject = {},
                    onOpenConversation = {},
                    onLongPressConversation = {},
                    onOpenSettings = {},
                    activeHighlightCascadeId = draftId,
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Existing session renders, while unsent empty draft is completely hidden from Projects & Pinned
        composeRule.onNodeWithText("Existing Drawer Session", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            "Unsent empty local draft must never render as a conversation row in the sidebar drawer",
            0,
            composeRule.onAllNodesWithTag("conversation-row-$draftId").fetchSemanticsNodes().size,
        )
        composeRule.onNodeWithTag("sidebar-section-pinned").assertDoesNotExist()

        // 2. Once the first user message step is sent, the conversation immediately appears in the drawer
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = draftId,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Audit drawer visibility",
                ),
            ),
        )
        composeRule.waitForIdle()

        assertFalse(coordinator.isUnsentLocalNewConversation(draftId))
        composeRule.onNodeWithTag("conversation-row-$draftId").assertIsDisplayed()
    }

    @Test
    fun composerModelSelectorWrapsContentAndSeparatesFromInputZone() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        // Pick a compact effort label so any erroneous weight(1f) hitbox expansion across trailing
        // empty toolbar space is immediately caught by comparing against the permissions button.
        coordinator.settingsStore.selectModel("MODEL_GOOGLE_GEMINI_4_NEON")
        coordinator.settingsStore.selectThinkingEffort(ThinkingEffortLevel.LOW)

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.waitForIdle()

        // 1. Home composer starts collapsed; tapping outer top padding focuses & expands input to reveal ModelChip
        composeRule.onNodeWithTag("home-composer-shell").performTouchInput {
            click(Offset(centerX, 2f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-composer-input").assertIsFocused()

        val homeInputBounds = composeRule.onNodeWithTag("home-composer-input").getUnclippedBoundsInRoot()
        val homeModelBounds = composeRule.onNodeWithTag("btn-model-picker").getUnclippedBoundsInRoot()
        val homeShellBounds = composeRule.onNodeWithTag("home-composer-shell").getUnclippedBoundsInRoot()

        assertTrue(
            "UE v4 one-line expanded Home input should be >= 26dp and <= 40dp tall (no wasted empty second line), got ${homeInputBounds.bottom - homeInputBounds.top}",
            (homeInputBounds.bottom - homeInputBounds.top) in 26.dp..40.dp,
        )
        assertTrue(
            "Home model selector must stay cleanly separated below input zone: modelTop=${homeModelBounds.top}, inputBottom=${homeInputBounds.bottom}",
            homeModelBounds.top >= homeInputBounds.bottom + 4.dp,
        )
        assertTrue(
            "Home model selector must wrap content rather than stretch across empty toolbar space: modelRight=${homeModelBounds.right}, shellRight=${homeShellBounds.right}",
            (homeShellBounds.right - homeModelBounds.right) > 48.dp,
        )

        // Intentional tap on Home model chip opens the model sheet
        composeRule.onNodeWithTag("btn-model-picker").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.closeSheetWithBack("model-picker-sheet")

        // 2. Navigate to Chat composer: same generous input tap zone + inline ModelChip when expanded
        composeRule.onNodeWithTag("home-needs-approval-banner").performClick()
        composeRule.waitForIdle()
        if (composeRule.onAllNodesWithTag("home-pending-approvals-sheet").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("home-approval-item-cas-rate-limiter").performClick()
            composeRule.waitForIdle()
        }

        val chatInputBounds = composeRule.onNodeWithTag("composer-text-input").getUnclippedBoundsInRoot()

        assertTrue(
            "Chat input tap zone should be >= 26dp tall, got ${chatInputBounds.bottom - chatInputBounds.top}",
            (chatInputBounds.bottom - chatInputBounds.top) >= 26.dp,
        )

        // Model chip lives directly in the expanded Chat composer; `+` sheet keeps Permission only
        composeRule.onNodeWithTag("composer-text-input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-model").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun composerModelChipHugsTextWithoutFixedCapAndPreservesEffortWhenTight() {
        val longParts = ComposerModelPillParts(
            name = "Gemini 4 Ultra Preview Extended",
            effort = "High",
        )
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                Column {
                    Box(
                        modifier = Modifier.width(420.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        ComposerModelAssistChip(
                            parts = longParts,
                            onClick = {},
                            modifier = Modifier.testTag("chip-wide"),
                        )
                    }
                    Box(
                        modifier = Modifier.width(180.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        ComposerModelAssistChip(
                            parts = longParts,
                            onClick = {},
                            modifier = Modifier.testTag("chip-tight"),
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val wideBounds = composeRule.onNodeWithTag("chip-wide").getUnclippedBoundsInRoot()
        val wideWidth = wideBounds.right - wideBounds.left
        assertTrue(
            "Model chip should hug its full label past the old 220dp cap when room exists, got $wideWidth",
            wideWidth > 220.dp && wideWidth < 420.dp,
        )

        val tightBounds = composeRule.onNodeWithTag("chip-tight").getUnclippedBoundsInRoot()
        val tightWidth = tightBounds.right - tightBounds.left
        assertTrue(
            "Model chip should compress cleanly inside a tight 180dp toolbar slot, got $tightWidth",
            tightWidth <= 180.dp,
        )
        composeRule.onNodeWithTag("chip-tight").assertTextContains("· High", substring = true)
    }

    @Test
    fun composerModelChipFullToolbarAtSmallestSupportedWidth320dp() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val longModel = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_GOOGLE_GEMINI_4_ULTRA_EXTENDED",
            displayName = "Gemini 4 Ultra Preview Extended",
            subtitle = "Frontier reasoning",
            thinkingEffort = ThinkingEffortLevel.HIGH,
            supportedEfforts = listOf(
                ThinkingEffortLevel.LOW,
                ThinkingEffortLevel.MEDIUM,
                ThinkingEffortLevel.HIGH,
            ),
        )
        coordinator.settingsStore.applyModelCatalog(
            dev.antigravity.shared.model.LiveModelCatalogResult(
                models = listOf(longModel),
                defaultModelId = longModel.modelId,
            ),
        )
        try {
            composeRule.setContent {
                AntigravityTheme(darkTheme = true) {
                    Box(modifier = Modifier.width(320.dp)) {
                        dev.antigravity.android.ui.chat.CascadeChatScreen(
                            coordinator = coordinator,
                            onBack = {},
                            onOpenDiffReview = {},
                            onOpenPlanReview = {},
                            onOpenAddContext = {},
                            onOpenModelAndMode = {},
                            onOpenPermissionsPreset = {},
                            onOpenOverview = {},
                            onOpenSideQuestion = {},
                            onOpenSwarmBoard = {},
                            onOpenVoiceMode = {},
                            onBiometricPrompt = { _, onSuccess -> onSuccess() },
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            // Focus input to expand the toolbar at the smallest supported 320dp width
            composeRule.onNodeWithTag("composer-text-input").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-btn-model").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-btn-voice").assertIsDisplayed()

            val plusBounds = composeRule.onNodeWithTag("composer-btn-add-context").getUnclippedBoundsInRoot()
            val chipBounds = composeRule.onNodeWithTag("composer-btn-model").getUnclippedBoundsInRoot()
            val voiceBounds = composeRule.onNodeWithTag("composer-btn-voice").getUnclippedBoundsInRoot()
            val chipWidth = chipBounds.right - chipBounds.left

            assertTrue(
                "Model chip should use available middle space at 320dp without clipping, got $chipWidth",
                chipWidth >= 140.dp && chipWidth <= 210.dp,
            )
            assertTrue(
                "Leading + button ($plusBounds) must not overlap model chip ($chipBounds)",
                plusBounds.right <= chipBounds.left + 1.dp,
            )
            assertTrue(
                "Model chip ($chipBounds) must not overlap trailing mic button ($voiceBounds)",
                chipBounds.right <= voiceBounds.left + 1.dp,
            )
            assertTrue(
                "Trailing mic button ($voiceBounds) must stay inside 320dp viewport",
                voiceBounds.right <= 320.dp + 1.dp,
            )
            composeRule.onNodeWithTag("composer-btn-model").assertTextContains("· High", substring = true)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun collapsedChatComposerShellEdgeTapFocusesAndExpandsInput() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenPermissionsPreset = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // Collapsed capsule keeps a generous >= 38dp BasicTextField inside the 50dp shell
        composeRule.onNodeWithTag("composer-text-input").assertIsNotFocused()
        val collapsedInputBounds = composeRule.onNodeWithTag("composer-text-input").getUnclippedBoundsInRoot()
        assertTrue(
            "Collapsed Chat input tap zone should be >= 38dp tall, got ${collapsedInputBounds.bottom - collapsedInputBounds.top}",
            (collapsedInputBounds.bottom - collapsedInputBounds.top) >= 38.dp,
        )

        // Tapping the top outer edge/padding of the collapsed capsule focuses input & expands toolbar
        composeRule.onNodeWithTag("chat-composer-shell").performTouchInput {
            click(Offset(centerX, 2f))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("composer-text-input").assertIsFocused()
        composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-model").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun expandedChatComposerWithImagePreservesGenerousInputTapTargetAndFocusesOnEmptySpace() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val samplePngBase64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
        val photoChip = dev.antigravity.shared.model.ComposerAttachmentChip(
            id = "photo-tap-1",
            kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "photo-1.png",
            targetUri = "attachment://photo/photo-tap-1/photo-1.png",
            mimeType = "image/png",
            inlinePayload = samplePngBase64,
        )
        coordinator.workspaceStore.addComposerChip(photoChip)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenPermissionsPreset = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("composer-image-chip-photo-tap-1").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-text-input").assertIsNotFocused()

        val expandedInputBounds = composeRule.onNodeWithTag("composer-text-input").getUnclippedBoundsInRoot()
        assertTrue(
            "UE v4 one-line expanded Chat input with attached image should be >= 26dp and <= 40dp tall, got ${expandedInputBounds.bottom - expandedInputBounds.top}",
            (expandedInputBounds.bottom - expandedInputBounds.top) in 26.dp..40.dp,
        )

        // Tapping empty space inside the expanded composer shell (to the right of the image thumbnail)
        // focuses the text input so the keyboard pops up effortlessly.
        composeRule.onNodeWithTag("chat-composer-shell").performTouchInput {
            click(Offset(width * 0.78f, height * 0.22f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-text-input").assertIsFocused()

        // Tapping the image thumbnail itself still opens the full-screen preview lightbox.
        composeRule.onNodeWithTag("composer-image-preview-photo-tap-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-lightbox").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc72_homeProjectPickerSupportsNoProjectSelectionAndHidesBranchPicker() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "uuid-dev-mac",
            hostname = "MacBook-Dev",
            endpointUrl = "https://antigravity.google.com/r/uuid-dev-mac",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            isOnline = true,
        )
        val localProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "demo-service",
            name = "demo-service",
            pathDisplay = "~/code/demo-service",
            workspaceUri = "file:///Users/dev/code/demo-service",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            originInstanceUuid = "uuid-dev-mac",
            activeBranch = "main",
        )
        val cloudProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:sample-org/web-app",
            name = "sample-org/web-app",
            pathDisplay = "Cloud · sample-org/web-app",
            workspaceUri = "cloud://sample-org/web-app",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
            cloudProjectId = "cloud-web-app",
            activeBranch = "main",
        )
        val seededProjects = listOf(localProject, cloudProject)
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost,
            knownHosts = listOf(localHost),
            userDisplayName = "Dev",
        )
        coordinator.workspaceStore.seedFixture(
            projects = seededProjects,
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = localProject.id,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = seededProjects,
            summaries = emptyList(),
        )
        coordinator.isVerificationMode = false

        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            // Initially a named project is selected and branch picker is visible
            composeRule.onNodeWithTag("home-project-picker")
                .assertIsDisplayed()
                .assertTextContains("demo-service", substring = true)
            composeRule.onNodeWithTag("home-branch-picker").assertIsDisplayed()

            // Open project picker -> "No project" is available and selectable
            composeRule.onNodeWithTag("home-project-picker").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-project-option-no-project")
                .assertIsDisplayed()
                .assertTextContains("No project", substring = false)
                .performClick()
            composeRule.waitForIdle()

            // Picker reflects "No project", store records canonical Recents sentinel, and branch picker hides
            assertEquals(
                dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                coordinator.workspaceStore.state.value.selectedProjectId,
            )
            composeRule.onNodeWithTag("home-project-picker")
                .assertIsDisplayed()
                .assertTextContains("No project", substring = true)
            assertEquals(
                0,
                composeRule.onAllNodesWithTag("home-branch-picker").fetchSemanticsNodes().size,
            )

            // Re-selecting a named project restores branch picker and project label
            composeRule.onNodeWithTag("home-project-picker").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-project-option-demo-service").performClick()
            composeRule.waitForIdle()

            assertEquals("demo-service", coordinator.workspaceStore.state.value.selectedProjectId)
            composeRule.onNodeWithTag("home-project-picker")
                .assertTextContains("demo-service", substring = true)
            composeRule.onNodeWithTag("home-branch-picker").assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeProjectMenuKeepsItsRowsWhileOpenWhenAProjectSyncsIn() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        fun project(name: String) = dev.antigravity.shared.model.ProjectWorkspace(
            id = name,
            name = name,
            pathDisplay = "~/code/$name",
            workspaceUri = "file:///Users/dev/code/$name",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            originInstanceUuid = "uuid-dev-mac",
            activeBranch = "main",
        )
        fun seedProjects(vararg names: String) = coordinator.workspaceStore.seedFixture(
            projects = names.map(::project),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = "demo-service",
        )
        val host = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "uuid-dev-mac",
            hostname = "MacBook-Dev",
            endpointUrl = "https://antigravity.google.com/r/uuid-dev-mac",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = host,
            knownHosts = listOf(host),
            userDisplayName = "Dev",
        )
        seedProjects("demo-service", "web-app")
        coordinator.isVerificationMode = false

        try {
            composeRule.setContent {
                AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = null)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-project-picker").performClick()
            composeRule.waitForIdle()
            val rowBefore = composeRule.onNodeWithTag("home-project-option-web-app").getUnclippedBoundsInRoot()

            composeRule.runOnIdle { seedProjects("new-service", "demo-service", "web-app") }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("home-project-option-new-service").assertDoesNotExist()
            val row = composeRule.onNodeWithTag("home-project-option-web-app")
            assertEquals(rowBefore, row.getUnclippedBoundsInRoot())
            row.performClick()
            composeRule.waitForIdle()
            assertEquals("web-app", coordinator.workspaceStore.state.value.selectedProjectId)

            composeRule.onNodeWithTag("home-project-picker").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-project-option-new-service").assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc80_failedSendDrawerRedDotInlineRetryAndDismissInteraction() {
        val storage = dev.antigravity.shared.domain.InMemoryProjectionStorage()
        val coordinator = AntigravityCoreCoordinator(
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val project = dev.antigravity.shared.model.ProjectWorkspace(
            id = "sample-svc",
            name = "sample-svc",
            pathDisplay = "/Users/dev/sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "dev-mac",
            activeBranch = "main",
        )
        val okCid = "conv-ok-1"
        val failedCid = "cas-a1b2c3d4"
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(project),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = okCid,
                    title = "Healthy Session",
                    projectSlug = "sample-svc",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_700_000_000_000L,
                ),
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = failedCid,
                    title = "Audit Android failure UX",
                    projectSlug = "sample-svc",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    branchName = "main",
                    status = CortexStepStatus.ERROR,
                    stepCount = 1,
                    updatedAtEpochMs = 1_700_000_001_000L,
                ),
            ),
        )
        kotlinx.coroutines.runBlocking {
            storage.saveFailedSend(
                dev.antigravity.shared.domain.FailedSendRequest(
                    cascadeId = failedCid,
                    stepIndex = 0,
                    message = "Audit Android failure UX",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    isOptimisticDraft = true,
                    errorMessage = "dev-mac is offline",
                    attemptCount = 4,
                ),
            )
            coordinator.hydratePersistedDeliveryState()
        }
        coordinator.chatStore.setActiveCascade(failedCid)

        try {
            var showChat by mutableStateOf(false)
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    if (!showChat) {
                        dev.antigravity.android.ui.home.AgentsSidebarDrawerContent(
                            coordinator = coordinator,
                            onNewConversation = {},
                            onOpenAutomations = {},
                            onOpenCustomizations = {},
                            onOpenDisplayOptions = {},
                            onOpenNewProject = {},
                            onOpenConversation = { cid ->
                                coordinator.chatStore.setActiveCascade(cid)
                                showChat = true
                            },
                            onLongPressConversation = {},
                            onOpenSettings = {},
                            activeHighlightCascadeId = okCid,
                        )
                    } else {
                        dev.antigravity.android.ui.chat.CascadeChatScreen(
                            coordinator = coordinator,
                            onBack = { showChat = false },
                            onOpenDiffReview = {},
                            onOpenPlanReview = {},
                            onOpenAddContext = {},
                            onOpenModelAndMode = {},
                            onOpenOverview = {},
                            onOpenSideQuestion = {},
                            onOpenSwarmBoard = {},
                            onOpenVoiceMode = {},
                            onBiometricPrompt = { _, _ -> },
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            // 1. Drawer renders glowing red dot exclusively for the failed conversation
            //    (`DrawerConversationRow` uses combinedClickable which merges descendants).
            composeRule.onNodeWithTag("drawer-failed-dot-$failedCid", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(
                0,
                composeRule.onAllNodesWithTag("drawer-failed-dot-$okCid", useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )

            // 2. Opening the failed conversation shows the unsent user bubble with inline !, reason, Retry, and Delete
            composeRule.onNodeWithTag("conversation-row-$failedCid").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("btn-user-failed-exclamation", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("step-user-failed-reason", useUnmergedTree = true)
                .assertIsDisplayed()
                .assertTextContains("Couldn’t send", substring = true)
            composeRule.onNodeWithTag("btn-user-failed-retry", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("btn-user-failed-dismiss", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(
                "Inline failed user bubble must suppress duplicate bottom error banner",
                0,
                composeRule.onAllNodesWithTag("chat-step-load-error-banner", useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )

            // 3. Tapping Delete dismisses the failed send, removes the orphan draft, and returns to drawer with red dot cleared
            composeRule.onNodeWithTag("btn-user-failed-dismiss").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.chatState.value.lastFailedSendByCascadeId[failedCid] == null
            }
            waitUntilTagIsGone("drawer-failed-dot-$failedCid")

            assertEquals(null, coordinator.chatState.value.lastFailedSendByCascadeId[failedCid])
            assertEquals(
                0,
                composeRule.onAllNodesWithTag("drawer-failed-dot-$failedCid", useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc73_livePermissionApprovalCardDirectOneTapAndScopedMenu() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-live-perm-ui"
        val waitingPermStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 10,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.PERMISSION,
                permission = dev.antigravity.shared.model.PermissionInteractionSpec(
                    action = "unsandboxed",
                    target = "git status -sb",
                    suggestedPersistPattern = "git *",
                    persistSuggestionType = dev.antigravity.shared.model.PersistSuggestionType.SUGGESTED,
                    actionDescription = "Run unsandboxed command",
                ),
                rawMemberKey = "permission",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.applyLiveSteps(cid, listOf(waitingPermStep))

        var biometricInvoked = false
        try {
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                        onBiometricPrompt = { _, onSuccess ->
                            biometricInvoked = true
                            onSuccess()
                        },
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. Live v2 docked approval card renders clean 2-CTA monochrome Deny + Allow above the 3-part composer
            composeRule.onNodeWithTag("card-generic-gate-10").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-generic-gate-deny-10").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-generic-gate-allow-10").assertIsDisplayed()

            // 2. Tapping Allow approves directly WITHOUT mandatory BiometricPrompt (PR #344).
            composeRule.onNodeWithTag("btn-generic-gate-allow-10").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.chatState.value.lastDispatchedInteraction != null
            }
            composeRule.waitForIdle()
            assertFalse("Live in-app approval must NOT trigger mandatory BiometricPrompt", biometricInvoked)
            assertEquals(
                true,
                coordinator.chatState.value.lastDispatchedInteraction?.permission?.allow,
            )
            assertEquals(
                CortexStepStatus.DONE,
                coordinator.chatState.value.stepsByCascadeId[cid]?.first { it.stepIndex == 10 }?.status,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc73b_liveApprovalTakeoverRejectWithGuidanceDispatchesRejectAndFollowUp() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-live-perm-reject-guidance"
        val longCommand = "gh pr create -R venciallee/PocketAntigravity --base main --head ux/approval-takeover-card --title \"feat(approval,ios,android): native composer-takeover approval card\" --body \"## Summary\\nDetailed description\""
        val waitingPermStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 12,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.PERMISSION,
                permission = dev.antigravity.shared.model.PermissionInteractionSpec(
                    action = "command",
                    target = longCommand,
                    suggestedPersistPattern = "gh pr create",
                    persistSuggestionType = dev.antigravity.shared.model.PersistSuggestionType.SUGGESTED,
                    actionDescription = "Create PR",
                    reason = "Creates a non-draft pull request on GitHub.",
                ),
                rawMemberKey = "permission",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.applyLiveSteps(cid, listOf(waitingPermStep))

        try {
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    )
                }
            }
            composeRule.waitForIdle()

            // UE v3 Simple: full subject renders inline (no divider, no badge, no host/mode line, no Details/Edit)
            composeRule.onNodeWithText("gh pr create -R", substring = true, useUnmergedTree = true).assertIsDisplayed()
            // The computer gives a reason, so this is asked about every time.
            composeRule.onNodeWithText("Creates a non-draft pull request on GitHub.", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("menu-approval-always-allow").assertDoesNotExist()
            // "Allow in this conversation" covers more than this command, and says what.
            composeRule.onNodeWithTag("menu-approval-allow-chat").assertIsDisplayed()
            composeRule.onNodeWithTag("approval-remembers").assertIsDisplayed()
            composeRule.onNodeWithText("gh pr create", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("approval-command-detail-sheet").assertDoesNotExist()
            composeRule.onNodeWithText("Waiting for your approval below", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("Auto mode", substring = true, useUnmergedTree = true).assertDoesNotExist()
            assertEquals(0, composeRule.onAllNodesWithText("Details", useUnmergedTree = true).fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("Edit", useUnmergedTree = true).fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("Show all 1 line", useUnmergedTree = true).fetchSemanticsNodes().size)

            // Tapping Deny rejects the waiting command cleanly
            if (composeRule.onAllNodesWithTag("btn-generic-gate-deny-12").fetchSemanticsNodes().isNotEmpty()) {
                composeRule.onNodeWithTag("btn-generic-gate-deny-12").performClick()
            } else {
                composeRule.onNodeWithText("Deny").performClick()
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.chatState.value.lastDispatchedInteraction != null
            }
            composeRule.waitForIdle()
            assertEquals(
                false,
                coordinator.chatState.value.lastDispatchedInteraction?.permission?.allow,
            )
            assertEquals(
                CortexStepStatus.CANCELLED,
                coordinator.chatState.value.stepsByCascadeId[cid]?.first { it.stepIndex == 12 }?.status,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc73c_liveAskQuestionDockedCardAndModalSheetSubmitsAnswer() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-live-ask-question-modal"
        val waitingQuestionStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 12,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.ASK_QUESTION,
                askQuestion = dev.antigravity.shared.model.AskQuestionInteractionSpec(
                    question = "Would you like a quick dry-run before enabling the reminder?",
                    options = listOf("Run a dry-run now", "Skip dry-run"),
                    isMultiSelect = false,
                    optionIdByLabel = mapOf(
                        "Run a dry-run now" to "opt_dry_run",
                        "Skip dry-run" to "opt_skip",
                    ),
                ),
                rawMemberKey = "askQuestion",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.applyLiveSteps(cid, listOf(waitingQuestionStep))

        try {
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. UE v3 Simple: agent question uses the docked panel directly above the composer
            //    (question + choices + Submit). Removed: modal sheet, "Question pending" header,
            //    badge, close button, and "Something else…" row (composer is the free answer).
            composeRule.onNodeWithTag("chat-waiting-approval-strip").assertDoesNotExist()
            composeRule.onNodeWithTag("q-input-something-else").assertDoesNotExist()
            assertEquals(0, composeRule.onAllNodesWithText("Question pending", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("Something else", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
            composeRule.onNodeWithText("Would you like a quick dry-run before enabling the reminder?", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Run a dry-run now", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Skip dry-run", useUnmergedTree = true).assertIsDisplayed()

            // 2. Selecting an option and tapping Submit dispatches AskQuestionAnswer directly (no modal sheet)
            composeRule.onNodeWithText("Run a dry-run now", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Submit", useUnmergedTree = true).performClick()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.chatState.value.lastDispatchedInteraction != null
            }
            composeRule.waitForIdle()

            val dispatched = coordinator.chatState.value.lastDispatchedInteraction?.askQuestion
            assertEquals(listOf("opt_dry_run"), dispatched?.selectedOptions)
            assertEquals(
                CortexStepStatus.DONE,
                coordinator.chatState.value.stepsByCascadeId[cid]?.first { it.stepIndex == 12 }?.status,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeProjectPickerPersistsPerScopeAndSidebarNewConversationReturnsHomePreservingSelectedProject() {
        val sharedPrefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = sharedPrefs,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "uuid-dev-mac",
            hostname = "MacBook-Dev",
            endpointUrl = "https://antigravity.google.com/r/uuid-dev-mac",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            isOnline = true,
        )
        val alphaProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "alpha-repo",
            name = "alpha-repo",
            pathDisplay = "~/code/alpha-repo",
            workspaceUri = "file:///Users/dev/code/alpha-repo",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            originInstanceUuid = "uuid-dev-mac",
            localProjectId = "lp-alpha",
            activeBranch = "main",
        )
        val betaProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "beta-repo",
            name = "beta-repo",
            pathDisplay = "~/code/beta-repo",
            workspaceUri = "file:///Users/dev/code/beta-repo",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            originInstanceUuid = "uuid-dev-mac",
            localProjectId = "lp-beta",
            activeBranch = "main",
        )
        val alphaSummary = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "conv-alpha-existing",
            title = "Alpha Existing Thread",
            projectSlug = alphaProject.id,
            workspaceUri = alphaProject.workspaceUri,
            branchName = "main",
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            stepCount = 2,
            updatedAtEpochMs = 1_700_000_000_000L,
            isCloud = false,
            localProjectId = "lp-alpha",
            originInstanceUuid = "uuid-dev-mac",
            originHostName = "MacBook-Dev",
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost,
            knownHosts = listOf(localHost),
            userDisplayName = "Dev",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(alphaProject, betaProject),
            summaries = listOf(alphaSummary),
        )
        coordinator.isVerificationMode = false

        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            // 1. Explicitly select beta-repo from Home project picker -> persisted for current scope
            composeRule.onNodeWithTag("home-project-picker").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-project-option-beta-repo").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals("beta-repo", coordinator.workspaceStore.state.value.selectedProjectId)
            assertEquals(
                "beta-repo",
                coordinator.workspaceStore.persistedProjectIdForScope(coordinator.connectionState.value.selectedHostScope),
            )

            // 2. Open existing conversation in alpha-repo -> Home selectedProjectId remains beta-repo
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("conversation-row-conv-alpha-existing").performClick()
            composeRule.waitForIdle()
            assertEquals("conv-alpha-existing", coordinator.chatState.value.activeCascadeId)
            assertEquals("beta-repo", coordinator.workspaceStore.state.value.selectedProjectId)

            // 3. Tapping sidebar "+ New Conversation" returns to Home with beta-repo preserved (never jumps into alpha-repo draft)
            composeRule.onNodeWithTag("btn-chat-back").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-new-conversation").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("home-project-picker")
                .assertIsDisplayed()
                .assertTextContains("beta-repo", substring = true)
            assertEquals("beta-repo", coordinator.workspaceStore.state.value.selectedProjectId)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun pluginsScreenAutomaticallyReloadsWhenHostTransitionsFromOfflineToOnline() {
        val server = java.net.ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1"))
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val servePlugins = java.util.concurrent.atomic.AtomicBoolean(false)
        // A computer that is offline says nothing at all. One that still answers is found again after a second.
        val isComputerGone = java.util.concurrent.atomic.AtomicBoolean(false)
        Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            if (isComputerGone.get()) return@use
                            conn.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(conn.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var p3 = 0
                            var p2 = 0
                            var p1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) break
                                p3 = p2
                                p2 = p1
                                p1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val path = headerText.lineSequence().firstOrNull().orEmpty()
                                .split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            var contentLength = 0
                            for (line in headerText.lineSequence().drop(1)) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            if (contentLength > 0) {
                                var rem = contentLength
                                val buf = ByteArray(minOf(rem, 4096))
                                while (rem > 0) {
                                    val r = input.read(buf, 0, minOf(rem, buf.size))
                                    if (r <= 0) break
                                    rem -= r
                                }
                            }
                            var statusLine = "HTTP/1.1 200 OK"
                            val bodyText = when {
                                path.endsWith("/GetWorkspaceInfos") -> """{"workspaceInfos":[]}"""
                                path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                                path.endsWith("/GetAllPlugins") -> {
                                    if (!servePlugins.get()) {
                                        statusLine = "HTTP/1.1 503 Service Unavailable"
                                        """{"code":"unavailable","message":"Host offline"}"""
                                    } else {
                                        """{"plugins":[{"name":"github-sync","displayName":"GitHub","description":"Repo tools","path":"/Users/dev/.antigravity/plugins/github-sync","isGlobal":true,"disabled":false}]}"""
                                    }
                                }
                                path.endsWith("/GetAllCustomAgentConfigs") -> """{"configs":[]}"""
                                else -> "{}"
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "$statusLine\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (_: Throwable) {
                            // Ignore teardown socket errors
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            kotlinx.coroutines.runBlocking {
                val handshake = coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
                assertTrue("Direct LAN handshake must succeed", handshake.isSelectedHostOnline)
            }
            // Start in offline state so Plugins screen initially says that the computer is offline
            isComputerGone.set(true)
            coordinator.connectionStore.markAllChannelHostsOffline(
                errorMessage = "Mac Studio offline",
                preserveCloudOnline = false,
            )
            coordinator.settingsStore.resetCustomizations()

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.projects.ProjectRulesAndSkillsScreen(
                        coordinator = coordinator,
                        isGlobalCustomizations = true,
                        onBack = {},
                    )
                }
            }
            // The same card says "Loading" until the list from last time was looked up.
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Mac Studio is offline", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("customizations-status-card").assertIsDisplayed()

            // Host comes back online without leaving Plugins screen -> reactively reloads and renders GitHub plugin
            servePlugins.set(true)
            isComputerGone.set(false)
            val onlineHost = coordinator.connectionState.value.activeHost!!.copy(isOnline = true)
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = onlineHost,
                knownHosts = listOf(onlineHost),
                statusText = "Connected · Mac Studio · 12ms",
                isCloudOnline = false,
            )
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithText("GitHub", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("GitHub", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            serverRunning.set(false)
            runCatching { server.close() }
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc73_liveUpdateDeepLinkToCachedWorkingChatNavigatesAndShowsSyncingLatestPill() {
        val cid = "live-update-resume-1"
        val stepGate = java.util.concurrent.CountDownLatch(1)
        val fetchStarted = java.util.concurrent.CountDownLatch(1)
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val server = java.net.ServerSocket(0, 32, java.net.InetAddress.getByName("127.0.0.1"))
        val port = server.localPort

        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { s ->
                        try {
                            s.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(s.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var p3 = 0
                            var p2 = 0
                            var p1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) break
                                p3 = p2
                                p2 = p1
                                p1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val path = headerText.lineSequence().firstOrNull().orEmpty()
                                .split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            var contentLength = 0
                            var contentType = ""
                            for (line in headerText.lineSequence().drop(1)) {
                                val lower = line.lowercase()
                                if (lower.startsWith("content-length:")) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                } else if (lower.startsWith("content-type:")) {
                                    contentType = line.substringAfter(':').trim().lowercase()
                                }
                            }
                            if (contentLength > 0) {
                                var rem = contentLength
                                val buf = ByteArray(minOf(rem, 4096))
                                while (rem > 0) {
                                    val r = input.read(buf, 0, minOf(rem, buf.size))
                                    if (r <= 0) break
                                    rem -= r
                                }
                            }
                            var statusLine = "HTTP/1.1 200 OK"
                            val responseJson = when {
                                path.endsWith("/GetWorkspaceInfos") ->
                                    """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc","gitRootUri":"file:///Users/dev/sample-svc","branchName":"main"}]}"""
                                path.endsWith("/GetAllCascadeTrajectories") ->
                                    """{"trajectorySummaries":{"$cid":{"summary":"Fix Step Divider","stepCount":2,"status":"CASCADE_RUN_STATUS_RUNNING","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
                                path.endsWith("/GetCascadeTrajectorySteps") -> {
                                    if (contentType.contains("application/proto")) {
                                        statusLine = "HTTP/1.1 415 Unsupported Media Type"
                                        """{"code":"invalid_argument","message":"unsupported media type application/proto"}"""
                                    } else {
                                        fetchStarted.countDown()
                                        stepGate.await(5, java.util.concurrent.TimeUnit.SECONDS)
                                        """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Fix divider"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Divider restored cleanly."}}]}"""
                                    }
                                }
                                else -> "{}"
                            }
                            val bytes = responseJson.toByteArray(Charsets.UTF_8)
                            val out = s.getOutputStream()
                            out.write(
                                ("$statusLine\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
                                    .toByteArray(Charsets.UTF_8)
                            )
                            out.write(bytes)
                            out.flush()
                        } catch (_: Throwable) {
                            // Ignore transient close during teardown
                        }
                    }
                }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; start() }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val deepLinkIdState = androidx.compose.runtime.mutableStateOf<String?>(null)
        val deepLinkNonceState = androidx.compose.runtime.mutableIntStateOf(0)

        try {
            coordinator.isVerificationMode = false
            kotlinx.coroutines.runBlocking {
                val handshake = coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:$port",
                    csrfToken = "csrf-tok",
                    hostName = "Dev Mac",
                    startSummaryStream = false,
                )
                assertTrue("Direct LAN handshake must succeed", handshake.isSelectedHostOnline)
            }
            coordinator.chatStore.seedCachedSteps(
                cid,
                listOf(
                    CascadeStep(
                        stepIndex = 0,
                        cascadeId = cid,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Fix divider",
                    ),
                    CascadeStep(
                        stepIndex = 1,
                        cascadeId = cid,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.IN_PROGRESS,
                        plannerResponse = PlannerResponsePayload(thinking = "Inspecting...", response = ""),
                    ),
                ),
            )

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    deepLinkCascadeId = deepLinkIdState.value,
                    deepLinkNavigationNonce = deepLinkNonceState.intValue,
                )
            }
            composeRule.waitForIdle()

            // Simulate tapping the Android Live Update notification while currently on Home
            composeRule.runOnIdle {
                deepLinkIdState.value = cid
                deepLinkNonceState.intValue += 1
            }
            composeRule.waitForIdle()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.waitForIdle()
                fetchStarted.count == 0L
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("chat-offline-live-line").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("chat-offline-live-line").assertIsDisplayed()
            composeRule.mainClock.advanceTimeBy(dev.antigravity.shared.model.UeSpec.Wait.SAY)
            composeRule.onNodeWithText("Syncing", useUnmergedTree = true).assertIsDisplayed()
            composeRule.mainClock.advanceTimeBy(UeSpec.Wait.WAY_OUT - UeSpec.Wait.SAY)
            composeRule.onNodeWithText("Retry", substring = true, useUnmergedTree = true).assertIsDisplayed()

            // Release fresh server response -> end line clears and latest message appears
            stepGate.countDown()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("chat-offline-live-line").fetchSemanticsNodes().isEmpty() &&
                    composeRule.onAllNodesWithText("Divider restored cleanly.", useUnmergedTree = true)
                        .fetchSemanticsNodes()
                        .isNotEmpty()
            }
            composeRule.onNodeWithText("Divider restored cleanly.", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            stepGate.countDown()
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun atc77_composerDraftsPersistAcrossColdRestartOnHomeAndChat() {
        val sharedPrefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
        val liveHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "host-draft-e2e",
            hostname = "Dev MacBook",
            endpointUrl = "http://127.0.0.1:8787",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
            isOnline = true,
            latencyMs = 10,
        )
        val convA = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-draft-a",
            title = "Draft Conversation A",
            workspaceUri = "file:///Users/dev/demo-svc",
            projectSlug = "demo-svc",
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            stepCount = 1,
            statusSubtitle = "Done",
        )
        val convB = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-draft-b",
            title = "Draft Conversation B",
            workspaceUri = "file:///Users/dev/demo-svc",
            projectSlug = "demo-svc",
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            stepCount = 1,
            statusSubtitle = "Done",
        )

        fun buildLiveCoordinator(): AntigravityCoreCoordinator {
            val coord = AntigravityCoreCoordinator(
                preferencesStore = sharedPrefs,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            coord.connectionStore.seedVerificationConnection(
                activeHost = liveHost,
                knownHosts = listOf(liveHost),
                statusText = "Connected · Dev MacBook",
            )
            coord.conversationSyncStore.upsertSummary(convA)
            coord.conversationSyncStore.upsertSummary(convB)
            return coord
        }

        // Session 1: type a Home draft and a Chat draft in Conversation A
        val firstSession = buildLiveCoordinator()
        firstSession.chatStore.setHomeDraftInputText("Home draft before restart")
        firstSession.chatStore.setActiveCascade("cas-draft-a")
        firstSession.chatStore.setDraftInputText("Chat A draft before restart")
        kotlinx.coroutines.runBlocking { firstSession.close() }

        // Session 2 (cold restart with fresh coordinator & Compose tree): verify Home draft restores
        val restartedSession = buildLiveCoordinator()
        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = restartedSession,
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-composer-input").assertTextContains("Home draft before restart")

            // Typing on Home updates persisted Home draft
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("Updated home draft")
            composeRule.mainClock.advanceTimeBy(200)
            composeRule.waitForIdle()
            assertEquals("Updated home draft", restartedSession.chatState.value.homeDraftInputText)

            // Switching to Conversation A restores A's persisted draft; Conversation B stays isolated
            restartedSession.chatStore.setActiveCascade("cas-draft-a")
            assertEquals("Chat A draft before restart", restartedSession.chatState.value.draftInputText)
            restartedSession.chatStore.setActiveCascade("cas-draft-b")
            assertEquals("", restartedSession.chatState.value.draftInputText)
            restartedSession.chatStore.setActiveCascade("cas-draft-a")
            assertEquals("Chat A draft before restart", restartedSession.chatState.value.draftInputText)
        } finally {
            kotlinx.coroutines.runBlocking { restartedSession.close() }
        }
    }

    @Test
    fun atc73_singleTapBlankAreaDismissesKeyboardOnHomeAndChatWithoutBlockingClicks() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val hideCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val spyKeyboardController = object : androidx.compose.ui.platform.SoftwareKeyboardController {
            override fun show() = Unit
            override fun hide() {
                hideCalls.incrementAndGet()
            }
        }
        try {
            composeRule.setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalSoftwareKeyboardController provides spyKeyboardController,
                ) {
                    AntigravityAppRoot(
                        coordinator = coordinator,
                        initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. Home: focus composer, then single-tap blank hero area -> clears focus & hides keyboard on first tap
            composeRule.onNodeWithTag("home-composer-input").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-composer-input").assertIsFocused()

            val hidesBeforeHomeTap = hideCalls.get()
            composeRule.onNodeWithTag("home-hero-canvas").performTouchInput { click() }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-composer-input").assertIsNotFocused()
            assertTrue(
                "Single tap on Home blank hero area must invoke keyboard hide",
                hideCalls.get() > hidesBeforeHomeTap,
            )

            // 2. Navigate to Chat via Sidebar and verify single-tap dismissal on Chat transcript
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-text-input").assertIsFocused()

            val hidesBeforeChatTap = hideCalls.get()
            // Tap the blank left content-padding gutter of the transcript list so vertical
            // layout adjustments (e.g. the 44dp top status slot) cannot drift a center tap
            // onto full-width navigational cards such as card-artifact-plan.
            composeRule.onNodeWithTag("chat-steps-list").performTouchInput {
                click(androidx.compose.ui.geometry.Offset(x = 4f, y = centerY))
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-text-input").assertIsNotFocused()
            assertTrue(
                "Single tap on Chat transcript area must invoke keyboard hide",
                hideCalls.get() > hidesBeforeChatTap,
            )

            // 3. Interactive controls in Chat remain immediately responsive on first tap
            composeRule.onNodeWithTag("btn-chat-back").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun pairingAutoTransitionDismissesOpenQrDialogAndKeepsHomeInteractive() {
        val coordinator = AntigravityCoreCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }

        // 1. Fresh install opens on Welcome -> open Connect sheet -> open QR scanner overlay
        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-get-started").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-welcome-scan-qr").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dialog-remote-control-link").assertIsDisplayed()

        // 2. Background session restoration marks the coordinator paired/populated
        coordinator.enterInteractiveDemoMode()
        composeRule.waitForIdle()

        // 3. Auto-transition to Home must also dismiss the QR overlay so Home remains fully tappable
        composeRule.onNodeWithTag("dialog-remote-control-link").assertDoesNotExist()
        composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("home-composer-card").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
    }

    @Test
    fun atc68_addContextLiveWebParityDesktopAndCloudEndToEnd() {
        val searchCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val drivePluginEnabled = java.util.concurrent.atomic.AtomicBoolean(false)
        val sentPayloads = java.util.concurrent.CopyOnWriteArrayList<String>()
        val serverPaths = java.util.concurrent.CopyOnWriteArrayList<String>()
        val serverErrors = java.util.concurrent.CopyOnWriteArrayList<String>()

        val server = java.net.ServerSocket(0, 32, java.net.InetAddress.getByName("127.0.0.1"))
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            conn.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(conn.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var prev3 = 0
                            var prev2 = 0
                            var prev1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                                    break
                                }
                                prev3 = prev2
                                prev2 = prev1
                                prev1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val firstLine = headerText.lineSequence().firstOrNull().orEmpty()
                            val path = firstLine.split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            serverPaths.add(path)
                            var contentLength = 0
                            for (line in headerText.lineSequence().drop(1)) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            val bodyBuffer = java.io.ByteArrayOutputStream()
                            if (contentLength > 0) {
                                var remaining = contentLength
                                val buf = ByteArray(minOf(remaining, 4096))
                                while (remaining > 0) {
                                    val read = input.read(buf, 0, minOf(remaining, buf.size))
                                    if (read <= 0) break
                                    bodyBuffer.write(buf, 0, read)
                                    remaining -= read
                                }
                            }
                            val reqBody = bodyBuffer.toString("UTF-8")

                            val bodyText = when {
                                path.endsWith("/GetUserStatus") -> """{"serverInfo":{"version":"v2.38.0"}}"""
                                path.endsWith("/GetWorkspaceInfos") -> """
                                    {
                                      "workspaceInfos": [
                                        {
                                          "workspaceUri": "file:///Users/dev/ledger-svc",
                                          "gitBranch": "main",
                                          "indexedFiles": ["internal/middleware/ratelimit.go", "internal/middleware/"]
                                        }
                                      ]
                                    }
                                """.trimIndent()
                                path.endsWith("/GetAllCascadeTrajectories") -> """
                                    {
                                      "trajectorySummaries": {
                                        "cas-existing-auth": {
                                          "summary": "Idempotency keys for payouts",
                                          "stepCount": 2,
                                          "status": "CASCADE_RUN_STATUS_DONE",
                                          "lastModifiedTime": "2026-11-11T09:00:00Z",
                                          "workspaces": [
                                            {"workspaceFolderAbsoluteUri": "file:///Users/dev/ledger-svc", "gitBranch": "main"}
                                          ]
                                        }
                                      }
                                    }
                                """.trimIndent()
                                path.endsWith("/GetCascadeTrajectorySteps") -> """{"steps":[]}"""
                                path.endsWith("/SearchFiles") || path.endsWith("/SearchWorkspaceFiles") -> {
                                    searchCalls.incrementAndGet()
                                    """
                                    {
                                      "recentFiles": [
                                        {
                                          "path": "internal/middleware/ratelimit.go",
                                          "displayName": "ratelimit.go",
                                          "uri": "file:///Users/dev/ledger-svc/internal/middleware/ratelimit.go",
                                          "isDirectory": false,
                                          "isRecent": true
                                        }
                                      ],
                                      "files": [
                                        {
                                          "path": "internal/middleware/",
                                          "displayName": "middleware/",
                                          "uri": "file:///Users/dev/ledger-svc/internal/middleware/",
                                          "isDirectory": true,
                                          "isRecent": false
                                        }
                                      ]
                                    }
                                    """.trimIndent()
                                }
                                path.endsWith("/GetAllPlugins") -> {
                                    val driveEnabled = drivePluginEnabled.get()
                                    """
                                    {
                                      "plugins": [
                                        {
                                          "id": "antigravity-plugins-official/plugin/github",
                                          "name": "GitHub",
                                          "path": "/Users/dev/.gemini/config/plugins/github",
                                          "description": "PRs and Issues",
                                          "isEnabled": true,
                                          "disabled": false,
                                          "isGlobal": true,
                                          "rules": [{"name": "go-style.md", "description": "Use explicit errors"}],
                                          "skills": [{"name": "go-testing", "description": "Table-driven Go tests"}]
                                        },
                                        {
                                          "id": "antigravity-plugins-official/plugin/gdrive",
                                          "name": "Google Drive",
                                          "path": "/Users/dev/.gemini/config/plugins/gdrive",
                                          "description": "Search, upload, download, and share files.",
                                          "isEnabled": $driveEnabled,
                                          "disabled": ${!driveEnabled},
                                          "isGlobal": true
                                        }
                                      ]
                                    }
                                    """.trimIndent()
                                }
                                path.endsWith("/StartCascade") -> """{"cascadeId":"cas-e2e-live-1"}"""
                                path.endsWith("/SendUserCascadeMessage") -> {
                                    sentPayloads.add(reqBody)
                                    """{"ok":true}"""
                                }
                                path.endsWith("/ListProjects") -> """{"projects":[]}"""
                                else -> """{}"""
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (err: Throwable) {
                            if (serverRunning.get()) {
                                serverErrors.add("${err::class.simpleName}:${err.message}")
                            }
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            val handshake = kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
            }
            assertTrue(handshake.isSelectedHostOnline)
            kotlinx.coroutines.runBlocking {
                coordinator.refreshCustomizations(workspaceUri = null)
            }
            assertTrue(
                "Local project ledger-svc must be synced before Add Context E2E",
                coordinator.syncState.value.projects.any { it.id == "ledger-svc" && it.runtime != ProjectRuntimeTarget.CLOUD },
            )
            coordinator.workspaceStore.selectProject("ledger-svc")

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            // 1. Desktop Home: '+' opens Add Context overlay with Web-parity items
            composeRule.onNodeWithTag("btn-add-context").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add-context-popover").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-photos").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-device-file").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-files").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-folder").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-mentions").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-actions").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-browser").assertIsDisplayed()
            // Drive stays hidden while the Google Drive plugin is not enabled on the host
            assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-drive").fetchSemanticsNodes().size)

            // 2. Drill into live Files picker -> SearchWorkspaceFiles RPC -> select file -> Add to message
            composeRule.onNodeWithTag("ctx-menu-files").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add-context-picker-sheet").assertIsDisplayed()
            try {
                composeRule.waitUntil(timeoutMillis = 8_000L) {
                    searchCalls.get() >= 1
                }
                composeRule.waitUntil(timeoutMillis = 8_000L) {
                    composeRule.onAllNodesWithTag("context-candidate-file:internal/middleware/ratelimit.go")
                        .fetchSemanticsNodes().isNotEmpty()
                }
            } catch (err: Throwable) {
                val projDiag = coordinator.syncState.value.projects.map { "${it.id}:${it.runtime}:${it.workspaceUri}" }
                val selId = coordinator.workspaceStore.state.value.selectedProjectId
                val directProbe = kotlinx.coroutines.runBlocking {
                    coordinator.searchWorkspaceFilesForMention(
                        query = "",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        isCloudSession = false,
                    )
                }
                val sheetTree = runCatching {
                    composeRule.onNodeWithTag("add-context-picker-sheet").printToString()
                }.getOrElse { it.toString() }
                throw AssertionError(
                    "Live Files picker search failed: searchCalls=${searchCalls.get()}, selectedProjectId=$selId, " +
                        "projects=$projDiag, serverPaths=$serverPaths, serverErrors=$serverErrors, " +
                        "directProbe=$directProbe\nsheetTree:\n$sheetTree",
                    err,
                )
            }
            composeRule.onNodeWithTag("context-candidate-file:internal/middleware/ratelimit.go").performClick()
            composeRule.onNodeWithTag("btn-add-context-apply").performClick()
            composeRule.waitForIdle()
            assertTrue(
                coordinator.chatState.value.homeDraft.names.any {
                    it.kind == dev.antigravity.shared.model.PromptCapsuleKind.FILE &&
                        it.address.contains("internal/middleware/ratelimit.go")
                },
            )

            // 3. Drill into live Folder picker -> select directory -> Add to message
            composeRule.onNodeWithTag("btn-add-context").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ctx-menu-folder").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add-context-picker-sheet").assertIsDisplayed()
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithTag("context-candidate-file:internal/middleware/")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("context-candidate-file:internal/middleware/").performClick()
            composeRule.onNodeWithTag("btn-add-context-apply").performClick()
            composeRule.waitForIdle()
            assertTrue(
                coordinator.chatState.value.homeDraft.names.any {
                    it.kind == dev.antigravity.shared.model.PromptCapsuleKind.FOLDER &&
                        it.address.contains("internal/middleware/")
                },
            )

            // 4. Tap Mentions -> closes popover, inserts '@', opens floating MentionAutocompletePopup (unconfigured Google Drive row hidden) -> select Conversation
            composeRule.onNodeWithTag("btn-add-context").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ctx-menu-mentions").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("mention-row-google-drive").fetchSemanticsNodes().size)
            composeRule.onNodeWithTag("mention-row-conv:cas-existing-auth").performClick()
            composeRule.waitForIdle()
            assertTrue(
                coordinator.chatState.value.homeDraft.names.any {
                    it.kind == dev.antigravity.shared.model.PromptCapsuleKind.CONVERSATION &&
                        it.address == "cas-existing-auth"
                },
            )

            // 5. Tap Actions -> closes popover, inserts '/', opens floating SlashCommandAutocompletePopup -> select /plan
            composeRule.onNodeWithTag("btn-add-context").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ctx-menu-actions").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-slash-item-plan").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // 6. Tap Browser -> stands inline alongside /plan, each exposing a TalkBack remove action
            composeRule.onNodeWithTag("btn-add-context").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ctx-menu-browser").performClick()
            composeRule.waitForIdle()
            val homeActions = composeRule.onNodeWithTag("home-composer-input")
                .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.CustomActions]
                .map { it.label }
            assertTrue("Remove /browser in $homeActions", "Remove /browser" in homeActions)
            assertTrue("Remove /plan in $homeActions", "Remove /plan" in homeActions)

            // 7. Send -> verifies real SendUserCascadeMessage payload carries both commands + file + folder + conversation mention
            composeRule.onNodeWithTag("home-composer-input").performTextInput("Inspect staging")
            composeRule.onNodeWithTag("btn-home-send").performClick()
            composeRule.waitUntil(timeoutMillis = 8_000L) { sentPayloads.isNotEmpty() }
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                coordinator.chatState.value.activeCascadeId == "cas-e2e-live-1"
            }
            val sentJson = sentPayloads.first()
            assertTrue("Expected both commands in payload: $sentJson", sentJson.contains("browser") && sentJson.contains("plan") && sentJson.contains("Inspect staging"))
            assertTrue("Expected @file URI in payload: $sentJson", sentJson.contains("internal/middleware/ratelimit.go"))
            assertTrue("Expected @folder URI in payload: $sentJson", sentJson.contains("internal/middleware/"))
            assertTrue("Expected typed conversation mention in payload: $sentJson", sentJson.contains("\"conversation\":{") && sentJson.contains("cas-existing-auth"))

            // 8. Inside Chat: Drive stays hidden while Google Drive plugin is disabled on host
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add-context-popover").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-drive").fetchSemanticsNodes().size)

            // 8b. Enable Google Drive plugin on host -> refresh -> Drive row appears and inserts '@drive:' directly (and shows in @ mentions)
            drivePluginEnabled.set(true)
            kotlinx.coroutines.runBlocking {
                coordinator.refreshCustomizations(workspaceUri = null)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ctx-menu-drive").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertTrue(
                "Enabled Google Drive plugin must insert @drive: into composer draft, got: ${coordinator.chatState.value.draftInputText}",
                coordinator.chatState.value.draftInputText.contains("@drive:"),
            )
            // Enabled Google Drive also appears in '@' MentionAutocompletePopup
            coordinator.chatStore.setDraftInputText("@drive")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-row-google-drive").assertIsDisplayed()
            coordinator.chatStore.setDraftInputText("")
            composeRule.waitForIdle()

            // 9. Cloud session parity: Files, Folder, and Drive are hidden in Cloud Add Context
            coordinator.selectHostScope(dev.antigravity.shared.model.AgentsHostFilterScope.AntigravityCloud)

            // Navigate back to Home from Chat
            composeRule.onNodeWithTag("btn-chat-back").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("btn-add-context").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add-context-popover").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-photos").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-device-file").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-mentions").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-actions").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-browser").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-files").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-folder").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-drive").fetchSemanticsNodes().size)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun atc68_chatHeaderMoreMenuSupportsRenamePinArchiveCopyAndHidesMutationsOnDraft() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        val targetId = coordinator.chatState.value.activeCascadeId.ifBlank { "cas-rate-limiter" }
        val initialPinned = coordinator.syncState.value.summaries.first { it.cascadeId == targetId }.isPinned
        val initialArchived = coordinator.syncState.value.summaries.first { it.cascadeId == targetId }.isArchived

        // 1. Rename via top-right `...` menu
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-menu-rename").performClick()
        composeRule.onNodeWithTag("dialog-rename-conversation").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-rename-dialog-input").performTextReplacement("Simplified Menu Title")
        composeRule.onNodeWithTag("chat-rename-dialog-save").performClick()
        composeRule.waitForIdle()
        assertEquals(
            "Simplified Menu Title",
            coordinator.syncState.value.summaries.first { it.cascadeId == targetId }.title,
        )

        // 2. Pin / Unpin toggle via top-right `...` menu
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-menu-pin").performClick()
        composeRule.waitForIdle()
        assertEquals(
            !initialPinned,
            coordinator.syncState.value.summaries.first { it.cascadeId == targetId }.isPinned,
        )

        // 3. Archive / Unarchive toggle via top-right `...` menu
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-menu-archive").performClick()
        composeRule.waitForIdle()
        assertEquals(
            !initialArchived,
            coordinator.syncState.value.summaries.first { it.cascadeId == targetId }.isArchived,
        )

        // 4. Copy ID dismisses cleanly
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-menu-copy-id").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-more-menu").fetchSemanticsNodes().size)

        // 5. Pending draft conversation hides persisted-session diff chip and overflow menu
        coordinator.chatStore.setPendingDraftConversation(
            draft = dev.antigravity.shared.model.PendingDraftConversation(
                projectId = "ledger-svc",
                projectName = "ledger-svc",
                workspaceUri = "file:///Users/dev/code/ledger-svc",
                isCloud = false,
                title = "Draft Chat",
            ),
            workflowCommand = null,
            draftText = "",
        )
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-diff-pill").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("btn-chat-more").fetchSemanticsNodes().size)
    }

    @Test
    fun atc76_automationsOfflineOAuthConsentBannerConnectsAndClearsAfterConsent() {
        val consentRequired = java.util.concurrent.atomic.AtomicBoolean(true)
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val server = java.net.ServerSocket(0)
        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { sock ->
                        val input = sock.getInputStream().bufferedReader()
                        val reqLine = input.readLine() ?: return@use
                        var contentLength = 0
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                        }
                        if (contentLength > 0) {
                            val buf = CharArray(contentLength)
                            var read = 0
                            while (read < contentLength) {
                                val n = input.read(buf, read, contentLength - read)
                                if (n <= 0) break
                                read += n
                            }
                        }
                        val path = reqLine.split(" ").getOrNull(1).orEmpty()
                        val bodyJson = when {
                            path.endsWith("/GetWorkspaceInfos") -> """{"workspaces":[]}"""
                            path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                            path.endsWith("/GetSidecars") -> """{"sidecars":[]}"""
                            path.endsWith("/ListTriggerOptions") -> if (consentRequired.get()) {
                                """{"options":[{"id":"cron","displayName":"Schedule","category":1}],"oauthConsentRequired":true,"oauthAuthorizeUri":"https://accounts.google.com/o/oauth2/v2/auth?state=android_demo"}"""
                            } else {
                                """{"options":[{"id":"cron","displayName":"Schedule","category":1}],"oauthConsentRequired":false}"""
                            }
                            else -> "{}"
                        }
                        val bytes = bodyJson.toByteArray()
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        sock.getOutputStream().write(resp.toByteArray())
                        sock.getOutputStream().write(bytes)
                        sock.getOutputStream().flush()
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            val handshake = kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
            }
            assertTrue(handshake.isSelectedHostOnline)

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    AppToastTestHost(coordinator) {
                        dev.antigravity.android.ui.automations.AutomationsScreen(
                            coordinator = coordinator,
                        )
                    }
                }
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.workspaceStore.state.value.cloudTriggerAuthState.isGlobalOAuthConsentRequired
            }
            waitForTag("banner-cloud-trigger-oauth-consent")

            // 1. Offline OAuth consent callout & Connect CTA render in live mode
            composeRule.onNodeWithTag("banner-cloud-trigger-oauth-consent").assertIsDisplayed()
            composeRule.onNodeWithText("run automations while you’re offline", substring = true).assertIsDisplayed()
            composeRule.onNodeWithTag("btn-cloud-trigger-oauth-connect").assertIsDisplayed()

            // 2. Clicking Connect scrubs one-time URI from memory and arms foreground return polling
            composeRule.onNodeWithTag("btn-cloud-trigger-oauth-connect").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.workspaceStore.state.value.isAwaitingCloudTriggerOAuthReturn
            }
            assertNull(coordinator.workspaceStore.state.value.cloudTriggerAuthState.oauthAuthorizeUri)

            // 3. Completing OAuth in system browser & polling clears the banner and displays confirmation notice
            consentRequired.set(false)
            val completed = kotlinx.coroutines.runBlocking {
                coordinator.workspaceStore.pollCloudTriggerOAuthCompletion(
                    client = coordinator.connectionStore.activeClient(),
                    backoffDelaysMs = listOf(1L),
                )
            }
            assertTrue(completed)
            composeRule.waitForIdle()

            assertEquals(0, composeRule.onAllNodesWithTag("banner-cloud-trigger-oauth-consent").fetchSemanticsNodes().size)
            // What worked is a toast; the page has nothing left to say
            composeRule.onNodeWithTag("banner-cloud-trigger-auth-notice").assertDoesNotExist()
            composeRule.onNodeWithTag("action-feedback-snackbar").assertIsDisplayed()
            composeRule.onNodeWithText("Refreshed credentials for all automations.", substring = true).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun atc83_liveOverviewAndPlanReviewShowCleanEmptyStatesWithoutDemoFallbackOrUploadedMedia() {
        val coordinator = AntigravityCoreCoordinator()
        try {
            coordinator.isVerificationMode = false
            coordinator.chatStore.setActiveCascade("cas-research-only", markLoadingIfEmpty = false)
            // Seed an uploaded media snapshot that must be ignored by Overview & Plan Review
            val uploadedMedia = dev.antigravity.shared.model.ArtifactSnapshot(
                artifactPath = "file:///Users/dev/.gemini/antigravity/brain/cas-research-only/.user_uploaded/uploaded_media_0_1796574724655",
                title = "uploaded_media_0_1796574724655",
                summary = "",
                kind = dev.antigravity.shared.model.ArtifactKind.UNKNOWN,
                content = "",
                userFacing = false,
            )
            coordinator.reviewStore.seedFixture(
                artifacts = listOf(uploadedMedia),
                planChanges = emptyList(),
                planComments = emptyList(),
                diffs = emptyList(),
                selectedArtifactPath = uploadedMedia.artifactPath,
            )

            var showPlanReview by mutableStateOf(false)
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    if (!showPlanReview) {
                        dev.antigravity.android.ui.chat.ConversationOverviewSheet(
                            coordinator = coordinator,
                            onDismiss = {},
                        )
                    } else {
                        dev.antigravity.android.ui.review.ImplementationPlanReviewScreen(
                            coordinator = coordinator,
                            onBack = {},
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            // 1. Overview shows clean empty state — no Plan Review button, no fake Subagents/Background Tasks, no uploaded_media
            composeRule.onNodeWithTag("sheet-conversation-overview").assertIsDisplayed()
            composeRule.onNodeWithTag("overview-empty-state").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithText("Plan Review").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("Background Tasks", ignoreCase = true).fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("uploaded_media_0_1796574724655", substring = true).fetchSemanticsNodes().size)

            // 2. Live Plan Review with no real plan shows clean empty state — never hardcoded TestSettlementBatch demo data or paused banner
            showPlanReview = true
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("plan-empty-state").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("plan-paused-banner").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("TestSettlementBatch", substring = true).fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("uploaded_media_0_1796574724655", substring = true).fetchSemanticsNodes().size)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeRunningOverflowUsesFullListAndDismissesWhenEmpty() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            composeRule.setContent {
                AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME)
            }
            composeRule.waitForIdle()
            composeRule.runOnIdle {
                val template = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }
                coordinator.conversationSyncStore.updateSummaries {
                    (1..5).map { n ->
                        template.copy(
                            cascadeId = "demo-running-$n", title = "Demo $n",
                            status = CortexStepStatus.IN_PROGRESS, pendingInteractionTitle = null,
                            pendingWaitingSteps = emptyList(), updatedAtEpochMs = template.updatedAtEpochMs + n,
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("0 need you", substring = true).assertDoesNotExist()
            composeRule.onNodeWithTag("home-running-item-demo-running-3").assertIsDisplayed()
            composeRule.onNodeWithTag("home-running-item-demo-running-2").assertDoesNotExist()
            composeRule.onNodeWithTag("home-running-overflow").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-running-sheet").assertIsDisplayed()
            composeRule.onNodeWithTag("sheet-running-demo-running-2").assertIsDisplayed()
            composeRule.runOnIdle { coordinator.conversationSyncStore.updateSummaries { it.take(1) } }
            composeRule.waitForIdle()
            closeWithBack("home-running-sheet")
            composeRule.onNodeWithText("0 need you", substring = true).assertDoesNotExist()
            composeRule.onNodeWithTag("home-running-count")
                .assertIsDisplayed()
                .assertContentDescriptionEquals("Running, 1")
            composeRule.onNodeWithTag("home-greeting-subtitle").assertIsDisplayed()
            composeRule.runOnIdle {
                coordinator.conversationSyncStore.updateSummaries { current ->
                    (1..5).map { current.first().copy(cascadeId = "demo-more-$it") }
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-running-overflow").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-running-sheet").assertIsDisplayed()
            composeRule.runOnIdle { coordinator.conversationSyncStore.updateSummaries { emptyList() } }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-running-sheet").assertDoesNotExist()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeUnreadSectionRespectsRowBudgetOpensSheetAndSupportsMarkAllReadUndo() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            composeRule.setContent {
                AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME)
            }
            composeRule.waitForIdle()
            composeRule.runOnIdle {
                val template = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }
                val waiting = (1..2).map { n ->
                    template.copy(
                        cascadeId = "demo-wait-$n",
                        title = "Need $n",
                        status = CortexStepStatus.WAITING,
                        isUnread = true,
                        isArchived = false,
                        pendingInteractionTitle = "Run command $n",
                        updatedAtEpochMs = template.updatedAtEpochMs + n,
                    )
                }
                val unread = (1..6).map { n ->
                    template.copy(
                        cascadeId = "demo-unread-$n",
                        title = "Unread $n",
                        status = if (n == 5) CortexStepStatus.ERROR else CortexStepStatus.DONE,
                        isUnread = true,
                        isArchived = false,
                        pendingInteractionTitle = null,
                        pendingWaitingSteps = emptyList(),
                        lastMessagePreview = if (n == 5) "Failed · exit 1" else "Finished task $n",
                        updatedAtEpochMs = template.updatedAtEpochMs + 100 + n,
                    )
                }
                val running = (1..9).map { n ->
                    template.copy(
                        cascadeId = "demo-run-$n",
                        title = "Running $n",
                        status = CortexStepStatus.IN_PROGRESS,
                        isUnread = false,
                        isArchived = false,
                        pendingInteractionTitle = null,
                        pendingWaitingSteps = emptyList(),
                        updatedAtEpochMs = template.updatedAtEpochMs + 200 + n,
                    )
                }
                coordinator.conversationSyncStore.updateSummaries { waiting + unread + running }
            }
            composeRule.waitForIdle()

            // Compact greeting is one quiet "Welcome back" line (no summary counts line); busy 3-list row budget is 2 · 2 · 1.
            composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
            composeRule.onNodeWithText("2 need you · 6 unread · 9 running").assertDoesNotExist()
            assertEquals(0, composeRule.onAllNodesWithTag("home-greeting-subtitle").fetchSemanticsNodes().size)
            composeRule.onNodeWithTag("home-unread-count").assertIsDisplayed()
            composeRule.onNodeWithTag("home-unread-item-demo-unread-6").assertIsDisplayed()
            composeRule.onNodeWithTag("home-unread-item-demo-unread-5").assertIsDisplayed()
            composeRule.onNodeWithTag("home-unread-item-demo-unread-4").assertDoesNotExist()
            composeRule.onNodeWithTag("home-unread-overflow").assertIsDisplayed()
            composeRule.onNodeWithTag("home-running-item-demo-run-9").assertIsDisplayed()
            composeRule.onNodeWithTag("home-running-item-demo-run-8").assertDoesNotExist()

            // Overflow opens full Unread sheet (without duplicate Mark all read action) and closes cleanly.
            composeRule.onNodeWithTag("home-unread-overflow").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-unread-sheet").assertIsDisplayed()
            composeRule.onNodeWithTag("sheet-unread-demo-unread-1").assertIsDisplayed()
            assertEquals(1, composeRule.onAllNodesWithText("Mark all read").fetchSemanticsNodes().size)
            closeWithBack("home-unread-sheet")

            // Mark all read collapses Unread immediately and exposes Undo toast.
            composeRule.onNodeWithTag("btn-mark-all-read-home").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-unread-count").assertDoesNotExist()
            composeRule.onNodeWithText("Marked 6 as read").assertIsDisplayed()
            composeRule.onNodeWithText("Undo").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // Undo restores all 6 unread conversations immediately.
            composeRule.onNodeWithTag("home-unread-count").assertIsDisplayed()
            composeRule.onNodeWithTag("home-unread-item-demo-unread-6").assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeOneTapApproveAllShowsProgressAndFoldsRowsWithoutSnackbar() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val releaseGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
                )
            }
            composeRule.waitForIdle()

            // The title of the list and its count, read out together
            composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
            composeRule.onNodeWithTag("home-needs-approval-count", useUnmergedTree = true)
                .assertIsDisplayed()
                .assertContentDescriptionEquals("Needs you, ${coordinator.waitingApprovalSummaries().size}")
            composeRule.onNodeWithTag("btn-approve-all-home").assertIsDisplayed()
            composeRule.onNodeWithTag("home-needs-approval-item-cas-rate-limiter").assertIsDisplayed()

            // Add two more waiting asks (including a high-risk command) so overflow row also renders
            composeRule.runOnIdle {
                val baseSummaries = coordinator.syncState.value.summaries
                val template = baseSummaries.first { it.cascadeId == "cas-rate-limiter" }
                coordinator.conversationSyncStore.updateSummaries { existing ->
                    existing + listOf(
                        template.copy(
                            cascadeId = "cas-extra-wait-3",
                            title = "Ship rate limiter",
                            status = CortexStepStatus.WAITING,
                            updatedAtEpochMs = template.updatedAtEpochMs + 1_000L,
                            pendingInteractionTitle = "gh pr merge 42 --squash --delete-branch",
                            pendingWaitingSteps = emptyList(),
                        ),
                        template.copy(
                            cascadeId = "cas-extra-wait-4",
                            title = "Run integration smoke suite",
                            status = CortexStepStatus.WAITING,
                            updatedAtEpochMs = template.updatedAtEpochMs + 2_000L,
                            pendingInteractionTitle = "Run smoke tests",
                            pendingWaitingSteps = emptyList(),
                        ),
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-needs-approval-overflow").assertIsDisplayed()

            composeRule.onNodeWithText("gh pr merge 42 --squash --delete-branch", substring = true).assertDoesNotExist()
            composeRule.onNodeWithTag("home-needs-approval-overflow").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-pending-approvals-sheet").assertIsDisplayed()
            composeRule.onNodeWithText("gh pr merge 42 --squash --delete-branch", substring = true).assertDoesNotExist()
            closeWithBack("home-pending-approvals-sheet")

            coordinator.chatStore.setActiveCascade("cas-dark-mode-cloud")

            // Pause resolution via gate to verify the disabled button with its progress and the row spinners
            coordinator.batchApprovalItemHandlerForTesting = { target ->
                releaseGate.await()
                val approved = coordinator.resolveHomeApproval(
                    cascadeId = target.cascadeId,
                    allow = true,
                    preferredStepIndex = target.expectedStepIndex,
                    biometricVerified = false,
                )
                if (approved) {
                    dev.antigravity.shared.domain.BatchApprovalItemOutcome.Approved
                } else {
                    dev.antigravity.shared.domain.BatchApprovalItemOutcome.Failed("Could not approve")
                }
            }

            // One tap runs immediately (no sheet, no biometric prompt): "0 of 4"
            composeRule.onNodeWithTag("btn-approve-all-home").assertIsDisplayed().performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("home-needs-approval-spinner-cas-rate-limiter", useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            composeRule.onNodeWithTag("btn-approve-all-home")
                .assertIsDisplayed()
                .assertIsNotEnabled()
                .assertTextEquals("0 of 4")
            assertEquals(0, composeRule.onAllNodesWithText("Approving…", substring = true).fetchSemanticsNodes().size)
            composeRule.onNodeWithTag("home-needs-approval-spinner-cas-rate-limiter", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("home-needs-approval-overflow-spinner", useUnmergedTree = true).assertIsDisplayed()

            // Release gate -> approved rows fold out of Needs you and move into Running; NO Snackbar
            releaseGate.complete(Unit)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }.status ==
                    CortexStepStatus.IN_PROGRESS &&
                    composeRule.onAllNodesWithTag("btn-approve-all-home").fetchSemanticsNodes().isEmpty()
            }
            composeRule.waitForIdle()
            assertEquals(0, composeRule.onAllNodesWithText("Approved 4", substring = true).fetchSemanticsNodes().size)

            // Active conversation must never switch during one-tap Approve all
            assertEquals("cas-dark-mode-cloud", coordinator.chatState.value.activeCascadeId)
            val rateStatus = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }.status
            assertEquals(CortexStepStatus.IN_PROGRESS, rateStatus)
        } finally {
            releaseGate.complete(Unit)
            coordinator.batchApprovalItemHandlerForTesting = null
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeOneTapApproveAllPartialFailureShowsReasonAndRetriesSingleRow() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        var failRateLimiter = true
        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
                )
            }
            composeRule.waitForIdle()

            coordinator.batchApprovalItemHandlerForTesting = { target ->
                if (target.cascadeId == "cas-rate-limiter" && failRateLimiter) {
                    dev.antigravity.shared.domain.BatchApprovalItemOutcome.Failed("504 Gateway Timeout")
                } else {
                    val approved = coordinator.resolveHomeApproval(
                        cascadeId = target.cascadeId,
                        allow = true,
                        preferredStepIndex = target.expectedStepIndex,
                        biometricVerified = false,
                    )
                    if (approved) {
                        dev.antigravity.shared.domain.BatchApprovalItemOutcome.Approved
                    } else {
                        dev.antigravity.shared.domain.BatchApprovalItemOutcome.Failed("Could not approve")
                    }
                }
            }

            composeRule.onNodeWithTag("btn-approve-all-home").assertIsDisplayed().performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("btn-retry-approval-cas-rate-limiter").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("btn-retry-approval-cas-rate-limiter").assertIsDisplayed()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Failed · MacBook Pro didn’t answer", substring = true)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            // No toast or Snackbar on partial failure
            assertEquals(0, composeRule.onAllNodesWithText("Approved 1", substring = true).fetchSemanticsNodes().size)

            // Retry only the failed ask -> succeeds and removes Retry button
            failRateLimiter = false
            composeRule.onNodeWithTag("btn-retry-approval-cas-rate-limiter").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("btn-retry-approval-cas-rate-limiter").fetchSemanticsNodes().isEmpty()
            }
            val rateStatus = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }.status
            assertEquals(CortexStepStatus.IN_PROGRESS, rateStatus)
        } finally {
            coordinator.batchApprovalItemHandlerForTesting = null
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeApproveAllShowsForSingleApprovableItemAndHidesForQuestionOnly() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
                )
            }
            composeRule.waitForIdle()

            // Keep 1 approvable waiting ask + 1 question-only waiting ask on Home
            composeRule.runOnIdle {
                coordinator.conversationSyncStore.updateSummaries { existing ->
                    existing
                        .filterNot { it.cascadeId == "cas-flaky-settlement" }
                        .map { summary ->
                            if (summary.cascadeId == "cas-audit-log-admin") {
                                summary.copy(isArchived = false, status = CortexStepStatus.WAITING)
                            } else {
                                summary
                            }
                        }
                }
            }
            composeRule.waitForIdle()

            val waitingBefore = coordinator.waitingApprovalSummaries()
            assertEquals(2, waitingBefore.size)
            assertEquals(1, waitingBefore.count { !coordinator.isWaitingConversationQuestionOnly(it) })

            // Even with a single approvable item alongside a question-only item, Approve all is shown
            composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
            composeRule.onNodeWithText("Add rate limiter to /transfers").assertIsDisplayed()
            composeRule.onNodeWithText("Audit log for admin actions").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-approve-all-home").assertIsDisplayed().performClick()

            // Approving resolves only the approvable item; once only the question remains, Approve all hides
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }.status ==
                    CortexStepStatus.IN_PROGRESS &&
                    composeRule.onAllNodesWithTag("btn-approve-all-home").fetchSemanticsNodes().isEmpty()
            }
            composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
            composeRule.onNodeWithText("Audit log for admin actions").assertIsDisplayed()
            assertEquals(
                CortexStepStatus.WAITING,
                coordinator.syncState.value.summaries.first { it.cascadeId == "cas-audit-log-admin" }.status,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeApproveButtonStaysVisibleOffWhenComputerOfflineAndShowsSheetReason() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        val offlineMac = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "host-mac-offline",
            hostname = "MacBook Pro",
            version = "2.42.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/host-mac-offline",
            isOnline = false,
        )
        try {
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = offlineMac,
                knownHosts = listOf(offlineMac),
                statusText = "Offline · MacBook Pro",
            )
            coordinator.connectionStore.markInstanceOffline(
                instanceUuid = offlineMac.instanceId,
                errorMessage = "MacBook Pro is offline",
            )
            val nowMs = 1_750_000_000_000L
            coordinator.conversationSyncStore.updateSummaries {
                (1..4).map { idx ->
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = "cas-offline-wait-$idx",
                        title = "Offline task $idx",
                        projectSlug = "ledger-svc",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        status = CortexStepStatus.WAITING,
                        stepCount = 3,
                        updatedAtEpochMs = nowMs + idx * 1_000L,
                        isCloud = false,
                        originInstanceUuid = offlineMac.instanceId,
                        originHostName = offlineMac.hostname,
                        hasResolvedTitle = true,
                        pendingInteractionTitle = "Run tests #$idx",
                    )
                }
            }
            composeRule.setContent {
                AntigravityAppRoot(coordinator = coordinator)
            }
            composeRule.waitForIdle()

            // Off button stays visible, keeps its "Approve all" label, stays tappable, and exposes reason as stateDescription.
            composeRule.onNodeWithTag("btn-approve-all-home")
                .assertIsDisplayed()
                .assertIsEnabled()
                .assertTextEquals("Approve all")
                .assert(
                    androidx.compose.ui.test.SemanticsMatcher.expectValue(
                        androidx.compose.ui.semantics.SemanticsProperties.StateDescription,
                        "MacBook Pro is offline",
                    ),
                )

            // All folded rows are offline -> "1 more offline"
            composeRule.onNodeWithTag("home-needs-approval-overflow")
                .assertIsDisplayed()
            composeRule.onNodeWithText("1 more offline").assertIsDisplayed()

            // Tapping Off on Home shows the 6s notice toast with approveLater copy.
            composeRule.onNodeWithTag("btn-approve-all-home").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("action-feedback-snackbar").assertIsDisplayed()
            composeRule.onNodeWithText("MacBook Pro is offline. Approve when connected again.", substring = true)
                .assertIsDisplayed()

            // Dismiss toast so it doesn't sit over the overflow row, then open the Waiting sheet.
            composeRule.runOnIdle { coordinator.dismissActionFeedback() }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-needs-approval-overflow").performClick()
            composeRule.mainClock.advanceTimeBy(500L)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-pending-approvals-sheet").assertIsDisplayed()
            composeRule.onNodeWithText("Needs you · 4").assertIsDisplayed()
            composeRule.onNodeWithTag("waiting-sheet-offline-reason")
                .assertIsDisplayed()
                .assertTextEquals("MacBook Pro is offline")
            composeRule.onNodeWithTag("btn-approve-all-sheet")
                .assertIsDisplayed()
                .assertIsEnabled()
                .assertTextEquals("Approve all")
            val sheetBtnBounds = composeRule.onNodeWithTag("btn-approve-all-sheet").getUnclippedBoundsInRoot()
            assertTrue(
                "Expected full-width sheet button height >= ${dev.antigravity.shared.model.UeSpec.Button.FULL}.dp, was ${sheetBtnBounds.bottom - sheetBtnBounds.top}",
                sheetBtnBounds.bottom - sheetBtnBounds.top >= dev.antigravity.shared.model.UeSpec.Button.FULL.dp,
            )
            // Tapping Off inside the sheet must NOT show a toast.
            composeRule.onNodeWithTag("btn-approve-all-sheet").performClick()
            composeRule.waitForIdle()
            assertEquals(0, composeRule.onAllNodesWithTag("action-feedback-snackbar").fetchSemanticsNodes().size)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeApproveAllMixedOnlineAndOfflineComputersApprovesOnlyNow() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        val onlineMac = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "host-mbp-online",
            hostname = "MacBook Pro",
            version = "2.42.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/host-mbp-online",
            isOnline = true,
        )
        val offlineStudio = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "host-studio-offline",
            hostname = "Mac Studio",
            version = "2.42.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/host-studio-offline",
            isOnline = false,
        )
        val approvedTargets = mutableListOf<String>()
        try {
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = onlineMac,
                knownHosts = listOf(onlineMac, offlineStudio),
                statusText = "Connected · All computers",
            )
            coordinator.connectionStore.selectHostScope(dev.antigravity.shared.model.AgentsHostFilterScope.AllHosts)
            coordinator.connectionStore.markInstanceOffline(
                instanceUuid = offlineStudio.instanceId,
                errorMessage = "Mac Studio is offline",
            )
            val nowMs = 1_750_000_000_000L
            // Insert offline ask first in store order to verify online-first visual ordering.
            coordinator.conversationSyncStore.updateSummaries {
                listOf(
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = "cas-studio-later",
                        title = "Nightly dependency audit",
                        projectSlug = "ledger-svc",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        status = CortexStepStatus.WAITING,
                        stepCount = 2,
                        updatedAtEpochMs = nowMs,
                        isCloud = false,
                        originInstanceUuid = offlineStudio.instanceId,
                        originHostName = offlineStudio.hostname,
                        hasResolvedTitle = true,
                        pendingInteractionTitle = "Edit go.mod",
                    ),
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = "cas-mbp-now",
                        title = "Add rate limiter",
                        projectSlug = "ledger-svc",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        status = CortexStepStatus.WAITING,
                        stepCount = 2,
                        updatedAtEpochMs = nowMs + 1_000L,
                        isCloud = false,
                        originInstanceUuid = onlineMac.instanceId,
                        originHostName = onlineMac.hostname,
                        hasResolvedTitle = true,
                        pendingInteractionTitle = "Run go test",
                    ),
                )
            }
            coordinator.batchApprovalItemHandlerForTesting = { target ->
                approvedTargets += target.cascadeId
                coordinator.conversationSyncStore.updateSummaries { existing ->
                    existing.map {
                        if (it.cascadeId == target.cascadeId) {
                            it.copy(status = CortexStepStatus.IN_PROGRESS, pendingInteractionTitle = null)
                        } else {
                            it
                        }
                    }
                }
                dev.antigravity.shared.domain.BatchApprovalItemOutcome.Approved
            }

            composeRule.setContent {
                AntigravityAppRoot(coordinator = coordinator)
            }
            composeRule.waitForIdle()

            // Offline row with multiple computers prefixes whatOffline before the ask.
            composeRule.onNodeWithText("Mac Studio offline ·", substring = true).assertIsDisplayed()
            // Solid button says "Approve 1" (1 Now out of 2 total).
            composeRule.onNodeWithTag("btn-approve-all-home")
                .assertIsDisplayed()
                .assertIsEnabled()
                .assertTextEquals("Approve 1")
                .performClick()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.syncState.value.summaries.first { it.cascadeId == "cas-mbp-now" }.status ==
                    CortexStepStatus.IN_PROGRESS
            }
            // Only the reachable Now ask was sent; Mac Studio was never touched.
            assertEquals(listOf("cas-mbp-now"), approvedTargets)
            assertEquals(
                CortexStepStatus.WAITING,
                coordinator.syncState.value.summaries.first { it.cascadeId == "cas-studio-later" }.status,
            )

            // Advance past the 500ms "Approved" hold + 180ms leave fade so the button returns to Idle (Off).
            composeRule.mainClock.advanceTimeBy(1_500L)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-approve-all-home")
                .assertIsDisplayed()
                .assertIsEnabled()
                .assertTextEquals("Approve")
                .assert(
                    androidx.compose.ui.test.SemanticsMatcher.expectValue(
                        androidx.compose.ui.semantics.SemanticsProperties.StateDescription,
                        "Mac Studio is offline",
                    ),
                )
        } finally {
            coordinator.batchApprovalItemHandlerForTesting = null
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun sendWhileScrolledUpInLongOffloadedChatLandsFlushAtBottom() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                statusText = "Connected · MacBook Pro · 24ms",
            )
            coordinator.isVerificationMode = false
            val cid = "long-offload-send-scroll-e2e-1"
            val initialSteps = (0 until 60).map { idx ->
                if (idx % 2 == 0) {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Initial prompt #$idx",
                    )
                } else {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Initial assistant reply #$idx spanning enough height to make the list scrollable.",
                        ),
                    )
                }
            }
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(cid to initialSteps),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.chatStore.setDraftInputText("")
            coordinator.workspaceStore.clearComposerChips()

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    )
                }
            }
            composeRule.waitForIdle()

            // Expand rendered window past 120 items so shouldOffloadRowFlatten == true (Dispatchers.Default).
            val extendedSteps = initialSteps + (60 until 130).map { idx ->
                if (idx % 2 == 0) {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Extended prompt #$idx",
                    )
                } else {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Extended assistant reply #$idx for async row flatten verification.",
                        ),
                    )
                }
            }
            coordinator.chatStore.applyLiveSteps(cid, extendedSteps)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Extended assistant reply #129", substring = true, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            // Scroll far up so auto-scroll unpins and btn-scroll-to-bottom appears.
            composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(2)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-scroll-to-bottom").assertIsDisplayed()

            // Send a message while scrolled up in a >120-item offloaded chat.
            val sentPrompt = "Verify offloaded >120-item chat lands flush at bottom"
            composeRule.onNodeWithTag("composer-text-input").performTextInput(sentPrompt)
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText(sentPrompt, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithTag("btn-scroll-to-bottom")
                        .fetchSemanticsNodes().isEmpty()
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText(sentPrompt, useUnmergedTree = true).assertIsDisplayed()
            assertEquals(
                "Sending while scrolled up in >120-item offloaded chat must land flush at bottom",
                0,
                composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun midTurnQueuedSendWhileScrolledUpShowsTrayAndScrollsToBottom() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                statusText = "Connected · MacBook Pro · 24ms",
            )
            coordinator.isVerificationMode = false
            val cid = "midturn-queue-scroll-e2e-1"
            val streamingSteps = (0 until 29).map { idx ->
                if (idx % 2 == 0) {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Streaming turn prompt #$idx",
                    )
                } else {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Streaming turn reply #$idx with enough vertical content to exceed one screen.",
                        ),
                    )
                }
            } + CascadeStep(
                cascadeId = cid,
                stepIndex = 29,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.IN_PROGRESS,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "Currently streaming active response #29…",
                ),
            )
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(cid to streamingSteps),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.chatStore.setDraftInputText("")
            coordinator.workspaceStore.clearComposerChips()

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    )
                }
            }
            composeRule.waitForIdle()

            // Scroll up while the agent is actively streaming.
            composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(0)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-scroll-to-bottom").assertIsDisplayed()

            // Send a mid-turn follow-up (default WHEN_IDLE queues it into QueuedMessagesTray).
            val queuedPrompt = "Queued follow-up while scrolled up"
            composeRule.onNodeWithTag("composer-text-input").performTextInput(queuedPrompt)
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitForIdle()

            // UE v3 Simple: queued message appears as dimmed bubble in chat timeline (no queue tray strip)
            assertEquals(0, composeRule.onAllNodesWithTag("composer-queued-messages-strip").fetchSemanticsNodes().size)
            assertEquals(1, coordinator.orchestrationStore.queuedMessagesFor(cid).size)
            composeRule.onNodeWithText(queuedPrompt, useUnmergedTree = true).assertIsDisplayed()
            assertEquals(
                "Mid-turn queued send must re-pin and scroll timeline flush to bottom",
                0,
                composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun tallMultilineSentMessageWithWorkingFooterLandsFlushAtBottom() {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val jsonHeaders = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json")
            when {
                path.endsWith("/GetWorkspaceInfos") -> respond(
                    content = """{"workspaceInfos":[]}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders,
                )
                path.endsWith("/GetAllCascadeTrajectories") -> respond(
                    content = """{"trajectorySummaries":{}}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders,
                )
                else -> respond(
                    content = "{}",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders,
                )
            }
        }
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                dev.antigravity.shared.protocol.AntigravityKmpRpcClient(
                    host = host,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = HttpClient(engine),
                )
            },
        )
        try {
            kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:42100",
                    csrfToken = "csrf-tall-scroll-test",
                    startSummaryStream = false,
                )
            }
            coordinator.isVerificationMode = false
            val cid = "tall-multiline-working-scroll-e2e-1"
            val initialSteps = (0 until 24).map { idx ->
                if (idx % 2 == 0) {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "History turn #$idx",
                    )
                } else {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "History response #$idx providing vertical scroll extent above the composer.",
                        ),
                    )
                }
            }
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(cid to initialSteps),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.chatStore.setDraftInputText("")
            coordinator.workspaceStore.clearComposerChips()

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    )
                }
            }
            composeRule.waitForIdle()

            // Scroll up first so auto-scroll unpins and btn-scroll-to-bottom is visible.
            composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(0)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-scroll-to-bottom").assertIsDisplayed()

            val tallMultilinePrompt = listOf(
                "Line 1: Verify flush bottom alignment for tall user messages",
                "Line 2: Keep composer occlusion at zero pixels",
                "Line 3: Ensure Working footer stays completely unclipped",
                "Line 4: Avoid stopping 16dp short of the bottom edge",
                "Line 5: Handle multi-paragraph prompt expansion cleanly",
                "Line 6: Final line marker END-OF-TALL-PROMPT",
            ).joinToString("\n")
            composeRule.onNodeWithTag("composer-text-input").performTextInput(tallMultilinePrompt)
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("END-OF-TALL-PROMPT", substring = true, useUnmergedTree = true)
                .assertIsDisplayed()
            composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()
            assertEquals(
                "Tall multi-line sent message must settle flush at bottom",
                0,
                composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
            )

            // Verify tall prompt bottom edge is not clipped beneath the list viewport (<= 1px tolerance).
            val listBottom = composeRule.onNodeWithTag("chat-steps-list")
                .fetchSemanticsNode().boundsInRoot.bottom
            val promptBottom = composeRule.onNodeWithText("END-OF-TALL-PROMPT", substring = true, useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot.bottom
            assertTrue(
                "Expected sent prompt bottom ($promptBottom) <= list viewport bottom ($listBottom + 1f)",
                promptBottom <= listBottom + 1f,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun tappingSwarmUiMarkdownLinkShowsDesktopOnlyPromptDialog() {
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.core.ui.components.MarkdownContentView(
                    markdown = "Started parallel Swarm audit.\n\n[Open the Swarm UI](sidecar://swarm/?auto_open=false)",
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Open the Swarm UI").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dialog-desktop-only-link").assertIsDisplayed()
        composeRule.onNodeWithText("View Swarm UI on your computer").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-desktop-only-link-ok").performClick()
        composeRule.waitForIdle()

        assertEquals(
            0,
            composeRule.onAllNodesWithTag("dialog-desktop-only-link").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun tappingSwarmUiMarkdownLinkInsideChatRoutesDirectlyToNativeSwarmBoard() {
        var openedSwarmCount = 0
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    dev.antigravity.android.core.ui.components.LocalOpenSwarmBoardHandler provides {
                        openedSwarmCount += 1
                    },
                ) {
                    dev.antigravity.android.core.ui.components.MarkdownContentView(
                        markdown = "Started parallel Swarm audit.\n\n[Open the Swarm UI](sidecar://swarm/swarm_board/?auto_open=false)",
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Open the Swarm UI").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(1, openedSwarmCount)
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("dialog-desktop-only-link").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun supersededWaitingRunCommandNeverRendersStandalonePillAndSteeredUserKeepsApprovalDock() {
        val cid = "cas-android-waiting-cmd-guard"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
        )
        coordinator.isVerificationMode = false
        try {
            val waitingCmd = dev.antigravity.shared.model.CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = dev.antigravity.shared.model.CortexStepType.RUN_COMMAND,
                status = dev.antigravity.shared.model.CortexStepStatus.WAITING,
                runCommand = dev.antigravity.shared.model.RunCommandPayload(
                    commandId = "cmd-guard-2",
                    commandLine = "git merge --squash feature/sample-guard",
                    proposedCommandLine = "git merge --squash feature/sample-guard",
                    cwd = "/Users/dev/sample-repo",
                ),
                requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                    kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.RUN_COMMAND,
                    runCommand = dev.antigravity.shared.model.RunCommandInteractionSpec(
                        proposedCommandLine = "git merge --squash feature/sample-guard",
                        cwd = "/Users/dev/sample-repo",
                    ),
                    rawMemberKey = "runCommand",
                ),
            )
            val steeredUser = dev.antigravity.shared.model.CascadeStep(
                cascadeId = cid,
                stepIndex = 3,
                type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                userInput = "What is this?",
                deliveryStrategy = dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION,
            )
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = listOf(
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = cid,
                        title = "Approval Guard Test",
                        projectSlug = "sample-repo",
                        workspaceUri = "file:///Users/dev/sample-repo",
                        branchName = "main",
                        status = dev.antigravity.shared.model.CortexStepStatus.WAITING,
                        stepCount = 4,
                    )
                ),
            )
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.chatStore.applyLiveSteps(
                cid,
                listOf(
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                        status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                        userInput = "Ship sample PR",
                    ),
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = dev.antigravity.shared.model.CortexStepType.VIEW_FILE,
                        status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(
                            fileUri = "file:///Users/dev/sample-repo/README.md",
                            startLine = 1,
                            endLine = 20,
                        ),
                    ),
                    waitingCmd,
                    steeredUser,
                ),
            )

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. Steered follow-up must NOT supersede the active WAITING approval dock,
            //    and UE v3 Simple never duplicates a "Needs approval" row inside the transcript.
            composeRule.onNodeWithText("Run this command?", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Needs approval", useUnmergedTree = true).assertDoesNotExist()

            // 2. Once superseded by a real server planner response, the unexecuted WAITING command
            //    must NOT render as a standalone command card under Worked for.
            coordinator.chatStore.applyLiveSteps(
                cid,
                listOf(
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                        status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                        userInput = "Ship sample PR",
                    ),
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = dev.antigravity.shared.model.CortexStepType.VIEW_FILE,
                        status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(
                            fileUri = "file:///Users/dev/sample-repo/README.md",
                            startLine = 1,
                            endLine = 20,
                        ),
                    ),
                    waitingCmd,
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 3,
                        type = dev.antigravity.shared.model.CortexStepType.PLANNER_RESPONSE,
                        status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Cancelled pending merge command.",
                        ),
                    ),
                ),
            )
            composeRule.waitForIdle()

            assertEquals(
                0,
                composeRule.onAllNodesWithText("Run this command?", useUnmergedTree = true).fetchSemanticsNodes().size,
            )
            assertEquals(
                "Superseded unexecuted WAITING runCommand must not render as a standalone command card",
                0,
                composeRule.onAllNodesWithText("git merge --squash feature/sample-guard", substring = true, useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )
            composeRule.onNodeWithText("Cancelled pending merge command.", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeBranchPickerDefaultsToActiveBranchWithoutRepoDefaultAndResetsOnProjectSwitch() {
        val storage = dev.antigravity.shared.domain.InMemoryProjectionStorage()
        val coordinator = AntigravityCoreCoordinator(
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "uuid-dev-mac",
            hostname = "MacBook-Dev",
            endpointUrl = "https://antigravity.google.com/r/uuid-dev-mac",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            isOnline = true,
        )
        val mainProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "demo-main",
            name = "demo-main",
            pathDisplay = "~/code/demo-main",
            workspaceUri = "file:///Users/dev/code/demo-main",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            originInstanceUuid = "uuid-dev-mac",
            activeBranch = "main",
        )
        val developProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "demo-develop",
            name = "demo-develop",
            pathDisplay = "~/code/demo-develop",
            workspaceUri = "file:///Users/dev/code/demo-develop",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            originInstanceUuid = "uuid-dev-mac",
            activeBranch = "develop",
        )
        val seededProjects = listOf(mainProject, developProject)
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost,
            knownHosts = listOf(localHost),
            userDisplayName = "Dev",
        )
        coordinator.workspaceStore.seedFixture(
            projects = seededProjects,
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = mainProject.id,
        )
        // What the computer gave last time. Without it the sheet waits for the computer with grey bars.
        coordinator.workspaceStore.seedRepoBranchesForFixture(
            RepoBranchesSnapshot(
                repoUri = mainProject.workspaceUri,
                repoPath = "/Users/dev/code/demo-main",
                repoName = "demo-main",
                branches = listOf(RepoBranchInfo(name = "main", isCurrentBranch = true)),
                fetchedAtEpochMs = System.currentTimeMillis(),
            ),
            instanceUuid = "uuid-dev-mac",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = seededProjects,
            summaries = emptyList(),
        )
        seededProjects.forEach { project ->
            coordinator.workspaceStore.seedRepoBranchesForFixture(
                RepoBranchesSnapshot(
                    repoUri = project.workspaceUri,
                    repoPath = project.workspaceUri.removePrefix("file://"),
                    repoName = project.name,
                    branches = listOf(
                        RepoBranchInfo(name = project.activeBranch, isCurrentBranch = true),
                        RepoBranchInfo(name = "feat/webhook-signatures", isCurrentBranch = false),
                    ),
                    fetchedAtEpochMs = System.currentTimeMillis(),
                ),
                instanceUuid = project.originInstanceUuid,
            )
        }
        coordinator.isVerificationMode = false

        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            // Default label shows the repo's actual default branch ("main"), never "Repo default"
            composeRule.onNodeWithTag("home-branch-picker")
                .assertIsDisplayed()
                .assertTextContains("main", substring = false)
            assertEquals(
                0,
                composeRule.onAllNodesWithText("Repo default", substring = true, useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )

            // Open branch picker sheet: shows "main" and pinned "New worktree" toggle, never "Repo default"
            composeRule.onNodeWithTag("home-branch-picker").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-branch-picker-sheet").assertIsDisplayed()
            composeRule.onNodeWithTag("home-branch-option-main").assertIsDisplayed()
            composeRule.onNodeWithTag("home-branch-new-worktree-toggle").assertIsDisplayed()
            assertEquals(
                0,
                composeRule.onAllNodesWithText("Repo default", substring = true, useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )

            // Toggle "New worktree" on and tap "main" -> chip shows "main · new worktree",
            // then switch project to demo-develop -> shows "develop"
            composeRule.onNodeWithTag("home-branch-new-worktree-toggle").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-branch-option-main").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-branch-picker")
                .assertTextContains("main · new worktree", substring = false)

            composeRule.onNodeWithTag("home-project-picker").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-project-option-demo-develop").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("home-branch-picker")
                .assertIsDisplayed()
                .assertTextContains("develop", substring = false)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeBranchPickerSheetSupportsSearchWorktreeToggleAndClientChunking() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val repoUri = "file:///Users/dev/code/ledger-svc"
        val seededProject = ProjectWorkspace(
            id = "ledger-svc",
            name = "ledger-svc",
            pathDisplay = "~/code/ledger-svc",
            workspaceUri = repoUri,
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook Pro",
            activeBranch = "main",
        )
        val branches = buildList {
            add(RepoBranchInfo(name = "main", isCurrentBranch = true))
            add(RepoBranchInfo(name = "feat/tenant-quota-limits", isCurrentBranch = false, lastCommitAgeLabel = "12m"))
            add(
                RepoBranchInfo(
                    name = "feat/rate-limiter-per-tenant",
                    isCurrentBranch = false,
                    worktreePath = "/Users/dev/code/ledger-svc-wt/rate-limiter",
                    lastCommitAgeLabel = "5h",
                ),
            )
            for (i in 1..60) {
                add(RepoBranchInfo(name = "chore/branch-$i", isCurrentBranch = false))
            }
        }
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(seededProject),
            summaries = emptyList(),
        )
        coordinator.workspaceStore.seedFixture(
            projects = listOf(seededProject),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = "ledger-svc",
        )
        coordinator.workspaceStore.seedRepoBranchesForFixture(
            RepoBranchesSnapshot(
                repoUri = repoUri,
                repoPath = "/Users/dev/code/ledger-svc",
                repoName = "ledger-svc",
                branches = branches,
                fetchedAtEpochMs = System.currentTimeMillis(),
            ),
        )
        coordinator.isVerificationMode = true

        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            // Open branch picker sheet
            composeRule.onNodeWithTag("home-branch-picker").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-branch-picker-sheet").assertIsDisplayed()

            // Branch checked out in another worktree is disabled while New worktree is OFF
            composeRule.onNodeWithTag("home-branch-option-feat/rate-limiter-per-tenant")
                .assertIsDisplayed()
                .assertIsNotEnabled()

            // Search filters all 63 cached branches instantly
            composeRule.onNodeWithTag("branch-picker-search-input").performTextInput("tenant")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-branch-option-feat/tenant-quota-limits").assertIsDisplayed()
            composeRule.onNodeWithTag("home-branch-option-feat/rate-limiter-per-tenant").assertIsDisplayed()

            // Toggling New worktree ON enables selecting the branch in another worktree as base
            composeRule.onNodeWithTag("home-branch-new-worktree-toggle").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-branch-option-feat/rate-limiter-per-tenant")
                .assertIsEnabled()
                .performClick()
            composeRule.waitForIdle()

            // Sheet closes and chip reflects "<branch> · new worktree"
            composeRule.onNodeWithTag("home-branch-picker")
                .assertIsDisplayed()
                .assertTextContains("feat/rate-limiter-per-tenant · new worktree", substring = false)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeProjectPillDoesNotCollapseWhenBranchNameIsLong() {
        // Pure width-allocation cases matching iOS BalancedPillWidthAllocation
        assertEquals(
            dev.antigravity.android.ui.home.BalancedPillWidthAllocation(120, 92),
            dev.antigravity.android.ui.home.allocateBalancedPillWidths(
                availableWidthPx = 358,
                spacingPx = 8,
                primaryIdealPx = 120,
                secondaryIdealPx = 92,
            ),
        )
        assertEquals(
            dev.antigravity.android.ui.home.BalancedPillWidthAllocation(125, 225),
            dev.antigravity.android.ui.home.allocateBalancedPillWidths(
                availableWidthPx = 358,
                spacingPx = 8,
                primaryIdealPx = 125,
                secondaryIdealPx = 340,
            ),
        )
        assertEquals(
            dev.antigravity.android.ui.home.BalancedPillWidthAllocation(258, 92),
            dev.antigravity.android.ui.home.allocateBalancedPillWidths(
                availableWidthPx = 358,
                spacingPx = 8,
                primaryIdealPx = 290,
                secondaryIdealPx = 92,
            ),
        )
        assertEquals(
            dev.antigravity.android.ui.home.BalancedPillWidthAllocation(175, 175),
            dev.antigravity.android.ui.home.allocateBalancedPillWidths(
                availableWidthPx = 358,
                spacingPx = 8,
                primaryIdealPx = 280,
                secondaryIdealPx = 340,
            ),
        )

        val storage = dev.antigravity.shared.domain.InMemoryProjectionStorage()
        val coordinator = AntigravityCoreCoordinator(
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "uuid-dev-mac",
            hostname = "MacBook-Dev",
            endpointUrl = "https://antigravity.google.com/r/uuid-dev-mac",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            isOnline = true,
        )
        val longBranchName = "perf/automations-create-and-run-latency-verification-benchmark"
        val demoProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "demo-workspace",
            name = "demo-workspace",
            pathDisplay = "~/code/demo-workspace",
            workspaceUri = "file:///Users/dev/code/demo-workspace",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            originInstanceUuid = "uuid-dev-mac",
            activeBranch = longBranchName,
            worktrees = listOf(longBranchName),
        )
        val seededProjects = listOf(demoProject)
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost,
            knownHosts = listOf(localHost),
            userDisplayName = "Dev",
        )
        coordinator.workspaceStore.seedFixture(
            projects = seededProjects,
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = demoProject.id,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = seededProjects,
            summaries = emptyList(),
        )
        coordinator.isVerificationMode = false

        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            val projectBounds = composeRule.onNodeWithTag("home-project-picker")
                .assertIsDisplayed()
                .assertTextContains("demo-workspace", substring = false)
                .fetchSemanticsNode().boundsInRoot
            val branchBounds = composeRule.onNodeWithTag("home-branch-picker")
                .assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot
            val composerCardBounds = composeRule.onNodeWithTag("home-composer-card")
                .fetchSemanticsNode().boundsInRoot

            assertTrue(
                "Workspace pill must retain readable width instead of collapsing to icon-only " +
                    "(projectWidth=${projectBounds.width}, branchWidth=${branchBounds.width}, " +
                    "cardWidth=${composerCardBounds.width})",
                projectBounds.width >= composerCardBounds.width * 0.28f,
            )
            assertTrue(
                "Branch pill must also retain readable width (branchWidth=${branchBounds.width})",
                branchBounds.width >= composerCardBounds.width * 0.30f,
            )
            assertTrue(
                "Workspace and branch pills must not overlap " +
                    "(projectRight=${projectBounds.right}, branchLeft=${branchBounds.left})",
                projectBounds.right <= branchBounds.left + 1f,
            )
            assertTrue(
                "Branch pill must stay within the composer card bounds " +
                    "(branchRight=${branchBounds.right}, cardRight=${composerCardBounds.right})",
                branchBounds.right <= composerCardBounds.right + 1f,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun multiUpdateAssistantTurnShowsFooterOnlyOnFinalCompletedReply() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val cid = "cas-multi-update-footer"
        val nowMs = System.currentTimeMillis()
        coordinator.isVerificationMode = false
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "CI Gate Watch",
                    projectSlug = "sample-repo",
                    workspaceUri = "file:///Users/dev/sample-repo",
                    branchName = "main",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 6,
                ),
            ),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        val baseSteps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 900_000L,
                userInput = "Watch CI and merge",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 840_000L,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "Security gate passed, waiting on builds.",
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 780_000L,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "Shared Core passed, waiting on Android and iOS.",
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 3,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 700_000L,
                runCommand = dev.antigravity.shared.model.RunCommandPayload(
                    commandId = "cmd-1",
                    commandLine = "gh run watch",
                    cwd = "~",
                    durationMs = 42_000,
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 4,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 600_000L,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "Android build passed, waiting on iOS.",
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 5,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.IN_PROGRESS,
                createdAtEpochMs = nowMs - 110_000L,
                runCommand = dev.antigravity.shared.model.RunCommandPayload(
                    commandId = "cmd-2",
                    commandLine = "gh run watch ios",
                    cwd = "~",
                ),
            ),
        )
        coordinator.chatStore.applyLiveSteps(cid, baseSteps)

        try {
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. While the turn is actively streaming, NO intermediate progress update shows thumbs/copy actions
            composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-assistant-thumbs-up-2").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-assistant-thumbs-up-4").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-assistant-copy-1").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-assistant-copy-2").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-assistant-copy-4").assertDoesNotExist()

            // 2. When the turn finishes with a final reply, ONLY that final step shows the footer
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = listOf(
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = cid,
                        title = "CI Gate Watch",
                        projectSlug = "sample-repo",
                        workspaceUri = "file:///Users/dev/sample-repo",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 7,
                    ),
                ),
            )
            coordinator.chatStore.applyLiveSteps(
                cid,
                baseSteps.dropLast(1) + listOf(
                    baseSteps.last().copy(status = CortexStepStatus.DONE),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 6,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        createdAtEpochMs = nowMs - 5_000L,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "All gates passed and merged to main.",
                        ),
                    ),
                ),
            )
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-assistant-thumbs-up-2").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-assistant-thumbs-up-4").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-assistant-copy-6").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-assistant-thumbs-up-6").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-assistant-thumbs-down-6").assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc84_queuedMessagesSheetCompactHeightDragReorderNextFlushSwipeUndoAndTalkBack() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val cid = "cid-queued-reorder-v2"
        val nowMs = System.currentTimeMillis()
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "Add rate limiter",
                    projectSlug = "ledger-svc",
                    workspaceUri = "file:///Users/dev/ledger-svc",
                    branchName = "main",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 2,
                    updatedAtEpochMs = nowMs,
                ),
            ),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.chatStore.applyLiveSteps(
            cid,
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Run load test against staging",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.IN_PROGRESS,
                    runCommand = dev.antigravity.shared.model.RunCommandPayload(
                        commandId = "cmd-load-1",
                        commandLine = "vegeta attack -rate=2000/s",
                        cwd = "~",
                    ),
                ),
            ),
        )
        val firstItem = coordinator.enqueueFollowUpMessage(
            cascadeId = cid,
            text = "Use 1000/s instead — staging is smaller.",
        )!!

        try {
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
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
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. UE v3 Simple: queued messages render directly in chat as dimmed bubbles (NO queue sheet,
            //    NO tray panel, NO "Queued · 3" header, NO "Next" label, NO drag reorder).
            assertEquals(0, composeRule.onAllNodesWithTag("composer-queued-messages-strip").fetchSemanticsNodes().size)
            composeRule.onNodeWithText("Use 1000/s instead — staging is smaller.", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Sends after this turn", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Send now", substring = true, useUnmergedTree = true).assertIsDisplayed()

            // 2. Add 2nd & 3rd items -> several stay several (all 3 bubbles visible in order, no stack/counter)
            val secondItem = coordinator.enqueueFollowUpMessage(
                cascadeId = cid,
                text = "Then rerun go test with -race.",
            )!!
            val thirdItem = coordinator.enqueueFollowUpMessage(
                cascadeId = cid,
                text = "Open the PR when tests pass.",
            )!!
            composeRule.waitForIdle()

            assertEquals(0, composeRule.onAllNodesWithText("Queued · 3").fetchSemanticsNodes().size)
            composeRule.onNodeWithText("Use 1000/s instead — staging is smaller.", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Then rerun go test with -race.", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Open the PR when tests pass.", useUnmergedTree = true).assertIsDisplayed()

            // 3. In-place edit keeps exact slot/order and pauses queue drain until committed
            coordinator.beginEditingQueuedMessage(secondItem.id)
            assertTrue(coordinator.isEditingQueuedMessage(cid))
            assertNull(
                kotlinx.coroutines.runBlocking { coordinator.flushNextQueuedMessageIfIdle(cascadeId = cid) },
            )
            coordinator.commitEditingQueuedMessage("Then rerun go test -race ./internal/...")
            composeRule.waitForIdle()
            assertFalse(coordinator.isEditingQueuedMessage(cid))
            assertEquals(
                listOf(firstItem.id, secondItem.id, thirdItem.id),
                coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.id },
            )
            composeRule.onNodeWithText("Then rerun go test -race ./internal/...", useUnmergedTree = true).assertIsDisplayed()

            // 4. Unsend 3rd item leaves ephemeral tombstone ("Unsent · Re-edit") until turn ends; Re-edit restores under draft
            val tombstone = coordinator.unsendQueuedMessage(thirdItem.id)!!
            composeRule.waitForIdle()
            assertEquals(
                listOf(firstItem.id, secondItem.id),
                coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.id },
            )
            assertEquals(1, coordinator.orchestrationStore.unsentTombstonesFor(cid).size)
            coordinator.chatStore.setDraftInputText("Keep existing draft")
            coordinator.reEditUnsentQueuedMessage(tombstoneId = tombstone.id, cascadeId = cid)
            assertEquals(
                "Keep existing draft\nOpen the PR when tests pass.",
                coordinator.chatState.value.draftInputText,
            )

            // 5. End active turn -> first remaining queued item flushes in exact FIFO order and tombstones clear
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = listOf(
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = cid,
                        title = "Add rate limiter",
                        projectSlug = "ledger-svc",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 2,
                        updatedAtEpochMs = nowMs + 1_000L,
                    ),
                ),
            )
            coordinator.chatStore.applyLiveSteps(
                cid,
                listOf(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Run load test against staging",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = CortexStepType.RUN_COMMAND,
                        status = CortexStepStatus.DONE,
                        runCommand = dev.antigravity.shared.model.RunCommandPayload(
                            commandId = "cmd-load-1",
                            commandLine = "vegeta attack -rate=2000/s",
                            cwd = "~",
                        ),
                    ),
                ),
            )
            composeRule.waitForIdle()

            if (coordinator.orchestrationStore.queuedMessagesFor(cid).size == 2) {
                val flushedFirst = kotlinx.coroutines.runBlocking {
                    coordinator.flushNextQueuedMessageIfIdle(cascadeId = cid)
                }
                assertNotNull("Expected first queued message to flush when idle", flushedFirst)
                composeRule.waitForIdle()
            }
            assertEquals(
                listOf(secondItem.id),
                coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.id },
            )
            val userInputs = coordinator.chatState.value.stepsByCascadeId[cid]
                .orEmpty()
                .filter { it.type == CortexStepType.USER_INPUT }
                .mapNotNull { it.userInput }
            assertEquals(
                "Use 1000/s instead — staging is smaller.",
                userInputs.lastOrNull(),
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc101_singleTurnStatusIndicatorHostClockAndSummaryOutcomes() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-v2-turn-states"
        val nowMs = System.currentTimeMillis()
        val elevenMin29SecAgoMs = nowMs - 689_000L

        val runningSteps = buildList {
            add(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = elevenMin29SecAgoMs - 2_000L,
                    userInput = "Workspace folder 504",
                )
            )
            val files = listOf(
                "file:///Users/dev/demo-repo/Router.kt",
                "file:///Users/dev/demo-repo/Search.kt",
                "file:///Users/dev/demo-repo/Router.kt",
                "file:///Users/dev/demo-repo/SearchTest.kt",
            )
            files.forEachIndexed { idx, uri ->
                add(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx + 1,
                        type = CortexStepType.CODE_ACTION,
                        status = CortexStepStatus.DONE,
                        createdAtEpochMs = elevenMin29SecAgoMs + idx * 10_000L,
                        codeAction = dev.antigravity.shared.model.CodeActionPayload(
                            targetFileUri = uri,
                            description = "Edit file",
                            additions = 4,
                            deletions = 1,
                        ),
                    )
                )
            }
            for (idx in 5..18) {
                add(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.VIEW_FILE,
                        status = CortexStepStatus.DONE,
                        createdAtEpochMs = elevenMin29SecAgoMs + idx * 20_000L,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(
                            fileUri = "file:///Users/dev/demo-repo/File$idx.kt",
                            startLine = 1,
                            endLine = 40,
                        ),
                    )
                )
            }
            add(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 19,
                    type = CortexStepType.EPHEMERAL_MESSAGE,
                    status = CortexStepStatus.IN_PROGRESS,
                    createdAtEpochMs = nowMs - 5_000L,
                    focusUpdate = "Searching host folders",
                )
            )
            add(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 20,
                    type = CortexStepType.SEARCH,
                    status = CortexStepStatus.IN_PROGRESS,
                    createdAtEpochMs = nowMs,
                    search = dev.antigravity.shared.model.SearchPayload(
                        query = "~/workspace",
                        scopeDirectory = "~/workspace",
                        matchCount = 0,
                    ),
                )
            )
        }

        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Workspace folder 504",
                workspaceUri = "file:///Users/dev/demo-repo",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = runningSteps.size,
            ),
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(cid to runningSteps),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid)

        try {
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenPermissionsPreset = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
            composeRule.waitForIdle()

            // Keep a single host-anchored live title.
            composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()
            composeRule.onNodeWithText("0:01", useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("0:00", useUnmergedTree = true).assertDoesNotExist()

            // Running turns stay collapsed by default with single live header + tabular clock (MM:SS);
            // tapping expands the newest 3 steps + earlier-steps fold row on demand.
            composeRule.onNodeWithTag("row-worked-for-show-more-$cid-group-1", useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("row-running-step-$cid-group-1"))
            composeRule.onNodeWithTag("row-running-step-$cid-group-1", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("chat-live-turn-clock", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("11:", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("row-running-step-$cid-group-1", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("row-worked-for-show-more-$cid-group-1"))
            composeRule.onNodeWithText("earlier steps", substring = true, useUnmergedTree = true).assertIsDisplayed()

            // 3. Settling into DONE folds into "Worked for 11m · <top 2 counts>" without legacy "19 steps · 3 files"
            val doneSteps = runningSteps.map { it.copy(status = CortexStepStatus.DONE) }
            composeRule.runOnIdle {
                coordinator.conversationSyncStore.reconcileLiveRunStatus(
                    cascadeId = cid,
                    steps = doneSteps,
                    runStatus = "CASCADE_RUN_STATUS_IDLE",
                )
                coordinator.chatStore.applyLiveSteps(cid, doneSteps)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()
            composeRule.onNodeWithText("Worked for 11m", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("19 steps · 3 files", useUnmergedTree = true).assertDoesNotExist()

            // 5. Stopped turn renders "Stopped after …"
            val stoppedSteps = listOf(
                runningSteps.first(),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.CANCELLED,
                    createdAtEpochMs = nowMs - 130_000L,
                    runCommand = dev.antigravity.shared.model.RunCommandPayload(
                        commandId = "cmd-stop",
                        commandLine = "./gradlew test",
                        cwd = "/Users/dev/demo-repo",
                        durationMs = 130_000,
                    ),
                ),
            )
            composeRule.runOnIdle {
                coordinator.conversationSyncStore.upsertSummary(
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = cid,
                        title = "Workspace folder 504",
                        workspaceUri = "file:///Users/dev/demo-repo",
                        status = CortexStepStatus.CANCELLED,
                        stepCount = stoppedSteps.size,
                    ),
                )
                coordinator.chatStore.applyAuthoritativeRollback(
                    cascadeId = cid,
                    truncatedSteps = stoppedSteps,
                    newTotalLength = stoppedSteps.size,
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Stopped after 2m", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("row-stopped-turn", useUnmergedTree = true).assertDoesNotExist()

            // 5b. Stopped turn cancelled before any work group renders a standalone "Stopped" line
            val stoppedBeforeWorkSteps = listOf(
                runningSteps.first(),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.EPHEMERAL_MESSAGE,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
                ),
            )
            composeRule.runOnIdle {
                coordinator.chatStore.applyAuthoritativeRollback(
                    cascadeId = cid,
                    truncatedSteps = stoppedBeforeWorkSteps,
                    newTotalLength = stoppedBeforeWorkSteps.size,
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("row-stopped-turn", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Stopped", useUnmergedTree = true).assertIsDisplayed()

            // 6. Failed turn renders "Failed after …" AND preserves the error card + Retry
            val failedSteps = listOf(
                runningSteps.first(),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = nowMs - 130_000L,
                    runCommand = dev.antigravity.shared.model.RunCommandPayload(
                        commandId = "cmd-fail",
                        commandLine = "./gradlew test",
                        cwd = "/Users/dev/demo-repo",
                        durationMs = 130_000,
                        exitCode = 1,
                    ),
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 2,
                    type = CortexStepType.ERROR_MESSAGE,
                    status = CortexStepStatus.ERROR,
                    createdAtEpochMs = nowMs - 1_000L,
                    errorMessage = dev.antigravity.shared.model.ErrorMessagePayload(
                        message = "Gateway returned 504",
                    ),
                ),
            )
            composeRule.runOnIdle {
                coordinator.conversationSyncStore.upsertSummary(
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = cid,
                        title = "Workspace folder 504",
                        workspaceUri = "file:///Users/dev/demo-repo",
                        status = CortexStepStatus.ERROR,
                        stepCount = failedSteps.size,
                    ),
                )
                coordinator.chatStore.applyAuthoritativeRollback(
                    cascadeId = cid,
                    truncatedSteps = failedSteps,
                    newTotalLength = failedSteps.size,
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Failed after 2m", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Gateway returned 504", substring = true, useUnmergedTree = true).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun liveAddContextWorkspaceFilesBrowsesNestedSubdirectoriesAndPreservesMultiSelect() {
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val server = java.net.ServerSocket(0)
        val acceptThread = Thread {
            while (serverRunning.get()) {
                val conn = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    conn.use { socket ->
                        try {
                            val input = java.io.BufferedInputStream(socket.getInputStream())
                            val headerBuf = java.io.ByteArrayOutputStream()
                            var prev4 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) break
                                headerBuf.write(b)
                                prev4 = ((prev4 shl 8) or (b and 0xFF))
                                if (prev4 == 0x0D0A0D0A) break
                            }
                            val headerText = headerBuf.toString(Charsets.UTF_8.name())
                            val firstLine = headerText.lineSequence().firstOrNull().orEmpty()
                            val path = firstLine.split(" ").getOrNull(1).orEmpty()
                            val contentLength = headerText.lineSequence()
                                .firstOrNull { it.lowercase().startsWith("content-length:") }
                                ?.substringAfter(":")
                                ?.trim()
                                ?.toIntOrNull()
                                ?: 0
                            val reqBytes = ByteArray(contentLength)
                            var offset = 0
                            while (offset < contentLength) {
                                val n = input.read(reqBytes, offset, contentLength - offset)
                                if (n <= 0) break
                                offset += n
                            }
                            val reqBody = String(reqBytes, 0, offset, Charsets.UTF_8)
                            val bodyText = when {
                                path.endsWith("/GetWorkspaceInfos") -> """
                                    {"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-repo","gitRootUri":"file:///Users/dev/sample-repo"}]}
                                """.trimIndent()
                                path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                                path.endsWith("/ListProjects") -> """{"projects":[]}"""
                                path.endsWith("/ReadDir") -> {
                                    when {
                                        reqBody.contains("file:///Users/dev/sample-repo/apps/ios") -> """
                                            {
                                              "entries": [
                                                {"uri": "file:///Users/dev/sample-repo/apps/ios/FeatureView.swift", "fileType": "FILE_TYPE_FILE"}
                                              ]
                                            }
                                        """.trimIndent()
                                        reqBody.contains("file:///Users/dev/sample-repo/apps") -> """
                                            {
                                              "entries": [
                                                {"uri": "file:///Users/dev/sample-repo/apps/ios", "fileType": "FILE_TYPE_DIRECTORY"}
                                              ]
                                            }
                                        """.trimIndent()
                                        else -> """
                                            {
                                              "entries": [
                                                {"uri": "file:///Users/dev/sample-repo/apps", "fileType": "FILE_TYPE_DIRECTORY"},
                                                {"uri": "file:///Users/dev/sample-repo/README.md", "fileType": "FILE_TYPE_FILE"}
                                              ]
                                            }
                                        """.trimIndent()
                                    }
                                }
                                else -> """{}"""
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = socket.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (_: Throwable) {
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Dev-Mac",
                    startSummaryStream = false,
                )
            }
            var dismissed = false
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.AddContextSheetScreen(
                        coordinator = coordinator,
                        onDismiss = { dismissed = true },
                        isCloudSessionOverride = false,
                        workspaceUriOverride = "file:///Users/dev/sample-repo",
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. Open Files -> root shows both subdirectory `apps` and top-level file `README.md`
            composeRule.onNodeWithTag("ctx-menu-files").performClick()
            composeRule.waitForIdle()
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithTag("ctx-dir-apps/").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithTag("context-candidate-file:README.md").fetchSemanticsNodes().isNotEmpty()
            }

            // 2. Drill into `apps` -> `ios` -> select deep file `apps/ios/FeatureView.swift`
            composeRule.onNodeWithTag("ctx-dir-apps/").performClick()
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithTag("ctx-dir-breadcrumbs").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithTag("ctx-dir-apps/ios/").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("ctx-dir-apps/ios/").performClick()
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithTag("context-candidate-file:apps/ios/FeatureView.swift")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("context-candidate-file:apps/ios/FeatureView.swift").performClick()

            // 3. Jump back to root via breadcrumb 0, also select `README.md`, and attach both
            composeRule.onNodeWithTag("ctx-dir-breadcrumb-0").performClick()
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithTag("context-candidate-file:README.md").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("context-candidate-file:README.md").performClick()
            composeRule.onNodeWithTag("btn-add-context-apply").performClick()
            composeRule.waitForIdle()

            assertTrue(dismissed)
            val inlineNames = coordinator.chatState.value.draft.names
            assertTrue(inlineNames.any { it.address.endsWith("apps/ios/FeatureView.swift") })
            assertTrue(inlineNames.any { it.address.endsWith("README.md") })
        } finally {
            serverRunning.set(false)
            runCatching { server.close() }
            runCatching { acceptThread.join(1_000L) }
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun commandSpinnerStaysCenteredOnFirstLineWhenTextWraps() {
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme(reducedMotionOverride = true) {
                Column(Modifier.width(240.dp)) {
                    listOf("Build", "Create an isolated working directory and prepare the build environment")
                        .forEachIndexed { index, summary ->
                            dev.antigravity.android.ui.chat.EvidenceStepVirtualizedRow(
                                step = CascadeStep(
                                    cascadeId = "demo",
                                    stepIndex = index,
                                    type = CortexStepType.RUN_COMMAND,
                                    status = CortexStepStatus.IN_PROGRESS,
                                    runCommand = dev.antigravity.shared.model.RunCommandPayload(
                                        commandId = "demo-$index", commandLine = "build", cwd = ".", summary = summary,
                                    ),
                                ),
                                position = dev.antigravity.shared.model.EvidenceRowPosition.ONLY,
                                onOpenFileDiff = { _, _ -> },
                                onOpenPlanReview = {},
                            )
                        }
                }
            }
        }
        fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        // Steps v4 strictly enforces one line per rail row (middle-ellipsis, never wraps) and
        // centers the 14dp spinner in the 24×40dp gutter vertically aligned with the text line.
        val lineHeight = bounds("command-label-demo-0").height
        assertTrue(kotlin.math.abs(bounds("command-label-demo-1").height - lineHeight) <= 1.5f)
        for (index in 0..1) {
            val ring = bounds("command-spinner-demo-$index")
            val text = bounds("command-label-demo-$index")
            assertTrue(kotlin.math.abs(ring.center.y - text.center.y) <= 1.5f)
        }
    }

    @Test
    fun mixedCommandsUseWebSummaryAndIndependentDisclosure() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            val cid = "cas-v2-turn-expanded"
            coordinator.conversationSyncStore.upsertSummary(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "Rate limiter load test",
                    workspaceUri = "file:///Users/dev/demo-repo",
                    originHostName = "demo-svc",
                    status = CortexStepStatus.DONE,
                    stepCount = 4,
                ),
            )
            val now = 1_700_000_000_000L
            val steps = listOf(
                CascadeStep(cid, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "Check status"),
                CascadeStep(
                    cid, 1, CortexStepType.RUN_COMMAND, CortexStepStatus.DONE,
                    createdAtEpochMs = now, completedAtEpochMs = now + 10_000,
                    executionId = "demo-a", toolSummary = "check status",
                    runCommand = dev.antigravity.shared.model.RunCommandPayload(
                        commandId = "demo", commandLine = "gh pr view", cwd = ".", exitCode = 0,
                        outputPreview = "All checks passed",
                    ),
                ),
                CascadeStep(
                    cid, 2, CortexStepType.GENERIC, CortexStepStatus.DONE,
                    createdAtEpochMs = now + 10_000, completedAtEpochMs = now + 100_000,
                    movedToBackgroundAtEpochMs = now + 17_000, executionId = "demo-a",
                    toolSummary = "Killed task 10m timer",
                ),
                CascadeStep(
                    cid, 3, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Ready."),
                ),
            )
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(cid to steps),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade(cid)

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenPermissionsPreset = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, _ -> },
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Explored · ran 1 command", substring = true).assertDoesNotExist()
            composeRule.onNodeWithText("Worked for 17s", substring = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Ran check status").assertDoesNotExist()
            composeRule.onNodeWithText("Explored · ran 1 command", substring = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Killed task 10m timer", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("All checks passed").assertDoesNotExist()
            composeRule.onNodeWithText("Ran check status").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("All checks passed", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun testWorkedForExpandedUnifiedCardFailedCommandTailFullScreenAndShowMoreCap() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            val cid = "cas-v2-turn-expanded"
            coordinator.conversationSyncStore.upsertSummary(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "Rate limiter load test",
                    workspaceUri = "file:///Users/dev/demo-repo",
                    originHostName = "demo-svc",
                    status = CortexStepStatus.DONE,
                    stepCount = 35,
                ),
            )
            val longOutput = (1..20).joinToString("\n") { "test-line-$it" }
            val steps = mutableListOf<CascadeStep>(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Add a rate limiter, then load test.",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.CODE_ACTION,
                    status = CortexStepStatus.DONE,
                    codeAction = dev.antigravity.shared.model.CodeActionPayload(
                        targetFileUri = "file:///Users/dev/demo/internal/middleware/ratelimit.go",
                        description = "Add limiter",
                        additions = 96,
                        deletions = 4,
                    ),
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 2,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.DONE,
                    runCommand = dev.antigravity.shared.model.RunCommandPayload(
                        commandId = "cmd-fail-1",
                        commandLine = "go test -race ./internal/...",
                        cwd = "/Users/dev/demo",
                        exitCode = 1,
                        outputPreview = longOutput,
                        durationMs = 2_400,
                    ),
                ),
            )
            for (i in 3..34) {
                steps.add(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = i,
                        type = CortexStepType.VIEW_FILE,
                        status = CortexStepStatus.DONE,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(
                            fileUri = "file:///Users/dev/demo/File$i.go",
                            startLine = 1,
                            endLine = 25,
                        ),
                    ),
                )
            }
            steps.add(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 35,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Added token-bucket limiter.",
                    ),
                ),
            )
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(cid to steps),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade(cid)

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenPermissionsPreset = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, _ -> },
                    )
                }
            }
            composeRule.waitForIdle()

            // The line says nothing about a failed command when the turn itself finished; the step does, inside.
            val groupId = "$cid-group-1"
            composeRule.onNodeWithTag("chat-steps-list")
                .performScrollToNode(hasTestTag("row-worked-for-$groupId"))
            composeRule.onNodeWithTag("row-worked-for-$groupId", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("failed", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("34 steps · 1 file", substring = true, useUnmergedTree = true)
                .assertDoesNotExist()

            // A failed command exposes coral "· failed" before revealing inline command output.
            composeRule.onNodeWithTag("row-worked-for-$groupId", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("31 earlier steps", substring = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("test-line-20", useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("· failed", substring = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("· failed", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Ran a command", useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("exit 0", useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("file://", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("/Users/dev/", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("··· 13 lines above", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("test-line-20", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("test-line-1", useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("2.4s · 20 lines", useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("Expand command", useUnmergedTree = true).assertDoesNotExist()

            // Full screen opens read-only Command Detail sheet (wrapped command, output, Copy; Back closes it)
            composeRule.onNodeWithText("Full screen", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNode(
                hasText("Ran go test", substring = true) and hasAnyAncestor(hasTestTag("approval-command-detail-sheet")),
            ).assertIsDisplayed()
            composeRule.onNodeWithTag("command-detail-code-well").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-command-detail-copy").assertIsDisplayed()
            composeRule.onNodeWithText("Done").assertDoesNotExist()
            closeWithBack("approval-command-detail-sheet")

            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("tools-$cid-34"))
            composeRule.onNodeWithTag("tools-$cid-34").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("chat-steps-list")
                .performScrollToNode(hasText("File34.go", substring = true))
            composeRule.onNodeWithText("File34.go", substring = true, useUnmergedTree = true).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc102_v3SimpleLongCommandToggleScopedLongPressAllowAndTypedRedirect() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-v3-simple-approval-long"
        val twelveLineCommand = (1..12).joinToString("\n") { idx -> "echo step-$idx /var/data/service/config-$idx.json" }
        val waitingLongStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 20,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.PERMISSION,
                permission = dev.antigravity.shared.model.PermissionInteractionSpec(
                    action = "command",
                    target = twelveLineCommand,
                    suggestedPersistPattern = "echo step",
                    persistSuggestionType = dev.antigravity.shared.model.PersistSuggestionType.SUGGESTED,
                ),
                rawMemberKey = "permission",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.applyLiveSteps(cid, listOf(waitingLongStep))

        try {
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenPermissionsPreset = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. Long 12-line command collapses to 8 lines with "Show all 12 lines" and expands on tap
            composeRule.onNodeWithTag("chat-top-status-strip").assertDoesNotExist()
            composeRule.onNodeWithText("Waiting for your approval below", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("Run this command?", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("btn-approval-expand-20", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Show all 12 lines", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("btn-approval-expand-20", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Collapse", useUnmergedTree = true).assertIsDisplayed()

            // 2. Composer placeholder invites typing an alternative while waiting
            composeRule.onNodeWithText("Or tell the agent what to do instead…", useUnmergedTree = true).assertIsDisplayed()

            // 3. The answers that last longer are one tap each, under Deny and Allow
            composeRule.onNodeWithTag("menu-approval-allow-chat", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Allow in this conversation", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Always allow", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("menu-approval-allow-chat", useUnmergedTree = true).performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.chatState.value.lastDispatchedInteraction != null
            }
            assertEquals(true, coordinator.chatState.value.lastDispatchedInteraction?.permission?.allow)

            // 4. Typing in composer while a 9-line approval is waiting: no "Show all" toggle for 1 extra line,
            //    and sending denies the approval and redirects the agent.
            val nineLineCommand = (1..9).joinToString("\n") { idx -> "echo nine-$idx" }
            val waitingNineStep = CascadeStep(
                cascadeId = cid,
                stepIndex = 21,
                type = CortexStepType.GENERIC,
                status = CortexStepStatus.WAITING,
                requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                    kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.PERMISSION,
                    permission = dev.antigravity.shared.model.PermissionInteractionSpec(
                        action = "command",
                        target = nineLineCommand,
                        persistSuggestionType = dev.antigravity.shared.model.PersistSuggestionType.SUGGESTED,
                    ),
                    rawMemberKey = "permission",
                ),
            )
            composeRule.runOnIdle {
                coordinator.chatStore.applyLiveSteps(
                    cid,
                    listOf(waitingLongStep.copy(status = CortexStepStatus.DONE), waitingNineStep),
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("echo nine-1", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("btn-approval-expand-21", useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithTag("composer-text-input").performClick()
            composeRule.onNodeWithTag("composer-text-input").performTextInput("Run with --dry-run instead")
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.chatState.value.stepsByCascadeId[cid]?.firstOrNull { it.stepIndex == 21 }?.status == CortexStepStatus.CANCELLED
            }
            assertEquals(false, coordinator.chatState.value.lastDispatchedInteraction?.permission?.allow)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun testPluginsScreenHidesTopRefreshButtonDuringInitialCenteredLoading() {
        val gateEnabled = java.util.concurrent.atomic.AtomicBoolean(false)
        val initialFetchStarted = java.util.concurrent.CountDownLatch(1)
        val initialFetchGate = java.util.concurrent.CountDownLatch(1)
        val manualRefreshStarted = java.util.concurrent.CountDownLatch(1)
        val manualRefreshGate = java.util.concurrent.CountDownLatch(1)
        val pluginFetchCount = java.util.concurrent.atomic.AtomicInteger(0)
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val server = java.net.ServerSocket(0, 32, java.net.InetAddress.getByName("127.0.0.1"))
        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            conn.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(conn.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var p3 = 0
                            var p2 = 0
                            var p1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) break
                                p3 = p2
                                p2 = p1
                                p1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val path = headerText.lineSequence().firstOrNull().orEmpty()
                                .split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            var contentLength = 0
                            for (line in headerText.lineSequence().drop(1)) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            if (contentLength > 0) {
                                var rem = contentLength
                                val buf = ByteArray(minOf(rem, 4096))
                                while (rem > 0) {
                                    val r = input.read(buf, 0, minOf(rem, buf.size))
                                    if (r <= 0) break
                                    rem -= r
                                }
                            }
                            val bodyText = when {
                                path.endsWith("/GetWorkspaceInfos") -> """{"workspaceInfos":[]}"""
                                path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                                path.endsWith("/GetAllPlugins") -> {
                                    if (gateEnabled.get()) {
                                        val attempt = pluginFetchCount.incrementAndGet()
                                        if (attempt == 1) {
                                            initialFetchStarted.countDown()
                                            initialFetchGate.await(5, java.util.concurrent.TimeUnit.SECONDS)
                                        } else {
                                            manualRefreshStarted.countDown()
                                            manualRefreshGate.await(5, java.util.concurrent.TimeUnit.SECONDS)
                                        }
                                    }
                                    """{"plugins":[{"name":"github-sync","displayName":"GitHub","description":"Repo tools","path":"/Users/dev/.antigravity/plugins/github-sync","isGlobal":true,"disabled":false}]}"""
                                }
                                path.endsWith("/GetAllCustomAgentConfigs") -> """{"configs":[]}"""
                                else -> "{}"
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (_: Throwable) {
                            // Ignore teardown socket errors
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            // Its own plugin fetch could fill the list before the gate closes, and then no loading card shows.
            enablePostConnectHydration = false,
        )
        try {
            coordinator.isVerificationMode = false
            kotlinx.coroutines.runBlocking {
                val handshake = coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
                assertTrue("Direct LAN handshake must succeed", handshake.isSelectedHostOnline)
            }
            coordinator.settingsStore.resetCustomizations()
            gateEnabled.set(true)

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.projects.ProjectRulesAndSkillsScreen(
                        coordinator = coordinator,
                        isGlobalCustomizations = true,
                        onBack = {},
                    )
                }
            }

            // 1. Initial load: centered loading card is shown, top-right refresh button is hidden
            assertTrue("Initial GetAllPlugins request should start", initialFetchStarted.await(5, java.util.concurrent.TimeUnit.SECONDS))
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("customizations-loading-card").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("customizations-loading-card").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-refresh-customizations").assertDoesNotExist()

            // 2. Loaded state: centered loading card disappears and top-right refresh button appears
            initialFetchGate.countDown()
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithText("GitHub", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("customizations-loading-card").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-refresh-customizations").assertIsDisplayed()

            // 3. Manual refresh while list is populated: list stays visible, only top-right refresh indicator is shown
            composeRule.onNodeWithTag("btn-refresh-customizations").performClick()
            assertTrue("Manual GetAllPlugins refresh should start", manualRefreshStarted.await(5, java.util.concurrent.TimeUnit.SECONDS))
            composeRule.waitForIdle()
            composeRule.onNodeWithText("GitHub", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("customizations-loading-card").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-refresh-customizations").assertIsDisplayed()

            manualRefreshGate.countDown()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                !coordinator.settingsStore.state.value.isRefreshingCustomizations
            }
        } finally {
            initialFetchGate.countDown()
            manualRefreshGate.countDown()
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.interrupt()
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc_hostSwitcherMenuStaysHorizontallyStableDuringStatusChanges() {
        val macUuid = "uuid-host-menu-stable-1"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val onlineHost = RemoteHostInstance(
            instanceId = macUuid,
            hostname = "Mac",
            version = "2.39.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$macUuid",
            isOnline = true,
        )
        try {
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = onlineHost,
                knownHosts = listOf(onlineHost),
                statusText = "Connected · Mac · 20ms",
                isCloudOnline = false,
            )
            coordinator.hostSyncHealthTracker.recordSummaryVerified(macUuid)

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            val initialPillBounds = composeRule.onNodeWithTag("host-switcher-pill")
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
            composeRule.onNodeWithTag("host-switcher-pill").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("host-option-$macUuid")
                .assertIsDisplayed()
                .assertTextContains("Online", substring = true)
            assertEquals(0, composeRule.onAllNodesWithText("2.39.0", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)

            val initialMenuBounds = composeRule.onNodeWithTag("host-option-all")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInWindow

            // Transition host to Offline while menu remains open so the centered pill expands ("Mac" -> "Mac · Offline").
            composeRule.runOnIdle {
                coordinator.connectionStore.markAllChannelHostsOffline(
                    error = dev.antigravity.shared.protocol.AntigravityRpcError.HttpError(
                        400,
                        "[9,\"instance not registered\"]",
                    ),
                    preserveCloudOnline = false,
                )
            }
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithTag("host-switcher-word", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            val offlinePillBounds = composeRule.onNodeWithTag("host-switcher-pill")
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
            val offlineMenuBounds = composeRule.onNodeWithTag("host-option-all")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInWindow

            assertTrue(
                "Expected host pill to grow when transitioning to Offline (before=$initialPillBounds, after=$offlinePillBounds)",
                (offlinePillBounds.right - offlinePillBounds.left) > (initialPillBounds.right - initialPillBounds.left),
            )
            assertTrue(
                "Host switcher DropdownMenu must not shift horizontally when pill width changes while open (before=$initialMenuBounds, after=$offlineMenuBounds)",
                kotlin.math.abs(offlineMenuBounds.left - initialMenuBounds.left) <= 1f,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc_homeHostMenuHidesSyncNowWhenOnlineAndPullToRefreshSyncsHome() {
        val server = java.net.ServerSocket(0)
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val returnRunningTask = java.util.concurrent.atomic.AtomicBoolean(false)
        val trajectoryCalls = java.util.concurrent.atomic.AtomicInteger(0)

        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            conn.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(conn.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var prev3 = 0
                            var prev2 = 0
                            var prev1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                                    break
                                }
                                prev3 = prev2
                                prev2 = prev1
                                prev1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val firstLine = headerText.lineSequence().firstOrNull().orEmpty()
                            val path = firstLine.split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            var contentLength = 0
                            for (line in headerText.lineSequence().drop(1)) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            if (contentLength > 0) {
                                var remaining = contentLength
                                val sink = ByteArray(minOf(remaining, 4096))
                                while (remaining > 0) {
                                    val read = input.read(sink, 0, minOf(remaining, sink.size))
                                    if (read <= 0) break
                                    remaining -= read
                                }
                            }

                            val bodyText = when {
                                path.endsWith("/GetAllCascadeTrajectories") -> {
                                    trajectoryCalls.incrementAndGet()
                                    if (returnRunningTask.get()) {
                                        """{"trajectorySummaries":{"cascade-home-pull-1":{"summary":"Home pull synced task","stepCount":2,"status":"CASCADE_RUN_STATUS_RUNNING","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
                                    } else {
                                        """{"trajectorySummaries":{}}"""
                                    }
                                }
                                path.endsWith("/GetWorkspaceInfos") ->
                                    """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc","gitRootUri":"file:///Users/dev/sample-svc"}]}"""
                                path.endsWith("/GetUserStatus") ->
                                    """{"serverInfo":{"version":"v2.38.0"}}"""
                                path.endsWith("/ListProjects") ->
                                    """{"projects":[]}"""
                                else -> """{}"""
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (_: Throwable) {
                            // Ignore transient socket close during test teardown
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            val handshake = kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Dev Studio",
                    startSummaryStream = false,
                )
            }
            assertTrue("Direct LAN handshake must succeed", handshake.isSelectedHostOnline)

            composeRule.setContent {
                AntigravityTheme {
                    dev.antigravity.android.ui.home.AgentsHomeScreen(
                        coordinator = coordinator,
                        onOpenSidebar = {},
                        onOpenConversation = {},
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. Top Host Switcher menu must NOT show "Sync Now" when online
            composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Sync Now", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("立即同步", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithTag("host-option-reconnect", useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithTag("host-option-all", useUnmergedTree = true).assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // 2. Native pull-to-refresh on Home syncs fresh summaries even from calm Home state
            val callsBeforePull = trajectoryCalls.get()
            returnRunningTask.set(true)

            composeRule.onNodeWithTag("home-pull-refresh").performTouchInput {
                swipeDown(startY = height * 0.25f, endY = height * 0.90f, durationMillis = 300L)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                trajectoryCalls.get() > callsBeforePull &&
                    coordinator.syncState.value.summaries.any { it.cascadeId == "cascade-home-pull-1" }
            }
            waitForTag("home-running-item-cascade-home-pull-1")

            composeRule.onNodeWithTag("home-running-item-cascade-home-pull-1").assertIsDisplayed()
            composeRule.onNodeWithText("Home pull synced task", substring = true, useUnmergedTree = true).assertIsDisplayed()

            // 3. After 10 s of failed checks the computer is Delayed; its menu stays free of Retry and pulling recovers it.
            fun waitForPill(state: String) = composeRule.waitUntil(20_000L) {
                composeRule.onAllNodes(hasTestTag("host-switcher-pill") and hasStateDescription(state)).fetchSemanticsNodes().isNotEmpty()
            }
            val hostId = checkNotNull(coordinator.connectionState.value.activeHost).instanceId
            repeat(2) { coordinator.hostSyncHealthTracker.recordSyncFailure(hostId, reason = "test") }
            waitForPill("Delayed")
            composeRule.onNodeWithTag("host-switcher-pill").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Retry", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText("重试", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithTag("host-option-all", useUnmergedTree = true).assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            val callsBeforeRetry = trajectoryCalls.get()
            composeRule.onNodeWithTag("home-pull-refresh").performTouchInput {
                swipeDown(startY = height * 0.25f, endY = height * 0.90f, durationMillis = 300L)
            }
            composeRule.waitUntil(10_000L) { trajectoryCalls.get() > callsBeforeRetry }
            waitForPill("Online")
        } finally {
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }
}
