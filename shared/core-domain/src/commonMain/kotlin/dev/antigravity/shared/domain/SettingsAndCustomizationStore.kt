package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AppAppearancePreferences
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CustomizationsCatalog
import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.LiveModelCatalogResult
import dev.antigravity.shared.model.ModelUsageQuota
import dev.antigravity.shared.model.PermissionPresetWriteResult
import dev.antigravity.shared.model.PermissionRuleEntry
import dev.antigravity.shared.model.PluginWords
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.SyncedPermissionSettingsSnapshot
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.SkillRead
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.Throws

public data class ConversationModelSelection(
    public val modelId: String,
    public val effort: ThinkingEffortLevel,
)

public data class SettingsState(
    public val models: List<CascadeModelConfig> = CascadeModelConfig.liveDefaultCatalog,
    public val selectedMode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
    public val selectedModelId: String = "MODEL_GOOGLE_GEMINI_4_NEON",
    public val selectedEffort: ThinkingEffortLevel = ThinkingEffortLevel.EXTRA,
    public val conversationModelSelections: Map<String, ConversationModelSelection> = emptyMap(),
    public val selectedAgentPersona: String = "Default",
    public val availableAgentPersonas: List<String> = listOf("Default", "go-reviewer", "release-captain"),
    public val quota: ModelUsageQuota = ModelUsageQuota(
        planTierLabel = "Google AI Pro",
        usedPercent = 28.0,
        refreshCountdownLabel = "resets 3:40 PM",
        creditsRemaining = 820,
        isQuotaWarning = false,
        geminiWeeklyRemaining = 0.48,
        geminiFiveHourRemaining = 0.72,
        partnerWeeklyRemaining = 0.72,
        partnerFiveHourRemaining = 0.84,
        aiCreditOveragesEnabled = false,
        geminiWeeklyResetLabel = "6d 16h",
        geminiFiveHourResetLabel = "2h 4m",
        partnerWeeklyResetLabel = "6d 21h",
        partnerFiveHourResetLabel = "2h 47m",
    ),
    public val activePermissionPreset: AgentPermissionPreset = AgentPermissionPreset.REQUEST_REVIEW,
    public val localPermissionPreset: AgentPermissionPreset = AgentPermissionPreset.REQUEST_REVIEW,
    public val remotePermissionPreset: AgentPermissionPreset = AgentPermissionPreset.TURBO,
    public val conversationPermissionPresets: Map<String, AgentPermissionPreset> = emptyMap(),
    public val draftLocalPermissionOverride: AgentPermissionPreset? = null,
    public val draftRemotePermissionOverride: AgentPermissionPreset? = null,
    public val isSyncingPermissions: Boolean = false,
    public val isUpdatingLocalPermission: Boolean = false,
    public val isUpdatingRemotePermission: Boolean = false,
    public val localPermissionSyncedFromHost: Boolean = false,
    public val remotePermissionSyncedFromHost: Boolean = false,
    public val syncedPermissionHostName: String? = null,
    public val permissionSyncError: String? = null,
    public val permissionRules: List<PermissionRuleEntry> = emptyList(),
    public val customizations: CustomizationsCatalog = CustomizationsCatalog.empty,
    public val customizationsLoadPhase: CustomizationsLoadPhase = CustomizationsLoadPhase.IDLE,
    public val customizationsErrorMessage: String? = null,
    /** For [CustomizationsLoadPhase.ERROR]: whether the computer said nothing, refused, or answered with an error. */
    public val customizationsFailure: SheetListFailure? = null,
    public val customizationsHostName: String? = null,
    public val customizationsScopeKey: String? = null,
    public val isRefreshingCustomizations: Boolean = false,
    public val hasLiveCustomizationsCatalog: Boolean = false,
    public val liveSlashCommands: List<SlashCommandItem>? = null,
    public val isRefreshingSlashCommands: Boolean = false,
    public val appearance: AppAppearancePreferences = AppAppearancePreferences(),
    public val isRefreshingModels: Boolean = false,
    public val hasLiveModelCatalog: Boolean = false,
    public val hasFreshModelCatalogForSession: Boolean = false,
    public val modelCatalogScopeKey: String? = null,
    public val modelCatalogSyncedAtMs: Long = 0L,
    public val accountPlanDisplayName: String? = null,
    public val isStarterOrFreeTier: Boolean = false,
    public val upgradeSubscriptionUri: String? = null,
    public val lastCapabilityError: String? = null,
) {
    /** Global synced permission preset for the target runtime (`Auto` is local-only; remote defaults to `Turbo`). */
    public fun permissionPresetFor(isRemote: Boolean): AgentPermissionPreset =
        (if (isRemote) remotePermissionPreset else localPermissionPreset).resolveForRuntime(isRemote = isRemote)

    /**
     * Effective permission preset for an active conversation or new-conversation draft:
     * 1. Explicit per-conversation override (`conversationPermissionPresets[cascadeId]` or `summaryOverride`),
     * 2. Explicit new-conversation draft override (`draftLocalPermissionOverride` / `draftRemotePermissionOverride`),
     * 3. Synced global preset (`permissionPresetFor(isRemote)`).
     */
    public fun effectivePermissionPresetFor(
        cascadeId: String?,
        isRemote: Boolean,
        summaryOverride: AgentPermissionPreset? = null,
    ): AgentPermissionPreset {
        val cid = cascadeId?.trim().orEmpty()
        val isDraftCid = cid.isEmpty() || cid.startsWith("cas-") || cid.startsWith("cascade-new-")
        if (cid.isNotEmpty()) {
            val explicit = conversationPermissionPresets[cid] ?: summaryOverride
            if (explicit != null && explicit != AgentPermissionPreset.INHERIT_GLOBAL) {
                return explicit.resolveForRuntime(isRemote = isRemote)
            }
        }
        if (isDraftCid) {
            val draft = if (isRemote) draftRemotePermissionOverride else draftLocalPermissionOverride
            if (draft != null && draft != AgentPermissionPreset.INHERIT_GLOBAL) {
                return draft.resolveForRuntime(isRemote = isRemote)
            }
        }
        return permissionPresetFor(isRemote = isRemote)
    }

    /** Returns `true` when the target conversation/draft explicitly overrides its global Settings preset. */
    public fun hasConversationPermissionOverride(
        cascadeId: String?,
        isRemote: Boolean,
        summaryOverride: AgentPermissionPreset? = null,
    ): Boolean {
        val cid = cascadeId?.trim().orEmpty()
        val globalPreset = permissionPresetFor(isRemote = isRemote)
        val explicit = if (cid.isNotEmpty()) {
            conversationPermissionPresets[cid] ?: summaryOverride
        } else {
            if (isRemote) draftRemotePermissionOverride else draftLocalPermissionOverride
        }
        if (explicit == null || explicit == AgentPermissionPreset.INHERIT_GLOBAL) return false
        return explicit.resolveForRuntime(isRemote = isRemote) != globalPreset
    }

    public val selectedModel: CascadeModelConfig?
        get() {
            val selectable = models.filterNot { it.isDisabled }
            val pool = selectable.ifEmpty { models }
            return pool.firstOrNull { it.containsModelId(selectedModelId) }
                ?: if (selectedModelId == "MODEL_GOOGLE_GEMINI_3_1_PRO") {
                    pool.firstOrNull {
                        it.containsModelId("MODEL_PLACEHOLDER_M37") ||
                            it.displayName.contains("Gemini 3.1 Pro", ignoreCase = true)
                    }
                } else {
                    null
                }
                ?: pool.firstOrNull()
        }

    public val resolvedSelectedModelId: String
        get() = selectedModel?.resolvedModelId(selectedEffort) ?: selectedModelId

    public val resolvedSelectedIsModelAlias: Boolean
        get() = selectedModel?.resolvedIsModelAlias(selectedEffort) ?: (selectedModel?.isModelAlias == true)

    public val isEffortLockedForOrchestrator: Boolean
        get() = selectedModel?.isOrchestrator == true ||
            selectedModelId.contains("ORCHESTRATOR", ignoreCase = true)

    public fun effectiveModelIdFor(cascadeId: String?): String {
        val cid = cascadeId?.trim().orEmpty()
        if (cid.isNotEmpty()) {
            conversationModelSelections[cid]?.let { return it.modelId }
        }
        return selectedModelId
    }

    public fun effectiveEffortFor(cascadeId: String?): ThinkingEffortLevel {
        val cid = cascadeId?.trim().orEmpty()
        if (cid.isNotEmpty()) {
            conversationModelSelections[cid]?.let { return it.effort }
        }
        return selectedEffort
    }

    public fun effectiveModelFor(cascadeId: String?): CascadeModelConfig? {
        val targetId = effectiveModelIdFor(cascadeId)
        val selectable = models.filterNot { it.isDisabled }
        val pool = selectable.ifEmpty { models }
        return pool.firstOrNull { it.containsModelId(targetId) }
            ?: if (targetId == "MODEL_GOOGLE_GEMINI_3_1_PRO") {
                pool.firstOrNull {
                    it.containsModelId("MODEL_PLACEHOLDER_M37") ||
                        it.displayName.contains("Gemini 3.1 Pro", ignoreCase = true)
                }
            } else {
                null
            }
            ?: pool.firstOrNull()
    }

    public fun isEffortLockedForOrchestrator(cascadeId: String?): Boolean {
        val model = effectiveModelFor(cascadeId)
        val targetId = effectiveModelIdFor(cascadeId)
        return model?.isOrchestrator == true || targetId.contains("ORCHESTRATOR", ignoreCase = true)
    }
}

/**
 * Shared KMP domain store for Model/Mode/Effort/Agent selection (`UE09`), Dual-Pool Usage Quota,
 * Permission Presets & Allow/Deny Rules, Customizations/MCP/Plugins, and Appearance/Theme preferences.
 */
public class SettingsAndCustomizationStore(
    private val preferencesStore: KeyValuePreferencesStore = InMemoryPreferencesStore(),
    private val onCapabilityError: (String) -> Unit = {},
) {
    public var persistPreferences: Boolean = true

    private data class PermissionSyncGuard(
        val epoch: Long = 0L,
        val inFlightWrites: Int = 0,
    )

    /** Monotonic epoch + in-flight write count so stale or overlapping permission reads cannot revert newer user writes. */
    private val permissionSyncGuard = MutableStateFlow(PermissionSyncGuard())

    /** Serializes fast in-memory permission state/cache commits without holding a lock across network I/O. */
    private val permissionCommitMutex = Mutex()

    private val _state: MutableStateFlow<SettingsState> = run {
        val loadedAppearance = loadPersistedAppearance(preferencesStore)
        val loadedLocalPreset = loadPersistedLocalPermissionPreset(preferencesStore, loadedAppearance)
        val loadedRemotePreset = loadPersistedRemotePermissionPreset(preferencesStore)
        val loadedCatalog = loadPersistedModelCatalog(preferencesStore)
        val baseState = SettingsState(
            activePermissionPreset = loadedLocalPreset,
            localPermissionPreset = loadedLocalPreset,
            remotePermissionPreset = loadedRemotePreset,
            appearance = loadedAppearance.copy(
                globalPermissionPreset = loadedLocalPreset,
            ),
        )
        val hydratedState = if (loadedCatalog != null && loadedCatalog.result.models.isNotEmpty()) {
            applyCatalogToState(
                prev = baseState,
                result = loadedCatalog.result,
                scopeKey = loadedCatalog.scopeKey.takeIf { it.isNotEmpty() },
                syncedAtMs = loadedCatalog.fetchedAtMs,
                markFreshForSession = false,
            )
        } else {
            baseState
        }
        MutableStateFlow(hydratedState)
    }
    public val state: StateFlow<SettingsState> = _state.asStateFlow()

    @Throws(Throwable::class)
    public suspend fun refreshModelCatalog(
        client: AntigravityKmpRpcClient?,
        forceRefresh: Boolean = false,
        preferCloud: Boolean = false,
        userInitiated: Boolean = false,
        scopeKey: String? = null,
    ): LiveModelCatalogResult? {
        if (client == null) return null
        _state.update { it.copy(isRefreshingModels = true, lastCapabilityError = null) }
        return try {
            val result = client.fetchModelCatalog(
                forceRefresh = forceRefresh,
                preferCloud = preferCloud,
                userInitiated = userInitiated,
            )
            applyModelCatalog(result = result, scopeKey = scopeKey)
            result
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            _state.update { it.copy(isRefreshingModels = false) }
            recordCapabilityError(e.message ?: UeWords.couldnt("load the list of models", AppLanguage.ENGLISH))
            null
        }
    }

    public fun applyModelCatalog(
        result: LiveModelCatalogResult,
        scopeKey: String? = null,
        syncedAtMs: Long = currentTimeMillis(),
    ) {
        val cleanScope = scopeKey?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveSyncedAtMs = if (result.isFromLiveServer) syncedAtMs else _state.value.modelCatalogSyncedAtMs
        _state.update { prev ->
            applyCatalogToState(
                prev = prev,
                result = result,
                scopeKey = cleanScope,
                syncedAtMs = effectiveSyncedAtMs,
                markFreshForSession = result.isFromLiveServer,
            )
        }
        if (result.isFromLiveServer && result.models.isNotEmpty()) {
            persistModelCatalogIfEnabled(
                result = result,
                scopeKey = cleanScope.orEmpty(),
                fetchedAtMs = effectiveSyncedAtMs,
            )
        }
    }

    public fun resetModelCatalogForSignOut() {
        permissionSyncGuard.update { it.copy(epoch = it.epoch + 1L) }
        var resetAppearance: AppAppearancePreferences? = null
        _state.update { prev ->
            val nextAppearance = prev.appearance.copy(
                globalPermissionPreset = AgentPermissionPreset.REQUEST_REVIEW,
            )
            resetAppearance = nextAppearance
            prev.copy(
                models = CascadeModelConfig.liveDefaultCatalog,
                selectedModelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                selectedEffort = ThinkingEffortLevel.EXTRA,
                conversationModelSelections = emptyMap(),
                availableAgentPersonas = listOf("Default"),
                isRefreshingModels = false,
                hasLiveModelCatalog = false,
                hasFreshModelCatalogForSession = false,
                modelCatalogScopeKey = null,
                modelCatalogSyncedAtMs = 0L,
                accountPlanDisplayName = null,
                isStarterOrFreeTier = false,
                upgradeSubscriptionUri = null,
                activePermissionPreset = AgentPermissionPreset.REQUEST_REVIEW,
                localPermissionPreset = AgentPermissionPreset.REQUEST_REVIEW,
                remotePermissionPreset = AgentPermissionPreset.TURBO,
                appearance = nextAppearance,
                conversationPermissionPresets = emptyMap(),
                draftLocalPermissionOverride = null,
                draftRemotePermissionOverride = null,
                isSyncingPermissions = false,
                isUpdatingLocalPermission = false,
                isUpdatingRemotePermission = false,
                localPermissionSyncedFromHost = false,
                remotePermissionSyncedFromHost = false,
                syncedPermissionHostName = null,
                permissionSyncError = null,
            )
        }
        if (persistPreferences) {
            preferencesStore.putString(KEY_CACHED_MODEL_CATALOG, null)
            preferencesStore.putString(KEY_CACHED_MODEL_CATALOG_V2, null)
            preferencesStore.putString(KEY_LOCAL_PERMISSION_PRESET, null)
            preferencesStore.putString(KEY_REMOTE_PERMISSION_PRESET, null)
            resetAppearance?.let(::persistAppearanceIfEnabled)
        }
    }

    public fun selectMode(mode: CascadeExecutionMode) {
        _state.update { it.copy(selectedMode = mode) }
    }

    public fun selectModel(modelId: String) {
        selectModelForConversation(cascadeId = null, modelId = modelId)
    }

    public fun selectModelForConversation(cascadeId: String?, modelId: String) {
        val cid = cascadeId?.trim().orEmpty()
        _state.update { prev ->
            val target = prev.models.firstOrNull { it.containsModelId(modelId) }
            if (target != null && target.isDisabled) {
                return@update prev
            }
            val currentModel = prev.effectiveModelFor(cid.ifEmpty { null })
            val currentEffort = prev.effectiveEffortFor(cid.ifEmpty { null })
            val resolvedPair: Pair<String, ThinkingEffortLevel> = if (target == null) {
                modelId to currentEffort
            } else {
                val isSameFamily = currentModel?.modelId == target.modelId
                val nextEffort = when {
                    target.isOrchestrator || target.supportedEfforts.isEmpty() -> target.thinkingEffort
                    else -> {
                        val explicitVariantEffort = target.effortForVariantModelId(modelId)
                        when {
                            explicitVariantEffort != null && (!isSameFamily || modelId != target.modelId) -> explicitVariantEffort
                            isSameFamily && currentEffort in target.supportedEfforts -> currentEffort
                            target.thinkingEffort in target.supportedEfforts -> target.thinkingEffort
                            else -> target.supportedEfforts.first()
                        }
                    }
                }
                target.resolvedModelId(nextEffort) to nextEffort
            }
            if (cid.isNotEmpty()) {
                prev.copy(
                    conversationModelSelections = prev.conversationModelSelections + (
                        cid to ConversationModelSelection(
                            modelId = resolvedPair.first,
                            effort = resolvedPair.second,
                        )
                    ),
                )
            } else {
                prev.copy(
                    selectedModelId = resolvedPair.first,
                    selectedEffort = resolvedPair.second,
                )
            }
        }
    }

    public fun selectThinkingEffort(effort: ThinkingEffortLevel) {
        selectThinkingEffortForConversation(cascadeId = null, effort = effort)
    }

    public fun selectThinkingEffortForConversation(cascadeId: String?, effort: ThinkingEffortLevel) {
        val cid = cascadeId?.trim().orEmpty()
        _state.update { prev ->
            if (prev.isEffortLockedForOrchestrator(cid.ifEmpty { null })) return@update prev
            val model = prev.effectiveModelFor(cid.ifEmpty { null })
            if (model != null && model.supportedEfforts.isNotEmpty() && effort !in model.supportedEfforts) {
                return@update prev
            }
            val nextModelId = model?.resolvedModelId(effort) ?: prev.effectiveModelIdFor(cid.ifEmpty { null })
            if (cid.isNotEmpty()) {
                prev.copy(
                    conversationModelSelections = prev.conversationModelSelections + (
                        cid to ConversationModelSelection(
                            modelId = nextModelId,
                            effort = effort,
                        )
                    ),
                )
            } else {
                prev.copy(
                    selectedModelId = nextModelId,
                    selectedEffort = effort,
                )
            }
        }
    }

    public fun migrateConversationModelSelection(fromCascadeId: String, toCascadeId: String) {
        val oldId = fromCascadeId.trim()
        val newId = toCascadeId.trim()
        if (oldId.isEmpty() || newId.isEmpty() || oldId == newId) return
        _state.update { prev ->
            val existing = prev.conversationModelSelections[oldId] ?: return@update prev
            prev.copy(
                conversationModelSelections = (prev.conversationModelSelections - oldId) + (newId to existing),
            )
        }
    }

    public fun selectAgentPersona(persona: String) {
        _state.update { it.copy(selectedAgentPersona = persona) }
    }

    public fun selectPermissionPreset(
        preset: AgentPermissionPreset,
        isRemote: Boolean = false,
    ) {
        permissionSyncGuard.update { it.copy(epoch = it.epoch + 1L) }
        val resolved = preset.resolveForRuntime(isRemote = isRemote)
        if (isRemote) {
            _state.update { prev ->
                prev.copy(
                    remotePermissionPreset = resolved,
                    draftRemotePermissionOverride = null,
                    lastCapabilityError = null,
                )
            }
            if (persistPreferences) {
                preferencesStore.putString(KEY_REMOTE_PERMISSION_PRESET, resolved.rawValue)
            }
        } else {
            var updatedAppearance: AppAppearancePreferences? = null
            _state.update { prev ->
                val nextAppearance = prev.appearance.copy(
                    globalPermissionPreset = resolved,
                )
                updatedAppearance = nextAppearance
                prev.copy(
                    activePermissionPreset = resolved,
                    localPermissionPreset = resolved,
                    draftLocalPermissionOverride = null,
                    appearance = nextAppearance,
                    lastCapabilityError = null,
                )
            }
            if (persistPreferences) {
                preferencesStore.putString(KEY_LOCAL_PERMISSION_PRESET, resolved.rawValue)
                updatedAppearance?.let(::persistAppearanceIfEnabled)
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun setPermissionPreset(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        preset: AgentPermissionPreset,
    ) {
        val resolved = preset.resolveForRuntime(isRemote = false)
        var released = false
        val previousState = permissionCommitMutex.withLock {
            permissionSyncGuard.update { it.copy(epoch = it.epoch + 1L, inFlightWrites = it.inFlightWrites + 1) }
            val prevSnapshot = _state.value
            _state.update {
                it.copy(
                    activePermissionPreset = resolved,
                    localPermissionPreset = resolved,
                    appearance = it.appearance.copy(
                        globalPermissionPreset = resolved,
                    ),
                    lastCapabilityError = null,
                )
            }
            prevSnapshot
        }
        var rolledBack = false
        try {
            performLiveCapabilityWrite(
                client = client,
                capability = HostCapability.PERMISSION_PRESET,
                failed = failedWrite(computer = null) { lang -> lang.t("sync permission settings", "同步权限设置") },
                onUnsupported = ::recordCapabilityError,
                rollback = {
                    rolledBack = true
                    _state.update {
                        it.copy(
                            activePermissionPreset = previousState.activePermissionPreset,
                            localPermissionPreset = previousState.localPermissionPreset,
                            appearance = previousState.appearance,
                        )
                    }
                },
            ) { rpc ->
                rpc.setConversationPermissionPreset(cascadeId = cascadeId, preset = resolved)
            }
            permissionCommitMutex.withLock {
                permissionSyncGuard.update {
                    it.copy(epoch = it.epoch + 1L, inFlightWrites = (it.inFlightWrites - 1).coerceAtLeast(0))
                }
                released = true
            }
            if (!rolledBack && persistPreferences) {
                preferencesStore.putString(KEY_LOCAL_PERMISSION_PRESET, resolved.rawValue)
                persistAppearanceIfEnabled(_state.value.appearance)
            }
        } finally {
            if (!released) {
                permissionSyncGuard.update {
                    it.copy(epoch = it.epoch + 1L, inFlightWrites = (it.inFlightWrites - 1).coerceAtLeast(0))
                }
            }
        }
    }

    public fun clearPermissionSyncError() {
        _state.update { it.copy(permissionSyncError = null) }
    }

    public fun applySyncedPermissionSnapshot(snapshot: SyncedPermissionSettingsSnapshot) {
        var nextLocalToPersist: AgentPermissionPreset? = null
        var nextRemoteToPersist: AgentPermissionPreset? = null
        var nextAppearanceToPersist: AppAppearancePreferences? = null
        _state.update { prev ->
            val resolvedLocal = snapshot.localPreset?.resolveForRuntime(isRemote = false)
            val resolvedRemote = snapshot.remotePreset?.resolveForRuntime(isRemote = true)
            val nextLocal = if (snapshot.localSyncedFromHost && resolvedLocal != null) {
                nextLocalToPersist = resolvedLocal
                resolvedLocal
            } else {
                prev.localPermissionPreset
            }
            val nextRemote = if (snapshot.remoteSyncedFromHost && resolvedRemote != null) {
                nextRemoteToPersist = resolvedRemote
                resolvedRemote
            } else {
                prev.remotePermissionPreset
            }
            val nextAppearance = if (nextLocal != prev.appearance.globalPermissionPreset) {
                prev.appearance.copy(globalPermissionPreset = nextLocal).also { nextAppearanceToPersist = it }
            } else {
                prev.appearance
            }
            prev.copy(
                activePermissionPreset = nextLocal,
                localPermissionPreset = nextLocal,
                remotePermissionPreset = nextRemote,
                appearance = nextAppearance,
                isSyncingPermissions = false,
                localPermissionSyncedFromHost = snapshot.localSyncedFromHost || prev.localPermissionSyncedFromHost,
                remotePermissionSyncedFromHost = snapshot.remoteSyncedFromHost || prev.remotePermissionSyncedFromHost,
                syncedPermissionHostName = snapshot.hostName?.takeIf { it.isNotBlank() } ?: prev.syncedPermissionHostName,
                permissionSyncError = if (snapshot.localSyncedFromHost || snapshot.remoteSyncedFromHost) null else prev.permissionSyncError,
            )
        }
        if (persistPreferences) {
            nextLocalToPersist?.let { preferencesStore.putString(KEY_LOCAL_PERMISSION_PRESET, it.rawValue) }
            nextRemoteToPersist?.let { preferencesStore.putString(KEY_REMOTE_PERMISSION_PRESET, it.rawValue) }
            nextAppearanceToPersist?.let(::persistAppearanceIfEnabled)
        }
    }

    public fun markPermissionsHostDisconnected() {
        _state.update {
            it.copy(
                isSyncingPermissions = false,
                localPermissionSyncedFromHost = false,
                remotePermissionSyncedFromHost = false,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun refreshPermissionSettingsFromHost(
        client: AntigravityKmpRpcClient?,
        instanceUuidOverride: String? = null,
        originHostName: String? = null,
    ): SyncedPermissionSettingsSnapshot? = refreshPermissionSettingsFromHostInternal(
        client = client,
        instanceUuidOverride = instanceUuidOverride,
        originHostName = originHostName,
    )

    internal suspend fun refreshPermissionSettingsFromHostInternal(
        client: AntigravityKmpRpcClient?,
        instanceUuidOverride: String? = null,
        originHostName: String? = null,
        onAccepted: ((SyncedPermissionSettingsSnapshot) -> Unit)? = null,
    ): SyncedPermissionSettingsSnapshot? {
        if (client == null) {
            markPermissionsHostDisconnected()
            return null
        }
        val guardBeforeRead = permissionSyncGuard.value
        if (guardBeforeRead.inFlightWrites > 0) {
            _state.update { it.copy(isSyncingPermissions = false) }
            return null
        }
        _state.update { it.copy(isSyncingPermissions = true, permissionSyncError = null) }
        return try {
            val snapshot = client.fetchSyncedPermissionSettings(
                instanceUuidOverride = instanceUuidOverride,
                originHostName = originHostName,
            )
            val accepted = permissionCommitMutex.withLock {
                val now = permissionSyncGuard.value
                if (now.inFlightWrites > 0 || now.epoch != guardBeforeRead.epoch) {
                    _state.update { it.copy(isSyncingPermissions = false) }
                    false
                } else {
                    applySyncedPermissionSnapshot(snapshot)
                    onAccepted?.invoke(snapshot)
                    true
                }
            }
            if (accepted) snapshot else null
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            val message = client.failureSentence(
                error = e,
                capability = HostCapability.PERMISSION_PRESET,
                language = _state.value.appearance.language,
                computer = originHostName,
            )
            _state.update { it.copy(isSyncingPermissions = false, permissionSyncError = message) }
            throw e
        }
    }

    /**
     * Updates the global `This Computer` (`isRemote = false`) or `Remote` (`isRemote = true`)
     * permission preset. In live mode, writes to the paired PC via `JetboxWriteState` or
     * `UpdatePermissionSettings` and rolls back with a transparent error if the PC is offline or rejects the write.
     */
    @Throws(Throwable::class)
    public suspend fun updateGlobalPermissionPreset(
        client: AntigravityKmpRpcClient?,
        preset: AgentPermissionPreset,
        isRemote: Boolean,
        instanceUuidOverride: String? = null,
        isHostOnline: Boolean = true,
        isLiveMode: Boolean = true,
    ): PermissionPresetWriteResult = updateGlobalPermissionPresetInternal(
        client = client,
        preset = preset,
        isRemote = isRemote,
        instanceUuidOverride = instanceUuidOverride,
        isHostOnline = isHostOnline,
        isLiveMode = isLiveMode,
    )

    internal suspend fun updateGlobalPermissionPresetInternal(
        client: AntigravityKmpRpcClient?,
        preset: AgentPermissionPreset,
        isRemote: Boolean,
        instanceUuidOverride: String? = null,
        isHostOnline: Boolean = true,
        isLiveMode: Boolean = true,
        isPaired: Boolean = true,
        hostName: String? = null,
        onCommitted: ((SettingsState) -> Unit)? = null,
    ): PermissionPresetWriteResult {
        val resolved = preset.resolveForRuntime(isRemote = isRemote)
        if (!isLiveMode) {
            permissionCommitMutex.withLock {
                selectPermissionPreset(preset = resolved, isRemote = isRemote)
                _state.update { it.copy(permissionSyncError = null) }
                onCommitted?.invoke(_state.value)
            }
            return PermissionPresetWriteResult(succeeded = true)
        }
        if (!isPaired) {
            val unpairedMsg = UeWords.permissionsNeedPairing(_state.value.appearance.language)
            _state.update { it.copy(permissionSyncError = unpairedMsg) }
            recordCapabilityError(unpairedMsg)
            return PermissionPresetWriteResult(succeeded = false, errorMessage = unpairedMsg, isOffline = true)
        }
        if (!isHostOnline || client == null) {
            val offlineMsg = UeWords.permissionsNeedComputer(_state.value.appearance.language)
            _state.update { it.copy(permissionSyncError = offlineMsg) }
            recordCapabilityError(offlineMsg)
            return PermissionPresetWriteResult(succeeded = false, errorMessage = offlineMsg, isOffline = true)
        }

        var released = false
        var updatedAppearance: AppAppearancePreferences? = null
        val previousState = permissionCommitMutex.withLock {
            permissionSyncGuard.update { it.copy(epoch = it.epoch + 1L, inFlightWrites = it.inFlightWrites + 1) }
            val prevSnapshot = _state.value
            _state.update { prev ->
                if (isRemote) {
                    prev.copy(
                        remotePermissionPreset = resolved,
                        isUpdatingRemotePermission = true,
                        permissionSyncError = null,
                        lastCapabilityError = null,
                    )
                } else {
                    val nextApp = prev.appearance.copy(globalPermissionPreset = resolved)
                    updatedAppearance = nextApp
                    prev.copy(
                        activePermissionPreset = resolved,
                        localPermissionPreset = resolved,
                        appearance = nextApp,
                        isUpdatingLocalPermission = true,
                        permissionSyncError = null,
                        lastCapabilityError = null,
                    )
                }
            }
            prevSnapshot
        }

        var rolledBack = false
        var failureMessage: String? = null
        var answer: String? = null
        try {
            performLiveCapabilityWrite(
                client = client,
                capability = HostCapability.PERMISSION_PRESET,
                failed = permissionNotSaved(hostName) { lang -> lang.t("save the permissions", "保存权限") },
                onUnsupported = { msg ->
                    failureMessage = msg
                    _state.update { it.copy(permissionSyncError = msg) }
                    recordCapabilityError(msg)
                },
                onError = { answer = it.message },
                rollback = {
                    rolledBack = true
                    _state.update { prev ->
                        prev.copy(
                            activePermissionPreset = previousState.activePermissionPreset,
                            localPermissionPreset = previousState.localPermissionPreset,
                            remotePermissionPreset = previousState.remotePermissionPreset,
                            appearance = previousState.appearance,
                            isUpdatingLocalPermission = false,
                            isUpdatingRemotePermission = false,
                        )
                    }
                },
            ) { rpc ->
                if (isRemote) {
                    rpc.writeRemotePermissionPreset(
                        preset = resolved,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                } else {
                    rpc.writeLocalPermissionPreset(
                        preset = resolved,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                }
            }

            permissionCommitMutex.withLock {
                if (!rolledBack) {
                    _state.update { prev ->
                        prev.copy(
                            draftLocalPermissionOverride = if (isRemote) prev.draftLocalPermissionOverride else null,
                            draftRemotePermissionOverride = if (isRemote) null else prev.draftRemotePermissionOverride,
                            isUpdatingLocalPermission = if (isRemote) prev.isUpdatingLocalPermission else false,
                            isUpdatingRemotePermission = if (isRemote) false else prev.isUpdatingRemotePermission,
                            localPermissionSyncedFromHost = if (isRemote) prev.localPermissionSyncedFromHost else true,
                            remotePermissionSyncedFromHost = if (isRemote) true else prev.remotePermissionSyncedFromHost,
                            permissionSyncError = null,
                        )
                    }
                    onCommitted?.invoke(_state.value)
                }
                permissionSyncGuard.update {
                    it.copy(epoch = it.epoch + 1L, inFlightWrites = (it.inFlightWrites - 1).coerceAtLeast(0))
                }
                released = true
            }

            if (!rolledBack && persistPreferences) {
                if (isRemote) {
                    preferencesStore.putString(KEY_REMOTE_PERMISSION_PRESET, resolved.rawValue)
                } else {
                    preferencesStore.putString(KEY_LOCAL_PERMISSION_PRESET, resolved.rawValue)
                    updatedAppearance?.let(::persistAppearanceIfEnabled)
                }
            }
            return PermissionPresetWriteResult(
                succeeded = !rolledBack,
                errorMessage = if (rolledBack) (failureMessage ?: _state.value.permissionSyncError) else null,
                detail = answer,
            )
        } finally {
            if (!released) {
                permissionSyncGuard.update {
                    it.copy(epoch = it.epoch + 1L, inFlightWrites = (it.inFlightWrites - 1).coerceAtLeast(0))
                }
            }
        }
    }

    /**
     * Selects a per-conversation override for a not-yet-created draft (in memory only, never mutates global Settings).
     */
    public fun selectDraftPermissionOverride(
        preset: AgentPermissionPreset,
        isRemote: Boolean,
    ) {
        val resolved = preset.resolveForRuntime(isRemote = isRemote)
        _state.update { prev ->
            val globalPreset = prev.permissionPresetFor(isRemote = isRemote)
            val overrideVal = if (resolved == globalPreset) null else resolved
            if (isRemote) {
                prev.copy(draftRemotePermissionOverride = overrideVal, permissionSyncError = null)
            } else {
                prev.copy(draftLocalPermissionOverride = overrideVal, permissionSyncError = null)
            }
        }
    }

    public fun clearDraftPermissionOverride(isRemote: Boolean) {
        _state.update { prev ->
            if (isRemote) prev.copy(draftRemotePermissionOverride = null)
            else prev.copy(draftLocalPermissionOverride = null)
        }
    }

    public fun recordConversationPermissionOverride(
        cascadeId: String,
        preset: AgentPermissionPreset?,
    ) {
        if (cascadeId.isBlank()) return
        val normalized = preset?.takeUnless { it == AgentPermissionPreset.INHERIT_GLOBAL }
        _state.update { prev ->
            val next = if (normalized == null) {
                prev.conversationPermissionPresets - cascadeId
            } else {
                prev.conversationPermissionPresets + (cascadeId to normalized)
            }
            prev.copy(conversationPermissionPresets = next)
        }
    }

    /**
     * Ingests authoritative `annotations.permissionPreset` values from live `CascadeSummary` updates
     * (`JetboxSubscribeToSummaries` / `GetAllCascadeTrajectories`) so PC-set per-conversation presets appear on mobile.
     */
    public fun syncConversationPermissionPresetsFromSummaries(summaries: List<CascadeSummary>) {
        if (summaries.isEmpty()) return
        _state.update { prev ->
            var mutated = false
            val next = prev.conversationPermissionPresets.toMutableMap()
            for (summary in summaries) {
                if (!summary.hasAuthoritativeAnnotations && summary.permissionPreset == null) continue
                val incoming = summary.permissionPreset?.takeUnless { it == AgentPermissionPreset.INHERIT_GLOBAL }
                if (incoming != null) {
                    if (next[summary.cascadeId] != incoming) {
                        next[summary.cascadeId] = incoming
                        mutated = true
                    }
                } else if (summary.hasAuthoritativeAnnotations && summary.cascadeId in next) {
                    next.remove(summary.cascadeId)
                    mutated = true
                }
            }
            if (!mutated) prev else prev.copy(conversationPermissionPresets = next)
        }
    }

    /**
     * Updates the permission preset for a specific conversation (or new-conversation draft) without
     * mutating global Settings (`This Computer` / `Remote`).
     * - Draft (`cascadeId.isBlank()` or optimistic draft ID): stored in memory until `StartCascade`.
     * - Existing conversation: writes `UpdateConversationAnnotations(annotations.permissionPreset)`
     *   (`0 / UNSPECIFIED` when matching global default) with rollback on live write failure.
     */
    @Throws(Throwable::class)
    public suspend fun updateConversationPermissionPreset(
        client: AntigravityKmpRpcClient?,
        cascadeId: String?,
        preset: AgentPermissionPreset,
        isRemote: Boolean,
        instanceUuidOverride: String? = null,
        isLiveMode: Boolean = true,
        hostName: String? = null,
        onOptimisticApply: ((String, AgentPermissionPreset?) -> Unit)? = null,
    ): PermissionPresetWriteResult {
        val resolved = preset.resolveForRuntime(isRemote = isRemote)
        val cid = cascadeId?.trim().orEmpty()
        val isDraft = cid.isEmpty() || cid.startsWith("cas-") || cid.startsWith("cascade-new-")
        if (isDraft) {
            selectDraftPermissionOverride(preset = resolved, isRemote = isRemote)
            if (cid.isNotEmpty()) {
                val globalPreset = _state.value.permissionPresetFor(isRemote = isRemote)
                val overrideOrNull = if (resolved == globalPreset) null else resolved
                recordConversationPermissionOverride(cid, overrideOrNull)
                onOptimisticApply?.invoke(cid, overrideOrNull)
            }
            return PermissionPresetWriteResult(succeeded = true)
        }

        val globalPreset = _state.value.permissionPresetFor(isRemote = isRemote)
        val nextOverride: AgentPermissionPreset? = if (resolved == globalPreset) null else resolved
        val previousOverride = _state.value.conversationPermissionPresets[cid]
        recordConversationPermissionOverride(cid, nextOverride)
        onOptimisticApply?.invoke(cid, nextOverride)

        if (!isLiveMode || client == null) {
            return PermissionPresetWriteResult(succeeded = true)
        }

        var rolledBack = false
        var failureMessage: String? = null
        var answer: String? = null
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.CONVERSATION_ANNOTATIONS,
            failed = permissionNotSaved(hostName) { lang ->
                lang.t("update this conversation’s permissions", "更新当前对话的权限")
            },
            onUnsupported = { msg ->
                failureMessage = msg
                _state.update { it.copy(permissionSyncError = msg) }
                recordCapabilityError(msg)
            },
            onError = { answer = it.message },
            rollback = {
                rolledBack = true
                recordConversationPermissionOverride(cid, previousOverride)
                onOptimisticApply?.invoke(cid, previousOverride)
            },
        ) { rpc ->
            rpc.setConversationPermissionPresetAnnotation(
                cascadeId = cid,
                preset = nextOverride,
                instanceUuidOverride = instanceUuidOverride,
            )
        }
        return PermissionPresetWriteResult(
            succeeded = !rolledBack,
            errorMessage = if (rolledBack) (failureMessage ?: _state.value.permissionSyncError) else null,
            detail = answer,
        )
    }

    public fun addPermissionRule(rule: PermissionRuleEntry) {
        _state.update { prev ->
            prev.copy(
                permissionRules = prev.permissionRules.filterNot { it.id == rule.id } + rule,
            )
        }
    }

    public fun removePermissionRule(ruleId: String) {
        _state.update { prev ->
            prev.copy(
                permissionRules = prev.permissionRules.filterNot { it.id == ruleId },
            )
        }
    }

    public fun seedVerificationCustomizations(
        catalog: CustomizationsCatalog = CustomizationsCatalog.defaultCatalog,
        hostName: String = "MacBook Pro",
        scopeKey: String = "project:ledger-svc",
    ) {
        _state.update { prev ->
            prev.copy(
                customizations = catalog,
                customizationsLoadPhase = CustomizationsLoadPhase.LOADED,
                customizationsErrorMessage = null,
                customizationsHostName = hostName,
                customizationsScopeKey = scopeKey,
                isRefreshingCustomizations = false,
            )
        }
    }

    public fun setLiveSlashCommands(commands: List<SlashCommandItem>?) {
        _state.update { prev -> prev.copy(liveSlashCommands = commands) }
    }

    public fun setRefreshingSlashCommands(isRefreshing: Boolean) {
        _state.update { prev ->
            if (prev.isRefreshingSlashCommands == isRefreshing) prev
            else prev.copy(isRefreshingSlashCommands = isRefreshing)
        }
    }

    public fun resetCustomizations() {
        _state.update { prev ->
            prev.copy(
                customizations = CustomizationsCatalog.empty,
                customizationsLoadPhase = CustomizationsLoadPhase.IDLE,
                customizationsErrorMessage = null,
                customizationsFailure = null,
                customizationsHostName = null,
                customizationsScopeKey = null,
                isRefreshingCustomizations = false,
                hasLiveCustomizationsCatalog = false,
                liveSlashCommands = null,
                isRefreshingSlashCommands = false,
            )
        }
    }

    public fun resetLiveCustomizationsCatalog() {
        resetCustomizations()
    }

    public fun setCustomizationsLoading(
        scopeKey: String,
        hostName: String?,
    ) {
        _state.update { prev ->
            val scopeOrHostChanged = prev.customizationsScopeKey != scopeKey ||
                (hostName != null && prev.customizationsHostName != hostName)
            prev.copy(
                customizations = if (scopeOrHostChanged) CustomizationsCatalog.empty else prev.customizations,
                customizationsLoadPhase = CustomizationsLoadPhase.LOADING,
                customizationsErrorMessage = null,
                customizationsHostName = hostName ?: prev.customizationsHostName,
                customizationsScopeKey = scopeKey,
                isRefreshingCustomizations = true,
                lastCapabilityError = null,
            )
        }
    }

    public fun setCustomizationsDisconnected(
        scopeKey: String,
        hostName: String?,
        message: String,
    ) {
        // The computer went away under it: its late failure must not replace what is said here.
        latestCustomizationsRead.update { it?.takeIf(CustomizationsRead::isForPage) }
        _state.update { prev ->
            prev.copy(
                customizations = CustomizationsCatalog.empty,
                customizationsLoadPhase = CustomizationsLoadPhase.DISCONNECTED,
                customizationsErrorMessage = message,
                customizationsHostName = hostName,
                customizationsScopeKey = scopeKey,
                isRefreshingCustomizations = false,
                hasLiveCustomizationsCatalog = false,
            )
        }
    }

    private class CustomizationsRead(val isForPage: Boolean)

    /** The read that runs now. One for the plugins page wins over one that only shows what is saved. */
    private val latestCustomizationsRead = MutableStateFlow<CustomizationsRead?>(null)

    @Throws(Throwable::class)
    public suspend fun refreshCustomizations(
        client: AntigravityKmpRpcClient?,
        workspaceUris: List<String> = emptyList(),
        scopeKey: String = if (workspaceUris.isEmpty()) "global" else "project:${workspaceUris.first()}",
        hostName: String? = null,
        instanceUuidOverride: String? = null,
        skillRead: SkillRead = SkillRead.OPENED,
    ): CustomizationsCatalog {
        if (client == null) {
            setCustomizationsDisconnected(
                scopeKey = scopeKey,
                hostName = hostName,
                message = PluginWords.notPaired(_state.value.appearance.language),
            )
            return CustomizationsCatalog.empty
        }
        val read = CustomizationsRead(isForPage = skillRead != SkillRead.SAVED_ONLY)
        if (!read.isForPage && latestCustomizationsRead.value?.isForPage == true) return _state.value.customizations
        latestCustomizationsRead.value = read
        return try {
            readCustomizations(client, workspaceUris, scopeKey, hostName, instanceUuidOverride, skillRead) {
                read.isForPage || latestCustomizationsRead.value === read
            }
        } finally {
            latestCustomizationsRead.compareAndSet(read, null)
        }
    }

    @Throws(Throwable::class)
    public suspend fun refreshCloudCustomizations(
        client: AntigravityKmpRpcClient?,
        scopeKey: String = "global",
        hostName: String = "Cloud",
    ): CustomizationsCatalog {
        if (client == null) {
            setCustomizationsDisconnected(
                scopeKey = scopeKey,
                hostName = hostName,
                message = PluginWords.cloudRequiresSignIn(_state.value.appearance.language),
            )
            return CustomizationsCatalog.empty
        }
        val read = CustomizationsRead(isForPage = true)
        latestCustomizationsRead.value = read
        val scopeOrHostChanged = _state.value.customizationsScopeKey != scopeKey ||
            _state.value.customizationsHostName != hostName
        _state.update { prev ->
            prev.copy(
                customizations = if (scopeOrHostChanged) CustomizationsCatalog.empty else prev.customizations,
                customizationsLoadPhase = CustomizationsLoadPhase.LOADING,
                customizationsErrorMessage = null,
                customizationsFailure = if (scopeOrHostChanged) null else prev.customizationsFailure,
                customizationsHostName = hostName,
                customizationsScopeKey = scopeKey,
                isRefreshingCustomizations = true,
                lastCapabilityError = null,
            )
        }
        return try {
            val catalog = client.fetchCloudCustomizationsCatalog()
            if (latestCustomizationsRead.value !== read) return catalog
            _state.update { prev ->
                prev.copy(
                    customizations = catalog,
                    customizationsLoadPhase = CustomizationsLoadPhase.LOADED,
                    customizationsErrorMessage = null,
                    customizationsFailure = null,
                    customizationsHostName = hostName,
                    customizationsScopeKey = scopeKey,
                    isRefreshingCustomizations = false,
                    hasLiveCustomizationsCatalog = true,
                    lastCapabilityError = null,
                )
            }
            catalog
        } catch (c: CancellationException) {
            if (latestCustomizationsRead.value === read) {
                _state.update { it.copy(isRefreshingCustomizations = false) }
            }
            throw c
        } catch (e: Throwable) {
            if (latestCustomizationsRead.value !== read) return _state.value.customizations
            val isUnimplemented = ProtocolCompatibilityEngine.isMethodUnimplementedError(e)
            val language = _state.value.appearance.language
            val msg = if (isUnimplemented) {
                PluginWords.unsupported(language)
            } else {
                client.failureSentence(e, HostCapability.CUSTOMIZATIONS_CATALOG, language, computer = hostName)
            }
            _state.update { prev ->
                prev.copy(
                    customizations = CustomizationsCatalog.empty,
                    customizationsLoadPhase = if (isUnimplemented) {
                        CustomizationsLoadPhase.UNSUPPORTED
                    } else {
                        CustomizationsLoadPhase.ERROR
                    },
                    customizationsErrorMessage = msg,
                    customizationsFailure = SheetListFailure.from(e, client.channel),
                    customizationsHostName = hostName,
                    customizationsScopeKey = scopeKey,
                    isRefreshingCustomizations = false,
                )
            }
            recordCapabilityError(msg)
            CustomizationsCatalog.empty
        } finally {
            latestCustomizationsRead.compareAndSet(read, null)
        }
    }

    private suspend fun readCustomizations(
        client: AntigravityKmpRpcClient,
        workspaceUris: List<String>,
        scopeKey: String,
        hostName: String?,
        instanceUuidOverride: String?,
        skillRead: SkillRead,
        mayShow: () -> Boolean,
    ): CustomizationsCatalog {
        val effectiveHostName = hostName?.takeIf { it.isNotBlank() } ?: client.host.hostname
        val scopeOrHostChanged = _state.value.customizationsScopeKey != scopeKey ||
            _state.value.customizationsHostName != effectiveHostName
        _state.update { prev ->
            prev.copy(
                customizations = if (scopeOrHostChanged) CustomizationsCatalog.empty else prev.customizations,
                customizationsLoadPhase = CustomizationsLoadPhase.LOADING,
                customizationsErrorMessage = null,
                customizationsHostName = effectiveHostName,
                customizationsScopeKey = scopeKey,
                isRefreshingCustomizations = true,
                lastCapabilityError = null,
            )
        }
        return try {
            val catalog = client.fetchCustomizationsCatalog(
                workspaceUris = workspaceUris,
                instanceUuidOverride = instanceUuidOverride,
                skillRead = skillRead,
                onPartialCatalog = { partial ->
                    if (mayShow()) showPartialCustomizations(partial, scopeKey, effectiveHostName)
                },
            )
            if (!mayShow()) return catalog
            _state.update { prev ->
                prev.copy(
                    customizations = catalog,
                    customizationsLoadPhase = CustomizationsLoadPhase.LOADED,
                    customizationsErrorMessage = null,
                    customizationsFailure = null,
                    customizationsHostName = effectiveHostName,
                    customizationsScopeKey = scopeKey,
                    isRefreshingCustomizations = false,
                    hasLiveCustomizationsCatalog = true,
                    availableAgentPersonas = if (catalog.customAgents.isNotEmpty()) {
                        (listOf("Default") + catalog.customAgents).distinct()
                    } else {
                        prev.availableAgentPersonas
                    },
                    lastCapabilityError = null,
                )
            }
            catalog
        } catch (c: CancellationException) {
            if (mayShow()) _state.update { it.copy(isRefreshingCustomizations = false) }
            throw c
        } catch (e: Throwable) {
            if (!mayShow()) return _state.value.customizations
            val isUnimplemented = ProtocolCompatibilityEngine.isMethodUnimplementedError(e)
            val language = _state.value.appearance.language
            val msg = if (isUnimplemented) {
                PluginWords.unsupported(language)
            } else {
                client.failureSentence(e, HostCapability.CUSTOMIZATIONS_CATALOG, language, computer = effectiveHostName)
            }
            _state.update { prev ->
                prev.copy(
                    customizations = CustomizationsCatalog.empty,
                    customizationsLoadPhase = if (isUnimplemented) {
                        CustomizationsLoadPhase.UNSUPPORTED
                    } else {
                        CustomizationsLoadPhase.ERROR
                    },
                    customizationsErrorMessage = msg,
                    customizationsFailure = SheetListFailure.from(e, client.channel),
                    customizationsHostName = effectiveHostName,
                    customizationsScopeKey = scopeKey,
                    isRefreshingCustomizations = false,
                )
            }
            recordCapabilityError(msg)
            CustomizationsCatalog.empty
        }
    }

    /** Shows the plugins while the skills still load; the load phase stays LOADING. */
    private fun showPartialCustomizations(partial: CustomizationsCatalog, scopeKey: String, hostName: String) {
        _state.update { prev ->
            if (prev.customizationsScopeKey != scopeKey || prev.customizationsHostName != hostName) return@update prev
            prev.copy(customizations = partial, hasLiveCustomizationsCatalog = true)
        }
    }

    @Throws(Throwable::class)
    public suspend fun restartMcpServer(
        client: AntigravityKmpRpcClient?,
        serverName: String,
    ) {
        val previous = _state.value.customizations
        _state.update { prev ->
            prev.copy(
                customizations = prev.customizations.copy(
                    mcpServers = prev.customizations.mcpServers.map { server ->
                        if (server.name == serverName) {
                            server.copy(isConnected = true, errorMessage = null)
                        } else {
                            server
                        }
                    },
                ),
                lastCapabilityError = null,
            )
        }
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.CUSTOMIZATIONS_CATALOG,
            failed = failedWrite(_state.value.customizationsHostName) { lang -> lang.t("restart the MCP server", "重启 MCP 服务器") },
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(customizations = previous) } },
        ) { rpc ->
            rpc.restartMcpServer(serverName = serverName)
        }
    }

    @Throws(Throwable::class)
    public suspend fun togglePlugin(
        client: AntigravityKmpRpcClient?,
        pluginId: String,
        isEnabled: Boolean? = null,
        instanceUuidOverride: String? = null,
    ) {
        val previous = _state.value.customizations
        val currentPlugin = previous.plugins.firstOrNull { it.id == pluginId }
        val targetEnabled = isEnabled ?: !(currentPlugin?.isEnabled ?: false)

        _state.update { prev ->
            prev.copy(
                customizations = prev.customizations.copy(
                    plugins = prev.customizations.plugins.map { plugin ->
                        if (plugin.id == pluginId) plugin.copy(isEnabled = targetEnabled) else plugin
                    },
                ),
                lastCapabilityError = null,
            )
        }
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.CUSTOMIZATIONS_CATALOG,
            failed = failedWrite(_state.value.customizationsHostName) { lang -> lang.t("change this plugin", "更改这个插件") },
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(customizations = previous) } },
        ) { rpc ->
            rpc.togglePlugin(
                pluginId = pluginId,
                isEnabled = targetEnabled,
                instanceUuidOverride = instanceUuidOverride,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun installPlugin(
        client: AntigravityKmpRpcClient?,
        pluginId: String,
    ) {
        val previous = _state.value.customizations
        _state.update { prev ->
            prev.copy(
                customizations = prev.customizations.copy(
                    plugins = prev.customizations.plugins.map { plugin ->
                        if (plugin.id == pluginId) {
                            plugin.copy(isInstalled = true, isEnabled = true)
                        } else {
                            plugin
                        }
                    },
                ),
                lastCapabilityError = null,
            )
        }
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.CUSTOMIZATIONS_CATALOG,
            failed = failedWrite(_state.value.customizationsHostName) { lang -> lang.t("install the plugin", "安装插件") },
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(customizations = previous) } },
        ) { rpc ->
            rpc.installMarketplacePlugin(pluginId = pluginId)
        }
    }

    public fun updateAppearance(transform: (AppAppearancePreferences) -> AppAppearancePreferences) {
        var updated: AppAppearancePreferences? = null
        _state.update { prev ->
            val next = transform(prev.appearance)
            updated = next
            prev.copy(appearance = next)
        }
        updated?.let(::persistAppearanceIfEnabled)
    }

    public fun setAppLanguage(language: AppLanguage) {
        updateAppearance { it.copy(language = language) }
    }

    public fun clearCapabilityError() {
        _state.update { it.copy(lastCapabilityError = null) }
    }

    private fun persistAppearanceIfEnabled(appearance: AppAppearancePreferences) {
        if (!persistPreferences) return
        preferencesStore.putString(KEY_APP_LANGUAGE, appearance.language.languageTag)
        runCatching {
            preferencesStore.putString(KEY_APPEARANCE_PREFERENCES, persistenceJson.encodeToString(appearance))
        }
    }

    private fun persistModelCatalogIfEnabled(
        result: LiveModelCatalogResult,
        scopeKey: String,
        fetchedAtMs: Long,
    ) {
        if (!persistPreferences) return
        runCatching {
            val envelope = PersistedModelCatalogEnvelope(
                result = result,
                scopeKey = scopeKey,
                fetchedAtMs = fetchedAtMs,
            )
            preferencesStore.putString(KEY_CACHED_MODEL_CATALOG_V2, persistenceJson.encodeToString(envelope))
            preferencesStore.putString(KEY_CACHED_MODEL_CATALOG, null)
        }
    }

    private fun failedWrite(computer: String?, couldnt: (AppLanguage) -> String): FailedWrite {
        val lang = _state.value.appearance.language
        return FailedWrite(couldnt(lang), computer, lang)
    }

    private fun permissionNotSaved(computer: String?, couldnt: (AppLanguage) -> String): FailedWrite {
        val lang = _state.value.appearance.language
        return FailedWrite(couldnt(lang), computer, lang, withoutReason = UeWords.couldntSavePermissions(lang))
    }

    private fun recordCapabilityError(message: String) {
        _state.update { it.copy(lastCapabilityError = message) }
        onCapabilityError(message)
    }

    @Serializable
    private data class PersistedModelCatalogEnvelope(
        val result: LiveModelCatalogResult,
        val scopeKey: String = "",
        val fetchedAtMs: Long = 0L,
    )

    public companion object {
        public const val KEY_APP_LANGUAGE: String = "antigravity.kmp.appLanguage.v1"
        public const val KEY_APPEARANCE_PREFERENCES: String = "antigravity.kmp.appearancePreferences.v1"
        public const val KEY_LOCAL_PERMISSION_PRESET: String = "antigravity.kmp.permissionPreset.local.v1"
        public const val KEY_REMOTE_PERMISSION_PRESET: String = "antigravity.kmp.permissionPreset.remote.v1"
        public const val KEY_CACHED_MODEL_CATALOG: String = "antigravity.kmp.cachedModelCatalog.v1"
        public const val KEY_CACHED_MODEL_CATALOG_V2: String = "antigravity.kmp.cachedModelCatalog.v2"

        private val persistenceJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private fun applyCatalogToState(
            prev: SettingsState,
            result: LiveModelCatalogResult,
            scopeKey: String? = null,
            syncedAtMs: Long = 0L,
            markFreshForSession: Boolean = result.isFromLiveServer,
        ): SettingsState {
            // Never clobber a previously synced live account catalog with fallback defaults when offline
            if (!result.isFromLiveServer && prev.hasLiveModelCatalog) {
                return prev.copy(
                    quota = result.quota ?: prev.quota,
                    availableAgentPersonas = result.customAgents.ifEmpty { prev.availableAgentPersonas },
                    isRefreshingModels = false,
                    lastCapabilityError = null,
                )
            }

            val defaultId = result.defaultModelId
            val nextModels = result.models.ifEmpty { prev.models }
            val selectablePool = nextModels.filterNot { it.isDisabled }.ifEmpty { nextModels }
            val matchedByPrevId = selectablePool.firstOrNull { it.containsModelId(prev.selectedModelId) }
            val matchedByDefault = defaultId?.let { defId ->
                selectablePool.firstOrNull { it.containsModelId(defId) }
            }
            val prevDisplayName = prev.selectedModel?.canonicalDisplayName
            val matchedByName = prevDisplayName?.let { name ->
                selectablePool.firstOrNull { it.canonicalDisplayName.equals(name, ignoreCase = true) }
            }
            val matched = matchedByPrevId ?: matchedByDefault ?: matchedByName ?: selectablePool.firstOrNull()

            val nextEffort = when {
                matched == null -> prev.selectedEffort
                matched.isOrchestrator || matched.supportedEfforts.isEmpty() -> matched.thinkingEffort
                matchedByPrevId != null -> {
                    matched.effortForVariantModelId(prev.selectedModelId)
                        ?: prev.selectedEffort.takeIf { it in matched.supportedEfforts }
                        ?: matched.clampedEffort(matched.thinkingEffort)
                }
                matchedByDefault != null -> {
                    matched.effortForVariantModelId(defaultId)
                        ?: matched.clampedEffort(matched.thinkingEffort)
                }
                matchedByName != null && prev.selectedEffort in matched.supportedEfforts -> prev.selectedEffort
                else -> matched.clampedEffort(matched.thinkingEffort)
            }

            val nextSelectedModelId = matched?.resolvedModelId(nextEffort)
                ?: defaultId
                ?: prev.selectedModelId

            return prev.copy(
                models = nextModels,
                selectedModelId = nextSelectedModelId,
                selectedEffort = nextEffort,
                quota = result.quota ?: prev.quota,
                availableAgentPersonas = result.customAgents.ifEmpty { prev.availableAgentPersonas },
                isRefreshingModels = false,
                hasLiveModelCatalog = prev.hasLiveModelCatalog || result.isFromLiveServer,
                hasFreshModelCatalogForSession = if (markFreshForSession && result.isFromLiveServer) {
                    true
                } else {
                    prev.hasFreshModelCatalogForSession
                },
                modelCatalogScopeKey = scopeKey ?: prev.modelCatalogScopeKey,
                modelCatalogSyncedAtMs = if (syncedAtMs > 0L) syncedAtMs else prev.modelCatalogSyncedAtMs,
                accountPlanDisplayName = result.accountPlanDisplayName ?: prev.accountPlanDisplayName,
                isStarterOrFreeTier = if (result.isFromLiveServer) result.isStarterOrFreeTier else prev.isStarterOrFreeTier,
                upgradeSubscriptionUri = result.upgradeSubscriptionUri ?: prev.upgradeSubscriptionUri,
                lastCapabilityError = null,
            )
        }

        private fun loadPersistedModelCatalog(
            preferencesStore: KeyValuePreferencesStore,
        ): PersistedModelCatalogEnvelope? {
            val v2Raw = preferencesStore.getString(KEY_CACHED_MODEL_CATALOG_V2)
            if (!v2Raw.isNullOrBlank()) {
                val decoded = runCatching {
                    persistenceJson.decodeFromString<PersistedModelCatalogEnvelope>(v2Raw)
                }.getOrNull()
                if (decoded != null && decoded.result.models.isNotEmpty() && decoded.result.isFromLiveServer) {
                    return decoded
                }
            }
            // Legacy unscoped v1 fallback for 0ms paint; still treated as unfresh until live sync confirms.
            val rawJson = preferencesStore.getString(KEY_CACHED_MODEL_CATALOG) ?: return null
            if (rawJson.isBlank()) return null
            return runCatching {
                persistenceJson.decodeFromString<LiveModelCatalogResult>(rawJson)
            }.getOrNull()
                ?.takeIf { it.models.isNotEmpty() && it.isFromLiveServer }
                ?.let { PersistedModelCatalogEnvelope(result = it, scopeKey = "", fetchedAtMs = 0L) }
        }

        private fun loadPersistedLocalPermissionPreset(
            preferencesStore: KeyValuePreferencesStore,
            appearance: AppAppearancePreferences,
        ): AgentPermissionPreset {
            val savedRaw = preferencesStore.getString(KEY_LOCAL_PERMISSION_PRESET)
            if (!savedRaw.isNullOrBlank()) {
                val parsed = AgentPermissionPreset.fromRaw(savedRaw)
                if (parsed != null && parsed != AgentPermissionPreset.INHERIT_GLOBAL) {
                    return parsed.resolveForRuntime(isRemote = false)
                }
            }
            return appearance.globalPermissionPreset.resolveForRuntime(isRemote = false)
        }

        private fun loadPersistedRemotePermissionPreset(
            preferencesStore: KeyValuePreferencesStore,
        ): AgentPermissionPreset {
            val savedRaw = preferencesStore.getString(KEY_REMOTE_PERMISSION_PRESET)
            if (!savedRaw.isNullOrBlank()) {
                val parsed = AgentPermissionPreset.fromRaw(savedRaw)
                if (parsed != null && parsed != AgentPermissionPreset.INHERIT_GLOBAL) {
                    return parsed.resolveForRuntime(isRemote = true)
                }
            }
            return AgentPermissionPreset.defaultPreset(isRemote = true)
        }

        private fun loadPersistedAppearance(preferencesStore: KeyValuePreferencesStore): AppAppearancePreferences {
            val rawJson = preferencesStore.getString(KEY_APPEARANCE_PREFERENCES)
            val decoded = if (!rawJson.isNullOrBlank()) {
                runCatching {
                    persistenceJson.decodeFromString<AppAppearancePreferences>(rawJson)
                }.getOrNull()
            } else {
                null
            }
            val rawLang = preferencesStore.getString(KEY_APP_LANGUAGE)
            if (decoded != null) {
                return if (!rawLang.isNullOrBlank()) {
                    decoded.copy(language = AppLanguage.fromTag(rawLang))
                } else {
                    decoded
                }
            }
            return if (!rawLang.isNullOrBlank()) {
                AppAppearancePreferences(language = AppLanguage.fromTag(rawLang))
            } else {
                AppAppearancePreferences()
            }
        }
    }
}
