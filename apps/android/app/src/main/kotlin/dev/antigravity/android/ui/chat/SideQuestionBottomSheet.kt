package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetLastRow
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.review.rememberConversationComputerName
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.SideQuestionMessage
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val FIELD_LINES = 6

/** `/btw` (`v2-and-side-question`): a question beside the conversation. Its answer stays here unless it is added to it. */
@Composable
fun SideQuestionBottomSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val orchestration by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val chat by coordinator.chatState.collectAsStateWithLifecycle()
    val sync by coordinator.conversationSyncStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptics = rememberAntigravityHaptics()
    val cascadeId = chat.activeCascadeId.ifBlank { "cas-rate-limiter" }
    LaunchedEffect(cascadeId) { coordinator.orchestrationStore.openSideQuestion(cascadeId) }

    var draft by remember { mutableStateOf("") }
    var activeSelectionText by remember { mutableStateOf<String?>(null) }
    val messages = orchestration.sideQuestionThread.messages
    val activeSummary = remember(coordinator, chat.activeCascadeId, sync.summaries) {
        coordinator.routingSummary(chat.activeCascadeId)
    }
    val isCloudConversation = coordinator.isSummaryCloudRuntime(chat.activeCascadeId, activeSummary) ||
        chat.pendingDraftConversation?.isCloud == true
    // Cloud sessions support real JetskiRemoteAgentProxyService/AskSideQuestion; Desktop remains demo-only.
    val isSupported = coordinator.isVerificationMode || (isCloudConversation && chat.activeCascadeId.isNotBlank())

    fun send() {
        val text = draft.trim()
        if (!isSupported || text.isEmpty()) return
        val selectedModelId = coordinator.settingsStore.state.value.selectedModelId.ifBlank { null }
        haptics.sent()
        draft = ""
        scope.launch {
            coordinator.orchestrationStore.sendSideQuestion(
                client = coordinator.connectionStore.activeClient(),
                prompt = text,
                cascadeId = cascadeId,
                isCloud = isCloudConversation,
                modelId = selectedModelId,
            )
        }
    }

    fun addToChat(message: SideQuestionMessage) {
        val snippet = coordinator.orchestrationStore.insertSideQuestionIntoMain()?.takeIf { it.isNotBlank() } ?: message.text
        coordinator.chatStore.setDraftInputText(snippet)
        onDismiss()
    }

    val computerName = rememberConversationComputerName(coordinator, cascadeId)
    fun named(sentence: String): String = ComputerWords.fill(sentence, computerName, language)
    val unsupported = named(language.t("Side questions aren’t available on {name} yet.", "{name} 暂不支持旁路提问。"))
    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Title(language.t("Side question", "旁路提问")),
        onDismiss = onDismiss,
        modifier = modifier.testTag("sheet-side-question"),
        state = if (messages.isEmpty()) {
            SheetContentState.Empty(
                title = language.t("No side question yet", "还没有旁路提问"),
                message = if (isSupported) {
                    language.t("Answers stay here unless you add them to the conversation.", "回答只留在这里，除非你主动添加到对话。")
                } else {
                    unsupported
                },
            )
        } else {
            SheetContentState.Content
        },
        isDirty = draft.isNotBlank(),
        lastRow = if (isSupported) null else SheetLastRow.Note(unsupported),
        pinned = {
            QuestionField(
                draft = draft,
                onDraftChange = { draft = it },
                placeholder = if (isSupported) {
                    language.t("Ask without stopping the agent", "不打断 Agent 直接提问")
                } else {
                    named(language.t("Not available on {name} yet", "{name} 暂不支持"))
                },
                isEnabled = isSupported,
                onSend = ::send,
            )
        },
    ) {
        // One item: the last message can only be scrolled to when it is composed.
        item(key = "messages") {
            Messages(
                messages = messages,
                onAddToChat = ::addToChat,
                onSelectText = { text -> activeSelectionText = text },
            )
        }
    }

    activeSelectionText?.let { selectedSource ->
        MessageTextSelectionOverlay(
            presentation = MessageTextSelectionPresentation(
                text = selectedSource,
                allowsQuote = false,
            ),
            onDismiss = { activeSelectionText = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Messages(
    messages: List<SideQuestionMessage>,
    onAddToChat: (SideQuestionMessage) -> Unit,
    onSelectText: (String) -> Unit,
) {
    val end = remember { BringIntoViewRequester() }
    LaunchedEffect(messages.size) {
        withFrameNanos { }
        end.bringIntoView()
    }
    val lastAnswer = messages.indexOfLast { !it.isUser }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s16)) {
        messages.forEachIndexed { index, message ->
            val place = if (index == messages.lastIndex) Modifier.bringIntoViewRequester(end) else Modifier
            if (message.isUser) {
                Question(message.text, place, onSelectText = onSelectText)
            } else {
                Answer(
                    message = message,
                    modifier = place,
                    onAddToChat = onAddToChat.takeIf { index == lastAnswer },
                    onSelectText = onSelectText,
                )
            }
        }
    }
}

@Composable
private fun Question(
    text: String,
    modifier: Modifier,
    onSelectText: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val radii = style.radii
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lang = LocalAppLanguage.current
    var menuExpanded by remember(text) { mutableStateOf(false) }
    var menuAnchorOffset by remember(text) { mutableStateOf(Offset.Zero) }
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box {
            Surface(
                shape = RoundedCornerShape(topStart = radii.card, topEnd = radii.card, bottomStart = radii.card, bottomEnd = BubbleTail),
                color = style.colors.surfaceBubble,
                modifier = Modifier.pointerInput(text) {
                    detectTapGestures(
                        onLongPress = { offset ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuAnchorOffset = offset
                            menuExpanded = true
                        },
                    )
                },
            ) {
                Text(
                    text = text,
                    style = style.typography.bodyLarge,
                    color = style.colors.inkReading,
                    modifier = Modifier.padding(horizontal = style.spacing.s16, vertical = style.spacing.s12),
                )
            }
            if (menuExpanded) {
                SideQuestionMessageMenu(
                    expanded = menuExpanded,
                    anchorOffset = menuAnchorOffset,
                    text = text,
                    lang = lang,
                    context = context,
                    onDismiss = { menuExpanded = false },
                    onSelectText = onSelectText,
                )
            }
        }
    }
}

private val BubbleTail = 4.dp

/** @param onAddToChat only for the latest one. */
@Composable
private fun Answer(
    message: SideQuestionMessage,
    modifier: Modifier,
    onAddToChat: ((SideQuestionMessage) -> Unit)?,
    onSelectText: (String) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lang = LocalAppLanguage.current
    var menuExpanded by remember(message.id) { mutableStateOf(false) }
    var menuAnchorOffset by remember(message.id) { mutableStateOf(Offset.Zero) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s12),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(message.id) {
                    detectTapGestures(
                        onLongPress = { offset ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuAnchorOffset = offset
                            menuExpanded = true
                        },
                    )
                },
        ) {
            PocketIonMarkdownContentView(markdown = message.text, modifier = Modifier.fillMaxWidth())
            if (menuExpanded) {
                SideQuestionMessageMenu(
                    expanded = menuExpanded,
                    anchorOffset = menuAnchorOffset,
                    text = message.text,
                    lang = lang,
                    context = context,
                    onDismiss = { menuExpanded = false },
                    onSelectText = onSelectText,
                )
            }
        }
        if (onAddToChat != null) {
            PocketIonSecondaryButton(
                text = tr("Add to conversation", "添加到对话"),
                onClick = { onAddToChat(message) },
                size = PocketIonButtonSize.SMALL_40,
                leadingIcon = Icons.Rounded.ArrowUpward,
                modifier = Modifier.testTag("btn-insert-btw-into-main"),
            )
        }
    }
}

@Composable
private fun SideQuestionMessageMenu(
    expanded: Boolean,
    anchorOffset: Offset,
    text: String,
    lang: dev.antigravity.shared.model.AppLanguage,
    context: android.content.Context,
    onDismiss: () -> Unit,
    onSelectText: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Box(
        modifier = Modifier.offset {
            IntOffset(anchorOffset.x.roundToInt(), anchorOffset.y.roundToInt())
        },
    ) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            containerColor = colors.surfaceMenu,
            shape = RoundedCornerShape(style.radii.card),
            border = BorderStroke(1.dp, colors.cardBorder),
        ) {
            DropdownMenuItem(
                text = { Text(tr("Copy", "复制"), style = style.typography.bodyMedium, color = colors.inkReading) },
                leadingIcon = { Icon(ChatGlyphs.Copy, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                onClick = {
                    onDismiss()
                    val mgr = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    mgr?.setPrimaryClip(android.content.ClipData.newPlainText("Message", text))
                },
            )
            DropdownMenuItem(
                text = { Text(UeWords.selectText(lang), style = style.typography.bodyMedium, color = colors.inkReading) },
                leadingIcon = { Icon(Icons.Rounded.SelectAll, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                onClick = {
                    onDismiss()
                    onSelectText(text)
                },
            )
        }
    }
}

@Composable
private fun QuestionField(
    draft: String,
    onDraftChange: (String) -> Unit,
    placeholder: String,
    isEnabled: Boolean,
    onSend: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.buttonOnSheet,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.androidRowSingleLineHeight)
                .padding(start = spacing.s20, end = spacing.s4, top = spacing.s4, bottom = spacing.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                enabled = isEnabled,
                maxLines = FIELD_LINES,
                textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                cursorBrush = SolidColor(colors.slotIonBlue),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier.weight(1f).testTag("input-side-question"),
                decorationBox = { field ->
                    if (draft.isEmpty()) {
                        Text(text = placeholder, style = style.typography.bodyLarge, color = colors.inkSecondary)
                    }
                    field()
                },
            )
            SendButton(isEnabled = isEnabled && draft.isNotBlank(), onSend = onSend)
        }
    }
}

@Composable
private fun SendButton(isEnabled: Boolean, onSend: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(style.metrics.minTouchTarget)
            .testTag("btn-send-side-question")
            .clickable(enabled = isEnabled, role = Role.Button, onClick = onSend),
    ) {
        Surface(
            shape = CircleShape,
            color = if (isEnabled) colors.monochromeCtaBackground else Color.Transparent,
            modifier = Modifier.size(style.metrics.buttonSmallHeight),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = tr("Send side question", "发送旁路问题"),
                    tint = if (isEnabled) colors.monochromeCtaForeground else colors.inkMuted,
                    modifier = Modifier.size(style.iconSizes.toolbar),
                )
            }
        }
    }
}
