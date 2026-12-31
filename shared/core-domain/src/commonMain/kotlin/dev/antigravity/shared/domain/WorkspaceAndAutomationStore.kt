package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentDisplayOptions
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.AutomationSetupIssue
import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.CloudTriggerOAuthValidator
import dev.antigravity.shared.model.CloudTriggerRenewCredentialsResult
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.HomeBranchSelection
import dev.antigravity.shared.model.NewProjectDraft
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteDirectoryEntry
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.RemotePathStat
import dev.antigravity.shared.model.RepoBranchInfo
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UnavailableAutomationHost
import dev.antigravity.shared.model.automationOn
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.DirectOnePlatformCodec
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.HostCircuitState
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.Throws
import kotlin.random.Random

/**
 * Strict classification for KMP/primary RPC results before deciding whether a verified fallback
 * transport may execute. ONLY [CAPABILITY_UNSUPPORTED] permits fallback; [EMPTY_DATA] and
 * [TEMPORARY_FAILURE] must NEVER trigger duplicate fallback RPCs.
 */
public enum class RpcFallbackOutcome {
    EMPTY_DATA,
    TEMPORARY_FAILURE,
    CAPABILITY_UNSUPPORTED;

    public val allowsFallback: Boolean
        get() = this == CAPABILITY_UNSUPPORTED
}

/** When the lists of automations that are here were asked for, in ms. */
private data class AutomationsReadAt(
    val page: Long? = null,
    /** Set when the page showed one computer only. */
    val onlyComputerOfPage: String? = null,
    val byComputer: Map<String, Long> = emptyMap(),
)

/**
 * One automation as a page shows it. Two computers can have one with the same id, so [automationId] alone doesn't say
 * which one is meant.
 */
private class AutomationTarget(
    val automationId: String,
    /** The computer that is asked. Null is the active one. */
    val originInstanceUuid: String?,
    val item: AutomationItem?,
) {
    fun isSame(other: AutomationItem): Boolean =
        other.id == automationId && other.originInstanceUuid.orEmpty() == originInstanceUuid.orEmpty()
}

public data class WorkspaceAndAutomationState(
    public val projects: List<ProjectWorkspace> = emptyList(),
    public val automations: List<AutomationItem> = emptyList(),
    public val selectedAutomationId: String = "auto-nightly-audit",
    public val availableRepos: List<GitHubRepoItem> = emptyList(),
    public val contextCandidates: List<ContextCandidateItem> = emptyList(),
    public val attachedComposerChips: List<ComposerAttachmentChip> = emptyList(),
    public val displayOptions: AgentDisplayOptions = AgentDisplayOptions(),
    public val collapsedProjectIds: Set<String> = emptySet(),
    public val pinnedProjectIds: Set<String> = emptySet(),
    public val selectedProjectId: String = "",
    public val newProjectDraft: NewProjectDraft = NewProjectDraft(),
    public val isLoadingAutomations: Boolean = false,
    /** False until the list has been read once, so an empty list is not mistaken for "no automations". */
    public val hasLoadedAutomations: Boolean = false,
    /** How often the list has lost the automations of a computer. An open conversation may need them again. */
    public val automationLosses: Int = 0,
    /** Hosts whose automations could not be read last time; their last known automations stay listed. */
    public val unavailableAutomationHosts: List<UnavailableAutomationHost> = emptyList(),
    /** Why the last read of the whole list failed. */
    public val automationsLoadError: String? = null,
    /** The same for people: whether the computer said nothing, refused, or answered with an error. */
    public val automationsLoadFailure: SheetListFailure? = null,
    /** Changes with the set of hosts to read, so that an answer about the previous set is dropped. */
    internal val automationsReadGeneration: Int = 0,
    /** Monotonic fetch sequence of the newest full automations read committed to [automations]. */
    internal val lastAppliedAutomationsFetchSeq: Long = 0L,
    public val cloudTriggerAuthState: CloudTriggerAuthState = CloudTriggerAuthState(),
    public val isAuthorizingCloudTriggers: Boolean = false,
    public val isAwaitingCloudTriggerOAuthReturn: Boolean = false,
    public val pendingCloudTriggerOAuthOptionId: String? = null,
    public val isRenewingTriggerCredentials: Boolean = false,
    public val cloudTriggerAuthNotice: String? = null,
    public val cloudTriggerAuthNoticeIsError: Boolean = false,
    public val lastCapabilityError: String? = null,
    /** The automation [lastCapabilityError] is about, if it is about one. */
    public val capabilityErrorAutomationId: String? = null,
    /** What the computer refused right after it created an automation, until that is settled or dismissed. */
    public val automationSetupIssue: AutomationSetupIssue? = null,
    public val repoBranchesByKey: Map<String, RepoBranchesSnapshot> = emptyMap(),
    public val loadingRepoBranchKeys: Set<String> = emptySet(),
    public val refreshingRepoBranchKeys: Set<String> = emptySet(),
    /** Why the last load of a repository's branches brought nothing. Stays until the next load has ended. */
    public val repoBranchFailureByKey: Map<String, SheetListFailure> = emptyMap(),
    public val homeBranchSelectionByProjectId: Map<String, HomeBranchSelection> = emptyMap(),
) {
    /** Hosts that failed to answer, as opposed to [offlineAutomationHostNames]. */
    public val unavailableAutomationHostNames: List<String>
        get() = unavailableAutomationHosts.filterNot { it.isOffline || it.needsSignIn }.map { it.name }

    /** Hosts whose automations are missing until the user signs in again. */
    public val signInRequiredAutomationHostNames: List<String>
        get() = unavailableAutomationHosts.filter { it.needsSignIn }.map { it.name }

    public val offlineAutomationHostNames: List<String>
        get() = unavailableAutomationHosts.filter { it.isOffline }.map { it.name }

    /** True when every host answered, so an empty list really means that there are no automations. */
    public val hasCompleteAutomationList: Boolean
        get() = hasLoadedAutomations && automationsLoadError == null && unavailableAutomationHosts.isEmpty()

    /** Why the last action on an automation failed. Any other error is a toast. */
    public val anyAutomationActionError: String?
        get() = lastCapabilityError.takeIf { capabilityErrorAutomationId != null }

    /** Why the last action on this automation failed. */
    public fun automationActionError(automationId: String): String? =
        lastCapabilityError.takeIf { capabilityErrorAutomationId == automationId }
}

/**
 * Shared KMP domain store managing Projects (`UE05`), Display Options (`UE02`),
 * Native Sidecar Automations (`UE06`), and Composer Add-Context candidates/chips (`UE08`).
 */
public class WorkspaceAndAutomationStore(
    private val preferencesStore: KeyValuePreferencesStore = InMemoryPreferencesStore(),
    private val onCapabilityError: (String) -> Unit = {},
    /** The language of the app, read when a failure is put into words. */
    private val language: () -> AppLanguage = { AppLanguage.ENGLISH },
    /** The name of the computer with this id, Cloud included. No id: the connected one. `null` when it isn't known. */
    private val computerName: (instanceUuid: String?) -> String? = { null },
) {
    private var isFixtureSeeded: Boolean = false
    private var persistedSelectedProjectByScope: Map<String, String> =
        loadPersistedSelectedProjectByScope(preferencesStore)
    private var selectedProjectIsFallback: Boolean = persistedSelectedProjectByScope.isEmpty()

    private val _state = MutableStateFlow(
        WorkspaceAndAutomationState(
            displayOptions = loadPersistedDisplayOptions(preferencesStore),
            collapsedProjectIds = loadPersistedCollapsedProjectIds(preferencesStore),
            pinnedProjectIds = loadPersistedPinnedProjectIds(preferencesStore),
            selectedProjectId = persistedSelectedProjectByScope[SCOPE_KEY_ALL]
                ?: persistedSelectedProjectByScope[SCOPE_KEY_LAST]
                ?: "",
        ),
    )
    public val state: StateFlow<WorkspaceAndAutomationState> = _state.asStateFlow()
    private val automationsReadAt = MutableStateFlow(AutomationsReadAt())
    private val automationsFetchSequence = MutableStateFlow(0L)

    /** For [NamedAutomationsReader], by computer. They are forgotten together with the automations of that computer. */
    internal val repliesLookedAt: MutableStateFlow<Map<String, Set<String>>> = MutableStateFlow(emptyMap())
    private val verificationCreatedDirectories: MutableSet<String> = mutableSetOf()
    private val branchFetchMutex = Mutex()
    private val inFlightBranchFetches: MutableMap<String, CompletableDeferred<RepoBranchesSnapshot?>> = mutableMapOf()

    public fun seedFixture(
        projects: List<ProjectWorkspace>,
        automations: List<AutomationItem>,
        availableRepos: List<GitHubRepoItem>,
        contextCandidates: List<ContextCandidateItem>,
        attachedComposerChips: List<ComposerAttachmentChip> = emptyList(),
        selectedProjectId: String = "ledger-svc",
    ) {
        isFixtureSeeded = true
        selectedProjectIsFallback = false
        _state.update {
            it.copy(
                projects = projects,
                automations = automations,
                availableRepos = availableRepos,
                contextCandidates = contextCandidates,
                attachedComposerChips = attachedComposerChips,
                displayOptions = AgentDisplayOptions(),
                collapsedProjectIds = emptySet(),
                pinnedProjectIds = emptySet(),
                selectedProjectId = selectedProjectId,
                newProjectDraft = NewProjectDraft(
                    runsOn = ProjectRuntimeTarget.CLOUD,
                    source = dev.antigravity.shared.model.ProjectSourceKind.GITHUB_REPO,
                    selectedRepo = availableRepos.firstOrNull(),
                    projectName = "ledger-svc-cloud",
                ),
                cloudTriggerAuthState = CloudTriggerAuthState(),
                isAuthorizingCloudTriggers = false,
                isAwaitingCloudTriggerOAuthReturn = false,
                pendingCloudTriggerOAuthOptionId = null,
                isRenewingTriggerCredentials = false,
                cloudTriggerAuthNotice = null,
                cloudTriggerAuthNoticeIsError = false,
                lastCapabilityError = null,
            )
        }
    }

    public fun updateDisplayOptions(transform: (AgentDisplayOptions) -> AgentDisplayOptions) {
        var nextSnapshot: AgentDisplayOptions? = null
        _state.update { prev ->
            val updated = transform(prev.displayOptions)
            if (updated != prev.displayOptions) {
                nextSnapshot = updated
            }
            prev.copy(displayOptions = updated)
        }
        if (!isFixtureSeeded) {
            nextSnapshot?.let(::persistDisplayOptions)
        }
    }

    public fun resetDisplayOptions() {
        val reset = AgentDisplayOptions()
        _state.update { it.copy(displayOptions = reset) }
        if (!isFixtureSeeded) {
            persistDisplayOptions(reset)
        }
    }

    private fun persistDisplayOptions(options: AgentDisplayOptions) {
        runCatching {
            val encoded = displayOptionsJson.encodeToString(options)
            preferencesStore.putString(KEY_DISPLAY_OPTIONS, encoded)
        }
    }

    public fun isProjectCollapsed(projectId: String): Boolean =
        projectId in _state.value.collapsedProjectIds

    public fun isPinnedSectionCollapsed(): Boolean =
        isProjectCollapsed(PINNED_SECTION_COLLAPSE_ID)

    public fun togglePinnedSectionCollapsed(persist: Boolean = true) {
        toggleProjectExpanded(PINNED_SECTION_COLLAPSE_ID, persist = persist)
    }

    public fun toggleProjectExpanded(projectId: String, persist: Boolean = true) {
        var nextCollapsedSnapshot: Set<String> = emptySet()
        _state.update { prev ->
            val nowCollapsed = projectId !in prev.collapsedProjectIds
            val nextCollapsed = if (nowCollapsed) {
                prev.collapsedProjectIds + projectId
            } else {
                prev.collapsedProjectIds - projectId
            }
            nextCollapsedSnapshot = nextCollapsed
            val nextProjects = prev.projects.map { proj ->
                if (proj.id == projectId) proj.copy(isExpandedInHome = !nowCollapsed) else proj
            }
            prev.copy(
                collapsedProjectIds = nextCollapsed,
                projects = nextProjects,
            )
        }
        if (persist) {
            persistCollapsedProjectIds(nextCollapsedSnapshot)
        }
    }

    private fun persistCollapsedProjectIds(ids: Set<String>) {
        runCatching {
            val encoded = Json.encodeToString(ids.sorted())
            preferencesStore.putString(KEY_COLLAPSED_PROJECT_IDS, encoded)
        }
    }

    public fun isProjectPinned(projectId: String): Boolean =
        projectId in _state.value.pinnedProjectIds

    public fun toggleProjectPinned(projectId: String, persist: Boolean = true) {
        if (projectId.isBlank()) return
        var nextPinnedSnapshot: Set<String> = emptySet()
        _state.update { prev ->
            val nextPinned = if (projectId in prev.pinnedProjectIds) {
                prev.pinnedProjectIds - projectId
            } else {
                prev.pinnedProjectIds + projectId
            }
            nextPinnedSnapshot = nextPinned
            prev.copy(pinnedProjectIds = nextPinned)
        }
        if (persist && !isFixtureSeeded) {
            persistPinnedProjectIds(nextPinnedSnapshot)
        }
    }

    private fun persistPinnedProjectIds(ids: Set<String>) {
        runCatching {
            val encoded = Json.encodeToString(ids.sorted())
            preferencesStore.putString(KEY_PINNED_PROJECT_IDS, encoded)
        }
    }

    public fun selectProject(projectId: String) {
        selectProject(
            projectId = projectId,
            hostScope = null,
            persist = false,
            isFallback = false,
        )
    }

    public fun selectProject(
        projectId: String,
        hostScope: AgentsHostFilterScope? = null,
        persist: Boolean = false,
        isFallback: Boolean = false,
    ) {
        selectedProjectIsFallback = isFallback
        _state.update { it.copy(selectedProjectId = projectId) }
        if (persist && !isFixtureSeeded) {
            val scopeKey = hostScope?.let(::scopePersistenceKey)
            val normalized = projectId.trim()
            val updated = persistedSelectedProjectByScope.toMutableMap()
            if (normalized.isEmpty()) {
                if (scopeKey != null) updated.remove(scopeKey)
            } else {
                if (scopeKey != null) updated[scopeKey] = normalized
                updated[SCOPE_KEY_LAST] = normalized
            }
            persistedSelectedProjectByScope = updated
            persistSelectedProjectByScope(updated)
        }
    }

    public fun persistedProjectIdForScope(hostScope: AgentsHostFilterScope): String? {
        if (isFixtureSeeded) return null
        val key = scopePersistenceKey(hostScope)
        return persistedSelectedProjectByScope[key]
            ?: if (hostScope is AgentsHostFilterScope.AllHosts) {
                persistedSelectedProjectByScope[SCOPE_KEY_LAST]
            } else {
                null
            }
    }

    public fun isUsingFallbackProjectSelection(): Boolean = selectedProjectIsFallback

    public fun clearPersistedSelectedProjects() {
        persistedSelectedProjectByScope = emptyMap()
        selectedProjectIsFallback = false
        preferencesStore.putString(KEY_SELECTED_PROJECT_BY_SCOPE, null)
        _state.update { it.copy(selectedProjectId = "") }
    }

    public fun exitFixtureMode() {
        isFixtureSeeded = false
        persistedSelectedProjectByScope = loadPersistedSelectedProjectByScope(preferencesStore)
        selectedProjectIsFallback = true
        _state.update {
            it.copy(
                projects = emptyList(),
                selectedProjectId = "",
            )
        }
    }

    private fun persistSelectedProjectByScope(map: Map<String, String>) {
        runCatching {
            val encoded = Json.encodeToString(map)
            preferencesStore.putString(KEY_SELECTED_PROJECT_BY_SCOPE, encoded)
        }
    }

    public companion object {
        public const val PINNED_SECTION_COLLAPSE_ID: String = "__pinned__"
        public val DEFAULT_OAUTH_POLL_BACKOFF_MS: List<Long> = listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L)
        public val DEFAULT_RUN_NOW_POLL_DELAYS_MS: List<Long> = listOf(350L, 650L, 1_200L, 2_000L, 4_000L, 8_000L)
        private const val STARTING_RUN_TEXT: String = "Starting..."
        private const val RETRYING_RUN_TEXT: String = "Retrying now..."
        private val OPTIMISTIC_RUN_TEXTS: Set<String> = setOf(STARTING_RUN_TEXT, RETRYING_RUN_TEXT)
        internal const val KEY_COLLAPSED_PROJECT_IDS: String = "antigravity.kmp.collapsedProjectIds.v1"
        internal const val KEY_PINNED_PROJECT_IDS: String = "antigravity.kmp.pinnedProjectIds.v1"
        internal const val KEY_DISPLAY_OPTIONS: String = "antigravity.kmp.displayOptions.v1"
        internal const val KEY_SELECTED_PROJECT_BY_SCOPE: String = "antigravity.kmp.selectedProjectByScope.v1"
        internal const val SCOPE_KEY_ALL: String = "all"
        internal const val SCOPE_KEY_CLOUD: String = "cloud"
        internal const val SCOPE_KEY_LAST: String = "__last__"
        private val displayOptionsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        private val VERIFICATION_SEED_DIRECTORIES: Set<String> = setOf(
            "/",
            "/Users",
            "/Users/dev",
            "/Users/dev/workspace",
            "/Users/dev/workspace/ledger-svc",
            "/Users/dev/workspace/web-console",
            "/Users/dev/workspace/design-tokens",
            "/Users/dev/Documents",
            "/Users/dev/Desktop",
            "/Users/dev/.config",
        )

        public fun scopePersistenceKey(scope: AgentsHostFilterScope): String = when (scope) {
            AgentsHostFilterScope.AllHosts -> SCOPE_KEY_ALL
            AgentsHostFilterScope.AntigravityCloud -> SCOPE_KEY_CLOUD
            is AgentsHostFilterScope.LocalHost -> {
                val normName = scope.name.trim().lowercase()
                val normId = scope.id.trim().lowercase()
                "local:${normName.ifEmpty { normId }}"
            }
        }

        /**
         * Sheds non-essential auxiliary metadata RPCs (`GetRepoInfos`, `ReadProject`, `ListProjects`,
         * models, quota, config, automations) whenever the owning screen is hidden, the host circuit
         * is degraded (`SHEDDING` / `CIRCUIT_OPEN` / `HALF_OPEN`), or the device/transport is under pressure.
         */
        public fun shouldShedAuxiliaryMetadata(
            isScreenVisible: Boolean = true,
            circuitState: HostCircuitState = HostCircuitState.HEALTHY,
            isUnderPressure: Boolean = false,
        ): Boolean = !isScreenVisible ||
            circuitState != HostCircuitState.HEALTHY ||
            isUnderPressure

        /**
         * Classifies an empty/nil/failed primary RPC outcome strictly into [RpcFallbackOutcome]:
         * ONLY [RpcFallbackOutcome.CAPABILITY_UNSUPPORTED] permits trying a verified fallback transport.
         */
        public fun classifyFallbackOutcome(
            isCapabilitySupported: Boolean,
            error: Throwable? = null,
            returnedEmpty: Boolean = false,
        ): RpcFallbackOutcome {
            if (!isCapabilitySupported) return RpcFallbackOutcome.CAPABILITY_UNSUPPORTED
            if (error != null) {
                return if (ProtocolCompatibilityEngine.isMethodUnimplementedError(error)) {
                    RpcFallbackOutcome.CAPABILITY_UNSUPPORTED
                } else {
                    RpcFallbackOutcome.TEMPORARY_FAILURE
                }
            }
            return RpcFallbackOutcome.EMPTY_DATA
        }

        private fun loadPersistedSelectedProjectByScope(preferencesStore: KeyValuePreferencesStore): Map<String, String> {
            val raw = preferencesStore.getString(KEY_SELECTED_PROJECT_BY_SCOPE) ?: return emptyMap()
            return runCatching {
                Json.decodeFromString<Map<String, String>>(raw)
                    .filterValues { it.isNotBlank() }
            }.getOrDefault(emptyMap())
        }

        private fun loadPersistedCollapsedProjectIds(preferencesStore: KeyValuePreferencesStore): Set<String> {
            val raw = preferencesStore.getString(KEY_COLLAPSED_PROJECT_IDS) ?: return emptySet()
            return runCatching {
                Json.decodeFromString<List<String>>(raw).toSet()
            }.getOrDefault(emptySet())
        }

        private fun loadPersistedPinnedProjectIds(preferencesStore: KeyValuePreferencesStore): Set<String> {
            val raw = preferencesStore.getString(KEY_PINNED_PROJECT_IDS) ?: return emptySet()
            return runCatching {
                Json.decodeFromString<List<String>>(raw).toSet()
            }.getOrDefault(emptySet())
        }

        private fun loadPersistedDisplayOptions(preferencesStore: KeyValuePreferencesStore): AgentDisplayOptions {
            val raw = preferencesStore.getString(KEY_DISPLAY_OPTIONS) ?: return AgentDisplayOptions()
            return runCatching {
                displayOptionsJson.decodeFromString<AgentDisplayOptions>(raw)
            }.getOrDefault(AgentDisplayOptions())
        }
    }

    public fun updateNewProjectDraft(transform: (NewProjectDraft) -> NewProjectDraft) {
        _state.update { it.copy(newProjectDraft = transform(it.newProjectDraft)) }
    }

    @Throws(Throwable::class)
    public suspend fun refreshAutomations(
        client: AntigravityKmpRpcClient?,
        silent: Boolean = false,
        includeAllOnlineLocalHosts: Boolean = false,
        targetInstanceUuid: String? = null,
        isScreenVisible: Boolean = true,
        isUnderPressure: Boolean = false,
    ): List<AutomationItem> = readAutomations(
        client = client,
        silent = silent,
        includeAllOnlineLocalHosts = includeAllOnlineLocalHosts,
        targetInstanceUuid = targetInstanceUuid,
        isScreenVisible = isScreenVisible,
        isUnderPressure = isUnderPressure,
    )

    /**
     * @param onFailureBesideList for a list that was pulled: it got nothing new, and the rows it has stay without a banner.
     *   The page itself still says that the sign-in has expired, and why it is empty.
     */
    @Throws(Throwable::class)
    internal suspend fun readAutomations(
        client: AntigravityKmpRpcClient?,
        silent: Boolean = false,
        includeAllOnlineLocalHosts: Boolean = false,
        targetInstanceUuid: String? = null,
        isScreenVisible: Boolean = true,
        isUnderPressure: Boolean = false,
        onFailureBesideList: (() -> Unit)? = null,
    ): List<AutomationItem> {
        if (client == null) {
            onFailureBesideList?.invoke()
            return _state.value.automations
        }
        val targetHostKey = targetInstanceUuid?.trim()?.takeIf { it.isNotEmpty() } ?: client.host.instanceId
        val circuitState = client.heartbeatArbiter?.effectiveCircuitState(targetHostKey) ?: HostCircuitState.HEALTHY
        val pressureOrShedding = isUnderPressure || client.isWeakNetworkLink(targetHostKey)
        if ((silent && shouldShedAuxiliaryMetadata(isScreenVisible = isScreenVisible, circuitState = circuitState, isUnderPressure = pressureOrShedding)) ||
            circuitState == HostCircuitState.CIRCUIT_OPEN
        ) {
            onFailureBesideList?.invoke()
            return _state.value.automations
        }
        val askedAtMs = currentTimeMillis()
        val fetchSeq = automationsFetchSequence.updateAndGet { it + 1L }
        val readGeneration = _state.updateAndGet {
            if (silent) it else it.copy(isLoadingAutomations = true)
        }.automationsReadGeneration
        return try {
            coroutineScope {
                val automationsDeferred = async {
                    client.loadAutomations(
                        includeAllOnlineLocalHosts = includeAllOnlineLocalHosts,
                        targetInstanceUuid = targetInstanceUuid,
                        isUserWaiting = !silent,
                    )
                }
                val optionsDeferred = async {
                    try {
                        client.listCloudTriggerOptions()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    }
                }
                val result = automationsDeferred.await()
                // Commit automations immediately once fetched so slow `ListTriggerOptions`
                // never holds the Automations list or loading indicator hostage.
                var lostComputers = emptySet<String>()
                var appliedCommit = false
                val committed = _state.updateAndGet { prev ->
                    lostComputers = emptySet()
                    appliedCommit = false
                    if (prev.automationsReadGeneration != readGeneration || fetchSeq < prev.lastAppliedAutomationsFetchSeq) {
                        return@updateAndGet prev
                    }
                    appliedCommit = true
                    val remote = result.itemsKeepingUnavailable(prev.automations)
                    lostComputers = prev.automations.computers(client) - remote.computers(client)
                    prev.copy(
                        automations = remote,
                        selectedAutomationId = prev.selectedAutomationId.takeIf { id ->
                            remote.any { it.id == id }
                        } ?: remote.firstOrNull()?.id.orEmpty(),
                        isLoadingAutomations = false,
                        hasLoadedAutomations = true,
                        unavailableAutomationHosts = result.unavailableHosts,
                        automationsLoadError = null,
                        automationsLoadFailure = null,
                        lastCapabilityError = null,
                        automationSetupIssue = prev.automationSetupIssue?.stillOpenIn(remote),
                        lastAppliedAutomationsFetchSeq = fetchSeq,
                    )
                }
                if (appliedCommit && committed.automationsReadGeneration == readGeneration) {
                    automationsReadAt.update {
                        it.copy(page = askedAtMs, onlyComputerOfPage = targetInstanceUuid?.trim()?.takeIf(String::isNotEmpty))
                    }
                    forgetReadsOf(lostComputers)
                }
                val optionsSnapshot = optionsDeferred.await()
                if (optionsSnapshot != null) {
                    _state.update { prev ->
                        val nextAuth = if (prev.isAuthorizingCloudTriggers || prev.isAwaitingCloudTriggerOAuthReturn) {
                            optionsSnapshot.clearingOneTimeAuthorizeUri(prev.pendingCloudTriggerOAuthOptionId)
                        } else {
                            optionsSnapshot
                        }
                        prev.copy(cloudTriggerAuthState = nextAuth)
                    }
                }
                committed.automations
            }
        } catch (e: CancellationException) {
            if (!silent) endLoadingAutomations(readGeneration)
            throw e
        } catch (e: Throwable) {
            if (!silent) endLoadingAutomations(readGeneration)
            // An expired sign-in stays until the user acts on it, so even a quiet refresh has to say so.
            val isAboutCurrentHosts = _state.value.automationsReadGeneration == readGeneration
            // A banner that is there already says the newest reason itself.
            val isSaidBesideList = onFailureBesideList != null &&
                _state.value.let { it.automations.isNotEmpty() && it.automationsLoadError == null }
            if (isAboutCurrentHosts && (e is AntigravityRpcError.Unauthorized || (!silent && !isSaidBesideList))) {
                keepLoadFailure(e, client)
            } else if (isAboutCurrentHosts) {
                onFailureBesideList?.invoke()
            }
            _state.value.automations
        }
    }

    /**
     * Asks one computer for its automations, because a reply names one that isn't known here. What is listed of the other
     * computers stays. Throws when it answers with an error that nothing else on screen tells.
     *
     * @param isUserWaiting asks also while the computer recovers, as the page does
     * @return `false` when it wasn't asked, or nobody needs the answer any more
     */
    @Throws(Throwable::class)
    internal suspend fun readAutomationsOf(
        client: AntigravityKmpRpcClient,
        computer: String,
        isActiveComputer: Boolean,
        isUserWaiting: Boolean,
    ): Boolean {
        val circuitState = client.heartbeatArbiter?.effectiveCircuitState(computer) ?: HostCircuitState.HEALTHY
        val isPutOff = !isUserWaiting &&
            shouldShedAuxiliaryMetadata(circuitState = circuitState, isUnderPressure = client.isWeakNetworkLink(computer))
        if (isPutOff || circuitState == HostCircuitState.CIRCUIT_OPEN) return false
        val askedAtMs = currentTimeMillis()
        val readGeneration = _state.value.automationsReadGeneration
        val result = try {
            client.loadAutomations(targetInstanceUuid = computer, isUserWaiting = isUserWaiting)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (_state.value.automationsReadGeneration != readGeneration) return false
            // It has no automations at all, and their page says so.
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) return true
            if (e !is AntigravityRpcError.Unauthorized) throw e
            keepLoadFailure(e, client)
            return true
        }
        val missing = result.unavailableHosts.firstOrNull { it.instanceUuid == computer }
        if (missing?.isOffline == true || _state.value.automationsReadGeneration != readGeneration) return false
        check(missing == null) { "The computer did not send its automations" }
        val origins = if (isActiveComputer) setOf(computer, "") else setOf(computer)
        _state.update { prev ->
            if (prev.automationsReadGeneration != readGeneration) return@update prev
            prev.copy(automations = result.itemsReplacing(origins, prev.automations))
        }
        automationsReadAt.update { it.copy(byComputer = it.byComputer + (computer to askedAtMs)) }
        return true
    }

    private fun List<AutomationItem>.computers(client: AntigravityKmpRpcClient): Set<String> =
        mapTo(mutableSetOf()) { it.originInstanceUuid?.trim()?.ifEmpty { null } ?: client.host.instanceId }

    /** Their automations are no longer listed, so a reply that names one has to ask again. */
    private fun forgetReadsOf(computers: Set<String>) {
        if (computers.isEmpty()) return
        automationsReadAt.update { it.copy(byComputer = it.byComputer - computers) }
        repliesLookedAt.update { it - computers }
        // Last, because whoever sees it looks at the replies at once.
        _state.update { it.copy(automationLosses = it.automationLosses + 1) }
    }

    /** When the list of [computer] was last asked for, here or by the Automations page. Null when it never answered. */
    internal fun automationsReadAtMs(computer: String): Long? {
        val readAt = automationsReadAt.value
        val isOnPage = _state.value.unavailableAutomationHosts.none { it.instanceUuid == computer } &&
            (readAt.onlyComputerOfPage == null || readAt.onlyComputerOfPage == computer)
        return listOfNotNull(readAt.byComputer[computer], readAt.page.takeIf { isOnPage }).maxOrNull()
    }

    /** The page says it itself, so it isn't a notice as well. */
    private suspend fun keepLoadFailure(error: Throwable, client: AntigravityKmpRpcClient) {
        val message = client.failureSentence(error, HostCapability.SIDECAR_AUTOMATIONS, language())
        _state.update {
            it.copy(
                automationsLoadError = message,
                automationsLoadFailure = failureToShow(error, client.channel),
                lastCapabilityError = message,
                capabilityErrorAutomationId = null,
            )
        }
    }

    /** A computer without this request has answered, too: with an error. */
    private fun failureToShow(error: Throwable, channel: RemoteConnectionChannel): SheetListFailure =
        SheetListFailure.from(error, channel)
            ?: SheetListFailure(SheetListFailure.Kind.OTHER, detail = error.message.orEmpty())

    private fun endLoadingAutomations(readGeneration: Int) {
        _state.update {
            if (it.automationsReadGeneration == readGeneration) it.copy(isLoadingAutomations = false) else it
        }
    }

    public fun forgetUnavailableAutomationHosts(instanceUuids: Set<String>) {
        _state.update { prev ->
            prev.copy(
                unavailableAutomationHosts = prev.unavailableAutomationHosts.filterNot { it.instanceUuid in instanceUuids },
            )
        }
    }

    /** Forgets what the last read covered. The listed automations stay until the next read. */
    public fun resetAutomationReadStatus() {
        automationsReadAt.value = AutomationsReadAt()
        repliesLookedAt.value = emptyMap()
        _state.update {
            it.copy(
                automationsReadGeneration = it.automationsReadGeneration + 1,
                isLoadingAutomations = false,
                hasLoadedAutomations = false,
                unavailableAutomationHosts = emptyList(),
                automationsLoadError = null,
                automationsLoadFailure = null,
                automationSetupIssue = null,
            )
        }
    }

    /** Shows [issue], unless the computer was switched after [readGeneration]: it is about the previous one. */
    internal fun reportAutomationSetupIssue(
        issue: AutomationSetupIssue,
        readGeneration: Int = _state.value.automationsReadGeneration,
    ) {
        _state.update { if (it.automationsReadGeneration == readGeneration) it.copy(automationSetupIssue = issue) else it }
    }

    public fun dismissAutomationSetupIssue() {
        _state.update { it.copy(automationSetupIssue = null) }
    }

    @Throws(Throwable::class)
    public suspend fun refreshCloudTriggerAuthState(
        client: AntigravityKmpRpcClient?,
    ): CloudTriggerAuthState {
        if (client == null) return _state.value.cloudTriggerAuthState
        return try {
            val latest = client.listCloudTriggerOptions()
            _state.update { prev ->
                val nextAuth = if (prev.isAuthorizingCloudTriggers || prev.isAwaitingCloudTriggerOAuthReturn) {
                    latest.clearingOneTimeAuthorizeUri(prev.pendingCloudTriggerOAuthOptionId)
                } else {
                    latest
                }
                prev.copy(cloudTriggerAuthState = nextAuth)
            }
            _state.value.cloudTriggerAuthState
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            _state.value.cloudTriggerAuthState
        }
    }

    /**
     * Resolves and strictly validates a one-time Google OAuth offline consent URL (`https://accounts.google.com/...`)
     * for Cloud Automations, clears the one-time URI from memory immediately, and arms foreground return polling.
     */
    @Throws(Throwable::class)
    public suspend fun beginCloudTriggerOAuthAuthorization(
        client: AntigravityKmpRpcClient?,
        optionId: String? = null,
    ): String? {
        if (client == null) {
            _state.update {
                it.copy(
                    cloudTriggerAuthNotice = "Failed to refresh credentials",
                    cloudTriggerAuthNoticeIsError = true,
                )
            }
            return null
        }
        _state.update {
            it.copy(
                isAuthorizingCloudTriggers = true,
                cloudTriggerAuthNotice = null,
                cloudTriggerAuthNoticeIsError = false,
            )
        }
        try {
            var snapshot = _state.value.cloudTriggerAuthState
            val currentAutomations = _state.value.automations
            val targetOptionId = optionId?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (snapshot.isGlobalOAuthConsentRequired) null else snapshot.pendingOptionIds(currentAutomations).firstOrNull()
            var candidateUri = snapshot.resolveAuthorizeUri(targetOptionId)
            if (candidateUri == null) {
                snapshot = client.listCloudTriggerOptions()
                _state.update { it.copy(cloudTriggerAuthState = snapshot) }
                val refreshedTarget = optionId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: if (snapshot.isGlobalOAuthConsentRequired) null else snapshot.pendingOptionIds(currentAutomations).firstOrNull()
                val stillRequired = if (refreshedTarget != null && !snapshot.isGlobalOAuthConsentRequired) {
                    snapshot.options.any { it.id == refreshedTarget && it.oauthConsentRequired }
                } else {
                    snapshot.needsOAuthConsent(currentAutomations)
                }
                if (!stillRequired) {
                    _state.update {
                        it.copy(
                            isAuthorizingCloudTriggers = false,
                            isAwaitingCloudTriggerOAuthReturn = false,
                            pendingCloudTriggerOAuthOptionId = null,
                            cloudTriggerAuthNotice = "Refreshed credentials for all automations.",
                            cloudTriggerAuthNoticeIsError = false,
                        )
                    }
                    return null
                }
                candidateUri = snapshot.resolveAuthorizeUri(refreshedTarget)
            }

            // Immediately scrub one-time authorize URI from memory regardless of validation outcome.
            _state.update { prev ->
                prev.copy(cloudTriggerAuthState = prev.cloudTriggerAuthState.clearingOneTimeAuthorizeUri(targetOptionId))
            }

            val validated = CloudTriggerOAuthValidator.validateAuthorizeUri(candidateUri)
            if (validated == null) {
                _state.update {
                    it.copy(
                        isAuthorizingCloudTriggers = false,
                        isAwaitingCloudTriggerOAuthReturn = false,
                        pendingCloudTriggerOAuthOptionId = null,
                        cloudTriggerAuthNotice = "OAuth authorization URL is not available for remote automations.",
                        cloudTriggerAuthNoticeIsError = true,
                    )
                }
                return null
            }

            _state.update {
                it.copy(
                    isAuthorizingCloudTriggers = false,
                    isAwaitingCloudTriggerOAuthReturn = true,
                    pendingCloudTriggerOAuthOptionId = targetOptionId,
                )
            }
            return validated
        } catch (e: CancellationException) {
            _state.update { it.copy(isAuthorizingCloudTriggers = false) }
            throw e
        } catch (_: Throwable) {
            _state.update {
                it.copy(
                    isAuthorizingCloudTriggers = false,
                    isAwaitingCloudTriggerOAuthReturn = false,
                    pendingCloudTriggerOAuthOptionId = null,
                    cloudTriggerAuthNotice = "Failed to refresh credentials",
                    cloudTriggerAuthNoticeIsError = true,
                )
            }
            return null
        }
    }

    /**
     * Polls `ListTriggerOptions` with upstream's backoff (`[2s, 4s, 8s, 16s, 30s]`) after the user
     * returns from the system browser OAuth consent page.
     */
    @Throws(Throwable::class)
    public suspend fun pollCloudTriggerOAuthCompletion(
        client: AntigravityKmpRpcClient?,
        includeAllOnlineLocalHosts: Boolean = true,
        backoffDelaysMs: List<Long> = DEFAULT_OAUTH_POLL_BACKOFF_MS,
    ): Boolean {
        if (client == null || !_state.value.isAwaitingCloudTriggerOAuthReturn) return false
        val targetOptionId = _state.value.pendingCloudTriggerOAuthOptionId

        fun isStillRequired(snapshot: CloudTriggerAuthState, automations: List<AutomationItem>): Boolean {
            return if (targetOptionId != null && !snapshot.isGlobalOAuthConsentRequired) {
                snapshot.options.any { it.id == targetOptionId && it.oauthConsentRequired }
            } else {
                snapshot.needsOAuthConsent(automations)
            }
        }

        _state.update { it.copy(isAuthorizingCloudTriggers = true) }
        try {
            val attempts = listOf(0L) + backoffDelaysMs
            for (waitMs in attempts) {
                if (waitMs > 0L) delay(waitMs)
                if (!_state.value.isAwaitingCloudTriggerOAuthReturn) {
                    _state.update { it.copy(isAuthorizingCloudTriggers = false) }
                    return false
                }
                val latest = try {
                    client.listCloudTriggerOptions()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                } ?: continue

                _state.update { it.copy(cloudTriggerAuthState = latest) }
                val currentAutomations = _state.value.automations
                if (!isStillRequired(latest, currentAutomations)) {
                    // Best-effort renew active triggers for newly consented option, matching upstream web behavior.
                    if (targetOptionId != null) {
                        val activeIds = currentAutomations
                            .filter { it.isEnabled && it.optionId == targetOptionId }
                            .map { it.id }
                        if (activeIds.isNotEmpty()) {
                            performLiveCapabilityWrite(
                                client = client,
                                capability = HostCapability.SIDECAR_AUTOMATIONS,
                                onUnsupported = {},
                                rollback = {},
                            ) { rpc ->
                                rpc.renewCloudTriggerCredentials(triggerIds = activeIds)
                            }
                        }
                    }
                    refreshAutomations(
                        client = client,
                        silent = true,
                        includeAllOnlineLocalHosts = includeAllOnlineLocalHosts,
                    )
                    _state.update {
                        it.copy(
                            isAuthorizingCloudTriggers = false,
                            isAwaitingCloudTriggerOAuthReturn = false,
                            pendingCloudTriggerOAuthOptionId = null,
                            cloudTriggerAuthNotice = "Refreshed credentials for all automations.",
                            cloudTriggerAuthNoticeIsError = false,
                        )
                    }
                    return true
                }
            }

            _state.update {
                it.copy(
                    isAuthorizingCloudTriggers = false,
                    isAwaitingCloudTriggerOAuthReturn = false,
                    pendingCloudTriggerOAuthOptionId = null,
                    cloudTriggerAuthNotice = "Account connection was not completed.",
                    cloudTriggerAuthNoticeIsError = false,
                )
            }
            return false
        } catch (e: CancellationException) {
            _state.update { it.copy(isAuthorizingCloudTriggers = false) }
            throw e
        }
    }

    @Throws(Throwable::class)
    public suspend fun renewCloudTriggerCredentials(
        client: AntigravityKmpRpcClient?,
        triggerIds: List<String> = emptyList(),
        includeAllOnlineLocalHosts: Boolean = true,
    ): CloudTriggerRenewCredentialsResult? {
        if (client == null || _state.value.isRenewingTriggerCredentials) return null
        _state.update {
            it.copy(
                isRenewingTriggerCredentials = true,
                cloudTriggerAuthNotice = null,
                cloudTriggerAuthNoticeIsError = false,
            )
        }
        var writeFailed = false
        return try {
            val result = performLiveCapabilityWrite(
                client = client,
                capability = HostCapability.SIDECAR_AUTOMATIONS,
                failed = failedWrite(DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID) { lang -> lang.t("refresh credentials", "刷新凭证") },
                onUnsupported = { msg ->
                    writeFailed = true
                    recordCapabilityError(msg)
                    _state.update {
                        it.copy(
                            cloudTriggerAuthNotice = "Failed to refresh credentials",
                            cloudTriggerAuthNoticeIsError = true,
                        )
                    }
                },
                rollback = { writeFailed = true },
            ) { rpc ->
                rpc.renewCloudTriggerCredentials(triggerIds = triggerIds)
            }
            if (!writeFailed && result != null) {
                refreshAutomations(
                    client = client,
                    silent = true,
                    includeAllOnlineLocalHosts = includeAllOnlineLocalHosts,
                )
                _state.update {
                    it.copy(
                        isRenewingTriggerCredentials = false,
                        cloudTriggerAuthNotice = "Refreshed credentials for all automations.",
                        cloudTriggerAuthNoticeIsError = false,
                    )
                }
            } else {
                _state.update { it.copy(isRenewingTriggerCredentials = false) }
            }
            result
        } catch (e: CancellationException) {
            _state.update { it.copy(isRenewingTriggerCredentials = false) }
            throw e
        }
    }

    public fun clearCloudTriggerAuthNotice() {
        _state.update {
            it.copy(
                cloudTriggerAuthNotice = null,
                cloudTriggerAuthNoticeIsError = false,
            )
        }
    }

    public fun resetCloudTriggerAuthState() {
        _state.update {
            it.copy(
                cloudTriggerAuthState = CloudTriggerAuthState(),
                isAuthorizingCloudTriggers = false,
                isAwaitingCloudTriggerOAuthReturn = false,
                pendingCloudTriggerOAuthOptionId = null,
                isRenewingTriggerCredentials = false,
                cloudTriggerAuthNotice = null,
                cloudTriggerAuthNoticeIsError = false,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun createProject(
        client: AntigravityKmpRpcClient?,
        draft: NewProjectDraft = _state.value.newProjectDraft,
    ): ProjectWorkspace {
        val isCloud = draft.runsOn == ProjectRuntimeTarget.CLOUD
        val slug = draft.resolvedProjectName()
        val effectiveRepo = if (isCloud && draft.source == dev.antigravity.shared.model.ProjectSourceKind.GITHUB_REPO) {
            draft.selectedRepo
        } else {
            null
        }
        val repoPath = effectiveRepo?.fullName ?: slug
        val pathDisplay = if (isCloud) "cloud://$repoPath" else draft.resolvedLocalPathDisplay(slug)
        val workspaceUri = if (isCloud) "cloud://$repoPath" else draft.resolvedLocalWorkspaceUri(slug)
        val branch = effectiveRepo?.defaultBranch ?: "main"
        val resolvedHostName = if (isCloud) {
            "Antigravity"
        } else {
            draft.targetHostName.trim().ifBlank { "Desktop" }
        }
        val resolvedInstanceUuid = if (isCloud) {
            null
        } else {
            draft.targetHostId?.trim()?.takeIf { it.isNotEmpty() }
        }

        val optimistic = ProjectWorkspace(
            id = slug,
            name = slug,
            pathDisplay = pathDisplay,
            workspaceUri = workspaceUri,
            runtime = draft.runsOn,
            hostName = resolvedHostName,
            activeBranch = branch,
            worktrees = listOf(branch),
            isExpandedInHome = true,
            rulesAndSkillsCount = 4,
            originInstanceUuid = resolvedInstanceUuid,
        )

        val previousProjects = _state.value.projects
        val previousSelectedId = _state.value.selectedProjectId
        val previousIsFallback = selectedProjectIsFallback
        selectedProjectIsFallback = false
        _state.update { prev ->
            val updated = if (prev.projects.any { it.id == optimistic.id }) {
                prev.projects.map { if (it.id == optimistic.id) optimistic else it }
            } else {
                prev.projects + optimistic
            }
            prev.copy(
                projects = updated,
                selectedProjectId = optimistic.id,
                lastCapabilityError = null,
            )
        }

        val remote = performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.CONVERSATION_ANNOTATIONS,
            failed = failedWrite(if (isCloud) DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID else resolvedInstanceUuid) { lang ->
                lang.t("create the project", "创建项目")
            },
            onUnsupported = ::recordCapabilityError,
            rollback = {
                selectedProjectIsFallback = previousIsFallback
                _state.update {
                    it.copy(
                        projects = previousProjects,
                        selectedProjectId = previousSelectedId,
                    )
                }
            },
        ) { rpc ->
            rpc.createProjectWorkspace(draft)
        }

        if (remote != null) {
            selectedProjectIsFallback = false
            _state.update { prev ->
                val updated = prev.projects.map { proj ->
                    if (proj.id == optimistic.id) remote else proj
                }
                prev.copy(projects = updated, selectedProjectId = remote.id)
            }
            return remote
        }
        return optimistic
    }

    private fun allVerificationDirectories(): Set<String> =
        VERIFICATION_SEED_DIRECTORIES + verificationCreatedDirectories

    @Throws(Throwable::class)
    public suspend fun fetchRemoteHomeDirectory(
        client: AntigravityKmpRpcClient?,
        targetHostId: String? = null,
        isVerificationMode: Boolean = false,
    ): String {
        if (isVerificationMode || client == null) return "/Users/dev"
        val home = client.fetchRemoteHomeDirectory(instanceUuidOverride = targetHostId)
        return home?.trim()?.takeIf { it.isNotEmpty() } ?: "/"
    }

    @Throws(Throwable::class)
    public suspend fun readRemoteDirectory(
        client: AntigravityKmpRpcClient?,
        path: String,
        targetHostId: String? = null,
        isVerificationMode: Boolean = false,
    ): List<RemoteDirectoryEntry> {
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        if (isVerificationMode || client == null) {
            return allVerificationDirectories()
                .filter { candidate ->
                    candidate != normalized && RemoteFolderPathUtils.parentPath(candidate) == normalized
                }
                .map { candidate ->
                    RemoteDirectoryEntry(
                        uri = RemoteFolderPathUtils.pathToFileUri(candidate),
                        path = candidate,
                        name = RemoteFolderPathUtils.basename(candidate),
                        isDirectory = true,
                    )
                }
                .sortedWith(
                    compareBy<RemoteDirectoryEntry> { it.isHidden }
                        .thenBy { it.name.lowercase() },
                )
        }
        return client.readRemoteDirectory(pathOrUri = normalized, instanceUuidOverride = targetHostId)
    }

    @Throws(Throwable::class)
    public suspend fun resolveRemotePathStat(
        client: AntigravityKmpRpcClient?,
        path: String,
        targetHostId: String? = null,
        isVerificationMode: Boolean = false,
    ): RemotePathStat {
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        val uri = RemoteFolderPathUtils.pathToFileUri(normalized)
        if (isVerificationMode || client == null) {
            val exists = allVerificationDirectories().contains(normalized)
            return RemotePathStat(exists = exists, isDirectory = exists, normalizedUri = uri, path = normalized)
        }
        return client.resolveRemotePathStat(pathOrUri = normalized, instanceUuidOverride = targetHostId)
    }

    @Throws(Throwable::class)
    public suspend fun createRemoteDirectory(
        client: AntigravityKmpRpcClient?,
        path: String,
        targetHostId: String? = null,
        isVerificationMode: Boolean = false,
    ): String {
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        if (isVerificationMode || client == null) {
            var cursor: String? = normalized
            while (cursor != null) {
                verificationCreatedDirectories.add(cursor)
                cursor = RemoteFolderPathUtils.parentPath(cursor)
            }
            return normalized
        }
        return client.createRemoteDirectory(pathOrUri = normalized, instanceUuidOverride = targetHostId)
    }

    @Throws(Throwable::class)
    public suspend fun createAutomationFromPrompt(
        client: AntigravityKmpRpcClient?,
        prompt: String,
        projectSlug: String = "",
    ): AutomationItem? {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return null

        val optimistic = AutomationItem(
            id = "auto-${currentTimeMillis()}-${Random.nextInt(100, 999)}",
            title = trimmed.take(64),
            projectSlug = projectSlug,
            scheduleSummary = "$projectSlug · Scheduled · Pro",
            section = AutomationSectionKind.SCHEDULED,
            nextRunText = "Tomorrow, 09:00",
            lastRunText = "Created",
            lastRunAtEpochMs = currentTimeMillis(),
            needsReview = false,
            isRunningNow = false,
            prompt = trimmed,
            isEnabled = true,
            isScheduleBuiltin = true,
        )

        val previous = _state.value.automations
        val readGeneration = _state.value.automationsReadGeneration
        _state.update { prev ->
            prev.copy(
                automations = listOf(optimistic) + prev.automations,
                lastCapabilityError = null,
            )
        }

        val remote = performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            failed = failedWrite(null) { lang -> lang.t("create the automation", "创建自动化") },
            onUnsupported = { recordCapabilityError(it, automationId = optimistic.id) },
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.createAutomation(prompt = trimmed, projectSlug = projectSlug)
        }

        if (remote != null) {
            _state.update { prev ->
                prev.copy(
                    automations = prev.automations.map { item ->
                        if (item.id == optimistic.id) remote else item
                    },
                )
            }
            remote.setupIssue?.let { reportAutomationSetupIssue(it, readGeneration) }
            return remote
        }
        return optimistic
    }

    /** @param originInstanceUuid the computer it was shown for, empty for the active one. Null: the first with this id. */
    @Throws(Throwable::class)
    public suspend fun runAutomationNow(
        client: AntigravityKmpRpcClient?,
        automationId: String,
        followUpPollDelaysMs: List<Long> = emptyList(),
        originInstanceUuid: String? = null,
        onRunDetected: (suspend () -> Unit)? = null,
    ) {
        val previous = _state.value.automations
        val target = automationTarget(automationId, originInstanceUuid)
        val targetBefore = target.item
        val baselineTopRun = targetBefore?.recentRuns?.firstOrNull {
            it.status != dev.antigravity.shared.model.AutomationRunStatus.STARTING
        }
        val baselineTopRunId = baselineTopRun?.id
        val baselineCascadeId = targetBefore?.lastRunCascadeId ?: baselineTopRun?.cascadeId
        val baselineCount = targetBefore?.recentRuns?.count {
            it.status != dev.antigravity.shared.model.AutomationRunStatus.STARTING
        } ?: 0

        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (target.isSame(item)) {
                        val startingRun = dev.antigravity.shared.model.AutomationRunRecord(
                            id = "starting-$automationId",
                            status = dev.antigravity.shared.model.AutomationRunStatus.STARTING,
                            summary = "Waiting for host to record this run…",
                            canRetry = false,
                            cascadeId = null,
                            atEpochMs = currentTimeMillis(),
                        )
                        val withoutStaleStarting = item.recentRuns.filterNot {
                            it.id == startingRun.id || it.status == dev.antigravity.shared.model.AutomationRunStatus.STARTING
                        }
                        item.copy(
                            isRunningNow = true,
                            lastRunText = STARTING_RUN_TEXT,
                            lastRunAtEpochMs = 0L,
                            recentRuns = listOf(startingRun) + withoutStaleStarting,
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = target.originInstanceUuid
        var writeFailed = false
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            failed = failedWrite(targetOrigin) { lang -> lang.t("run the automation", "运行自动化") },
            onUnsupported = { msg ->
                writeFailed = true
                recordCapabilityError(msg, automationId)
            },
            rollback = {
                writeFailed = true
                _state.update { it.copy(automations = previous) }
            },
        ) { rpc ->
            rpc.triggerAutomationNow(automationId = automationId, instanceUuidOverride = targetOrigin)
        }
        if (writeFailed || client == null) return
        pollTriggeredAutomationRun(
            client = client,
            target = target,
            baselineTopRunId = baselineTopRunId,
            baselineCascadeId = baselineCascadeId,
            baselineCount = baselineCount,
            pollDelaysMs = followUpPollDelaysMs,
            onRunDetected = onRunDetected,
        )
    }

    /**
     * Targeted, low-latency post-run refresh:
     * - For local Desktop sidecars, polls ONLY `GetSidecarEvents(sidecarId)` (1 tiny RPC) with
     *   short adaptive backoff and exits immediately as soon as the new run record appears.
     * - For Cloud triggers, reads only the Cloud automations and exits as soon as `recentRuns`/`lastRunCascadeId` advances.
     */
    private suspend fun pollTriggeredAutomationRun(
        client: AntigravityKmpRpcClient,
        target: AutomationTarget,
        baselineTopRunId: String?,
        baselineCascadeId: String?,
        baselineCount: Int,
        pollDelaysMs: List<Long>,
        onRunDetected: (suspend () -> Unit)?,
    ) {
        if (pollDelaysMs.isEmpty()) return
        val detected = try {
            waitForTriggeredRun(
                client, target, baselineTopRunId, baselineCascadeId, baselineCount, pollDelaysMs,
            )
        } catch (e: CancellationException) {
            showAwaitingRunReport(target)
            throw e
        }
        if (!detected) {
            showAwaitingRunReport(target)
            return
        }
        try {
            onRunDetected?.invoke()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort post-run summary refresh
        }
    }

    /** Polls until the host reports the triggered run; `false` when it did not within [pollDelaysMs]. */
    private suspend fun waitForTriggeredRun(
        client: AntigravityKmpRpcClient,
        target: AutomationTarget,
        baselineTopRunId: String?,
        baselineCascadeId: String?,
        baselineCount: Int,
        pollDelaysMs: List<Long>,
    ): Boolean {
        val automationId = target.automationId
        val targetOrigin = target.originInstanceUuid
        val isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId = automationId,
            originInstanceUuid = targetOrigin,
        )
        for (waitMs in pollDelaysMs) {
            if (waitMs > 0L) delay(waitMs)
            if (!isCloudTrigger) {
                val runs = try {
                    client.fetchSidecarRunRecords(
                        sidecarId = automationId,
                        instanceUuidOverride = targetOrigin,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AntigravityRpcError.Unauthorized) {
                    recordCapabilityError(client.couldntLoadRun(e, targetOrigin), automationId)
                    return false
                } catch (_: Throwable) {
                    continue
                }
                val top = runs.firstOrNull()
                val hasNewRun = top != null && (
                    top.id != baselineTopRunId ||
                        (top.cascadeId != null && top.cascadeId != baselineCascadeId) ||
                        runs.size > baselineCount
                    )
                if (hasNewRun) {
                    applyTargetedAutomationRuns(target, runs)
                    return true
                }
            } else {
                val updated = try {
                    client.listAutomations(targetInstanceUuid = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AntigravityRpcError.Unauthorized) {
                    recordCapabilityError(client.couldntLoadRun(e, targetOrigin), automationId)
                    return false
                } catch (_: Throwable) {
                    continue
                }.firstOrNull { it.id == automationId } ?: continue
                val top = updated.recentRuns.firstOrNull()
                val hasNewRun = top != null && (
                    top.id != baselineTopRunId ||
                        (updated.lastRunCascadeId != null && updated.lastRunCascadeId != baselineCascadeId) ||
                        updated.recentRuns.size > baselineCount
                    )
                if (hasNewRun) {
                    replaceAutomation(target, updated)
                    return true
                }
            }
        }
        return false
    }

    private suspend fun AntigravityKmpRpcClient.couldntLoadRun(error: Throwable, instanceUuid: String?): String {
        val failed = failedWrite(instanceUuid) { lang -> lang.t("load the run", "加载这次运行") }
        return failureSentence(error, HostCapability.SIDECAR_AUTOMATIONS, failed)
    }

    private fun failedWrite(instanceUuid: String?, couldnt: (AppLanguage) -> String): FailedWrite {
        val lang = language()
        return FailedWrite(couldnt(lang), computerName(instanceUuid), lang, instanceUuid)
    }

    private fun replaceAutomation(target: AutomationTarget, updated: AutomationItem) {
        _state.update { prev ->
            prev.copy(automations = prev.automations.map { if (target.isSame(it)) updated else it })
        }
    }

    private fun automationTarget(automationId: String, originInstanceUuid: String?): AutomationTarget {
        val item = _state.value.automations.automationOn(originInstanceUuid, automationId)
        // Also when the list has lost it since: never the computer that has one with the same id.
        return AutomationTarget(automationId, originInstanceUuid?.ifBlank { null } ?: item?.originInstanceUuid, item)
    }

    /** Ends the "Starting…" state without hiding that the host accepted the run. */
    private fun showAwaitingRunReport(target: AutomationTarget) {
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (target.isSame(item) && item.lastRunText in OPTIMISTIC_RUN_TEXTS) {
                        item.copy(
                            isRunningNow = false,
                            lastRunText = AutomationItem.AWAITING_RUN_REPORT_TEXT,
                            lastRunAtEpochMs = currentTimeMillis(),
                            recentRuns = item.recentRuns.filterNot {
                                it.status == dev.antigravity.shared.model.AutomationRunStatus.STARTING
                            },
                        )
                    } else {
                        item
                    }
                },
            )
        }
    }

    private fun applyTargetedAutomationRuns(
        target: AutomationTarget,
        runs: List<dev.antigravity.shared.model.AutomationRunRecord>,
    ) {
        val latest = runs.firstOrNull() ?: return
        val latestErr = if (latest.status == dev.antigravity.shared.model.AutomationRunStatus.FAILED) {
            latest.summary.takeIf { it.isNotBlank() }
        } else {
            null
        }
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (target.isSame(item)) {
                        item.copy(
                            isRunningNow = latest.status == dev.antigravity.shared.model.AutomationRunStatus.RUNNING,
                            needsReview = item.needsReview || latestErr != null,
                            lastError = latestErr ?: item.lastError,
                            lastRunCascadeId = latest.cascadeId ?: item.lastRunCascadeId,
                            lastRunText = latest.status.displayTitle,
                            lastRunAtEpochMs = latest.atEpochMs,
                            recentRuns = runs,
                        )
                    } else {
                        item
                    }
                },
            )
        }
    }

    /** @param originInstanceUuid the computer it was shown for, empty for the active one. Null: the first with this id. */
    @Throws(Throwable::class)
    public suspend fun resumeAutomation(
        client: AntigravityKmpRpcClient?,
        automationId: String,
        originInstanceUuid: String? = null,
    ) {
        val previous = _state.value.automations
        val target = automationTarget(automationId, originInstanceUuid)
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (target.isSame(item)) {
                        val restoredSection = if (item.isScheduleBuiltin) {
                            AutomationSectionKind.SCHEDULED
                        } else {
                            AutomationSectionKind.ALWAYS_ON
                        }
                        item.copy(
                            section = restoredSection,
                            isEnabled = true,
                            nextRunText = when {
                                restoredSection == AutomationSectionKind.ALWAYS_ON -> "Listening"
                                item.nextRunText.equals("Paused", ignoreCase = true) -> "Tomorrow, 08:00"
                                else -> item.nextRunText
                            },
                            lastRunText = "Resumed",
                            lastRunAtEpochMs = currentTimeMillis(),
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = target.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            failed = failedWrite(targetOrigin) { lang -> lang.t("resume the automation", "恢复自动化") },
            onUnsupported = { recordCapabilityError(it, automationId) },
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.setAutomationPaused(
                automationId = automationId,
                paused = false,
                instanceUuidOverride = targetOrigin,
            )
            // Only now: when the computer refuses again, the notice has to stay.
            _state.update { prev ->
                prev.copy(
                    automationSetupIssue = prev.automationSetupIssue?.let { issue ->
                        if (issue.automationId == automationId) issue.withoutEnabling() else issue
                    },
                )
            }
        }
    }

    /** @param originInstanceUuid the computer it was shown for, empty for the active one. Null: the first with this id. */
    @Throws(Throwable::class)
    public suspend fun pauseAutomation(
        client: AntigravityKmpRpcClient?,
        automationId: String,
        originInstanceUuid: String? = null,
    ) {
        val previous = _state.value.automations
        val target = automationTarget(automationId, originInstanceUuid)
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (target.isSame(item)) {
                        item.copy(
                            section = AutomationSectionKind.PAUSED,
                            isEnabled = false,
                            isRunningNow = false,
                            nextRunText = "Paused",
                            lastRunText = "Paused",
                            lastRunAtEpochMs = currentTimeMillis(),
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = target.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            failed = failedWrite(targetOrigin) { lang -> lang.t("pause the automation", "暂停自动化") },
            onUnsupported = { recordCapabilityError(it, automationId) },
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.setAutomationPaused(
                automationId = automationId,
                paused = true,
                instanceUuidOverride = targetOrigin,
            )
        }
    }

    /** @param originInstanceUuid the computer it was shown for, empty for the active one. Null: the first with this id. */
    @Throws(Throwable::class)
    public suspend fun restartAutomation(
        client: AntigravityKmpRpcClient?,
        automationId: String,
        originInstanceUuid: String? = null,
    ) {
        val previous = _state.value.automations
        val target = automationTarget(automationId, originInstanceUuid)
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (target.isSame(item)) {
                        item.copy(
                            lastRunText = "Restarting...",
                            lastRunAtEpochMs = 0L,
                            needsReview = false,
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = target.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            failed = failedWrite(targetOrigin) { lang -> lang.t("restart the automation", "重启自动化") },
            onUnsupported = { recordCapabilityError(it, automationId) },
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.restartAutomation(
                automationId = automationId,
                instanceUuidOverride = targetOrigin,
            )
        }
    }

    public fun selectAutomation(automationId: String) {
        _state.update { it.copy(selectedAutomationId = automationId) }
    }

    /** @param originInstanceUuid the computer it was shown for, empty for the active one. Null: the first with this id. */
    @Throws(Throwable::class)
    public suspend fun updateAutomation(
        client: AntigravityKmpRpcClient?,
        automationId: String,
        title: String,
        prompt: String,
        projectSlug: String,
        section: AutomationSectionKind,
        repeatsLabel: String,
        timeLabel: String,
        modelLabel: String,
        modelArg: String? = null,
        cronExpression: String = "",
        originInstanceUuid: String? = null,
    ) {
        val trimmedTitle = title.trim().ifEmpty { "Scheduled automation" }
        val trimmedPrompt = prompt.trim().ifEmpty { trimmedTitle }
        val summary = if (section == AutomationSectionKind.ALWAYS_ON) {
            "$projectSlug · Always On · $modelLabel"
        } else {
            val schedule = if (timeLabel.isBlank()) repeatsLabel else "$repeatsLabel at $timeLabel"
            "$projectSlug · $schedule · $modelLabel"
        }
        val previous = _state.value.automations
        val target = automationTarget(automationId, originInstanceUuid)
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (target.isSame(item)) {
                        item.copy(
                            title = trimmedTitle,
                            prompt = trimmedPrompt,
                            projectSlug = projectSlug,
                            section = section,
                            scheduleSummary = summary,
                            repeatsLabel = if (timeLabel.isBlank()) repeatsLabel else "$repeatsLabel · $timeLabel",
                            timeLabel = timeLabel.ifBlank { item.timeLabel },
                            modelLabel = modelLabel,
                            modelArg = modelArg,
                            cronExpression = cronExpression.ifBlank { item.cronExpression },
                            isScheduleBuiltin = section != AutomationSectionKind.ALWAYS_ON,
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = target.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            failed = failedWrite(targetOrigin) { lang -> lang.t("save the automation", "保存自动化") },
            onUnsupported = { recordCapabilityError(it, automationId) },
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.updateAutomation(
                automationId = automationId,
                displayName = trimmedTitle,
                prompt = trimmedPrompt,
                cronExpression = cronExpression,
                projectSlug = projectSlug,
                paused = section == AutomationSectionKind.PAUSED,
                modelArg = modelArg,
                instanceUuidOverride = targetOrigin,
            )
        }
    }

    /** @param originInstanceUuid the computer it was shown for, empty for the active one. Null: the first with this id. */
    @Throws(Throwable::class)
    public suspend fun deleteAutomation(
        client: AntigravityKmpRpcClient?,
        automationId: String,
        originInstanceUuid: String? = null,
    ) {
        val previous = _state.value.automations
        val target = automationTarget(automationId, originInstanceUuid)
        _state.update { prev ->
            val remaining = prev.automations.filterNot(target::isSame)
            prev.copy(
                automations = remaining,
                selectedAutomationId = if (prev.selectedAutomationId == automationId) {
                    remaining.firstOrNull()?.id.orEmpty()
                } else {
                    prev.selectedAutomationId
                },
                lastCapabilityError = null,
                automationSetupIssue = prev.automationSetupIssue?.takeIf { it.automationId != automationId },
            )
        }
        val targetOrigin = target.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            failed = failedWrite(targetOrigin) { lang -> lang.t("delete the automation", "删除自动化") },
            onUnsupported = { recordCapabilityError(it, automationId) },
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.deleteAutomation(automationId = automationId, instanceUuidOverride = targetOrigin)
        }
    }

    /** @param originInstanceUuid the computer it was shown for, empty for the active one. Null: the first with this id. */
    @Throws(Throwable::class)
    public suspend fun retryAutomationRun(
        client: AntigravityKmpRpcClient?,
        automationId: String,
        runId: String,
        followUpPollDelaysMs: List<Long> = emptyList(),
        originInstanceUuid: String? = null,
        onRunDetected: (suspend () -> Unit)? = null,
    ) {
        val previous = _state.value.automations
        val target = automationTarget(automationId, originInstanceUuid)
        val targetBefore = target.item
        val baselineTopRun = targetBefore?.recentRuns?.firstOrNull {
            it.status != dev.antigravity.shared.model.AutomationRunStatus.STARTING
        }
        val baselineTopRunId = baselineTopRun?.id
        val baselineCascadeId = targetBefore?.lastRunCascadeId ?: baselineTopRun?.cascadeId
        val baselineCount = targetBefore?.recentRuns?.count {
            it.status != dev.antigravity.shared.model.AutomationRunStatus.STARTING
        } ?: 0

        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (target.isSame(item)) {
                        item.copy(
                            isRunningNow = true,
                            lastRunText = RETRYING_RUN_TEXT,
                            lastRunAtEpochMs = 0L,
                            recentRuns = item.recentRuns.map { run ->
                                if (run.id == runId) {
                                    run.copy(
                                        status = dev.antigravity.shared.model.AutomationRunStatus.RUNNING,
                                        atEpochMs = currentTimeMillis(),
                                        canRetry = false,
                                    )
                                } else {
                                    run
                                }
                            },
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = target.originInstanceUuid
        var writeFailed = false
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            failed = failedWrite(targetOrigin) { lang -> lang.t("retry the run", "重试这次运行") },
            onUnsupported = { msg ->
                writeFailed = true
                recordCapabilityError(msg, automationId)
            },
            rollback = {
                writeFailed = true
                _state.update { it.copy(automations = previous) }
            },
        ) { rpc ->
            rpc.triggerAutomationNow(automationId = automationId, instanceUuidOverride = targetOrigin)
        }
        if (writeFailed || client == null) return
        pollTriggeredAutomationRun(
            client = client,
            target = target,
            baselineTopRunId = baselineTopRunId,
            baselineCascadeId = baselineCascadeId,
            baselineCount = baselineCount,
            pollDelaysMs = followUpPollDelaysMs,
            onRunDetected = onRunDetected,
        )
    }

    public fun toggleContextCandidate(candidateId: String) {
        _state.update { prev ->
            prev.copy(
                contextCandidates = prev.contextCandidates.map { candidate ->
                    if (candidate.id == candidateId) {
                        candidate.copy(isSelected = !candidate.isSelected)
                    } else {
                        candidate
                    }
                },
            )
        }
    }

    public fun applySelectedContextToComposer() {
        _state.update { prev ->
            val selectedChips = prev.contextCandidates
                .filter { it.isSelected }
                .map { candidate ->
                    ComposerAttachmentChip(
                        id = "chip-${candidate.id}",
                        kind = candidate.attachmentKind,
                        label = candidate.chipLabel,
                        targetUri = candidate.title,
                    )
                }
            val merged = linkedMapOf<String, ComposerAttachmentChip>()
            for (chip in prev.attachedComposerChips) {
                merged[chip.label] = chip
            }
            for (chip in selectedChips) {
                merged.putIfAbsentCompat(chip.label, chip)
            }
            prev.copy(attachedComposerChips = merged.values.toList())
        }
    }

    public fun addComposerChip(chip: ComposerAttachmentChip) {
        _state.update { prev ->
            if (prev.attachedComposerChips.any { it.id == chip.id || (it.targetUri != null && it.targetUri == chip.targetUri && it.label == chip.label) }) {
                prev
            } else {
                prev.copy(attachedComposerChips = prev.attachedComposerChips + chip)
            }
        }
    }

    public fun quoteReplyToComposer(passage: String, chipId: String) {
        val cleaned = passage.trim()
        if (cleaned.isEmpty()) return
        _state.update { prev ->
            if (prev.attachedComposerChips.any { it.isReplyQuote && it.decodedReplyQuote() == cleaned }) {
                prev
            } else {
                prev.copy(
                    attachedComposerChips = prev.attachedComposerChips + ComposerAttachmentChip.replyQuote(
                        id = chipId,
                        text = cleaned,
                    ),
                )
            }
        }
    }

    public fun removeComposerChip(chipId: String) {
        _state.update { prev ->
            prev.copy(
                attachedComposerChips = prev.attachedComposerChips.filterNot { it.id == chipId },
            )
        }
    }

    public fun clearComposerChips() {
        _state.update { it.copy(attachedComposerChips = emptyList()) }
    }

    public fun setComposerChips(chips: List<ComposerAttachmentChip>) {
        _state.update { it.copy(attachedComposerChips = chips) }
    }

    public fun clearCapabilityError() {
        _state.update { it.copy(lastCapabilityError = null) }
    }

    /** After a toast has said it. What is about one automation was never in a toast: it stays until the next try. */
    internal fun clearToldCapabilityError() {
        _state.update { if (it.capabilityErrorAutomationId == null) it.copy(lastCapabilityError = null) else it }
    }

    /** Clears stale auxiliary capability and repo-branch errors automatically upon host recovery. */
    public fun clearStaleErrorsOnRecovery() {
        _state.update { prev ->
            if (prev.lastCapabilityError == null &&
                prev.automationsLoadError == null &&
                prev.repoBranchFailureByKey.isEmpty()
            ) {
                prev
            } else {
                prev.copy(
                    lastCapabilityError = null,
                    // The host is back, but the list has still not been read.
                    hasLoadedAutomations = prev.hasLoadedAutomations && prev.automationsLoadError == null,
                    automationsLoadError = null,
                    automationsLoadFailure = null,
                    repoBranchFailureByKey = emptyMap(),
                )
            }
        }
    }

    public fun setHomeBranchSelection(
        projectId: String,
        branchName: String,
        createNewWorktree: Boolean,
    ) {
        val trimmedProjectId = projectId.trim()
        val trimmedBranch = branchName.trim()
        if (trimmedProjectId.isEmpty() || trimmedBranch.isEmpty()) return
        val next = HomeBranchSelection(
            projectId = trimmedProjectId,
            branchName = trimmedBranch,
            createNewWorktree = createNewWorktree,
        )
        _state.update { prev ->
            if (prev.homeBranchSelectionByProjectId[trimmedProjectId] == next) {
                prev
            } else {
                prev.copy(
                    homeBranchSelectionByProjectId = prev.homeBranchSelectionByProjectId + (trimmedProjectId to next),
                )
            }
        }
    }

    public fun clearHomeBranchSelection(projectId: String) {
        val trimmedProjectId = projectId.trim()
        if (trimmedProjectId.isEmpty()) return
        _state.update { prev ->
            if (trimmedProjectId !in prev.homeBranchSelectionByProjectId) {
                prev
            } else {
                prev.copy(
                    homeBranchSelectionByProjectId = prev.homeBranchSelectionByProjectId - trimmedProjectId,
                )
            }
        }
    }

    public fun cachedRepoBranches(repoUri: String, instanceUuid: String? = null): RepoBranchesSnapshot? {
        val key = RepoBranchesSnapshot.cacheKey(repoUri, instanceUuid)
        val map = _state.value.repoBranchesByKey
        map[key]?.let { return it }
        map[RepoBranchesSnapshot.cacheKey(repoUri, null)]?.let { return it }
        if (instanceUuid.isNullOrBlank()) {
            val normalizedUri = AntigravityCloudDetector.normalizeWorkspaceUri(repoUri, isCloud = false).lowercase()
            if (normalizedUri.isNotEmpty()) {
                val suffix = "|$normalizedUri"
                val matches = map.entries.filter { it.key.endsWith(suffix) }
                if (matches.size == 1) {
                    return matches[0].value
                }
            }
        }
        return null
    }

    /** For the iPhone's bridge, which gets the branches as a return value and would miss why there are none. */
    public fun repoBranchFailure(repoUri: String, instanceUuid: String? = null): SheetListFailure? =
        _state.value.repoBranchFailureByKey[RepoBranchesSnapshot.cacheKey(repoUri.trim(), instanceUuid)]

    public fun seedRepoBranchesForFixture(
        snapshot: RepoBranchesSnapshot,
        instanceUuid: String? = null,
    ) {
        val key = RepoBranchesSnapshot.cacheKey(snapshot.repoUri, instanceUuid)
        _state.update { prev ->
            prev.copy(
                repoBranchesByKey = prev.repoBranchesByKey + (key to snapshot),
                repoBranchFailureByKey = prev.repoBranchFailureByKey - key,
            )
        }
    }

    public fun invalidateRepoBranches(repoUri: String, instanceUuid: String? = null) {
        val key = RepoBranchesSnapshot.cacheKey(repoUri, instanceUuid)
        _state.update { prev ->
            val existing = prev.repoBranchesByKey[key] ?: return@update prev
            prev.copy(
                repoBranchesByKey = prev.repoBranchesByKey + (key to existing.copy(fetchedAtEpochMs = 0L)),
            )
        }
    }

    public fun resetRepoBranchesCache() {
        _state.update { prev ->
            if (prev.repoBranchesByKey.isEmpty() &&
                prev.loadingRepoBranchKeys.isEmpty() &&
                prev.refreshingRepoBranchKeys.isEmpty() &&
                prev.repoBranchFailureByKey.isEmpty() &&
                prev.homeBranchSelectionByProjectId.isEmpty()
            ) {
                prev
            } else {
                prev.copy(
                    repoBranchesByKey = emptyMap(),
                    loadingRepoBranchKeys = emptySet(),
                    refreshingRepoBranchKeys = emptySet(),
                    repoBranchFailureByKey = emptyMap(),
                    homeBranchSelectionByProjectId = emptyMap(),
                )
            }
        }
    }

    /**
     * On-demand single-repository branch loader backed by `LanguageServerService/GetRepoInfos`.
     * - Serves fresh cache within [freshTtlMs] immediately when [forceRefresh] is false.
     * - Deduplicates concurrent requests for the same `(instanceUuid, repoUri)`.
     * - When cached branches already exist, refreshes quietly without clearing cached rows.
     */
    @Throws(Throwable::class)
    public suspend fun fetchRepoBranches(
        client: AntigravityKmpRpcClient?,
        repoUri: String,
        instanceUuidOverride: String? = null,
        forceRefresh: Boolean = false,
        freshTtlMs: Long = RepoBranchesSnapshot.DEFAULT_CACHE_FRESH_TTL_MS,
        isVerificationMode: Boolean = false,
        isScreenVisible: Boolean = true,
        isUnderPressure: Boolean = false,
        failureWithoutClient: SheetListFailure? = null,
    ): RepoBranchesSnapshot? {
        val trimmedUri = repoUri.trim()
        if (trimmedUri.isEmpty() || AntigravityCloudDetector.isCloudWorkspaceUri(trimmedUri)) {
            return null
        }
        val key = RepoBranchesSnapshot.cacheKey(trimmedUri, instanceUuidOverride)
        val cached = _state.value.repoBranchesByKey[key]
        val nowMs = currentTimeMillis()
        if (!forceRefresh && cached != null && cached.fetchedAtEpochMs > 0L && (nowMs - cached.fetchedAtEpochMs) < freshTtlMs) {
            return cached
        }
        if (isVerificationMode) {
            return cached
        }
        if (client == null) {
            if (cached == null) markRepoBranchesUnanswered(key, failureWithoutClient)
            return cached
        }
        val targetHostKey = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() } ?: client.host.instanceId
        val circuitState = client.heartbeatArbiter?.effectiveCircuitState(targetHostKey) ?: HostCircuitState.HEALTHY
        val pressureOrShedding = isUnderPressure || client.isWeakNetworkLink(targetHostKey)
        if (circuitState == HostCircuitState.CIRCUIT_OPEN ||
            (!forceRefresh && shouldShedAuxiliaryMetadata(
                isScreenVisible = isScreenVisible,
                circuitState = circuitState,
                isUnderPressure = pressureOrShedding,
            ))
        ) {
            if (cached == null && isScreenVisible) markRepoBranchesUnanswered(key, failureWithoutClient)
            return cached
        }

        val (deferred, isOwner) = branchFetchMutex.withLock {
            val existing = inFlightBranchFetches[key]
            if (existing != null) {
                existing to false
            } else {
                val created = CompletableDeferred<RepoBranchesSnapshot?>()
                inFlightBranchFetches[key] = created
                created to true
            }
        }
        if (!isOwner) {
            return deferred.await()
        }

        val hasCached = cached != null
        _state.update { prev ->
            prev.copy(
                loadingRepoBranchKeys = if (hasCached) prev.loadingRepoBranchKeys else prev.loadingRepoBranchKeys + key,
                refreshingRepoBranchKeys = if (hasCached) prev.refreshingRepoBranchKeys + key else prev.refreshingRepoBranchKeys,
            )
        }

        try {
            val repos = client.getRepoInfos(
                repoUris = listOf(trimmedUri),
                instanceUuidOverride = instanceUuidOverride,
            )
            val normalizedTarget = AntigravityCloudDetector.normalizeWorkspaceUri(trimmedUri, isCloud = false).lowercase()
            val matched = repos.firstOrNull {
                AntigravityCloudDetector.normalizeWorkspaceUri(it.repoUri, isCloud = false).lowercase() == normalizedTarget
            } ?: repos.firstOrNull()

            if (matched != null) {
                val normalizedSnapshot = matched.copy(
                    repoUri = AntigravityCloudDetector.normalizeWorkspaceUri(trimmedUri, isCloud = false),
                )
                _state.update { prev ->
                    val prior = prev.repoBranchesByKey[key]
                    val nextMap = prev.repoBranchesByKey + (key to normalizedSnapshot)
                    val updatedProjects = syncProjectBranchMetadataFromSnapshot(
                        projects = prev.projects,
                        snapshot = normalizedSnapshot,
                        instanceUuid = instanceUuidOverride,
                    )
                    val sameData = prior != null &&
                        prior.branches == normalizedSnapshot.branches &&
                        prior.headCommit == normalizedSnapshot.headCommit &&
                        updatedProjects == prev.projects
                    prev.copy(
                        projects = if (sameData) prev.projects else updatedProjects,
                        repoBranchesByKey = nextMap,
                        loadingRepoBranchKeys = prev.loadingRepoBranchKeys - key,
                        refreshingRepoBranchKeys = prev.refreshingRepoBranchKeys - key,
                        repoBranchFailureByKey = prev.repoBranchFailureByKey - key,
                    )
                }
                deferred.complete(normalizedSnapshot)
                return normalizedSnapshot
            } else {
                // The host answered: a folder without branches is not one that is still being read.
                val fallbackSnapshot = RepoBranchesSnapshot(
                    repoUri = AntigravityCloudDetector.normalizeWorkspaceUri(trimmedUri, isCloud = false),
                    branches = cached?.branches.orEmpty(),
                    fetchedAtEpochMs = currentTimeMillis(),
                )
                _state.update { prev ->
                    prev.copy(
                        repoBranchesByKey = prev.repoBranchesByKey + (key to fallbackSnapshot),
                        loadingRepoBranchKeys = prev.loadingRepoBranchKeys - key,
                        refreshingRepoBranchKeys = prev.refreshingRepoBranchKeys - key,
                        repoBranchFailureByKey = prev.repoBranchFailureByKey - key,
                    )
                }
                deferred.complete(cached)
                return cached
            }
        } catch (e: CancellationException) {
            _state.update { prev ->
                prev.copy(
                    loadingRepoBranchKeys = prev.loadingRepoBranchKeys - key,
                    refreshingRepoBranchKeys = prev.refreshingRepoBranchKeys - key,
                )
            }
            deferred.cancel(e)
            throw e
        } catch (e: Throwable) {
            // A computer that can't list branches at all has just its default one, which isn't a failure.
            val failure = SheetListFailure.from(e, client.channel)
            _state.update { prev ->
                prev.copy(
                    loadingRepoBranchKeys = prev.loadingRepoBranchKeys - key,
                    refreshingRepoBranchKeys = prev.refreshingRepoBranchKeys - key,
                    repoBranchFailureByKey = if (failure == null) prev.repoBranchFailureByKey - key else prev.repoBranchFailureByKey + (key to failure),
                )
            }
            deferred.complete(cached)
            return cached
        } finally {
            branchFetchMutex.withLock {
                if (inFlightBranchFetches[key] === deferred) {
                    inFlightBranchFetches.remove(key)
                }
            }
        }
    }

    /**
     * Nothing stored and nobody to ask: the sheet has to say so instead of waiting. What a computer said when it was asked
     * is worth more than "no answer", but a sign-in that ran out since then is what has to be done first.
     */
    private fun markRepoBranchesUnanswered(key: String, why: SheetListFailure?) {
        _state.update { prev ->
            if (key in prev.repoBranchFailureByKey && why?.kind != SheetListFailure.Kind.SIGN_IN) prev
            else prev.copy(repoBranchFailureByKey = prev.repoBranchFailureByKey + (key to (why ?: SheetListFailure(SheetListFailure.Kind.NO_ANSWER))))
        }
    }

    private fun syncProjectBranchMetadataFromSnapshot(
        projects: List<ProjectWorkspace>,
        snapshot: RepoBranchesSnapshot,
        instanceUuid: String?,
    ): List<ProjectWorkspace> {
        val currentBranch = snapshot.currentBranchName ?: return projects
        val targetUri = AntigravityCloudDetector.normalizeWorkspaceUri(snapshot.repoUri, isCloud = false).lowercase()
        val branchNames = snapshot.orderedBranches(defaultBranchHint = currentBranch).map { it.name }
        var changed = false
        val updated = projects.map { project ->
            if (project.runtime == ProjectRuntimeTarget.CLOUD || project.isNoProject) return@map project
            val projUri = AntigravityCloudDetector.normalizeWorkspaceUri(project.workspaceUri, isCloud = false).lowercase()
            val hostMatches = instanceUuid.isNullOrBlank() ||
                project.originInstanceUuid.isNullOrBlank() ||
                project.originInstanceUuid.equals(instanceUuid, ignoreCase = true)
            if (projUri == targetUri && hostMatches) {
                val nextWorktrees = if (branchNames.isNotEmpty()) branchNames else project.worktrees
                if (project.activeBranch != currentBranch || project.worktrees != nextWorktrees) {
                    changed = true
                    project.copy(activeBranch = currentBranch, worktrees = nextWorktrees)
                } else {
                    project
                }
            } else {
                project
            }
        }
        return if (changed) updated else projects
    }

    /**
     * Removes projects and automations belonging to deleted or orphaned local host(s)
     * without touching Cloud projects/automations, and reconciles selection state cleanly.
     */
    public fun pruneHostData(
        instanceUuids: Set<String>,
        hostnames: Set<String> = emptySet(),
        remainingHostnames: Set<String> = emptySet(),
    ) {
        val cleanUuids = instanceUuids.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val cleanRemainingHostnames = remainingHostnames.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val legacyHostnames = hostnames
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in cleanRemainingHostnames }
            .toSet()
        if (cleanUuids.isEmpty() && legacyHostnames.isEmpty()) return

        fun matchesOrigin(originUuid: String?, originHostName: String?): Boolean {
            val u = originUuid?.trim().orEmpty()
            if (u.isNotEmpty()) return u in cleanUuids
            val h = originHostName?.trim().orEmpty()
            return h.isNotEmpty() && h in legacyHostnames
        }

        _state.update { prev ->
            val removedProjectIds = linkedSetOf<String>()
            val keptProjects = ArrayList<ProjectWorkspace>(prev.projects.size)
            for (proj in prev.projects) {
                if (proj.runtime != ProjectRuntimeTarget.CLOUD &&
                    matchesOrigin(proj.originInstanceUuid, proj.hostName)
                ) {
                    removedProjectIds.add(proj.id)
                } else {
                    keptProjects.add(proj)
                }
            }
            val keptAutomations = prev.automations.filterNot { auto ->
                val u = auto.originInstanceUuid?.trim().orEmpty()
                u.isNotEmpty() && u in cleanUuids
            }
            if (removedProjectIds.isEmpty() && keptAutomations.size == prev.automations.size) {
                return@update prev
            }
            val nextSelectedProjectId = if (prev.selectedProjectId in removedProjectIds) {
                keptProjects.firstOrNull { !it.isNoProject }?.id
                    ?: keptProjects.firstOrNull()?.id
                    ?: ""
            } else {
                prev.selectedProjectId
            }
            val keptAutomationIds = keptAutomations.mapTo(HashSet()) { it.id }
            val nextSelectedAutomationId = if (prev.selectedAutomationId.isNotEmpty() &&
                prev.selectedAutomationId !in keptAutomationIds
            ) {
                keptAutomations.firstOrNull()?.id ?: ""
            } else {
                prev.selectedAutomationId
            }
            prev.copy(
                projects = keptProjects,
                automations = keptAutomations,
                selectedProjectId = nextSelectedProjectId,
                selectedAutomationId = nextSelectedAutomationId,
                homeBranchSelectionByProjectId = prev.homeBranchSelectionByProjectId - removedProjectIds,
            )
        }
        forgetReadsOf(cleanUuids)
    }

    private fun recordCapabilityError(message: String) = recordCapabilityError(message, automationId = null)

    /** What is about one automation is said on its page and in the list, not in a toast as well. */
    private fun recordCapabilityError(message: String, automationId: String?) {
        _state.update { it.copy(lastCapabilityError = message, capabilityErrorAutomationId = automationId) }
        if (automationId == null) onCapabilityError(message)
    }

    private fun MutableMap<String, ComposerAttachmentChip>.putIfAbsentCompat(
        key: String,
        value: ComposerAttachmentChip,
    ) {
        if (!containsKey(key)) put(key, value)
    }
}
