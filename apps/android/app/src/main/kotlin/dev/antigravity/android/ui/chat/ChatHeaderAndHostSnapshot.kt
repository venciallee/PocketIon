package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.WorkspaceAndAutomationState
import dev.antigravity.shared.domain.conversationComputerName
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ChatOfflinePresentation
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.barTitle
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Immutable
internal data class ChatHeaderAndHostSnapshot(
    val isLiveOrPaired: Boolean,
    val activeSummary: CascadeSummary?,
    val resolvedIsCloud: Boolean,
    val unsentPage: PendingDraftConversation?,
    val rawTitle: String,
    val headerTitle: String,
    val cleanHostLabel: String,
    val isActiveSessionHostOnline: Boolean,
    val isUnsentPageSendBlocked: Boolean,
    val hostNameInSentences: String,
    val isCloudRelay: Boolean,
    val computerLabel: String,
    val pairedLocalHosts: List<RemoteHostInstance>,
    val draftSelectableProjects: List<ProjectWorkspace>,
    val canReplayQueuedNow: Boolean,
    val computerName: String,
    val headerHostState: String?,
    val displayHeaderProject: String,
    val headerSubtitle: String,
    val totalAdditions: Int,
    val totalDeletions: Int,
    val matchedHostForPopover: RemoteHostInstance?,
    val branchForPopover: String,
    val workspacePathForPopover: String,
    val isHeaderHostOffline: Boolean,
    val isNoInternetTopLevel: Boolean,
    val isOfflinePairedTopLevel: Boolean,
    val isOfflineReconnectingTopLevel: Boolean,
    val activeComputerId: String?,
    val automationsComputer: String?,
)

@Composable
internal fun rememberChatHeaderAndHostSnapshot(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    workspaceState: WorkspaceAndAutomationState,
    activePendingDraft: PendingDraftConversation?,
    activeCascadeId: String,
): ChatHeaderAndHostSnapshot {
    val lang = LocalAppLanguage.current
    val syncProjects by remember(coordinator) {
        coordinator.syncState.map { it.projects }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.syncState.value.projects },
    )
    val isLiveOrPaired = !coordinator.isVerificationMode && (connectionState.hasPairedBackend || connectionState.isConnected)
    val activeSummaryState by remember(coordinator, activePendingDraft, activeCascadeId, isLiveOrPaired) {
        coordinator.syncState
            .map { state ->
                if (activePendingDraft != null) {
                    null
                } else {
                    state.summaries.firstOrNull {
                        it.cascadeId == activeCascadeId ||
                            AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
                    } ?: if (isLiveOrPaired) null else state.summaries.firstOrNull()
                }
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, activePendingDraft, activeCascadeId, isLiveOrPaired) {
            if (activePendingDraft != null) {
                null
            } else {
                val initialSummaries = coordinator.syncState.value.summaries
                initialSummaries.firstOrNull {
                    it.cascadeId == activeCascadeId ||
                        AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
                } ?: if (isLiveOrPaired) null else initialSummaries.firstOrNull()
            }
        },
    )
    val activeSummary = coordinator.withSwarmOwner(activeCascadeId, activeSummaryState)
    val resolvedIsCloud = remember(
        activePendingDraft,
        activeCascadeId,
        activeSummary,
        workspaceState.projects,
        syncProjects,
        connectionState.selectedHostScope,
    ) {
        activePendingDraft?.isCloud ?: coordinator.isSummaryCloudRuntime(activeCascadeId, activeSummary)
    }

    val unsentPage = activePendingDraft ?: coordinator.openUnsentConversation(activeCascadeId)
    val rawTitle = unsentPage?.barTitle(lang)
        ?: activeSummary?.let { coordinator.displayTitleForSummary(it) }
        ?: if (coordinator.isVerificationMode) "Add rate limiter" else UeWords.conversation(lang)
    val headerTitle = if (rawTitle == "Add rate limiter to /transfers") "Add rate limiter" else rawTitle
    val rawHostLabel = activePendingDraft?.originHostName
        ?: activeSummary?.originHostName
        ?: connectionState.activeHost?.hostname
        ?: "Desktop"
    val cleanHostLabel = rawHostLabel
        .removePrefix("Offline · ")
        .removePrefix("Connecting · ")
        .ifBlank { "Desktop" }
    val isActiveSessionHostOnline = remember(activePendingDraft, activeSummary, resolvedIsCloud, connectionState) {
        when {
            activePendingDraft != null -> coordinator.isPendingDraftTargetHostOnline(activePendingDraft)
            resolvedIsCloud -> connectionState.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
            else -> coordinator.isHostOnlineForSummary(activeSummary)
        }
    }
    val isUnsentPageSendBlocked = unsentPage != null &&
        !coordinator.isVerificationMode &&
        (connectionState.hasPairedBackend || connectionState.isConnected) &&
        (!connectionState.isDeviceNetworkReachable || !isActiveSessionHostOnline)
    val hostNameInSentences = if (resolvedIsCloud) UeWords.cloud(lang) else cleanHostLabel
    val isCloudRelay = connectionState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
    val offlinePresentation = ChatOfflinePresentation.evaluate(
        isVerificationMode = coordinator.isVerificationMode,
        hasPairedBackend = connectionState.hasPairedBackend,
        isDeviceNetworkReachable = connectionState.isDeviceNetworkReachable,
        isCloudConversation = resolvedIsCloud,
        isCloudRelayChannel = isCloudRelay,
        isActiveSessionHostOnline = isActiveSessionHostOnline,
        isBackendConnecting = connectionState.isConnecting ||
            connectionState.lifecyclePhase is ConnectionLifecyclePhase.Connecting,
        needsGoogleSignIn = connectionState.needsGoogleSignIn,
    )
    val computerLabel = ComputerWords.label(hostNameInSentences, lang)
    val pairedLocalHosts = remember(connectionState.knownHosts, connectionState.activeHost) {
        coordinator.pairedLocalHosts()
    }
    val draftSelectableProjects = remember(
        unsentPage,
        workspaceState.projects,
        syncProjects,
        pairedLocalHosts,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        val draft = unsentPage ?: return@remember emptyList<ProjectWorkspace>()
        val targetScope = AgentsHostFilterScope.LocalHost(
            id = draft.originInstanceUuid ?: connectionState.activeHost?.instanceId.orEmpty(),
            name = draft.originHostName ?: cleanHostLabel,
        )
        (workspaceState.projects + syncProjects)
            .distinctBy { it.id }
            .filter { proj ->
                !proj.isNoProject && when {
                    proj.runtime == ProjectRuntimeTarget.CLOUD -> draft.isCloud
                    else -> pairedLocalHosts.size <= 1 || coordinator.projectMatchesHostScope(proj, targetScope)
                }
            }
    }
    val canReplayQueuedNow = remember(activeCascadeId, activeSummary, resolvedIsCloud, connectionState) {
        coordinator.canReplayQueuedMessageNow(
            cascadeId = activeCascadeId,
            summary = activeSummary,
            isCloudOverride = resolvedIsCloud,
        )
    }
    val computerName = connectionState.conversationComputerName(
        isInCloud = resolvedIsCloud,
        originInstanceUuid = activePendingDraft?.originInstanceUuid ?: activeSummary?.originInstanceUuid,
        originHostName = activePendingDraft?.originHostName ?: activeSummary?.originHostName,
        language = lang,
    )
    val headerHostState = if (offlinePresentation.isOfflineShown) UeWords.offline(lang) else null
    val effectiveHeaderHostLabel = listOfNotNull(headerHostState, computerLabel).joinToString(" · ")
    val fallbackProjectSlug = workspaceState.projects.firstOrNull { it.id == workspaceState.selectedProjectId }?.id
        ?: syncProjects.firstOrNull { it.id == workspaceState.selectedProjectId }?.id
        ?: if (coordinator.isVerificationMode) "ledger-svc" else AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
    val rawHeaderProject = activePendingDraft?.projectName ?: activeSummary?.projectSlug ?: fallbackProjectSlug
    val displayHeaderProject = AntigravityCloudDetector.displayProjectLabel(
        rawSlug = rawHeaderProject,
        fallback = tr(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, "最近"),
    )
    val headerSubtitle = "$displayHeaderProject · $effectiveHeaderHostLabel"
    val totalAdditions = activeSummary?.totalAdditions ?: if (isLiveOrPaired) 0 else 128
    val totalDeletions = activeSummary?.totalDeletions ?: if (isLiveOrPaired) 0 else 14

    val activeProjectForHeader = remember(
        activePendingDraft,
        activeSummary,
        resolvedIsCloud,
        workspaceState.projects,
        syncProjects,
    ) {
        val combined = (workspaceState.projects + syncProjects).distinctBy { it.id }
        val targetSlug = activePendingDraft?.projectId?.takeIf { it.isNotBlank() }
            ?: activeSummary?.projectSlug
        val targetOrigin = activePendingDraft?.originInstanceUuid ?: activeSummary?.originInstanceUuid
        if (targetSlug.isNullOrBlank()) {
            null
        } else {
            combined.firstOrNull { it.id == targetSlug }
                ?: combined.firstOrNull {
                    it.name == targetSlug &&
                        (it.runtime == ProjectRuntimeTarget.CLOUD) == resolvedIsCloud &&
                        (resolvedIsCloud || targetOrigin.isNullOrBlank() || it.originInstanceUuid == targetOrigin)
                }
                ?: combined.firstOrNull {
                    it.name == targetSlug && (it.runtime == ProjectRuntimeTarget.CLOUD) == resolvedIsCloud
                }
        }
    }
    val matchedHostForPopover = remember(
        resolvedIsCloud,
        activePendingDraft,
        activeSummary,
        activeProjectForHeader,
        pairedLocalHosts,
        connectionState.activeHost,
    ) {
        if (resolvedIsCloud) {
            null
        } else {
            val originId = activePendingDraft?.originInstanceUuid
                ?: activeSummary?.originInstanceUuid
                ?: activeProjectForHeader?.originInstanceUuid
            pairedLocalHosts.firstOrNull { !originId.isNullOrBlank() && it.instanceId == originId }
                ?: pairedLocalHosts.firstOrNull { it.hostname.equals(cleanHostLabel, ignoreCase = true) }
                ?: connectionState.activeHost?.takeIf { it.instanceId != "unpaired" }
        }
    }
    val branchForPopover = activeSummary?.branchName?.trim()?.takeIf { it.isNotEmpty() }
        ?: activeProjectForHeader?.takeIf { it.runtime != ProjectRuntimeTarget.CLOUD && !it.isNoProject }?.let { proj ->
            workspaceState.repoBranchesByKey[
                RepoBranchesSnapshot.cacheKey(proj.workspaceUri, proj.originInstanceUuid),
            ]?.currentBranchName?.trim()?.takeIf { it.isNotEmpty() }
                ?: workspaceState.repoBranchesByKey[
                    RepoBranchesSnapshot.cacheKey(proj.workspaceUri, null),
                ]?.currentBranchName?.trim()?.takeIf { it.isNotEmpty() }
        }
        ?: activeProjectForHeader?.activeBranch?.trim()?.takeIf { it.isNotEmpty() }
        ?: ""
    val workspacePathForPopover = remember(activePendingDraft, activeSummary, activeProjectForHeader) {
        listOf(
            activePendingDraft?.workspaceUri,
            activeSummary?.workspaceUri,
            activeProjectForHeader?.workspaceUri,
            activeProjectForHeader?.pathDisplay,
        ).firstNotNullOfOrNull { raw ->
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) null
            else if (trimmed.startsWith("file://", ignoreCase = true)) trimmed.substring("file://".length)
            else trimmed
        }.orEmpty()
    }
    val isHeaderHostOffline = offlinePresentation.isOfflineShown
    val isNoInternetTopLevel = offlinePresentation.isNoInternet
    val isOfflinePairedTopLevel = offlinePresentation.isOfflineShown && !offlinePresentation.isNoInternet
    val isOfflineReconnectingTopLevel = unsentPage == null && offlinePresentation.isOfflineShown
    val activeComputerId = connectionState.activeHost?.instanceId
    val automationsComputer = remember(activeCascadeId, activeSummary, resolvedIsCloud, activeComputerId) {
        coordinator.automationsComputerOf(activeCascadeId, activeSummary)
    }

    return ChatHeaderAndHostSnapshot(
        isLiveOrPaired = isLiveOrPaired,
        activeSummary = activeSummary,
        resolvedIsCloud = resolvedIsCloud,
        unsentPage = unsentPage,
        rawTitle = rawTitle,
        headerTitle = headerTitle,
        cleanHostLabel = cleanHostLabel,
        isActiveSessionHostOnline = isActiveSessionHostOnline,
        isUnsentPageSendBlocked = isUnsentPageSendBlocked,
        hostNameInSentences = hostNameInSentences,
        isCloudRelay = isCloudRelay,
        computerLabel = computerLabel,
        pairedLocalHosts = pairedLocalHosts,
        draftSelectableProjects = draftSelectableProjects,
        canReplayQueuedNow = canReplayQueuedNow,
        computerName = computerName,
        headerHostState = headerHostState,
        displayHeaderProject = displayHeaderProject,
        headerSubtitle = headerSubtitle,
        totalAdditions = totalAdditions,
        totalDeletions = totalDeletions,
        matchedHostForPopover = matchedHostForPopover,
        branchForPopover = branchForPopover,
        workspacePathForPopover = workspacePathForPopover,
        isHeaderHostOffline = isHeaderHostOffline,
        isNoInternetTopLevel = isNoInternetTopLevel,
        isOfflinePairedTopLevel = isOfflinePairedTopLevel,
        isOfflineReconnectingTopLevel = isOfflineReconnectingTopLevel,
        activeComputerId = activeComputerId,
        automationsComputer = automationsComputer,
    )
}
