package dev.antigravity.android.ui.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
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
import kotlinx.coroutines.launch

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
        item(key = "messages") { Messages(messages, onAddToChat = ::addToChat) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Messages(messages: List<SideQuestionMessage>, onAddToChat: (SideQuestionMessage) -> Unit) {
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
                Question(message.text, place)
            } else {
                Answer(message, place, onAddToChat = onAddToChat.takeIf { index == lastAnswer })
            }
        }
    }
}

@Composable
private fun Question(text: String, modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    val radii = style.radii
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            shape = RoundedCornerShape(topStart = radii.card, topEnd = radii.card, bottomStart = radii.card, bottomEnd = BubbleTail),
            color = style.colors.surfaceBubble,
        ) {
            Text(
                text = text,
                style = style.typography.bodyLarge,
                color = style.colors.inkReading,
                modifier = Modifier.padding(horizontal = style.spacing.s16, vertical = style.spacing.s12),
            )
        }
    }
}

private val BubbleTail = 4.dp

/** @param onAddToChat only for the latest one. */
@Composable
private fun Answer(message: SideQuestionMessage, modifier: Modifier, onAddToChat: ((SideQuestionMessage) -> Unit)?) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s12),
    ) {
        PocketIonMarkdownContentView(markdown = message.text, modifier = Modifier.fillMaxWidth())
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
