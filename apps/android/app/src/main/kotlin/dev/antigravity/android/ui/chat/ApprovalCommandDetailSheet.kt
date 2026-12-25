package dev.antigravity.android.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.UeTime
import kotlinx.coroutines.delay

internal data class CommandRiskFinding(
    val token: String,
    val titleEn: String,
    val titleZh: String,
    val detailEn: String,
    val detailZh: String,
    val isHighRisk: Boolean = false,
)

/**
 * Deterministic client-side command risk token highlighter and factual reason extractor
 * for inline approval panels. Never fabricates telemetry or counts.
 */
internal object CommandRiskAnalyzer {
    private data class RiskRule(
        val regex: Regex,
        val titleEn: String,
        val titleZh: String,
        val detailEn: String,
        val detailZh: String,
        val isHighRisk: Boolean = false,
    )

    private val RULES: List<RiskRule> = listOf(
        RiskRule(
            regex = Regex("""\brm\s+-(?:[a-zA-Z]*[rf][a-zA-Z]*\s+)*-[a-zA-Z]*[rf][a-zA-Z]*|\brm\s+-[a-zA-Z]*r[a-zA-Z]*f|\brm\s+-[a-zA-Z]*f[a-zA-Z]*r|\brm\s+-rf\b"""),
            titleEn = "Recursive file deletion",
            titleZh = "递归删除文件",
            detailEn = "Permanently deletes files or directories without moving them to Trash.",
            detailZh = "将永久删除文件或目录，不会移入废纸篓。",
            isHighRisk = true,
        ),
        RiskRule(
            regex = Regex("""\bsudo\b"""),
            titleEn = "Elevated privileges (sudo)",
            titleZh = "提权执行 (sudo)",
            detailEn = "Runs with superuser privileges outside normal user permissions.",
            detailZh = "以超级用户权限运行，超出普通用户权限范围。",
            isHighRisk = true,
        ),
        RiskRule(
            regex = Regex("""--network(?:=|\s+)host|--privileged\b"""),
            titleEn = "Host network or privileged container",
            titleZh = "宿主机网络或特权容器",
            detailEn = "Bypasses container network or device isolation on the paired host.",
            detailZh = "绕过容器网络或设备隔离，直接访问宿主机。",
            isHighRisk = true,
        ),
        RiskRule(
            regex = Regex("""(?:curl|wget)\b[^\n|]*\|\s*(?:sh|bash|zsh)\b"""),
            titleEn = "Piped remote script execution",
            titleZh = "管道执行远程脚本",
            detailEn = "Downloads and executes remote shell code directly without prior inspection.",
            detailZh = "直接下载并执行远程脚本代码，未经预先审查。",
            isHighRisk = true,
        ),
        RiskRule(
            regex = Regex("""\bgit\s+push\b[^\n]*(?:--force|-f\b|--force-with-lease)"""),
            titleEn = "Force-push to Git remote",
            titleZh = "强制推送到 Git 远端",
            detailEn = "Rewrites commit history on the remote branch.",
            detailZh = "会覆盖远端分支的提交历史。",
            isHighRisk = true,
        ),
        RiskRule(
            regex = Regex("""\bgit\s+reset\s+--hard\b|\bgit\s+clean\s+-[a-zA-Z]*f"""),
            titleEn = "Discards local Git changes",
            titleZh = "丢弃本地 Git 更改",
            detailEn = "Removes uncommitted edits or untracked files in the repository.",
            detailZh = "将清除仓库中未提交的改动或未跟踪文件。",
            isHighRisk = true,
        ),
        RiskRule(
            regex = Regex("""\b(?:DROP\s+TABLE|DROP\s+DATABASE|TRUNCATE\s+TABLE|DELETE\s+FROM)\b""", RegexOption.IGNORE_CASE),
            titleEn = "Destructive database statement",
            titleZh = "破坏性数据库语句",
            detailEn = "Deletes rows or drops tables in the target database.",
            detailZh = "将删除目标数据库中的数据行或表结构。",
            isHighRisk = true,
        ),
        RiskRule(
            regex = Regex("""\b(?:kubectl\s+delete|terraform\s+destroy|helm\s+uninstall)\b"""),
            titleEn = "Infrastructure teardown",
            titleZh = "基础设施销毁操作",
            detailEn = "Destroys or removes deployed cluster or cloud resources.",
            detailZh = "将销毁或移除已部署的集群或云资源。",
            isHighRisk = true,
        ),
        RiskRule(
            regex = Regex("""\bchmod\s+(?:-R\s+)?777\b"""),
            titleEn = "World-writable file permissions",
            titleZh = "全局可写权限 (777)",
            detailEn = "Grants read, write, and execute permissions to every local user.",
            detailZh = "向本机所有用户授予读、写和执行权限。",
            isHighRisk = false,
        ),
        RiskRule(
            regex = Regex("""\b(?:docker\s+run|docker\s+exec|podman\s+run)\b"""),
            titleEn = "Runs container command",
            titleZh = "运行容器命令",
            detailEn = "Starts or executes a command inside a container on the host.",
            detailZh = "在宿主机容器中启动或执行命令。",
            isHighRisk = false,
        ),
        RiskRule(
            regex = Regex("""\b(?:npm\s+publish|cargo\s+publish|twine\s+upload|gh\s+pr\s+merge)\b"""),
            titleEn = "Publishes or merges externally",
            titleZh = "外部发布或合并",
            detailEn = "Pushes a package release or merges a pull request externally.",
            detailZh = "将发布软件包或合并远端拉取请求。",
            isHighRisk = false,
        ),
    )

    fun analyze(command: String): List<CommandRiskFinding> {
        if (command.isBlank()) return emptyList()
        val findings = mutableListOf<CommandRiskFinding>()
        val seenTitles = mutableSetOf<String>()
        for (rule in RULES) {
            val match = rule.regex.find(command) ?: continue
            if (seenTitles.add(rule.titleEn)) {
                findings.add(
                    CommandRiskFinding(
                        token = match.value.trim(),
                        titleEn = rule.titleEn,
                        titleZh = rule.titleZh,
                        detailEn = rule.detailEn,
                        detailZh = rule.detailZh,
                        isHighRisk = rule.isHighRisk,
                    ),
                )
            }
        }
        return findings
    }

    fun buildHighlightedCommand(
        command: String,
        colors: AntigravityExtendedColors,
    ): AnnotatedString = buildAnnotatedString {
        append(command)
        val amberFill = PocketIonAccentSlot.AMBER.fillColor(colors).copy(alpha = 0.20f)
        val amberText = PocketIonAccentSlot.AMBER.textColor(colors)
        val coralFill = PocketIonAccentSlot.CORAL.fillColor(colors).copy(alpha = 0.22f)
        val coralText = PocketIonAccentSlot.CORAL.textColor(colors)

        for (rule in RULES) {
            for (match in rule.regex.findAll(command)) {
                addStyle(
                    style = SpanStyle(
                        background = if (rule.isHighRisk) coralFill else amberFill,
                        color = if (rule.isHighRisk) coralText else amberText,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    start = match.range.first,
                    end = match.range.last + 1,
                )
            }
        }
    }
}

internal data class ApprovalCommandDetailPreview(
    val title: String,
    val detail: String,
    val reason: String? = null,
    val hostLabel: String? = null,
    val cwd: String? = null,
    val shellLabel: String? = null,
    val taskContextTitle: String? = null,
    val taskContextSubtitle: String? = null,
    val scopeNote: String? = null,
    val supportsScopedAllow: Boolean = false,
    val supportsDenyFeedback: Boolean = false,
    val onAllowOnce: (() -> Unit)? = null,
    val onAllowInConversation: (() -> Unit)? = null,
    val onAlwaysAllow: (() -> Unit)? = null,
    val onDeny: (() -> Unit)? = null,
    val onDenyWithFeedback: ((String) -> Unit)? = null,
    val allowLabel: String? = null,
    val requiresBiometric: Boolean = true,
    val output: String? = null,
    val durationMs: Int? = null,
    val durationLabel: String? = null,
    val exitCode: Int? = null,
    val isRunning: Boolean = false,
) {
    companion object {
        fun fromCommandOutput(
            preview: CommandOutputFullScreenPreview,
            title: String? = null,
        ): ApprovalCommandDetailPreview = ApprovalCommandDetailPreview(
            title = title?.trim()?.takeIf { it.isNotEmpty() }
                ?: preview.commandLine.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
                ?: "Command",
            detail = preview.commandLine,
            hostLabel = preview.hostLabel,
            output = preview.output,
            durationMs = preview.durationMs,
            exitCode = preview.exitCode,
            isRunning = preview.isRunning,
        )
    }
}

/**
 * PocketIon UE v3 Simple — Read-Only Full-Screen Command Detail Sheet (`v2-and-command-detail.png`):
 * Opened from an expanded ran command's "Full screen" button.
 * - Header: step sentence (20sp), subtitle `"Finished in <dur>"` / `"用时 <dur>"`, close `✕` button.
 * - Whole command wrapped in a rounded code well (12sp mono, wrapped, never truncated).
 * - Command output below (11sp mono, scrollable).
 * - Single full-width bottom `Copy` (`复制`) 48dp tonal pill button.
 *
 * Approval never happens here: no host/workspace cards, no risk reason cards, no Deny/Allow bar,
 * and no biometric icons.
 */
@Composable
internal fun ApprovalCommandDetailBottomSheet(
    preview: ApprovalCommandDetailPreview,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val clipboard = LocalClipboardManager.current

    var didCopy by remember(preview.detail, preview.output) { mutableStateOf(false) }

    LaunchedEffect(didCopy) {
        if (didCopy) {
            delay(1_500L)
            didCopy = false
        }
    }

    // The computer's own text comes first.
    val resolvedDuration = preview.durationLabel?.trim()?.takeIf { it.isNotEmpty() }
        ?: UeTime.tookOrNull(preview.durationMs?.toLong(), LocalAppLanguage.current)

    val subtitleText: String? = when {
        preview.isRunning -> tr("Running…", "运行中…")
        resolvedDuration != null && preview.exitCode != null && preview.exitCode != 0 ->
            tr(
                "Finished in $resolvedDuration · exit ${preview.exitCode}",
                "用时 $resolvedDuration · 退出码 ${preview.exitCode}",
            )
        resolvedDuration != null ->
            tr("Finished in $resolvedDuration", "用时 $resolvedDuration")
        preview.exitCode != null && preview.exitCode != 0 ->
            tr("Exit ${preview.exitCode}", "退出码 ${preview.exitCode}")
        else -> null
    }

    val trimmedOutput = remember(preview.output) {
        preview.output?.trimEnd('\n', '\r')?.takeIf { it.isNotEmpty() }
    }

    val copyPayload = remember(preview.detail, trimmedOutput) {
        val cmd = preview.detail.trimEnd('\n', '\r')
        when {
            cmd.isNotEmpty() && !trimmedOutput.isNullOrEmpty() -> "$cmd\n\n$trimmedOutput"
            cmd.isNotEmpty() -> cmd
            else -> trimmedOutput.orEmpty()
        }
    }

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        scrimTestTag = "approval-command-sheet-scrim",
        sheetModifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.94f),
        showDragHandle = true,
        showBorder = false,
        containerColor = colors.surfaceSheetContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("approval-command-detail-sheet"),
        ) {
            // Header: step sentence (20sp), subtitle ("Finished in <dur>"), and close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = preview.title.ifBlank { tr("Command", "命令") },
                        style = style.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            lineHeight = 26.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = colors.inkReading,
                        softWrap = true,
                    )
                    if (!subtitleText.isNullOrBlank()) {
                        Text(
                            text = subtitleText,
                            style = style.typography.secondary.copy(fontSize = 13.sp),
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn-command-detail-close"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        tint = colors.inkReading,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            // Scrollable Body: wrapped command well (12sp mono) + scrollable command output (11sp mono)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("command-detail-code-well"),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCodeBlock,
                    shadowElevation = 0.dp,
                ) {
                    SelectionContainer {
                        Text(
                            text = preview.detail,
                            style = style.typography.mono12.copy(
                                fontSize = 12.sp,
                                lineHeight = 18.5.sp,
                            ),
                            color = colors.inkReading,
                            softWrap = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }

                if (trimmedOutput != null) {
                    SelectionContainer {
                        Text(
                            text = trimmedOutput,
                            style = style.typography.mono.copy(
                                fontSize = 11.sp,
                                lineHeight = 17.5.sp,
                            ),
                            color = colors.inkSecondary,
                            softWrap = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 2.dp)
                                .testTag("command-detail-output"),
                        )
                    }
                }
            }

            // Single full-width 48dp tonal Copy pill pinned at bottom
            PocketIonSecondaryButton(
                text = if (didCopy) tr("Copied", "已复制") else tr("Copy", "复制"),
                onClick = {
                    if (copyPayload.isNotEmpty()) {
                        clipboard.setText(AnnotatedString(copyPayload))
                        didCopy = true
                    }
                },
                enabled = copyPayload.isNotEmpty(),
                size = PocketIonButtonSize.REGULAR_48,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .testTag("btn-command-detail-copy"),
            )
        }
    }
}
