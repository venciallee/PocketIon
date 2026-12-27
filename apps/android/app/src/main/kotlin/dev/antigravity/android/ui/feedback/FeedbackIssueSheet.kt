package dev.antigravity.android.ui.feedback

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonOutlinedField
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.links.rememberLinkOpener
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.FeedbackDraft
import dev.antigravity.shared.model.FeedbackEnvironmentSnapshot
import dev.antigravity.shared.model.FeedbackGitHubError
import dev.antigravity.shared.model.FeedbackKind
import dev.antigravity.shared.model.FeedbackSubmissionOutcome
import dev.antigravity.shared.model.PocketIonAppMetadata
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords

/**
 * `/feedback`: a public issue on GitHub (`v2-ds-feedback`). It needs no computer, and nothing of it goes to the agent.
 */
@Composable
fun FeedbackIssueSheet(
    environment: FeedbackEnvironmentSnapshot,
    /** When the last error happened. The report is in English, whatever the app's language is. */
    lastErrorAtMs: Long? = null,
    initialTitle: String? = null,
    onCompleted: (FeedbackSubmissionOutcome) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val lastErrorAge = LocalPageNow.current.ago(lastErrorAtMs, AppLanguage.ENGLISH, UeTime.Style.LINE)
    FeedbackIssueSheetContent(
        environment = if (lastErrorAge == null) environment else environment.copy(lastErrorRelativeTime = lastErrorAge),
        initialTitle = initialTitle,
        onSent = { outcome ->
            onCompleted(outcome)
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun FeedbackIssueSheetContent(
    environment: FeedbackEnvironmentSnapshot,
    initialTitle: String?,
    onSent: (FeedbackSubmissionOutcome) -> Unit,
    onDismiss: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val links = rememberLinkOpener()
    val haptics = rememberAntigravityHaptics()
    val currentOnSent by rememberUpdatedState(onSent)
    val report = remember(initialTitle, environment.hasLastError, haptics) {
        FeedbackReport(
            context = context,
            scope = scope,
            clipboard = clipboard,
            links = links,
            firstDraft = FeedbackDraft(
                kind = FeedbackKind.BUG,
                title = initialTitle?.trim().orEmpty(),
                details = "",
                includeVersions = true,
                includeLastError = environment.hasLastError,
            ),
            environment = environment,
            haptics = haptics,
            onSent = { currentOnSent(it) },
        )
    }
    LaunchedEffect(report, environment) { report.environment = environment }
    LaunchedEffect(context) { GitHubFeedbackClient.refreshConnectionState(context) }
    DisposableEffect(report) { onDispose(report::stop) }
    val handle by GitHubFeedbackClient.connectedHandle.collectAsStateWithLifecycle()
    val account = handle?.takeIf { it.isNotBlank() }
    val submit = report.submitButton(account, language)
    val repository = "${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}"

    PocketIonModalSheet(
        kind = SheetKind.Form,
        header = SheetHeader.Title(
            title = language.t("Report on GitHub", "在 GitHub 反馈问题"),
            subtitle = language.t("Public issue · $repository", "公开 Issue · $repository"),
        ),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("sheet-feedback-github"),
        isDirty = report.isDirty,
        lastRow = links.lastRow(language),
        page = when (report.page) {
            FeedbackPage.FORM -> null
            FeedbackPage.PREVIEW -> ({ FeedbackPreviewPage(report, submit) })
            FeedbackPage.CONNECT -> ({ FeedbackConnectPage(report, links.lastRow(language)) })
        },
    ) {
        writing(report)
        included(report, language)
        report.error?.let { error -> item(key = "error") { FeedbackErrorNote(error, language) } }
        report.notice?.let { notice -> item(key = "notice") { FeedbackNotice(notice) } }
        item(key = "send") { FeedbackButtons(report, submit, account, language) }
    }
}

/** What the button that sends the report says. */
internal class FeedbackSubmitButton(val text: String, val icon: ImageVector)

private fun FeedbackReport.submitButton(account: String?, language: AppLanguage): FeedbackSubmitButton {
    val opensBrowser = account == null && !canConnect
    val text = when {
        opensBrowser -> language.t("Open on GitHub", "前往 GitHub 提交")
        error?.requiresReconnect == true -> language.t("Connect again", "重新连接 GitHub")
        error != null -> UeWords.retry(language)
        account != null -> language.t("Post issue", "提交 Issue")
        else -> language.t("Continue with GitHub", "连接 GitHub 并提交")
    }
    return FeedbackSubmitButton(text, icon = if (opensBrowser) Icons.Rounded.NorthEast else Icons.Rounded.Send)
}

private fun SheetListScope.writing(report: FeedbackReport) {
    item(key = "kind") {
        val language = LocalAppLanguage.current
        PocketIonSegmentedControl(
            options = FeedbackKind.entries.toList(),
            selectedOption = report.draft.kind,
            labelFor = { it.localizedLabel(language) },
            onSelect = { report.draft = report.draft.copy(kind = it) },
            optionTestTag = { "btn-feedback-kind-${it.rawValue}" },
        )
    }
    item(key = "title") {
        PocketIonOutlinedField(
            value = report.draft.title,
            onValueChange = { report.draft = report.draft.copy(title = it) },
            label = tr("Title", "标题"),
            placeholder = tr("Short summary of what happened", "用一句话概括遇到的问题或建议"),
            modifier = Modifier.testTag("input-feedback-title"),
        )
    }
    item(key = "details") {
        PocketIonOutlinedField(
            value = report.draft.details,
            onValueChange = { report.draft = report.draft.copy(details = it) },
            label = UeWords.whatHappened(LocalAppLanguage.current),
            singleLine = false,
            minLines = 3,
            modifier = Modifier.testTag("input-feedback-details"),
        )
    }
}

private fun SheetListScope.included(report: FeedbackReport, language: AppLanguage) {
    val draft = report.draft
    val lastError = report.environment.lastErrorSummaryLine
    section(title = language.t("Also included", "同时附带")) {
        item(key = "versions") {
            IncludedRow(
                title = tr("Versions", "版本信息"),
                summary = report.environment.versionsSummaryLine,
                isIncluded = draft.includeVersions,
                tag = "switch-feedback-versions",
            ) { report.draft = report.draft.copy(includeVersions = it) }
        }
        if (lastError != null) {
            item(key = "last-error") {
                IncludedRow(
                    title = tr("Last error", "最近一次错误"),
                    summary = lastError,
                    isIncluded = draft.includeLastError,
                    tag = "switch-feedback-last-error",
                ) { report.draft = report.draft.copy(includeLastError = it) }
            }
        }
        item(key = "preview") {
            PocketIonListRow(
                title = tr("Preview", "预览正文"),
                showChevron = true,
                onClick = report::showPreview,
                modifier = Modifier.testTag("btn-feedback-preview"),
            )
        }
    }
    item(key = "never", belongsAbove = true) { NeverIncludedNote() }
}

@Composable
private fun IncludedRow(title: String, summary: String, isIncluded: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val haptics = rememberAntigravityHaptics()
    PocketIonListRow(
        title = title,
        subtitle = summary,
        onClick = {
            haptics.changed(!isIncluded)
            onChange(!isIncluded)
        },
        trailingContent = {
            PocketIonSwitch(checked = isIncluded, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
        },
    )
}

@Composable
private fun NeverIncludedNote() {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier.padding(horizontal = style.spacing.s16),
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
    ) {
        Icon(Icons.Rounded.Lock, null, Modifier.size(style.iconSizes.row), style.colors.inkSecondary)
        Text(
            text = tr(
                "Never included: conversations, prompts, code, file paths, computer names, or screenshots.",
                "绝不附带：对话内容、提示词、代码、文件路径、电脑名称或截图。",
            ),
            style = style.typography.bodyMedium,
            color = style.colors.inkSecondary,
        )
    }
}

@Composable
private fun FeedbackErrorNote(error: FeedbackGitHubError, language: AppLanguage) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banner-feedback-error")
            .background(PocketIonAccentSlot.CORAL.androidIconBoxFill(style.colors), RoundedCornerShape(style.radii.md12))
            .padding(spacing.s12),
        horizontalArrangement = Arrangement.spacedBy(spacing.s10),
    ) {
        Icon(Icons.Rounded.Warning, null, Modifier.size(style.iconSizes.toolbar), style.colors.slotCoral)
        Column(verticalArrangement = Arrangement.spacedBy(spacing.s2)) {
            Text(error.localizedHeadline(language), style = style.typography.bodyEmphasis, color = style.colors.inkReading)
            Text(error.localizedDetail(language), style = style.typography.bodyMedium, color = style.colors.inkSecondary)
        }
    }
}

/** What has just been copied. */
@Composable
internal fun FeedbackNotice(text: String) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.bodyMedium,
        color = PocketIonAccentSlot.EMERALD.textColor(style.colors),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Something to know about what stands above it. */
@Composable
internal fun FeedbackNote(text: String, textAlign: TextAlign = TextAlign.Start) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.bodyMedium,
        color = style.colors.inkSecondary,
        textAlign = textAlign,
        modifier = Modifier.fillMaxWidth().padding(horizontal = style.spacing.s16),
    )
}

@Composable
private fun FeedbackButtons(report: FeedbackReport, submit: FeedbackSubmitButton, account: String?, language: AppLanguage) {
    val opensBrowser = account == null && !report.canConnect
    val isClosedRepository = report.error is FeedbackGitHubError.IssuesDisabled
    Column(verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s12)) {
        FeedbackNote(whereItGoes(account, opensBrowser), textAlign = TextAlign.Center)
        if (isClosedRepository) {
            PocketIonPrimaryButton(
                text = tr("Copy report", "复制反馈内容"),
                onClick = { report.copyReport(language) },
                leadingIcon = Icons.Rounded.ContentCopy,
                modifier = Modifier.fillMaxWidth().testTag("btn-feedback-copy-report"),
            )
        } else {
            PocketIonPrimaryButton(
                text = submit.text,
                onClick = report::submit,
                leadingIcon = submit.icon,
                enabled = report.draft.canSubmit,
                isLoading = report.isSubmitting,
                workingLabel = tr("Posting…", "正在提交…"),
                modifier = Modifier.fillMaxWidth().testTag("btn-feedback-submit"),
            )
        }
        if (report.error?.mayHavePosted == true) {
            PocketIonSecondaryButton(
                text = tr("Check on GitHub", "前往 GitHub 确认"),
                onClick = report::openIssues,
                leadingIcon = Icons.Rounded.NorthEast,
                modifier = Modifier.fillMaxWidth().testTag("btn-feedback-check-github"),
            )
        }
        if (!opensBrowser) {
            PocketIonSecondaryButton(
                text = tr("Open in browser instead", "改在浏览器中打开"),
                onClick = report::openInBrowser,
                enabled = report.draft.canSubmit,
                modifier = Modifier.fillMaxWidth().testTag("btn-feedback-open-browser"),
            )
        } else if (!isClosedRepository) {
            PocketIonSecondaryButton(
                text = tr("Copy report", "复制反馈内容"),
                onClick = { report.copyReport(language) },
                leadingIcon = Icons.Rounded.ContentCopy,
                enabled = report.draft.canSubmit,
                modifier = Modifier.fillMaxWidth().testTag("btn-feedback-copy-report"),
            )
        }
    }
}

@Composable
private fun whereItGoes(account: String?, opensBrowser: Boolean): String = when {
    account != null -> tr("Posts publicly as @$account", "将以 @$account 身份公开发布")
    opensBrowser -> tr(
        "Opens a pre-filled public issue on github.com/${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}.",
        "将在浏览器打开已预填内容的 GitHub Issue 页面，确认后提交。",
    )
    else -> tr("First time: connect GitHub with a one-time code.", "首次使用需通过一次性验证码连接 GitHub。")
}
