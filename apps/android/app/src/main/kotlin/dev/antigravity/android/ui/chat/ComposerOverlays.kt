package dev.antigravity.android.ui.chat

import android.content.res.Configuration
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.AntigravityMaterialElevatedPopupSurface
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonFloatingMenuRow
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.MentionBrowseCategory
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.SlashCommandItem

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
    if (isSkill) return Icons.Rounded.AutoAwesome
    return when (command.lowercase()) {
        "/plan" -> Icons.Rounded.Map
        "/goal" -> Icons.Rounded.Flag
        "/schedule", "/automation" -> Icons.Rounded.Schedule
        "/btw" -> Icons.Rounded.ChatBubbleOutline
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

    val highlightWash = colors.inkReading.copy(alpha = if (colors.isDark) 0.08f else 0.06f)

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

        AntigravityMaterialElevatedPopupSurface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, bottom = 196.dp)
                .fillMaxWidth()
                .testTag("slash-menu-card"),
            cornerRadius = style.radii.lg16,
            containerColor = colors.surfacePopover,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (coordinator.isVerificationMode) {
                            Modifier
                        } else {
                            Modifier
                                .heightIn(max = 460.dp)
                                .verticalScroll(rememberScrollState())
                        },
                    )
                    .padding(vertical = 8.dp),
            ) {
                SlashSectionHeader(title = tr("Commands", "命令"))

                actionItems.forEachIndexed { idx, (cmd, desc) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .background(if (idx == 0) highlightWash else Color.Transparent)
                            .clickable { onSelectCommand(cmd) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("slash-item-${cmd.removePrefix("/")}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        PocketIonLeadingIconBox(
                            icon = slashOverlayFallbackIcon(cmd, isSkill = false),
                            slot = slashCommandAccentSlot(cmd, isSkill = false),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = cmd,
                                style = style.typography.rowTitle.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colors.inkReading,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = desc,
                                style = style.typography.secondary,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (skillItems.isNotEmpty()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = colors.subtleDivider,
                    )

                    SlashSectionHeader(
                        title = if (!activeWorkspaceName.isNullOrBlank()) {
                            tr("Skills · $activeWorkspaceName", "技能 · $activeWorkspaceName")
                        } else {
                            tr("Skills", "技能")
                        },
                    )

                    skillItems.forEach { (cmd, desc) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .clickable { onSelectCommand(cmd) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("slash-skill-${cmd.removePrefix("/")}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            PocketIonLeadingIconBox(
                                icon = slashOverlayFallbackIcon(cmd, isSkill = true),
                                slot = PocketIonAccentSlot.CYAN,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = cmd,
                                    style = style.typography.rowTitle.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = colors.inkReading,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = desc,
                                    style = style.typography.secondary,
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Board 059 (`059_Android_命令.html`): Floating, categorized `/` Slash Command & Skill
 * autocomplete card shared across Android `AgentsHomeScreen` and `CascadeChatScreen`.
 *
 * - `r16` `surfacePopover` container with zero noisy top chrome bar
 * - Lightweight `Commands` and `Skills · <project>` section headers
 * - `56dp` rows with `40×40dp r12` 7-slot semantic [PocketIonLeadingIconBox], `15sp` mono command,
 *   and `13sp` secondary subtitle.
 */
@Composable
fun SlashCommandAutocompletePopup(
    commands: List<SlashCommandItem>,
    onSelectCommand: (SlashCommandItem) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 308.dp,
    projectName: String? = null,
) {
    if (commands.isEmpty()) return
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val actionCommands = remember(commands) { commands.filterNot { it.isSkillSection || it.isPocketIonSection } }
    val skillCommands = remember(commands) { commands.filter { it.isSkillSection } }
    val pocketIonCommands = remember(commands) { commands.filter { it.isPocketIonSection } }
    val firstCommandId = actionCommands.firstOrNull()?.id ?: skillCommands.firstOrNull()?.id ?: pocketIonCommands.firstOrNull()?.id
    @Suppress("UNUSED_VARIABLE")
    val dismissCallback = onDismiss

    AntigravityMaterialElevatedPopupSurface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("composer-slash-popup"),
        cornerRadius = style.radii.lg16,
        containerColor = colors.surfacePopover,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp, max = maxHeight),
            contentPadding = PaddingValues(vertical = 6.dp),
        ) {
            if (actionCommands.isNotEmpty()) {
                item(key = "slash-section-actions") {
                    SlashSectionHeader(title = tr("Commands", "命令"))
                }
                items(
                    items = actionCommands,
                    key = { "action-${it.id}" },
                ) { cmd ->
                    SlashCommandAutocompleteRow(
                        cmd = cmd,
                        isHighlighted = cmd.id == firstCommandId,
                        lang = lang,
                        onClick = { onSelectCommand(cmd) },
                    )
                }
            }

            if (skillCommands.isNotEmpty()) {
                if (actionCommands.isNotEmpty()) {
                    item(key = "slash-section-divider") {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            color = colors.subtleDivider,
                        )
                    }
                }
                item(key = "slash-section-skills") {
                    SlashSectionHeader(
                        title = if (!projectName.isNullOrBlank()) {
                            tr("Skills · $projectName", "技能 · $projectName")
                        } else {
                            tr("Skills", "技能")
                        },
                    )
                }
                items(
                    items = skillCommands,
                    key = { "skill-${it.id}" },
                ) { cmd ->
                    SlashCommandAutocompleteRow(
                        cmd = cmd,
                        isHighlighted = cmd.id == firstCommandId,
                        lang = lang,
                        onClick = { onSelectCommand(cmd) },
                    )
                }
            }

            if (pocketIonCommands.isNotEmpty()) {
                if (actionCommands.isNotEmpty() || skillCommands.isNotEmpty()) {
                    item(key = "slash-section-pocketion-divider") {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            color = colors.subtleDivider,
                        )
                    }
                }
                item(key = "slash-section-pocketion") {
                    SlashSectionHeader(
                        title = tr("PocketIon · Not sent to the agent", "PocketIon · 不会发送给代理"),
                    )
                }
                items(
                    items = pocketIonCommands,
                    key = { "pocketion-${it.id}" },
                ) { cmd ->
                    SlashCommandAutocompleteRow(
                        cmd = cmd,
                        isHighlighted = cmd.id == firstCommandId,
                        lang = lang,
                        onClick = { onSelectCommand(cmd) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SlashSectionHeader(title: String) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Text(
        text = title,
        style = style.typography.secondary.copy(
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        color = colors.inkSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun SlashCommandAutocompleteRow(
    cmd: SlashCommandItem,
    isHighlighted: Boolean,
    lang: AppLanguage,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val slot = slashCommandAccentSlot(cmd.command, isSkill = cmd.isSkillSection)
    val highlightWash = colors.inkReading.copy(alpha = if (colors.isDark) 0.08f else 0.06f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .background(if (isHighlighted) highlightWash else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("composer-slash-item-${cmd.command.removePrefix("/")}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PocketIonLeadingIconBox(
            icon = cmd.icon.toMaterialIcon(),
            slot = slot,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = cmd.command,
                    style = style.typography.rowTitle.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (cmd.requiresPaidPlan) {
                    Surface(
                        shape = CircleShape,
                        color = colors.slotIonBlue.copy(alpha = 0.16f),
                    ) {
                        Text(
                            text = "Pro",
                            style = style.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.slotIonBlueText,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                        )
                    }
                } else if (!cmd.scopeLabel.isNullOrBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceWell,
                    ) {
                        Text(
                            text = localizedScopeLabel(cmd.scopeLabel.orEmpty(), lang),
                            style = style.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                        )
                    }
                }
            }

            Text(
                text = localizedSlashSummary(cmd, lang),
                style = style.typography.secondary,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun localizedScopeLabel(scope: String, lang: AppLanguage): String = when (scope.lowercase()) {
    "workspace", "project" -> if (lang.isChinese) "项目" else "Project"
    "global" -> if (lang.isChinese) "全局" else "Global"
    "plugin" -> if (lang.isChinese) "插件" else "Plugin"
    "built-in" -> if (lang.isChinese) "内置" else "Built-in"
    else -> scope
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
 * Board 058 (`058_Android_文件提及.html`): Floating, categorized `@` Mention Context autocomplete
 * card shared across Android `AgentsHomeScreen` and `CascadeChatScreen`.
 *
 * - `r16` `surfacePopover` container with clean header (`Files matching “query”`, optional
 *   `↑↓ · return` hint ONLY when a hardware keyboard is attached)
 * - `56dp` rows with `40×40dp r12` MIT [AntigravityFileIcon] (`ANDROID_ROW_BOX`) or 7-slot
 *   [PocketIonLeadingIconBox], bolded query match highlight, `13sp` directory path subtitle,
 *   first-row selection wash, and trailing chevron on folders.
 */
@Composable
fun MentionAutocompletePopup(
    query: String,
    candidates: List<ContextCandidateItem>,
    isCloudSession: Boolean,
    isSearchingHostFiles: Boolean,
    hostSearchUnsupportedMessage: String?,
    hostSearchErrorMessage: String? = null,
    activeBrowseFilter: MentionBrowseCategory?,
    onSelectBrowseFilter: (MentionBrowseCategory?) -> Unit,
    onSelectCandidate: (ContextCandidateItem) -> Unit,
    onDismiss: () -> Unit,
    isGoogleDriveEnabled: Boolean = false,
    onSelectGoogleDrive: (() -> Unit)? = null,
    onRetryHostSearch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 308.dp,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val hasHardwareKeyboard = LocalConfiguration.current.keyboard != Configuration.KEYBOARD_NOKEYS
    @Suppress("UNUSED_VARIABLE")
    val dismissCallback = onDismiss

    val browseCategories = remember(isCloudSession) {
        MentionContextEngine.browseCategories(isCloudSession)
    }
    val showsGoogleDriveRow = remember(isCloudSession, isGoogleDriveEnabled, onSelectGoogleDrive, query, activeBrowseFilter) {
        if (isCloudSession || !isGoogleDriveEnabled || onSelectGoogleDrive == null) {
            false
        } else {
            val q = query.trim().lowercase()
            if (q.isNotEmpty()) {
                "drive".startsWith(q) || "gdrive".startsWith(q) || "google drive".contains(q)
            } else {
                activeBrowseFilter == null || activeBrowseFilter == MentionBrowseCategory.PLUGINS
            }
        }
    }
    val recentFiles = remember(candidates) {
        candidates.filter {
            it.isRecent && (it.category == ContextCandidateCategory.FILES || it.category == ContextCandidateCategory.FOLDER)
        }
    }
    val otherFiles = remember(candidates) {
        candidates.filter {
            !it.isRecent && (it.category == ContextCandidateCategory.FILES || it.category == ContextCandidateCategory.FOLDER)
        }
    }
    val rules = remember(candidates) {
        candidates.filter { it.category == ContextCandidateCategory.RULES }
    }
    val conversations = remember(candidates) {
        candidates.filter { it.category == ContextCandidateCategory.MENTIONS }
    }
    val plugins = remember(candidates) {
        candidates.filter { it.category == ContextCandidateCategory.PLUGINS }
    }
    val firstCandidateId = remember(recentFiles, otherFiles, rules, conversations, plugins) {
        recentFiles.firstOrNull()?.id
            ?: otherFiles.firstOrNull()?.id
            ?: rules.firstOrNull()?.id
            ?: conversations.firstOrNull()?.id
            ?: plugins.firstOrNull()?.id
    }

    val headerLabel = when {
        query.isNotBlank() && isCloudSession -> tr("Matching “$query”", "匹配 “$query”")
        query.isNotBlank() -> tr("Files matching “$query”", "匹配 “$query” 的文件")
        isCloudSession -> tr("Mention (Cloud)", "引用上下文（云端）")
        else -> tr("Mention context", "引用上下文")
    }

    AntigravityMaterialElevatedPopupSurface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("composer-mention-popup"),
        cornerRadius = style.radii.lg16,
        containerColor = colors.surfacePopover,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Board 058 streamlined header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = headerLabel,
                    style = style.typography.secondary.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isSearchingHostFiles) {
                    PocketIonBrandRingSpinner(size = 12.dp)
                }
                Spacer(modifier = Modifier.weight(1f))
                if (hasHardwareKeyboard) {
                    Text(
                        text = "↑↓ · return",
                        style = style.typography.mono12.copy(fontSize = 11.5.sp),
                        color = colors.inkMuted,
                    )
                }
            }

            // Browse category filter pills (shown when bare `@` is typed)
            if (query.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MentionBrowseFilterChip(
                        label = tr("All", "全部"),
                        selected = activeBrowseFilter == null,
                        onClick = { onSelectBrowseFilter(null) },
                        testTag = "mention-filter-all",
                    )
                    for (cat in browseCategories) {
                        MentionBrowseFilterChip(
                            label = when (cat) {
                                MentionBrowseCategory.RULES -> tr("Rules", "规则")
                                MentionBrowseCategory.CONVERSATIONS -> tr("Conversations", "对话")
                                MentionBrowseCategory.PLUGINS -> tr("Plugins", "插件")
                            },
                            selected = activeBrowseFilter == cat,
                            onClick = { onSelectBrowseFilter(if (activeBrowseFilter == cat) null else cat) },
                            testTag = "mention-filter-${cat.name.lowercase()}",
                        )
                    }
                }
            }

            val hostBannerMessage = hostSearchUnsupportedMessage?.takeIf { it.isNotBlank() }
                ?: hostSearchErrorMessage?.takeIf { it.isNotBlank() }
            val hostBannerTag = if (!hostSearchUnsupportedMessage.isNullOrBlank()) {
                "mention-host-unsupported-banner"
            } else {
                "mention-host-error-banner"
            }
            if (!hostBannerMessage.isNullOrBlank() && !isCloudSession) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.slotAmber.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag(hostBannerTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = colors.slotAmber,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = hostBannerMessage,
                        style = style.typography.labelMedium,
                        color = colors.inkReading,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (hostBannerTag == "mention-host-error-banner" &&
                        onRetryHostSearch != null &&
                        !isSearchingHostFiles
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = colors.slotIonBlue.copy(alpha = 0.14f),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRetryHostSearch)
                                .testTag("mention-host-retry-button"),
                        ) {
                            Text(
                                text = tr("Retry", "重试"),
                                style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.slotIonBlueText,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            if (candidates.isEmpty() && !showsGoogleDriveRow) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = when {
                            isSearchingHostFiles -> tr("Searching workspace files…", "正在搜索主机文件…")
                            isCloudSession -> tr(
                                "No matching rules or conversations. Cloud sessions support Rules and Conversations only.",
                                "未找到匹配的规则或对话。云端对话仅支持引用规则与对话。",
                            )
                            else -> tr(
                                "No matching files, rules, conversations, or plugins.",
                                "未找到匹配的文件、规则、对话或插件。",
                            )
                        },
                        style = style.typography.secondary,
                        color = colors.inkMuted,
                    )
                }
            } else {
                val listState = rememberLazyListState()
                val topCandidateKey = firstCandidateId.orEmpty()
                LaunchedEffect(query, activeBrowseFilter, topCandidateKey) {
                    listState.scrollToItem(0)
                }
                val showFileSectionHeaders = query.isEmpty() && (recentFiles.isNotEmpty() || rules.isNotEmpty() || conversations.isNotEmpty() || plugins.isNotEmpty())
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxHeight),
                    contentPadding = PaddingValues(bottom = 6.dp),
                ) {
                    if (recentFiles.isNotEmpty()) {
                        if (showFileSectionHeaders) {
                            item(key = "mention-sec-recent") {
                                MentionSectionHeader(tr("Recently opened", "最近打开"))
                            }
                        }
                        itemsIndexed(recentFiles, key = { _, it -> "recent-${it.id}" }) { _, item ->
                            MentionCandidateRow(
                                item = item,
                                query = query,
                                isHighlighted = item.id == firstCandidateId,
                                onClick = { onSelectCandidate(item) },
                            )
                        }
                    }
                    if (otherFiles.isNotEmpty()) {
                        if (showFileSectionHeaders) {
                            item(key = "mention-sec-files") {
                                MentionSectionHeader(tr("Files", "文件"))
                            }
                        }
                        itemsIndexed(otherFiles, key = { _, it -> "file-${it.id}" }) { _, item ->
                            MentionCandidateRow(
                                item = item,
                                query = query,
                                isHighlighted = item.id == firstCandidateId,
                                onClick = { onSelectCandidate(item) },
                            )
                        }
                    }
                    if (rules.isNotEmpty()) {
                        item(key = "mention-sec-rules") {
                            MentionSectionHeader(tr("Rules", "规则"))
                        }
                        items(rules, key = { "rule-${it.id}" }) { item ->
                            MentionCandidateRow(
                                item = item,
                                query = query,
                                isHighlighted = item.id == firstCandidateId,
                                onClick = { onSelectCandidate(item) },
                            )
                        }
                    }
                    if (conversations.isNotEmpty()) {
                        item(key = "mention-sec-convs") {
                            MentionSectionHeader(tr("Conversations", "对话"))
                        }
                        items(conversations, key = { "conv-${it.id}" }) { item ->
                            MentionCandidateRow(
                                item = item,
                                query = query,
                                isHighlighted = item.id == firstCandidateId,
                                onClick = { onSelectCandidate(item) },
                            )
                        }
                    }
                    if (plugins.isNotEmpty()) {
                        item(key = "mention-sec-plugins") {
                            MentionSectionHeader(tr("Plugins", "插件"))
                        }
                        items(plugins, key = { "plugin-${it.id}" }) { item ->
                            MentionCandidateRow(
                                item = item,
                                query = query,
                                isHighlighted = item.id == firstCandidateId,
                                onClick = { onSelectCandidate(item) },
                            )
                        }
                    }
                    if (showsGoogleDriveRow && onSelectGoogleDrive != null) {
                        item(key = "mention-sec-integrations") {
                            MentionSectionHeader(tr("Integrations", "扩展集成"))
                        }
                        item(key = "mention-row-google-drive") {
                            MentionGoogleDriveRow(
                                isEnabled = isGoogleDriveEnabled,
                                onClick = onSelectGoogleDrive,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MentionBrowseFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) colors.slotIonBlue.copy(alpha = 0.16f) else colors.tonalButtonBackground,
        border = if (selected) {
            BorderStroke(1.dp, colors.slotIonBlue.copy(alpha = 0.42f))
        } else {
            null
        },
        modifier = Modifier.testTag(testTag),
    ) {
        Text(
            text = label,
            style = style.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
            ),
            color = if (selected) colors.slotIonBlueText else colors.inkSecondary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun MentionSectionHeader(title: String) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Text(
        text = title,
        style = style.typography.secondary.copy(
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        color = colors.inkMuted,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
    )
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
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isFolder = item.category == ContextCandidateCategory.FOLDER
    val isFileOrFolder = item.category == ContextCandidateCategory.FILES || isFolder
    val isMono = isFileOrFolder || item.category == ContextCandidateCategory.RULES
    val highlightWash = colors.inkReading.copy(alpha = if (colors.isDark) 0.08f else 0.06f)
    val highlightedTitle = remember(item.title, query, colors.inkReading) {
        buildHighlightedMatchText(item.title, query, colors.inkReading)
    }
    val resolvedSubtitle = item.subtitle.ifBlank {
        if (isFolder) tr("folder", "文件夹") else ""
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .background(if (isHighlighted) highlightWash else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("mention-row-${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (isFileOrFolder) {
            AntigravityFileIcon(
                path = item.subtitle.ifBlank { item.title },
                isDirectory = isFolder,
                size = 20.dp,
                container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
            )
        } else {
            val (icon, slot) = when (item.category) {
                ContextCandidateCategory.RULES -> Icons.Rounded.Gavel to PocketIonAccentSlot.AMBER
                ContextCandidateCategory.PLUGINS -> Icons.Rounded.Extension to PocketIonAccentSlot.VIOLET
                else -> Icons.Rounded.ChatBubbleOutline to PocketIonAccentSlot.ION_BLUE
            }
            PocketIonLeadingIconBox(
                icon = icon,
                slot = slot,
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = highlightedTitle,
                style = style.typography.rowTitle.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = if (isMono) FontFamily.Monospace else FontFamily.Default,
                ),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (resolvedSubtitle.isNotBlank()) {
                Text(
                    text = resolvedSubtitle,
                    style = style.typography.secondary,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (isFolder) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun MentionGoogleDriveRow(
    isEnabled: Boolean,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("mention-row-google-drive"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PocketIonLeadingIconBox(
            icon = Icons.Rounded.CloudQueue,
            slot = if (isEnabled) PocketIonAccentSlot.ION_BLUE else PocketIonAccentSlot.NEUTRAL,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = tr("Google Drive", "Google Drive"),
                style = style.typography.rowTitle.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = if (isEnabled) colors.inkReading else colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (isEnabled) {
                    tr("Search files with @drive: or paste Drive links", "使用 @drive: 搜索文件或直接粘贴 Drive 链接")
                } else {
                    tr(
                        "Install or enable the Google Drive plugin in Customizations to search with @drive:",
                        "在自定义中安装并启用 Google Drive 插件后即可使用 @drive:",
                    )
                },
                style = style.typography.secondary,
                color = colors.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!isEnabled) {
            Text(
                text = tr("Set up", "去配置"),
                style = style.typography.secondary.copy(fontWeight = FontWeight.SemiBold),
                color = colors.slotIonBlueText,
            )
        }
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
            containerColor = colors.surfacePopover,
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
            imageVector = Icons.Rounded.Edit,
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
