package dev.antigravity.android.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.antigravityDismissKeyboardOnTap
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationMenuModel
import dev.antigravity.shared.model.ConversationMenuSurface
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.availableForkTargets

@Composable
internal fun ChatTopBarSection(
    coordinator: AntigravityCoreCoordinator,
    headerTitle: String,
    rawTitle: String,
    hasUnsentPage: Boolean,
    headerSubtitle: String,
    displayHeaderProject: String,
    computerName: String,
    branchForPopover: String,
    resolvedIsCloud: Boolean,
    headerHostState: String?,
    activeCascadeId: String,
    activePendingDraft: PendingDraftConversation?,
    activeSummary: CascadeSummary?,
    activeHost: RemoteHostInstance?,
    totalAdditions: Int,
    totalDeletions: Int,
    latestForkableStepIndex: Int?,
    isCascadeStreamingForDisplay: Boolean,
    dialogState: ChatDialogUiState,
    onTopBarHeightChanged: (Int) -> Unit,
    onBack: () -> Unit,
    onOpenOverview: () -> Unit,
    onOpenActivityCenter: () -> Unit,
    onFork: (stepIndex: Int, target: ForkConversationTarget) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val clipboardManager = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .onSizeChanged { onTopBarHeightChanged(it.height) }
            .fillMaxWidth()
            .background(colors.canvasObsidian)
            .antigravityDismissKeyboardOnTap(),
    ) {
        PocketIonTopAppBar(
            title = "",
            modifier = Modifier.statusBarsPadding(),
            navigationIcon = {
                AntigravityBackButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("btn-chat-back"),
                )
            },
            titleContent = {
                ConversationBarTitle(
                    name = headerTitle,
                    place = if (!hasUnsentPage) {
                        ConversationBarPlace(
                            label = headerSubtitle,
                            project = displayHeaderProject,
                            computer = computerName,
                            branch = branchForPopover,
                            isCloud = resolvedIsCloud,
                            state = headerHostState,
                        )
                    } else {
                        null
                    },
                    isSheetOpen = dialogState.isHostInfoPopoverVisible,
                    onPlaceClick = {
                        dialogState.isHostInfoPopoverVisible = !dialogState.isHostInfoPopoverVisible
                    },
                )
            },
            actions = {
                val hasPersistedConversation = activePendingDraft == null && activeCascadeId.isNotBlank()
                val isArchived = activeSummary?.isArchived == true
                val sessionForkTargets = remember(activeSummary?.workspaceUri, latestForkableStepIndex) {
                    if (latestForkableStepIndex == null) {
                        emptyList()
                    } else {
                        availableForkTargets(hasWorkspace = !activeSummary?.workspaceUri.isNullOrBlank())
                    }
                }

                if (activePendingDraft == null || hasPersistedConversation) {
                    Box {
                        IconButton(
                            onClick = { dialogState.isHeaderMoreMenuExpanded = true },
                            modifier = Modifier
                                .defaultMinSize(
                                    minWidth = style.metrics.minTouchTarget,
                                    minHeight = style.metrics.minTouchTarget,
                                )
                                .clip(CircleShape)
                                .testTag("btn-chat-more"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = UeWords.moreOptions(lang),
                                tint = colors.inkReading,
                                modifier = Modifier.size(style.iconSizes.androidBar),
                            )
                        }

                        val isChinese = lang.isChinese
                        val notebookJobs by dev.antigravity.android.ui.notebooklm.NotebookLmSyncController
                            .jobsByCascade.collectAsStateWithLifecycle()
                        val notebookProgressSubtitle = notebookJobs[activeCascadeId]?.menuProgressSubtitle(lang)
                        val chatMenuGroups = remember(
                            activeSummary,
                            activeCascadeId,
                            totalAdditions,
                            totalDeletions,
                            latestForkableStepIndex,
                            sessionForkTargets,
                            hasPersistedConversation,
                            activePendingDraft,
                            activeHost,
                            isCascadeStreamingForDisplay,
                            notebookProgressSubtitle,
                        ) {
                            ConversationMenuModel.build(
                                surface = ConversationMenuSurface.CHAT,
                                conversation = activeSummary,
                                host = activeHost,
                                isRunningOverride = isCascadeStreamingForDisplay,
                                additionsOverride = totalAdditions,
                                deletionsOverride = totalDeletions,
                                hasForkableStep = latestForkableStepIndex != null && sessionForkTargets.isNotEmpty(),
                                forkTargets = sessionForkTargets,
                                isPersistedOverride = hasPersistedConversation,
                                showOverview = activePendingDraft == null,
                                notebookSyncSubtitle = notebookProgressSubtitle,
                            )
                        }
                        ConversationMenuDropdown(
                            expanded = dialogState.isHeaderMoreMenuExpanded,
                            groups = chatMenuGroups,
                            isChinese = isChinese,
                            onDismissRequest = {
                                dialogState.isHeaderMoreMenuExpanded = false
                                dialogState.isHeaderForkSubmenuExpanded = false
                            },
                            menuTestTag = "chat-more-menu",
                            offset = DpOffset(x = -style.spacing.s8, y = 0.dp),
                            onOverview = onOpenOverview,
                            onSyncToNotebookLm = {
                                dialogState.notebookLmPreselectedArtifactPath = null
                                dialogState.notebookLmOpenSavedNoteDirectly = false
                                dialogState.isNotebookLmSheetOpen = true
                            },
                            onPinToggle = {
                                coordinator.toggleConversationPinned(activeCascadeId)
                            },
                            onRename = {
                                dialogState.renameDraftTitle = rawTitle
                                dialogState.isRenameDialogVisible = true
                            },
                            onFork = { target -> latestForkableStepIndex?.let { onFork(it, target) } },
                            onBackgroundTasks = onOpenActivityCenter,
                            onCopyId = {
                                clipboardManager.setText(AnnotatedString(activeCascadeId))
                                coordinator.notifyConversationIdCopied(activeCascadeId)
                            },
                            onArchiveToggle = {
                                coordinator.setConversationArchived(activeCascadeId, isArchived = !isArchived)
                            },
                            onDelete = {
                                dialogState.isDeleteDialogVisible = true
                            },
                        )
                    }
                }
            },
        )

        HorizontalDivider(
            thickness = if (resolvedIsCloud) 1.dp else 0.5.dp,
            color = if (resolvedIsCloud) {
                colors.slotIonBlue.copy(alpha = 0.25f)
            } else {
                // The design has no line here; only a cloud session tints its edge.
                Color.Transparent
            },
            modifier = Modifier.testTag("chat-header-divider"),
        )
    }
}
