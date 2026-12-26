package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.UeTime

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
 * A command that ran, in full (`v2-and-command-detail`): how it ended under its title, every line of it and of its output,
 * and Copy beside the title. Nothing is approved here.
 */
@Composable
internal fun ApprovalCommandDetailBottomSheet(
    preview: ApprovalCommandDetailPreview,
    onDismiss: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val copied = rememberCopiedMark()
    val command = preview.detail.trimEnd('\n', '\r')
    val output = preview.output.orEmpty().trimEnd('\n', '\r')
    val lines = remember(output) { RunCommandPayload.splitOutputLines(output) }
    val everything = listOf(command, output).filter { it.isNotEmpty() }.joinToString("\n\n")
    val isCopied = copied.key == everything

    PocketIonModalSheet(
        kind = SheetKind.Form,
        header = SheetHeader.Title(
            title = preview.title.ifBlank { language.t("Command", "命令") },
            subtitle = preview.howItEnded(language),
        ),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("approval-command-detail-sheet"),
        action = SheetAction(
            text = if (isCopied) language.t("Copied", "已复制") else language.t("Copy", "复制"),
            enabled = everything.isNotEmpty(),
            icon = if (isCopied) LineGlyphs.Tick else LineGlyphs.Copy,
            onClick = { copied.copy(everything, everything) },
        ),
        tags = SheetTags(action = "btn-command-detail-copy"),
    ) {
        section(title = language.t("Command", "命令")) {
            item(key = "command") { CommandText(preview.detail, Modifier.testTag("command-detail-code-well")) }
        }
        section(title = language.t("Output", "输出"), isOneText = true) {
            items(lines.withIndex().toList(), key = { it.index }) { (index, line) ->
                OutputLine(line, isFirst = index == 0, isLast = index == lines.lastIndex)
            }
        }
    }
}

/** The computer's own text comes first. */
private fun ApprovalCommandDetailPreview.howItEnded(language: AppLanguage): String? {
    val duration = durationLabel?.trim()?.takeIf { it.isNotEmpty() } ?: UeTime.tookOrNull(durationMs?.toLong(), language)
    val failed = exitCode?.takeIf { it != 0 }
    return when {
        isRunning -> language.t("Running…", "运行中…")
        duration != null && failed != null -> language.t("Finished in $duration · exit $failed", "用时 $duration · 退出码 $failed")
        duration != null -> language.t("Finished in $duration", "用时 $duration")
        failed != null -> language.t("Exit $failed", "退出码 $failed")
        else -> null
    }
}

@Composable
private fun CommandText(command: String, modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    SelectionContainer {
        Text(
            text = command,
            style = style.typography.mono,
            color = style.colors.inkReading,
            modifier = Modifier.fillMaxWidth().padding(style.spacing.s16).then(modifier),
        )
    }
}

@Composable
private fun OutputLine(line: String, isFirst: Boolean, isLast: Boolean) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    SelectionContainer {
        Text(
            text = line.ifEmpty { " " },
            style = style.typography.mono12,
            color = style.colors.inkSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16)
                .padding(top = if (isFirst) spacing.s16 else spacing.s2, bottom = if (isLast) spacing.s16 else 0.dp)
                .testTag("command-detail-output"),
        )
    }
}
