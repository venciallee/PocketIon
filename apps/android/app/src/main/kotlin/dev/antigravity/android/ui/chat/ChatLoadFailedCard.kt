package dev.antigravity.android.ui.chat

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.CascadeChatState
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Why the messages of a conversation did not come.
 *
 * @param text what the store says, for an error that is not a failed read
 */
internal data class ChatLoadProblem(val failure: SheetListFailure?, val text: String)

/** Remembers the card whose Retry runs, because the store forgets its error when the new try starts. */
@Stable
internal class ChatLoadRetry {
    var retried by mutableStateOf<ChatLoadProblem?>(null)
        private set

    fun start(problem: ChatLoadProblem) {
        retried = problem
    }

    suspend fun awaitEnd(state: StateFlow<CascadeChatState>) {
        // The read starts a moment after the tap. When none starts, the button is free again.
        withTimeoutOrNull(UeSpec.Wait.SAY.toLong()) { state.first { it.isReadingMessages } }
        state.first { !it.isReadingMessages || it.stepLoadErrorText != null }
        retried = null
    }

    private val CascadeChatState.isReadingMessages: Boolean get() = isLoadingInitialChat || isSyncingLatestSteps
}

@Composable
internal fun rememberChatLoadRetry(state: StateFlow<CascadeChatState>, cascadeId: String): ChatLoadRetry {
    val retry = remember(state, cascadeId) { ChatLoadRetry() }
    LaunchedEffect(retry, retry.retried) {
        if (retry.retried != null) retry.awaitEnd(state)
    }
    return retry
}

/** No message came and none is stored. The card stays while it is tried again, with a ring in its button. */
@Composable
internal fun ChatLoadFailedCard(
    problem: ChatLoadProblem,
    computerName: String,
    isTryingAgain: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val isRefusal = problem.failure?.kind == SheetListFailure.Kind.SIGN_IN && problem.failure?.isHostRefusal == true
    PocketIonStateCard(
        title = if (isRefusal) {
            UeWords.refusedAccess(computerName, language)
        } else {
            UeWords.couldnt(tr("load the conversation", "加载对话"), language)
        },
        subtitle = problem.failure?.message(computerName, language) ?: problem.text,
        icon = if (isRefusal) Icons.Rounded.Lock else Icons.Rounded.WarningAmber,
        iconSlot = PocketIonAccentSlot.CORAL,
        isWorking = isTryingAgain,
        actionText = UeWords.retry(language),
        actionTestTag = "btn-chat-load-retry",
        onActionClick = onRetry,
        modifier = modifier.testTag("chat-load-failed"),
    )
}

/** The computer answered, but with nothing that can be shown. */
@Composable
internal fun ChatNothingToShowCard(
    hasSteps: Boolean,
    computerName: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PocketIonStateCard(
        title = if (hasSteps) {
            tr("No visible messages in this conversation", "该对话暂无可显示的消息")
        } else {
            tr("No conversation history loaded", "未加载到对话记录")
        },
        subtitle = tr("$computerName has sent nothing to show yet.", "$computerName 还没有发来可显示的内容。"),
        icon = SolidGlyphs.Chat,
        actionText = UeWords.retry(LocalAppLanguage.current),
        actionTestTag = "btn-chat-reload-empty",
        onActionClick = onRetry,
        modifier = modifier.testTag("chat-empty-history-card"),
    )
}

/** Nobody has asked for the messages yet: the phone knows the conversation only from its list. */
@Composable
internal fun ChatHistoryNotLoadedCard(
    stepCount: Int,
    computerName: String,
    onLoad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PocketIonStateCard(
        title = tr("Conversation history not loaded", "对话记录还没有加载"),
        subtitle = tr(
            if (stepCount == 1) "It has 1 step on $computerName." else "It has $stepCount steps on $computerName.",
            "它在 $computerName 上有 $stepCount 个步骤。",
        ),
        icon = SolidGlyphs.Chat,
        actionText = tr("Load history", "加载历史记录"),
        actionTestTag = "chat-btn-load-unhydrated-history",
        onActionClick = onLoad,
        modifier = modifier.testTag("chat-unhydrated-history-card"),
    )
}
