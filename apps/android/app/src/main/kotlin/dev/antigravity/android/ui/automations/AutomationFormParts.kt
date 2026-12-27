package dev.antigravity.android.ui.automations

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonChoiceMenuItem
import dev.antigravity.android.core.ui.components.PocketIonDrawnSizeLayout
import dev.antigravity.android.core.ui.components.PocketIonDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPageSection
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.components.controlOutline
import dev.antigravity.android.core.ui.components.fieldOutline
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AutomationClock
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.localizedTitle

/*
 * The parts New and Edit Automation share (UE `v2-and-automation-new` / `v2-and-automation-edit`): Instructions first,
 * then Schedule, then Options, with one note at the end.
 */

private const val INSTRUCTIONS_MIN_LINES = 3
private const val INSTRUCTIONS_MAX_LINES = 8
private val PickerButtonHeight = 40.dp

/** The form in its sheet, with the one button that finishes it beside the title. */
@Composable
internal fun AutomationFormSheet(
    title: String,
    submitLabel: String,
    submitTestTag: String,
    canSubmit: Boolean,
    isSubmitting: Boolean,
    isDirty: Boolean,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
    /** A question about the automation. */
    dialog: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    PocketIonModalSheet(
        kind = SheetKind.Form,
        header = SheetHeader.Title(title),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("automation-form-sheet"),
        action = SheetAction(
            text = submitLabel,
            enabled = canSubmit,
            isLoading = isSubmitting,
            workingLabel = tr("Saving…", "保存中…"),
            isMain = true,
            onClick = onSubmit,
        ),
        isDirty = isDirty,
        tags = SheetTags(action = submitTestTag),
        dialogs = dialog,
    ) {
        item(key = "form") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.sectionGap),
                content = content,
            )
        }
    }
}

/** The one field that is needed. The section title names it, so the field itself carries no label. */
@Composable
internal fun AutomationInstructionsSection(
    text: String,
    onTextChange: (String) -> Unit,
    testTag: String,
    readOnly: Boolean = false,
    focusRequester: FocusRequester = remember { FocusRequester() },
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    PocketIonPageSection(title = tr("Instructions", "执行指令")) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            readOnly = readOnly,
            minLines = INSTRUCTIONS_MIN_LINES,
            maxLines = INSTRUCTIONS_MAX_LINES,
            shape = RoundedCornerShape(style.radii.md12),
            textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
            placeholder = {
                Text(
                    text = tr("What should the agent do on each run?", "希望 Agent 在每次运行时做什么？"),
                    style = style.typography.bodyLarge,
                    color = colors.inkMuted,
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.slotIonBlue,
                unfocusedBorderColor = colors.fieldOutline,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                cursorColor = colors.slotIonBlue,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .testTag(testTag),
        )
    }
}

/** `Every day ⌄ at 9:00 AM ⌄ GMT+8`, and the days of the week when it runs once a week. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AutomationScheduleSection(
    schedule: AutomationSchedule,
    /** Said for a cron the form has no words for. */
    customLabel: String,
    zoneLabel: String,
    onScheduleChange: (AutomationSchedule) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    PocketIonPageSection(
        title = UeWords.schedule(LocalAppLanguage.current),
        modifier = Modifier.testTag("label-automation-trigger"),
    ) {
        PocketIonDrawnSizeLayout {
            // With large text the time and the zone go to the next line.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                verticalArrangement = Arrangement.spacedBy(spacing.s8),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                SchedulePicker(
                    label = schedule.cadence?.label() ?: customLabel,
                    testTag = "picker-automation-repeat",
                    options = AutomationCadence.entries,
                    optionLabel = { it.label() },
                    isSelected = { it == schedule.cadence },
                    onSelect = { onScheduleChange(schedule.copy(cadence = it)) },
                )
                if (schedule.cadence != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                    ) {
                        Text(
                            text = tr("at", "于"),
                            style = style.typography.bodyMedium,
                            color = style.colors.inkSecondary,
                        )
                        ScheduleTimePicker(schedule = schedule, onScheduleChange = onScheduleChange)
                    }
                }
                Text(
                    text = zoneLabel,
                    style = style.typography.bodyMedium,
                    color = style.colors.inkSecondary,
                    maxLines = 1,
                )
            }
            if (schedule.cadence == AutomationCadence.WEEKLY) {
                WeekdayRow(selected = schedule.weekday, onSelect = { onScheduleChange(schedule.copy(weekday = it)) })
            }
        }
    }
}

@Composable
private fun ScheduleTimePicker(schedule: AutomationSchedule, onScheduleChange: (AutomationSchedule) -> Unit) {
    val language = LocalAppLanguage.current
    if (schedule.cadence == AutomationCadence.HOURLY) {
        SchedulePicker(
            label = schedule.timeLabel(language),
            testTag = "picker-automation-time",
            options = automationMinuteChoices(schedule),
            optionLabel = { AutomationSchedule.minuteLabel(it) },
            isSelected = { it == schedule.minute },
            onSelect = { onScheduleChange(schedule.copy(minute = it)) },
        )
    } else {
        SchedulePicker(
            label = schedule.timeLabel(language),
            testTag = "picker-automation-time",
            options = automationTimeChoices(schedule),
            optionLabel = { (hour, minute) -> AutomationClock.PAGE.time(hour, minute, language) },
            isSelected = { it == schedule.hour to schedule.minute },
            onSelect = { (hour, minute) -> onScheduleChange(schedule.copy(hour = hour, minute = minute)) },
        )
    }
}

@Composable
private fun AutomationCadence.label(): String = when (this) {
    AutomationCadence.DAILY -> tr("Every day", "每天")
    AutomationCadence.WEEKDAYS -> tr("Weekdays", "工作日")
    AutomationCadence.WEEKLY -> tr("Every week", "每周")
    AutomationCadence.HOURLY -> tr("Every hour", "每小时")
}

/** An outlined button that opens a menu of values. */
@Composable
private fun <T> SchedulePicker(
    label: String,
    testTag: String,
    options: List<T>,
    optionLabel: @Composable (T) -> String,
    isSelected: (T) -> Boolean,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(style.radii.sm8),
            color = Color.Transparent,
            border = BorderStroke(style.metrics.dividerThickness, colors.controlOutline),
            modifier = Modifier.testTag(testTag),
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = PickerButtonHeight)
                    .padding(start = spacing.s16, end = spacing.s12),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s6),
            ) {
                Text(
                    text = label,
                    style = style.typography.labelLarge,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = LineGlyphs.ChevronDown,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.row),
                )
            }
        }
        PocketIonDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                PocketIonChoiceMenuItem(
                    label = optionLabel(option),
                    selected = isSelected(option),
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun WeekdayRow(selected: Int, onSelect: (Int) -> Unit) {
    val style = LocalPocketIonStyle.current
    val haptics = rememberAntigravityHaptics()
    val colors = style.colors
    val days = listOf(
        1 to tr("Mon", "周一"),
        2 to tr("Tue", "周二"),
        3 to tr("Wed", "周三"),
        4 to tr("Thu", "周四"),
        5 to tr("Fri", "周五"),
        6 to tr("Sat", "周六"),
        0 to tr("Sun", "周日"),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s4),
    ) {
        days.forEach { (day, label) ->
            val isActive = day == selected
            Surface(
                onClick = {
                    if (!isActive) haptics.changed()
                    onSelect(day)
                },
                shape = RoundedCornerShape(style.radii.sm8),
                color = if (isActive) colors.tonalButtonBackground else Color.Transparent,
                border = BorderStroke(
                    style.metrics.dividerThickness,
                    if (isActive) colors.tonalButtonBackground else colors.controlOutline,
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = PickerButtonHeight)
                    .semantics { this.selected = isActive }
                    .testTag("weekday-automation-$day"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        style = style.typography.labelLarge,
                        color = if (isActive) colors.inkReading else colors.inkSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** An always-on automation has no time to pick: it runs when something happens on its computer. */
@Composable
internal fun AutomationAlwaysOnSection() {
    PocketIonPageSection(
        title = UeWords.schedule(LocalAppLanguage.current),
        modifier = Modifier.testTag("label-automation-trigger"),
    ) {
        PocketIonListRow(
            title = UeWords.alwaysOn(LocalAppLanguage.current),
            titleWeight = FontWeight.Normal,
            subtitle = tr("Runs on matching events on your computer", "电脑上发生匹配事件时运行"),
            segmentPosition = PocketIonSegmentedPosition.SINGLE,
            leadingContent = { PocketIonLeadingIconBox(icon = SolidGlyphs.Bolt, slot = PocketIonAccentSlot.EMERALD) },
        )
    }
}

/** An option that opens a menu: its name on the left, the value and an arrow on the right. */
@Composable
internal fun AutomationOptionRow(
    icon: ImageVector,
    title: String,
    value: String,
    segmentPosition: PocketIonSegmentedPosition,
    testTag: String,
    /** Without it the row only says the value. */
    canChange: Boolean = true,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        PocketIonListRow(
            title = title,
            titleWeight = FontWeight.Normal,
            trailingValue = value,
            segmentPosition = segmentPosition,
            showChevron = canChange,
            leadingContent = { AutomationOptionIcon(icon) },
            onClick = { expanded = true }.takeIf { canChange },
            modifier = Modifier.testTag(testTag),
        )
        Box(modifier = Modifier.align(Alignment.BottomEnd)) {
            PocketIonDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                menu { expanded = false }
            }
        }
    }
}

@Composable
private fun AutomationOptionIcon(icon: ImageVector) {
    PocketIonLeadingIconBox(icon = icon, slot = PocketIonAccentSlot.NEUTRAL)
}

/** Name is optional: left empty, the first line of the instructions names the automation. */
@Composable
internal fun AutomationNameRow(name: String, onNameChange: (String) -> Unit, testTag: String, readOnly: Boolean = false) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val focusRequester = remember { FocusRequester() }
    val valueStyle = style.typography.bodyMedium.copy(color = colors.inkSecondary, textAlign = TextAlign.End)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.androidRowSingleLineHeight)
            .clip(pocketIonSegmentedShape(PocketIonSegmentedPosition.BOTTOM))
            // The same fill the list rows above it take on a sheet
            .background(colors.surfacePopover)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { focusRequester.requestFocus() },
            )
            .padding(horizontal = spacing.s16, vertical = spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.androidRowLeadToTextGap),
    ) {
        AutomationOptionIcon(Icons.Rounded.Edit)
        Text(text = tr("Name", "名称"), style = style.typography.bodyLarge, color = colors.inkReading, maxLines = 1)
        BasicTextField(
            value = name,
            onValueChange = onNameChange,
            readOnly = readOnly,
            singleLine = true,
            textStyle = valueStyle,
            cursorBrush = SolidColor(colors.slotIonBlue),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester)
                .testTag(testTag),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterEnd) {
                    if (name.isEmpty()) Text(text = tr("Optional", "选填"), style = valueStyle, maxLines = 1)
                    field()
                }
            },
        )
    }
}

/** The one note of the form. [computerName] is only asked for when it doesn't run in the cloud. */
@Composable
internal fun automationRunNote(isCloud: Boolean, computerName: String?): String {
    val lang = LocalAppLanguage.current
    val needsReview = AutomationRunStatus.NEEDS_REVIEW.localizedTitle(lang)
    val approvals = tr(
        "Anything that needs approval is denied and marked $needsReview.",
        "需要确认的操作会被拒绝，并标记为“$needsReview”。",
    )
    return if (isCloud) {
        tr("Runs in the cloud, each time in a new conversation. ", "在云端运行，每次都会开启新对话。") + approvals
    } else {
        ComputerWords.fill(
            tr(
                "Runs on {name} with your files and tools, each time in a new conversation. ",
                "在 {name} 上使用你的文件与工具运行，每次都会开启新对话。",
            ),
            computerName,
            lang,
        ) + approvals
    }
}

/** The note of an automation that this form can show and delete, but not save. */
@Composable
internal fun automationStartedByEventsNote(): String = tr(
    "Started by events, not by a schedule. Change it on the computer it runs on.",
    "由事件触发，不按时间运行。请在它所在的电脑上修改。",
)

/** What went wrong when an automation could not be saved, with Sign In when that is what it needs. */
@Composable
internal fun AutomationSaveErrorBanner(message: String, onSignIn: (() -> Unit)?) {
    PocketIonStatusBanner(
        title = message,
        tone = PocketIonBannerTone.ERROR,
        actionText = tr("Sign in", "重新登录"),
        actionTestTag = "btn-automation-save-error-sign-in",
        onActionClick = onSignIn,
        modifier = Modifier.testTag("banner-automation-save-error"),
    )
}
