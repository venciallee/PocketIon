package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import dev.antigravity.shared.protocol.DesktopVersionSettingsStatus

private val CompatAmber = Color(0xFFF59E0B)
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
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    fun tr(en: String, zh: String): String = lang.t(en, zh)
    val host = hostName.ifBlank { "PC" }

    val headline = when (val action = assessment.action) {
        is DesktopCompatibilityAction.RecommendDesktopUpgrade -> {
            if (action.serverVersion != null) {
                tr("$host has Antigravity ${action.serverVersion}", "$host 当前为 Antigravity ${action.serverVersion}")
            } else {
                tr("$host is missing newer features", "$host 缺少部分新版能力")
            }
        }
        is DesktopCompatibilityAction.RequireDesktopUpgrade -> {
            if (assessment.activeProtocolError != null) {
                tr("Request failed · $host is on ${action.serverVersion}", "请求失败 · $host 当前版本 ${action.serverVersion}")
            } else {
                tr(
                    "$host has Antigravity ${action.serverVersion} (recommended ${action.minRequiredVersion}+)",
                    "$host 为 ${action.serverVersion}（建议升级至 ${action.minRequiredVersion}+）",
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
                tr("Couldn't confirm Antigravity version", "无法确认桌面端版本号")
            }
        is DesktopCompatibilityAction.Compatible -> ""
    }

    val subtitle = when (val action = assessment.action) {
        is DesktopCompatibilityAction.RecommendDesktopUpgrade -> {
            val names = action.missingCapabilities.take(2).joinToString(" · ")
            if (names.isBlank()) {
                tr("Update desktop for the newest capabilities. Chat keeps working.", "升级电脑端以解锁新功能，当前聊天与审批不受影响。")
            } else {
                tr("$names requires a newer Antigravity desktop version", "$names 需要更新版 Antigravity 桌面端")
            }
        }
        is DesktopCompatibilityAction.RequireDesktopUpgrade -> {
            assessment.activeProtocolError
                ?: tr(
                    "Chat still works, or update PC to ${action.minRequiredVersion}+ for full compatibility.",
                    "仍可继续使用，建议将电脑端升级至 ${action.minRequiredVersion}+。",
                )
        }
        is DesktopCompatibilityAction.RecommendMobileUpgrade -> action.triggerError
        is DesktopCompatibilityAction.VerifyBothSides -> action.errorSummary
        is DesktopCompatibilityAction.Compatible -> null
    }

    val isRetry = assessment.action is DesktopCompatibilityAction.VerifyBothSides
    PocketIonStatusBanner(
        title = headline,
        subtitle = subtitle,
        tone = desktopCompatTone(assessment),
        actionText = when (assessment.action) {
            is DesktopCompatibilityAction.RecommendDesktopUpgrade,
            is DesktopCompatibilityAction.RequireDesktopUpgrade,
            -> tr("How to update", "查看升级步骤")
            is DesktopCompatibilityAction.RecommendMobileUpgrade -> tr("Update PocketIon", "更新 PocketIon")
            is DesktopCompatibilityAction.VerifyBothSides -> UeWords.retry(lang)
            is DesktopCompatibilityAction.Compatible -> null
        },
        actionTestTag = "btn-compat-banner-action",
        onActionClick = if (isRetry) onRetry else onOpenGuide,
        // Its one button is Retry then, so the words lead to the sheet with the versions and the diagnostics.
        onOpen = if (isRetry) onOpenGuide else null,
        openTestTag = "banner-desktop-version-compat-open",
        onDismiss = onDismiss,
        dismissTestTag = "btn-compat-banner-dismiss",
        modifier = modifier.testTag("banner-desktop-version-compat"),
    )
}

/** Only a request that failed is an error; an older or newer computer still works. */
private fun desktopCompatTone(assessment: DesktopCompatibilityAssessment): PocketIonBannerTone =
    when (assessment.action) {
        is DesktopCompatibilityAction.RecommendDesktopUpgrade -> PocketIonBannerTone.WARNING
        is DesktopCompatibilityAction.RequireDesktopUpgrade ->
            if (assessment.activeProtocolError != null) PocketIonBannerTone.ERROR else PocketIonBannerTone.WARNING
        is DesktopCompatibilityAction.RecommendMobileUpgrade,
        is DesktopCompatibilityAction.VerifyBothSides,
        is DesktopCompatibilityAction.Compatible,
        -> PocketIonBannerTone.INFO
    }

/**
 * Compact "How to update" / "Versions" sheet built on [PocketIonModalSheet]
 * (standardized header with `48×48dp` Close button and `28dp` M3 surface). When nobody knows which side is too old it
 * offers Retry and the diagnostics, else one button.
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
    val resolvedHost = hostName.trim().ifEmpty { tr("Desktop", "桌面端") }
    val isUnknown = assessment.settingsStatus == DesktopVersionSettingsStatus.CHECK_VERSIONS

    val steps = listOf(
        tr("On $resolvedHost, open Antigravity.", "在 $resolvedHost 上打开 Antigravity。"),
        tr("Antigravity menu › Check for Updates…", "点击菜单栏 Antigravity › 检查更新…"),
        tr("Restart Antigravity when it asks. PocketIon reconnects by itself.", "按提示重启 Antigravity，PocketIon 会自动重连。"),
    )

    val sheetTitle = when (assessment.settingsStatus) {
        DesktopVersionSettingsStatus.UPDATE_PC ->
            tr("Update Antigravity", "更新电脑端")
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
                    label = tr("$resolvedHost now", "$resolvedHost 当前版本"),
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
                    label = tr("Minimum desktop version", "最低桌面端要求"),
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
                    text = tr(
                        "Antigravity on $resolvedHost meets the minimum requirement (${assessment.range.minSupportedDesktopVersion}+). No update needed.",
                        "$resolvedHost 上的 Antigravity 满足最低版本要求（${assessment.range.minSupportedDesktopVersion}+），无需更新。",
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
                            "You are on the latest PocketIon build. Try reconnecting, or copy diagnostics if this desktop version changed a protocol field.",
                            "当前已是最新 PocketIon 版本。请尝试重连，若新版桌面端调整了协议字段，可复制诊断信息反馈。",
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
                    text = tr("Turns on", "升级后解锁"),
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
            text = if (isUnknown) UeWords.retry(lang) else UeWords.done(lang),
            onClick = {
                onRetryCheck()
                onDismiss()
            },
            size = PocketIonButtonSize.REGULAR_48,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("btn-compat-sheet-done"),
        )
        if (isUnknown) {
            val clipboard = LocalClipboardManager.current
            val toast = LocalPocketIonToast.current
            PocketIonSecondaryButton(
                text = tr("Copy diagnostics", "复制诊断信息"),
                onClick = {
                    clipboard.setText(AnnotatedString(assessment.diagnostics(hostName = resolvedHost, appVersion = appVersion)))
                    toast.showCopied()
                    // The toast waits behind a sheet.
                    onDismiss()
                },
                size = PocketIonButtonSize.REGULAR_48,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn-compat-sheet-copy-diagnostics"),
            )
        }
    }
}

/** For a bug report, so it is English in every language. */
private fun DesktopCompatibilityAssessment.diagnostics(hostName: String, appVersion: String): String =
    "PocketIon Android $appVersion | Host $hostName (${serverVersion ?: "unknown"}) | Error: ${activeProtocolError ?: "none"}"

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
    val label = if (lang == AppLanguage.ZH_HANS) "需升级电脑端" else "Needs PC update"
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = CompatAmber.copy(alpha = 0.14f),
    ) {
        Text(
            text = label,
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
