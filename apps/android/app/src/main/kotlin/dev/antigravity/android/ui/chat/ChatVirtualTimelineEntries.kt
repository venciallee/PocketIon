package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.AndroidMarkdownReplyPlanCache
import dev.antigravity.android.core.ui.components.MarkdownReplyPlace
import dev.antigravity.android.core.ui.components.PocketIonMarkdownReplyPlaceView
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationMentions
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.availableForkTargets
import dev.antigravity.shared.model.canForkAssistantStep
import kotlin.math.roundToInt

/**
 * Bounded synchronized LRU cache for [AutomationMentions.newlyNamed] so scrolling back onto
 * multi-KB assistant replies never re-lowercases and scans full Markdown/HTML payloads on the UI thread.
 * Caches only matched automation IDs and resolves fresh [AutomationItem] instances on every read so
 * live enabled/running/prompt mutations are always reflected immediately.
 */
internal object AndroidAutomationMentionsCache {
    private const val MAX_ENTRIES = 256

    private val cache = object : LinkedHashMap<String, List<String>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?): Boolean =
            size > MAX_ENTRIES
    }

    fun newlyNamed(
        cascadeId: String,
        prose: String,
        stepIndex: Int,
        automations: List<AutomationItem>,
        originInstanceUuid: String?,
        activeInstanceUuid: String?,
        firstKnownStepIndex: Int?,
        stepsProvider: () -> List<CascadeStep>,
    ): List<AutomationItem> {
        if (prose.isEmpty() || automations.isEmpty()) return emptyList()
        var autoHash = automations.size
        for (item in automations) {
            autoHash = 31 * autoHash + item.id.hashCode()
            autoHash = 31 * autoHash + item.title.hashCode()
            autoHash = 31 * autoHash + (item.originInstanceUuid?.hashCode() ?: 0)
        }
        val activeComputer = activeInstanceUuid?.trim().orEmpty()
        val computer = originInstanceUuid?.trim()?.ifEmpty { activeComputer } ?: activeComputer
        val key = "$cascadeId|$stepIndex|${prose.length}|${prose.hashCode()}|$autoHash|$computer|$firstKnownStepIndex"
        val cachedIds = synchronized(cache) { cache[key] }
        if (cachedIds != null) {
            if (cachedIds.isEmpty()) return emptyList()
            return cachedIds.mapNotNull { id ->
                automations.firstOrNull { item ->
                    val itemComputer = item.originInstanceUuid?.trim()?.ifEmpty { activeComputer } ?: activeComputer
                    item.id == id && itemComputer == computer
                }
            }
        }
        val computed = AutomationMentions.newlyNamed(
            prose = prose,
            stepIndex = stepIndex,
            automations = automations,
            originInstanceUuid = originInstanceUuid,
            activeInstanceUuid = activeInstanceUuid,
            steps = stepsProvider,
        )
        synchronized(cache) {
            cache[key] = computed.map { it.id }
        }
        return computed
    }

    fun clearAll() {
        synchronized(cache) {
            cache.clear()
        }
    }
}

/**
 * Virtualized entry emitted into the chat [androidx.compose.foundation.lazy.LazyColumn].
 * Multi-block assistant replies are flattened into per-block [AssistantMarkdownBlock] items
 * plus an optional [AssistantReplyTrailing] item so scrolled-off embeds, tables, Mermaid diagrams,
 * and dense inline-code paragraphs recycle independently (parity with iOS `ChatTimelineEntry`).
 */
internal sealed interface ChatVirtualTimelineEntry {
    val key: String
    val parentRowId: String
    val contentType: Any

    data class Row(
        val row: CascadeTimelineRow,
    ) : ChatVirtualTimelineEntry {
        override val key: String get() = row.id
        override val parentRowId: String get() = row.id
        override val contentType: Any get() = chatTimelineRowContentType(row)
    }

    data class AssistantMarkdownBlock(
        override val key: String,
        override val parentRowId: String,
        val step: CascadeStep,
        val place: MarkdownReplyPlace,
        val topGapDp: Int,
        val bottomGapDp: Int,
        val isFirstBlock: Boolean,
        val isLatestAssistantReply: Boolean,
        val isStepActivelyStreaming: Boolean,
        val showFooterActions: Boolean,
        val forkTargets: List<ForkConversationTarget>,
    ) : ChatVirtualTimelineEntry {
        override val contentType: Any get() = place.contentTypeKey
    }

    data class AssistantReplyTrailing(
        override val key: String,
        override val parentRowId: String,
        val row: CascadeTimelineRow.SingleStep,
        val bottomGapDp: Int,
    ) : ChatVirtualTimelineEntry {
        override val contentType: Any get() = "assistant_reply_trailing"
    }
}

internal fun flattenChatTimelineEntries(
    renderedRows: List<CascadeTimelineRow>,
    rowTopGaps: Map<String, Int>,
    tailActionsRowId: String?,
    assistantFooterEligibleStepIds: Set<String>,
    latestAssistantReplyStepId: String?,
    isVerificationMode: Boolean,
    isPictureMode: Boolean,
    isCascadeStreaming: Boolean,
    isCloudConversation: Boolean,
    isForkUnsupported: Boolean,
    hasWorkspace: Boolean,
    activeCascadeId: String,
    automations: List<AutomationItem>,
    automationsComputer: String?,
    activeComputerId: String?,
    firstKnownStepIndex: Int?,
    stepsProvider: () -> List<CascadeStep>,
    turnChangesAnchorStepIds: Set<String> = emptySet(),
): List<ChatVirtualTimelineEntry> {
    if (renderedRows.isEmpty()) return emptyList()
    val out = ArrayList<ChatVirtualTimelineEntry>(renderedRows.size + 16)
    for (row in renderedRows) {
        val single = row as? CascadeTimelineRow.SingleStep
        val step = single?.step
        val planner = step?.plannerResponse
        if (single == null || step == null || planner == null) {
            out.add(ChatVirtualTimelineEntry.Row(row))
            continue
        }
        val isAssistantStep =
            (step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
            !step.showsStepError &&
            !step.isErrorMessageStep &&
            planner.response.isNotBlank() &&
            !(isPictureMode && planner.thinkingDurationSeconds?.toInt() == 14 && !planner.thinking.isNullOrBlank())

        if (!isAssistantStep) {
            out.add(ChatVirtualTimelineEntry.Row(row))
            continue
        }

        val places = AndroidMarkdownReplyPlanCache.places(planner.response)
        if (places.size <= 1) {
            out.add(ChatVirtualTimelineEntry.Row(row))
            continue
        }

        val topGapDp = rowTopGaps[row.id] ?: 0
        val bottomGapDp = if (row.id == tailActionsRowId) ChatRowSpacingPolicy.WORK_LINE_BOTTOM_DP else 0
        val showFooterActions = !isVerificationMode && step.id in assistantFooterEligibleStepIds
        val isLatestReply = step.id == latestAssistantReplyStepId
        val isStepActivelyStreaming = single.isTrailingItem &&
            (isCascadeStreaming || isVerificationMode) &&
            (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING)
        val forkTargets = if (
            !isVerificationMode &&
            !isForkUnsupported &&
            canForkAssistantStep(
                step = step,
                isCloudConversation = isCloudConversation,
                isStepActivelyStreaming = isStepActivelyStreaming,
            )
        ) {
            availableForkTargets(hasWorkspace = hasWorkspace)
        } else {
            emptyList()
        }
        val namedAutomations = AndroidAutomationMentionsCache.newlyNamed(
            cascadeId = activeCascadeId,
            prose = planner.response,
            stepIndex = step.stepIndex,
            automations = automations,
            originInstanceUuid = automationsComputer,
            activeInstanceUuid = activeComputerId,
            firstKnownStepIndex = firstKnownStepIndex,
            stepsProvider = stepsProvider,
        )
        val hasFooterRow = showFooterActions && isLatestReply && !isStepActivelyStreaming
        val hasTurnChanges = !isStepActivelyStreaming && step.id in turnChangesAnchorStepIds
        val hasPlanCard = planner.referencedFiles.any { it.contains("plan", ignoreCase = true) }
        val hasRefs = !isPictureMode && planner.referencedFiles.isNotEmpty()
        val hasVoice = !isPictureMode && step.voiceSummary != null
        val hasTrailingChrome = hasFooterRow || hasTurnChanges || hasPlanCard || hasRefs || hasVoice || namedAutomations.isNotEmpty()

        val seenKeys = HashSet<String>(places.size)
        val lastIdx = places.lastIndex
        for (idx in places.indices) {
            val place = places[idx]
            val baseKey = "${step.displayId}-md-${place.block.id}"
            val uniqueKey = if (seenKeys.add(baseKey)) baseKey else "$baseKey#$idx"
            out.add(
                ChatVirtualTimelineEntry.AssistantMarkdownBlock(
                    key = uniqueKey,
                    parentRowId = row.id,
                    step = step,
                    place = place,
                    topGapDp = if (idx == 0) topGapDp else 0,
                    bottomGapDp = if (idx == lastIdx && !hasTrailingChrome) bottomGapDp else 0,
                    isFirstBlock = idx == 0,
                    isLatestAssistantReply = isLatestReply,
                    isStepActivelyStreaming = isStepActivelyStreaming,
                    showFooterActions = showFooterActions,
                    forkTargets = forkTargets,
                ),
            )
        }
        if (hasTrailingChrome) {
            out.add(
                ChatVirtualTimelineEntry.AssistantReplyTrailing(
                    key = "${step.displayId}-md-trailing",
                    parentRowId = row.id,
                    row = single,
                    bottomGapDp = bottomGapDp,
                ),
            )
        }
    }
    return out
}

@Composable
internal fun ChatAssistantMarkdownBlockItem(
    entry: ChatVirtualTimelineEntry.AssistantMarkdownBlock,
    openLinkInText: (String) -> Unit,
    onSelectFeedback: (MessageFeedbackKind) -> Unit,
    onForkConversation: (ForkConversationTarget) -> Unit,
    onQuoteReply: (String) -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val step = entry.step
    val fullResponse = step.plannerResponse?.response.orEmpty()
    val allowOlderLongPress = !entry.isLatestAssistantReply && !entry.isStepActivelyStreaming

    var menuExpanded by remember(entry.key) { mutableStateOf(false) }
    var menuAnchorOffset by remember(entry.key) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = entry.topGapDp.dp, bottom = entry.bottomGapDp.dp)
            .then(
                if (allowOlderLongPress) {
                    Modifier.pointerInput(entry.key) {
                        detectTapGestures(
                            onLongPress = { offset ->
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuAnchorOffset = offset
                                menuExpanded = true
                            },
                        )
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        PocketIonMarkdownReplyPlaceView(
            place = entry.place,
            onLinkClick = openLinkInText,
            modifier = Modifier.fillMaxWidth(),
        )
        if (allowOlderLongPress && menuExpanded) {
            Box(
                modifier = Modifier.offset {
                    IntOffset(
                        menuAnchorOffset.x.roundToInt(),
                        menuAnchorOffset.y.roundToInt(),
                    )
                },
            ) {
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = colors.surfaceMenu,
                    shape = RoundedCornerShape(style.radii.card),
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    DropdownMenuItem(
                        text = { Text(tr("Copy", "复制"), style = style.typography.bodyMedium, color = colors.inkReading) },
                        leadingIcon = { Icon(ChatGlyphs.Copy, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            menuExpanded = false
                            val mgr = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            mgr?.setPrimaryClip(android.content.ClipData.newPlainText("Response", fullResponse))
                        },
                        modifier = Modifier.testTag("menu-assistant-copy-${step.stepIndex}"),
                    )
                    if (fullResponse.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text(UeWords.quote(lang), style = style.typography.bodyMedium, color = colors.inkReading) },
                            leadingIcon = { Icon(Icons.Rounded.FormatQuote, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                menuExpanded = false
                                onQuoteReply(fullResponse)
                            },
                            modifier = Modifier.testTag("menu-assistant-quote-${step.stepIndex}"),
                        )
                    }
                    if (entry.forkTargets.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text(tr("Fork", "分叉"), style = style.typography.bodyMedium, color = colors.inkReading) },
                            leadingIcon = { Icon(ChatGlyphs.Branch, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                menuExpanded = false
                                onForkConversation(entry.forkTargets.first())
                            },
                            modifier = Modifier.testTag("menu-assistant-fork-${step.stepIndex}"),
                        )
                    }
                    if (entry.showFooterActions) {
                        DropdownMenuItem(
                            text = { Text(tr("Good", "赞"), style = style.typography.bodyMedium, color = colors.inkReading) },
                            leadingIcon = { Icon(ChatGlyphs.ThumbUp, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                menuExpanded = false
                                onSelectFeedback(MessageFeedbackKind.POSITIVE)
                            },
                            modifier = Modifier.testTag("menu-assistant-good-${step.stepIndex}"),
                        )
                        DropdownMenuItem(
                            text = { Text(tr("Bad", "踩"), style = style.typography.bodyMedium, color = colors.inkReading) },
                            leadingIcon = { Icon(ChatGlyphs.ThumbDown, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                menuExpanded = false
                                onSelectFeedback(MessageFeedbackKind.NEGATIVE)
                            },
                            modifier = Modifier.testTag("menu-assistant-bad-${step.stepIndex}"),
                        )
                    }
                }
            }
        }
    }
}
