package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import dev.antigravity.shared.protocol.DesktopVersionSettingsStatus

/**
 * "How to update" and "Versions": which versions talk to each other, and what to do when they don't. Check again asks the
 * computer once more and closes; closing alone asks nothing. When nobody knows which side is too old, the diagnostics for a
 * bug report can be copied.
 */
@Composable
fun DesktopCompatUpdateGuideSheet(
    assessment: DesktopCompatibilityAssessment,
    hostName: String,
    appVersion: String,
    lang: AppLanguage,
    onRetryCheck: () -> Unit,
    onDismiss: () -> Unit,
    isUnpaired: Boolean = false,
    onScanNewQr: (() -> Unit)? = null,
) {
    val versionColor = if (isUnpaired) null else serverVersionColor(assessment.settingsStatus)
    val clipboard = LocalClipboardManager.current
    val toast = LocalPocketIonToast.current
    PocketIonModalSheet(
        kind = SheetKind.Short,
        header = SheetHeader.Title(
            title = if (isUnpaired) UeWords.versions(lang) else guideTitle(assessment.settingsStatus, lang),
            subtitle = ComputerWords.label(hostName, lang)
                .takeIf { !isUnpaired && assessment.settingsStatus == DesktopVersionSettingsStatus.UPDATE_PC },
        ),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("sheet-desktop-version-compat"),
        action = when {
            isUnpaired && onScanNewQr != null -> SheetAction(
                text = UeWords.scanQrCode(lang),
                onClick = {
                    onDismiss()
                    onScanNewQr()
                },
            )
            isUnpaired -> null
            else -> SheetAction(
                text = lang.t("Check again", "重新检查"),
                onClick = {
                    onRetryCheck()
                    onDismiss()
                },
            )
        },
    ) {
        versions(assessment, hostName, appVersion, versionColor, lang, isUnpaired)
        advice(assessment, hostName, lang, isUnpaired)
        if (!isUnpaired && assessment.settingsStatus == DesktopVersionSettingsStatus.CHECK_VERSIONS) {
            section(key = "diagnostics") {
                item(key = "copy") {
                    PocketIonListRow(
                        title = lang.t("Copy diagnostics", "复制诊断信息"),
                        modifier = Modifier.testTag("btn-compat-sheet-copy-diagnostics"),
                        onClick = {
                            clipboard.setText(AnnotatedString(assessment.diagnostics(hostName, appVersion)))
                            toast.showCopied()
                            // The toast waits behind a sheet.
                            onDismiss()
                        },
                    )
                }
            }
        }
        val missing = if (isUnpaired) {
            emptyList()
        } else {
            (assessment.action as? DesktopCompatibilityAction.RecommendDesktopUpgrade)?.missingCapabilities.orEmpty()
        }
        section(title = lang.t("Turns on", "更新后可用")) {
            items(missing) { capability -> PocketIonListRow(title = capability.title(lang)) }
        }
    }
}

/** For a bug report, so it is English in every language. */
private fun DesktopCompatibilityAssessment.diagnostics(hostName: String, appVersion: String): String {
    val host = "${ComputerWords.label(hostName, AppLanguage.ENGLISH)} (${serverVersion ?: "unknown"})"
    return "PocketIon Android $appVersion | Host $host | Error: ${activeProtocolError ?: "none"}"
}

private fun guideTitle(status: DesktopVersionSettingsStatus, lang: AppLanguage): String = when (status) {
    DesktopVersionSettingsStatus.UPDATE_PC -> "${UeWords.update(lang)} Antigravity"
    DesktopVersionSettingsStatus.UPDATE_APP -> "${UeWords.update(lang)} PocketIon"
    DesktopVersionSettingsStatus.CHECK_VERSIONS, DesktopVersionSettingsStatus.COMPATIBLE -> UeWords.versions(lang)
}

/** Only a version that asks for something, or is just right, has a colour. */
@Composable
private fun serverVersionColor(status: DesktopVersionSettingsStatus): Color? {
    val colors = LocalPocketIonStyle.current.colors
    return when (status) {
        DesktopVersionSettingsStatus.UPDATE_PC -> colors.slotAmberText
        DesktopVersionSettingsStatus.COMPATIBLE -> colors.slotEmeraldText
        DesktopVersionSettingsStatus.UPDATE_APP, DesktopVersionSettingsStatus.CHECK_VERSIONS -> null
    }
}

private fun SheetListScope.versions(
    assessment: DesktopCompatibilityAssessment,
    hostName: String,
    appVersion: String,
    serverVersionColor: Color?,
    lang: AppLanguage,
    isUnpaired: Boolean = false,
) {
    section(key = "versions") {
        item(key = "computer") {
            PocketIonListRow(
                title = ComputerWords.fill(
                    lang.t("{name} now", "{name} 当前版本"),
                    if (isUnpaired) null else hostName,
                    lang,
                ),
                trailingValue = if (isUnpaired) UeWords.notConnected(lang) else (assessment.serverVersion ?: lang.t("Unknown", "未知")),
                trailingValueColor = serverVersionColor,
            )
        }
        item(key = "app") {
            PocketIonListRow(title = lang.t("PocketIon app", "PocketIon 手机端"), trailingValue = appVersion)
        }
        item(key = "oldest") {
            PocketIonListRow(
                title = lang.t("Minimum Antigravity version", "Antigravity 最低版本"),
                trailingValue = "${assessment.range.minSupportedDesktopVersion}+",
            )
        }
    }
    if (isUnpaired) return
    val error = assessment.activeProtocolError?.takeIf { it.isNotBlank() } ?: return
    item(key = "error", belongsAbove = true) {
        val style = LocalPocketIonStyle.current
        Text(
            text = error,
            style = style.typography.mono12,
            color = style.colors.slotCoralText,
            modifier = Modifier.padding(horizontal = style.spacing.s16),
        )
    }
}

private fun SheetListScope.advice(
    assessment: DesktopCompatibilityAssessment,
    hostName: String,
    lang: AppLanguage,
    isUnpaired: Boolean = false,
) {
    val minimum = assessment.range.minSupportedDesktopVersion
    val latestApp = (assessment.action as? DesktopCompatibilityAction.RecommendMobileUpgrade)?.latestAppVersion
    val words = when {
        isUnpaired -> UeWords.versionsNeedPairing(lang)
        assessment.settingsStatus == DesktopVersionSettingsStatus.COMPATIBLE -> ComputerWords.fill(
            lang.t(
                "Antigravity on {name} meets the minimum version ($minimum or later). No update needed.",
                "{name} 上的 Antigravity 满足最低版本要求（$minimum 或更高版本），无需更新。",
            ),
            hostName,
            lang,
        )
        assessment.settingsStatus == DesktopVersionSettingsStatus.UPDATE_APP -> updateAppWords(latestApp, lang)
        assessment.settingsStatus == DesktopVersionSettingsStatus.CHECK_VERSIONS &&
            !assessment.activeProtocolError.isNullOrBlank() -> lang.t(
            "You are on the latest PocketIon build. Try reconnecting, or copy diagnostics if this Antigravity version changed a protocol field.",
            "当前已是最新 PocketIon 版本。请尝试重连，若新版 Antigravity 调整了协议字段，可复制诊断信息反馈。",
        )
        else -> null
    }
    if (words != null) {
        item(key = "advice") {
            val style = LocalPocketIonStyle.current
            Text(
                text = words,
                style = style.typography.bodyMedium,
                color = style.colors.inkSecondary,
                modifier = Modifier.padding(horizontal = style.spacing.s16),
            )
        }
        return
    }
    val steps = listOf(
        ComputerWords.fill(lang.t("On {name}, open Antigravity.", "在 {name} 上打开 Antigravity。"), hostName, lang),
        lang.t("Antigravity menu › Check for Updates…", "点击菜单栏 Antigravity › 检查更新…"),
        lang.t(
            "Restart Antigravity when it asks. PocketIon reconnects by itself.",
            "按提示重启 Antigravity，PocketIon 会自动重连。",
        ),
    )
    section(key = "steps") {
        items(steps.withIndex().toList(), key = { it.index }) { (index, step) -> StepRow(number = index + 1, step = step) }
    }
}

private fun updateAppWords(latestApp: String?, lang: AppLanguage): String = if (!latestApp.isNullOrBlank()) {
    lang.t(
        "PocketIon $latestApp is available. Update from Google Play or GitHub Releases to fix protocol compatibility.",
        "PocketIon $latestApp 已发布。请通过 Google Play 或 GitHub Releases 更新，以修复协议兼容问题。",
    )
} else {
    lang.t(
        "Update PocketIon from Google Play or GitHub Releases to fix protocol compatibility.",
        "请通过 Google Play 或 GitHub Releases 更新 PocketIon，以修复协议兼容问题。",
    )
}

@Composable
private fun StepRow(number: Int, step: String) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .heightIn(min = spacing.androidRowSingleLineHeight)
            .padding(horizontal = spacing.s16, vertical = spacing.s12),
        horizontalArrangement = Arrangement.spacedBy(spacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$number.",
            style = style.typography.bodyMedium.wholeLines(),
            color = style.colors.inkSecondary,
            modifier = Modifier.alignByBaseline(),
        )
        Text(
            text = step,
            style = style.typography.bodyMedium.wholeLines(),
            color = style.colors.inkReading,
            modifier = Modifier.weight(1f).alignByBaseline(),
        )
    }
}
