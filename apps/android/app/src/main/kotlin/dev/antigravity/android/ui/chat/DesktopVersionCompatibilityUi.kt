package dev.antigravity.android.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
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
    val host = hostName.ifBlank { "PC" }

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
            tr("Request failed on Antigravity ${action.serverVersion}", "在 Antigravity ${action.serverVersion} 上请求失败")
        is DesktopCompatibilityAction.VerifyBothSides ->
            tr("Couldn't confirm Antigravity version", "无法确认桌面端版本号")
        is DesktopCompatibilityAction.Compatible -> ""
    }

    val subtitle = when (val action = assessment.action) {
        is DesktopCompatibilityAction.RecommendDesktopUpgrade -> {
            val names = action.missingCapabilities.take(2).joinToString(" · ")
            if (names.isBlank()) {
                tr("Update desktop for the newest capabilities. Chat keeps working.", "升级电脑端以解锁新功能，当前聊天与审批不受影响。")
            } else {
                tr("$names needs ${assessment.range.maxVerifiedDesktopVersion} or later", "$names 需要桌面端 ${assessment.range.maxVerifiedDesktopVersion} 或更高版本")
            }
        }
        is DesktopCompatibilityAction.RequireDesktopUpgrade -> {
            assessment.activeProtocolError
                ?: tr(
                    "Chat still works, or update PC to ${action.minRequiredVersion}+ for full compatibility.",
                    "仍可继续使用，建议将电脑端升级至 ${action.minRequiredVersion}+。",
                )
        }
        is DesktopCompatibilityAction.RecommendMobileUpgrade ->
            action.triggerError ?: tr("Update PocketIon to match your newer desktop version.", "请更新手机端 PocketIon 以匹配新版桌面端。")
        is DesktopCompatibilityAction.VerifyBothSides -> action.errorSummary
        is DesktopCompatibilityAction.Compatible -> null
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("banner-desktop-version-compat"),
        shape = RoundedCornerShape(16.dp),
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
                                    text = tr("How to update", "查看升级步骤"),
                                    color = colors.inkReading,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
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
                                text = tr("Retry", "重试"),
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
                    contentDescription = tr("Dismiss version notice", "关闭版本提示"),
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * Compact "How to update" / "Versions" sheet matching UE `v2-ds-compat` (`A · How to update`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesktopCompatUpdateGuideSheet(
    assessment: DesktopCompatibilityAssessment,
    hostName: String,
    appVersion: String,
    lang: AppLanguage,
    onRetryCheck: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val context = LocalContext.current
    val isZh = lang == AppLanguage.ZH_HANS
    fun tr(en: String, zh: String): String = if (isZh) zh else en
    val resolvedHost = hostName.trim().ifEmpty { "MacBook Pro" }
    var copiedSteps by remember { mutableStateOf(false) }

    val steps = listOf(
        tr("On $resolvedHost, open Antigravity.", "在 $resolvedHost 上打开 Antigravity。"),
        tr("Antigravity menu › Check for Updates…", "点击菜单栏 Antigravity › 检查更新…"),
        tr("Restart Antigravity when it asks. PocketIon reconnects by itself.", "按提示重启 Antigravity，PocketIon 会自动重连。"),
    )

    val sheetTitle = when (assessment.settingsStatus) {
        DesktopVersionSettingsStatus.UPDATE_PC ->
            tr("Update Antigravity on $resolvedHost", "在 $resolvedHost 上更新 Antigravity")
        DesktopVersionSettingsStatus.UPDATE_APP ->
            tr("Update PocketIon", "更新 PocketIon")
        DesktopVersionSettingsStatus.CHECK_VERSIONS ->
            tr("Version compatibility", "版本兼容性")
        DesktopVersionSettingsStatus.COMPATIBLE ->
            tr("Versions are compatible", "版本兼容正常")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.canvasObsidian,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = sheetTitle,
                    color = colors.inkReading,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        tint = colors.inkSecondary,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    VersionSummaryLine(
                        label = tr("$resolvedHost now", "$resolvedHost 当前版本"),
                        value = assessment.serverVersion ?: tr("Unknown", "未知"),
                        valueColor = if (assessment.settingsStatus == DesktopVersionSettingsStatus.UPDATE_PC) CompatAmber else colors.inkReading,
                    )
                    HorizontalDivider(color = colors.cardBorder)
                    VersionSummaryLine(
                        label = tr("PocketIon app", "PocketIon 手机端"),
                        value = appVersion,
                        valueColor = colors.inkReading,
                    )
                    HorizontalDivider(color = colors.cardBorder)
                    VersionSummaryLine(
                        label = tr("Verified desktop window", "已验证桌面端范围"),
                        value = "${assessment.range.minSupportedDesktopVersion} – ${assessment.range.maxVerifiedDesktopVersion}",
                        valueColor = colors.inkReading,
                    )
                }
            }

            assessment.activeProtocolError?.takeIf { it.isNotBlank() }?.let { err ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CompatCoral.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        color = CompatCoral,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = step,
                            color = colors.inkReading,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val text = steps.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")
                        cm?.setPrimaryClip(ClipData.newPlainText("Antigravity update steps", text))
                        copiedSteps = true
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(22.dp),
                ) {
                    Icon(
                        imageVector = if (copiedSteps) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (copiedSteps) tr("Copied", "已复制") else tr("Copy steps", "复制步骤"))
                }
                Button(
                    onClick = {
                        onRetryCheck()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(22.dp),
                ) {
                    Text(tr("Done", "完成"))
                }
            }
        }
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
