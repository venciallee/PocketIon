package dev.antigravity.android.ui.chat

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.PocketIonFloatingMenuRow
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

/**
 * Resolves the 7-slot semantic accent for `/` commands and skills per Board 059:
 * `/plan` -> Ion Blue, `/btw` -> Violet, `/review` -> Emerald, `/goal` -> Amber,
 * `/compact` / `/new` -> Neutral, Skills -> Cyan.
 */
private fun slashCommandAccentSlot(command: String, isSkill: Boolean): PocketIonAccentSlot {
    if (isSkill) return PocketIonAccentSlot.CYAN
    return when (command.lowercase()) {
        "/plan", "/model" -> PocketIonAccentSlot.ION_BLUE
        "/btw", "/swarm", "/teamwork", "/boost", "/plugin" -> PocketIonAccentSlot.VIOLET
        "/review", "/learn", "/browser" -> PocketIonAccentSlot.EMERALD
        "/goal", "/schedule", "/automation", "/permissions" -> PocketIonAccentSlot.AMBER
        "/compact", "/clear", "/new" -> PocketIonAccentSlot.NEUTRAL
        else -> PocketIonAccentSlot.ION_BLUE
    }
}

private fun slashOverlayFallbackIcon(command: String, isSkill: Boolean): ImageVector {
    if (isSkill) return SolidGlyphs.Sparkle
    return when (command.lowercase()) {
        "/plan" -> SolidGlyphs.Map
        "/goal" -> SolidGlyphs.Flag
        "/schedule", "/automation" -> SolidGlyphs.Clock
        "/btw" -> SolidGlyphs.Chat
        "/review" -> Icons.Rounded.RateReview
        "/compact" -> Icons.Rounded.Compress
        else -> Icons.Rounded.Terminal
    }
}

/**
 * Board 059 (`059_Android_命令.html`): Categorized Slash Command overlay (`Commands` + `Skills`)
 * docked cleanly above the composer with `/` entered.
 */
@Composable
fun SlashMenuOverlayScreen(
    coordinator: AntigravityCoreCoordinator,
    onSelectCommand: (String) -> Unit,
    onDismiss: () -> Unit,
    includeSideQuestionPreview: Boolean = false,
    showHomeBackdrop: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val isRemoteSession = if (showHomeBackdrop) {
        connectionState.selectedHostScope is dev.antigravity.shared.model.AgentsHostFilterScope.AntigravityCloud
    } else {
        val activeSummary = syncState.summaries.firstOrNull { it.cascadeId == chatState.activeCascadeId }
        coordinator.isSummaryCloudRuntime(chatState.activeCascadeId, activeSummary)
    }
    val liveCommands = if (isRemoteSession || coordinator.isVerificationMode) null else settingsState.liveSlashCommands
    val activeWorkspaceName = remember(syncState.summaries, chatState.activeCascadeId) {
        val summary = syncState.summaries.firstOrNull { it.cascadeId == chatState.activeCascadeId }
        (summary?.workspaceUri?.takeIf { it.isNotBlank() } ?: summary?.projectSlug)
            ?.trimEnd('/', '\\')
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.takeIf { it.isNotBlank() }
    }

    // Feature-flag gated preview entry while keeping `/btw` deferred on live Desktop.
    val actionItems = if (coordinator.isVerificationMode) {
        buildList {
            add("/plan" to tr("Explore first, then draft a reviewable plan", "先探索代码，再起草可审核的实施计划"))
            add("/goal" to tr("Keep working until the goal is verified", "持续推进直到验证达成目标"))
            add("/schedule" to tr("Wake this conversation later", "稍后定时唤醒此会话"))
            add("/automation" to tr("Set up a recurring automation", "设置周期性自动化任务"))
            if (includeSideQuestionPreview) {
                add("/btw" to tr("Side question in a read-only fork", "在只读分支中顺便提问"))
            }
        }
    } else {
        SlashCommandItem.commands(
            isRemoteAgent = isRemoteSession,
            customSkills = coordinator.effectiveCustomSkillsForSlashMenu(),
            isNewConversation = showHomeBackdrop,
            liveCommands = liveCommands,
        ).filterNot { it.isSkillSection }.map { it.command to localizedSlashSummary(it, lang) }
    }
    val skillItems = if (coordinator.isVerificationMode) {
        listOf(
            "/go-testing" to tr("Table-driven tests with -race", "使用 -race 运行表驱动测试"),
            "/api-review" to tr("Check handlers against API rules", "按 API 规范检查接口处理器"),
        )
    } else {
        SlashCommandItem.commands(
            isRemoteAgent = isRemoteSession,
            customSkills = coordinator.effectiveCustomSkillsForSlashMenu(),
            isNewConversation = showHomeBackdrop,
            liveCommands = liveCommands,
        ).filter { it.isSkillSection }.map { it.command to localizedSlashSummary(it, lang) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (showHomeBackdrop) colors.canvasObsidian else Color.Transparent),
    ) {
        if (showHomeBackdrop) {
            AgentsHomeScreen(
                coordinator = coordinator,
                onOpenSidebar = {},
                onOpenConversation = {},
                composerDraftOverride = "/",
                showGreeting = false,
                showNeedsApprovalBanner = false,
                showSearchAction = false,
                showHostChevron = false,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = onDismiss),
        )

        PocketIonSuggestionPanel(
            hint = tr("Commands and skills", "命令与技能"),
            hintTag = "composer-slash-hint",
            tag = "slash-menu-card",
            maxHeight = 460.dp,
            onDismiss = onDismiss,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 196.dp),
        ) {
            itemsIndexed(actionItems) { index, (command, summary) ->
                SlashSuggestionRow(
                    command = command,
                    summary = summary,
                    icon = slashOverlayFallbackIcon(command, isSkill = false),
                    slot = slashCommandAccentSlot(command, isSkill = false),
                    kind = tr("Command", "命令"),
                    isHighlighted = index == 0,
                    onClick = { onSelectCommand(command) },
                    modifier = Modifier.testTag("slash-item-${command.removePrefix("/")}"),
                )
            }
            itemsIndexed(skillItems) { index, (command, summary) ->
                SlashSuggestionRow(
                    command = command,
                    summary = summary,
                    icon = slashOverlayFallbackIcon(command, isSkill = true),
                    slot = PocketIonAccentSlot.CYAN,
                    kind = tr("Skill", "技能"),
                    isHighlighted = actionItems.isEmpty() && index == 0,
                    onClick = { onSelectCommand(command) },
                    modifier = Modifier.testTag("slash-skill-${command.removePrefix("/")}"),
                )
            }
        }
    }
}

/** Wait after the composer gets focus before preloading its popups, so the keyboard animation stays smooth. */
internal const val COMPOSER_PREWARM_DELAY_MS: Long = 350L

/** The keyboard has stopped moving when the page keeps its height for this long. */
internal const val KEYBOARD_REST_MS: Long = 120L

/**
 * The `/` suggestions of Home and of a conversation. It stays open while you type on, also when nothing matches [query].
 * While [isLoading] more skills may come, so an empty list says that instead.
 */
@Composable
fun SlashCommandAutocompletePopup(
    commands: List<SlashCommandItem>,
    onSelectCommand: (SlashCommandItem) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 480.dp,
    /** What is typed after the `/`. */
    query: String = "",
    isLoading: Boolean = false,
    onRetry: (() -> Unit)? = null,
    onTopCommandChanged: ((SlashCommandItem?) -> Unit)? = null,
) {
    val language = LocalAppLanguage.current
    // With a query the order of `SlashCommandItem.filterForDraft` stays: an exact match is ahead of one in a description.
    val orderedCommands = remember(commands, query.isEmpty()) {
        if (query.isNotEmpty()) {
            commands
        } else {
            val (pocketIon, others) = commands.partition { it.isPocketIonSection }
            val (skills, actions) = others.partition { it.isSkillSection }
            actions + skills + pocketIon
        }
    }
    val firstCommand = orderedCommands.firstOrNull()
    LaunchedEffect(firstCommand?.id) {
        onTopCommandChanged?.invoke(firstCommand)
    }

    PocketIonSuggestionPanel(
        hint = tr("Commands and skills", "命令与技能"),
        hintTag = "composer-slash-hint",
        tag = "composer-slash-popup",
        maxHeight = maxHeight,
        onDismiss = onDismiss,
        modifier = modifier,
        trailing = when {
            isLoading -> SuggestionTrailing.Working("composer-slash-loading")
            onRetry != null -> SuggestionTrailing.Retry("composer-slash-retry", onRetry)
            else -> null
        },
        emptyLine = when {
            firstCommand != null -> null
            isLoading -> SuggestionEmptyLine(tr("Loading skills…", "正在加载技能…"), "composer-slash-awaiting")
            else -> SuggestionEmptyLine(UeWords.noMatches(query, language), "composer-slash-empty")
        },
        topRowKey = query to firstCommand?.id,
    ) {
        items(items = orderedCommands, key = { "slash-${it.id}" }) { command ->
            SlashSuggestionRow(
                command = command.command,
                summary = localizedSlashSummary(command, language),
                icon = command.icon.toMaterialIcon(),
                slot = if (command.isPocketIonSection) {
                    PocketIonAccentSlot.NEUTRAL
                } else {
                    slashCommandAccentSlot(command.command, isSkill = command.isSkillSection)
                },
                kind = when {
                    command.isPocketIonSection -> "PocketIon"
                    command.isSkillSection -> tr("Skill", "技能")
                    else -> tr("Command", "命令")
                },
                badge = if (command.requiresPaidPlan) "Pro" else null,
                isHighlighted = command.id == firstCommand?.id,
                onClick = { onSelectCommand(command) },
                modifier = Modifier.testTag("composer-slash-item-${command.command.removePrefix("/")}"),
            )
        }
    }
}

@Composable
private fun SlashSuggestionRow(
    command: String,
    summary: String,
    icon: ImageVector,
    slot: PocketIonAccentSlot,
    kind: String,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
) {
    val colors = LocalPocketIonStyle.current.colors
    PocketIonSuggestionRow(
        title = AnnotatedString(command),
        kind = kind,
        line = summary,
        badge = badge,
        isMono = true,
        isHighlighted = isHighlighted,
        tileColor = slot.androidIconBoxFill(colors),
        onClick = onClick,
        modifier = modifier,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = slot.textColor(colors),
            modifier = Modifier.size(UeSpec.Icon.INLINE.dp),
        )
    }
}

private fun localizedSlashSummary(cmd: SlashCommandItem, lang: AppLanguage): String {
    if (!lang.isChinese) return cmd.summary
    return when (cmd.command.lowercase()) {
        "/plan" -> "先探索代码库，再起草可审查的分步实施计划"
        "/grill-me" -> "逐题访谈对齐需求与设计决策，再开始执行"
        "/goal" -> "持续自主推进与验证，直至完整达成目标"
        "/compact" -> "压缩总结当前对话上下文以释放窗口，可附带后续指令"
        "/schedule" -> "在当前对话内设置一次性定时提醒或周期任务"
        "/browser" -> "调用浏览器子代理浏览网页、排查问题或交互测试"
        "/boost" -> "多代理深度推理与对抗验证，攻克复杂难题"
        "/swarm" -> "并行调度多名具名工作代理与验证者协作完成大任务"
        "/teamwork" -> "组建自主代理团队协同推进大型多阶段项目"
        "/run-workflow" -> "生成并审批 Python 动态编排脚本，并行/流水线执行"
        "/learn" -> "将本次会话的经验与纠偏沉淀为持久化规则和技能"
        "/automation" -> "交互式引导创建跨项目定时循环自动化任务"
        "/plugin" -> "安装、启停、管理或创建扩展插件（技能/规则/MCP）"
        "/new" -> "清空当前会话视图并新建一段全新对话（别名 /clear）"
        "/model" -> "打开模型与思考深度选择器"
        "/permissions" -> "切换当前对话的权限预设（审查/默认/自动/极速）"
        "/generative_ui" -> "在对话内渲染交互式 HTML 图表、架构图与控件"
        "/agy-customizations" -> "查看与编写规则、技能、插件、Hook 与 MCP 配置"
        "/antigravity-guide" -> "内置 Antigravity 2.0 功能与工作流速查指南"
        "/conversations" -> "列出、搜索、重命名、置顶、归档或新建本地会话"
        "/mcp-app-development" -> "构建、打包、主题化与调试交互式 MCP Apps"
        "/migrate-agent-settings" -> "从 Claude Code / Codex / Cursor / Gemini CLI 导入配置"
        "/migrate-workflows" -> "将旧版 Workflows 迁移为现代 Agent Skills"
        "/feedback" -> "在 GitHub 上为 PocketIon 提交问题或建议"
        else -> cmd.summary
    }
}

/**
 * The `@` suggestions of Home and of a conversation: files, conversations, rules, plugins. It stays open while you type
 * on. When the computer can't be searched, one line says so and what the phone has itself stays.
 */
@Composable
fun MentionAutocompletePopup(
    query: String,
    candidates: List<ContextCandidateItem>,
    isCloudSession: Boolean,
    isSearchingHostFiles: Boolean,
    hostSearchUnsupportedMessage: String?,
    hostSearchErrorMessage: String? = null,
    onSelectCandidate: (ContextCandidateItem) -> Unit,
    onDismiss: () -> Unit,
    isGoogleDriveEnabled: Boolean = false,
    onSelectGoogleDrive: (() -> Unit)? = null,
    onRetryHostSearch: (() -> Unit)? = null,
    hostDisplayName: String? = null,
    onTopCandidateChanged: ((ContextCandidateItem?) -> Unit)? = null,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 480.dp,
) {
    val driveRowAction = onSelectGoogleDrive?.takeIf {
        !isCloudSession && isGoogleDriveEnabled && isGoogleDriveQuery(query)
    }
    val orderedCandidates = remember(candidates, query) {
        if (query.isNotBlank()) candidates else MentionContextEngine.orderForBrowse(candidates)
    }
    val firstCandidate = orderedCandidates.firstOrNull()
    LaunchedEffect(firstCandidate?.id) {
        onTopCandidateChanged?.invoke(firstCandidate)
    }

    PocketIonSuggestionPanel(
        hint = if (isCloudSession) {
            tr("Search conversations and rules", "搜索对话和规则")
        } else {
            tr("Search files, conversations, rules, plugins", "搜索文件、对话、规则、插件")
        },
        hintTag = "composer-mention-hint",
        tag = "composer-mention-popup",
        maxHeight = maxHeight,
        onDismiss = onDismiss,
        modifier = modifier,
        trailing = if (isSearchingHostFiles) SuggestionTrailing.Working("composer-mention-loading") else null,
        notice = if (isCloudSession) {
            null
        } else {
            mentionHostNotice(
                hostDisplayName = hostDisplayName,
                unsupportedMessage = hostSearchUnsupportedMessage,
                errorMessage = hostSearchErrorMessage,
                onRetry = onRetryHostSearch.takeIf { !isSearchingHostFiles },
            )
        },
        emptyLine = if (firstCandidate == null && driveRowAction == null) {
            mentionEmptyLine(query.trim(), isCloudSession, isSearchingHostFiles)
        } else {
            null
        },
        topRowKey = query to firstCandidate?.id,
    ) {
        items(items = orderedCandidates, key = { "mention-${it.id}" }) { item ->
            MentionCandidateRow(
                item = item,
                query = query,
                isHighlighted = item.id == firstCandidate?.id,
                onClick = { onSelectCandidate(item) },
            )
        }
        if (driveRowAction != null) {
            item(key = "mention-row-google-drive") {
                MentionGoogleDriveRow(isHighlighted = firstCandidate == null, onClick = driveRowAction)
            }
        }
    }
}

private fun isGoogleDriveQuery(query: String): Boolean {
    val typed = query.trim().lowercase()
    return typed.isEmpty() || "drive".startsWith(typed) || "gdrive".startsWith(typed) || "google drive".contains(typed)
}

@Composable
private fun mentionHostNotice(
    hostDisplayName: String?,
    unsupportedMessage: String?,
    errorMessage: String?,
    onRetry: (() -> Unit)?,
): SuggestionNotice? = MentionContextEngine.formatHostNotice(
    hostDisplayName = hostDisplayName,
    unsupportedMessage = unsupportedMessage,
    errorMessage = errorMessage,
    language = LocalAppLanguage.current,
)?.let { notice ->
    SuggestionNotice(
        message = notice.message,
        tag = if (notice.isUnsupported) "mention-host-unsupported-banner" else "mention-host-error-banner",
        retryTag = "mention-host-retry-button",
        onRetry = onRetry.takeIf { notice.isRetryable },
    )
}

@Composable
private fun mentionEmptyLine(typed: String, isCloudSession: Boolean, isSearching: Boolean): SuggestionEmptyLine {
    if (isSearching) {
        return SuggestionEmptyLine(
            text = tr("Searching workspace files…", "正在搜索主机文件…"),
            tag = "composer-mention-searching",
        )
    }
    val text = when {
        typed.isNotEmpty() -> UeWords.noMatches(typed, LocalAppLanguage.current)
        isCloudSession -> tr("No matching conversations or rules", "未找到匹配的对话或规则")
        else -> tr("No matching files, conversations, rules, or plugins", "未找到匹配的文件、对话、规则或插件")
    }
    return SuggestionEmptyLine(text = text, tag = "composer-mention-empty")
}

private fun buildHighlightedMatchText(
    title: String,
    query: String,
    highlightColor: Color,
): AnnotatedString {
    val trimmedQuery = query.trim()
    if (trimmedQuery.isEmpty()) return AnnotatedString(title)
    val matchIdx = title.indexOf(trimmedQuery, ignoreCase = true)
    if (matchIdx < 0) return AnnotatedString(title)
    return buildAnnotatedString {
        append(title)
        addStyle(
            style = SpanStyle(
                fontWeight = FontWeight.Bold,
                color = highlightColor,
            ),
            start = matchIdx,
            end = (matchIdx + trimmedQuery.length).coerceAtMost(title.length),
        )
    }
}

@Composable
private fun MentionCandidateRow(
    item: ContextCandidateItem,
    query: String,
    isHighlighted: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val isFolder = item.category == ContextCandidateCategory.FOLDER
    val isFileOrFolder = item.category == ContextCandidateCategory.FILES || isFolder
    val title = remember(item.title, query, colors.inkReading) {
        buildHighlightedMatchText(item.title, query, colors.inkReading)
    }
    val now = LocalPageNow.current
    val lang = LocalAppLanguage.current
    PocketIonSuggestionRow(
        title = title,
        kind = mentionKind(item.category),
        line = now.after(item.subtitle, item.updatedAtEpochMs, lang).ifBlank { if (isFolder) tr("Folder", "文件夹") else "" },
        spokenLine = now.spokenAfter(item.subtitle, item.updatedAtEpochMs, lang),
        isMono = isFileOrFolder,
        isHighlighted = isHighlighted,
        onClick = onClick,
        modifier = Modifier.testTag("mention-row-${item.id}"),
    ) {
        if (isFileOrFolder) {
            AntigravityFileIcon(
                path = item.subtitle.ifBlank { item.title },
                isDirectory = isFolder,
                size = UeSpec.Icon.ROW.dp,
                container = AntigravityFileIconContainer.BARE,
            )
        } else {
            val (icon, tint) = when (item.category) {
                ContextCandidateCategory.RULES -> Icons.Rounded.Description to colors.inkSecondary
                ContextCandidateCategory.PLUGINS -> SolidGlyphs.Puzzle to colors.slotCyan
                ContextCandidateCategory.DRIVE -> Icons.Rounded.CloudQueue to colors.slotIonBlue
                else -> Icons.Rounded.ChatBubbleOutline to colors.inkSecondary
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(UeSpec.Icon.INLINE.dp),
            )
        }
    }
}

@Composable
private fun mentionKind(category: ContextCandidateCategory): String = when (category) {
    ContextCandidateCategory.FILES -> tr("File", "文件")
    ContextCandidateCategory.FOLDER -> tr("Folder", "文件夹")
    ContextCandidateCategory.MENTIONS -> tr("Conversation", "对话")
    ContextCandidateCategory.RULES -> tr("Rule", "规则")
    ContextCandidateCategory.PLUGINS, ContextCandidateCategory.DRIVE -> tr("Plugin", "插件")
    ContextCandidateCategory.ACTIONS -> tr("Command", "命令")
    ContextCandidateCategory.SKILLS -> tr("Skill", "技能")
}

/** Only there while the plugin is on. */
@Composable
private fun MentionGoogleDriveRow(isHighlighted: Boolean, onClick: () -> Unit) {
    PocketIonSuggestionRow(
        title = AnnotatedString("Google Drive"),
        kind = tr("Plugin", "插件"),
        line = tr("Search files with @drive: or paste Drive links", "使用 @drive: 搜索文件或粘贴 Drive 链接"),
        isHighlighted = isHighlighted,
        onClick = onClick,
        modifier = Modifier.testTag("mention-row-google-drive"),
    ) {
        Icon(
            imageVector = Icons.Rounded.CloudQueue,
            contentDescription = null,
            tint = LocalPocketIonStyle.current.colors.slotIonBlue,
            modifier = Modifier.size(UeSpec.Icon.INLINE.dp),
        )
    }
}

// =========================================================================
// PocketIon UE v3 Simple — Context-Aware Composer Placeholders, Send Button
// (Tap = Queue, Long-Press = Send Now) & Queued Edit Controls
// =========================================================================

/**
 * Pure, unit-testable context-aware composer placeholder resolver for PocketIon UE v3 Simple
 * (`v2-and-chat`, `v2-and-ask-question`, `v2-and-typing`, `v2-and-chat-offline`, `v2-and-queued-edit`).
 *
 * Resolution precedence:
 * 1. [isEditingQueuedMessage] -> `"Leave empty to unsend…"` / `"留空以撤回…"`
 * 2. [isHostOffline] -> `"Queue for when it’s back"` / `"离线排队，恢复后自动发送"`
 * 3. [isWaitingForQuestion] -> `"Or type your own answer…"` / `"或输入你的回答…"`
 * 4. [isWaitingForApproval] -> `"Or tell the agent what to do instead…"` / `"或者告诉 agent 改做什么…"`
 * 5. [isRunning] -> `"Queue for after this turn…"` / `"本轮结束后发送…"`
 * 6. [isExistingChat] -> `"Reply…"` / `"回复…"`
 * 7. New empty chat -> `"Ask anything…"` / `"输入任何问题…"`
 */
fun resolveComposerPlaceholderText(
    isRunning: Boolean,
    isWaitingForApproval: Boolean = false,
    isWaitingForQuestion: Boolean = false,
    isExistingChat: Boolean = true,
    isHostOffline: Boolean = false,
    isEditingQueuedMessage: Boolean = false,
    language: AppLanguage = AppLanguage.ENGLISH,
): String {
    val zh = language.isChinese
    return when {
        isEditingQueuedMessage -> if (zh) "留空以撤回…" else "Leave empty to unsend…"
        isHostOffline -> if (zh) "离线排队，恢复后自动发送" else "Queue for when it’s back"
        isWaitingForQuestion -> if (zh) "或输入你的回答…" else "Or type your own answer…"
        isWaitingForApproval -> if (zh) "或者告诉 agent 改做什么…" else "Or tell the agent what to do instead…"
        isRunning -> if (zh) "本轮结束后发送…" else "Queue for after this turn…"
        isExistingChat -> if (zh) "回复…" else "Reply…"
        else -> if (zh) "输入任何问题…" else "Ask anything…"
    }
}

/**
 * Composable context-aware composer placeholder resolver reading [LocalAppLanguage].
 *
 * Delegates to [resolveComposerPlaceholderText] so every state maps cleanly to UE v3 Simple copy:
 * - Idle (existing chat): `"Reply…"` / `"回复…"`
 * - Idle (new empty chat): `"Ask anything…"` / `"输入任何问题…"`
 * - Running: `"Queue for after this turn…"` / `"本轮结束后发送…"`
 * - Waiting for approval: `"Or tell the agent what to do instead…"` / `"或者告诉 agent 改做什么…"`
 * - Waiting for agent question: `"Or type your own answer…"` / `"或输入你的回答…"`
 */
@Composable
@ReadOnlyComposable
fun resolveComposerPlaceholder(
    isRunning: Boolean,
    isWaitingForApproval: Boolean = false,
    isWaitingForQuestion: Boolean = false,
    isExistingChat: Boolean = true,
    isHostOffline: Boolean = false,
    isEditingQueuedMessage: Boolean = false,
): String = resolveComposerPlaceholderText(
    isRunning = isRunning,
    isWaitingForApproval = isWaitingForApproval,
    isWaitingForQuestion = isWaitingForQuestion,
    isExistingChat = isExistingChat,
    isHostOffline = isHostOffline,
    isEditingQueuedMessage = isEditingQueuedMessage,
    language = LocalAppLanguage.current,
)

/**
 * PocketIon UE v3 Simple external `48×48dp` composer action button (`v2-and-typing`, `v2-and-queued-edit`):
 * - **Editing queued message (`isEditingQueuedMessage == true`)**: renders `✓` ([Icons.Rounded.Check])
 *   confirm CTA instead of the Send arrow; stays enabled even when the draft is empty so empty + `✓`
 *   unsends the queued bubble in place.
 * - **Running + empty draft**: renders the Stop square (`surfacePopover` + `14dp r4` Coral square).
 * - **Running + non-empty draft** (online, not waiting on approval/question):
 *   - **Tap** queues the message for after this turn ([onQueueSend]).
 *   - **Long-press** opens a clean single-action `"Send now"` (`立即发送`) popover invoking [onSendNow],
 *     replacing the legacy three-item `"Send while running"` menu.
 * - **Idle / waiting for approval or question / offline + non-empty draft**:
 *   - **Tap** invokes [onSend] directly (no long-press menu).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun V3ComposerSendButton(
    hasContent: Boolean,
    isRunning: Boolean,
    isSendBlocked: Boolean = false,
    isWaitingForInput: Boolean = false,
    isHostOffline: Boolean = false,
    isEditingQueuedMessage: Boolean = false,
    onSend: () -> Unit,
    onQueueSend: () -> Unit,
    onSendNow: () -> Unit,
    onConfirmQueuedEdit: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canSendNow = hasContent && !isSendBlocked
    val showStopAction = !isEditingQueuedMessage && !hasContent && isRunning && !isSendBlocked
    val showExternalActionButton = isEditingQueuedMessage || hasContent || showStopAction
    if (!showExternalActionButton) return

    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val view = LocalView.current

    val queuesOnTap = !isEditingQueuedMessage && canSendNow && isRunning && !isWaitingForInput && !isHostOffline
    val canOfferSendNow = queuesOnTap
    var sendNowMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(canOfferSendNow) {
        if (!canOfferSendNow && sendNowMenuExpanded) {
            sendNowMenuExpanded = false
        }
    }

    val actionInteraction = remember { MutableInteractionSource() }
    val actionPressed by actionInteraction.collectIsPressedAsState()
    val actionCornerRadius by animateDpAsState(
        targetValue = if (actionPressed) {
            AntigravityMotion.Composer.AndroidActionPressedRadius
        } else {
            AntigravityMotion.Composer.AndroidActionIdleRadius
        },
        animationSpec = AntigravityMotion.Composer.shapeMorphSpec(style.reducedMotion),
        label = "v3-composer-action-radius",
    )

    val actionShape = RoundedCornerShape(actionCornerRadius)
    val actionEnabled = isEditingQueuedMessage || showStopAction || canSendNow
    val actionBg = when {
        showStopAction -> colors.surfacePopover
        isEditingQueuedMessage || canSendNow -> colors.monochromeCtaBackground
        else -> colors.tonalButtonBackground
    }
    val actionFg = if (isEditingQueuedMessage || canSendNow) {
        colors.monochromeCtaForeground
    } else {
        colors.inkMuted
    }

    val sendNowLabel = tr("Send now", "立即发送")
    val actionContentDescription = when {
        isEditingQueuedMessage && hasContent -> tr("Save edited message", "保存修改")
        isEditingQueuedMessage -> tr("Unsend queued message", "撤回排队消息")
        showStopAction -> tr("Stop agent", "停止代理")
        canOfferSendNow -> tr(
            "Send (queues while the agent runs). Long-press to send now",
            "发送（代理运行时将排队），长按立即发送",
        )
        else -> tr("Send message", "发送消息")
    }
    val actionTestTag = when {
        isEditingQueuedMessage -> "composer-btn-confirm-queued-edit"
        showStopAction -> "composer-btn-stop"
        else -> "composer-btn-send"
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .size(style.metrics.minTouchTarget)
                .clip(actionShape)
                .background(actionBg)
                .let { base ->
                    if (showStopAction) {
                        base.border(BorderStroke(1.dp, colors.cardBorder), actionShape)
                    } else {
                        base
                    }
                }
                .combinedClickable(
                    enabled = actionEnabled,
                    interactionSource = actionInteraction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = actionContentDescription,
                    onLongClickLabel = if (canOfferSendNow) sendNowLabel else null,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        when {
                            isEditingQueuedMessage -> onConfirmQueuedEdit()
                            showStopAction -> onStop()
                            queuesOnTap -> onQueueSend()
                            canSendNow -> onSend()
                        }
                    },
                    onLongClick = if (canOfferSendNow) {
                        {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            sendNowMenuExpanded = true
                        }
                    } else {
                        null
                    },
                )
                .semantics {
                    contentDescription = actionContentDescription
                    if (canOfferSendNow) {
                        customActions = listOf(
                            CustomAccessibilityAction(label = sendNowLabel) {
                                sendNowMenuExpanded = false
                                onSendNow()
                                true
                            },
                        )
                    }
                }
                .testTag(actionTestTag),
            contentAlignment = Alignment.Center,
        ) {
            when {
                showStopAction -> {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(RoundedCornerShape(style.radii.xs4))
                            .background(colors.slotCoral),
                    )
                }

                isEditingQueuedMessage -> {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = actionFg,
                        modifier = Modifier.size(20.dp),
                    )
                }

                else -> {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = null,
                        tint = actionFg,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // UE v3 Simple: single-option long-press "Send now" menu while agent is running
        DropdownMenu(
            expanded = sendNowMenuExpanded && canOfferSendNow,
            onDismissRequest = { sendNowMenuExpanded = false },
            shape = RoundedCornerShape(style.radii.lg16),
            containerColor = colors.surfaceMenu,
            border = BorderStroke(1.dp, colors.cardBorder),
            shadowElevation = 8.dp,
            modifier = Modifier
                .widthIn(min = 168.dp)
                .testTag("composer-send-now-menu"),
        ) {
            PocketIonFloatingMenuRow(
                title = sendNowLabel,
                leadingIcon = Icons.Rounded.Bolt,
                onClick = {
                    sendNowMenuExpanded = false
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onSendNow()
                },
                modifier = Modifier.testTag("composer-send-now-action"),
            )
        }
    }
}

/**
 * PocketIon UE v3 Simple inline header bar rendered at the top of the composer while editing
 * a queued message in place (`v2-and-queued-edit`): pencil icon + `"Editing queued message"` + `✕` cancel.
 */
@Composable
fun V3EditingQueuedMessageBar(
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val cancelLabel = tr("Cancel editing", "取消编辑")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 40.dp)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp)
            .testTag("composer-editing-queued-bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = LineGlyphs.Edit,
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = tr("Editing queued message", "正在编辑排队消息"),
            style = style.typography.secondary.copy(fontSize = 14.sp),
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = cancelLabel,
                    onClick = onCancel,
                )
                .semantics { contentDescription = cancelLabel }
                .testTag("composer-editing-queued-cancel"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
