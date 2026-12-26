package dev.antigravity.android.ui.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDividerInset
import dev.antigravity.android.core.ui.components.PocketIonDoneCheckMorph
import dev.antigravity.android.core.ui.components.PocketIonGroupedCard
import dev.antigravity.android.core.ui.components.PocketIonInsetDivider
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSheetHeader
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.OfficialGoogleSubscriptionLinks
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * PocketIon v2 Android Model & Mode Bottom Sheet (`099_Android_Model.html` + `160_动效_模型切换.html`
 * / `v2-and-model.png`):
 * - Full-width M3 modal bottom sheet (`shadowElevation = 0.dp`, `28dp` corners, `surfaceSheetContainer`)
 * - Standalone Orchestrator card with `40×40dp r12` Ion Blue icon box + native M3 Switch
 * - Floating selected model card with subtitle, animated monochrome check (`160`), and M3 Outlined
 *   4-segment Thinking Effort control (`Low · Medium · High · Extra High`)
 * - Unselected primary & extra models in Android 16 M3 Expressive segmented card groups (`2dp` gap)
 * - Compact 2-column quota tiles (`Weekly quota` + `Resets in`), tapping opens in-sheet `Usage` subpage.
 */
@Composable
fun ModelAndModeSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    showHomeBackdrop: Boolean = true,
    initialShowUsagePage: Boolean = false,
    conversationCascadeId: String? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val designProfile = style.profile
    val reducedMotion = style.reducedMotion
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    var showUsagePage by remember(initialShowUsagePage) { mutableStateOf(initialShowUsagePage) }
    var selectedLockedModelForNotice by remember { mutableStateOf<CascadeModelConfig?>(null) }

    val scopedCascadeId = conversationCascadeId?.trim()?.takeIf { it.isNotEmpty() }
    val selectedModelId = settingsState.effectiveModelIdFor(scopedCascadeId)
    val selectedEffort = settingsState.effectiveEffortFor(scopedCascadeId)
    val quota = settingsState.quota
    val isLivePairedMode = connectionState.hasPairedBackend || connectionState.isConnected
    val resolvedPlanName = settingsState.accountPlanDisplayName?.takeIf { it.isNotBlank() } ?: quota.planTierLabel

    val catalogModels = remember(settingsState.models) {
        settingsState.models.ifEmpty { CascadeModelConfig.liveDefaultCatalog }
    }
    val orchestratorModels = remember(catalogModels) {
        catalogModels.filter { it.isOrchestrator && !it.isDisabled }
    }
    val activeOrchestrator = remember(orchestratorModels, selectedModelId) {
        orchestratorModels.firstOrNull { it.containsModelId(selectedModelId) }
            ?: orchestratorModels.firstOrNull()
    }
    val partitioned = remember(catalogModels) {
        CascadeModelConfig.partitionPrimaryAndExtraModels(catalogModels)
    }
    val primaryModels = partitioned.first
    val extraModels = partitioned.second
    val disabledModels = remember(catalogModels) {
        CascadeModelConfig.disabledModels(catalogModels)
    }
    val orchestratorSelected = settingsState.isEffortLockedForOrchestrator(scopedCascadeId) && activeOrchestrator != null
    var lastIndividualModelId by remember {
        mutableStateOf(
            primaryModels.firstOrNull { it.containsModelId(selectedModelId) }?.modelId
                ?: extraModels.firstOrNull { it.containsModelId(selectedModelId) }?.modelId
                ?: primaryModels.firstOrNull()?.modelId
                ?: "",
        )
    }
    LaunchedEffect(selectedModelId, orchestratorSelected) {
        if (!orchestratorSelected && selectedModelId.isNotBlank()) {
            lastIndividualModelId = selectedModelId
        }
    }

    var showMoreModels by remember {
        mutableStateOf(extraModels.any { it.containsModelId(selectedModelId) })
    }

    val selectedPrimaryModel = remember(primaryModels, selectedModelId, orchestratorSelected) {
        if (orchestratorSelected) null
        else primaryModels.firstOrNull { it.containsModelId(selectedModelId) }
    }
    val unselectedPrimaryModels = remember(primaryModels, selectedPrimaryModel) {
        if (selectedPrimaryModel == null) primaryModels
        else primaryModels.filterNot { it.modelId == selectedPrimaryModel.modelId }
    }
    val selectedExtraModel = remember(extraModels, selectedModelId, orchestratorSelected) {
        if (orchestratorSelected) null
        else extraModels.firstOrNull { it.containsModelId(selectedModelId) }
    }
    val unselectedExtraModels = remember(extraModels, selectedExtraModel) {
        if (selectedExtraModel == null) extraModels
        else extraModels.filterNot { it.modelId == selectedExtraModel.modelId }
    }

    LaunchedEffect(
        connectionState.hasPairedBackend,
        connectionState.isConnected,
        connectionState.isCloudOnline,
        connectionState.activeHost?.instanceId,
    ) {
        if (connectionState.hasPairedBackend || connectionState.isConnected) {
            // Defer background catalog refresh past the bottom sheet settle spring (~450ms)
            // when a live catalog is already cached so opening and dragging stay stutter-free.
            if (settingsState.hasLiveModelCatalog) {
                delay(450L)
            }
            try {
                coordinator.refreshModelCatalog()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort live catalog refresh when opening model sheet.
            }
        }
    }

    LaunchedEffect(selectedModelId, extraModels) {
        if (extraModels.any { it.containsModelId(selectedModelId) }) {
            showMoreModels = true
        }
    }

    val openUsageSubpage: () -> Unit = {
        showUsagePage = true
        if (isLivePairedMode) {
            coroutineScope.launch {
                try {
                    coordinator.refreshModelCatalog()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort quota refresh.
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AntigravityMaterialSheetContainer(
            onDismiss = onDismiss,
            modifier = Modifier
                .fillMaxSize()
                .background(if (showHomeBackdrop) colors.canvasObsidian else Color.Transparent),
            sheetModifier = Modifier.testTag("model-picker-sheet"),
            containerColor = colors.surfaceSheetContainer,
            backdrop = if (showHomeBackdrop) {
                {
                    AgentsHomeScreen(
                        coordinator = coordinator,
                        onOpenSidebar = {},
                        onOpenConversation = {},
                        showGreeting = false,
                        showNeedsApprovalBanner = false,
                        showSearchAction = false,
                        showHostChevron = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                null
            },
        ) {
            // Inside the sheet, which is a window of its own.
            BackHandler(enabled = showUsagePage) { showUsagePage = false }

            val bodyScrollState = rememberScrollState()
            LaunchedEffect(showUsagePage) {
                bodyScrollState.scrollTo(0)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = spacing.s12, end = spacing.s12, bottom = spacing.s24),
                verticalArrangement = Arrangement.spacedBy(spacing.s14),
            ) {
                // Header (`Model` + optional Refresh + `Done`, or `← Usage` + `Done`)
                if (showUsagePage) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = style.metrics.minTouchTarget),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                    ) {
                        PocketIonTopBarIconButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = tr("Back to models", "返回模型"),
                            onClick = { showUsagePage = false },
                            modifier = Modifier.testTag("btn-usage-back"),
                        )
                        Text(
                            text = tr("Usage", "用量"),
                            style = style.typography.headlineSmall,
                            color = colors.inkReading,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        PocketIonTextActionButton(
                            text = tr("Done", "完成"),
                            onClick = onDismiss,
                            modifier = Modifier.testTag("btn-model-done"),
                        )
                    }
                } else {
                    PocketIonSheetHeader(
                        title = tr("Model", "模型"),
                        showCloseButton = false,
                        trailingContent = {
                            if (isLivePairedMode) {
                                IconButton(
                                    onClick = {
                                        coroutineScope.launch {
                                            try {
                                                coordinator.refreshModelCatalog(forceRefresh = true)
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Non-fatal manual refresh failure.
                                            }
                                        }
                                    },
                                    enabled = !settingsState.isRefreshingModels,
                                    modifier = Modifier
                                        .size(style.metrics.minTouchTarget)
                                        .testTag("btn-refresh-models"),
                                ) {
                                    if (settingsState.isRefreshingModels) {
                                        PocketIonBrandRingSpinner(
                                            tint = colors.slotIonBlue,
                                            label = UeWords.loading(tr("models", "模型"), LocalAppLanguage.current),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = LineGlyphs.Refresh,
                                            contentDescription = tr("Refresh models", "刷新模型列表"),
                                            tint = colors.inkReading,
                                            modifier = Modifier.size(style.iconSizes.toolbar),
                                        )
                                    }
                                }
                            }
                            PocketIonTextActionButton(
                                text = tr("Done", "完成"),
                                onClick = onDismiss,
                                modifier = Modifier.testTag("btn-model-done"),
                            )
                        },
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(bodyScrollState),
                ) {
                    AnimatedContent(
                        targetState = showUsagePage,
                        transitionSpec = { AntigravityMotion.routeTransition(designProfile, reducedMotion) },
                        label = "modelSheetSubpageTransition",
                        modifier = Modifier.fillMaxWidth(),
                    ) { showingUsage ->
                        if (showingUsage) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = spacing.s4)
                                    .testTag("model-usage-page"),
                                verticalArrangement = Arrangement.spacedBy(spacing.s14),
                            ) {
                                UsagePoolCard(
                                    title = tr("Gemini Models", "Gemini 模型"),
                                    weeklyPercent = quota.geminiWeeklyPercent,
                                    weeklyFraction = quota.geminiWeeklyRemaining.toFloat(),
                                    weeklyResetText = quota.resolvedGeminiWeeklyResetText(lang),
                                    fiveHourPercent = quota.geminiFiveHourPercent,
                                    fiveHourFraction = quota.geminiFiveHourRemaining.toFloat(),
                                    fiveHourResetText = quota.resolvedGeminiFiveHourResetText(lang),
                                    tagPrefix = "usage-gemini",
                                )
                                UsagePoolCard(
                                    title = tr("Claude and GPT models", "Claude 与 GPT 模型"),
                                    weeklyPercent = quota.partnerWeeklyPercent,
                                    weeklyFraction = quota.partnerWeeklyRemaining.toFloat(),
                                    weeklyResetText = quota.resolvedPartnerWeeklyResetText(lang),
                                    fiveHourPercent = quota.partnerFiveHourPercent,
                                    fiveHourFraction = quota.partnerFiveHourRemaining.toFloat(),
                                    fiveHourResetText = quota.resolvedPartnerFiveHourResetText(lang),
                                    tagPrefix = "usage-partner",
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = spacing.s4),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = tr("Plan: $resolvedPlanName", "套餐：$resolvedPlanName"),
                                        style = style.typography.secondary,
                                        color = colors.inkMuted,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (isLivePairedMode) {
                                        PocketIonTextActionButton(
                                            text = tr("Refresh", "刷新"),
                                            onClick = {
                                                coroutineScope.launch {
                                                    try {
                                                        coordinator.refreshModelCatalog(forceRefresh = true)
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (_: Throwable) {
                                                    }
                                                }
                                            },
                                            enabled = !settingsState.isRefreshingModels,
                                            tint = colors.slotIonBlueText,
                                            leadingIcon = Icons.Rounded.Refresh,
                                            modifier = Modifier.testTag("btn-usage-refresh"),
                                        )
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateContentSize(
                                        animationSpec = AntigravityMotion.Springs.defaultSpatial(
                                            reducedMotion = reducedMotion,
                                        ),
                                    ),
                                verticalArrangement = Arrangement.spacedBy(spacing.s14),
                            ) {
                                // Live sync banner when paired but live account catalog hasn't arrived yet
                                if (isLivePairedMode && !settingsState.hasLiveModelCatalog) {
                                    val isSyncing = settingsState.isRefreshingModels || connectionState.isConnecting
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = spacing.s4)
                                            .testTag("model-sync-status-banner"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                                    ) {
                                        if (isSyncing) {
                                            PocketIonBrandRingSpinner(tint = colors.slotIonBlue)
                                        } else {
                                            Icon(
                                                imageVector = SolidGlyphs.Info,
                                                contentDescription = null,
                                                tint = colors.inkMuted,
                                                modifier = Modifier.size(spacing.s16),
                                            )
                                        }
                                        Text(
                                            text = if (isSyncing) {
                                                tr("Syncing your account's model list...", "正在同步当前账号的模型列表…")
                                            } else {
                                                tr(
                                                    "Showing default catalog · Tap Refresh to sync account models",
                                                    "当前为默认列表 · 点击刷新以同步账号模型",
                                                )
                                            },
                                            style = style.typography.bodyMedium,
                                            color = colors.inkSecondary,
                                        )
                                    }
                                }

                                // 1. Orchestrator standalone card with M3 Switch (`099` / `v2-and-model.png`)
                                if (activeOrchestrator != null) {
                                    OrchestratorSwitchCard(
                                        orchestrator = activeOrchestrator,
                                        orchestratorModels = orchestratorModels,
                                        selectedModelId = selectedModelId,
                                        checked = orchestratorSelected,
                                        onToggle = { enable ->
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (enable) {
                                                coordinator.settingsStore.selectModelForConversation(
                                                    cascadeId = scopedCascadeId,
                                                    modelId = activeOrchestrator.modelId,
                                                )
                                            } else {
                                                val fallbackId = lastIndividualModelId.takeIf { it.isNotBlank() }
                                                    ?: primaryModels.firstOrNull()?.modelId
                                                if (!fallbackId.isNullOrBlank()) {
                                                    coordinator.settingsStore.selectModelForConversation(
                                                        cascadeId = scopedCascadeId,
                                                        modelId = fallbackId,
                                                    )
                                                }
                                            }
                                        },
                                        onSelectPreset = { presetId ->
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            coordinator.settingsStore.selectModelForConversation(
                                                cascadeId = scopedCascadeId,
                                                modelId = presetId,
                                            )
                                        },
                                    )
                                }

                                // 2. Floating Selected Model Card + M3 Outlined Effort Segmented Control
                                val floatingSelectedModel = selectedPrimaryModel ?: selectedExtraModel
                                if (floatingSelectedModel != null) {
                                    SelectedModelEffortCard(
                                        model = floatingSelectedModel,
                                        selectedEffort = selectedEffort,
                                        onSelectEffort = { level ->
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            coordinator.settingsStore.selectThinkingEffortForConversation(
                                                cascadeId = scopedCascadeId,
                                                effort = level,
                                            )
                                        },
                                    )
                                }

                                // 3. The other models; "More models" is the last row of their group
                                val hasMoreModels = extraModels.isNotEmpty()
                                if (unselectedPrimaryModels.isNotEmpty() || hasMoreModels) {
                                    val selectModel: (CascadeModelConfig) -> Unit = { model ->
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        coordinator.settingsStore.selectModelForConversation(
                                            cascadeId = scopedCascadeId,
                                            modelId = model.modelId,
                                        )
                                    }
                                    val showsExtraModels = showMoreModels && unselectedExtraModels.isNotEmpty()
                                    val rowCount = unselectedPrimaryModels.size + if (hasMoreModels) 1 else 0
                                    PocketIonSegmentedGroup {
                                        unselectedPrimaryModels.forEachIndexed { index, model ->
                                            UnselectedModelSegmentedRow(
                                                model = model,
                                                position = PocketIonSegmentedPosition.forIndex(index, rowCount),
                                                onClick = { selectModel(model) },
                                            )
                                        }
                                        AnimatedVisibility(
                                            visible = showsExtraModels,
                                            enter = AntigravityMotion.Disclosure.expandEnterTransition(
                                                profile = designProfile,
                                                reducedMotion = reducedMotion,
                                            ),
                                            exit = AntigravityMotion.Disclosure.collapseExitTransition(
                                                reducedMotion = reducedMotion,
                                            ),
                                        ) {
                                            PocketIonSegmentedGroup {
                                                unselectedExtraModels.forEachIndexed { index, extra ->
                                                    UnselectedModelSegmentedRow(
                                                        model = extra,
                                                        position = if (index == 0 && unselectedPrimaryModels.isEmpty()) {
                                                            PocketIonSegmentedPosition.TOP
                                                        } else {
                                                            PocketIonSegmentedPosition.MIDDLE
                                                        },
                                                        onClick = { selectModel(extra) },
                                                    )
                                                }
                                            }
                                        }
                                        if (hasMoreModels) {
                                            MoreModelsRow(
                                                isExpanded = showMoreModels,
                                                position = if (rowCount == 1 && !showsExtraModels) {
                                                    PocketIonSegmentedPosition.SINGLE
                                                } else {
                                                    PocketIonSegmentedPosition.BOTTOM
                                                },
                                                onClick = { showMoreModels = !showMoreModels },
                                            )
                                        }
                                    }
                                }

                                // 4. Unavailable / Paid-Plan Models
                                if (disabledModels.isNotEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("disabled-models-section"),
                                        verticalArrangement = Arrangement.spacedBy(spacing.s6),
                                    ) {
                                        Text(
                                            text = OfficialGoogleSubscriptionLinks.paidModelsSectionHeader(language = lang),
                                            style = style.typography.eyebrow,
                                            color = colors.inkSecondary,
                                            modifier = Modifier.padding(horizontal = spacing.s16),
                                        )

                                        PocketIonSegmentedGroup {
                                            disabledModels.forEachIndexed { idx, lockedModel ->
                                                val position = PocketIonSegmentedPosition.forIndex(idx, disabledModels.size)
                                                PocketIonListRow(
                                                    title = lockedModel.canonicalDisplayName,
                                                    rhythm = PocketIonRowRhythm.ANDROID_M3,
                                                    segmentPosition = position,
                                                    containerColor = colors.surfacePopover,
                                                    onClick = { selectedLockedModelForNotice = lockedModel },
                                                    leadingContent = {
                                                        PocketIonLeadingIconBox(
                                                            icon = Icons.Rounded.Lock,
                                                            slot = PocketIonAccentSlot.NEUTRAL,
                                                            iconTint = colors.inkMuted,
                                                        )
                                                    },
                                                    trailingContent = {
                                                        Surface(
                                                            shape = CircleShape,
                                                            color = Color.Transparent,
                                                            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                                                        ) {
                                                            Text(
                                                                text = lockedModel.resolvedDisabledBadge(lang),
                                                                style = style.typography.labelSmall,
                                                                color = colors.inkMuted,
                                                                modifier = Modifier.padding(
                                                                    horizontal = spacing.s8,
                                                                    vertical = spacing.s2,
                                                                ),
                                                            )
                                                        }
                                                        IconButton(
                                                            onClick = { selectedLockedModelForNotice = lockedModel },
                                                            modifier = Modifier
                                                                .size(style.metrics.minTouchTarget)
                                                                .testTag("btn-disabled-model-info-${lockedModel.modelId}"),
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.Info,
                                                                contentDescription = tr("Why unavailable", "查看不可用说明"),
                                                                tint = colors.inkSecondary,
                                                                modifier = Modifier.size(style.iconSizes.row),
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("model-row-disabled-${lockedModel.modelId}"),
                                                )
                                            }
                                        }
                                    }
                                }

                                // 5. Compact 2-Column Quota Strip (`Weekly quota` + `Resets in`, `099` / `v2-and-model.png`)
                                val compactResetValue = remember(quota, lang) {
                                    extractCompactResetDuration(quota.resolvedGeminiFiveHourResetText(lang))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                                ) {
                                    QuotaMetricTile(
                                        icon = SolidGlyphs.Clock,
                                        value = "${quota.geminiWeeklyPercent.coerceIn(0, 100)}%",
                                        label = tr("Weekly quota", "每周额度"),
                                        onClick = openUsageSubpage,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("btn-view-usage"),
                                    )
                                    QuotaMetricTile(
                                        icon = SolidGlyphs.Bolt,
                                        value = compactResetValue
                                            ?: "${quota.geminiFiveHourPercent.coerceIn(0, 100)}%",
                                        label = if (compactResetValue != null) {
                                            tr("Resets in", "距离重置")
                                        } else {
                                            tr("5h limit", "5 小时额度")
                                        },
                                        onClick = openUsageSubpage,
                                        modifier = Modifier.weight(1f),
                                    )
                                }

                                Text(
                                    text = tr(
                                        "Applies from your next message, in this conversation.",
                                        "将从本会话的下一条消息开始生效。",
                                    ),
                                    style = style.typography.bodyMedium,
                                    color = colors.inkSecondary,
                                    modifier = Modifier.padding(horizontal = spacing.s4),
                                )
                            }
                        }
                    }
                }
            }

            // Over the sheet, so composed in it.
            val activeLockedModel = selectedLockedModelForNotice
            if (activeLockedModel != null) {
                PocketIonModalDialog(
                    title = activeLockedModel.canonicalDisplayName,
                    onDismiss = { selectedLockedModelForNotice = null },
                    dialogTestTag = "third-party-subscription-dialog",
                    icon = Icons.Rounded.Lock,
                    iconSlot = PocketIonAccentSlot.NEUTRAL,
                    actions = {
                        PocketIonTextActionButton(
                            text = tr("Close", "关闭"),
                            onClick = { selectedLockedModelForNotice = null },
                            tint = colors.inkSecondary,
                        )
                        PocketIonTextActionButton(
                            text = tr("Refresh models", "刷新模型"),
                            onClick = {
                                selectedLockedModelForNotice = null
                                coroutineScope.launch {
                                    try {
                                        coordinator.refreshModelCatalog(forceRefresh = true)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                    }
                                }
                            },
                            tint = colors.slotIonBlueText,
                            modifier = Modifier.testTag("btn-sheet-refresh-models"),
                        )
                    },
                ) {
                    Text(
                        text = activeLockedModel.resolvedDisabledBadge(lang),
                        style = style.typography.eyebrow,
                        color = colors.inkSecondary,
                    )
                    Text(
                        text = OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(lang),
                        style = style.typography.bodyMedium,
                        color = colors.inkBody,
                    )
                    PocketIonPrimaryButton(
                        text = tr("Get Google App on Google Play", "前往下载 Google"),
                        onClick = {
                            openPlayStoreApp(
                                context = context,
                                packageName = OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_APP_PACKAGE,
                                fallbackUrl = OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_APP_PLAY_STORE_URL,
                            )
                        },
                        size = PocketIonButtonSize.REGULAR_48,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn-sheet-google-app"),
                    )
                }
            }
        }
    }
}

private fun openPlayStoreApp(
    context: Context,
    packageName: String,
    fallbackUrl: String,
) {
    val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val openedMarket = runCatching { context.startActivity(marketIntent) }.isSuccess
    if (!openedMarket) {
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(webIntent) }
    }
}

@Composable
private fun OrchestratorSwitchCard(
    orchestrator: CascadeModelConfig,
    orchestratorModels: List<CascadeModelConfig>,
    selectedModelId: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val reducedMotion = style.reducedMotion
    val shape = RoundedCornerShape(style.radii.card)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model-row-orchestrator"),
        shape = shape,
        color = colors.surfacePopover,
        border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Switch) { onToggle(!checked) }
                .padding(horizontal = spacing.s16, vertical = spacing.s12),
            verticalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s16),
            ) {
                PocketIonLeadingIconBox(
                    icon = SolidGlyphs.Sparkle,
                    slot = PocketIonAccentSlot.ION_BLUE,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                ) {
                    Text(
                        text = tr("Orchestrator", "编排器"),
                        style = style.typography.titleMedium,
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = tr("Splits work across agents", "自动在多个智能体间分工"),
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PocketIonSwitch(
                    checked = checked,
                    onCheckedChange = onToggle,
                )
            }

            AnimatedVisibility(
                visible = checked && orchestratorModels.size > 1,
                enter = fadeIn(
                    animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion),
                ) + expandVertically(
                    animationSpec = AntigravityMotion.ModelSwitch.effortGrowSizeSpec(reducedMotion),
                ),
                exit = fadeOut(
                    animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion),
                ) + shrinkVertically(
                    animationSpec = AntigravityMotion.ModelSwitch.effortGrowSizeSpec(reducedMotion),
                ),
            ) {
                PocketIonSegmentedControl(
                    options = orchestratorModels,
                    selectedOption = orchestratorModels.firstOrNull { it.containsModelId(selectedModelId) },
                    labelFor = { preset -> preset.shortOrchestratorRoleLabel },
                    onSelect = { preset -> onSelectPreset(preset.modelId) },
                    optionTestTag = { preset -> "orchestrator-chip-${preset.shortOrchestratorRoleLabel.lowercase()}" },
                )
            }
        }
    }
}

@Composable
private fun SelectedModelEffortCard(
    model: CascadeModelConfig,
    selectedEffort: ThinkingEffortLevel,
    onSelectEffort: (ThinkingEffortLevel) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val shape = RoundedCornerShape(style.radii.card)
    val subtitle = model.subtitle.trim().takeIf { it.isNotEmpty() }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model-row-${model.modelId}"),
        shape = shape,
        color = colors.surfacePopover,
        border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16, vertical = spacing.s14),
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                    ) {
                        Text(
                            text = model.canonicalDisplayName,
                            style = style.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkReading,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        ModelBadge(model)
                    }
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = style.typography.bodyMedium,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                PocketIonDoneCheckMorph(
                    completed = true,
                    size = style.iconSizes.composer,
                    tint = colors.inkReading,
                )
            }

            if (model.supportsEffortAdjustment) {
                PocketIonSegmentedControl(
                    options = model.supportedEfforts,
                    selectedOption = selectedEffort,
                    labelFor = { level -> effortDisplayLabel(level, lang) },
                    onSelect = onSelectEffort,
                    optionTestTag = { level -> "effort-chip-${level.name.lowercase()}" },
                )
            }
        }
    }
}

@Composable
private fun UnselectedModelSegmentedRow(
    model: CascadeModelConfig,
    position: PocketIonSegmentedPosition,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }
    val shape = pocketIonSegmentedShape(position)
    val subtitle = model.subtitle.trim().takeIf { it.isNotEmpty() }

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = shape,
        color = colors.surfacePopover,
        border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(
                minHeight = if (subtitle != null) {
                    spacing.androidRowTwoLineHeight
                } else {
                    spacing.androidRowSingleLineHeight
                },
            )
            .antigravityTactilePress(
                interactionSource = interactionSource,
                pressedScale = AntigravityMotion.ModelSwitch.PRESS_SCALE,
            )
            .testTag("model-row-${model.modelId}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16, vertical = spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    Text(
                        text = model.canonicalDisplayName,
                        style = style.typography.titleMedium,
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    ModelBadge(model)
                }
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** "New" is outlined, any other tag of a model sits on a fill. */
@Composable
private fun ModelBadge(model: CascadeModelConfig) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isNew = model.isNewBadge && !model.isDisabled
    val text = if (isNew) {
        tr("New", "新")
    } else {
        model.badgeTag?.takeIf { it.isNotBlank() && !it.equals("New", ignoreCase = true) } ?: return
    }
    Surface(
        shape = RoundedCornerShape(style.spacing.s6),
        color = if (isNew) Color.Transparent else colors.surfaceWell,
        border = if (isNew) BorderStroke(style.metrics.dividerThickness, colors.hairlineStrong) else null,
    ) {
        Text(
            text = text,
            style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold).wholeLines(),
            color = colors.inkSecondary,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = style.spacing.s8, vertical = style.spacing.s2),
        )
    }
}

@Composable
private fun MoreModelsRow(
    isExpanded: Boolean,
    position: PocketIonSegmentedPosition,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(pocketIonSegmentedShape(position))
            .background(colors.surfacePopover)
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = style.spacing.androidRowSingleLineHeight)
            .padding(horizontal = style.spacing.s16)
            .testTag("btn-more-models"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (isExpanded) tr("Fewer models", "收起更多模型") else tr("More models", "更多模型"),
            style = style.typography.titleMedium,
            color = colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (isExpanded) LineGlyphs.ChevronUp else LineGlyphs.ChevronDown,
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(style.iconSizes.toolbar),
        )
    }
}

@Composable
private fun QuotaMetricTile(
    icon: ImageVector,
    value: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(style.radii.card)

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = shape,
        color = colors.surfacePopover,
        border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        shadowElevation = 0.dp,
        modifier = modifier
            .defaultMinSize(minHeight = spacing.s48 + spacing.s16)
            .antigravityTactilePress(
                interactionSource = interactionSource,
                pressedScale = AntigravityMotion.ModelSwitch.PRESS_SCALE,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s12, vertical = spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            PocketIonLeadingIconBox(
                icon = icon,
                slot = PocketIonAccentSlot.NEUTRAL,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                Text(
                    text = value,
                    style = style.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = label,
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val COMPACT_RESET_DURATION_REGEX = Regex("""(\d+\s*[hdm]|<\s*1\s*m|\d+\s*小时|\d+\s*分钟|\d+\s*天)""", RegexOption.IGNORE_CASE)

private fun extractCompactResetDuration(resetText: String?): String? {
    val raw = resetText?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val match = COMPACT_RESET_DURATION_REGEX.find(raw)
    return match?.value?.trim()
}

private fun effortDisplayLabel(level: ThinkingEffortLevel, lang: AppLanguage): String = when (level) {
    ThinkingEffortLevel.LOW -> lang.t("Low", "低")
    ThinkingEffortLevel.MEDIUM -> lang.t("Medium", "中")
    ThinkingEffortLevel.HIGH -> lang.t("High", "高")
    ThinkingEffortLevel.EXTRA -> lang.t("Extra High", "极高")
}

internal fun formatPlanQuotaLabel(plan: String, lang: AppLanguage): String {
    val trimmed = plan.trim()
    if (trimmed.isEmpty()) return ""
    val lower = trimmed.lowercase()
    return when (lang) {
        AppLanguage.ENGLISH -> if (lower.endsWith("quota")) trimmed else "$trimmed Quota"
        AppLanguage.ZH_HANS -> when {
            trimmed.endsWith("额度") -> trimmed
            lower.endsWith(" quota") -> "${trimmed.dropLast(6)} 额度"
            else -> "$trimmed 额度"
        }
    }
}

@Composable
private fun UsagePoolCard(
    title: String,
    weeklyPercent: Int,
    weeklyFraction: Float,
    weeklyResetText: String?,
    fiveHourPercent: Int,
    fiveHourFraction: Float,
    fiveHourResetText: String?,
    tagPrefix: String,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    PocketIonGroupedCard(
        containerColor = colors.surfacePopover,
        borderColor = if (colors.isDark) Color.Transparent else colors.cardBorder,
        cornerRadius = style.radii.card,
    ) {
        Text(
            text = title,
            style = style.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.inkReading,
            modifier = Modifier.padding(
                start = spacing.s16,
                end = spacing.s16,
                top = spacing.s16,
                bottom = spacing.s12,
            ),
        )
        PocketIonInsetDivider(inset = PocketIonDividerInset.FULL)
        UsageLimitMetricRow(
            label = tr("Weekly limit", "每周额度"),
            resetText = weeklyResetText,
            percent = weeklyPercent,
            fraction = weeklyFraction,
            testTag = "$tagPrefix-weekly",
        )
        PocketIonInsetDivider(inset = PocketIonDividerInset.TEXT_ONLY)
        UsageLimitMetricRow(
            label = tr("5h limit", "5 小时额度"),
            resetText = fiveHourResetText,
            percent = fiveHourPercent,
            fraction = fiveHourFraction,
            testTag = "$tagPrefix-5h",
        )
    }
}

@Composable
private fun UsageLimitMetricRow(
    label: String,
    resetText: String?,
    percent: Int,
    fraction: Float,
    testTag: String,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val clampedPct = percent.coerceIn(0, 100)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.s16, vertical = spacing.s14)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s12),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.s2),
        ) {
            Text(
                text = label,
                style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!resetText.isNullOrBlank()) {
                Text(
                    text = resetText,
                    style = style.typography.secondary,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            Text(
                text = tr("$clampedPct% left", "剩余 $clampedPct%"),
                style = style.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = colors.inkSecondary,
                maxLines = 1,
                softWrap = false,
            )
            QuotaCircularProgressRing(
                fraction = fraction,
                size = style.iconSizes.androidBar,
                strokeWidth = style.metrics.dividerThickness * 2.5f,
            )
        }
    }
}

@Composable
fun QuotaCircularProgressRing(
    fraction: Float,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    strokeWidth: Dp = 2.8.dp,
) {
    val colors = LocalPocketIonStyle.current.colors
    val clamped = fraction.coerceIn(0f, 1f)
    val arcColor = when {
        clamped < 0.15f -> colors.statusError
        clamped < 0.30f -> colors.statusWaiting
        else -> colors.statusDone
    }
    val trackColor = colors.ringTrack
    Canvas(modifier = modifier.size(size)) {
        val strokePx = strokeWidth.toPx()
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
        drawCircle(color = trackColor, style = stroke)
        if (clamped > 0f) {
            drawArc(
                color = arcColor,
                startAngle = -90f,
                sweepAngle = 360f * clamped,
                useCenter = false,
                style = stroke,
            )
        }
    }
}
