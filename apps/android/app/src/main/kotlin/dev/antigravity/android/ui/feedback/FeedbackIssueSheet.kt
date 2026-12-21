package dev.antigravity.android.ui.feedback

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityThinSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.FeedbackDeviceFlowCode
import dev.antigravity.shared.model.FeedbackDraft
import dev.antigravity.shared.model.FeedbackEnvironmentSnapshot
import dev.antigravity.shared.model.FeedbackGitHubError
import dev.antigravity.shared.model.FeedbackKind
import dev.antigravity.shared.model.FeedbackMarkdownBuilder
import dev.antigravity.shared.model.FeedbackPostedIssue
import dev.antigravity.shared.model.PocketIonAppMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface FeedbackSheetStep {
    data object Compose : FeedbackSheetStep
    data object Preview : FeedbackSheetStep
    data object ConnectGitHub : FeedbackSheetStep
    data class Posted(val issue: FeedbackPostedIssue) : FeedbackSheetStep
}

/**
 * Material 3 `/feedback` → GitHub Issue bottom sheet (`v2-ds-feedback`).
 * Works offline from the Antigravity host and never sends `/feedback` text to the agent.
 */
@Composable
fun FeedbackIssueSheet(
    environment: FeedbackEnvironmentSnapshot,
    initialTitle: String? = null,
    onPosted: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    val connectedHandle by GitHubFeedbackClient.connectedHandle.collectAsStateWithLifecycle()
    val isDeviceFlowConfigured = remember(context) { GitHubFeedbackClient.isDeviceFlowConfigured(context) }
    val usesDirectBrowserSubmit = connectedHandle.isNullOrBlank() && !isDeviceFlowConfigured
    LaunchedEffect(context) {
        GitHubFeedbackClient.refreshConnectionState(context)
    }

    var draft by remember(initialTitle, environment.hasLastError) {
        mutableStateOf(
            FeedbackDraft(
                kind = FeedbackKind.BUG,
                title = initialTitle?.trim().orEmpty(),
                details = "",
                includeVersions = true,
                includeLastError = environment.hasLastError,
            ),
        )
    }
    var step by remember { mutableStateOf<FeedbackSheetStep>(FeedbackSheetStep.Compose) }
    var isSubmitting by remember { mutableStateOf(false) }
    var activeError by remember { mutableStateOf<FeedbackGitHubError?>(null) }
    var deviceFlowCode by remember { mutableStateOf<FeedbackDeviceFlowCode?>(null) }
    var remainingSeconds by remember { mutableIntStateOf(0) }
    var copiedNotice by remember { mutableStateOf<String?>(null) }
    var authJob by remember { mutableStateOf<Job?>(null) }
    var countdownJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            authJob?.cancel()
            countdownJob?.cancel()
        }
    }

    fun submitIssueNow() {
        isSubmitting = true
        authJob?.cancel()
        authJob = scope.launch {
            val result = GitHubFeedbackClient.postIssue(context, draft, environment)
            isSubmitting = false
            result.onSuccess { posted ->
                activeError = null
                step = FeedbackSheetStep.Posted(posted)
                onPosted()
            }.onFailure { throwable ->
                val mapped = (throwable as? FeedbackErrorException)?.error
                    ?: FeedbackGitHubError.Unknown(throwable.message.orEmpty())
                activeError = mapped
            }
        }
    }

    fun startDeviceFlow() {
        deviceFlowCode = null
        activeError = null
        step = FeedbackSheetStep.ConnectGitHub
        authJob?.cancel()
        countdownJob?.cancel()
        authJob = scope.launch {
            try {
                val startResult = GitHubFeedbackClient.startDeviceFlow(context)
                val code = startResult.getOrElse { throwable ->
                    activeError = (throwable as? FeedbackErrorException)?.error
                        ?: FeedbackGitHubError.Unknown(throwable.message.orEmpty())
                    step = FeedbackSheetStep.Compose
                    return@launch
                }
                deviceFlowCode = code
                remainingSeconds = code.expiresInSeconds
                countdownJob = scope.launch {
                    var rem = code.expiresInSeconds
                    while (rem > 0) {
                        remainingSeconds = rem
                        delay(1000L)
                        rem -= 1
                    }
                }
                val pollResult = GitHubFeedbackClient.pollForAuthorization(context, code)
                countdownJob?.cancel()
                pollResult.onSuccess {
                    step = FeedbackSheetStep.Compose
                    submitIssueNow()
                }.onFailure { throwable ->
                    activeError = (throwable as? FeedbackErrorException)?.error
                        ?: FeedbackGitHubError.Unknown(throwable.message.orEmpty())
                    step = FeedbackSheetStep.Compose
                }
            } catch (e: CancellationException) {
                countdownJob?.cancel()
                throw e
            }
        }
    }

    fun openInBrowserFallback() {
        val fallback = FeedbackMarkdownBuilder.browserFallbackUrl(draft, environment)
        if (fallback.bodyCopiedSeparately) {
            clipboard.setText(AnnotatedString(fallback.fullBodyMarkdown))
            copiedNotice = lang.t("Report body copied — paste it into GitHub", "正文已复制，请在浏览器粘贴提交")
        }
        runCatching { uriHandler.openUri(fallback.urlString) }
    }

    fun handlePrimarySubmit() {
        if (!draft.canSubmit || isSubmitting) return
        activeError = null
        copiedNotice = null
        if (GitHubFeedbackClient.isConnected(context)) {
            submitIssueNow()
        } else if (!isDeviceFlowConfigured) {
            openInBrowserFallback()
        } else {
            startDeviceFlow()
        }
    }

    val sheetTitle = when (step) {
        FeedbackSheetStep.Compose -> lang.t("Report on GitHub", "在 GitHub 反馈问题")
        FeedbackSheetStep.Preview -> lang.t("Issue preview", "Issue 预览")
        FeedbackSheetStep.ConnectGitHub -> lang.t("Connect GitHub", "连接 GitHub")
        is FeedbackSheetStep.Posted -> lang.t("Issue posted", "Issue 已提交")
    }

    PocketIonModalSheet(
        title = sheetTitle,
        onDismiss = {
            authJob?.cancel()
            countdownJob?.cancel()
            onDismiss()
        },
        modifier = Modifier.testTag("sheet-feedback-github"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (val current = step) {
                FeedbackSheetStep.Compose -> {
                    Text(
                        text = lang.t(
                            "Public issue · ${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}",
                            "公开 Issue · ${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}",
                        ),
                        style = style.typography.labelSmall,
                        color = colors.inkSecondary,
                    )

                    // Bug | Idea segmented pills
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FeedbackKind.entries.forEach { kind ->
                            val selected = draft.kind == kind
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) PocketIonAccentSlot.ION_BLUE.androidIconBoxFill(colors) else colors.surfaceWell,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (selected) colors.slotIonBlue else colors.cardBorder,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { draft = draft.copy(kind = kind) }
                                    .testTag("btn-feedback-kind-${kind.rawValue}"),
                            ) {
                                Text(
                                    text = kind.localizedLabel(lang),
                                    style = style.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) PocketIonAccentSlot.ION_BLUE.textColor(colors) else colors.inkSecondary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 9.dp),
                                )
                            }
                        }
                    }

                    // Title (required)
                    OutlinedTextField(
                        value = draft.title,
                        onValueChange = { draft = draft.copy(title = it) },
                        label = { Text(lang.t("Title", "标题")) },
                        placeholder = { Text(lang.t("Short summary of what happened", "用一句话概括遇到的问题或建议")) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input-feedback-title"),
                    )

                    // Details (optional)
                    OutlinedTextField(
                        value = draft.details,
                        onValueChange = { draft = draft.copy(details = it) },
                        label = { Text(lang.t("What happened (optional)", "详细说明（可选）")) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input-feedback-details"),
                    )

                    // Also included + Preview
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = lang.t("Also included", "同时附带"),
                            style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { step = FeedbackSheetStep.Preview }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("btn-feedback-preview"),
                        ) {
                            Text(
                                text = lang.t("Preview", "预览正文"),
                                style = style.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                            )
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(style.radii.card),
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = lang.t("Versions", "版本信息"),
                                        style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = colors.inkReading,
                                    )
                                    Text(
                                        text = environment.versionsSummaryLine,
                                        style = style.typography.labelSmall,
                                        color = colors.inkSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Switch(
                                    checked = draft.includeVersions,
                                    onCheckedChange = { draft = draft.copy(includeVersions = it) },
                                    modifier = Modifier.testTag("switch-feedback-versions"),
                                )
                            }

                            environment.lastErrorSummaryLine?.let { errorLine ->
                                HorizontalDivider(color = colors.subtleDivider)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = lang.t("Last error", "最近一次错误"),
                                            style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                            color = colors.inkReading,
                                        )
                                        Text(
                                            text = errorLine,
                                            style = style.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = colors.inkSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Switch(
                                        checked = draft.includeLastError,
                                        onCheckedChange = { draft = draft.copy(includeLastError = it) },
                                        modifier = Modifier.testTag("switch-feedback-last-error"),
                                    )
                                }
                            }
                        }
                    }

                    // Never included lock row
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = colors.slotEmerald,
                            modifier = Modifier
                                .size(15.dp)
                                .padding(top = 2.dp),
                        )
                        Text(
                            text = lang.t(
                                "Never included: conversations, prompts, code, file paths, host names, or screenshots.",
                                "绝不附带：对话内容、提示词、代码、文件路径、主机名或截图。",
                            ),
                            style = style.typography.labelSmall,
                            color = colors.inkSecondary,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Error banner
                    activeError?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(style.radii.md12),
                            color = PocketIonAccentSlot.CORAL.androidIconBoxFill(colors),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("banner-feedback-error"),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = colors.slotCoral,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = err.localizedHeadline(lang),
                                        style = style.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkReading,
                                    )
                                    Text(
                                        text = err.localizedDetail(lang),
                                        style = style.typography.labelSmall,
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }

                    copiedNotice?.let { notice ->
                        Text(
                            text = notice,
                            style = style.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = colors.slotEmerald,
                        )
                    }

                    // Footer notice + CTAs
                    Text(
                        text = when {
                            !connectedHandle.isNullOrBlank() -> lang.t(
                                "Posts publicly as @$connectedHandle",
                                "将以 @$connectedHandle 身份公开发布",
                            )
                            usesDirectBrowserSubmit -> lang.t(
                                "Opens a pre-filled public issue on github.com/${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}.",
                                "将在浏览器打开已预填内容的 GitHub Issue 页面，确认后提交。",
                            )
                            else -> lang.t(
                                "First time: connect GitHub with a one-time code.",
                                "首次使用需通过一次性验证码连接 GitHub。",
                            )
                        },
                        style = style.typography.labelSmall,
                        color = colors.inkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val primaryTitle = when {
                        isSubmitting -> lang.t("Posting…", "正在提交…")
                        usesDirectBrowserSubmit -> lang.t("Open on GitHub", "前往 GitHub 提交")
                        activeError?.requiresReconnect == true -> lang.t("Connect again", "重新连接 GitHub")
                        activeError != null -> lang.t("Try again", "重试提交")
                        !connectedHandle.isNullOrBlank() -> lang.t("Post issue", "提交 Issue")
                        else -> lang.t("Continue with GitHub", "连接 GitHub 并提交")
                    }
                    val primaryIcon = when {
                        isSubmitting -> null
                        usesDirectBrowserSubmit -> Icons.Rounded.NorthEast
                        else -> Icons.Rounded.Send
                    }

                    if (activeError is FeedbackGitHubError.IssuesDisabled) {
                        PocketIonPrimaryButton(
                            text = lang.t("Copy report", "复制反馈内容"),
                            onClick = {
                                val full = "${FeedbackMarkdownBuilder.issueTitle(draft)}\n\n${FeedbackMarkdownBuilder.issueBody(draft, environment)}"
                                clipboard.setText(AnnotatedString(full))
                                copiedNotice = lang.t("Report copied", "已复制反馈内容")
                            },
                            leadingIcon = Icons.Rounded.ContentCopy,
                            size = PocketIonButtonSize.REGULAR_48,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-feedback-copy-report"),
                        )
                    } else {
                        PocketIonPrimaryButton(
                            text = primaryTitle,
                            onClick = { handlePrimarySubmit() },
                            leadingIcon = primaryIcon,
                            enabled = draft.canSubmit && !isSubmitting,
                            size = PocketIonButtonSize.REGULAR_48,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-feedback-submit"),
                        )
                    }

                    if (activeError?.mayHavePosted == true) {
                        PocketIonSecondaryButton(
                            text = lang.t("Check on GitHub", "前往 GitHub 确认"),
                            onClick = { runCatching { uriHandler.openUri(PocketIonAppMetadata.FEEDBACK_URL) } },
                            leadingIcon = Icons.Rounded.NorthEast,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-feedback-check-github"),
                        )
                    }

                    if (usesDirectBrowserSubmit) {
                        PocketIonSecondaryButton(
                            text = lang.t("Copy report", "复制反馈内容"),
                            onClick = {
                                val full = "${FeedbackMarkdownBuilder.issueTitle(draft)}\n\n${FeedbackMarkdownBuilder.issueBody(draft, environment)}"
                                clipboard.setText(AnnotatedString(full))
                                copiedNotice = lang.t("Report copied", "已复制反馈内容")
                            },
                            leadingIcon = Icons.Rounded.ContentCopy,
                            enabled = draft.canSubmit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-feedback-copy-report"),
                        )
                    } else {
                        PocketIonSecondaryButton(
                            text = lang.t("Open in browser instead", "改在浏览器中打开"),
                            onClick = { openInBrowserFallback() },
                            enabled = draft.canSubmit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-feedback-open-browser"),
                        )
                    }
                }

                FeedbackSheetStep.Preview -> {
                    val renderedTitle = remember(draft) { FeedbackMarkdownBuilder.issueTitle(draft) }
                    val renderedBody = remember(draft, environment) { FeedbackMarkdownBuilder.issueBody(draft, environment) }

                    Surface(
                        shape = RoundedCornerShape(style.radii.card),
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("view-feedback-preview"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = renderedTitle,
                                style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.inkReading,
                            )
                            HorizontalDivider(color = colors.subtleDivider)
                            Text(
                                text = renderedBody,
                                style = style.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                                color = colors.inkSecondary,
                            )
                        }
                    }

                    Text(
                        text = lang.t(
                            "GitHub ignores API labels from non-maintainers, so PocketIon prefixes ${draft.kind.titlePrefix} onto the title instead.",
                            "GitHub 会忽略非维护者通过 API 提交的标签，因此 PocketIon 会自动在标题前添加 ${draft.kind.titlePrefix} 前缀。",
                        ),
                        style = style.typography.labelSmall,
                        color = colors.inkMuted,
                    )

                    PocketIonPrimaryButton(
                        text = when {
                            usesDirectBrowserSubmit -> lang.t("Open on GitHub", "前往 GitHub 提交")
                            !connectedHandle.isNullOrBlank() -> lang.t("Post issue", "提交 Issue")
                            else -> lang.t("Continue with GitHub", "连接 GitHub 并提交")
                        },
                        onClick = {
                            step = FeedbackSheetStep.Compose
                            handlePrimarySubmit()
                        },
                        leadingIcon = if (usesDirectBrowserSubmit) Icons.Rounded.NorthEast else Icons.Rounded.Send,
                        enabled = draft.canSubmit && !isSubmitting,
                        size = PocketIonButtonSize.REGULAR_48,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn-feedback-preview-submit"),
                    )

                    PocketIonSecondaryButton(
                        text = lang.t("Back to edit", "返回编辑"),
                        onClick = { step = FeedbackSheetStep.Compose },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn-feedback-back"),
                    )
                }

                FeedbackSheetStep.ConnectGitHub -> {
                    val code = deviceFlowCode
                    if (code != null) {
                        Surface(
                            shape = RoundedCornerShape(style.radii.card),
                            color = colors.surfaceWell,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("view-feedback-connect-github"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = code.userCode,
                                    style = style.typography.titleLarge.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = colors.inkReading,
                                    modifier = Modifier.weight(1f),
                                )
                                PocketIonSecondaryButton(
                                    text = lang.t("Copy", "复制"),
                                    onClick = {
                                        clipboard.setText(AnnotatedString(code.userCode))
                                        copiedNotice = lang.t("Code copied", "验证码已复制")
                                    },
                                    size = PocketIonButtonSize.SMALL_40,
                                    modifier = Modifier.testTag("btn-feedback-copy-device-code"),
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(style.radii.md12),
                            color = PocketIonAccentSlot.EMERALD.androidIconBoxFill(colors),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VerifiedUser,
                                    contentDescription = null,
                                    tint = colors.slotEmerald,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = lang.t(
                                        "Only opens issues in ${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}",
                                        "仅限在 ${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO} 中提交 Issue",
                                    ),
                                    style = style.typography.labelSmall,
                                    color = PocketIonAccentSlot.EMERALD.textColor(colors),
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AntigravityThinSpinner(size = 14.dp, tint = colors.slotIonBlue)
                            val mins = remainingSeconds.coerceAtLeast(0) / 60
                            val secs = remainingSeconds.coerceAtLeast(0) % 60
                            val clock = "$mins:${secs.toString().padStart(2, '0')}"
                            Text(
                                text = lang.t("Waiting for approval · $clock", "等待授权确认 · $clock"),
                                style = style.typography.labelSmall,
                                color = colors.inkSecondary,
                            )
                        }

                        PocketIonPrimaryButton(
                            text = lang.t("Open GitHub", "打开 GitHub"),
                            onClick = {
                                clipboard.setText(AnnotatedString(code.userCode))
                                runCatching { uriHandler.openUri(code.verificationUri) }
                            },
                            leadingIcon = Icons.Rounded.NorthEast,
                            size = PocketIonButtonSize.REGULAR_48,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-feedback-open-github-device"),
                        )
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 16.dp),
                        ) {
                            AntigravityThinSpinner(size = 16.dp, tint = colors.slotIonBlue)
                            Text(
                                text = lang.t("Requesting one-time code from GitHub…", "正在向 GitHub 获取一次性验证码…"),
                                style = style.typography.bodySmall,
                                color = colors.inkSecondary,
                            )
                        }
                    }

                    PocketIonSecondaryButton(
                        text = lang.t("Back", "返回"),
                        onClick = {
                            authJob?.cancel()
                            countdownJob?.cancel()
                            step = FeedbackSheetStep.Compose
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn-feedback-back"),
                    )
                }

                is FeedbackSheetStep.Posted -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                            .testTag("view-feedback-posted"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = colors.slotEmerald,
                                modifier = Modifier.size(48.dp),
                            )
                        }
                        Text(
                            text = lang.t("Issue #${current.issue.number} posted", "Issue #${current.issue.number} 已提交"),
                            style = style.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = colors.inkReading,
                        )
                        Text(
                            text = current.issue.title,
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                        )
                        copiedNotice?.let { notice ->
                            Text(
                                text = notice,
                                style = style.typography.labelSmall,
                                color = colors.slotEmerald,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        PocketIonPrimaryButton(
                            text = lang.t("Open on GitHub", "在 GitHub 打开"),
                            onClick = { runCatching { uriHandler.openUri(current.issue.htmlUrl) } },
                            leadingIcon = Icons.Rounded.NorthEast,
                            size = PocketIonButtonSize.REGULAR_48,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-feedback-posted-open"),
                        )
                        PocketIonSecondaryButton(
                            text = lang.t("Copy link", "复制链接"),
                            onClick = {
                                clipboard.setText(AnnotatedString(current.issue.htmlUrl))
                                copiedNotice = lang.t("Link copied", "已复制链接")
                            },
                            leadingIcon = Icons.Rounded.Link,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-feedback-posted-copy"),
                        )
                        PocketIonSecondaryButton(
                            text = lang.t("Done", "完成"),
                            onClick = onDismiss,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-feedback-posted-done"),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}
