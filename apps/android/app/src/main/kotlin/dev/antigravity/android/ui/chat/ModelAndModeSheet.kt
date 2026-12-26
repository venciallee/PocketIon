package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.OfficialGoogleSubscriptionLinks
import dev.antigravity.shared.model.ThinkingEffortLevel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Picks the model and how hard it thinks (`v2-and-model`). Both apply as soon as they are tapped and the sheet stays open,
 * because the level belongs to the model. Names, levels and texts come from the computer; its last list stays when it is away.
 */
@Composable
fun ModelAndModeSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    initialShowUsagePage: Boolean = false,
    conversationCascadeId: String? = null,
    modifier: Modifier = Modifier,
    initialLockedModelId: String? = null,
) {
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val settings by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val health by coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()

    val cascadeId = conversationCascadeId?.trim()?.takeIf { it.isNotEmpty() }
    val choices = remember(settings, cascadeId) { ModelChoices.of(settings, cascadeId) }
    var showsMoreModels by remember { mutableStateOf(choices.isChosenAmongMore) }
    if (choices.isChosenAmongMore) showsMoreModels = true
    val select = rememberModelSelect(coordinator, cascadeId, choices)
    var page by remember(initialShowUsagePage) {
        val locked = choices.locked.firstOrNull { it.modelId == initialLockedModelId }
        mutableStateOf<ModelPage?>(if (initialShowUsagePage) ModelPage.Usage else locked?.let { ModelPage.Locked(it) })
    }

    val hasComputer = connection.hasPairedBackend || connection.isConnected
    val refresh = remember(coordinator) { ModelListRefresh(coordinator) }
    val refreshNow: () -> Unit = { scope.launch { refresh.run(isForced = true) } }
    LaunchedEffect(hasComputer, connection.isConnected, connection.isCloudOnline, connection.activeHost?.instanceId) {
        if (!hasComputer) return@LaunchedEffect
        // With a list to show, the new one waits until the sheet stands still.
        if (settings.hasLiveModelCatalog) delay(SHEET_SETTLES_MS)
        refresh.run()
    }
    val note = if (hasComputer) modelListNote(connection, health, settings, refresh.failure, lang) else null

    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Title(tr("Model", "模型")),
        onDismiss = onDismiss,
        modifier = modifier.testTag("model-picker-sheet"),
        action = if (hasComputer) {
            SheetAction(
                text = tr("Refresh models", "刷新模型"),
                icon = LineGlyphs.Refresh,
                isLoading = settings.isRefreshingModels,
                onClick = refreshNow,
            )
        } else {
            null
        },
        tags = SheetTags(action = "btn-refresh-models"),
        page = page?.let { open ->
            {
                when (open) {
                    ModelPage.Usage -> ModelUsagePage(
                        settings = settings,
                        note = note.takeIf { refresh.failure != null },
                        onRefresh = refreshNow.takeIf { hasComputer },
                        onBack = { page = null },
                    )
                    is ModelPage.Locked -> LockedModelPage(
                        model = open.model,
                        onRefresh = {
                            page = null
                            refreshNow()
                        },
                        onBack = { page = null },
                    )
                }
            }
        },
    ) {
        if (note != null) item(key = "note") { ModelListNoteRow(note) }
        models(
            choices = choices,
            showsMoreModels = showsMoreModels,
            onMoreModels = { showsMoreModels = !showsMoreModels },
            select = select,
            onExplain = { page = ModelPage.Locked(it) },
            lockedTitle = OfficialGoogleSubscriptionLinks.paidModelsSectionHeader(language = lang),
        )
        item(key = "quota") {
            QuotaTiles(
                quota = settings.quota,
                onOpen = {
                    page = ModelPage.Usage
                    if (hasComputer) scope.launch { refresh.run() }
                },
            )
        }
        item(key = "from-when") {
            val style = LocalPocketIonStyle.current
            Text(
                text = tr("Applies from your next message, in this conversation.", "将从本会话的下一条消息开始生效。"),
                style = style.typography.bodyMedium,
                color = style.colors.inkSecondary,
                modifier = Modifier.padding(horizontal = style.spacing.s4),
            )
        }
    }
}

private const val SHEET_SETTLES_MS = 450L

/** What was opened from the list, in the same sheet. */
private sealed interface ModelPage {
    data object Usage : ModelPage
    data class Locked(val model: CascadeModelConfig) : ModelPage
}

/** Everything a tap can change. */
private class ModelSelect(
    val model: (id: String) -> Unit,
    val effort: (ThinkingEffortLevel) -> Unit,
    val orchestrator: (isOn: Boolean) -> Unit,
)

@Composable
private fun rememberModelSelect(
    coordinator: AntigravityCoreCoordinator,
    cascadeId: String?,
    choices: ModelChoices,
): ModelSelect {
    val haptics = LocalHapticFeedback.current
    // Where the switch goes back to when it is turned off.
    var lastSingleModel by remember { mutableStateOf(choices.chosen?.modelId ?: choices.primary.firstOrNull()?.modelId.orEmpty()) }
    LaunchedEffect(choices.selectedModelId, choices.isOrchestratorOn) {
        if (!choices.isOrchestratorOn && choices.selectedModelId.isNotBlank()) lastSingleModel = choices.selectedModelId
    }
    fun selectModel(id: String?) {
        if (id.isNullOrBlank()) return
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        coordinator.settingsStore.selectModelForConversation(cascadeId = cascadeId, modelId = id)
    }
    return ModelSelect(
        model = ::selectModel,
        effort = { level ->
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            coordinator.settingsStore.selectThinkingEffortForConversation(cascadeId = cascadeId, effort = level)
        },
        orchestrator = { isOn -> selectModel(if (isOn) choices.orchestrator?.modelId else lastSingleModel) },
    )
}

private fun SheetListScope.models(
    choices: ModelChoices,
    showsMoreModels: Boolean,
    onMoreModels: () -> Unit,
    select: ModelSelect,
    onExplain: (CascadeModelConfig) -> Unit,
    lockedTitle: String,
) {
    if (choices.orchestrator != null) {
        section(key = "orchestrator") {
            item {
                OrchestratorRow(
                    presets = choices.orchestrators,
                    selectedModelId = choices.selectedModelId,
                    isOn = choices.isOrchestratorOn,
                    onToggle = select.orchestrator,
                    onSelectPreset = select.model,
                )
            }
        }
    }
    val chosen = choices.chosen
    if (chosen != null) {
        section(key = "chosen") { item { ChosenModelCard(chosen, choices.effort, select.effort) } }
    }
    section(key = "models") {
        items(choices.otherPrimary, key = { it.modelId }) { model -> ModelRow(model) { select.model(model.modelId) } }
        if (showsMoreModels) {
            items(choices.otherMore, key = { it.modelId }) { model -> ModelRow(model) { select.model(model.modelId) } }
        }
        if (choices.more.isNotEmpty()) {
            item(key = "more") { MoreModelsRow(isExpanded = showsMoreModels, onClick = onMoreModels) }
        }
    }
    section(title = lockedTitle, key = "locked", tag = "disabled-models-section") {
        items(choices.locked, key = { it.modelId }) { model -> LockedModelRow(model) { onExplain(model) } }
    }
}
