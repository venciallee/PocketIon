package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBrandMark
import dev.antigravity.android.core.ui.components.PocketIonBrandMarkStatus
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.SheetRowLineText
import dev.antigravity.android.core.ui.components.SheetTab
import dev.antigravity.android.core.ui.components.tabs
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.android.ui.time.TimeLabel
import dev.antigravity.android.ui.time.TimeText
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ConversationActivitySnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.SheetRowLine
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.SwarmBoardPost
import dev.antigravity.shared.model.SwarmMemberItem
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeWords

/** What the swarm belongs to, beside the board itself. */
internal data class SwarmSurroundings(
    val conversationTitle: String,
    val repoName: String,
    val branch: String?,
    val planTitle: String?,
)

/** The agents of a swarm and what they share. */
internal fun SheetListScope.swarmOverview(
    board: SwarmBoardPayload,
    about: SwarmSurroundings,
    waitingCount: Int,
    language: AppLanguage,
    onOpenWorker: (String) -> Unit,
    onOpenBoard: () -> Unit,
) {
    val context = listOf(about.conversationTitle, about.repoName).filter { it.isNotBlank() }.joinToString(" · ")
    if (context.isNotBlank()) item(key = "swarm-context-subtitle") { SwarmContext(context) }
    if (board.members.isNotEmpty()) {
        item(key = "swarm-tree-hierarchy") {
            SwarmHierarchyTreeSection(board = board, waitingCount = waitingCount, onOpenWorker = onOpenWorker)
        }
    }
    section(title = language.t("Shared notes", "共享记录"), key = "swarm-shared-notes") {
        items(sharedNotes(board, about, language), key = { it.key }) { note ->
            PocketIonListRow(
                title = note.title,
                subtitle = note.subtitle,
                showChevron = true,
                onClick = onOpenBoard,
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = if (note.isBranch) Icons.Rounded.AccountTree else Icons.Rounded.Description,
                        slot = if (note.isBranch) PocketIonAccentSlot.NEUTRAL else PocketIonAccentSlot.VIOLET,
                    )
                },
                modifier = Modifier.testTag(note.tag),
            )
        }
    }
}

private data class SharedNote(
    val key: String,
    val title: String,
    val subtitle: String,
    val tag: String,
    val isBranch: Boolean = false,
)

private fun sharedNotes(board: SwarmBoardPayload, about: SwarmSurroundings, language: AppLanguage): List<SharedNote> {
    val agents = language.t("${board.members.size} agents", "${board.members.size} 个 Agent")
    return listOfNotNull(
        about.planTitle?.let { SharedNote("plan", it, agents, if (board.posts.isEmpty()) "btn-swarm-open-board" else "swarm-note-plan") },
        SharedNote(
            key = "board",
            title = language.t("Discussion board", "共享讨论板"),
            subtitle = language.t("${board.posts.size} posts", "${board.posts.size} 条讨论") + SheetRowLine.SEPARATOR + agents,
            tag = "btn-swarm-open-board",
        ).takeIf { board.posts.isNotEmpty() },
        about.branch?.takeIf { it.isNotBlank() }?.let {
            SharedNote("branch", it, about.repoName.ifBlank { language.t("Active branch", "当前分支") }, "swarm-note-branch", isBranch = true)
        },
    )
}

@Composable
private fun SwarmContext(text: String) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.bodyMedium,
        color = style.colors.inkSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = style.spacing.s16),
    )
}

/** How an agent stands. */
private fun swarmStatusWord(status: CortexStepStatus, language: AppLanguage): String = when (status) {
    CortexStepStatus.DONE -> UeWords.finished(language)
    CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> UeWords.needsYou(language)
    CortexStepStatus.ERROR -> UeConversationState.FAILED.voice(language).orEmpty()
    CortexStepStatus.CANCELLED -> UeWords.stopped(language)
    else -> UeConversationState.RUNNING.voice(language).orEmpty()
}

private fun swarmStatusLine(status: CortexStepStatus, language: AppLanguage): SheetRowLine = SheetRowLine(
    swarmStatusWord(status, language),
    when (status) {
        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> SheetRowLine.Tone.NEEDS_YOU
        CortexStepStatus.ERROR -> SheetRowLine.Tone.FAILED
        else -> SheetRowLine.Tone.QUIET
    },
)

@Composable
internal fun SwarmHierarchyTreeSection(
    board: SwarmBoardPayload,
    waitingCount: Int,
    onOpenWorker: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val doneCount = remember(board.members) {
        board.members.count { it.status == CortexStepStatus.DONE }
    }
    val totalCount = board.members.size
    val orchestratorSummary = if (board.title.isNotBlank()) {
        tr("${board.title} · $doneCount of $totalCount done", "${board.title} · 已完成 $doneCount/$totalCount")
    } else {
        tr("Split into $totalCount tasks · $doneCount of $totalCount done", "拆分为 $totalCount 项任务 · 已完成 $doneCount/$totalCount")
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Parent Orchestrator Card (`102` / `v2-and-activity-swarm.png`)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(radii.card),
            color = colors.surfacePopover,
            border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(spacing.cardInnerPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            ) {
                PocketIonLeadingIconBox(
                    icon = SolidGlyphs.Sparkle,
                    slot = PocketIonAccentSlot.ION_BLUE,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                ) {
                    Text(
                        text = tr("Orchestrator", "编排器"),
                        style = style.typography.titleMedium,
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = orchestratorSummary,
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PocketIonBrandMark(
                    size = style.iconSizes.androidBar + spacing.s2,
                    status = if (waitingCount > 0) PocketIonBrandMarkStatus.NEEDS_YOU else PocketIonBrandMarkStatus.NONE,
                )
            }
        }

        // Tree branch connectors (`16dp` vertical hairlines connecting parent to worker cards)
        val connectorCount = board.members.size.coerceIn(1, 3)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(spacing.s16),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            repeat(connectorCount) {
                Box(
                    modifier = Modifier
                        .width(style.metrics.dividerThickness)
                        .fillMaxHeight()
                        .background(colors.cardBorder),
                )
            }
        }

        // Horizontal Worker Cards Row (`gap = 8dp`; equal-width up to 3, scrollable when >3)
        if (board.members.size <= 3) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                board.members.forEach { member ->
                    SwarmWorkerMiniCard(
                        member = member,
                        onClick = { onOpenWorker(member.name) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                board.members.forEach { member ->
                    SwarmWorkerMiniCard(
                        member = member,
                        onClick = { onOpenWorker(member.name) },
                        modifier = Modifier.width(132.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SwarmWorkerMiniCard(
    member: SwarmMemberItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val shape = RoundedCornerShape(style.radii.card)

    val markStatus = when (member.status) {
        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> PocketIonBrandMarkStatus.NEEDS_YOU
        CortexStepStatus.ERROR -> PocketIonBrandMarkStatus.FAILED
        // Also a finished one: nobody has to read what an agent wrote.
        else -> PocketIonBrandMarkStatus.NONE
    }
    val statusLabel = swarmStatusWord(member.status, LocalAppLanguage.current)
    val statusColor = when (member.status) {
        CortexStepStatus.DONE -> colors.slotEmeraldText
        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> colors.slotAmberText
        CortexStepStatus.ERROR -> colors.slotCoralText
        CortexStepStatus.CANCELLED -> colors.inkMuted
        // Running has no colour, here as in every list.
        else -> colors.inkSecondary
    }
    val summaryText = member.currentTask?.trim()?.takeIf { it.isNotEmpty() }
        ?: member.role.trim().ifEmpty { statusLabel }

    Surface(
        onClick = onClick,
        shape = shape,
        color = colors.surfacePopover,
        border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        shadowElevation = 0.dp,
        modifier = modifier
            .testTag("swarm-member-${member.name}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.s12),
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                PocketIonBrandMark(size = style.iconSizes.mark, status = markStatus)
                Text(
                    text = member.name,
                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = summaryText,
                style = style.typography.bodyMedium,
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = statusLabel,
                style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** One agent of the swarm: what it is, what it was given and what was said about it. */
@Composable
internal fun SwarmWorkerPage(
    board: SwarmBoardPayload,
    member: SwarmMemberItem,
    activeCascadeId: String,
    onBack: () -> Unit,
    onOpenConversation: ((String) -> Unit)?,
    onMention: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    val name = member.name
    val posts = remember(board.posts, name) { board.posts.filter { it.isAbout(name) } }
    PocketIonSheetPage(
        header = SheetHeader.Title("@$name", onBack = onBack),
        modifier = Modifier.testTag("sheet-swarm-worker-detail"),
        tags = activityPageTags,
    ) {
        item(key = "heading") {
            SheetPageHeading(member.role.trim().ifEmpty { "@$name" }) { SheetRowLineText(swarmStatusLine(member.status, language)) }
        }
        section(key = "facts") {
            if (member.modelLabel.isNotBlank()) item(key = "model") { SheetFactRow(tr("Model", "模型"), member.modelLabel) }
            member.wakeMode?.takeIf { it.isNotBlank() }?.let { wake ->
                item(key = "wakes") { SheetFactRow(tr("Wakes up", "唤醒方式"), wake) }
            }
            if (board.title.isNotBlank()) {
                item(key = "swarm") { PocketIonListRow(title = tr("Swarm", "协作"), subtitle = board.title) }
            }
        }
        member.currentTask?.trim()?.takeIf { it.isNotEmpty() }?.let { assignment ->
            section(title = language.t("Assignment", "当前分配"), key = "assignment") {
                item(key = "text") { SheetWords(assignment) }
            }
        }
        section(title = language.t("Board posts · ${posts.size}", "相关讨论 · ${posts.size}"), key = "posts") {
            if (posts.isEmpty()) {
                item(key = "none") {
                    SheetWords(
                        UeWords.noPostsAbout("@$name", language),
                        LocalPocketIonStyle.current.colors.inkSecondary,
                    )
                }
            }
            items(posts, key = { it.id }) { SwarmPostRow(it) }
        }
        item(key = "buttons") {
            SwarmWorkerButtons(
                name = name,
                conversationId = member.conversationId?.trim()?.takeIf { it.isNotEmpty() && it != activeCascadeId },
                onOpenConversation = onOpenConversation,
                onMention = onMention,
            )
        }
    }
}

@Composable
private fun SwarmWorkerButtons(
    name: String,
    conversationId: String?,
    onOpenConversation: ((String) -> Unit)?,
    onMention: (String) -> Unit,
) {
    val mention = tr("Message @$name in the conversation", "在主对话中 @$name")
    val mentionModifier = Modifier.fillMaxWidth().testTag("btn-swarm-mention-$name")
    if (conversationId == null || onOpenConversation == null) {
        PocketIonPrimaryButton(
            text = mention,
            onClick = { onMention(name) },
            leadingIcon = Icons.Rounded.AlternateEmail,
            size = PocketIonButtonSize.REGULAR_48,
            modifier = mentionModifier,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s12)) {
        PocketIonPrimaryButton(
            text = tr("Open @$name’s conversation", "查看 @$name 对话"),
            onClick = { onOpenConversation(conversationId) },
            leadingIcon = Icons.Rounded.OpenInNew,
            size = PocketIonButtonSize.REGULAR_48,
            modifier = Modifier.fillMaxWidth().testTag("btn-swarm-open-worker-$name"),
        )
        PocketIonSecondaryButton(
            text = mention,
            onClick = { onMention(name) },
            leadingIcon = Icons.Rounded.AlternateEmail,
            size = PocketIonButtonSize.REGULAR_48,
            modifier = mentionModifier,
        )
    }
}

/** Everything the agents wrote to each other, or only what is by or for one of them. */
@Composable
internal fun SwarmBoardPage(
    board: SwarmBoardPayload?,
    memberFilter: String?,
    onBack: () -> Unit,
    onSelectMember: (String?) -> Unit,
) {
    val language = LocalAppLanguage.current
    val haptics = rememberAntigravityHaptics()
    val posts = remember(board?.posts, memberFilter) {
        board?.posts.orEmpty().filter { memberFilter == null || it.isAbout(memberFilter) }
    }
    PocketIonSheetPage(
        header = SheetHeader.Title(tr("Discussion board", "共享讨论板"), onBack = onBack),
        modifier = Modifier.testTag("sheet-swarm-discussion-board"),
        tags = activityPageTags,
    ) {
        val members = board?.members.orEmpty()
        if (members.isNotEmpty()) {
            tabs(
                tabs = listOf(SheetTab<String?>(null, "swarm-filter-all") { language.t("All", "全部") }) +
                    members.map { member -> SheetTab<String?>(member.name, "swarm-filter-${member.name}") { "@${member.name}" } },
                selected = memberFilter,
                // A second tap on an agent shows them all again. The tabs only feel a tap on another one.
                onSelect = { name ->
                    if (name != null && name == memberFilter) haptics.changed()
                    onSelectMember(name.takeIf { it != memberFilter })
                },
                tag = "swarm-filter-strip",
            )
        }
        section(key = "posts") {
            if (posts.isEmpty()) {
                item(key = "none") {
                    SheetWords(
                        if (memberFilter != null) {
                            tr("No posts by or for @$memberFilter.", "没有与 @$memberFilter 相关的讨论记录。")
                        } else {
                            LocalAppLanguage.current.let { UeWords.noneYet(it.t("board posts", "讨论记录"), it) }
                        },
                        LocalPocketIonStyle.current.colors.inkSecondary,
                    )
                }
            }
            items(posts, key = { it.id }) { SwarmPostRow(it) }
        }
    }
}

private fun SwarmBoardPost.isAbout(name: String): Boolean =
    author.equals(name, ignoreCase = true) || body.contains("@$name", ignoreCase = true)

@Composable
private fun SwarmPostRow(post: SwarmBoardPost) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val mentions = remember(post.body) { ConversationActivitySnapshot.extractMentions(post.body) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(spacing.s16),
        verticalArrangement = Arrangement.spacedBy(spacing.s6),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "@${post.author}", style = style.typography.mono12.copy(fontWeight = FontWeight.SemiBold), color = colors.slotIonBlueText)
            Text(
                text = if (mentions.isEmpty()) "" else "→ " + mentions.joinToString(" ") { "@$it" },
                style = style.typography.mono12,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            SwarmPostTime(post)
        }
        Text(text = post.body, style = style.typography.bodyMedium, color = colors.inkBody)
    }
}

/** When it was written, or the computer's own text when that could not be read as a time. */
@Composable
internal fun SwarmPostTime(post: SwarmBoardPost) {
    val tag = Modifier.testTag("swarm-post-time-${post.id}")
    if (LocalPageNow.current.isKnown(post.createdAtEpochMs)) {
        TimeText(thenMs = post.createdAtEpochMs, modifier = tag)
    } else if (post.timestampLabel.isNotBlank()) {
        TimeLabel(text = post.timestampLabel, spoken = null, modifier = tag)
    }
}
