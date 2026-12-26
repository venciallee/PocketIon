package dev.antigravity.android.ui.chat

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
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.icons.LineGlyphs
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
                                    text = tr("How to update", "查看升级步骤"),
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
