package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import dev.antigravity.shared.protocol.DesktopVersionSettingsStatus

private val CompatAmber = Color(0xFFF59E0B)
private val CompatCoral = Color(0xFFEF5350)
private val CompatEmerald = Color(0xFF10B981)

/**
 * Strictly non-blocking top banner for bidirectional PC <-> Mobile version compatibility.
 * Never locks out chat, approvals, or the composer.
 */
@Composable
fun DesktopCompatBanner(
    assessment: DesktopCompatibilityAssessment,
    hostName: String,
    lang: AppLanguage,
    onOpenGuide: () -> Unit,
    onRetry: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    val isZh = lang == AppLanguage.ZH_HANS
    fun tr(en: String, zh: String): String = if (isZh) zh else en
    fun named(sentence: String): String = ComputerWords.fill(sentence, hostName, lang)

    val dotColor = when (val action = assessment.action) {
        is DesktopCompatibilityAction.RecommendDesktopUpgrade -> CompatAmber
        is DesktopCompatibilityAction.RequireDesktopUpgrade ->
            if (assessment.activeProtocolError != null) CompatCoral else CompatAmber
        is DesktopCompatibilityAction.RecommendMobileUpgrade -> colors.slotIonBlue
        is DesktopCompatibilityAction.VerifyBothSides,
        is DesktopCompatibilityAction.Compatible,
        -> colors.inkSecondary
    }

    val headline = when (val action = assessment.action) {
        is DesktopCompatibilityAction.RecommendDesktopUpgrade -> {
            if (action.serverVersion != null) {
                named(tr("{name} has Antigravity ${action.serverVersion}", "{name} 当前为 Antigravity ${action.serverVersion}"))
            } else {
                named(tr("{name} is missing newer features", "{name} 缺少部分新版能力"))
            }
        }
        is DesktopCompatibilityAction.RequireDesktopUpgrade -> {
            if (assessment.activeProtocolError != null) {
                named(tr("Request failed · {name} is on ${action.serverVersion}", "请求失败 · {name} 当前版本 ${action.serverVersion}"))
            } else {
                named(
                    tr(
                        "{name} has Antigravity ${action.serverVersion} (recommended ${action.minRequiredVersion} or later)",
                        "{name} 为 ${action.serverVersion}（建议更新到 ${action.minRequiredVersion} 或更高版本）",
                    ),
                )
            }
        }
        is DesktopCompatibilityAction.RecommendMobileUpgrade ->
            if (action.serverVersion != null) {
                tr("Request failed on Antigravity ${action.serverVersion}", "在 Antigravity ${action.serverVersion} 上请求失败")
            } else {
                tr("PocketIon update available", "PocketIon 有新版本可用")
            }
        is DesktopCompatibilityAction.VerifyBothSides ->
            if (action.serverVersion != null) {
                tr("Protocol error on Antigravity ${action.serverVersion}", "与 Antigravity ${action.serverVersion} 通信异常")
            } else {
                tr("Couldn’t confirm the Antigravity version", "无法确认 Antigravity 版本")
            }
        is DesktopCompatibilityAction.Compatible -> ""
    }

    val subtitle = when (val action = assessment.action) {
        is DesktopCompatibilityAction.RecommendDesktopUpgrade -> {
            val names = action.missingCapabilities.take(2).joinToString(" · ")
            if (names.isBlank()) {
                tr(
                    "Update it for the newest features. Conversations keep working.",
                    "更新后可使用新功能，当前对话和审批不受影响。",
                )
            } else {
                tr("$names needs a newer Antigravity", "$names 需要更新版本的 Antigravity")
            }
        }
        is DesktopCompatibilityAction.RequireDesktopUpgrade -> {
            assessment.activeProtocolError
                ?: tr(
                    "Conversations still work. Update to ${action.minRequiredVersion} or later for everything.",
                    "对话仍可继续。更新到 ${action.minRequiredVersion} 或更高版本即可使用全部功能。",
                )
        }
        is DesktopCompatibilityAction.RecommendMobileUpgrade -> action.triggerError
        is DesktopCompatibilityAction.VerifyBothSides -> action.errorSummary
        is DesktopCompatibilityAction.Compatible -> null
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("banner-desktop-version-compat"),
        shape = RoundedCornerShape(LocalPocketIonStyle.current.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 5.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headline,
                    color = colors.inkReading,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = subtitle,
                        color = colors.inkSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when (assessment.action) {
                        is DesktopCompatibilityAction.RecommendDesktopUpgrade,
                        is DesktopCompatibilityAction.RequireDesktopUpgrade,
                        -> {
                            Row(
                                modifier = Modifier.clickable(onClick = onOpenGuide),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = tr("How to update", "查看更新步骤"),
                                    color = colors.inkReading,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Icon(
                                    imageVector = LineGlyphs.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.inkReading,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                        is DesktopCompatibilityAction.RecommendMobileUpgrade -> {
                            Text(
                                text = tr("Update PocketIon ›", "更新 PocketIon ›"),
                                color = colors.slotIonBlue,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable(onClick = onOpenGuide),
                            )
                        }
                        is DesktopCompatibilityAction.VerifyBothSides -> {
                            Text(
                                text = UeWords.retry(lang),
                                color = colors.inkReading,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable(onClick = onRetry),
                            )
                            Text(
                                text = tr("Copy diagnostics", "复制诊断信息"),
                                color = colors.inkSecondary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable(onClick = onCopyDiagnostics),
                            )
                        }
                        is DesktopCompatibilityAction.Compatible -> Unit
                    }
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = tr("Close version notice", "关闭版本提示"),
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * Compact "How to update" / "Versions" sheet built on [PocketIonModalSheet]
 * (standardized header with `48×48dp` Close button, `28dp` M3 surface, and single primary CTA).
 */
@Composable
fun DesktopCompatUpdateGuideSheet(
    assessment: DesktopCompatibilityAssessment,
    hostName: String,
    appVersion: String,
    lang: AppLanguage,
    onRetryCheck: () -> Unit,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isZh = lang == AppLanguage.ZH_HANS
    fun tr(en: String, zh: String): String = if (isZh) zh else en
    val resolvedHost = ComputerWords.label(hostName, lang)

    val steps = listOf(
        ComputerWords.fill(tr("On {name}, open Antigravity.", "在 {name} 上打开 Antigravity。"), hostName, lang),
        tr("Antigravity menu › Check for Updates…", "点击菜单栏 Antigravity › 检查更新…"),
        tr("Restart Antigravity when it asks. PocketIon reconnects by itself.", "按提示重启 Antigravity，PocketIon 会自动重连。"),
    )

    val sheetTitle = when (assessment.settingsStatus) {
        DesktopVersionSettingsStatus.UPDATE_PC ->
            tr("Update Antigravity", "更新 Antigravity")
        DesktopVersionSettingsStatus.UPDATE_APP ->
            tr("Update PocketIon", "更新 PocketIon")
        DesktopVersionSettingsStatus.CHECK_VERSIONS ->
            tr("Version compatibility", "版本兼容")
        DesktopVersionSettingsStatus.COMPATIBLE ->
            tr("Versions are compatible", "版本兼容正常")
    }

    val sheetSubtitle = when (assessment.settingsStatus) {
        DesktopVersionSettingsStatus.UPDATE_PC -> resolvedHost
        DesktopVersionSettingsStatus.UPDATE_APP,
        DesktopVersionSettingsStatus.CHECK_VERSIONS,
        DesktopVersionSettingsStatus.COMPATIBLE,
        -> null
    }

    val serverVersionColor = when (assessment.settingsStatus) {
        DesktopVersionSettingsStatus.UPDATE_PC -> colors.slotAmberText
        DesktopVersionSettingsStatus.COMPATIBLE -> colors.slotEmeraldText
        DesktopVersionSettingsStatus.UPDATE_APP,
        DesktopVersionSettingsStatus.CHECK_VERSIONS,
        -> colors.inkReading
    }

    PocketIonModalSheet(
        title = sheetTitle,
        subtitle = sheetSubtitle,
        onDismiss = onDismiss,
        closeTestTag = "btn-compat-sheet-close",
        sheetModifier = Modifier.testTag("sheet-desktop-version-compat"),
    ) {
        Surface(
            shape = RoundedCornerShape(style.radii.card),
            color = colors.surfaceElevated,
            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                VersionSummaryLine(
                    label = ComputerWords.fill(tr("{name} now", "{name} 当前版本"), hostName, lang),
                    value = assessment.serverVersion ?: tr("Unknown", "未知"),
                    valueColor = serverVersionColor,
                )
                HorizontalDivider(color = colors.cardBorder)
                VersionSummaryLine(
                    label = tr("PocketIon app", "PocketIon 手机端"),
                    value = appVersion,
                    valueColor = colors.inkReading,
                )
                HorizontalDivider(color = colors.cardBorder)
                VersionSummaryLine(
                    label = tr("Minimum Antigravity version", "Antigravity 最低版本"),
                    value = "${assessment.range.minSupportedDesktopVersion}+",
                    valueColor = colors.inkReading,
                )
            }
        }

        assessment.activeProtocolError?.takeIf { it.isNotBlank() }?.let { err ->
            Surface(
                shape = RoundedCornerShape(style.radii.md12),
                color = colors.slotCoral.copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = err,
                    color = colors.slotCoralText,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(spacing.s12),
                )
            }
        }

        when (assessment.settingsStatus) {
            DesktopVersionSettingsStatus.COMPATIBLE -> {
                Text(
                    text = ComputerWords.fill(
                        tr(
                            "Antigravity on {name} meets the minimum version (${assessment.range.minSupportedDesktopVersion} or later). No update needed.",
                            "{name} 上的 Antigravity 满足最低版本要求（${assessment.range.minSupportedDesktopVersion} 或更高版本），无需更新。",
                        ),
                        hostName,
                        lang,
                    ),
                    style = style.typography.bodyMedium,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = spacing.s4),
                )
            }
            DesktopVersionSettingsStatus.UPDATE_APP -> {
                val latestApp = (assessment.action as? DesktopCompatibilityAction.RecommendMobileUpgrade)?.latestAppVersion
                Text(
                    text = if (!latestApp.isNullOrBlank()) {
                        tr(
                            "PocketIon $latestApp is available. Update from Google Play or GitHub Releases to fix protocol compatibility.",
                            "PocketIon $latestApp 已发布。请通过 Google Play 或 GitHub Releases 更新，以修复协议兼容问题。",
                        )
                    } else {
                        tr(
                            "Update PocketIon from Google Play or GitHub Releases to fix protocol compatibility.",
                            "请通过 Google Play 或 GitHub Releases 更新 PocketIon，以修复协议兼容问题。",
                        )
                    },
                    style = style.typography.bodyMedium,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = spacing.s4),
                )
            }
            DesktopVersionSettingsStatus.CHECK_VERSIONS,
            DesktopVersionSettingsStatus.UPDATE_PC,
            -> {
                if (assessment.settingsStatus == DesktopVersionSettingsStatus.CHECK_VERSIONS &&
                    !assessment.activeProtocolError.isNullOrBlank()
                ) {
                    Text(
                        text = tr(
                            "You are on the latest PocketIon build. Try reconnecting, or copy diagnostics if this Antigravity version changed a protocol field.",
                            "当前已是最新 PocketIon 版本。请尝试重连，若新版 Antigravity 调整了协议字段，可复制诊断信息反馈。",
                        ),
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(horizontal = spacing.s4),
                    )
                } else {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(spacing.s10),
                        modifier = Modifier.padding(horizontal = spacing.s4),
                    ) {
                        steps.forEachIndexed { idx, step ->
                            Row(verticalAlignment = Alignment.Top) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(colors.surfaceElevated),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        color = colors.inkSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Spacer(modifier = Modifier.width(spacing.s10))
                                Text(
                                    text = step,
                                    style = style.typography.bodyMedium,
                                    color = colors.inkReading,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

        val missingCapabilities = (assessment.action as? DesktopCompatibilityAction.RecommendDesktopUpgrade)
            ?.missingCapabilities
            .orEmpty()
        if (missingCapabilities.isNotEmpty()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(spacing.s6),
                modifier = Modifier.padding(horizontal = spacing.s4),
            ) {
                Text(
                    text = tr("Turns on", "更新后可用"),
                    style = style.typography.secondary,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.inkSecondary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    missingCapabilities.forEach { capability ->
                        Surface(
                            shape = RoundedCornerShape(100.dp),
                            color = colors.surfaceElevated,
                            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                        ) {
                            Text(
                                text = capability,
                                color = colors.inkReading,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = spacing.s10, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }

        PocketIonPrimaryButton(
            text = UeWords.done(lang),
            onClick = {
                onRetryCheck()
                onDismiss()
            },
            size = PocketIonButtonSize.REGULAR_48,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("btn-compat-sheet-done"),
        )
    }
}

@Composable
private fun VersionSummaryLine(
    label: String,
    value: String,
    valueColor: Color,
) {
    val colors = LocalPocketIonStyle.current.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = colors.inkSecondary, fontSize = 13.5.sp)
        Text(text = value, color = valueColor, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun NeedsPcUpdateBadge(
    lang: AppLanguage,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = CompatAmber.copy(alpha = 0.14f),
    ) {
        Text(
            text = UeWords.needsUpdate(lang),
            color = CompatAmber,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

internal fun versionStatusColor(status: DesktopVersionSettingsStatus, fallbackInk: Color, fallbackSec: Color): Color =
    when (status) {
        DesktopVersionSettingsStatus.COMPATIBLE -> CompatEmerald
        DesktopVersionSettingsStatus.UPDATE_PC -> CompatAmber
        DesktopVersionSettingsStatus.UPDATE_APP -> fallbackInk
        DesktopVersionSettingsStatus.CHECK_VERSIONS -> fallbackSec
    }
