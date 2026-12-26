package dev.antigravity.android.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonDoneCheckMorph
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.isLargeText
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.ModelUsageQuota
import dev.antigravity.shared.model.ThinkingEffortLevel

/** On or off for the whole box; with several kinds of it, those stand below while it is on. */
@Composable
internal fun OrchestratorRow(
    presets: List<CascadeModelConfig>,
    selectedModelId: String,
    isOn: Boolean,
    onToggle: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val reducedMotion = style.reducedMotion
    Column(modifier = Modifier.fillMaxWidth()) {
        PocketIonListRow(
            title = tr("Orchestrator", "编排器"),
            titleWeight = FontWeight.Medium,
            subtitle = tr("Splits work across agents", "自动在多个 Agent 间分工"),
            subtitleMaxLines = 1,
            leadingContent = { PocketIonLeadingIconBox(icon = SolidGlyphs.Sparkle, slot = PocketIonAccentSlot.ION_BLUE) },
            trailingContent = { PocketIonSwitch(checked = isOn, onCheckedChange = null) },
            modifier = Modifier
                .testTag("model-row-orchestrator")
                .toggleable(value = isOn, role = Role.Switch, onValueChange = onToggle),
        )
        AnimatedVisibility(
            visible = isOn && presets.size > 1,
            enter = fadeIn(AntigravityMotion.Springs.fastEffects(reducedMotion)) +
                expandVertically(AntigravityMotion.ModelSwitch.effortGrowSizeSpec(reducedMotion)),
            exit = fadeOut(AntigravityMotion.Springs.fastEffects(reducedMotion)) +
                shrinkVertically(AntigravityMotion.ModelSwitch.effortGrowSizeSpec(reducedMotion)),
        ) {
            PocketIonSegmentedControl(
                options = presets,
                selectedOption = presets.firstOrNull { it.containsModelId(selectedModelId) },
                labelFor = { preset -> preset.shortOrchestratorRoleLabel },
                onSelect = { preset -> onSelectPreset(preset.modelId) },
                optionTestTag = { preset -> "orchestrator-chip-${preset.shortOrchestratorRoleLabel.lowercase()}" },
                modifier = Modifier.padding(start = spacing.s16, end = spacing.s16, bottom = spacing.s12),
                stacksLargeText = true,
            )
        }
    }
}

/** The chosen model, with how hard it thinks. */
@Composable
internal fun ChosenModelCard(
    model: CascadeModelConfig,
    selectedEffort: ThinkingEffortLevel,
    onSelectEffort: (ThinkingEffortLevel) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model-row-${model.modelId}")
            .padding(horizontal = spacing.s16, vertical = spacing.s14),
        verticalArrangement = Arrangement.spacedBy(spacing.s8),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { selected = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            ModelTexts(model, isChosen = true, modifier = Modifier.weight(1f))
            PocketIonDoneCheckMorph(completed = true, size = style.iconSizes.mark, tint = style.colors.inkReading)
        }
        if (model.supportsEffortAdjustment) {
            PocketIonSegmentedControl(
                options = model.supportedEfforts,
                selectedOption = selectedEffort,
                labelFor = { level -> effortDisplayLabel(level, lang) },
                onSelect = onSelectEffort,
                optionTestTag = { level -> "effort-chip-${level.name.lowercase()}" },
                stacksLargeText = true,
            )
        }
    }
}

@Composable
internal fun ModelRow(model: CascadeModelConfig, onClick: () -> Unit) {
    val spacing = LocalPocketIonStyle.current.spacing
    val touches = remember { MutableInteractionSource() }
    val height = if (model.subtitle.isBlank()) spacing.androidRowSingleLineHeight else spacing.androidRowTwoLineHeight
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = height)
            .antigravityTactilePress(interactionSource = touches, pressedScale = AntigravityMotion.ModelSwitch.PRESS_SCALE)
            .clickable(interactionSource = touches, indication = null, role = Role.Button, onClick = onClick)
            .testTag("model-row-${model.modelId}")
            .padding(horizontal = spacing.s16, vertical = spacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) { ModelTexts(model, isChosen = false, modifier = Modifier.weight(1f)) }
}

/** Name and badge, and under them what the computer says about it. */
@Composable
private fun ModelTexts(model: CascadeModelConfig, isChosen: Boolean, modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    val lines = if (isLargeText()) Int.MAX_VALUE else 1
    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
        ) {
            Text(
                text = model.canonicalDisplayName,
                style = style.typography.titleMedium.copy(
                    fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Medium,
                ).wholeLines(),
                color = style.colors.inkReading,
                maxLines = lines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            ModelBadge(model)
        }
        if (model.subtitle.isNotBlank()) {
            Text(
                text = model.subtitle.trim(),
                style = style.typography.bodyMedium.wholeLines(),
                color = style.colors.inkSecondary,
                maxLines = lines,
                overflow = TextOverflow.Ellipsis,
            )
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
internal fun MoreModelsRow(isExpanded: Boolean, onClick: () -> Unit) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = style.spacing.androidRowSingleLineHeight)
            .padding(horizontal = style.spacing.s16)
            .testTag("btn-more-models"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (isExpanded) tr("Fewer models", "收起更多模型") else tr("More models", "更多模型"),
            style = style.typography.titleMedium,
            color = style.colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (isExpanded) LineGlyphs.ChevronUp else LineGlyphs.ChevronDown,
            contentDescription = null,
            tint = style.colors.inkSecondary,
            modifier = Modifier.size(style.iconSizes.toolbar),
        )
    }
}

/** Can't be picked with this account. A tap says why, on a page of its own. */
@Composable
internal fun LockedModelRow(model: CascadeModelConfig, onExplain: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    PocketIonListRow(
        title = model.canonicalDisplayName,
        titleWeight = FontWeight.Medium,
        onClick = onExplain,
        leadingContent = {
            PocketIonLeadingIconBox(icon = Icons.Rounded.Lock, slot = PocketIonAccentSlot.NEUTRAL, iconTint = colors.inkMuted)
        },
        trailingContent = {
            Surface(
                shape = CircleShape,
                color = Color.Transparent,
                border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
            ) {
                Text(
                    text = model.resolvedDisabledBadge(LocalAppLanguage.current),
                    style = style.typography.labelSmall,
                    color = colors.inkMuted,
                    modifier = Modifier.padding(horizontal = style.spacing.s8, vertical = style.spacing.s2),
                )
            }
            IconButton(
                onClick = onExplain,
                modifier = Modifier
                    .size(style.metrics.minTouchTarget)
                    .testTag("btn-disabled-model-info-${model.modelId}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = tr("Why unavailable", "查看不可用说明"),
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.row),
                )
            }
        },
        modifier = Modifier.testTag("model-row-disabled-${model.modelId}"),
    )
}

/** What is left this week and when it starts again. Both open Usage. */
@Composable
internal fun QuotaTiles(quota: ModelUsageQuota, onOpen: () -> Unit) {
    val lang = LocalAppLanguage.current
    val gap = LocalPocketIonStyle.current.spacing.s10
    val resetsIn = remember(quota, lang) { extractCompactResetDuration(quota.resolvedGeminiFiveHourResetText(lang)) }
    val weekly: @Composable (Modifier) -> Unit = { modifier ->
        QuotaMetricTile(
            icon = SolidGlyphs.Clock,
            value = "${quota.geminiWeeklyPercent.coerceIn(0, 100)}%",
            label = tr("Weekly quota", "每周额度"),
            onClick = onOpen,
            modifier = modifier.testTag("btn-view-usage"),
        )
    }
    val fiveHours: @Composable (Modifier) -> Unit = { modifier ->
        QuotaMetricTile(
            icon = SolidGlyphs.Bolt,
            value = resetsIn ?: "${quota.geminiFiveHourPercent.coerceIn(0, 100)}%",
            label = if (resetsIn != null) tr("Resets in", "距离重置") else tr("5h limit", "5 小时额度"),
            onClick = onOpen,
            modifier = modifier,
        )
    }
    if (isLargeText()) {
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            weekly(Modifier.fillMaxWidth())
            fiveHours(Modifier.fillMaxWidth())
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            weekly(Modifier.weight(1f))
            fiveHours(Modifier.weight(1f))
        }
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
