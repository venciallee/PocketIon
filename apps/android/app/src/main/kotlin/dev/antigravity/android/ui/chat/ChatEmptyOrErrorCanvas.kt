package dev.antigravity.android.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.AntigravityFloatingLoadingPill
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDestructiveButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.rememberPocketIonLoadingState
import dev.antigravity.android.core.ui.components.tonalFillOnCard
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.PageRetry
import dev.antigravity.android.ui.awaitedComputer
import dev.antigravity.android.ui.rememberIsHostLossTooShortToShow
import dev.antigravity.android.ui.rememberShownHostStatus
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.domain.HostStatusReason
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.LoadingPhase
import dev.antigravity.shared.model.MissingSkill
import dev.antigravity.shared.model.NewPageMiddle
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.StoredErrorWords
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun ChatEmptyOrErrorCanvas(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    activeCascadeId: String,
    activeFailedSend: FailedSendRequest?,
    isShowingHistoryLoadPill: Boolean,
    isOfflineCardShown: Boolean,
    isNoInternet: Boolean,
    isActiveSessionHostOnline: Boolean,
    isBrandNewEmpty: Boolean,
    hasActiveSteps: Boolean,
    knownStepCount: Int,
    chatLoadProblem: ChatLoadProblem?,
    chatLoadRetry: ChatLoadRetry,
    offlineRetry: PageRetry,
    computerName: String,
    hostNameInSentences: String,
    isCloudRelay: Boolean,
    scope: CoroutineScope,
    onEditFailedSend: () -> Unit,
    onPinAndScrollForSend: () -> Unit,
    onRetryLoadSteps: () -> Unit,
    onReadStepsAgain: () -> Unit,
    onBack: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current

    if (activeFailedSend != null && !isShowingHistoryLoadPill) {
        ChatUnsentFailedMessageView(
            coordinator = coordinator,
            activeCascadeId = activeCascadeId,
            activeFailedSend = activeFailedSend,
            hostNameInSentences = hostNameInSentences,
            isCloudRelay = isCloudRelay,
            scope = scope,
            onEditFailedSend = onEditFailedSend,
            onPinAndScrollForSend = onPinAndScrollForSend,
            onRetryLoadSteps = onRetryLoadSteps,
            onBack = onBack,
        )
    } else if (isOfflineCardShown) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = style.spacing.screenHorizontal, vertical = style.spacing.s16),
            contentAlignment = Alignment.TopCenter,
        ) {
            ChatOfflineCard(
                computerName = computerName,
                isNoInternet = isNoInternet,
                failure = connectionState.failureWithoutClient,
                isTryingAgain = offlineRetry.isRunning,
                onRetry = {
                    val computer = connectionState.awaitedComputer(
                        name = computerName,
                        isOnline = isActiveSessionHostOnline && !isNoInternet,
                        isVerification = coordinator.isVerificationMode,
                    )
                    offlineRetry.run(computer) { onReadStepsAgain() }
                },
            )
        }
    } else if (chatLoadProblem != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = style.spacing.screenHorizontal, vertical = style.spacing.s16)
                .testTag("chat-step-load-error-card"),
            contentAlignment = Alignment.TopCenter,
        ) {
            ChatLoadFailedCard(
                problem = chatLoadProblem,
                computerName = computerName,
                isTryingAgain = chatLoadRetry.retried != null,
                onRetry = {
                    chatLoadRetry.start(chatLoadProblem)
                    onReadStepsAgain()
                },
            )
        }
    } else if (!coordinator.isVerificationMode) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = style.spacing.screenHorizontal, vertical = style.spacing.s16),
            contentAlignment = Alignment.TopCenter,
        ) {
            if ((connectionState.hasPairedBackend || connectionState.isConnected) && !isBrandNewEmpty) {
                ChatNothingToShowCard(
                    hasSteps = hasActiveSteps,
                    computerName = computerName,
                    onRetry = onReadStepsAgain,
                )
            } else if (knownStepCount > 0) {
                ChatHistoryNotLoadedCard(
                    stepCount = knownStepCount,
                    computerName = computerName,
                    onLoad = onReadStepsAgain,
                )
            }
        }
    }
}

@Composable
private fun ChatUnsentFailedMessageView(
    coordinator: AntigravityCoreCoordinator,
    activeCascadeId: String,
    activeFailedSend: FailedSendRequest,
    hostNameInSentences: String,
    isCloudRelay: Boolean,
    scope: CoroutineScope,
    onEditFailedSend: () -> Unit,
    onPinAndScrollForSend: () -> Unit,
    onRetryLoadSteps: () -> Unit,
    onBack: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val missingSkill = MissingSkill.nameIn(activeFailedSend.errorMessage)
    val trimmedReason = missingSkill?.let { UeWords.couldntFind(it, lang) }
        ?: StoredErrorWords.why(activeFailedSend.errorMessage, hostNameInSentences, lang, isCloudRelay).orEmpty()
    val retrySuffix = if (activeFailedSend.attemptCount > 0) {
        tr(
            " (retried ${activeFailedSend.attemptCount}×)",
            "（已重试 ${activeFailedSend.attemptCount} 次）",
        )
    } else {
        ""
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = style.spacing.screenHorizontal, vertical = style.spacing.s16),
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = style.spacing.s8)
                .testTag("chat-empty-failed-send-card"),
            shape = RoundedCornerShape(style.radii.card),
            color = colors.surfaceErrorCardTint.compositeOver(colors.surfaceCard),
            border = BorderStroke(1.dp, colors.borderErrorCard),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(style.spacing.s16),
                verticalArrangement = Arrangement.spacedBy(style.spacing.s8),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
                ) {
                    Box(
                        modifier = Modifier
                            .size(style.iconSizes.toolbar)
                            .clip(CircleShape)
                            .background(colors.statusError),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PriorityHigh,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(style.iconSizes.inline),
                        )
                    }
                    Text(
                        text = UeWords.couldntSend(lang) + retrySuffix,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                    )
                }
                if (activeFailedSend.message.isNotBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(style.radii.codeBlock),
                        color = colors.surfaceElevated,
                    ) {
                        Text(
                            text = activeFailedSend.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkReading,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(style.spacing.s12),
                        )
                    }
                }
                if (trimmedReason.isNotEmpty()) {
                    Text(
                        text = trimmedReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.statusError,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
                ) {
                    PocketIonSecondaryButton(
                        text = if (missingSkill != null) UeWords.edit(lang) else UeWords.retry(lang),
                        onClick = if (missingSkill != null) {
                            onEditFailedSend
                        } else {
                            {
                                retryChatFailedSend(
                                    coordinator = coordinator,
                                    scope = scope,
                                    activeCascadeId = activeCascadeId,
                                    onPinAndScrollForSend = onPinAndScrollForSend,
                                    onRetryLoadSteps = onRetryLoadSteps,
                                )
                            }
                        },
                        size = PocketIonButtonSize.SMALL_40,
                        leadingIcon = if (missingSkill != null) LineGlyphs.Edit else Icons.Rounded.Refresh,
                        containerColor = colors.tonalFillOnCard,
                        modifier = Modifier.testTag(
                            if (missingSkill != null) "btn-empty-failed-edit" else "btn-empty-failed-retry",
                        ),
                    )
                    PocketIonDestructiveButton(
                        text = UeWords.delete(lang),
                        onClick = {
                            dismissChatFailedSend(
                                coordinator = coordinator,
                                scope = scope,
                                activeCascadeId = activeCascadeId,
                                clearErrorOnCatch = false,
                                onBack = onBack,
                            )
                        },
                        size = PocketIonButtonSize.SMALL_40,
                        textOnly = true,
                        modifier = Modifier.testTag("btn-empty-failed-dismiss"),
                    )
                }
            }
        }
    }
}

/**
 * Resolves [NewPageMiddle] for unsent drafts using `rememberShownHostStatus` ONLY when an unsent
 * page is actually active, avoiding 6 wasted lifecycle flow collectors on existing conversations.
 */
@Composable
internal fun ChatUnsentNewPageMiddleHost(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    unsentPage: PendingDraftConversation?,
    isEmptyCanvas: Boolean,
    isUnwrittenConversation: Boolean,
    hasActivePendingDraft: Boolean,
    resolvedIsCloud: Boolean,
    isUnsentPageSendBlocked: Boolean,
    computerLabel: String,
    hostNameInSentences: String,
    pairedLocalHostCount: Int,
    isLookingForComputer: Boolean,
    onRetry: () -> Unit,
) {
    val middle = if (!isEmptyCanvas) {
        null
    } else if (unsentPage != null) {
        val shownHostStatus = rememberShownHostStatus(coordinator)
        val isHostLossTooShortToShow = rememberIsHostLossTooShortToShow(coordinator)
        val id = unsentPage.originInstanceUuid ?: connectionState.activeHost?.instanceId.orEmpty()
        val computer = if (resolvedIsCloud) {
            AgentsHostFilterScope.AntigravityCloud
        } else {
            AgentsHostFilterScope.LocalHost(id, computerLabel)
        }
        val status = shownHostStatus(computer).forUnsentPage(
            isSendBlocked = isUnsentPageSendBlocked,
            isTooShortToShow = isHostLossTooShortToShow(computer),
            hasInternet = connectionState.isDeviceNetworkReachable,
        )
        NewPageMiddle.of(
            draft = unsentPage,
            isComputerOffline = status.state == HostShown.OFFLINE,
            hasInternet = status.reason != HostStatusReason.NO_NETWORK,
            computerName = hostNameInSentences,
            computers = pairedLocalHostCount,
        )
    } else if (isUnwrittenConversation) {
        NewPageMiddle.Conversation
    } else {
        null
    }

    NewConversationLayer(
        middle = middle,
        tag = if (hasActivePendingDraft) "chat-pending-draft-card" else "chat-empty-ready-card",
        isChecking = isLookingForComputer || connectionState.isRefreshingRelayHosts,
        onRetry = onRetry,
    )
}

@Composable
internal fun BoxScope.ChatFloatingStatusPillHost(
    coordinator: AntigravityCoreCoordinator,
    activeCascadeId: String,
    shownPillKind: AndroidChatFloatingPillKind,
    computerName: String,
    scope: CoroutineScope,
    onRetryLoadSteps: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val pillWait = rememberPocketIonLoadingState(
        isLoading = shownPillKind != AndroidChatFloatingPillKind.NONE,
        of = activeCascadeId,
    )
    var pillKind by remember(activeCascadeId) { mutableStateOf(shownPillKind) }
    var pillPhase by remember(activeCascadeId) { mutableStateOf(LoadingPhase.NOTHING) }
    if (shownPillKind != AndroidChatFloatingPillKind.NONE) pillKind = shownPillKind
    val delayed = shownPillKind == AndroidChatFloatingPillKind.DELAYED_READ
    if (delayed) pillPhase = LoadingPhase.WAY_OUT else if (pillWait.isShowing) pillPhase = pillWait.phase

    AnimatedVisibility(
        visible = delayed || pillWait.isShowing,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = style.spacing.s12),
        enter = fadeIn(animationSpec = tween(durationMillis = 180)) +
            slideInVertically(animationSpec = tween(durationMillis = 200)) { -it / 2 },
        exit = fadeOut(animationSpec = tween(durationMillis = 160)) +
            slideOutVertically(animationSpec = tween(durationMillis = 180)) { -it / 2 },
    ) {
        AntigravityFloatingLoadingPill(
            title = pillKind.pillWords(computerName).orEmpty(),
            showsTitle = pillPhase >= LoadingPhase.SAYS,
            animated = !coordinator.isPictureMode,
            onRetry = if (pillPhase == LoadingPhase.WAY_OUT) {
                {
                    pillWait.startAgain()
                    if (pillKind == AndroidChatFloatingPillKind.CONNECTING) {
                        scope.launch { coordinator.reconnectNow() }
                    } else {
                        onRetryLoadSteps()
                    }
                }
            } else {
                null
            },
            modifier = Modifier.testTag(pillKind.pillTestTag),
        )
    }
}

@Composable
private fun AndroidChatFloatingPillKind.pillWords(computer: String): String? = when (this) {
    AndroidChatFloatingPillKind.NONE,
    AndroidChatFloatingPillKind.LOADING_INITIAL_CONVERSATION,
    -> null
    AndroidChatFloatingPillKind.CONNECTING -> ComputerWords.connectingTo(computer, LocalAppLanguage.current)
    AndroidChatFloatingPillKind.DELAYED_READ -> UeWords.slowConnection(LocalAppLanguage.current)
    AndroidChatFloatingPillKind.SYNCING_LATEST -> UeWords.syncing(LocalAppLanguage.current)
    AndroidChatFloatingPillKind.AWAITING_HISTORICAL_PREFIX -> UeWords.gettingEarlier(LocalAppLanguage.current)
}

private val AndroidChatFloatingPillKind.pillTestTag: String
    get() = if (this == AndroidChatFloatingPillKind.SYNCING_LATEST) "chat-syncing-latest-pill" else "chat-loading-steps"
