package dev.antigravity.android.ui.automations

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonChoiceMenuItem
import dev.antigravity.android.core.ui.components.PocketIonDrawnSizeLayout
import dev.antigravity.android.core.ui.components.PocketIonDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonHostLabel
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonMenuDivider
import dev.antigravity.android.core.ui.components.PocketIonMenuItem
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.components.controlOutline
import dev.antigravity.android.core.ui.components.fieldOutline
import dev.antigravity.android.core.ui.components.tonalFillOnCard
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationListPresentation
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.localizedTitle

/*
 * The parts of the Automations page (UE `v2-and-automations`). A row says what runs and when, and opens it; what you can
 * do to it is on its own page and in the row's long-press menu.
 */

private val FilterChipHeight = 32.dp
private val PromptFieldMinHeight = 56.dp

/** Drop the menu at the start of the text, over the row's lower edge. */
private val RowMenuOffset = DpOffset(x = 72.dp, y = (-8).dp)

/** What the computer named beside the first section title is, and whether it needs a word. */
internal data class AutomationHostLabel(val name: String, val isOnline: Boolean, val isCloud: Boolean = false)

/** The picked computer, or the one that is online when none is picked. */
internal fun automationHostLabel(
    state: ConnectionState,
    pairedHosts: List<RemoteHostInstance>,
    isVerificationMode: Boolean,
    lang: AppLanguage,
): AutomationHostLabel {
    val active = state.activeHost
    val fallbackName = ComputerWords.label(active?.hostname, lang)
    if (isVerificationMode) return AutomationHostLabel(fallbackName, isOnline = true)
    val online = pairedHosts.filter { state.isLocalHostOnline(it.instanceId, it.hostname) }
    val scope = state.selectedHostScope
    if (scope is AgentsHostFilterScope.LocalHost) {
        val name = scope.name.ifBlank { fallbackName }
        return AutomationHostLabel(ComputerWords.label(name, lang), isOnline = state.isLocalHostOnline(scope.id, name))
    }
    val isActiveOnline = active != null && state.isLocalHostOnline(active.instanceId, active.hostname)
    return when {
        pairedHosts.size > 1 && online.isNotEmpty() -> AutomationHostLabel(UeWords.allComputers(lang), isOnline = true)
        isActiveOnline -> AutomationHostLabel(fallbackName, isOnline = true)
        online.isNotEmpty() -> AutomationHostLabel(ComputerWords.label(online.first().hostname, lang), isOnline = true)
        state.isCloudOnline -> AutomationHostLabel(UeWords.cloud(lang), isOnline = true, isCloud = true)
        pairedHosts.size > 1 -> AutomationHostLabel(UeWords.allComputers(lang), isOnline = false)
        else -> AutomationHostLabel(fallbackName, isOnline = false)
    }
}

/** Says once which computer the automations run on, and switches it when there are several. */
@Composable
internal fun AutomationHostAccessory(
    label: AutomationHostLabel,
    pairedHosts: List<RemoteHostInstance>,
    selectedScope: AgentsHostFilterScope,
    isOnline: (RemoteHostInstance) -> Boolean,
    onSelectScope: ((AgentsHostFilterScope) -> Unit)?,
) {
    val slot = when {
        !label.isOnline -> PocketIonAccentSlot.AMBER
        label.isCloud -> PocketIonAccentSlot.ION_BLUE
        else -> PocketIonAccentSlot.EMERALD
    }
    val lang = LocalAppLanguage.current
    val problem = if (label.isOnline) null else UeWords.offline(lang)
    if (onSelectScope == null) {
        PocketIonHostLabel(name = label.name, slot = slot, problem = problem)
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Box {
        PocketIonHostLabel(
            name = label.name,
            slot = slot,
            problem = problem,
            onClick = { expanded = true },
            modifier = Modifier.testTag("automations-host-scope-picker"),
        )
        PocketIonDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PocketIonChoiceMenuItem(
                label = UeWords.allComputers(lang),
                selected = selectedScope is AgentsHostFilterScope.AllHosts,
                onClick = {
                    expanded = false
                    onSelectScope(AgentsHostFilterScope.AllHosts)
                },
            )
            PocketIonMenuDivider()
            pairedHosts.forEach { host ->
                val suffix = if (isOnline(host)) "" else UeWords.offline(lang).let { tr(" ($it)", "（$it）") }
                PocketIonChoiceMenuItem(
                    label = "${ComputerWords.label(host.hostname, lang)}$suffix",
                    selected = selectedScope is AgentsHostFilterScope.LocalHost && selectedScope.id == host.instanceId,
                    onClick = {
                        expanded = false
                        onSelectScope(AgentsHostFilterScope.LocalHost(host.instanceId, host.hostname))
                    },
                )
            }
        }
    }
}

/** Only the kinds that exist, and only once there are two to tell apart. */
@Composable
internal fun AutomationFilterStrip(
    selected: AutomationSectionKind?,
    present: List<AutomationSectionKind>,
    onSelect: (AutomationSectionKind?) -> Unit,
    modifier: Modifier = Modifier,
) {
    PocketIonDrawnSizeLayout {
        Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s8)) {
            AutomationFilterChip(tr("All", "全部"), selected == null, "filter-auto-all") { onSelect(null) }
            present.forEach { kind ->
                val (label, tag) = when (kind) {
                    AutomationSectionKind.SCHEDULED -> tr("Scheduled", "定时") to "filter-auto-scheduled"
                    AutomationSectionKind.ALWAYS_ON -> UeWords.alwaysOn(LocalAppLanguage.current) to "filter-auto-always-on"
                    AutomationSectionKind.PAUSED -> tr("Paused", "已暂停") to "filter-auto-paused"
                }
                AutomationFilterChip(label, selected == kind, tag) { onSelect(kind) }
            }
        }
    }
}

@Composable
private fun AutomationFilterChip(label: String, isSelected: Boolean, testTag: String, onClick: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val haptics = rememberAntigravityHaptics()
    val colors = style.colors
    val spacing = style.spacing
    Surface(
        onClick = {
            if (!isSelected) haptics.changed()
            onClick()
        },
        shape = RoundedCornerShape(style.radii.sm8),
        color = if (isSelected) colors.tonalButtonBackground else colors.canvasObsidian,
        border = if (isSelected) null else BorderStroke(style.metrics.dividerThickness, colors.controlOutline),
        modifier = Modifier
            .semantics {
                role = Role.RadioButton
                selected = isSelected
            }
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = FilterChipHeight)
                .padding(start = if (isSelected) spacing.s8 else spacing.s16, end = if (isSelected) spacing.s14 else spacing.s16),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            if (isSelected) {
                Icon(
                    imageVector = LineGlyphs.Tick,
                    contentDescription = null,
                    tint = colors.inkReading,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(text = label, style = style.typography.labelLarge, color = colors.inkReading, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Create with Prompt: say what should happen and when, in one line. The label sits on the outline from the start, and
 * Create only shows up once there is something to create.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutomationPromptField(
    text: String,
    onTextChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.slotIonBlue,
        unfocusedBorderColor = colors.fieldOutline,
        focusedLabelColor = colors.slotIonBlue,
        unfocusedLabelColor = colors.inkSecondary,
        focusedContainerColor = colors.canvasObsidian,
        unfocusedContainerColor = colors.canvasObsidian,
        cursorColor = colors.slotIonBlue,
    )
    val canSubmit = text.isNotBlank()
    BasicTextField(
        value = text,
        onValueChange = onTextChange,
        singleLine = true,
        textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
        cursorBrush = SolidColor(colors.slotIonBlue),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (canSubmit) onSubmit() }),
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = PromptFieldMinHeight)
            .testTag("input-automation-prompt"),
        decorationBox = { innerTextField ->
            OutlinedTextFieldDefaults.DecorationBox(
                // A label only leaves the middle of an empty field when it believes there is text; the hint is ours.
                value = "label stays on the outline",
                innerTextField = {
                    if (text.isEmpty()) {
                        Text(
                            text = tr("Every weekday at 9, summarize…", "每个工作日 9 点汇总变更…"),
                            style = style.typography.bodyLarge,
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                },
                enabled = true,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = interactionSource,
                label = {
                    Text(
                        text = tr("Create with a prompt", "用提示词创建"),
                        style = style.typography.bodySmall,
                        color = if (isFocused) colors.slotIonBlue else colors.inkSecondary,
                    )
                },
                trailingIcon = if (canSubmit) {
                    {
                        PocketIonPrimaryButton(
                            text = tr("Create", "创建"),
                            onClick = onSubmit,
                            size = PocketIonButtonSize.SMALL_40,
                            modifier = Modifier
                                .padding(end = style.spacing.s8)
                                .testTag("btn-create-automation"),
                        )
                    }
                } else {
                    null
                },
                colors = fieldColors,
                contentPadding = OutlinedTextFieldDefaults.contentPadding(),
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = true,
                        isError = false,
                        interactionSource = interactionSource,
                        colors = fieldColors,
                        shape = RoundedCornerShape(style.radii.md12),
                    )
                },
            )
        },
    )
}

/** What a row's long-press menu can do. */
internal data class AutomationRowActions(
    val onOpen: () -> Unit,
    val onRunNow: () -> Unit,
    val onPause: () -> Unit,
    val onResume: () -> Unit,
    val onRestart: () -> Unit,
    val onDelete: () -> Unit,
)

@Composable
internal fun AutomationRow(
    item: AutomationItem,
    /** Which computer it runs on, when the list mixes several. */
    hostSuffix: String?,
    segmentPosition: PocketIonSegmentedPosition,
    isMenuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    animated: Boolean,
    actions: AutomationRowActions,
) {
    val isPaused = item.section == AutomationSectionKind.PAUSED
    Box(modifier = Modifier.fillMaxWidth()) {
        PocketIonListRow(
            title = item.title,
            titleWeight = FontWeight.Normal,
            subtitle = automationRowSubtitle(item, hostSuffix, UeTime.Style.LINE),
            subtitleSpoken = if (item.saysLastRun && LocalPageNow.current.isKnown(item.lastRunAtEpochMs)) {
                automationRowSubtitle(item, hostSuffix, UeTime.Style.VOICE)
            } else {
                null
            },
            subtitleMaxLines = 1,
            segmentPosition = segmentPosition,
            leadingContent = { AutomationRowIcon(item, animated) },
            showChevron = !isPaused,
            trailingContent = when {
                isPaused -> {
                    { AutomationResumeButton(item, actions.onResume) }
                }
                item.needsReview -> {
                    { AutomationNeedsReviewDot() }
                }
                else -> null
            },
            onClick = actions.onOpen,
            onLongClick = { onMenuExpandedChange(true) },
            onLongClickLabel = tr("Actions", "更多操作"),
            modifier = Modifier.testTag("automation-card-${item.id}"),
        )
        AutomationRowMenu(
            item = item,
            expanded = isMenuExpanded,
            onDismiss = { onMenuExpandedChange(false) },
            actions = actions,
        )
    }
}

/** The row says how the last run went and when, in place of the schedule. */
private val AutomationItem.saysLastRun: Boolean
    get() = !isRunningNow && needsReview && section != AutomationSectionKind.SCHEDULED && lastRunText.isNotBlank()

@Composable
private fun automationRowSubtitle(item: AutomationItem, hostSuffix: String?, timeStyle: UeTime.Style): String {
    if (item.isRunningNow) {
        val isStarting = item.recentRuns.firstOrNull()?.status == AutomationRunStatus.STARTING
        return if (isStarting) UeWords.starting(LocalAppLanguage.current) else tr("Running now…", "正在运行…")
    }
    if (item.saysLastRun) {
        return automationLastRun(item, LocalPageNow.current, LocalAppLanguage.current, timeStyle)
    }
    val schedule = AutomationListPresentation.rowSubtitle(item.scheduleSummary, item.projectSlug)
    val isNamed = hostSuffix.isNullOrBlank() || schedule.contains(hostSuffix, ignoreCase = true)
    return if (isNamed) schedule else "$schedule · $hostSuffix"
}

@Composable
private fun AutomationRowIcon(item: AutomationItem, animated: Boolean) {
    val slot = when (item.section) {
        AutomationSectionKind.SCHEDULED -> PocketIonAccentSlot.VIOLET
        AutomationSectionKind.ALWAYS_ON -> if (item.needsReview) PocketIonAccentSlot.AMBER else PocketIonAccentSlot.EMERALD
        AutomationSectionKind.PAUSED -> PocketIonAccentSlot.NEUTRAL
    }
    if (item.isRunningNow) {
        Box(
            modifier = Modifier.size(LocalPocketIonStyle.current.metrics.androidIconBoxSize),
            contentAlignment = Alignment.Center,
        ) {
            PocketIonBrandRingSpinner(size = UeSpec.Ring.ROW.dp, animated = animated)
        }
        return
    }
    val icon = if (item.section == AutomationSectionKind.ALWAYS_ON) SolidGlyphs.Bolt else SolidGlyphs.Clock
    PocketIonLeadingIconBox(icon = icon, slot = slot)
}

/** Paused is said by its section; the row only offers the way out of it. */
@Composable
private fun AutomationResumeButton(item: AutomationItem, onResume: () -> Unit) {
    val style = LocalPocketIonStyle.current
    PocketIonDrawnSizeLayout {
        PocketIonSecondaryButton(
            text = tr("Resume", "恢复"),
            onClick = onResume,
            size = PocketIonButtonSize.SMALL_40,
            containerColor = style.colors.tonalFillOnCard,
            horizontalPadding = style.spacing.s20,
            contentDescription = tr("Resume ${item.title}", "恢复 ${item.title}"),
            modifier = Modifier.testTag("toggle-automation-${item.id}"),
        )
    }
}

@Composable
private fun AutomationNeedsReviewDot() {
    val style = LocalPocketIonStyle.current
    val label = AutomationRunStatus.NEEDS_REVIEW.localizedTitle(LocalAppLanguage.current)
    StatusDot(
        color = style.colors.slotAmber,
        size = style.metrics.statusDotSize,
        glow = false,
        modifier = Modifier.semantics { contentDescription = label },
    )
}

@Composable
private fun AutomationRowMenu(
    item: AutomationItem,
    expanded: Boolean,
    onDismiss: () -> Unit,
    actions: AutomationRowActions,
) {
    @Composable
    fun entry(label: String, icon: ImageVector, tag: String, enabled: Boolean = true, isDestructive: Boolean = false, action: () -> Unit) {
        PocketIonMenuItem(
            label = label,
            icon = icon,
            enabled = enabled,
            isDestructive = isDestructive,
            onClick = {
                onDismiss()
                action()
            },
            modifier = Modifier.testTag(tag),
        )
    }
    PocketIonDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        offset = RowMenuOffset,
        width = 220.dp,
        modifier = Modifier.testTag("automation-overflow-menu"),
    ) {
        when (item.section) {
            AutomationSectionKind.SCHEDULED -> {
                entry(UeWords.runNow(LocalAppLanguage.current), LineGlyphs.Play, "menu-run-automation", !item.isRunningNow, action = actions.onRunNow)
                entry(tr("Pause", "暂停"), Icons.Rounded.Pause, "menu-pause-automation", action = actions.onPause)
            }
            AutomationSectionKind.ALWAYS_ON -> {
                entry(tr("Restart", "重启"), LineGlyphs.Refresh, "menu-restart-automation", action = actions.onRestart)
                entry(tr("Pause", "暂停"), Icons.Rounded.Pause, "menu-pause-automation", action = actions.onPause)
            }
            AutomationSectionKind.PAUSED ->
                entry(tr("Resume", "恢复"), LineGlyphs.Play, "menu-resume-automation", action = actions.onResume)
        }
        PocketIonMenuDivider()
        entry(UeWords.delete(LocalAppLanguage.current), LineGlyphs.Trash, "menu-delete-automation", isDestructive = true, action = actions.onDelete)
    }
}
