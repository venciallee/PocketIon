package dev.antigravity.android.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPermissionRiskRamp
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetLastRow
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.SheetRowLineText
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.icons.toAccentSlot
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.SheetRowLine
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.localizedSummaryDescription
import dev.antigravity.shared.model.localizedTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * What the agent may do on its own (`v2-and-permissions`). A tap applies at once and closes the sheet. When it can't be
 * saved the old choice comes back, and the sheet stays open and says why.
 *
 * @param actionScope outlives the sheet, so that closing it doesn't stop a choice on its way to the computer.
 */
@Composable
fun PermissionsPresetOverlayScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit = {},
    isRemote: Boolean = false,
    isGlobalSettings: Boolean? = null,
    cascadeId: String? = null,
    showHomeBackdrop: Boolean = true,
    actionScope: CoroutineScope? = null,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val conversation = cascadeId?.takeIf { it.isNotBlank() && !showHomeBackdrop }
    val choice = rememberPermissionChoice(
        coordinator = coordinator,
        target = PermissionTarget(isRemote, isGlobal = isGlobalSettings ?: (conversation == null), cascadeId = conversation),
        actionScope = actionScope,
        onSaved = onDismiss,
    )
    val canvas = if (showHomeBackdrop) LocalPocketIonStyle.current.colors.canvasObsidian else Color.Transparent
    Box(modifier = modifier.background(canvas)) {
        if (showHomeBackdrop) {
            AgentsHomeScreen(
                coordinator = coordinator,
                onOpenSidebar = {},
                onOpenConversation = {},
                highlightPermissionsPill = true,
                showNeedsApprovalBanner = false,
                showSearchAction = false,
                showHostChevron = false,
                modifier = Modifier.fillMaxSize(),
            )
        }
        PocketIonModalSheet(
            kind = SheetKind.Short,
            header = SheetHeader.Title(permissionsTitle(isRemote, language)),
            onDismiss = onDismiss,
            modifier = Modifier.testTag("permissions-preset-popover"),
            lastRow = choice.lastRow(language),
            tags = PermissionTags,
        ) {
            permissionPresets(choice, language) {
                onDismiss()
                onOpenSettings()
            }
        }
    }
}

/** The same inside Add Context. */
@Composable
internal fun PermissionsPage(
    coordinator: AntigravityCoreCoordinator,
    target: PermissionTarget,
    actionScope: CoroutineScope?,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val choice = rememberPermissionChoice(coordinator, target, actionScope, onSaved = onDismiss)
    PocketIonSheetPage(
        header = SheetHeader.Title(permissionsTitle(target.isRemote, language), onBack = onBack),
        modifier = Modifier.testTag("permissions-preset-popover"),
        lastRow = choice.lastRow(language),
        tags = PermissionTags.copy(back = "btn-add-context-back"),
    ) {
        permissionPresets(choice, language) {
            onDismiss()
            onOpenSettings()
        }
    }
}

/** Whose permission it is. */
@Immutable
internal data class PermissionTarget(
    val isRemote: Boolean,
    /** What new conversations start with, else one conversation's. */
    val isGlobal: Boolean,
    /** `null` with one that wasn't sent yet. */
    val cascadeId: String?,
)

private val PermissionTags = SheetTags(lastRow = "permissions-sheet-sync-error")

private fun permissionsTitle(isRemote: Boolean, language: AppLanguage): String =
    if (isRemote) UeWords.cloudPermissions(language) else language.t("Permissions", "权限")

/** The preset that is on, the one that is on by default, and saving another one. */
@Stable
private class PermissionChoice(
    val target: PermissionTarget,
    val active: AgentPermissionPreset,
    val default: AgentPermissionPreset,
    private val saving: PermissionSaving,
) {
    fun pick(preset: AgentPermissionPreset) = saving.pick(preset, isAlreadyOn = preset == active)

    fun lastRow(language: AppLanguage): SheetLastRow? = saving.failed?.let { failed ->
        val reason = failed.reason ?: UeWords.couldnt(language.t("save the permission", "保存权限"), language)
        SheetLastRow.Failed(reason) { pick(failed.preset) }
    }
}

@Stable
private class PermissionSaving(
    private val scope: CoroutineScope,
    private val save: suspend (AgentPermissionPreset) -> PermissionSaveFailure?,
) {
    var failed by mutableStateOf<PermissionSaveFailure?>(null)
        private set
    var isSaved by mutableStateOf(false)
        private set

    fun pick(preset: AgentPermissionPreset, isAlreadyOn: Boolean) {
        failed = null
        if (isAlreadyOn) {
            isSaved = true
            return
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val failure = save(preset)
            failed = failure
            isSaved = failure == null
        }
    }
}

private data class PermissionSaveFailure(val preset: AgentPermissionPreset, val reason: String?)

@Composable
private fun rememberPermissionChoice(
    coordinator: AntigravityCoreCoordinator,
    target: PermissionTarget,
    actionScope: CoroutineScope?,
    onSaved: () -> Unit,
): PermissionChoice {
    val settings by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val sync by coordinator.syncState.collectAsStateWithLifecycle()
    val ownScope = rememberCoroutineScope()
    val scope = actionScope ?: ownScope
    val saving = remember(coordinator, target, scope) {
        PermissionSaving(scope) { preset -> coordinator.savePermission(preset, target) }
    }
    val currentOnSaved by rememberUpdatedState(onSaved)
    // Only while the sheet is there: a choice that is saved later must not close what is open by then.
    LaunchedEffect(saving.isSaved) {
        if (saving.isSaved) currentOnSaved()
    }
    val global = settings.permissionPresetFor(isRemote = target.isRemote)
    val active = if (target.isGlobal) {
        global
    } else {
        settings.effectivePermissionPresetFor(
            cascadeId = target.cascadeId,
            isRemote = target.isRemote,
            summaryOverride = sync.summaries.firstOrNull { it.cascadeId == target.cascadeId }?.permissionPreset,
        )
    }
    return PermissionChoice(
        target = target,
        active = active,
        default = if (target.isGlobal) AgentPermissionPreset.defaultPreset(isRemote = target.isRemote) else global,
        saving = saving,
    )
}

/** `null` when it was saved. The store has put the old choice back otherwise. */
private suspend fun AntigravityCoreCoordinator.savePermission(
    preset: AgentPermissionPreset,
    target: PermissionTarget,
): PermissionSaveFailure? = try {
    val result = if (target.isGlobal) {
        updateGlobalPermissionPreset(preset = preset, isRemote = target.isRemote)
    } else {
        updateConversationPermissionPreset(cascadeId = target.cascadeId, preset = preset, isRemote = target.isRemote)
    }
    if (result.succeeded) null else PermissionSaveFailure(preset, result.errorMessage?.takeIf { it.isNotBlank() })
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    PermissionSaveFailure(preset, error.message?.takeIf { it.isNotBlank() })
}

private fun SheetListScope.permissionPresets(
    choice: PermissionChoice,
    language: AppLanguage,
    onOpenSettings: () -> Unit,
) {
    item(key = "risk") { PermissionRiskBars(choice.target.isRemote) }
    section {
        items(AgentPermissionPreset.availablePresets(isRemote = choice.target.isRemote), key = { it.name }) { preset ->
            PermissionPresetRow(preset, choice)
        }
    }
    item(key = "note", belongsAbove = true) { PermissionNote(permissionNote(choice, language), onOpenSettings) }
}

@Composable
private fun PermissionPresetRow(preset: AgentPermissionPreset, choice: PermissionChoice) {
    val language = LocalAppLanguage.current
    val haptics = LocalHapticFeedback.current
    val isActive = choice.active == preset
    PocketIonListRow(
        title = preset.localizedTitle(language),
        // On as many lines as it needs: what a choice allows is never cut.
        subtitleContent = { SheetRowLineText(permissionLine(preset, isDefault = choice.default == preset, language)) },
        selected = isActive,
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            choice.pick(preset)
        },
        leadingContent = { PocketIonLeadingIconBox(icon = preset.semanticIcon.toMaterialIcon(), slot = preset.toAccentSlot()) },
        modifier = Modifier
            .testTag("preset-option-${preset.name.lowercase()}")
            .semantics {
                role = Role.RadioButton
                selected = isActive
            },
    )
}

private fun permissionLine(preset: AgentPermissionPreset, isDefault: Boolean, language: AppLanguage): SheetRowLine {
    val risk = language.t("High risk", "高风险").takeIf { preset == AgentPermissionPreset.TURBO }
    val allows = when (preset) {
        AgentPermissionPreset.REQUEST_REVIEW -> language.t("Every command requires approval.", "每条命令都需要你的确认。")
        AgentPermissionPreset.AUTO -> language.t("Sandboxed, agent decides the rest.", "沙箱隔离，其余由 Agent 判断。")
        AgentPermissionPreset.TURBO -> language.t("Run all commands without restrictions.", "直接运行所有命令。")
        else -> preset.localizedSummaryDescription(language)
    }
    return SheetRowLine(
        listOfNotNull(
            language.t("Default", "默认").takeIf { isDefault }?.let { SheetRowLine.Part(it, SheetRowLine.Tone.QUIET) },
            risk?.let { SheetRowLine.Part(it, SheetRowLine.Tone.NEEDS_YOU) },
            SheetRowLine.Part(allows, SheetRowLine.Tone.QUIET),
        ),
    )
}

private fun permissionNote(choice: PermissionChoice, language: AppLanguage): String {
    val scope = when {
        !choice.target.isGlobal -> language.t(
            "This conversation only. Default for new conversations: Settings › Permissions.",
            "仅作用于当前对话。新对话的默认权限在“设置 › 权限”中。",
        )
        choice.target.isRemote -> language.t(
            "Default for new Cloud conversations. Syncs with Settings › Permissions.",
            "新云端对话的默认权限，与“设置 › 权限”同步。",
        )
        else -> language.t(
            "Default for new conversations. Syncs with Settings › Permissions.",
            "新对话的默认权限，与“设置 › 权限”同步。",
        )
    }
    return listOf(scope, whereAutoRuns(language), whatCloudOffers(language)).joinToString(language.t(" ", ""))
}

/** Auto is missing in Cloud. The names are the ones the list shows. */
internal fun whereAutoRuns(lang: AppLanguage): String {
    val auto = AgentPermissionPreset.AUTO.localizedTitle(lang)
    return lang.t("$auto runs only on your own computer.", "“$auto”仅在你自己的电脑上运行。")
}

private fun whatCloudOffers(lang: AppLanguage): String {
    val review = AgentPermissionPreset.REQUEST_REVIEW.localizedTitle(lang)
    val turbo = AgentPermissionPreset.TURBO.localizedTitle(lang)
    return lang.t("Cloud offers $review or $turbo.", "云端提供“$review”或“$turbo”。")
}

/** Green to amber, as the rows below. Only a picture: TalkBack has the words of the rows. */
@Composable
private fun PermissionRiskBars(isRemote: Boolean) {
    val style = LocalPocketIonStyle.current
    if (!isRemote) {
        PocketIonPermissionRiskRamp()
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(style.metrics.progressSegmentGap),
    ) {
        listOf(style.colors.slotEmerald, style.colors.slotAmber).forEach { color ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(style.metrics.progressSegmentHeight)
                    .clip(RoundedCornerShape(style.radii.full))
                    .background(color),
            )
        }
    }
}

/** A tap opens the settings it names. */
@Composable
private fun PermissionNote(text: String, onOpenSettings: () -> Unit) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.bodyMedium,
        color = style.colors.inkSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.radii.sm8))
            .clickable(role = Role.Button, onClick = onOpenSettings)
            .padding(horizontal = style.spacing.s16)
            .testTag("preset-settings-footer"),
    )
}
