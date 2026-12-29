package dev.antigravity.android.ui.feedback

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetLastRow
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.FeedbackDeviceFlowCode
import dev.antigravity.shared.model.FeedbackMarkdownBuilder
import dev.antigravity.shared.model.PocketIonAppMetadata
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeTime

private val PageTags = SheetTags(back = "btn-feedback-back")

/** The report as it will stand on GitHub. */
@Composable
internal fun FeedbackPreviewPage(report: FeedbackReport, submit: FeedbackSubmitButton) {
    val language = LocalAppLanguage.current
    PocketIonSheetPage(
        header = SheetHeader.Title(title = language.t("Issue preview", "Issue 预览"), onBack = report::backToForm),
        modifier = Modifier.testTag("view-feedback-preview"),
        tags = PageTags,
        pinned = {
            PocketIonPrimaryButton(
                text = submit.text,
                onClick = report::submit,
                leadingIcon = submit.icon,
                enabled = report.draft.canSubmit,
                isLoading = report.isSubmitting,
                workingLabel = tr("Posting…", "正在提交…"),
                modifier = Modifier.fillMaxWidth().testTag("btn-feedback-preview-submit"),
            )
        },
    ) {
        section(key = "issue") {
            item(key = "title") { ReportText(FeedbackMarkdownBuilder.issueTitle(report.draft), isTitle = true) }
            item(key = "body") {
                ReportText(FeedbackMarkdownBuilder.issueBody(report.draft, report.environment), isTitle = false)
            }
        }
        item(key = "prefix", belongsAbove = true) {
            val prefix = report.draft.kind.titlePrefix
            FeedbackNote(
                tr(
                    "GitHub ignores API labels from non-maintainers, so PocketIon prefixes $prefix onto the title instead.",
                    "GitHub 会忽略非维护者通过 API 提交的标签，因此 PocketIon 会自动在标题前添加 $prefix 前缀。",
                ),
            )
        }
    }
}

@Composable
private fun ReportText(text: String, isTitle: Boolean) {
    val style = LocalPocketIonStyle.current
    SelectionContainer {
        Text(
            text = text,
            style = if (isTitle) style.typography.titleMedium else style.typography.mono14,
            color = if (isTitle) style.colors.inkReading else style.colors.inkSecondary,
            modifier = Modifier.fillMaxWidth().padding(style.spacing.s16),
        )
    }
}

/** GitHub's one-time code, and how long it still counts. */
@Composable
internal fun FeedbackConnectPage(report: FeedbackReport, lastRow: SheetLastRow?) {
    val language = LocalAppLanguage.current
    val code = report.code
    PocketIonSheetPage(
        header = SheetHeader.Title(title = language.t("Connect GitHub", "连接 GitHub"), onBack = report::backToForm),
        modifier = Modifier.testTag("view-feedback-connect-github"),
        tags = PageTags,
        lastRow = lastRow,
        pinned = code?.let { received ->
            {
                PocketIonPrimaryButton(
                    text = tr("Open GitHub", "打开 GitHub"),
                    onClick = { report.openApproval(received) },
                    leadingIcon = Icons.Rounded.NorthEast,
                    modifier = Modifier.fillMaxWidth().testTag("btn-feedback-open-github-device"),
                )
            }
        },
    ) {
        if (code == null) {
            item(key = "waiting") { FeedbackWaiting(tr("Requesting one-time code from GitHub…", "正在向 GitHub 获取一次性验证码…")) }
        } else {
            section(key = "code") { item(key = "code") { CodeRow(code) { report.copyCode(code, language) } } }
            item(key = "scope") { ScopeNote() }
            item(key = "waiting") {
                val left = UeTime.clock(report.secondsLeft.toLong())
                FeedbackWaiting(tr("Waiting for approval · $left", "等待授权确认 · $left"))
            }
            report.notice?.let { notice -> item(key = "notice") { FeedbackNotice(notice) } }
        }
    }
}

@Composable
private fun CodeRow(code: FeedbackDeviceFlowCode, onCopy: () -> Unit) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(style.spacing.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = code.userCode,
            style = style.typography.titleMedium.copy(fontFamily = style.typography.mono14.fontFamily),
            color = style.colors.inkReading,
            modifier = Modifier.weight(1f),
        )
        PocketIonSecondaryButton(
            text = tr("Copy", "复制"),
            onClick = onCopy,
            size = PocketIonButtonSize.SMALL_40,
            modifier = Modifier.testTag("btn-feedback-copy-device-code"),
        )
    }
}

@Composable
private fun ScopeNote() {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val repository = "${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PocketIonAccentSlot.EMERALD.androidIconBoxFill(style.colors), RoundedCornerShape(style.radii.md12))
            .padding(spacing.s12),
        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.VerifiedUser, null, Modifier.size(style.iconSizes.row), style.colors.slotEmerald)
        Text(
            text = tr("Only opens issues in $repository", "仅限在 $repository 中提交 Issue"),
            style = style.typography.bodyMedium,
            color = PocketIonAccentSlot.EMERALD.textColor(style.colors),
        )
    }
}

@Composable
private fun FeedbackWaiting(text: String) {
    val style = LocalPocketIonStyle.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PocketIonBrandRingSpinner(size = UeSpec.Ring.ROW.dp)
        Text(text = text, style = style.typography.bodyMedium, color = style.colors.inkSecondary)
    }
}
