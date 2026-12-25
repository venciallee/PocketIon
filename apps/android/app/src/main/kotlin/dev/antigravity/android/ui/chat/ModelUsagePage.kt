package dev.antigravity.android.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonDividerInset
import dev.antigravity.android.core.ui.components.PocketIonGroupedCard
import dev.antigravity.android.core.ui.components.PocketIonInsetDivider
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.components.isLargeText
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.SettingsState
import dev.antigravity.shared.model.AppLanguage

/** What is left of the account's quota, one page behind the list of models. */
@Composable
internal fun ModelUsagePage(
    settings: SettingsState,
    note: ModelListNote?,
    /** `null` without a computer to ask. */
    onRefresh: (() -> Unit)?,
    onBack: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val quota = settings.quota
    PocketIonSheetPage(
        title = tr("Usage", "用量"),
        onBack = onBack,
        modifier = Modifier.testTag("model-usage-page"),
        tags = SheetTags(back = "btn-usage-back"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = spacing.s16, end = spacing.s16, bottom = spacing.s24),
            verticalArrangement = Arrangement.spacedBy(spacing.s20),
        ) {
            if (note != null) ModelListNoteRow(note)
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
            PlanRow(
                plan = settings.accountPlanDisplayName?.takeIf { it.isNotBlank() } ?: quota.planTierLabel,
                isRefreshing = settings.isRefreshingModels,
                onRefresh = onRefresh,
            )
        }
    }
}

@Composable
private fun PlanRow(plan: String, isRefreshing: Boolean, onRefresh: (() -> Unit)?) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = style.spacing.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = tr("Plan: $plan", "套餐：$plan"),
            style = style.typography.secondary,
            color = style.colors.inkMuted,
            modifier = Modifier.weight(1f),
        )
        if (onRefresh != null) {
            PocketIonTextActionButton(
                text = tr("Refresh", "刷新"),
                onClick = onRefresh,
                enabled = !isRefreshing,
                tint = style.colors.slotIonBlueText,
                leadingIcon = Icons.Rounded.Refresh,
                modifier = Modifier.testTag("btn-usage-refresh"),
            )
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
    val lines = if (isLargeText()) Int.MAX_VALUE else 1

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
                maxLines = lines,
                overflow = TextOverflow.Ellipsis,
            )
            if (!resetText.isNullOrBlank()) {
                Text(
                    text = resetText,
                    style = style.typography.secondary,
                    color = colors.inkMuted,
                    maxLines = lines,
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
