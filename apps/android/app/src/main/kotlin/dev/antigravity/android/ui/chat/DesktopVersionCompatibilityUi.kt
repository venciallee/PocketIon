package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import dev.antigravity.shared.protocol.DesktopVersionSettingsStatus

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
    fun named(sentence: String): String = ComputerWords.fill(sentence, hostName, lang)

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
            val names = action.missingCapabilities.take(2).joinToString(" · ") { it.title(lang) }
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

    val isRetry = assessment.action is DesktopCompatibilityAction.VerifyBothSides
    PocketIonStatusBanner(
        title = headline,
        subtitle = subtitle,
        tone = desktopCompatTone(assessment),
        actionText = when (assessment.action) {
            is DesktopCompatibilityAction.RecommendDesktopUpgrade,
            is DesktopCompatibilityAction.RequireDesktopUpgrade,
            -> tr("How to update", "查看更新步骤")
            is DesktopCompatibilityAction.RecommendMobileUpgrade -> UeWords.updatePocketIon(lang)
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

@Composable
fun NeedsPcUpdateBadge(
    lang: AppLanguage,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(style.radii.codeBlock),
        color = colors.slotAmber.copy(alpha = 0.14f),
    ) {
        Text(
            text = UeWords.needsUpdate(lang),
            style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.slotAmberText,
            modifier = Modifier.padding(horizontal = style.spacing.s8, vertical = style.spacing.s4),
        )
    }
}

internal fun versionStatusColor(status: DesktopVersionSettingsStatus, fallbackInk: Color, fallbackSec: Color): Color {
    val colors = AntigravityDesignTokens.extendedColors()
    return when (status) {
        DesktopVersionSettingsStatus.COMPATIBLE -> colors.slotEmerald
        DesktopVersionSettingsStatus.UPDATE_PC -> colors.slotAmber
        DesktopVersionSettingsStatus.UPDATE_APP -> fallbackInk
        DesktopVersionSettingsStatus.CHECK_VERSIONS -> fallbackSec
    }
}
