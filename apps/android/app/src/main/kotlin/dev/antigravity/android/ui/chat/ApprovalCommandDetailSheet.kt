package dev.antigravity.android.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.PocketIonApprovalActionBar
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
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
 * for Boards 054, 055, and 056. Never fabricates telemetry or counts.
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
    val reason: String?,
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
)

/**
 * Board 056 — Command Detail Bottom Sheet:
 * Full highlighted command box (`⤢ N lines` + Copy), segmented Host/cwd/shell + Agent task rows,
 * factual `"Why it needs you"` risk findings, optional scoped allow / deny-with-feedback controls,
 * and sticky 48dp monochrome `Deny` + biometric `Allow` footer.
 */
@Composable
internal fun ApprovalCommandDetailBottomSheet(
    preview: ApprovalCommandDetailPreview,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val clipboard = LocalClipboardManager.current

    var didCopy by remember(preview.detail) { mutableStateOf(false) }
    var expandFullHeight by remember(preview.detail) { mutableStateOf(false) }
    var showMoreOptions by remember(preview.detail) { mutableStateOf(false) }
    var denyFeedbackText by remember(preview.detail) { mutableStateOf("") }

    LaunchedEffect(didCopy) {
        if (didCopy) {
            delay(1_500L)
            didCopy = false
        }
    }

    val lineCount = remember(preview.detail) {
        preview.detail.trimEnd('\n').lines().size.coerceAtLeast(1)
    }
    val riskFindings = remember(preview.detail) { CommandRiskAnalyzer.analyze(preview.detail) }
    val highlightedCommand = remember(preview.detail, colors) {
        CommandRiskAnalyzer.buildHighlightedCommand(preview.detail, colors)
    }
    val moreChevronRotation by animateFloatAsState(
        targetValue = if (showMoreOptions) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
        label = "approval-detail-more-chevron",
    )

    val hasFooterActions = preview.onAllowOnce != null || preview.onDeny != null
    val hasExtraApprovalChoices = (preview.supportsScopedAllow && (preview.onAllowInConversation != null || preview.onAlwaysAllow != null)) ||
        (preview.supportsDenyFeedback && preview.onDenyWithFeedback != null)

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        scrimTestTag = "approval-command-sheet-scrim",
        containerColor = colors.surfaceSheetContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("approval-command-detail-sheet"),
        ) {
            // Sheet Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketIonLeadingIconBox(
                    icon = Icons.Rounded.Terminal,
                    slot = PocketIonAccentSlot.AMBER,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = preview.title,
                        style = style.typography.titleMedium.copy(fontSize = 16.sp),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = tr(
                            "$lineCount ${if (lineCount == 1) "line" else "lines"} · Review before running",
                            "共 $lineCount 行 · 执行前请仔细核对",
                        ),
                        style = style.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Scrollable Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = if (hasFooterActions) 14.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Command code box (r14, #0B0C0E) with inline risk highlights + Copy + line count
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCodeBlock,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = preview.shellLabel?.takeIf { it.isNotBlank() } ?: "sh",
                                style = style.typography.mono.copy(fontSize = 11.5.sp),
                                color = colors.inkMuted,
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            if (lineCount > 6) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.surfaceWell,
                                    border = BorderStroke(1.dp, colors.cardBorder),
                                    modifier = Modifier.clickable(role = Role.Button) {
                                        expandFullHeight = !expandFullHeight
                                    },
                                ) {
                                    Text(
                                        text = if (expandFullHeight) {
                                            tr("Compact", "收起高度")
                                        } else {
                                            tr("$lineCount lines", "$lineCount 行")
                                        },
                                        style = style.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = colors.inkSecondary,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = colors.surfaceWell,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier.clickable(role = Role.Button) {
                                    clipboard.setText(AnnotatedString(preview.detail))
                                    didCopy = true
                                },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                        contentDescription = tr("Copy command", "复制命令"),
                                        tint = if (didCopy) colors.statusDone else colors.inkSecondary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = if (didCopy) tr("Copied", "已复制") else tr("Copy", "复制"),
                                        style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = if (didCopy) colors.statusDone else colors.inkReading,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
                        SelectionContainer {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (expandFullHeight) {
                                            Modifier
                                        } else {
                                            Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())
                                        },
                                    )
                                    .padding(14.dp),
                            ) {
                                Text(
                                    text = highlightedCommand,
                                    style = style.typography.mono.copy(
                                        fontSize = 12.5.sp,
                                        lineHeight = 19.sp,
                                    ),
                                    color = colors.inkReading,
                                )
                            }
                        }
                    }
                }

                // Segmented Host / Working Directory & Agent Task Context rows (Board 056)
                val hasHostMeta = !preview.hostLabel.isNullOrBlank() || !preview.cwd.isNullOrBlank()
                val hasTaskMeta = !preview.taskContextTitle.isNullOrBlank()
                if (hasHostMeta || hasTaskMeta) {
                    PocketIonSegmentedGroup {
                        if (hasHostMeta) {
                            PocketIonListRow(
                                title = preview.hostLabel?.takeIf { it.isNotBlank() } ?: tr("Paired host", "已配对主机"),
                                subtitle = preview.cwd?.takeIf { it.isNotBlank() },
                                trailingValue = preview.shellLabel?.takeIf { it.isNotBlank() },
                                segmentPosition = if (hasTaskMeta) PocketIonSegmentedPosition.TOP else PocketIonSegmentedPosition.SINGLE,
                                containerColor = colors.surfaceElevated,
                                leadingContent = {
                                    PocketIonLeadingIconBox(
                                        icon = Icons.Rounded.Computer,
                                        slot = PocketIonAccentSlot.ION_BLUE,
                                    )
                                },
                            )
                        }
                        if (hasTaskMeta) {
                            PocketIonListRow(
                                title = preview.taskContextTitle.orEmpty(),
                                subtitle = preview.taskContextSubtitle,
                                segmentPosition = if (hasHostMeta) PocketIonSegmentedPosition.BOTTOM else PocketIonSegmentedPosition.SINGLE,
                                containerColor = colors.surfaceElevated,
                                leadingContent = {
                                    PocketIonLeadingIconBox(
                                        icon = Icons.Rounded.AutoAwesome,
                                        slot = PocketIonAccentSlot.VIOLET,
                                    )
                                },
                            )
                        }
                    }
                }

                // "Why it needs you" factual risk rows (Board 056 — never fabricates metrics)
                val reasonText = preview.reason?.trim()?.takeIf { it.isNotEmpty() }
                if (riskFindings.isNotEmpty() || reasonText != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = tr("WHY IT NEEDS YOU", "需要你确认的原因"),
                            style = style.typography.sectionCaption,
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        PocketIonSegmentedGroup {
                            val totalRows = riskFindings.size + if (reasonText != null) 1 else 0
                            var currentRow = 0
                            riskFindings.forEach { finding ->
                                val pos = segmentedPositionFor(currentRow, totalRows)
                                currentRow += 1
                                PocketIonListRow(
                                    title = tr(finding.titleEn, finding.titleZh),
                                    subtitle = tr(finding.detailEn, finding.detailZh),
                                    trailingValue = finding.token,
                                    segmentPosition = pos,
                                    containerColor = colors.surfaceElevated,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.Rounded.WarningAmber,
                                            slot = if (finding.isHighRisk) PocketIonAccentSlot.CORAL else PocketIonAccentSlot.AMBER,
                                        )
                                    },
                                )
                            }
                            if (reasonText != null) {
                                val pos = segmentedPositionFor(currentRow, totalRows)
                                PocketIonListRow(
                                    title = tr("Policy check", "权限策略提示"),
                                    subtitle = reasonText,
                                    segmentPosition = pos,
                                    containerColor = colors.surfaceElevated,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.Rounded.Shield,
                                            slot = PocketIonAccentSlot.AMBER,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                // Scope note
                val effectiveScopeNote = preview.scopeNote?.takeIf { it.isNotBlank() }
                    ?: tr(
                        "Allowing runs this request once on the paired host. You can deny at any time.",
                        "允许后将在已配对主机上执行一次该操作，你随时可以拒绝。",
                    )
                Text(
                    text = effectiveScopeNote,
                    style = style.typography.bodySmall,
                    color = colors.inkMuted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                // Expandable Scoped Allow & Deny with Feedback (keeps primary card clean)
                if (hasExtraApprovalChoices) {
                    Surface(
                        shape = RoundedCornerShape(style.radii.card),
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable(role = Role.Button) { showMoreOptions = !showMoreOptions }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = tr("More approval options", "更多审批选项"),
                                    style = style.typography.titleSmall.copy(fontSize = 14.sp),
                                    color = colors.inkReading,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .rotate(moreChevronRotation),
                                )
                            }
                            AnimatedVisibility(
                                visible = showMoreOptions,
                                enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
                                exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp)
                                        .padding(bottom = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
                                    if (preview.supportsScopedAllow && preview.onAllowInConversation != null) {
                                        PocketIonSecondaryButton(
                                            text = tr("Allow in this conversation", "在当前对话中允许"),
                                            onClick = {
                                                onDismiss()
                                                preview.onAllowInConversation.invoke()
                                            },
                                            size = PocketIonButtonSize.SMALL_40,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    if (preview.supportsScopedAllow && preview.onAlwaysAllow != null) {
                                        PocketIonSecondaryButton(
                                            text = tr("Always allow", "始终允许"),
                                            onClick = {
                                                onDismiss()
                                                preview.onAlwaysAllow.invoke()
                                            },
                                            size = PocketIonButtonSize.SMALL_40,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    if (preview.supportsDenyFeedback && preview.onDenyWithFeedback != null) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = colors.surfaceObsidian,
                                            border = BorderStroke(1.dp, colors.cardBorder),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                BasicTextField(
                                                    value = denyFeedbackText,
                                                    onValueChange = { denyFeedbackText = it },
                                                    textStyle = style.typography.secondary.copy(color = colors.inkReading),
                                                    cursorBrush = SolidColor(colors.inkReading),
                                                    maxLines = 2,
                                                    modifier = Modifier.weight(1f),
                                                    decorationBox = { inner ->
                                                        if (denyFeedbackText.isEmpty()) {
                                                            Text(
                                                                text = tr("Deny with a note for the agent…", "输入拒绝原因发给 Agent…"),
                                                                style = style.typography.secondary,
                                                                color = colors.inkMuted,
                                                            )
                                                        }
                                                        inner()
                                                    },
                                                )
                                                PocketIonPrimaryButton(
                                                    text = tr("Send", "发送"),
                                                    onClick = {
                                                        val feedback = denyFeedbackText.trim()
                                                        if (feedback.isNotEmpty()) {
                                                            onDismiss()
                                                            preview.onDenyWithFeedback.invoke(feedback)
                                                        }
                                                    },
                                                    enabled = denyFeedbackText.isNotBlank(),
                                                    size = PocketIonButtonSize.SMALL_40,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Sticky Monochrome Deny + Biometric Allow Action Bar (Board 056)
            if (hasFooterActions) {
                HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
                PocketIonApprovalActionBar(
                    denyText = tr("Deny", "拒绝"),
                    allowText = preview.allowLabel ?: tr("Allow", "允许"),
                    onDeny = {
                        onDismiss()
                        preview.onDeny?.invoke()
                    },
                    onAllow = {
                        onDismiss()
                        preview.onAllowOnce?.invoke()
                    },
                    allowIcon = if (preview.requiresBiometric) Icons.Rounded.Fingerprint else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

private fun segmentedPositionFor(index: Int, total: Int): PocketIonSegmentedPosition = when {
    total <= 1 -> PocketIonSegmentedPosition.SINGLE
    index == 0 -> PocketIonSegmentedPosition.TOP
    index == total - 1 -> PocketIonSegmentedPosition.BOTTOM
    else -> PocketIonSegmentedPosition.MIDDLE
}
