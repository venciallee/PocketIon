package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonLoadingState
import dev.antigravity.android.core.ui.components.PocketIonSkeletonBar
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonWaitingRoom
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.LoadFailedCard
import dev.antigravity.shared.domain.CascadeChatState
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.PageContent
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

    fun clear() {
        retried = null
    }

    suspend fun awaitEnd(state: StateFlow<CascadeChatState>) {
        // The read starts a moment after the tap. When none starts, the button is free again.
        withTimeoutOrNull(UeSpec.Wait.SAY.toLong()) { state.first { it.isReadingMessages || it.stepLoadErrorText != null } }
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
    LoadFailedCard(
        content = if (problem.failure?.isRefusal == true) PageContent.REFUSED else PageContent.FAILED,
        computerName = computerName,
        what = tr("load the conversation", "加载对话"),
        failure = problem.failure,
        failedLine = problem.text.takeIf { problem.failure == null },
        isTryingAgain = isTryingAgain,
        onRetry = onRetry,
        retryTestTag = "btn-chat-load-retry",
        modifier = modifier.testTag("chat-load-failed"),
    )
}

/**
 * No message is stored, and the computer or this phone is offline. Where some are stored a quiet line says it.
 *
 * @param failure why nobody can be asked. A Google sign-in that ran out makes the computer look offline, too
 */
@Composable
internal fun ChatOfflineCard(
    computerName: String,
    isNoInternet: Boolean,
    failure: SheetListFailure?,
    isTryingAgain: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val cardModifier = modifier.testTag("chat-offline-card")
    if (isNoInternet) {
        PocketIonStateCard(
            title = UeWords.noInternet(language),
            icon = Icons.Rounded.WifiOff,
            isWorking = isTryingAgain,
            actionText = UeWords.retry(language),
            actionTestTag = "btn-chat-load-retry",
            onActionClick = onRetry,
            modifier = cardModifier,
        )
    } else {
        LoadFailedCard(
            content = if (failure?.isGoogleSignIn == true) PageContent.FAILED else PageContent.OFFLINE,
            computerName = computerName,
            what = tr("load the conversation", "加载对话"),
            failure = failure,
            isTryingAgain = isTryingAgain,
            onRetry = onRetry,
            retryTestTag = "btn-chat-load-retry",
            modifier = cardModifier,
        )
    }
}

/** Grey bars where the messages will be: a question at the right, the lines of its answer under it. */
@Composable
internal fun ChatMessagesSkeleton(modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    val textScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val description = UeWords.loading(tr("messages", "消息"), LocalAppLanguage.current)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chat-loading-messages")
            .clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(style.spacing.s24),
    ) {
        repeat(WAITING_TURNS) { turn ->
            Column(verticalArrangement = Arrangement.spacedBy(style.spacing.s20)) {
                PocketIonSkeletonBar(
                    share = UeSpec.Bars.titleWidths[turn],
                    height = style.metrics.minTouchTarget * textScale,
                    modifier = Modifier.align(Alignment.End),
                )
                Column(verticalArrangement = Arrangement.spacedBy(style.spacing.s12)) {
                    UeSpec.Bars.lineWidths.forEach { share ->
                        PocketIonSkeletonBar(share = share, height = UeSpec.Bars.TITLE.dp * textScale)
                    }
                }
            }
        }
    }
}

private const val WAITING_TURNS = 2

/** The whole page of a conversation whose messages aren't there yet. It takes the touches of what is composed under it. */
@Composable
internal fun ChatFirstLoadBars(loading: PocketIonLoadingState, says: String, onRetry: () -> Unit) {
    val spacing = LocalPocketIonStyle.current.spacing
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.screenHorizontal, vertical = spacing.s16),
    ) {
        PocketIonWaitingRoom(
            loading = loading,
            says = says,
            wayOut = PocketIonWayOut(UeWords.retry(LocalAppLanguage.current), onRetry),
            placeholder = { ChatMessagesSkeleton() },
        )
    }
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
            UeWords.nothingToShow(LocalAppLanguage.current)
        } else {
            tr("No conversation history loaded", "未加载到对话记录")
        },
        subtitle = ComputerWords.fill(
            tr("{name} has sent nothing to show yet.", "{name} 还没有发来可显示的内容。"),
            computerName,
            LocalAppLanguage.current,
        ),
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
        subtitle = ComputerWords.fill(
            tr(
                if (stepCount == 1) "It has 1 step on {name}." else "It has $stepCount steps on {name}.",
                "它在 {name} 上有 $stepCount 个步骤。",
            ),
            computerName,
            LocalAppLanguage.current,
        ),
        icon = SolidGlyphs.Chat,
        actionText = tr("Load history", "加载历史记录"),
        actionTestTag = "chat-btn-load-unhydrated-history",
        onActionClick = onLoad,
        modifier = modifier.testTag("chat-unhydrated-history-card"),
    )
}
