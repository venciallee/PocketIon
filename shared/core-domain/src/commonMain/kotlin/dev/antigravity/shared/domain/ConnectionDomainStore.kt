package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.DirectPairingLink
import dev.antigravity.shared.model.HostRemovalFailure
import dev.antigravity.shared.model.NewProjectOnlineHost
import dev.antigravity.shared.model.NewProjectTargetResolution
import dev.antigravity.shared.model.NewProjectTargetResolver
import dev.antigravity.shared.model.PairingLinkQuestion
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UserGreetingFormatter
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.platform.LiveCookieProvider
import dev.antigravity.shared.platform.NetworkReachabilityMonitoring
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.PowerStateProviding
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.platform.SecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.BackendHandshakeResult
import dev.antigravity.shared.protocol.ConnectionEvidenceKind
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.DeviceHealthState
import dev.antigravity.shared.protocol.HostCircuitState
import dev.antigravity.shared.protocol.HostReachabilityProbeResult
import dev.antigravity.shared.protocol.NetworkQualityBudget
import dev.antigravity.shared.protocol.NetworkQualityTier
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealth
import dev.antigravity.shared.protocol.HostSyncHealthTracker
import dev.antigravity.shared.protocol.HostTransportState
import dev.antigravity.shared.protocol.NetworkTransferDiagnostics
import dev.antigravity.shared.protocol.OperationDeadlineBudget
import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import dev.antigravity.shared.protocol.ProbeStrength
import dev.antigravity.shared.protocol.ConnectionErrorWords
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import dev.antigravity.shared.protocol.RelayNetworkTrace
import dev.antigravity.shared.protocol.RelayResolutionResult
import dev.antigravity.shared.protocol.SapisidHashGenerator
import dev.antigravity.shared.protocol.SkillInventoryCache
import dev.antigravity.shared.protocol.SmartHeartbeatCoordinator
import dev.antigravity.shared.protocol.TlsEngineConfig
import dev.antigravity.shared.protocol.UnifiedTaskNetworkScheduler
import dev.antigravity.shared.protocol.TransportConnectionDeadException
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.Throws

public data class ConnectionDiagnosticEvent(
    public val timestampEpochMs: Long,
    public val code: String,
    public val detail: String,
)

/**
 * Live network quality & per-host circuit telemetry snapshot bridged from KMP to iOS
 * so Swift and Android consume the exact same RTT, timeout, tunnel-degraded, and budget decisions.
 */
public data class KmpNetworkQualityTelemetry(
    public val tierName: String,
    public val controlEwmaRttMs: Long,
    public val controlRttSampleCount: Int,
    public val ttfbEwmaMs: Long,
    public val throughputBytesPerSec: Long,
    public val timeoutRate: Double,
    public val isTunnelDegraded: Boolean,
    public val circuitStateLabel: String,
    public val initialWindowSteps: Int,
    public val historyPageSteps: Int,
    public val completedUnreadPreloadSteps: Int,
    public val runningPreloadSteps: Int,
    public val maxPreloadCandidates: Int,
    public val relayPreloadConcurrency: Int,
    public val runningMinRefreshIntervalMs: Long,
    public val adjacentPagePrefetchDepth: Int,
    public val perPreloadMaxBytes: Long,
    public val perMinutePreloadMaxBytes: Long,
    public val ordinaryReadConcurrency: Int,
    public val perDesktopBulkConcurrency: Int,
)

/** Transport snapshot and per-device business states from the same presentation update. */
public data class ConnectionPresentation(
    public val connection: ConnectionState,
    public val statusByHost: Map<String, String>,
)

public data class ConnectionState(
    public val hasPairedBackend: Boolean = false,
    public val isConnected: Boolean = false,
    public val isConnecting: Boolean = false,
    public val lifecyclePhase: ConnectionLifecyclePhase = ConnectionLifecyclePhase.Disconnected,
    public val statusText: String = "Not Connected",
    public val errorText: String? = null,
    public val activeHost: RemoteHostInstance? = null,
    public val knownHosts: List<RemoteHostInstance> = emptyList(),
    public val availableRelayInstances: List<RelayInstanceInfo> = emptyList(),
    public val activeAuthUser: String = "0",
    public val userDisplayName: String? = null,
    public val lastPingLatencyMs: Int? = null,
    public val isDeviceNetworkReachable: Boolean = true,
    public val isNetworkExpensiveOrConstrained: Boolean = false,
    public val isNetworkExpensive: Boolean = false,
    public val isNetworkConstrained: Boolean = false,
    public val isNetworkingSuspended: Boolean = false,
    public val selectedHostScope: AgentsHostFilterScope = AgentsHostFilterScope.AllHosts,
    public val isRefreshingRelayHosts: Boolean = false,
    public val requiresCloudSignIn: Boolean = false,
    public val isCloudOnline: Boolean = false,
    public val nextReconnectAtEpochMs: Long? = null,
    public val isDemoMode: Boolean = false,
    public val recentDiagnosticEvents: List<ConnectionDiagnosticEvent> = emptyList(),
    public val connectGeneration: Long = 0L,
    public val selectionGeneration: Long = 0L,
    public val isSwitchingHost: Boolean = false,
    public val deletingHostIds: Set<String> = emptySet(),
    public val verifyingTargetHostId: String? = null,
    public val targetVerificationState: HostTargetVerificationState? = null,
    /**
     * Where an attempt goes, until the computer has told its name. So long [activeHost] can be the computer of an
     * attempt before. Only for the name that is shown ([connectingComputerName]), and only while [isConnecting].
     */
    public val connectingHost: RemoteHostInstance? = null,
) {
    /** The Google sign-in has run out: over the relay no computer can be asked before the next one. */
    public val needsGoogleSignIn: Boolean
        get() = hasPairedBackend && requiresCloudSignIn && activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY

    /** What a list says when there is nobody to ask. `null` without a paired computer: then nothing went wrong. */
    public val failureWithoutClient: SheetListFailure?
        get() = when {
            !hasPairedBackend -> null
            needsGoogleSignIn -> SheetListFailure(SheetListFailure.Kind.SIGN_IN, isHostRefusal = false)
            else -> SheetListFailure(SheetListFailure.Kind.NO_ANSWER)
        }

    /**
     * `true` when at least one paired local Desktop host (Mac/PC) is currently reachable.
     */
    public val hasAnyOnlineLocalHost: Boolean
        get() {
            if (!hasPairedBackend) return true
            if (!isDeviceNetworkReachable) return false
            if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && requiresCloudSignIn) return false
            if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && availableRelayInstances.isNotEmpty()) {
                return availableRelayInstances.any { it.status.isReachable }
            }
            val localHosts = knownHosts.filter {
                it.instanceId != "unpaired" &&
                    it.instanceId != "antigravity-cloud" &&
                    !it.hostname.equals("cloud", ignoreCase = true)
            }
            if (localHosts.isNotEmpty()) {
                return localHosts.any { it.isOnline && (it.channel == RemoteConnectionChannel.CLOUD_RELAY || isConnected) }
            }
            return isConnected && (activeHost?.isOnline == true)
        }

    /**
     * `true` when Antigravity Cloud (Direct OnePlatform `aicode`) is online while all local Macs/PCs are offline.
     */
    public val isCloudOnlyOnline: Boolean
        get() = hasPairedBackend &&
            isDeviceNetworkReachable &&
            activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            isCloudOnline &&
            !requiresCloudSignIn &&
            !hasAnyOnlineLocalHost

    /**
     * Resolves the currently reachable Cloud Relay instance backing `(instanceId, hostname)`,
     * including Desktop restart / Cloud Relay UUID+suffix rotation (`sameHostFamily`) while
     * preserving strict per-UUID isolation for separate devices sharing a plain display name.
     */
    public fun resolveReachableRelayInstance(
        instanceId: String?,
        hostname: String?,
    ): RelayInstanceInfo? {
        if (!isDeviceNetworkReachable) return null
        if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && requiresCloudSignIn) return null
        if (availableRelayInstances.isEmpty()) return null
        val trimmedId = instanceId?.trim().orEmpty()
        val trimmedName = hostname?.trim().orEmpty()

        if (trimmedId.isNotEmpty()) {
            val exact = availableRelayInstances.firstOrNull { it.uuid == trimmedId }
            if (exact != null) {
                if (exact.status.isReachable) return exact
                // Same physical machine after Desktop restart / Cloud Relay UUID rotation
                // (e.g. `mbp01a2b3c-dark-ray` -> `mbp01a2b3c-bright-sky`, or same machine slug
                // `demo01a2b3c-dark-ray` re-registered under a new UUID):
                // ListInstances retains the old DISCONNECTED UUID alongside the new CONNECTED instance.
                // `matchesRotatedFamily` allows same-name matches only for machine-unique Relay slugs so
                // two separate devices sharing a plain display name keep strict per-UUID status.
                val exactName = exact.name.trim()
                if (exactName.isNotEmpty()) {
                    availableRelayInstances.firstOrNull {
                        it.uuid != exact.uuid && it.status.isReachable &&
                            it.matchesRotatedFamily(exactName)
                    }?.let { return it }
                }
                if (trimmedName.isNotEmpty() && !trimmedName.equals(exactName, ignoreCase = true)) {
                    availableRelayInstances.firstOrNull {
                        it.uuid != exact.uuid && it.status.isReachable &&
                            it.matchesRotatedFamily(trimmedName)
                    }?.let { return it }
                }
                return null
            }
        }
        if (trimmedName.isNotEmpty()) {
            availableRelayInstances.firstOrNull { it.name == trimmedName && it.status.isReachable }
                ?.let { return it }
            availableRelayInstances.firstOrNull { it.status.isReachable && it.sameHostFamily(trimmedName) }
                ?.let { return it }
        }
        if (trimmedId.isNotEmpty() || trimmedName.isNotEmpty()) {
            return null
        }
        val activeId = activeHost?.instanceId.orEmpty()
        if (activeId.isNotEmpty()) {
            availableRelayInstances.firstOrNull { it.uuid == activeId && it.status.isReachable }
                ?.let { return it }
        }
        return null
    }

    /**
     * Authoritative per-host online evaluation aligned with iOS (`isLocalHostOnline`):
     * - Returns `false` immediately when the mobile device has no network connectivity.
     * - On Cloud Relay with a non-empty authoritative `availableRelayInstances` snapshot, resolves
     *   exact UUID/name reachability and treats absent devices as offline (never falling back to
     *   another online peer or stale `isConnecting` state).
     * - On Direct LAN or pre-handshake/verification states with empty `availableRelayInstances`,
     *   requires both `matched.isOnline` and `isConnected`.
     */
    public fun isLocalHostOnline(instanceId: String?, hostname: String?): Boolean {
        if (!hasPairedBackend) return true
        if (!isDeviceNetworkReachable) return false
        if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && requiresCloudSignIn) return false
        val trimmedId = instanceId?.trim().orEmpty()
        val trimmedName = hostname?.trim().orEmpty()

        if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && availableRelayInstances.isNotEmpty()) {
            return resolveReachableRelayInstance(trimmedId, trimmedName) != null
        }

        if (trimmedId.isNotEmpty()) {
            knownHosts.firstOrNull { it.instanceId == trimmedId }?.let {
                return it.isOnline && isConnected
            }
        }
        if (trimmedName.isNotEmpty()) {
            val hostNameMatches = knownHosts.filter { it.hostname == trimmedName }
            if (hostNameMatches.isNotEmpty()) {
                return isConnected && hostNameMatches.any { it.isOnline }
            }
        }
        return isConnected && (activeHost?.isOnline == true)
    }

    /**
     * Computes a compact signature representing the effective Desktop host reachability for the
     * Plugins / Customizations screen so UI observers automatically reload when the target host
     * finishes connecting, comes online, rotates UUID, or switches scope — without churning on
     * unrelated peer updates.
     */
    public fun customizationsConnectivityKey(
        scopeKey: String,
        explicitInstanceUuid: String? = null,
    ): String {
        val cleanedExplicit = explicitInstanceUuid?.trim().orEmpty()
        val activeIsSyntheticCloud = activeHost?.instanceId?.startsWith("cloud-") == true
        val isCloudScope = cleanedExplicit.isEmpty() && selectedHostScope == AgentsHostFilterScope.AntigravityCloud
        val targetSummary = when {
            !hasPairedBackend -> "unpaired"
            !isDeviceNetworkReachable -> "no-network"
            activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && requiresCloudSignIn -> "reauth"
            isCloudScope -> when {
                activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY -> "offline:cloud"
                isConnecting && !isConnected -> "connecting:cloud"
                else -> "online:cloud"
            }
            isConnecting && !isConnected -> {
                val pendingTarget = cleanedExplicit.ifEmpty {
                    when (val scope = selectedHostScope) {
                        is AgentsHostFilterScope.LocalHost -> scope.id
                        else -> activeHost?.instanceId
                            ?.takeIf { !activeIsSyntheticCloud && it.isNotBlank() && it != "unpaired" }
                            ?: "all"
                    }
                }
                "connecting:$pendingTarget"
            }
            activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY -> {
                if (cleanedExplicit.isNotEmpty()) {
                    val reachable = resolveReachableRelayInstance(cleanedExplicit, null)
                    if (reachable != null) {
                        "online:${reachable.uuid}"
                    } else if (availableRelayInstances.isEmpty() && isLocalHostOnline(cleanedExplicit, null)) {
                        "online:$cleanedExplicit"
                    } else if (isConnecting) {
                        "connecting:$cleanedExplicit"
                    } else {
                        "offline:$cleanedExplicit"
                    }
                } else {
                    when (val scope = selectedHostScope) {
                        is AgentsHostFilterScope.LocalHost -> {
                            val reachable = resolveReachableRelayInstance(scope.id, scope.name)
                            if (reachable != null) {
                                "online:${reachable.uuid}"
                            } else if (availableRelayInstances.isEmpty() && isLocalHostOnline(scope.id, scope.name) && !activeIsSyntheticCloud) {
                                "online:${scope.id}"
                            } else if (isConnecting) {
                                "connecting:${scope.id}"
                            } else {
                                "offline:${scope.id}"
                            }
                        }
                        else -> {
                            val preferred = resolveReachableRelayInstance(
                                activeHost?.instanceId?.takeIf { !activeIsSyntheticCloud },
                                activeHost?.hostname?.takeIf { !activeIsSyntheticCloud },
                            ) ?: availableRelayInstances.firstOrNull { it.status.isReachable }
                            if (preferred != null) {
                                "online:${preferred.uuid}"
                            } else if (hasAnyOnlineLocalHost && !activeIsSyntheticCloud) {
                                "online:${activeHost?.instanceId.orEmpty()}"
                            } else if (isConnecting) {
                                "connecting:all"
                            } else {
                                "offline:all"
                            }
                        }
                    }
                }
            }
            else -> {
                if (isConnected && activeHost?.isOnline == true) {
                    "online:${activeHost.instanceId}"
                } else if (isConnecting) {
                    "connecting:${activeHost?.instanceId.orEmpty()}"
                } else {
                    "offline:${activeHost?.instanceId.orEmpty()}"
                }
            }
        }
        return "$scopeKey|$targetSummary"
    }

    /** Computers that are only at different points of a sync aren't a problem. One that is late or refuses the app is. */
    private fun stateOfAll(states: List<HostBusinessSyncState>): HostBusinessSyncState = when {
        states.isEmpty() -> HostBusinessSyncState.UNAVAILABLE
        states.distinct().size == 1 -> states.first()
        states.any { it == HostBusinessSyncState.STALE || it == HostBusinessSyncState.DEGRADED || it == HostBusinessSyncState.UNAVAILABLE } ->
            HostBusinessSyncState.DEGRADED
        else -> HostBusinessSyncState.SYNCING
    }

    /** Presentation only. An empty health tracker does not prove disconnection. */
    public fun displaySyncState(
        scope: AgentsHostFilterScope,
        health: Map<String, HostSyncHealth>,
        verification: Boolean = false,
    ): HostBusinessSyncState {
        if (verification || !hasPairedBackend) return HostBusinessSyncState.FRESH
        if (!isDeviceNetworkReachable || (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && requiresCloudSignIn)) {
            return HostBusinessSyncState.UNAVAILABLE
        }
        if (scope == selectedHostScope && (isSwitchingHost || verifyingTargetHostId != null || (isConnecting && !isConnected))) {
            return HostBusinessSyncState.SYNCING
        }
        fun isReconnecting(id: String) = health[id]?.reconnecting == true
        val isCloudOnly = scope == AgentsHostFilterScope.AllHosts && isCloudOnlyOnline &&
            availableRelayInstances.none { isReconnecting(it.uuid) } && knownHosts.none { isReconnecting(it.instanceId) }
        if (scope == AgentsHostFilterScope.AntigravityCloud || isCloudOnly) {
            val online = if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) isCloudOnline else isHostScopeOnline(scope)
            return if (online) health["cloud"]?.syncState ?: HostBusinessSyncState.FRESH else HostBusinessSyncState.UNAVAILABLE
        }
        if (scope == AgentsHostFilterScope.AllHosts) {
            val locals = if (availableRelayInstances.isNotEmpty()) {
                availableRelayInstances.filter { it.status.isReachable || isReconnecting(it.uuid) }
                    .map { AgentsHostFilterScope.LocalHost(it.uuid, it.name) }
            } else {
                knownHosts.ifEmpty { listOfNotNull(activeHost) }.filter { it.isOnline || isReconnecting(it.instanceId) }
                    .map { AgentsHostFilterScope.LocalHost(it.instanceId, it.hostname) }
            }
            return stateOfAll(locals.map { displaySyncState(it, health) })
        }
        if (scope !is AgentsHostFilterScope.LocalHost) return HostBusinessSyncState.UNAVAILABLE
        val key = resolveReachableRelayInstance(scope.id, scope.name)?.uuid ?: scope.id
        // The host list flips to offline at the first dropped tunnel. Until the check ends that is not an answer.
        if (health[key]?.reconnecting == true) return HostBusinessSyncState.RECONNECTING
        if (!isLocalHostOnline(scope.id, scope.name)) return HostBusinessSyncState.UNAVAILABLE
        val snapshot = health[key] ?: return HostBusinessSyncState.SYNCING
        return when {
            snapshot.authInvalidated -> HostBusinessSyncState.UNAVAILABLE
            snapshot.syncState == HostBusinessSyncState.UNKNOWN -> HostBusinessSyncState.SYNCING
            snapshot.syncState == HostBusinessSyncState.UNAVAILABLE &&
                snapshot.lastFailureReason == null && snapshot.lastTargetRpcSuccessAt == null -> HostBusinessSyncState.SYNCING
            else -> snapshot.syncState
        }
    }

    /** The state of the device that owns this conversation: the same one the header shows for that device. */
    public fun displaySyncState(
        summary: CascadeSummary,
        health: Map<String, HostSyncHealth>,
        verification: Boolean = false,
    ): HostBusinessSyncState {
        val origin = summary.originInstanceUuid?.trim().orEmpty()
        val name = summary.originHostName?.trim().orEmpty()
        // A computer connected without the relay tags its conversations with its name only.
        val isOfActiveHost = origin.isEmpty() && (name.isEmpty() || name == activeHost?.hostname?.trim())
        val scope = when {
            summary.isCloud -> AgentsHostFilterScope.AntigravityCloud
            isOfActiveHost ->
                AgentsHostFilterScope.LocalHost(activeHost?.instanceId.orEmpty(), activeHost?.hostname.orEmpty())
            else -> AgentsHostFilterScope.LocalHost(origin, name)
        }
        return displaySyncState(scope, health, verification)
    }

    /**
     * Authoritative host-scope reachability evaluation for Home header pills, Cloud mode, and All Hosts.
     */
    public fun isHostScopeOnline(scope: AgentsHostFilterScope = selectedHostScope): Boolean {
        if (!hasPairedBackend) return true
        if (!isDeviceNetworkReachable) return false
        return when (scope) {
            is AgentsHostFilterScope.LocalHost -> isLocalHostOnline(scope.id, scope.name)
            AgentsHostFilterScope.AntigravityCloud -> {
                if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                    (isCloudOnline || hasAnyOnlineLocalHost) && !requiresCloudSignIn
                } else {
                    isConnected && (activeHost?.isOnline == true)
                }
            }
            AgentsHostFilterScope.AllHosts -> {
                if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                    hasAnyOnlineLocalHost || (isCloudOnline && !requiresCloudSignIn)
                } else {
                    hasAnyOnlineLocalHost
                }
            }
        }
    }

    /**
     * Online paired desktop hosts (excluding Cloud placeholders and unpaired entries),
     * resolved with their authoritative live display names from `availableRelayInstances` when present.
     */
    public fun onlineLocalHostsForProjectCreation(isVerificationMode: Boolean = false): List<NewProjectOnlineHost> {
        if (!hasPairedBackend) {
            if (isVerificationMode) {
                val fixtureHost = activeHost?.takeIf {
                    it.instanceId != "unpaired" &&
                        it.instanceId != "antigravity-cloud" &&
                        !it.hostname.equals("cloud", ignoreCase = true)
                }
                if (fixtureHost != null) {
                    return listOf(
                        NewProjectOnlineHost(
                            instanceId = fixtureHost.instanceId,
                            displayName = fixtureHost.hostname.trim().ifBlank { "Desktop" },
                        )
                    )
                }
            }
            return emptyList()
        }
        if (!isDeviceNetworkReachable) return emptyList()

        if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && availableRelayInstances.isNotEmpty()) {
            return availableRelayInstances
                .filter { it.status.isReachable }
                .mapNotNull { inst ->
                    val resolvedName = inst.name.trim().ifEmpty {
                        knownHosts.firstOrNull { it.instanceId == inst.uuid }?.hostname?.trim().orEmpty()
                    }
                    if (inst.uuid.isBlank() || resolvedName.isBlank()) {
                        null
                    } else {
                        NewProjectOnlineHost(instanceId = inst.uuid, displayName = resolvedName)
                    }
                }
                .distinctBy { it.instanceId }
        }

        val localHosts = knownHosts.filter {
            it.instanceId != "unpaired" &&
                it.instanceId != "antigravity-cloud" &&
                !it.hostname.equals("cloud", ignoreCase = true)
        }.distinctBy { it.instanceId }

        return localHosts
            .filter { isLocalHostOnline(it.instanceId, it.hostname) }
            .map { host ->
                NewProjectOnlineHost(
                    instanceId = host.instanceId,
                    displayName = host.hostname.trim().ifBlank { "Desktop" },
                )
            }
    }

    /**
     * Resolves available run targets and default selection for New Project:
     * - 0 online devices -> Cloud only (if available), never a fake "MacBook Pro"
     * - 1 online device  -> Selected by default (unless scoped to Cloud), showing real device name
     * - N online devices -> Default one selected (honoring active scope), switchable among online devices & Cloud
     */
    public fun resolveNewProjectTargets(isVerificationMode: Boolean = false): NewProjectTargetResolution {
        val onlineHosts = onlineLocalHostsForProjectCreation(isVerificationMode = isVerificationMode)
        val cloudAvailable = if (!hasPairedBackend) {
            isVerificationMode
        } else {
            isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
        }
        return NewProjectTargetResolver.resolve(
            onlineHosts = onlineHosts,
            isCloudAvailable = cloudAvailable,
            preferredHostScope = selectedHostScope,
        )
    }
}

/**
 * Shared KMP connection & authentication state machine (`StateFlow<ConnectionState>`).
 *
 * Manages Direct LAN (`x-codeium-csrf-token` + SHA-256 pinning/TOFU), Google Cloud Relay
 * (`SAPISIDHASH` + `ListInstances` + multi-host scoping), Keychain/Keystore credential persistence,
 * network reachability monitoring, and low-power lifecycle suspension.
 */
public class ConnectionDomainStore(
    private val secretStore: SecretStore,
    private val networkMonitor: NetworkReachabilityMonitoring,
    private val powerStateProvider: PowerStateProviding,
    private val preferencesStore: KeyValuePreferencesStore,
    private val projectionStorage: ProjectionStoragePort,
    private val liveCookieProvider: LiveCookieProvider? = null,
    private val clientFactory: (
        host: RemoteHostInstance,
        csrfToken: String?,
        sessionCookie: String?,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        tlsConfig: TlsEngineConfig,
    ) -> AntigravityKmpRpcClient = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
        AntigravityKmpRpcClient(
            host = host,
            csrfToken = csrf,
            sessionCookie = cookie,
            authUser = authUser,
            resolvedInstanceUuid = resolvedUuid,
            relayApiKey = relayApiKey,
            tlsConfig = tlsConfig,
            onSetCookieReceived = { originUrl, setCookies ->
                liveCookieProvider?.applySetCookieHeaders(originUrl, setCookies)
            },
            onSilentSessionRenew = { originUrl, reason ->
                liveCookieProvider?.renewSessionSilently(originUrl, reason)
            },
        )
    },
    probeScope: CoroutineScope? = null,
) {
    private val clientMutex = Mutex()
    @kotlin.concurrent.Volatile
    private var currentClient: AntigravityKmpRpcClient? = null

    /** Non-suspending best-effort snapshot of the active RPC client for synchronous diagnostics formatting. */
    public fun activeClientSnapshotForDiagnostics(): AntigravityKmpRpcClient? = currentClient
    @kotlin.concurrent.Volatile
    private var hasActiveClientFlag: Boolean = false
    private var reconnectAttempt: Int = 0
    private var isMonitoringNetwork: Boolean = false
    private var previousNetworkStatus: NetworkReachabilityStatus? = null
    @kotlin.concurrent.Volatile
    internal var lastSettledNetworkFingerprint: String? = null
    @kotlin.concurrent.Volatile
    internal var lastNetworkRecoveryWasFromNoNetwork: Boolean = false
    internal fun currentNetworkFingerprint(): String? = previousNetworkStatus?.interfaceFingerprintOrNull
    @kotlin.concurrent.Volatile
    private var connectGeneration: Long = 0L
    private var isOptimisticInitialPairing: Boolean = false
    public var handshakeHardTimeoutMs: Long = DEFAULT_HANDSHAKE_TIMEOUT_MS
    internal var onNetworkRecovered: (() -> Unit)? = null

    /** The phone moved to another network, so whatever was measured on the old one no longer applies. */
    internal var onNetworkPathChanged: (() -> Unit)? = null

    /** Single connection-state evidence arbiter, probe coalescer, and SmartHeartbeat scheduler. */
    public val heartbeatArbiter: SmartHeartbeatCoordinator = SmartHeartbeatCoordinator(
        probeScope = probeScope,
    )
    @kotlin.concurrent.Volatile
    public var taskScheduler: UnifiedTaskNetworkScheduler? = null

    /** Monotonic, anonymized launch & foreground-resume phased diagnostics timeline (P0-0). */
    public val launchResumeTimeline: LaunchResumeTimeline = LaunchResumeTimeline()

    public fun hostCircuitState(
        hostId: String?,
        nowMs: Long = currentTimeMillis(),
    ): HostCircuitState = heartbeatArbiter.effectiveCircuitState(hostId, nowMs)

    public fun shouldAdmitHostRequest(
        hostId: String?,
        isInteractiveOrEssential: Boolean,
        nowMs: Long = currentTimeMillis(),
    ): Boolean = heartbeatArbiter.shouldAdmitRequest(
        hostId = hostId,
        isInteractiveOrEssential = isInteractiveOrEssential,
        nowMs = nowMs,
    )

    public fun notifyExplicitUserReconnect(
        hostId: String? = null,
        nowMs: Long = currentTimeMillis(),
    ) {
        heartbeatArbiter.notifyExplicitUserReconnect(hostId = hostId, nowMs = nowMs)
    }

    /**
     * Produces a live network quality + per-host circuit telemetry snapshot from KMP's
     * [AntigravityKmpRpcClient.networkQualityTracker] and [heartbeatArbiter] for iOS bridging.
     */
    @Throws(Throwable::class)
    public suspend fun currentNetworkQualityTelemetry(
        targetHostId: String? = null,
    ): KmpNetworkQualityTelemetry {
        val nowMs = currentTimeMillis()
        val conn = _state.value
        val resolvedHostId = targetHostId?.trim()?.takeIf { it.isNotEmpty() }
            ?: conn.activeHost?.instanceId?.takeIf { it.isNotBlank() && it != "unpaired" }
        val circuitState = heartbeatArbiter.effectiveCircuitState(resolvedHostId, nowMs)
        val isCircuitOpen = circuitState == HostCircuitState.CIRCUIT_OPEN
        val client = activeClient()
        val tracker = client?.networkQualityTracker
        val isReachable = conn.isDeviceNetworkReachable && !conn.isNetworkingSuspended
        val isExpensive = conn.isNetworkExpensive || (conn.isNetworkExpensiveOrConstrained && !conn.isNetworkConstrained)
        val isConstrained = conn.isNetworkConstrained
        val isLowPower = powerStateProvider.isLowPowerModeEnabled
        val currentRttMs = tracker?.currentControlEwmaRttMs(resolvedHostId) ?: 0L
        val tunnelDegraded = (tracker?.isTunnelRecentlyDegraded(nowMs, resolvedHostId) == true) ||
            (client?.isWeakNetworkLink(resolvedHostId) == true && currentRttMs < 2_500L)
        val budget = if (tracker != null) {
            tracker.classifyForTarget(
                targetId = resolvedHostId,
                isReachable = isReachable,
                isExpensiveOrCellular = isExpensive,
                isConstrainedLowData = isConstrained,
                isTunnelDegraded = tunnelDegraded,
                isCircuitOpen = isCircuitOpen,
                nowMs = nowMs,
                isLowPowerMode = isLowPower,
            )
        } else if (isCircuitOpen) {
            NetworkQualityBudget.forTier(NetworkQualityTier.TEMPORARILY_UNREACHABLE)
        } else if (!isReachable) {
            NetworkQualityBudget.forTier(NetworkQualityTier.VERY_WEAK)
        } else if (isConstrained) {
            NetworkQualityBudget.forTier(NetworkQualityTier.WEAK)
        } else if (isExpensive) {
            NetworkQualityBudget.forTier(NetworkQualityTier.CELLULAR_5G)
        } else {
            NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI)
        }
        val effectiveBudget = if (isLowPower || !ConnectionPowerPolicy.enableSpeculativePreload) {
            budget.withoutSpeculativePreload()
        } else {
            budget
        }
        return KmpNetworkQualityTelemetry(
            tierName = effectiveBudget.tier.name,
            controlEwmaRttMs = tracker?.currentControlEwmaRttMs(resolvedHostId) ?: 0L,
            controlRttSampleCount = tracker?.controlRttSampleCount(resolvedHostId) ?: 0,
            ttfbEwmaMs = tracker?.currentTtfbEwmaMs() ?: 0L,
            throughputBytesPerSec = tracker?.currentThroughputBytesPerSec() ?: 0L,
            timeoutRate = tracker?.currentTimeoutRate(resolvedHostId) ?: 0.0,
            isTunnelDegraded = tunnelDegraded,
            circuitStateLabel = circuitState.label,
            initialWindowSteps = effectiveBudget.initialWindowSteps,
            historyPageSteps = effectiveBudget.historyPageSteps,
            completedUnreadPreloadSteps = effectiveBudget.completedUnreadPreloadSteps,
            runningPreloadSteps = effectiveBudget.runningPreloadSteps,
            maxPreloadCandidates = effectiveBudget.maxPreloadCandidates,
            relayPreloadConcurrency = effectiveBudget.relayPreloadConcurrency,
            runningMinRefreshIntervalMs = effectiveBudget.runningMinRefreshIntervalMs,
            adjacentPagePrefetchDepth = effectiveBudget.adjacentPagePrefetchDepth,
            perPreloadMaxBytes = effectiveBudget.perPreloadMaxBytes,
            perMinutePreloadMaxBytes = effectiveBudget.perMinutePreloadMaxBytes,
            ordinaryReadConcurrency = effectiveBudget.ordinaryReadConcurrency,
            perDesktopBulkConcurrency = effectiveBudget.perDesktopBulkConcurrency,
        )
    }

    /** Per-host business sync health tracker strictly separating transport from verified data freshness. */
    public val hostSyncHealthTracker: HostSyncHealthTracker = HostSyncHealthTracker()

    /** Optional provider supplying the shared [UnifiedTaskNetworkScheduler] to attach to every active RPC client. */
    public var taskSchedulerProvider: (() -> UnifiedTaskNetworkScheduler)? = null

    /** Handed to every new client, so that skill lists outlive the connection. */
    internal var skillInventoryCache: SkillInventoryCache? = null

    @kotlin.concurrent.Volatile
    private var lastProbeTargetHostId: String? = null

    @kotlin.concurrent.Volatile
    public var activeConversationOriginHostId: String? = null

    @kotlin.concurrent.Volatile
    public var activeSummaryStreamTargetHostId: String? = null

    @kotlin.concurrent.Volatile
    private var activeHandshakeClient: AntigravityKmpRpcClient? = null

    @kotlin.concurrent.Volatile
    private var activeHandshakeJob: Job? = null

    @kotlin.concurrent.Volatile
    public var lastHandshakeDiagnostic: String = ""
        private set

    public fun currentHandshakeDiagnostic(): String =
        activeHandshakeClient?.currentHandshakeDiagnostic()?.takeIf { it.isNotBlank() }
            ?: lastHandshakeDiagnostic

    /** Relay computers removed on this device, with the removal time. See [withoutRemovedHosts]. */
    private val removedRelayHosts = MutableStateFlow<Map<String, Long>>(emptyMap())

    private val _state = MutableStateFlow(
        ConnectionState(
            userDisplayName = UserGreetingFormatter.formatGreetingName(
                preferencesStore.getString(KEY_USER_DISPLAY_NAME),
            ),
        ),
    )
    public val state: StateFlow<ConnectionState> = _state.asStateFlow()

    public suspend fun activeClient(): AntigravityKmpRpcClient? = clientMutex.withLock { currentClient }

    public fun hasActiveBackendClient(): Boolean = hasActiveClientFlag

    public fun currentConnectGeneration(): Long = connectGeneration

    internal fun currentReconnectAttempt(): Int = reconnectAttempt

    internal fun resetReconnectAttempt() {
        reconnectAttempt = 0
    }

    internal fun incrementReconnectAttempt(): Int {
        reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(ConnectionPowerPolicy.offlineBackoffScheduleSeconds.size)
        return reconnectAttempt
    }

    internal fun recordScheduledOfflineRetry(attempt: Int, delaySeconds: Double) {
        val nextAtMs = currentTimeMillis() + (delaySeconds * 1_000.0).toLong().coerceAtLeast(1_000L)
        _state.update { prev ->
            if (prev.isNetworkingSuspended || !prev.isDeviceNetworkReachable || !prev.hasPairedBackend) {
                prev
            } else if (prev.isConnected && prev.activeHost?.isOnline == true) {
                prev
            } else {
                prev.copy(
                    lifecyclePhase = ConnectionLifecyclePhase.OfflineBackoff(
                        attempt = attempt,
                        nextRetrySeconds = delaySeconds,
                    ),
                    nextReconnectAtEpochMs = nextAtMs,
                )
            }
        }
    }

    internal fun setRefreshingRelayHosts(refreshing: Boolean) {
        _state.update { it.copy(isRefreshingRelayHosts = refreshing) }
    }

    public fun recordDiagnosticEvent(code: String, detail: String) {
        val sanitizedDetail = sanitizeDiagnosticDetail(detail)
        val event = ConnectionDiagnosticEvent(
            timestampEpochMs = currentTimeMillis(),
            code = code.trim().take(40).ifEmpty { "event" },
            detail = sanitizedDetail,
        )
        _state.update { prev ->
            val updated = (prev.recentDiagnosticEvents + event).takeLast(MAX_DIAGNOSTIC_EVENTS)
            prev.copy(recentDiagnosticEvents = updated)
        }
    }

    public fun formatDiagnosticsReport(
        isStreamHealthy: Boolean = false,
        isUsingShortPollingFallback: Boolean = false,
        summaryStreamLine: String? = null,
    ): String {
        val snapshot = _state.value
        val client = currentClient
        val nowMs = currentTimeMillis()
        val channelLabel = when (snapshot.activeHost?.channel) {
            RemoteConnectionChannel.CLOUD_RELAY -> "Cloud Relay"
            RemoteConnectionChannel.DIRECT_HOST -> "Direct LAN"
            null -> "Unpaired"
        }
        val transportLabel = when {
            isUsingShortPollingFallback -> "HTTP Short-Polling Fallback"
            isStreamHealthy -> "Push Stream Active"
            snapshot.isConnected -> "Unary HTTP / Reconnecting Stream"
            else -> "Idle"
        }
        val networkLabel = when {
            !snapshot.isDeviceNetworkReachable -> "Unavailable"
            snapshot.isNetworkExpensiveOrConstrained -> "Cellular / Constrained"
            else -> "Reachable"
        }
        return buildString {
            appendLine("Channel: $channelLabel")
            appendLine("Phase: ${snapshot.lifecyclePhase::class.simpleName} (${snapshot.statusText})")
            appendLine("Transport: $transportLabel")
            appendLine("Network: $networkLabel | Suspended: ${snapshot.isNetworkingSuspended}")
            if (client != null) {
                appendLine(
                    "Pool Resets: total=${client.transportPoolResetCount} " +
                        "(unary=${client.unaryPoolResetCount}, stream=${client.streamingPoolResetCount}, " +
                        "interactive=${client.interactiveStreamPoolResetCount}, suppressed=${client.suppressedPoolResetCount})",
                )
                appendLine(client.readRequestCoordinator.formatCompactLineUnsafe())
                client.lastActiveCapabilitySummaryForDiagnostics?.let { capSummary ->
                    appendLine("Host Paging Caps: $capSummary")
                }
            }
            summaryStreamLine?.takeIf { it.isNotBlank() }?.let { appendLine(it) }
            val selectedTargetId = (snapshot.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
                ?.takeIf { it.isNotBlank() }
            val extraHostIds = buildList {
                for (h in snapshot.knownHosts) add(h.instanceId)
                for (r in snapshot.availableRelayInstances) add(r.uuid)
            }
            val selectionMode = when (snapshot.selectedHostScope) {
                is AgentsHostFilterScope.LocalHost -> "user-local"
                AgentsHostFilterScope.AntigravityCloud -> "user-cloud"
                AgentsHostFilterScope.AllHosts -> "user-all"
            }
            for (line in heartbeatArbiter.formatMultiHostDiagnosticsLines(
                selectedHostId = selectedTargetId,
                activeHostId = snapshot.activeHost?.instanceId,
                originHostId = activeConversationOriginHostId,
                resolvedHostId = client?.currentResolvedInstanceUuidSnapshot() ?: client?.host?.instanceId,
                probeHostId = lastProbeTargetHostId,
                streamHostId = activeSummaryStreamTargetHostId,
                additionalHostIds = extraHostIds,
                selectionMode = selectionMode,
                nowMs = nowMs,
            )) {
                appendLine(line)
            }
            val timelineLines = launchResumeTimeline.formatReportLines()
            if (timelineLines.isNotEmpty()) {
                for (line in timelineLines) {
                    appendLine(line)
                }
            }
            val latestHandshakeDiag = currentHandshakeDiagnostic().trim()
            if (latestHandshakeDiag.isNotEmpty()) {
                appendLine("Handshake Trace: ${sanitizeDiagnosticDetail(latestHandshakeDiag)}")
            }
            val events = snapshot.recentDiagnosticEvents
            if (events.isNotEmpty()) {
                appendLine("Recent Events (${events.size}):")
                for (ev in events.asReversed()) {
                    val ageSec = ((nowMs - ev.timestampEpochMs).coerceAtLeast(0L)) / 1_000L
                    appendLine("  [-${ageSec}s] ${ev.code}: ${ev.detail}")
                }
            }
            val opTrace = client?.operationTrace ?: OperationDiagnosticTrace.shared
            for (line in opTrace.formatReportLines(nowMs)) {
                appendLine(line)
            }
            val relayTrace = client?.relayNetworkTrace ?: RelayNetworkTrace.shared
            for (line in relayTrace.formatReportLines(nowMs)) {
                appendLine(line)
            }
            val transferTrace = client?.transferDiagnostics ?: NetworkTransferDiagnostics.shared
            for (line in transferTrace.formatReportLines(nowMs)) {
                appendLine(line)
            }
            val protocolTrace = client?.recentProtocolDiagnosticsSnapshot(nowMs).orEmpty()
            if (protocolTrace.isNotEmpty()) {
                appendLine("Recent Protocol Trace (${protocolTrace.size}):")
                for (entry in protocolTrace) {
                    appendLine("  $entry")
                }
            }
        }.trimEnd()
    }

    public fun startNetworkMonitoring() {
        if (isMonitoringNetwork) return
        isMonitoringNetwork = true
        networkMonitor.start { status ->
            onNetworkStatusChanged(status)
        }
    }

    public fun stopNetworkMonitoring() {
        if (!isMonitoringNetwork) return
        isMonitoringNetwork = false
        networkMonitor.stop()
    }

    public fun onNetworkStatusChanged(status: NetworkReachabilityStatus) {
        val prevStatus = previousNetworkStatus
        previousNetworkStatus = status
        val prevFpBeforeUpdate = (prevStatus as? NetworkReachabilityStatus.Satisfied)?.interfaceFingerprint
        val nextFpBeforeUpdate = (status as? NetworkReachabilityStatus.Satisfied)?.interfaceFingerprint
        val interfaceSwitchedForArbiter = status.isSatisfied &&
            prevFpBeforeUpdate != null &&
            nextFpBeforeUpdate != null &&
            prevFpBeforeUpdate != nextFpBeforeUpdate
        heartbeatArbiter.recordNetworkPath(
            isReachable = status.isSatisfied,
            interfaceChanged = interfaceSwitchedForArbiter,
        )
        if (interfaceSwitchedForArbiter || (status.isSatisfied && prevStatus?.isSatisfied == false)) {
            onNetworkPathChanged?.invoke()
        }
        var shouldNotifyRecovery = false
        var recoveredFromNoNetworkEvent = false
        var diagnosticEvent: Pair<String, String>? = null
        if (!status.isSatisfied) {
            lastSettledNetworkFingerprint = null
            lastNetworkRecoveryWasFromNoNetwork = false
        } else if (prevStatus == null) {
            lastSettledNetworkFingerprint = nextFpBeforeUpdate
        }
        _state.update { prev ->
            if (!status.isSatisfied) {
                if (prev.isDeviceNetworkReachable) {
                    diagnosticEvent = "network-lost" to "Device network path unsatisfied"
                }
                val nextPhase = when {
                    prev.isNetworkingSuspended -> prev.lifecyclePhase
                    prev.hasPairedBackend -> ConnectionLifecyclePhase.NoNetwork
                    else -> prev.lifecyclePhase
                }
                prev.copy(
                    isDeviceNetworkReachable = false,
                    isNetworkExpensiveOrConstrained = status.isExpensiveOrConstrained,
                    isNetworkExpensive = (status as? NetworkReachabilityStatus.Satisfied)?.isExpensive == true,
                    isNetworkConstrained = (status as? NetworkReachabilityStatus.Satisfied)?.isConstrained == true,
                    isConnected = false,
                    isCloudOnline = false,
                    lastPingLatencyMs = null,
                    activeHost = prev.activeHost?.copy(isOnline = false),
                    knownHosts = prev.knownHosts.map { it.copy(isOnline = false) },
                    availableRelayInstances = prev.availableRelayInstances.map {
                        it.copy(status = RelayInstanceStatus.DISCONNECTED)
                    },
                    statusText = if (prev.hasPairedBackend) "No Internet Connection" else prev.statusText,
                    lifecyclePhase = nextPhase,
                    nextReconnectAtEpochMs = null,
                )
            } else {
                val recoveredFromNoNetwork = (prevStatus != null && !prevStatus.isSatisfied) ||
                    prev.lifecyclePhase is ConnectionLifecyclePhase.NoNetwork
                val prevFp = (prevStatus as? NetworkReachabilityStatus.Satisfied)?.interfaceFingerprint
                val nextFp = (status as? NetworkReachabilityStatus.Satisfied)?.interfaceFingerprint
                val interfaceSwitched = prevFp != null && nextFp != null && prevFp != nextFp
                if (recoveredFromNoNetwork) {
                    diagnosticEvent = "network-recovered" to "Path restored (expensive=${status.isExpensiveOrConstrained})"
                } else if (interfaceSwitched) {
                    diagnosticEvent = "network-handoff" to "Interface changed (expensive=${status.isExpensiveOrConstrained})"
                }
                if ((recoveredFromNoNetwork || interfaceSwitched) &&
                    prev.hasPairedBackend &&
                    !prev.isNetworkingSuspended
                ) {
                    shouldNotifyRecovery = true
                    recoveredFromNoNetworkEvent = recoveredFromNoNetwork
                }
                val nextPhase = when {
                    prev.isNetworkingSuspended -> prev.lifecyclePhase
                    recoveredFromNoNetwork && prev.hasPairedBackend -> ConnectionLifecyclePhase.Connecting
                    else -> prev.lifecyclePhase
                }
                prev.copy(
                    isDeviceNetworkReachable = true,
                    isNetworkExpensiveOrConstrained = status.isExpensiveOrConstrained,
                    isNetworkExpensive = (status as? NetworkReachabilityStatus.Satisfied)?.isExpensive == true,
                    isNetworkConstrained = (status as? NetworkReachabilityStatus.Satisfied)?.isConstrained == true,
                    lifecyclePhase = nextPhase,
                )
            }
        }
        diagnosticEvent?.let { (code, detail) -> recordDiagnosticEvent(code, detail) }
        if (shouldNotifyRecovery) {
            lastNetworkRecoveryWasFromNoNetwork = recoveredFromNoNetworkEvent
            onNetworkRecovered?.invoke()
        }
    }

    public fun onBackground() {
        stopNetworkMonitoring()
        heartbeatArbiter.setSuspended(true)
        recordDiagnosticEvent("bg-suspend", "Networking suspended for background")
        _state.update { prev ->
            prev.copy(
                isNetworkingSuspended = true,
                lifecyclePhase = if (prev.hasPairedBackend || prev.isConnected) {
                    ConnectionLifecyclePhase.Suspended
                } else {
                    prev.lifecyclePhase
                },
                nextReconnectAtEpochMs = null,
            )
        }
    }

    public fun onForeground() {
        startNetworkMonitoring()
        heartbeatArbiter.setSuspended(false)
        recordDiagnosticEvent("fg-resume", "Networking resumed for foreground")
        _state.update { prev ->
            val resumedPhase = if (prev.lifecyclePhase is ConnectionLifecyclePhase.Suspended) {
                when {
                    !prev.isDeviceNetworkReachable -> ConnectionLifecyclePhase.NoNetwork
                    prev.isConnected -> ConnectionLifecyclePhase.OnlineIdle
                    else -> ConnectionLifecyclePhase.Connecting
                }
            } else {
                prev.lifecyclePhase
            }
            prev.copy(
                isNetworkingSuspended = false,
                lifecyclePhase = resumedPhase,
            )
        }
    }

    /**
     * Immediately transitions connection state into a non-blocking connecting shell (with a clean
     * human-friendly placeholder instead of a raw UUID) so first-time QR pairing enters Home right
     * away and updates to the authoritative hostname as soon as `ListInstances` completes (~1 RTT).
     */
    public fun beginOptimisticConnectingSession(
        hostName: String,
        channel: RemoteConnectionChannel,
        endpointUrlString: String,
        instanceId: String? = null,
        isRestoringSaved: Boolean = false,
    ) {
        val trimmedUrl = endpointUrlString.trim()
        val parsed = RemoteHostInstance.parseRemoteControlTarget(trimmedUrl)
        val displayHost = friendlyPlaceholderHostName(hostName, channel)
        val resolvedId = instanceId?.trim()?.takeIf { it.isNotEmpty() && it != "unpaired" }
            ?: parsed?.instanceId?.takeIf { it.isNotEmpty() }
            ?: if (channel == RemoteConnectionChannel.DIRECT_HOST) {
                directHostInstanceId(trimmedUrl)
            } else {
                displayHost
            }
        val placeholderHost = RemoteHostInstance(
            instanceId = resolvedId,
            hostname = displayHost,
            channel = channel,
            endpointUrl = trimmedUrl.ifEmpty { SapisidHashGenerator.DEFAULT_ORIGIN },
            isOnline = false,
        )
        val alreadyVerified = _state.value.hasPairedBackend && !isOptimisticInitialPairing
        isOptimisticInitialPairing = !isRestoringSaved && !alreadyVerified
        _state.update { prev ->
            val updatedHosts = mergeHostList(
                existing = prev.knownHosts.filterNot { it.instanceId == "unpaired" },
                incoming = listOf(placeholderHost),
            )
            val nextActive = if (prev.activeHost == null ||
                prev.activeHost.instanceId == "unpaired" ||
                prev.activeHost.instanceId == placeholderHost.instanceId ||
                !prev.hasPairedBackend
            ) {
                placeholderHost
            } else {
                prev.activeHost
            }
            prev.copy(
                hasPairedBackend = true,
                isConnected = false,
                isConnecting = true,
                requiresCloudSignIn = if (!isRestoringSaved) false else prev.requiresCloudSignIn,
                errorText = null,
                statusText = "Connecting · $displayHost...",
                lifecyclePhase = ConnectionLifecyclePhase.Connecting,
                activeHost = nextActive,
                knownHosts = updatedHosts,
                connectingHost = placeholderHost,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun connectDirectLan(
        endpointUrlString: String,
        csrfToken: String,
        certSha256: String? = null,
        hostName: String = "Desktop",
        isRestoringSavedSession: Boolean = false,
    ): BackendHandshakeResult = connectDirectLanInternal(
        endpointUrlString = endpointUrlString,
        csrfToken = csrfToken,
        certSha256 = certSha256,
        hostName = hostName,
        isRestoringSavedSession = isRestoringSavedSession,
        isBackgroundRecovery = false,
    )

    internal suspend fun connectDirectLanInternal(
        endpointUrlString: String,
        csrfToken: String,
        certSha256: String? = null,
        hostName: String = "Desktop",
        isRestoringSavedSession: Boolean = false,
        isBackgroundRecovery: Boolean = false,
    ): BackendHandshakeResult {
        val wasOptimisticInitial = isOptimisticInitialPairing && !isRestoringSavedSession
        val trimmed = endpointUrlString.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            if (wasOptimisticInitial) {
                isOptimisticInitialPairing = false
            }
            _state.update {
                it.copy(
                    hasPairedBackend = if (wasOptimisticInitial) false else it.hasPairedBackend,
                    errorText = "Invalid endpoint URL: $endpointUrlString",
                    isConnecting = false,
                    lifecyclePhase = if (wasOptimisticInitial) ConnectionLifecyclePhase.Disconnected else it.lifecyclePhase,
                )
            }
            throw AntigravityRpcError.InvalidEndpoint(endpointUrlString)
        }

        val hostPart = trimmed.substringAfter("://").substringBefore('/').substringBefore(':')
        val hostInstance = RemoteHostInstance(
            instanceId = directHostInstanceId(trimmed),
            hostname = hostName,
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = trimmed,
            isOnline = true,
            certificateFingerprintSha256 = certSha256 ?: "TOFU-LOCAL-TLS",
        )

        val generation = ++connectGeneration
        activeHandshakeJob?.cancel(CancellationException("Superseded by newer connect"))
        activeHandshakeJob = null
        if (!isBackgroundRecovery) {
            _state.update {
                it.copy(
                    isConnecting = true,
                    errorText = null,
                    statusText = "Handshaking with ${hostPart.ifEmpty { trimmed }}...",
                    lifecyclePhase = ConnectionLifecyclePhase.Connecting,
                    connectGeneration = generation,
                    connectingHost = hostInstance,
                )
            }
        } else {
            _state.update { it.copy(connectGeneration = generation) }
        }

        val tlsConfig = TlsEngineConfig(
            pinnedFingerprintSha256 = certSha256,
            allowLocalSelfSignedTofu = true,
            bypassProxyForLocalHosts = true,
        )
        val candidate = clientFactory(hostInstance, csrfToken, null, null, null, null, tlsConfig)
        attachPersistedCapabilities(candidate)

        return try {
            val handshake = awaitHandshakeWithHardTimeout(candidate, allowCrossHostFallback = true)
            if (connectGeneration != generation) {
                candidate.close()
                throw CancellationException("Connection superseded or cancelled")
            }
            val verifiedHost = hostInstance.copy(
                hostname = handshake.resolvedHostname?.takeIf { it.isNotBlank() } ?: hostName,
                // Until the computer tells its version again, the last known one stays.
                version = handshake.serverVersion.ifBlank {
                    _state.value.knownHosts.firstOrNull { it.instanceId == hostInstance.instanceId }?.version.orEmpty()
                },
                isOnline = handshake.isSelectedHostOnline,
                latencyMs = handshake.latencyMs,
            )
            replaceClient(candidate)
            reconnectAttempt = 0
            isOptimisticInitialPairing = false
            if (verifiedHost.isOnline) {
                recordConfirmedHostOnline(verifiedHost.instanceId)
                hostSyncHealthTracker.recordTransportState(verifiedHost.instanceId, HostTransportState.ONLINE)
                if (handshake.latencyMs > 0) {
                    candidate.networkQualityTracker.recordControlRttSample(
                        rttMs = handshake.latencyMs.toLong(),
                        targetId = verifiedHost.instanceId,
                    )
                }
            }
            startNetworkMonitoring()

            val updatedHosts = mergeHostList(_state.value.knownHosts, listOf(verifiedHost))
            projectionStorage.saveKnownHosts(updatedHosts)
            secretStore.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = trimmed,
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    hostname = verifiedHost.hostname,
                    csrfToken = csrfToken,
                    certFingerprintSha256 = certSha256,
                    pairedAtEpochMs = currentTimeMillis(),
                )
            )
            _state.update {
                it.copy(
                    hasPairedBackend = true,
                    isConnected = handshake.isSelectedHostOnline,
                    isCloudOnline = handshake.isSelectedHostOnline,
                    isConnecting = false,
                    isDemoMode = false,
                    requiresCloudSignIn = false,
                    lifecyclePhase = ConnectionLifecyclePhase.OnlineIdle,
                    nextReconnectAtEpochMs = null,
                    statusText = "Connected · ${verifiedHost.hostname} · ${handshake.latencyMs}ms",
                    errorText = null,
                    activeHost = verifiedHost,
                    knownHosts = updatedHosts,
                    lastPingLatencyMs = handshake.latencyMs,
                    connectGeneration = generation,
                )
            }
            handshake
        } catch (e: Throwable) {
            candidate.close()
            if (connectGeneration == generation) {
                handleConnectFailure(
                    host = hostInstance,
                    error = e,
                    isRestoringSavedSession = isRestoringSavedSession,
                    wasOptimisticInitial = wasOptimisticInitial,
                    isBackgroundRecovery = isBackgroundRecovery,
                )
            }
            throw e
        }
    }

    @Throws(Throwable::class)
    public suspend fun connectCloudRelay(
        relayUrlString: String,
        sessionCookie: String,
        authUser: String? = null,
        resolvedInstanceUuid: String? = null,
        relayApiKey: String? = null,
        hostName: String = "Antigravity Desktop",
        isRestoringSavedSession: Boolean = false,
        strictTargetMatch: Boolean = false,
        deadlineBudget: OperationDeadlineBudget? = null,
    ): BackendHandshakeResult = connectCloudRelayInternal(
        relayUrlString = relayUrlString,
        sessionCookie = sessionCookie,
        authUser = authUser,
        resolvedInstanceUuid = resolvedInstanceUuid,
        relayApiKey = relayApiKey,
        hostName = hostName,
        isRestoringSavedSession = isRestoringSavedSession,
        strictTargetMatch = strictTargetMatch,
        skipLiveCookieRead = false,
        deadlineBudget = deadlineBudget,
    )

    internal suspend fun connectCloudRelayInternal(
        relayUrlString: String,
        sessionCookie: String,
        authUser: String? = null,
        resolvedInstanceUuid: String? = null,
        relayApiKey: String? = null,
        hostName: String = "Antigravity Desktop",
        isRestoringSavedSession: Boolean = false,
        strictTargetMatch: Boolean = false,
        skipLiveCookieRead: Boolean = false,
        isBackgroundRecovery: Boolean = false,
        deadlineBudget: OperationDeadlineBudget? = null,
    ): BackendHandshakeResult {
        val wasOptimisticInitial = isOptimisticInitialPairing && !isRestoringSavedSession
        val trimmedInput = relayUrlString.trim()
        val parsed = RemoteHostInstance.parseRemoteControlTarget(
            trimmedInput.ifEmpty { SapisidHashGenerator.DEFAULT_ORIGIN }
        )
        val canonicalUrl = parsed?.canonicalRelayUrlString ?: trimmedInput
        if (!canonicalUrl.startsWith("http://", ignoreCase = true) && !canonicalUrl.startsWith("https://", ignoreCase = true)) {
            if (wasOptimisticInitial) {
                isOptimisticInitialPairing = false
            }
            _state.update {
                it.copy(
                    hasPairedBackend = if (wasOptimisticInitial) false else it.hasPairedBackend,
                    errorText = "Invalid Remote Control link: $relayUrlString",
                    isConnecting = false,
                    lifecyclePhase = if (wasOptimisticInitial) ConnectionLifecyclePhase.Disconnected else it.lifecyclePhase,
                )
            }
            throw AntigravityRpcError.InvalidEndpoint(relayUrlString)
        }
        val originPrefix = parsed?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN
        val hasFreshExplicitAuthCookies = !isRestoringSavedSession &&
            SapisidHashGenerator.hasRequiredGoogleAuthCookies(sessionCookie)
        val liveCookie = if (skipLiveCookieRead || hasFreshExplicitAuthCookies) {
            ""
        } else {
            liveCookieProvider?.readCookieHeader(originPrefix)?.trim().orEmpty()
        }
        var trimmedCookie = if (isRestoringSavedSession) {
            SapisidHashGenerator.mergeRelayCookieHeaders(
                fallbackCookieHeader = sessionCookie,
                liveCookieHeader = liveCookie,
            )
        } else {
            SapisidHashGenerator.mergeRelayCookieHeaders(
                fallbackCookieHeader = liveCookie,
                liveCookieHeader = sessionCookie,
            )
        }
        var silentRenewedApiKey: String? = null
        var silentRenewedAuthUser: String? = null
        if (trimmedCookie.isEmpty()) {
            val silentOutcome = try {
                liveCookieProvider?.renewSessionSilently(
                    originUrl = originPrefix,
                    reason = if (isRestoringSavedSession) "cold-start-missing-cookie" else "connect-missing-cookie",
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            val silentCookieHeader = silentOutcome?.cookieHeader?.trim()?.takeIf { it.isNotEmpty() }
            if (silentOutcome != null &&
                !silentOutcome.requiresInteractiveSignIn &&
                silentCookieHeader != null
            ) {
                val sanitizedSilent = SapisidHashGenerator.sanitizeGoogleRelayCookieHeader(silentCookieHeader)
                if (SapisidHashGenerator.hasRequiredGoogleAuthCookies(sanitizedSilent)) {
                    trimmedCookie = sanitizedSilent
                    silentRenewedApiKey = silentOutcome.relayApiKey?.trim()?.takeIf { it.isNotEmpty() }
                    silentRenewedAuthUser = silentOutcome.authUser?.trim()?.takeIf { it.isNotEmpty() }
                }
            }
        }
        if (trimmedCookie.isEmpty()) {
            val backoffDelay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                0,
                powerStateProvider.isLowPowerModeEnabled,
            )
            if (wasOptimisticInitial) {
                isOptimisticInitialPairing = false
            }
            _state.update {
                val keepPaired = it.hasPairedBackend && !wasOptimisticInitial
                it.copy(
                    hasPairedBackend = keepPaired,
                    isConnected = false,
                    isConnecting = false,
                    requiresCloudSignIn = true,
                    lifecyclePhase = if (keepPaired) {
                        ConnectionLifecyclePhase.OfflineBackoff(attempt = 0, nextRetrySeconds = backoffDelay)
                    } else {
                        ConnectionLifecyclePhase.Disconnected
                    },
                    errorText = "Google Sign-In required to pair via Cloud Relay.",
                    statusText = "Google Sign-In Expired",
                )
            }
            throw AntigravityRpcError.Unauthorized("Missing Google session cookie")
        }

        val effectiveAuth = authUser ?: silentRenewedAuthUser ?: parsed?.authUser
        val initialId = parsed?.instanceId?.takeIf { it.isNotEmpty() } ?: "auto"
        val cleanInitialHostName = friendlyPlaceholderHostName(hostName, RemoteConnectionChannel.CLOUD_RELAY)
        val hostInstance = RemoteHostInstance(
            instanceId = resolvedInstanceUuid ?: initialId,
            hostname = cleanInitialHostName,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = canonicalUrl,
            isOnline = true,
        )
        if (!isRestoringSavedSession) {
            // The user chose this computer again.
            removedRelayHosts.update { it - hostInstance.instanceId }
        }

        val generation = ++connectGeneration
        activeHandshakeJob?.cancel(CancellationException("Superseded by newer connect"))
        activeHandshakeJob = null
        if (!isBackgroundRecovery) {
            _state.update {
                it.copy(
                    isConnecting = true,
                    requiresCloudSignIn = if (hasFreshExplicitAuthCookies) false else it.requiresCloudSignIn,
                    errorText = null,
                    statusText = "Connecting · $cleanInitialHostName...",
                    lifecyclePhase = ConnectionLifecyclePhase.Connecting,
                    connectGeneration = generation,
                    connectingHost = hostInstance,
                )
            }
        } else {
            _state.update { it.copy(connectGeneration = generation) }
        }

        val tlsConfig = TlsEngineConfig(
            pinnedFingerprintSha256 = null,
            allowLocalSelfSignedTofu = false,
            bypassProxyForLocalHosts = true,
        )
        val isLoopbackOrigin = SapisidHashGenerator.isLoopbackOrigin(originPrefix)
        fun acceptRelayKey(raw: String?): String? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return if (isLoopbackOrigin || SapisidHashGenerator.isPlausibleGoogleApiKey(trimmed)) trimmed else null
        }
        val effectiveApiKey = acceptRelayKey(relayApiKey)
            ?: acceptRelayKey(silentRenewedApiKey)
            ?: run {
                val saved = secretStore.loadCredentials()
                val savedKey = acceptRelayKey(saved?.relayApiKey)
                val savedOrigin = saved?.endpointUrlString
                    ?.let { RemoteHostInstance.parseRemoteControlTarget(it)?.relayOrigin }
                if (savedKey != null && (isRestoringSavedSession || savedOrigin == originPrefix)) {
                    savedKey
                } else {
                    null
                }
            }
        val candidate = clientFactory(hostInstance, null, trimmedCookie, effectiveAuth, resolvedInstanceUuid, effectiveApiKey, tlsConfig)
        if (launchResumeTimeline.currentSessionId() == null) {
            launchResumeTimeline.beginSession(
                trigger = if (isRestoringSavedSession) LaunchResumeTrigger.COLD_LAUNCH else LaunchResumeTrigger.MANUAL_RECONNECT,
                connectGeneration = generation,
                targetHostId = resolvedInstanceUuid ?: initialId,
                cacheState = if (_state.value.knownHosts.isNotEmpty()) "hit" else "miss",
            )
        }
        launchResumeTimeline.markMilestone(
            stage = LaunchResumeTimeline.STAGE_CREDENTIALS_READY,
            connectGeneration = generation,
            targetHostId = resolvedInstanceUuid ?: initialId,
        )
        launchResumeTimeline.recordClientReady(
            origin = "created",
            connectGeneration = generation,
        )
        attachPersistedCapabilities(candidate)
        if (isRestoringSavedSession) {
            if (isDirectCloudAccountNegativeCached(originPrefix, effectiveAuth)) {
                candidate.seedDirectCloudAccountUnavailable(true)
            }
        } else {
            clearDirectCloudAccountNegativeCache(originPrefix, effectiveAuth)
            if (hasFreshExplicitAuthCookies) {
                candidate.setSuppressSilentRenewalDuringHandshake(true)
            }
        }

        return try {
            val handshake = awaitHandshakeWithHardTimeout(
                candidate = candidate,
                allowCrossHostFallback = !strictTargetMatch,
                deadlineBudget = deadlineBudget,
                onRelayResolved = { resolution ->
                    if (connectGeneration != generation) return@awaitHandshakeWithHardTimeout
                    val resolvedName = resolution.selected.name.trim().ifBlank { cleanInitialHostName }
                    val resolvedUuid = resolution.selected.uuid.trim().ifBlank { hostInstance.instanceId }
                    launchResumeTimeline.recordRelayListed(
                        source = "wire",
                        registrationStatus = resolution.selected.status.name.lowercase(),
                        targetHostId = resolvedUuid,
                        connectGeneration = generation,
                    )
                    val resolvedRelayUrl = "${originPrefix.trimEnd('/')}/r/$resolvedUuid"
                    val resolvedHost = RemoteHostInstance(
                        instanceId = resolvedUuid,
                        hostname = resolvedName,
                        version = resolution.selected.version,
                        channel = RemoteConnectionChannel.CLOUD_RELAY,
                        endpointUrl = resolvedRelayUrl,
                        isOnline = false,
                    )
                    _state.update { prev ->
                        if (connectGeneration != generation) return@update prev
                        if (isBackgroundRecovery && !resolution.selected.status.isReachable) {
                            return@update prev
                        }
                        val listedInstances = withoutRemovedHosts(resolution.allInstances)
                        val resolvedPeers = listedInstances.map { inst ->
                            RemoteHostInstance(
                                instanceId = inst.uuid,
                                hostname = inst.name,
                                version = inst.version,
                                channel = RemoteConnectionChannel.CLOUD_RELAY,
                                endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                                isOnline = inst.status.isReachable,
                            )
                        }
                        prev.copy(
                            requiresCloudSignIn = false,
                            errorText = null,
                            activeHost = resolvedHost,
                            connectingHost = null,
                            knownHosts = mergeHostList(
                                existing = prev.knownHosts.filterNot { it.instanceId == "unpaired" },
                                incoming = listOf(resolvedHost) + resolvedPeers,
                                markAbsentCloudRelayOffline = resolvedPeers.isNotEmpty(),
                            ),
                            availableRelayInstances = listedInstances,
                            activeAuthUser = resolution.matchedAuthUser.ifBlank { prev.activeAuthUser },
                            statusText = "Syncing · $resolvedName...",
                        )
                    }
                },
            )
            if (connectGeneration != generation) {
                candidate.close()
                throw CancellationException("Connection superseded or cancelled")
            }
            val finalHostName = handshake.resolvedHostname?.takeIf { it.isNotBlank() } ?: cleanInitialHostName
            val finalUuid = handshake.resolvedInstanceUuid?.takeIf { it.isNotBlank() } ?: hostInstance.instanceId
            val finalAuthUser = handshake.resolvedAuthUser ?: effectiveAuth ?: "0"
            if (candidate.hasObservedDirectCloudAccountUnavailable()) {
                recordDirectCloudAccountUnavailable(originPrefix, finalAuthUser)
                if (effectiveAuth != null && effectiveAuth != finalAuthUser) {
                    recordDirectCloudAccountUnavailable(originPrefix, effectiveAuth)
                }
            } else if (handshake.isCloudReachable) {
                clearDirectCloudAccountNegativeCache(originPrefix, finalAuthUser)
            }
            val finalApiKey = candidate.currentRelayApiKey() ?: handshake.resolvedRelayApiKey ?: effectiveApiKey
            val finalRelayUrl = "${originPrefix.trimEnd('/')}/r/$finalUuid"

            val measuredTargetLatencyMs = handshake.targetLatencyMs?.takeIf { it > 0 }
            val verifiedHost = RemoteHostInstance(
                instanceId = finalUuid,
                hostname = finalHostName,
                version = handshake.serverVersion,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = finalRelayUrl,
                isOnline = handshake.isSelectedHostOnline,
                latencyMs = measuredTargetLatencyMs ?: 0,
            )

            replaceClient(candidate)
            reconnectAttempt = 0
            isOptimisticInitialPairing = false
            val handshakeConfirmedAtMs = currentTimeMillis()
            val controlRttSampleMs = handshake.controlPlaneRttMs?.takeIf { it > 0 }?.toLong()
            if (controlRttSampleMs != null) {
                candidate.networkQualityTracker.recordControlRttSample(
                    rttMs = controlRttSampleMs,
                    targetId = verifiedHost.instanceId,
                )
                launchResumeTimeline.recordRelayListed(
                    source = "wire",
                    registrationStatus = if (handshake.isSelectedHostOnline) "connected" else (handshake.targetVerificationSource ?: "offline"),
                    controlRttMs = controlRttSampleMs,
                    targetHostId = finalUuid,
                    connectGeneration = generation,
                )
            }
            if (verifiedHost.isOnline && handshake.targetVerified) {
                recordConfirmedHostOnline(verifiedHost.instanceId, handshakeConfirmedAtMs)
                hostSyncHealthTracker.recordTransportState(verifiedHost.instanceId, HostTransportState.ONLINE)
                heartbeatArbiter.recordTargetBusinessEvidence(
                    hostId = verifiedHost.instanceId,
                    kind = ConnectionEvidenceKind.TARGET_BUSINESS_RPC,
                    nowMs = handshakeConfirmedAtMs,
                )
                val targetRttForQuality = measuredTargetLatencyMs ?: handshake.latencyMs
                if (targetRttForQuality > 0) {
                    candidate.networkQualityTracker.recordControlRttSample(
                        rttMs = targetRttForQuality.toLong(),
                        targetId = verifiedHost.instanceId,
                    )
                }
                val connectedLatencySource = when {
                    measuredTargetLatencyMs != null -> "target_rpc_rtt"
                    handshake.targetVerificationSource == "fresh_evidence" -> "fresh_evidence"
                    else -> "unknown"
                }
                launchResumeTimeline.recordTargetVerified(
                    source = handshake.targetVerificationSource ?: "target_rpc",
                    targetHostId = finalUuid,
                    targetRpcLatencyMs = measuredTargetLatencyMs?.toLong(),
                    evidenceAgeMs = handshake.targetEvidenceAgeMs,
                    connectedLatencySource = connectedLatencySource,
                    connectGeneration = generation,
                )
                launchResumeTimeline.recordOnlinePublished(
                    connectedLatencySource = connectedLatencySource,
                    handshakeTrace = handshake.handshakeTraceSummary ?: candidate.currentHandshakeDiagnostic(),
                    targetHostId = finalUuid,
                    connectGeneration = generation,
                )
            } else {
                hostSyncHealthTracker.recordHostListOfflineHint(verifiedHost.instanceId)
                launchResumeTimeline.recordHandshakeTrace(
                    trace = handshake.handshakeTraceSummary ?: candidate.currentHandshakeDiagnostic(),
                    blockingDependency = handshake.targetVerificationSource,
                )
            }
            val e2eVerifiedIds = handshake.succeededInstanceUuids.toSet()
            for (inst in handshake.availableRelayInstances) {
                if (inst.uuid == verifiedHost.instanceId) {
                    if (inst.status.isReachable && !(verifiedHost.isOnline && handshake.targetVerified)) {
                        // Selected host is reported reachable in ListInstances, but target E2E verify did not pass yet.
                        hostSyncHealthTracker.recordHostListOnlineHint(inst.uuid)
                    }
                } else if (inst.status.isReachable) {
                    // Only record confirmed online for peers that were actually verified in this handshake.
                    if (inst.uuid in e2eVerifiedIds) {
                        recordConfirmedHostOnline(inst.uuid, handshakeConfirmedAtMs)
                        hostSyncHealthTracker.recordTransportState(inst.uuid, HostTransportState.ONLINE)
                    } else {
                        // Weak list-online signal only — do NOT stamp E2E confirmed online or FRESH sync!
                        hostSyncHealthTracker.recordHostListOnlineHint(inst.uuid)
                    }
                } else {
                    hostSyncHealthTracker.recordHostListOfflineHint(inst.uuid)
                }
            }
            startNetworkMonitoring()

            val listedInstances = withoutRemovedHosts(handshake.availableRelayInstances)
            val relayHosts = listedInstances.map { inst ->
                RemoteHostInstance(
                    instanceId = inst.uuid,
                    hostname = inst.name,
                    version = inst.version,
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                    isOnline = if (inst.uuid == finalUuid) handshake.isSelectedHostOnline else inst.status.isReachable,
                    latencyMs = if (inst.uuid == finalUuid) (measuredTargetLatencyMs ?: 0) else 0,
                )
            }
            val updatedHosts = mergeHostList(
                existing = _state.value.knownHosts,
                incoming = listOf(verifiedHost) + relayHosts,
                markAbsentCloudRelayOffline = listedInstances.isNotEmpty(),
            )
            projectionStorage.saveKnownHosts(updatedHosts)
            secretStore.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = finalRelayUrl,
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = finalHostName,
                    sessionCookie = null,
                    authUser = finalAuthUser,
                    resolvedInstanceUuid = finalUuid,
                    relayApiKey = finalApiKey,
                    pairedAtEpochMs = currentTimeMillis(),
                ).sanitizedForCloudRelayStorage(stripSessionCookie = true)
            )

            val cloudOnline = handshake.isCloudReachable || handshake.isSelectedHostOnline
            val isUnverifiedResponsiveTimeout = !handshake.isSelectedHostOnline &&
                handshake.targetVerificationSource == "unverified"
            val offlineDelaySec = if (handshake.isSelectedHostOnline) {
                null
            } else {
                ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(0, powerStateProvider.isLowPowerModeEnabled)
            }
            val phase = if (handshake.isSelectedHostOnline) {
                ConnectionLifecyclePhase.OnlineIdle
            } else {
                ConnectionLifecyclePhase.OfflineBackoff(attempt = 0, nextRetrySeconds = offlineDelaySec!!)
            }
            val nextRetryAt = offlineDelaySec?.let { currentTimeMillis() + (it * 1_000.0).toLong() }
            val connectedStatusLabel = if (measuredTargetLatencyMs != null) {
                "Connected · $finalHostName · ${measuredTargetLatencyMs}ms"
            } else {
                "Connected · $finalHostName"
            }
            _state.update {
                it.copy(
                    hasPairedBackend = true,
                    isConnected = handshake.isSelectedHostOnline,
                    isCloudOnline = cloudOnline,
                    isConnecting = false,
                    isDemoMode = false,
                    requiresCloudSignIn = false,
                    lifecyclePhase = phase,
                    nextReconnectAtEpochMs = nextRetryAt,
                    statusText = when {
                        handshake.isSelectedHostOnline -> connectedStatusLabel
                        isUnverifiedResponsiveTimeout && cloudOnline -> "Cloud Online · $finalHostName not responding"
                        isUnverifiedResponsiveTimeout -> "Waiting for $finalHostName..."
                        cloudOnline -> "Cloud Online · Local hosts offline"
                        else -> "Offline · $finalHostName"
                    },
                    errorText = when {
                        handshake.isSelectedHostOnline -> null
                        cloudOnline -> null
                        isUnverifiedResponsiveTimeout -> "$finalHostName is not responding yet."
                        else -> "$finalHostName is currently offline."
                    },
                    activeHost = verifiedHost,
                    knownHosts = updatedHosts,
                    availableRelayInstances = listedInstances,
                    activeAuthUser = finalAuthUser,
                    lastPingLatencyMs = if (handshake.isSelectedHostOnline) measuredTargetLatencyMs else null,
                    connectGeneration = generation,
                )
            }
            forgetHostsRemovedDuringHandshake()
            handshake.copy(resolvedRelayApiKey = finalApiKey)
        } catch (e: Throwable) {
            if (!isLoopbackOrigin && (
                    e is AntigravityRpcError.Unauthorized ||
                        (e is AntigravityRpcError.HttpError && SapisidHashGenerator.isInvalidApiKeyError(e.statusCode, e.body))
                    )
            ) {
                AntigravityKmpRpcClient.clearCachedOriginRelayApiKey(originPrefix)
            }
            val keepClientForDirectCloud = e !is CancellationException &&
                e !is AntigravityRpcError.Unauthorized &&
                (isRestoringSavedSession || (_state.value.hasPairedBackend && !wasOptimisticInitial)) &&
                connectGeneration == generation &&
                activeClient() == null
            if (keepClientForDirectCloud) {
                val prevState = _state.value
                val offlineRelayInstances = if (prevState.availableRelayInstances.isNotEmpty()) {
                    prevState.availableRelayInstances.map { it.copy(status = RelayInstanceStatus.DISCONNECTED) }
                } else {
                    prevState.knownHosts
                        .filter { it.channel == RemoteConnectionChannel.CLOUD_RELAY && it.instanceId != "unpaired" }
                        .map {
                            RelayInstanceInfo(
                                uuid = it.instanceId,
                                name = it.hostname,
                                version = it.version,
                                status = RelayInstanceStatus.DISCONNECTED,
                            )
                        }
                }
                candidate.seedRelayState(
                    resolvedInstanceUuid = resolvedInstanceUuid,
                    authUser = effectiveAuth,
                    relayApiKey = effectiveApiKey,
                    relayInstances = offlineRelayInstances,
                )
                replaceClient(candidate)
            } else {
                candidate.close()
            }
            if (connectGeneration == generation) {
                handleConnectFailure(
                    host = hostInstance,
                    error = e,
                    isRestoringSavedSession = isRestoringSavedSession,
                    wasOptimisticInitial = wasOptimisticInitial,
                    isBackgroundRecovery = isBackgroundRecovery,
                )
            }
            throw e
        }
    }

    @Throws(Throwable::class)
    public suspend fun connectWithPairingUri(
        rawUri: String,
        fallbackCookie: String = "",
    ): BackendHandshakeResult {
        val trimmed = rawUri.trim()
        DirectPairingLink.parse(trimmed)?.let { link ->
            return connectDirectLan(
                endpointUrlString = link.endpointUrl,
                csrfToken = link.csrfToken,
                certSha256 = link.certSha256,
                hostName = link.name ?: "Desktop",
            )
        }
        val parsed = RemoteHostInstance.parseRemoteControlTarget(trimmed)
        if (parsed != null) {
            val savedCreds = secretStore.loadCredentials()
            val liveCookie = liveCookieProvider?.readCookieHeader(parsed.relayOrigin)?.trim().orEmpty()
            val mergedSavedOrLive = SapisidHashGenerator.mergeRelayCookieHeaders(
                fallbackCookieHeader = savedCreds?.sessionCookie.orEmpty(),
                liveCookieHeader = liveCookie,
            )
            val cookie = fallbackCookie.trim().ifEmpty { mergedSavedOrLive }
            val authUser = parsed.authUser ?: savedCreds?.authUser
            return connectCloudRelay(
                relayUrlString = trimmed,
                sessionCookie = cookie,
                authUser = authUser,
                relayApiKey = savedCreds?.relayApiKey,
                hostName = parsed.instanceId.ifEmpty { "Antigravity Desktop" },
            )
        }
        return connectDirectLan(endpointUrlString = trimmed, csrfToken = fallbackCookie)
    }

    /**
     * [connectWithPairingUri] for a link that was opened outside the app. Its computer takes the place of the one before
     * only when it answers: until then neither the client nor the stored sign-in changes, and a failure puts the rest back.
     */
    internal suspend fun connectWithOpenedLink(rawUri: String): BackendHandshakeResult {
        val before = _state.value
        val hadComputer = before.hasPairedBackend && !isOptimisticInitialPairing
        return try {
            connectWithPairingUri(rawUri)
        } catch (superseded: CancellationException) {
            throw superseded
        } catch (error: Throwable) {
            if (hadComputer && !_state.value.isConnecting && !_state.value.isConnected) putBack(before)
            throw error
        }
    }

    private fun putBack(before: ConnectionState) = _state.update { now ->
        now.copy(
            hasPairedBackend = true,
            isConnected = before.isConnected,
            isCloudOnline = before.isCloudOnline,
            lifecyclePhase = if (before.isConnected) before.lifecyclePhase else now.lifecyclePhase,
            nextReconnectAtEpochMs = if (before.isConnected) before.nextReconnectAtEpochMs else now.nextReconnectAtEpochMs,
            statusText = before.statusText,
            errorText = before.errorText,
            activeHost = before.activeHost,
            knownHosts = before.knownHosts,
            availableRelayInstances = before.availableRelayInstances,
            activeAuthUser = before.activeAuthUser,
            lastPingLatencyMs = before.lastPingLatencyMs,
            requiresCloudSignIn = before.requiresCloudSignIn,
            connectingHost = null,
        )
    }

    /** Whether a link leads to a computer that is paired already, also before the stored ones are in [state]. */
    internal suspend fun isLinkToPairedComputer(rawUri: String): Boolean {
        if (secretStore.loadCredentials() == null) return false
        val here = _state.value.knownHosts.ifEmpty { projectionStorage.loadKnownHosts() }
        return PairingLinkQuestion.isForAKnownComputer(rawUri, here)
    }

    /** Says why a link is of no use, on the page to pair on. A paired computer is not touched. */
    internal fun refuseLink(rawUri: String): AntigravityRpcError {
        val error = AntigravityRpcError.InvalidEndpoint(rawUri)
        _state.update { if (it.hasPairedBackend) it else it.copy(errorText = ConnectionErrorWords.note(error), isConnecting = false) }
        return error
    }

    @Throws(Throwable::class)
    public suspend fun restoreSavedSession(): BackendHandshakeResult? =
        restoreSavedSessionInternal(strictTargetMatchOverride = null, isBackgroundRecovery = false)

    /** [onStoredHostsRead]: the stored computers are in [state], before the first request goes out. */
    internal suspend fun restoreSavedSessionInternal(
        strictTargetMatchOverride: Boolean? = null,
        isBackgroundRecovery: Boolean = false,
        onStoredHostsRead: () -> Unit = {},
    ): BackendHandshakeResult? {
        val saved = secretStore.loadCredentials() ?: return null
        if (!isBackgroundRecovery || !_state.value.hasPairedBackend || _state.value.knownHosts.isEmpty()) {
            // Always hydrate cached knownHosts as offline until the live handshake confirms reachability,
            // preventing stale disk cache from falsely showing a sleeping/powered-off host as online.
            val cachedHosts = projectionStorage.loadKnownHosts().map { it.copy(isOnline = false) }
            if (cachedHosts.isNotEmpty()) {
                val cachedActive = cachedHosts.firstOrNull {
                    it.instanceId == saved.resolvedInstanceUuid || it.hostname == saved.hostname
                } ?: cachedHosts.first()
                _state.update {
                    it.copy(
                        knownHosts = cachedHosts,
                        activeHost = it.activeHost ?: cachedActive,
                        hasPairedBackend = true,
                    )
                }
            }
        }
        onStoredHostsRead()
        return when (saved.channel) {
            RemoteConnectionChannel.DIRECT_HOST -> connectDirectLanInternal(
                endpointUrlString = saved.endpointUrlString,
                csrfToken = saved.csrfToken.orEmpty(),
                certSha256 = saved.certFingerprintSha256,
                hostName = saved.hostname,
                isRestoringSavedSession = true,
                isBackgroundRecovery = isBackgroundRecovery,
            )
            RemoteConnectionChannel.CLOUD_RELAY -> {
                val legacyCookie = saved.sessionCookie
                    ?.let(SapisidHashGenerator::sanitizeGoogleRelayCookieHeader)
                    .orEmpty()
                val originPrefix = RemoteHostInstance.parseRemoteControlTarget(saved.endpointUrlString)?.relayOrigin
                    ?: SapisidHashGenerator.DEFAULT_ORIGIN
                val liveCookie = liveCookieProvider?.readCookieHeader(originPrefix)?.trim().orEmpty()
                val sanitizedSaved = saved.sanitizedForCloudRelayStorage(stripSessionCookie = true)
                if (liveCookie.isEmpty() && legacyCookie.isNotEmpty() && liveCookieProvider != null) {
                    // One-time upgrade migration into native browser Cookie Jar before scrubbing secretStore.
                    val seedHeaders = legacyCookie.split(';')
                        .map { it.trim() }
                        .filter { '=' in it }
                        .map { "$it; Domain=.google.com; Path=/; Secure" }
                    if (seedHeaders.isNotEmpty()) {
                        liveCookieProvider.applySetCookieHeaders(
                            originUrl = originPrefix,
                            setCookieHeaders = seedHeaders,
                        )
                    }
                }
                if (sanitizedSaved != saved && (liveCookie.isNotEmpty() || liveCookieProvider != null)) {
                    secretStore.saveCredentials(sanitizedSaved)
                }
                val effectiveCookie = if (liveCookie.isNotEmpty()) liveCookie else legacyCookie
                connectCloudRelayInternal(
                    relayUrlString = sanitizedSaved.endpointUrlString,
                    sessionCookie = effectiveCookie,
                    authUser = sanitizedSaved.authUser,
                    resolvedInstanceUuid = sanitizedSaved.resolvedInstanceUuid,
                    relayApiKey = sanitizedSaved.relayApiKey,
                    hostName = sanitizedSaved.hostname,
                    isRestoringSavedSession = true,
                    strictTargetMatch = strictTargetMatchOverride ?: false,
                    skipLiveCookieRead = true,
                    isBackgroundRecovery = isBackgroundRecovery,
                )
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun probeHostReachability(
        allowCrossHostFallback: Boolean = true,
        verifyEndToEnd: Boolean = false,
    ): HostReachabilityProbeResult = probeHostReachabilityInternal(
        allowCrossHostFallback = allowCrossHostFallback,
        verifyEndToEnd = verifyEndToEnd,
        deferOfflineTransition = false,
    )

    internal suspend fun probeHostReachabilityInternal(
        allowCrossHostFallback: Boolean = true,
        verifyEndToEnd: Boolean = false,
        deferOfflineTransition: Boolean = false,
        targetHostId: String? = null,
        deadlineBudget: OperationDeadlineBudget? = null,
        prioritizeSelectedTargetOnly: Boolean = false,
    ): HostReachabilityProbeResult {
        val existingClient = activeClient()
        if (existingClient == null) {
            val snapshot = _state.value
            if (snapshot.requiresCloudSignIn &&
                (snapshot.activeHost == null || snapshot.activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY)
            ) {
                throw AntigravityRpcError.Unauthorized("Google Sign-In required")
            }
            // Self-heal when an earlier cold-start handshake timed out or was cancelled before a KMP
            // client could be retained: restore quietly from persisted credentials without flipping
            // foreground `isConnecting` / `Connecting` state so Settings & Plugins never flash offline->connecting.
            val restored = restoreSavedSessionInternal(
                strictTargetMatchOverride = !allowCrossHostFallback,
                isBackgroundRecovery = true,
            ) ?: throw AntigravityRpcError.HttpError(503, "No active backend client")
            val matchedActive = restored.availableRelayInstances.firstOrNull {
                it.uuid == restored.resolvedInstanceUuid
            }
            return HostReachabilityProbeResult(
                latencyMs = restored.latencyMs,
                availableRelayInstances = restored.availableRelayInstances,
                activeRelayInstance = matchedActive,
                relayTopologyChanged = true,
                relayMetadataChanged = true,
                isSelectedHostOnline = restored.isSelectedHostOnline,
                isCloudReachable = restored.isCloudReachable,
                controlPlaneRttMs = restored.controlPlaneRttMs,
                targetLatencyMs = restored.targetLatencyMs,
                targetVerified = restored.targetVerified,
                targetVerificationSource = restored.targetVerificationSource,
                targetEvidenceAgeMs = restored.targetEvidenceAgeMs,
            )
        }
        val client = existingClient
        val probeStartedAtMs = currentTimeMillis()
        val stateAtStart = _state.value
        val selectedLocalTargetId = (stateAtStart.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
            ?.takeIf { it.isNotBlank() }
        val explicitTargetId = targetHostId?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (!allowCrossHostFallback) selectedLocalTargetId else null
        val probeStartedHostId = explicitTargetId ?: selectedLocalTargetId ?: stateAtStart.activeHost?.instanceId
        lastProbeTargetHostId = probeStartedHostId
        val probeHostKey = probeStartedHostId?.takeIf { it.isNotBlank() } ?: "default"
        val probeGen = heartbeatArbiter.currentGeneration
        val probeStartedSeq = heartbeatArbiter.currentEvidenceSeq(probeHostKey)
        val probeStrength = if (verifyEndToEnd) ProbeStrength.STRONG_E2E else ProbeStrength.WEAK_LIST
        val probedHostMatchesActive = probeStartedHostId == null ||
            stateAtStart.activeHost?.instanceId == probeStartedHostId
        val targetWasOnlineAtStart = if (probedHostMatchesActive) {
            stateAtStart.isConnected && stateAtStart.activeHost?.isOnline == true
        } else {
            stateAtStart.knownHosts.firstOrNull { it.instanceId == probeStartedHostId }?.isOnline == true
        }
        val shouldPreserveLiveCache = deferOfflineTransition &&
            stateAtStart.isConnected &&
            stateAtStart.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            stateAtStart.isDeviceNetworkReachable &&
            targetWasOnlineAtStart
        val probeOutcome = try {
            heartbeatArbiter.coalesceProbeDetailed(
                hostId = probeHostKey,
                strength = probeStrength,
                generation = probeGen,
                allowCrossHostFallback = allowCrossHostFallback,
                preserveLiveCacheOnOffline = shouldPreserveLiveCache,
                channel = stateAtStart.activeHost?.channel?.name.orEmpty(),
                onLeaderFailure = leader@{ e ->
                    if (e is AntigravityRpcError.HttpError && e.isDiscoveryFailure) {
                        heartbeatArbiter.recordDiscoveryFailure(probeGen, probeStartedAtMs)
                        return@leader
                    }
                    if (e is AntigravityRpcError.HttpError && e.saysNothingAboutHost) return@leader
                    val isAuthError = e is AntigravityRpcError.Unauthorized
                    val isStrongAnomaly = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
                    val isRateLimit429 = e is AntigravityRpcError.HttpError && e.statusCode == 429
                    heartbeatArbiter.recordTargetFailure(
                        hostId = probeHostKey,
                        generation = probeGen,
                        startedAtSeq = probeStartedSeq,
                        isStrongAnomaly = isStrongAnomaly,
                        isConfirmedUnregistered = isStrongAnomaly && !deferOfflineTransition,
                        isAuthError = isAuthError,
                        isRateLimit429 = isRateLimit429,
                        requestId = "probe-$probeGen-$probeStartedAtMs",
                        failureStartedAtMs = probeStartedAtMs,
                        isConfirmedTunnelFailure = isStrongAnomaly && !deferOfflineTransition,
                    )
                },
            ) {
                client.probeHostReachability(
                    allowCrossHostFallback = allowCrossHostFallback,
                    verifyEndToEnd = verifyEndToEnd,
                    preserveLiveCacheOnOffline = shouldPreserveLiveCache,
                    preferredTargetUuid = explicitTargetId ?: selectedLocalTargetId,
                    deadlineBudget = deadlineBudget,
                    prioritizeSelectedTargetOnly = prioritizeSelectedTargetOnly,
                    // Asking about another host must not send the next message or approval there.
                    keepsCurrentTarget = probeStartedHostId != (selectedLocalTargetId ?: stateAtStart.activeHost?.instanceId),
                    requireVerifiedRecovery = !targetWasOnlineAtStart,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is AntigravityRpcError.HttpError && e.isDiscoveryFailure) {
                recordDiagnosticEvent("relay-discovery-failed", e.body)
                throw e
            }
            recordDiagnosticEvent("probe-error", e.message ?: e::class.simpleName ?: "probe failed")
            val isAuthError = e is AntigravityRpcError.Unauthorized
            val isStrongAnomaly = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
            if (!isAuthError && (
                    !heartbeatArbiter.isEvidenceFailureCurrent(probeHostKey, probeGen, probeStartedSeq, probeStartedAtMs) ||
                        isOfflineTransitionStale(probeStartedHostId, probeStartedAtMs)
                    )
            ) {
                recordDiagnosticEvent(
                    "stale-offline-rejected",
                    "Ignored stale probe-error from superseded generation/sequence",
                )
                throw e
            }
            if (isBackendOfflineError(e)) {
                val isAllUnreachable = e is AntigravityRpcError.HttpError &&
                    e.statusCode == 503 &&
                    e.body.contains("no reachable", ignoreCase = true)
                val isChannelWideOffline = isAuthError ||
                    !stateAtStart.isDeviceNetworkReachable ||
                    isAllUnreachable
                val isCloudRelayCurrentlyOnline = stateAtStart.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    (stateAtStart.isConnected || stateAtStart.isCloudOnline || stateAtStart.availableRelayInstances.any { it.status.isReachable })
                when {
                    isChannelWideOffline -> {
                        markAllChannelHostsOffline(
                            error = e,
                            preserveCloudOnline = stateAtStart.isCloudOnline && !isAuthError && !isAllUnreachable,
                            failureStartedAtMs = probeStartedAtMs,
                            expectedGeneration = probeGen,
                            startedAtSeq = probeStartedSeq,
                        )
                    }
                    isStrongAnomaly || !isCloudRelayCurrentlyOnline -> {
                        // Single-target tunnel unavailable MUST mark ONLY that target offline;
                        // NEVER wipe healthy peer hosts or Direct Cloud reachability.
                        markInstanceOffline(
                            instanceUuid = probeStartedHostId ?: probeHostKey,
                            errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                            failureStartedAtMs = probeStartedAtMs,
                            expectedGeneration = probeGen,
                            startedAtSeq = probeStartedSeq,
                        )
                    }
                }
            }
            throw e
        }
        val result = probeOutcome.value

        // Soft-offline protection: during automatic foreground heartbeats on an already-online
        // Cloud Relay host, defer committing an unexpected `!isSelectedHostOnline` flip so the
        // coordinator can run one confirmation probe after a brief settle window without flashing
        // a spurious red `Offline` pill on transient 2-3s Mac tunnel reconnects.
        val targetWasOnlineBefore = if (probedHostMatchesActive) {
            stateAtStart.isConnected && stateAtStart.activeHost?.isOnline == true
        } else {
            stateAtStart.knownHosts.firstOrNull { it.instanceId == probeStartedHostId }?.isOnline == true
        }
        val shouldDeferOfflineCommit = deferOfflineTransition &&
            !result.isSelectedHostOnline &&
            targetWasOnlineBefore &&
            stateAtStart.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            stateAtStart.isDeviceNetworkReachable
        if (shouldDeferOfflineCommit) {
            heartbeatArbiter.recordTargetFailure(
                hostId = probeHostKey,
                generation = probeGen,
                startedAtSeq = probeStartedSeq,
                isStrongAnomaly = true,
                isConfirmedUnregistered = false,
            )
            recordDiagnosticEvent("soft-offline-pending", "Relay reported host offline; rechecking before UI flip")
            (result.activeRelayInstance?.uuid ?: probeStartedHostId)?.takeIf { it.isNotBlank() }
                ?.let(hostSyncHealthTracker::recordHostListOfflineHint)
            return result
        }

        val wasOnline = targetWasOnlineBefore
        val probeResolvedAtMs = currentTimeMillis()
        val probeTargetId = result.activeRelayInstance?.uuid ?: probeStartedHostId
        val isVerifiedRecovery = result.targetVerified && result.targetVerificationSource != "fresh_evidence"
        val isUnverifiedRecoveryAttempt = result.isSelectedHostOnline &&
            !wasOnline &&
            stateAtStart.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            !isVerifiedRecovery
        val effectiveResult = if (isUnverifiedRecoveryAttempt) {
            val targetId = probeTargetId
            val downgradedInstances = if (targetId != null) {
                result.availableRelayInstances.map { inst ->
                    if (inst.uuid == targetId) inst.copy(status = RelayInstanceStatus.DISCONNECTED) else inst
                }
            } else {
                result.availableRelayInstances
            }
            val downgradedActive = result.activeRelayInstance?.let { inst ->
                if (targetId == null || inst.uuid == targetId) inst.copy(status = RelayInstanceStatus.DISCONNECTED) else inst
            }
            result.copy(
                availableRelayInstances = downgradedInstances,
                activeRelayInstance = downgradedActive,
                isSelectedHostOnline = false,
            )
        } else {
            result
        }
        effectiveResult.controlPlaneRttMs?.takeIf { it > 0 }?.let { ctrlRtt ->
            client.networkQualityTracker.recordControlRttSample(
                rttMs = ctrlRtt.toLong(),
                targetId = probeTargetId,
            )
            launchResumeTimeline.recordRelayListed(
                source = "wire",
                registrationStatus = if (effectiveResult.isSelectedHostOnline) "connected" else "disconnected",
                controlRttMs = ctrlRtt.toLong(),
                targetHostId = probeTargetId,
                connectGeneration = connectGeneration,
            )
        }
        if (effectiveResult.isSelectedHostOnline) {
            if (probedHostMatchesActive) {
                reconnectAttempt = 0
            }
            if (stateAtStart.activeHost?.channel == RemoteConnectionChannel.DIRECT_HOST) {
                heartbeatArbiter.recordTargetBusinessEvidence(
                    hostId = probeHostKey,
                    kind = ConnectionEvidenceKind.TARGET_BUSINESS_RPC,
                    isCacheHit = false,
                    isHeadersOnly = false,
                    nowMs = probeResolvedAtMs,
                )
            }
            if (verifyEndToEnd) {
                // Only strong end-to-end verification stamps confirmed-online E2E timestamps;
                // weak Relay ListInstances never poisons peer E2E timestamps.
                recordConfirmedHostOnline(effectiveResult.activeRelayInstance?.uuid ?: probeStartedHostId, probeResolvedAtMs)
            }
            if (effectiveResult.targetVerified && probeTargetId != null) {
                val targetRtt = effectiveResult.targetLatencyMs?.takeIf { it > 0 }?.toLong()
                val latSource = when {
                    targetRtt != null -> "target_rpc_rtt"
                    effectiveResult.targetVerificationSource == "fresh_evidence" -> "fresh_evidence"
                    else -> "control_rtt"
                }
                launchResumeTimeline.recordTargetVerified(
                    source = effectiveResult.targetVerificationSource ?: "probe",
                    targetHostId = probeTargetId,
                    targetRpcLatencyMs = targetRtt,
                    evidenceAgeMs = effectiveResult.targetEvidenceAgeMs,
                    connectedLatencySource = latSource,
                    connectGeneration = connectGeneration,
                )
                launchResumeTimeline.recordOnlinePublished(
                    connectedLatencySource = latSource,
                    targetHostId = probeTargetId,
                    connectGeneration = connectGeneration,
                )
            }
            if (!wasOnline) {
                recordDiagnosticEvent("probe-recovered", "Host reachable (${effectiveResult.latencyMs}ms)")
            }
        } else if (!isUnverifiedRecoveryAttempt) {
            val targetHostIdResolved = effectiveResult.activeRelayInstance?.uuid ?: probeStartedHostId
            val effectiveTargetKey = targetHostIdResolved?.takeIf { it.isNotBlank() } ?: probeHostKey
            if (isOfflineTransitionStale(targetHostIdResolved, probeStartedAtMs) ||
                !heartbeatArbiter.isEvidenceFailureCurrent(effectiveTargetKey, probeGen, probeStartedSeq, probeStartedAtMs)
            ) {
                recordDiagnosticEvent(
                    "stale-offline-rejected",
                    "Ignored stale probe-offline started before newer confirmed online state",
                )
                return effectiveResult
            }
            if (!probeOutcome.joinedExisting) {
                heartbeatArbiter.recordTargetFailure(
                    hostId = effectiveTargetKey,
                    generation = probeGen,
                    startedAtSeq = probeStartedSeq,
                    isStrongAnomaly = true,
                    isConfirmedUnregistered = !deferOfflineTransition,
                    nowMs = probeResolvedAtMs,
                    requestId = "probe-offline-$probeGen-$probeStartedAtMs",
                    failureStartedAtMs = probeStartedAtMs,
                    isConfirmedTunnelFailure = !deferOfflineTransition,
                )
            }
            if (wasOnline) {
                recordDiagnosticEvent("probe-offline", "Host offline (e2e=$verifyEndToEnd)")
            }
            targetHostIdResolved?.takeIf { it.isNotBlank() }?.let(hostSyncHealthTracker::recordHostListOfflineHint)
        }
        var hostsToPersist: List<RemoteHostInstance>? = null
        var rotatedHostToPersist: Pair<RelayInstanceInfo, String>? = null
        var rotatedScopeToPersist: AgentsHostFilterScope.LocalHost? = null
        _state.update { prev ->
            val listedInstances = withoutRemovedHosts(effectiveResult.availableRelayInstances)
            val hasFreshRelaySnapshot = listedInstances.isNotEmpty()
            val nextRelayInstances = if (hasFreshRelaySnapshot) {
                listedInstances
            } else {
                prev.availableRelayInstances
            }
            val originPrefix = RemoteHostInstance.parseRemoteControlTarget(
                prev.activeHost?.endpointUrl.orEmpty()
            )?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN

            val activeHostSwitched = (probeStartedHostId != null &&
                prev.activeHost?.instanceId != probeStartedHostId) ||
                probeGen != heartbeatArbiter.currentGeneration ||
                prev.selectionGeneration != stateAtStart.selectionGeneration
            val allowActiveReplacement = !activeHostSwitched &&
                (allowCrossHostFallback && prev.selectedHostScope !is AgentsHostFilterScope.LocalHost)

            val prevHost = prev.activeHost
            val localScope = prev.selectedHostScope as? AgentsHostFilterScope.LocalHost
            val incomingActive = effectiveResult.activeRelayInstance
            val isSameHostRotation = !activeHostSwitched &&
                prevHost != null &&
                incomingActive != null &&
                incomingActive.status.isReachable &&
                incomingActive.uuid != prevHost.instanceId &&
                nextRelayInstances.none { it.uuid == prevHost.instanceId && it.status.isReachable } &&
                (
                    (prevHost.hostname.isNotBlank() && incomingActive.matchesRotatedFamily(prevHost.hostname)) ||
                    (localScope != null && localScope.name.isNotBlank() && incomingActive.matchesRotatedFamily(localScope.name))
                )

            val candidateInst = incomingActive?.takeIf { inst ->
                !activeHostSwitched && (
                    allowActiveReplacement ||
                        isSameHostRotation ||
                        prevHost == null ||
                        inst.uuid == prevHost.instanceId
                    )
            }
            if (isSameHostRotation && candidateInst != null) {
                rotatedHostToPersist = candidateInst to originPrefix
                if (localScope != null) {
                    rotatedScopeToPersist = AgentsHostFilterScope.LocalHost(candidateInst.uuid, candidateInst.name)
                }
            }
            val nextActiveHost = candidateInst?.let { inst ->
                val base = prevHost
                if (base != null) {
                    base.copy(
                        instanceId = inst.uuid,
                        hostname = inst.name.ifBlank { base.hostname },
                        version = inst.version.ifBlank { base.version },
                        endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                        isOnline = effectiveResult.isSelectedHostOnline,
                        latencyMs = if (effectiveResult.isSelectedHostOnline) effectiveResult.latencyMs else base.latencyMs,
                    )
                } else {
                    RemoteHostInstance(
                        instanceId = inst.uuid,
                        hostname = inst.name,
                        version = inst.version,
                        channel = RemoteConnectionChannel.CLOUD_RELAY,
                        endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                        isOnline = effectiveResult.isSelectedHostOnline,
                        latencyMs = if (effectiveResult.isSelectedHostOnline) effectiveResult.latencyMs else 0,
                    )
                }
            } ?: prevHost?.let { active ->
                if (activeHostSwitched) {
                    if (hasFreshRelaySnapshot && active.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                        val matched = nextRelayInstances.firstOrNull { it.uuid == active.instanceId }
                        active.copy(
                            hostname = matched?.name?.takeIf { it.isNotBlank() } ?: active.hostname,
                            version = matched?.version?.takeIf { it.isNotBlank() } ?: active.version,
                            isOnline = matched?.status?.isReachable == true,
                        )
                    } else {
                        active
                    }
                } else {
                    val activeStillPresent = !hasFreshRelaySnapshot ||
                        active.channel != RemoteConnectionChannel.CLOUD_RELAY ||
                        nextRelayInstances.any { it.uuid == active.instanceId && it.status.isReachable }
                    val activeOnline = effectiveResult.isSelectedHostOnline && activeStillPresent
                    active.copy(
                        isOnline = activeOnline,
                        latencyMs = if (activeOnline) effectiveResult.latencyMs else active.latencyMs,
                    )
                }
            }

            val nextKnownHosts = if (hasFreshRelaySnapshot) {
                val existingLatencyById = prev.knownHosts.associate { it.instanceId to it.latencyMs }
                val incomingRelayHosts = nextRelayInstances.map { inst ->
                    RemoteHostInstance(
                        instanceId = inst.uuid,
                        hostname = inst.name,
                        version = inst.version,
                        channel = RemoteConnectionChannel.CLOUD_RELAY,
                        endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                        isOnline = inst.status.isReachable,
                        latencyMs = if (inst.status.isReachable) effectiveResult.latencyMs else (existingLatencyById[inst.uuid] ?: 0),
                    )
                }
                val merged = mergeHostList(
                    existing = prev.knownHosts,
                    incoming = incomingRelayHosts,
                    markAbsentCloudRelayOffline = true,
                )
                if (merged != prev.knownHosts) {
                    hostsToPersist = merged
                }
                merged
            } else if (nextActiveHost != null) {
                prev.knownHosts.map { host ->
                    if (host.instanceId == nextActiveHost.instanceId) nextActiveHost else host
                }
            } else {
                prev.knownHosts
            }

            val isOnlineNow = if (activeHostSwitched) {
                nextActiveHost?.isOnline == true
            } else {
                effectiveResult.isSelectedHostOnline && (nextActiveHost?.isOnline != false)
            }
            val cloudOnlineNow = if (!prev.isDeviceNetworkReachable) {
                false
            } else if (nextActiveHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                effectiveResult.isCloudReachable || prev.isCloudOnline
            } else {
                isOnlineNow
            }
            val displayHostName = nextActiveHost?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            val nextScope = rotatedScopeToPersist ?: prev.selectedHostScope
            val nextPhase = if (isOnlineNow) {
                ConnectionLifecyclePhase.OnlineIdle
            } else if (!prev.isDeviceNetworkReachable) {
                ConnectionLifecyclePhase.NoNetwork
            } else {
                val delay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                    reconnectAttempt,
                    powerStateProvider.isLowPowerModeEnabled,
                )
                ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, delay)
            }
            prev.copy(
                isConnected = isOnlineNow,
                isCloudOnline = cloudOnlineNow,
                requiresCloudSignIn = if (cloudOnlineNow || isOnlineNow) false else prev.requiresCloudSignIn,
                lastPingLatencyMs = if (isOnlineNow || cloudOnlineNow) {
                    if (activeHostSwitched) prev.lastPingLatencyMs else effectiveResult.latencyMs
                } else {
                    null
                },
                activeHost = nextActiveHost,
                knownHosts = nextKnownHosts,
                availableRelayInstances = nextRelayInstances,
                selectedHostScope = nextScope,
                errorText = if (isOnlineNow || cloudOnlineNow) null else prev.errorText,
                statusText = when {
                    isOnlineNow -> if (activeHostSwitched) "Connected · $displayHostName" else "Connected · $displayHostName · ${effectiveResult.latencyMs}ms"
                    cloudOnlineNow -> "Cloud Online · Local hosts offline"
                    else -> "Offline · $displayHostName"
                },
                lifecyclePhase = nextPhase,
                nextReconnectAtEpochMs = if (isOnlineNow || !prev.isDeviceNetworkReachable) null else prev.nextReconnectAtEpochMs,
            )
        }
        // Ends "reconnecting", so it comes after the state above: that one may still call the host offline.
        if (effectiveResult.isSelectedHostOnline && effectiveResult.targetVerified && effectiveResult.targetVerificationSource != "fresh_evidence") {
            probeTargetId?.let { hostSyncHealthTracker.recordHeartbeatProbeSuccess(it, nowMs = probeResolvedAtMs) }
        }
        rotatedScopeToPersist?.let { persistSelectedHostScopePreference(it) }
        rotatedHostToPersist?.let { (inst, originPrefix) ->
            try {
                client.setTargetRelayInstance(inst.uuid, inst.name)
                val saved = secretStore.loadCredentials()
                if (saved != null && saved.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                    val nextUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}"
                    secretStore.saveCredentials(
                        saved.copy(
                            endpointUrlString = nextUrl,
                            hostname = inst.name.ifBlank { saved.hostname },
                            resolvedInstanceUuid = inst.uuid,
                        ).sanitizedForCloudRelayStorage(stripSessionCookie = true),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort rotated host persistence.
            }
        }
        hostsToPersist?.let { updated ->
            try {
                projectionStorage.saveKnownHosts(updated)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort knownHosts cache persistence.
            }
        }
        return effectiveResult
    }

    /**
     * Propagates an authoritative Cloud Relay `ListInstances` snapshot (from federated workspace sync
     * or deferred handshake hydration) back into [ConnectionState] so `availableRelayInstances`,
     * `knownHosts[*].isOnline`, `activeHost.isOnline`, and `isConnected` never go stale.
     */
    @Throws(Throwable::class)
    public suspend fun syncRelayInstances(
        instances: List<RelayInstanceInfo>,
        latencyMs: Int? = null,
        succeededInstanceUuids: Collection<String> = emptyList(),
        allowCrossHostPromotion: Boolean = false,
        cloudSucceeded: Boolean? = null,
    ) {
        if (instances.isEmpty() && cloudSucceeded != true) return
        val succeededSet = succeededInstanceUuids.filter { it.isNotBlank() }.toSet()
        val syncConfirmedAtMs = currentTimeMillis()
        for (inst in instances) {
            if (inst.status.isReachable) {
                recordConfirmedHostOnline(inst.uuid, syncConfirmedAtMs)
                currentClient?.networkQualityTracker?.setTargetTemporarilyUnreachable(inst.uuid, false)
            }
        }
        for (uuid in succeededSet) {
            recordConfirmedHostOnline(uuid, syncConfirmedAtMs)
            currentClient?.networkQualityTracker?.setTargetTemporarilyUnreachable(uuid, false)
        }
        var hostsToPersist: List<RemoteHostInstance>? = null
        var promotedRelayInstance: RelayInstanceInfo? = null

        _state.update { prev ->
            if (!prev.isDeviceNetworkReachable) {
                return@update prev
            }
            val originPrefix = RemoteHostInstance.parseRemoteControlTarget(
                prev.activeHost?.endpointUrl.orEmpty()
            )?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN
            val effectiveLatency = latencyMs?.takeIf { it > 0 } ?: prev.lastPingLatencyMs ?: prev.activeHost?.latencyMs ?: 0

            val listedInstances = withoutRemovedHosts(instances)
            val hasInstanceList = listedInstances.isNotEmpty()
            val nextKnownHosts = if (hasInstanceList) {
                val incomingRelayHosts = listedInstances.map { inst ->
                    RemoteHostInstance(
                        instanceId = inst.uuid,
                        hostname = inst.name,
                        version = inst.version,
                        channel = RemoteConnectionChannel.CLOUD_RELAY,
                        endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                        isOnline = inst.status.isReachable,
                        latencyMs = effectiveLatency,
                    )
                }
                val merged = mergeHostList(
                    existing = prev.knownHosts,
                    incoming = incomingRelayHosts,
                    markAbsentCloudRelayOffline = true,
                )
                if (merged != prev.knownHosts) {
                    hostsToPersist = merged
                }
                merged
            } else {
                prev.knownHosts
            }

            val currentActive = prev.activeHost
            val matchedActive = if (hasInstanceList) {
                currentActive?.let { active ->
                    listedInstances.firstOrNull { it.uuid == active.instanceId }
                }
            } else {
                null
            }
            val nextActive: RemoteHostInstance? = when {
                !hasInstanceList -> currentActive
                currentActive == null -> {
                    val chosen = listedInstances.firstOrNull { it.uuid in succeededSet && it.status.isReachable }
                        ?: listedInstances.firstOrNull { it.status.isReachable }
                        ?: listedInstances.firstOrNull()
                    chosen?.let { inst ->
                        RemoteHostInstance(
                            instanceId = inst.uuid,
                            hostname = inst.name,
                            version = inst.version,
                            channel = RemoteConnectionChannel.CLOUD_RELAY,
                            endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                            isOnline = inst.status.isReachable,
                            latencyMs = effectiveLatency,
                        )
                    }
                }
                currentActive.channel != RemoteConnectionChannel.CLOUD_RELAY -> currentActive
                matchedActive != null && matchedActive.status.isReachable -> currentActive.copy(
                    hostname = matchedActive.name.ifBlank { currentActive.hostname },
                    version = matchedActive.version.ifBlank { currentActive.version },
                    isOnline = true,
                    latencyMs = effectiveLatency,
                )
                allowCrossHostPromotion && prev.selectedHostScope !is AgentsHostFilterScope.LocalHost -> {
                    val onlinePeer = listedInstances.firstOrNull { it.uuid in succeededSet && it.status.isReachable }
                        ?: listedInstances.firstOrNull { it.status.isReachable }
                    if (onlinePeer != null) {
                        promotedRelayInstance = onlinePeer
                        currentActive.copy(
                            instanceId = onlinePeer.uuid,
                            hostname = onlinePeer.name.ifBlank { currentActive.hostname },
                            version = onlinePeer.version.ifBlank { currentActive.version },
                            endpointUrl = "${originPrefix.trimEnd('/')}/r/${onlinePeer.uuid}",
                            isOnline = true,
                            latencyMs = effectiveLatency,
                        )
                    } else {
                        currentActive.copy(
                            hostname = matchedActive?.name?.takeIf { it.isNotBlank() } ?: currentActive.hostname,
                            version = matchedActive?.version?.takeIf { it.isNotBlank() } ?: currentActive.version,
                            isOnline = false,
                        )
                    }
                }
                else -> {
                    val sameFamilyOnline = listedInstances.firstOrNull { inst ->
                        inst.uuid != currentActive.instanceId &&
                            inst.status.isReachable &&
                            currentActive.hostname.isNotBlank() &&
                            inst.matchesRotatedFamily(currentActive.hostname)
                    }
                    if (sameFamilyOnline != null) {
                        promotedRelayInstance = sameFamilyOnline
                        currentActive.copy(
                            instanceId = sameFamilyOnline.uuid,
                            hostname = sameFamilyOnline.name.ifBlank { currentActive.hostname },
                            version = sameFamilyOnline.version.ifBlank { currentActive.version },
                            endpointUrl = "${originPrefix.trimEnd('/')}/r/${sameFamilyOnline.uuid}",
                            isOnline = true,
                            latencyMs = effectiveLatency,
                        )
                    } else {
                        currentActive.copy(
                            hostname = matchedActive?.name?.takeIf { it.isNotBlank() } ?: currentActive.hostname,
                            version = matchedActive?.version?.takeIf { it.isNotBlank() } ?: currentActive.version,
                            isOnline = false,
                        )
                    }
                }
            }

            val activeIsOnline = nextActive?.isOnline == true
            if (activeIsOnline) {
                reconnectAttempt = 0
            }
            val nextCloudOnline = when {
                cloudSucceeded == true -> true
                activeIsOnline || listedInstances.any { it.status.isReachable } -> true
                else -> prev.isCloudOnline
            }
            val displayName = nextActive?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            val nextStatusText = when {
                activeIsOnline && effectiveLatency > 0 -> "Connected · $displayName · ${effectiveLatency}ms"
                activeIsOnline -> "Connected · $displayName"
                nextCloudOnline -> "Cloud Online · Local hosts offline"
                else -> "Offline · $displayName"
            }
            val nextPhase = when {
                prev.isNetworkingSuspended -> prev.lifecyclePhase
                !prev.isDeviceNetworkReachable -> ConnectionLifecyclePhase.NoNetwork
                activeIsOnline -> ConnectionLifecyclePhase.OnlineIdle
                else -> {
                    val delay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                        reconnectAttempt,
                        powerStateProvider.isLowPowerModeEnabled,
                    )
                    ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, delay)
                }
            }
            val nextScope = if (promotedRelayInstance != null && prev.selectedHostScope is AgentsHostFilterScope.LocalHost &&
                prev.selectedHostScope.id == currentActive?.instanceId
            ) {
                val promoted = promotedRelayInstance!!
                AgentsHostFilterScope.LocalHost(promoted.uuid, promoted.name)
            } else {
                prev.selectedHostScope
            }
            prev.copy(
                isConnected = activeIsOnline,
                isCloudOnline = nextCloudOnline,
                requiresCloudSignIn = if (nextCloudOnline || activeIsOnline) false else prev.requiresCloudSignIn,
                lastPingLatencyMs = if ((activeIsOnline || nextCloudOnline) && effectiveLatency > 0) effectiveLatency else prev.lastPingLatencyMs,
                activeHost = nextActive,
                knownHosts = nextKnownHosts,
                availableRelayInstances = if (hasInstanceList) listedInstances else prev.availableRelayInstances,
                selectedHostScope = nextScope,
                errorText = if (activeIsOnline || nextCloudOnline) null else prev.errorText,
                statusText = nextStatusText,
                lifecyclePhase = nextPhase,
                nextReconnectAtEpochMs = if (activeIsOnline) null else prev.nextReconnectAtEpochMs,
            )
        }
        promotedRelayInstance?.let { inst ->
            activeClient()?.setTargetRelayInstance(inst.uuid, inst.name)
            if ((_state.value.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id == inst.uuid) {
                persistSelectedHostScopePreference(AgentsHostFilterScope.LocalHost(inst.uuid, inst.name))
            }
        }
        hostsToPersist?.let { updated ->
            try {
                projectionStorage.saveKnownHosts(updated)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort knownHosts cache persistence.
            }
        }
    }

    public fun markBackendConnected(latencyMs: Int? = null) {
        reconnectAttempt = 0
        val confirmedAtMs = currentTimeMillis()
        _state.value.activeHost?.instanceId?.let { hostId ->
            recordConfirmedHostOnline(hostId, confirmedAtMs)
            currentClient?.networkQualityTracker?.setTargetTemporarilyUnreachable(hostId, false)
        }
        _state.update { prev ->
            if (!prev.isDeviceNetworkReachable) return@update prev
            val effectiveLatency = latencyMs?.takeIf { it > 0 } ?: prev.lastPingLatencyMs ?: prev.activeHost?.latencyMs ?: 0
            val nextActive = prev.activeHost?.copy(isOnline = true, latencyMs = effectiveLatency)
            val nextKnownHosts = if (nextActive != null) {
                prev.knownHosts.map { host ->
                    if (host.instanceId == nextActive.instanceId) nextActive else host
                }
            } else {
                prev.knownHosts
            }
            val nextRelayInstances = if (nextActive != null && nextActive.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                prev.availableRelayInstances.map { inst ->
                    if (inst.uuid == nextActive.instanceId && !inst.status.isReachable) {
                        inst.copy(status = RelayInstanceStatus.CONNECTED)
                    } else {
                        inst
                    }
                }
            } else {
                prev.availableRelayInstances
            }
            val displayName = nextActive?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            prev.copy(
                isConnected = true,
                isCloudOnline = true,
                requiresCloudSignIn = false,
                lastPingLatencyMs = if (effectiveLatency > 0) effectiveLatency else prev.lastPingLatencyMs,
                activeHost = nextActive,
                knownHosts = nextKnownHosts,
                availableRelayInstances = nextRelayInstances,
                errorText = null,
                statusText = if (effectiveLatency > 0) "Connected · $displayName · ${effectiveLatency}ms" else "Connected · $displayName",
                lifecyclePhase = if (prev.isNetworkingSuspended) prev.lifecyclePhase else ConnectionLifecyclePhase.OnlineIdle,
                nextReconnectAtEpochMs = null,
            )
        }
    }

    public fun markInstanceOnline(instanceUuid: String? = null) {
        reconnectAttempt = 0
        val confirmedAtMs = currentTimeMillis()
        val resolvedTarget = instanceUuid?.takeIf { it.isNotBlank() } ?: _state.value.activeHost?.instanceId
        resolvedTarget?.let { hostId ->
            recordConfirmedHostOnline(hostId, confirmedAtMs)
            currentClient?.networkQualityTracker?.setTargetTemporarilyUnreachable(hostId, false)
        }
        _state.update { prev ->
            if (!prev.isDeviceNetworkReachable) return@update prev
            val targetId = instanceUuid?.takeIf { it.isNotBlank() } ?: prev.activeHost?.instanceId
            val nextRelayInstances = prev.availableRelayInstances.map { inst ->
                if (targetId != null && inst.uuid == targetId && !inst.status.isReachable) {
                    inst.copy(status = RelayInstanceStatus.CONNECTED)
                } else {
                    inst
                }
            }
            val nextKnownHosts = prev.knownHosts.map { host ->
                if (targetId == null || host.instanceId == targetId) host.copy(isOnline = true) else host
            }
            val activeMatches = targetId == null || prev.activeHost?.instanceId == targetId
            val nextActive = if (activeMatches) prev.activeHost?.copy(isOnline = true) else prev.activeHost
            val displayName = nextActive?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            val effectiveLatency = prev.lastPingLatencyMs ?: nextActive?.latencyMs ?: 0
            if (activeMatches) {
                prev.copy(
                    isConnected = true,
                    isCloudOnline = true,
                    requiresCloudSignIn = false,
                    activeHost = nextActive,
                    knownHosts = nextKnownHosts,
                    availableRelayInstances = nextRelayInstances,
                    errorText = null,
                    statusText = if (effectiveLatency > 0) "Connected · $displayName · ${effectiveLatency}ms" else "Connected · $displayName",
                    lifecyclePhase = if (prev.isNetworkingSuspended) prev.lifecyclePhase else ConnectionLifecyclePhase.OnlineIdle,
                    nextReconnectAtEpochMs = null,
                )
            } else {
                prev.copy(
                    knownHosts = nextKnownHosts,
                    availableRelayInstances = nextRelayInstances,
                )
            }
        }
    }

    /**
     * Marks Direct OnePlatform Cloud as reachable after a verified Cloud RPC (such as loading
     * steps for a Cloud conversation), without altering local desktop host reachability.
     */
    public fun markCloudOnline() {
        val snapshot = _state.value
        if (!snapshot.isDeviceNetworkReachable) return
        if (snapshot.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY) return
        val confirmedAtMs = currentTimeMillis()
        hostSyncHealthTracker.recordTransportState("cloud", HostTransportState.ONLINE)
        hostSyncHealthTracker.recordHeartbeatProbeSuccess("cloud", nowMs = confirmedAtMs)
        _state.update { prev ->
            if (!prev.isDeviceNetworkReachable || prev.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY) {
                return@update prev
            }
            val keepLocalOfflineCopy = !prev.isConnected && prev.selectedHostScope is AgentsHostFilterScope.LocalHost
            prev.copy(
                isCloudOnline = true,
                requiresCloudSignIn = false,
                errorText = if (!prev.isConnected && !keepLocalOfflineCopy) null else prev.errorText,
                statusText = if (!prev.isConnected && !keepLocalOfflineCopy) {
                    "Cloud Online · Local hosts offline"
                } else {
                    prev.statusText
                },
            )
        }
    }

    private val lastConfirmedOnlineAtMsByHostIdFlow = MutableStateFlow<Map<String, Long>>(emptyMap())

    public fun recordConfirmedHostOnline(
        hostId: String?,
        timestampMs: Long = currentTimeMillis(),
    ) {
        val key = hostId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        lastConfirmedOnlineAtMsByHostIdFlow.update { prev ->
            val existing = prev[key] ?: 0L
            if (timestampMs > existing) prev + (key to timestampMs) else prev
        }
    }

    public fun lastConfirmedOnlineAtMs(hostId: String?): Long {
        val key = hostId?.trim()?.takeIf { it.isNotEmpty() } ?: return 0L
        return lastConfirmedOnlineAtMsByHostIdFlow.value[key] ?: 0L
    }

    private fun isOfflineTransitionStale(
        hostId: String?,
        failureStartedAtMs: Long?,
    ): Boolean {
        if (failureStartedAtMs == null || failureStartedAtMs <= 0L) return false
        val confirmedAt = lastConfirmedOnlineAtMs(hostId)
        if (confirmedAt > failureStartedAtMs) return true
        val arbiterLastSuccess = hostId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            heartbeatArbiter.hostSnapshot(it).lastRealTargetSuccessMs
        } ?: 0L
        return arbiterLastSuccess > failureStartedAtMs
    }

    public fun markAllChannelHostsOffline(
        error: Throwable? = null,
        errorMessage: String? = null,
        preserveCloudOnline: Boolean = false,
        failureStartedAtMs: Long? = null,
        expectedGeneration: Long? = null,
        startedAtSeq: Long? = null,
    ) {
        val isAuthError = error is AntigravityRpcError.Unauthorized
        val currentSnapshot = _state.value
        val activeHostId = currentSnapshot.activeHost?.instanceId
        if (!isAuthError) {
            if (expectedGeneration != null && expectedGeneration != heartbeatArbiter.currentGeneration) {
                recordDiagnosticEvent(
                    code = "stale-offline-rejected",
                    detail = "Ignored stale hosts-offline from superseded generation $expectedGeneration",
                )
                return
            }
            if (activeHostId != null && startedAtSeq != null &&
                startedAtSeq < heartbeatArbiter.currentEvidenceSeq(activeHostId)
            ) {
                recordDiagnosticEvent(
                    code = "stale-offline-rejected",
                    detail = "Ignored stale hosts-offline with superseded evidence seq $startedAtSeq",
                )
                return
            }
            if (isOfflineTransitionStale(activeHostId, failureStartedAtMs)) {
                recordDiagnosticEvent(
                    code = "stale-offline-rejected",
                    detail = "Ignored stale hosts-offline started before newer online confirmation",
                )
                return
            }
            // Enforce strict single-host isolation: single-host unregistered/timeout errors must NEVER
            // mark healthy peer Desktop hosts offline! Only genuine channel-wide auth/no-network/
            // no-reachable-instances conditions may mark all channel hosts offline.
            val isChannelWideOffline = error == null ||
                !currentSnapshot.isDeviceNetworkReachable ||
                (error is AntigravityRpcError.HttpError && error.statusCode == 503 && error.body.contains("no reachable", ignoreCase = true))
            val isSingleHostUnregistered = error != null && ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)
            val hasOtherReachablePeers = currentSnapshot.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                currentSnapshot.availableRelayInstances.any { it.uuid != activeHostId && it.status.isReachable }
            if (!isChannelWideOffline && (isSingleHostUnregistered || hasOtherReachablePeers)) {
                markInstanceOffline(
                    instanceUuid = activeHostId,
                    errorMessage = errorMessage ?: error?.let { ProtocolCompatibilityEngine.formatUserFacingRpcError(it) },
                    failureStartedAtMs = failureStartedAtMs,
                    expectedGeneration = expectedGeneration,
                    startedAtSeq = startedAtSeq,
                )
                return
            }
        }
        val resolvedMsg = errorMessage ?: when (error) {
            is AntigravityRpcError.Unauthorized -> error.detail.ifBlank { "Google session unauthorized: please sign in again." }
            is AntigravityRpcError.HttpError -> ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            else -> error?.message
        }
        recordDiagnosticEvent(
            code = if (isAuthError) "auth-expired" else "hosts-offline",
            detail = resolvedMsg ?: "Hosts marked offline",
        )
        if (isAuthError) {
            heartbeatArbiter.setAuthExpired(true)
        } else if (!activeHostId.isNullOrBlank()) {
            heartbeatArbiter.markTargetOffline(activeHostId)
            recordDirectHostDrop(activeHostId)
        }
        _state.update { prev ->
            val channel = prev.activeHost?.channel
            val nextCloudOnline = preserveCloudOnline &&
                prev.isDeviceNetworkReachable &&
                !isAuthError &&
                channel == RemoteConnectionChannel.CLOUD_RELAY &&
                prev.isCloudOnline
            val nextActive = prev.activeHost?.copy(isOnline = false)
            val nextKnownHosts = prev.knownHosts.map { h ->
                if (channel == null || h.channel == channel || !prev.isDeviceNetworkReachable) {
                    h.copy(isOnline = false)
                } else {
                    h
                }
            }
            val nextRelayInstances = prev.availableRelayInstances.map { inst ->
                inst.copy(status = RelayInstanceStatus.DISCONNECTED)
            }
            val displayName = nextActive?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            val statusText = when {
                !prev.isDeviceNetworkReachable -> "No Internet Connection"
                isAuthError && channel == RemoteConnectionChannel.CLOUD_RELAY -> "Google Sign-In Expired"
                isAuthError -> "Auth Expired · $displayName"
                nextCloudOnline -> "Cloud Online · Local hosts offline"
                else -> "Offline · $displayName"
            }
            val phase = when {
                prev.isNetworkingSuspended -> ConnectionLifecyclePhase.Suspended
                !prev.isDeviceNetworkReachable -> ConnectionLifecyclePhase.NoNetwork
                prev.hasPairedBackend -> {
                    val delay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                        reconnectAttempt,
                        powerStateProvider.isLowPowerModeEnabled,
                    )
                    ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, delay)
                }
                else -> ConnectionLifecyclePhase.Disconnected
            }
            prev.copy(
                isConnected = false,
                isCloudOnline = nextCloudOnline,
                requiresCloudSignIn = if (isAuthError && channel == RemoteConnectionChannel.CLOUD_RELAY) true else prev.requiresCloudSignIn,
                lastPingLatencyMs = if (nextCloudOnline) prev.lastPingLatencyMs else null,
                activeHost = nextActive,
                knownHosts = nextKnownHosts,
                availableRelayInstances = nextRelayInstances,
                statusText = statusText,
                errorText = if (nextCloudOnline) null else (resolvedMsg ?: prev.errorText),
                lifecyclePhase = phase,
                nextReconnectAtEpochMs = when (phase) {
                    is ConnectionLifecyclePhase.OfflineBackoff -> {
                        val now = currentTimeMillis()
                        prev.nextReconnectAtEpochMs?.takeIf { it > now }
                            ?: (now + (phase.nextRetrySeconds * 1_000.0).toLong())
                    }
                    else -> null
                },
            )
        }
    }

    /**
     * A relay reports a dropped computer in its host list. A direct connection has no such list, so the failed
     * request itself starts the check. Without a network the phone is what is offline, not the computer.
     */
    private fun recordDirectHostDrop(hostId: String) {
        val state = _state.value
        val isDirect = state.activeHost?.let { it.channel == RemoteConnectionChannel.DIRECT_HOST && it.instanceId == hostId } == true
        if (isDirect && state.isDeviceNetworkReachable) hostSyncHealthTracker.recordHostListOfflineHint(hostId)
    }

    public fun markInstanceOffline(
        instanceUuid: String? = null,
        errorMessage: String? = null,
        failureStartedAtMs: Long? = null,
        expectedGeneration: Long? = null,
        startedAtSeq: Long? = null,
    ) {
        val effectiveTargetId = instanceUuid?.takeIf { it.isNotBlank() } ?: _state.value.activeHost?.instanceId
        if (expectedGeneration != null && expectedGeneration != heartbeatArbiter.currentGeneration) {
            recordDiagnosticEvent(
                code = "stale-offline-rejected",
                detail = "Ignored stale instance-offline for ${effectiveTargetId?.take(8) ?: "active"} from superseded generation $expectedGeneration",
            )
            return
        }
        if (effectiveTargetId != null && startedAtSeq != null &&
            startedAtSeq < heartbeatArbiter.currentEvidenceSeq(effectiveTargetId)
        ) {
            recordDiagnosticEvent(
                code = "stale-offline-rejected",
                detail = "Ignored stale instance-offline for ${effectiveTargetId.take(8)} with superseded seq $startedAtSeq",
            )
            return
        }
        if (isOfflineTransitionStale(effectiveTargetId, failureStartedAtMs)) {
            recordDiagnosticEvent(
                code = "stale-offline-rejected",
                detail = "Ignored stale instance-offline for ${effectiveTargetId?.take(8) ?: "active"} started before newer online confirmation",
            )
            return
        }
        effectiveTargetId?.let { id ->
            currentClient?.networkQualityTracker?.setTargetTemporarilyUnreachable(id, true)
        }
        recordDiagnosticEvent(
            code = "instance-offline",
            detail = errorMessage ?: "Instance marked offline",
        )
        if (!effectiveTargetId.isNullOrBlank()) {
            heartbeatArbiter.markTargetOffline(effectiveTargetId)
            recordDirectHostDrop(effectiveTargetId)
        }
        _state.update { prev ->
            val targetId = instanceUuid?.takeIf { it.isNotBlank() } ?: prev.activeHost?.instanceId
            val nextRelayInstances = prev.availableRelayInstances.map { inst ->
                if (targetId == null || inst.uuid == targetId) {
                    inst.copy(status = RelayInstanceStatus.DISCONNECTED)
                } else {
                    inst
                }
            }
            val nextKnownHosts = prev.knownHosts.map { h ->
                if (targetId == null || h.instanceId == targetId) h.copy(isOnline = false) else h
            }
            val activeMatches = targetId == null || prev.activeHost?.instanceId == targetId
            val nextActive = if (activeMatches) prev.activeHost?.copy(isOnline = false) else prev.activeHost
            val displayName = nextActive?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            val cloudStillOnline = prev.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                prev.isCloudOnline &&
                !prev.requiresCloudSignIn &&
                prev.isDeviceNetworkReachable
            val anyOtherLocalOnline = nextRelayInstances.any { it.status.isReachable }
            val keepCloudOnlySummary = cloudStillOnline &&
                !anyOtherLocalOnline &&
                prev.selectedHostScope !is AgentsHostFilterScope.LocalHost
            if (activeMatches) {
                val delay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                    reconnectAttempt,
                    powerStateProvider.isLowPowerModeEnabled,
                )
                prev.copy(
                    isConnected = false,
                    isCloudOnline = if (prev.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) prev.isCloudOnline else false,
                    activeHost = nextActive,
                    knownHosts = nextKnownHosts,
                    availableRelayInstances = nextRelayInstances,
                    statusText = if (keepCloudOnlySummary) "Cloud Online · Local hosts offline" else "Offline · $displayName",
                    errorText = if (keepCloudOnlySummary) null else (errorMessage ?: prev.errorText),
                    lifecyclePhase = if (prev.hasPairedBackend) {
                        ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, delay)
                    } else {
                        prev.lifecyclePhase
                    },
                    nextReconnectAtEpochMs = if (prev.hasPairedBackend && prev.isDeviceNetworkReachable) {
                        val now = currentTimeMillis()
                        prev.nextReconnectAtEpochMs?.takeIf { it > now }
                            ?: (now + (delay * 1_000.0).toLong())
                    } else {
                        null
                    },
                )
            } else {
                prev.copy(
                    knownHosts = nextKnownHosts,
                    availableRelayInstances = nextRelayInstances,
                )
            }
        }
    }

    public fun selectHostScope(
        scope: AgentsHostFilterScope,
        persistSynchronously: Boolean = true,
    ): Long {
        var nextSelectionGen = _state.value.selectionGeneration
        _state.update { prev ->
            nextSelectionGen = if (prev.selectedHostScope != scope) {
                prev.selectionGeneration + 1L
            } else {
                prev.selectionGeneration
            }
            prev.copy(
                selectedHostScope = scope,
                selectionGeneration = nextSelectionGen,
            )
        }
        if (persistSynchronously) {
            persistSelectedHostScopePreference(scope, expectedSelectionGeneration = nextSelectionGen)
        }
        return nextSelectionGen
    }

    /**
     * Saves [scope] as the computer to restore on the next launch.
     *
     * Returns false if [expectedSelectionGeneration] is not, or while saving stopped being, the current
     * selection. The saved value is then the newer selection.
     */
    public fun persistSelectedHostScopePreference(
        scope: AgentsHostFilterScope,
        expectedSelectionGeneration: Long? = null,
    ): Boolean {
        if (expectedSelectionGeneration != null && _state.value.selectionGeneration != expectedSelectionGeneration) {
            return false
        }
        // Another thread may select and save a newer scope between the check above and the write below.
        // Whoever writes last checks again, so the saved value always ends up as the current selection.
        var savedScope = scope
        while (true) {
            preferencesStore.putString(KEY_SELECTED_HOST_SCOPE, encodeHostScopePreference(savedScope))
            val latest = _state.value
            if (latest.selectedHostScope == savedScope) {
                return expectedSelectionGeneration == null || latest.selectionGeneration == expectedSelectionGeneration
            }
            savedScope = latest.selectedHostScope
        }
    }

    private fun encodeHostScopePreference(scope: AgentsHostFilterScope): String = when (scope) {
        AgentsHostFilterScope.AllHosts -> "all"
        AgentsHostFilterScope.AntigravityCloud -> "cloud"
        is AgentsHostFilterScope.LocalHost -> "local:${scope.id}|${scope.name}"
    }

    public fun updateTargetSwitchStatus(
        isSwitchingHost: Boolean? = null,
        verifyingTargetHostId: String? = null,
        clearVerifying: Boolean = false,
        targetVerificationState: HostTargetVerificationState? = null,
        expectedSelectionGeneration: Long? = null,
    ) {
        _state.update { prev ->
            if (expectedSelectionGeneration != null && prev.selectionGeneration != expectedSelectionGeneration) {
                return@update prev
            }
            prev.copy(
                isSwitchingHost = isSwitchingHost ?: prev.isSwitchingHost,
                verifyingTargetHostId = when {
                    clearVerifying -> null
                    verifyingTargetHostId != null -> verifyingTargetHostId
                    else -> prev.verifyingTargetHostId
                },
                targetVerificationState = targetVerificationState ?: prev.targetVerificationState,
            )
        }
    }

    public fun currentSelectionGeneration(): Long = _state.value.selectionGeneration

    public fun currentArbiterGeneration(): Long = heartbeatArbiter.currentGeneration

    public fun lastConfirmedOnlineAtEpochMs(hostId: String): Long? {
        val ts = lastConfirmedOnlineAtMs(hostId)
        return if (ts > 0L) ts else null
    }

    /**
     * Returns the age (in ms) of fresh end-to-end target business evidence for [hostId] if valid,
     * or `null` if the host needs live verification. Distinct from weak relay `ListInstances` presence.
     */
    public fun freshTargetEvidenceAgeMs(
        hostId: String,
        maxAgeMs: Long = 30_000L,
        nowEpochMs: Long = currentTimeMillis(),
    ): Long? {
        val trimmed = hostId.trim()
        if (trimmed.isEmpty()) return null
        if (heartbeatArbiter.shouldBypassFreshEvidenceReuse(trimmed)) return null
        val snap = heartbeatArbiter.hostSnapshot(trimmed)
        if (snap.healthState != DeviceHealthState.ONLINE) return null
        val lastRealSuccessMs = snap.lastRealTargetSuccessMs
        if (lastRealSuccessMs <= 0L) return null
        val ageMs = nowEpochMs - lastRealSuccessMs
        return if (ageMs in 0L..maxAgeMs) ageMs else null
    }

    /**
     * Immediately updates local in-memory `activeHost` for a local-scope switch without awaiting network I/O,
     * keeping `selectedHostScope` and `activeHost` aligned on frame 0 and advancing arbiter generation.
     */
    public fun bindLocalActiveHostImmediately(
        instance: RelayInstanceInfo,
        expectedSelectionGeneration: Long? = null,
    ): Boolean {
        val previousHostId = _state.value.activeHost?.instanceId
        val targetChanged = previousHostId != instance.uuid
        if (targetChanged) {
            heartbeatArbiter.advanceGeneration("host-switch")
        }
        var applied = false
        _state.update { prev ->
            if (expectedSelectionGeneration != null && prev.selectionGeneration != expectedSelectionGeneration) {
                return@update prev
            }
            val currentHost = prev.activeHost
            val originPrefix = RemoteHostInstance.parseRemoteControlTarget(
                currentHost?.endpointUrl.orEmpty()
            )?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN
            val matchedKnown = prev.knownHosts.firstOrNull { it.instanceId == instance.uuid }
            val nextHost = (matchedKnown ?: currentHost)?.copy(
                instanceId = instance.uuid,
                hostname = instance.name.ifBlank { matchedKnown?.hostname ?: currentHost?.hostname.orEmpty() },
                version = instance.version.ifBlank { matchedKnown?.version ?: currentHost?.version.orEmpty() },
                endpointUrl = if ((matchedKnown ?: currentHost)?.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                    "${originPrefix.trimEnd('/')}/r/${instance.uuid}"
                } else {
                    (matchedKnown ?: currentHost)?.endpointUrl.orEmpty()
                },
                isOnline = instance.status.isReachable,
            )
            val isOnline = prev.isDeviceNetworkReachable && instance.status.isReachable
            val nextKnownHosts = if (nextHost != null) {
                val updated = prev.knownHosts.map { host ->
                    if (host.instanceId == nextHost.instanceId) nextHost else host
                }
                if (updated.any { it.instanceId == nextHost.instanceId }) updated else listOf(nextHost) + updated
            } else {
                prev.knownHosts
            }
            applied = true
            prev.copy(
                activeHost = nextHost,
                knownHosts = nextKnownHosts,
                isConnected = isOnline,
                errorText = if (isOnline) null else prev.errorText,
                statusText = if (isOnline) "Connected · ${instance.name}" else "Offline · ${instance.name}",
            )
        }
        return applied
    }

    @Throws(Throwable::class)
    public suspend fun switchToRelayInstance(instance: RelayInstanceInfo) {
        val client = activeClient()
            ?: throw AntigravityRpcError.HttpError(503, "No active backend connection for ${instance.name}")
        val previousHostId = _state.value.activeHost?.instanceId
        if (previousHostId != instance.uuid) {
            heartbeatArbiter.advanceGeneration("host-switch")
        }
        client.setTargetRelayInstance(instance.uuid, instance.name)
        heartbeatArbiter.advanceGeneration("switch-relay-instance")
        if (instance.status.isReachable) {
            recordConfirmedHostOnline(instance.uuid)
            client.networkQualityTracker.setTargetTemporarilyUnreachable(instance.uuid, false)
        }
        _state.update { prev ->
            val currentHost = prev.activeHost
            val originPrefix = RemoteHostInstance.parseRemoteControlTarget(
                currentHost?.endpointUrl.orEmpty()
            )?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN
            val nextHost = currentHost?.copy(
                instanceId = instance.uuid,
                hostname = instance.name,
                version = instance.version.ifBlank { currentHost.version },
                endpointUrl = "${originPrefix.trimEnd('/')}/r/${instance.uuid}",
                isOnline = instance.status.isReachable,
            )
            val isOnline = prev.isDeviceNetworkReachable && instance.status.isReachable
            val nextKnownHosts = if (nextHost != null) {
                val updated = prev.knownHosts.map { host ->
                    if (host.instanceId == nextHost.instanceId) nextHost else host
                }
                if (updated.any { it.instanceId == nextHost.instanceId }) updated else listOf(nextHost) + updated
            } else {
                prev.knownHosts
            }
            val nextPhase = when {
                prev.isNetworkingSuspended -> prev.lifecyclePhase
                !prev.isDeviceNetworkReachable -> ConnectionLifecyclePhase.NoNetwork
                isOnline -> ConnectionLifecyclePhase.OnlineIdle
                else -> {
                    val delay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                        reconnectAttempt,
                        powerStateProvider.isLowPowerModeEnabled,
                    )
                    ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, delay)
                }
            }
            val targetScope = AgentsHostFilterScope.LocalHost(instance.uuid, instance.name)
            val nextSelectionGen = if (prev.selectedHostScope != targetScope) {
                prev.selectionGeneration + 1L
            } else {
                prev.selectionGeneration
            }
            prev.copy(
                activeHost = nextHost,
                knownHosts = nextKnownHosts,
                isConnected = isOnline,
                errorText = if (isOnline) null else prev.errorText,
                statusText = if (isOnline) "Connected · ${instance.name}" else "Offline · ${instance.name}",
                lifecyclePhase = nextPhase,
                selectedHostScope = targetScope,
                selectionGeneration = nextSelectionGen,
            )
        }
    }

    /**
     * Permanently removes an offline local host from Google Cloud Relay (`ApiService/DeleteInstance`)
     * when applicable, and prunes it from in-memory + persisted host caches. Direct (LAN) hosts
     * exist only on this device, so removing one never calls the relay.
     *
     * Never deletes an actively reachable host or silently swallows live write RPC errors.
     */
    @Throws(Throwable::class)
    public suspend fun deleteOfflineHost(
        instanceUuid: String,
        isVerificationMode: Boolean = false,
    ): Boolean {
        val cleanId = instanceUuid.trim()
        if (cleanId.isEmpty() || cleanId == "unpaired" || cleanId == "antigravity-cloud") {
            return false
        }
        val snapshot = _state.value
        if (cleanId in snapshot.deletingHostIds) {
            return false
        }
        val matchedRelay = snapshot.availableRelayInstances.firstOrNull { it.uuid == cleanId }
        val matchedKnown = snapshot.knownHosts.firstOrNull { it.instanceId == cleanId }
        val isOnline = (matchedRelay?.status?.isReachable == true) ||
            (matchedRelay == null && matchedKnown?.isOnline == true && snapshot.isDeviceNetworkReachable)
        if (isOnline) {
            throw HostNotRemovableException(HostRemovalFailure.HostOnline)
        }
        if (!snapshot.canRemoveOfflineHost(cleanId)) {
            throw HostNotRemovableException(HostRemovalFailure.HostInUse)
        }

        _state.update { it.copy(deletingHostIds = it.deletingHostIds + cleanId) }
        return try {
            val client = activeClient()
            if (!isVerificationMode && client != null && snapshot.isAccountRelayHost(cleanId)) {
                client.deleteRelayInstance(cleanId)
            }
            pruneDeletedHostLocally(cleanId)
            recordDiagnosticEvent(
                code = "host-deleted",
                detail = "Removed offline host ${cleanId.take(8)}",
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is AntigravityRpcError.Unauthorized) {
                _state.update { it.copy(requiresCloudSignIn = true) }
            }
            recordDiagnosticEvent(
                code = "host-delete-failed",
                detail = "Failed removing host ${cleanId.take(8)}: ${e::class.simpleName}",
            )
            throw e
        } finally {
            _state.update { it.copy(deletingHostIds = it.deletingHostIds - cleanId) }
        }
    }

    /**
     * Direct Cloud Relay `ApiService/DeleteInstance` + local KMP cache pruning (used by iOS KMP bridge).
     * Direct (LAN) hosts skip the relay call and are only pruned locally.
     */
    @Throws(Throwable::class)
    public suspend fun deleteRelayInstance(instanceUuid: String) {
        val cleanId = instanceUuid.trim()
        if (cleanId.isEmpty() || cleanId == "unpaired" || cleanId == "antigravity-cloud") {
            return
        }
        val client = activeClient()
        if (client != null && _state.value.isAccountRelayHost(cleanId)) {
            client.deleteRelayInstance(cleanId)
        }
        pruneDeletedHostLocally(cleanId)
    }

    /**
     * Prunes stale `CLOUD_RELAY` entries absent from an authoritative, non-empty `ListInstances`
     * roster out of `knownHosts` and persists the updated list so deleted hosts do not linger
     * on disk across restarts. Never removes Direct LAN hosts or the currently active host.
     */
    @Throws(Throwable::class)
    public suspend fun pruneOrphanedCloudRelayKnownHosts(authoritativeRelayUuids: Set<String>) {
        val cleanAuthoritative = authoritativeRelayUuids
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (cleanAuthoritative.isEmpty()) return

        var hostsToPersist: List<RemoteHostInstance>? = null
        _state.update { prev ->
            if (prev.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY) return@update prev
            val activeId = prev.activeHost.instanceId
            val nextKnownHosts = prev.knownHosts.filterNot { host ->
                host.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    host.instanceId !in cleanAuthoritative &&
                    host.instanceId != activeId
            }
            if (nextKnownHosts.size == prev.knownHosts.size) return@update prev
            hostsToPersist = nextKnownHosts
            prev.copy(knownHosts = nextKnownHosts)
        }
        hostsToPersist?.let { updated ->
            try {
                projectionStorage?.saveKnownHosts(updated)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort knownHosts cache persistence.
            }
        }
    }

    /**
     * Drops computers removed on this device moments ago from [instances]. A list requested before the
     * removal can arrive after it and must not bring them back. One that is reachable had Remote Control
     * turned on again, so it is listed as usual.
     */
    internal fun withoutRemovedHosts(instances: List<RelayInstanceInfo>): List<RelayInstanceInfo> {
        if (instances.isEmpty() || removedRelayHosts.value.isEmpty()) return instances
        val reachableIds = instances.filter { it.status.isReachable }.map { it.uuid }.toSet()
        val now = currentTimeMillis()
        val removedIds = removedRelayHosts.updateAndGet { removed ->
            removed.filter { (id, removedAtMs) ->
                id !in reachableIds && now - removedAtMs < REMOVED_HOST_MEMORY_MS
            }
        }.keys
        return instances.filterNot { it.uuid in removedIds }
    }

    /** A handshake saves its hosts in steps, so a removal can finish between two of them. */
    private suspend fun forgetHostsRemovedDuringHandshake() {
        val state = _state.value
        val listedIds = state.knownHosts.map { it.instanceId } + listOfNotNull(state.activeHost?.instanceId)
        for (id in removedRelayHosts.value.keys.intersect(listedIds.toSet())) {
            pruneDeletedHostLocally(id)
        }
    }

    private suspend fun pruneDeletedHostLocally(cleanId: String) {
        if (_state.value.isAccountRelayHost(cleanId)) {
            // Before the state update below, so a list written at the same moment already skips it.
            removedRelayHosts.update { it + (cleanId to currentTimeMillis()) }
        }
        // Otherwise the next launch reconnects to the computer that was just removed.
        val saved = secretStore.loadCredentials()
        if (saved?.channel == RemoteConnectionChannel.DIRECT_HOST &&
            directHostInstanceId(saved.endpointUrlString) == cleanId
        ) {
            secretStore.clearCredentials()
        }

        var hostsToPersist: List<RemoteHostInstance>? = null
        var nextScopeToPersist: AgentsHostFilterScope? = null
        var replacementActiveHost: RemoteHostInstance? = null

        _state.update { prev ->
            val nextRelayInstances = prev.availableRelayInstances.filterNot { it.uuid == cleanId }
            val nextKnownHosts = prev.knownHosts.filterNot { it.instanceId == cleanId }
            if (nextKnownHosts != prev.knownHosts) {
                hostsToPersist = nextKnownHosts
            }

            val deletedWasActive = prev.activeHost?.instanceId == cleanId
            val originPrefix = RemoteHostInstance.parseRemoteControlTarget(
                prev.activeHost?.endpointUrl.orEmpty(),
            )?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN

            val nextActiveHost: RemoteHostInstance? = if (!deletedWasActive) {
                prev.activeHost
            } else {
                val promotedRelay = nextRelayInstances.firstOrNull { it.status.isReachable }
                    ?: nextRelayInstances.firstOrNull()
                when {
                    promotedRelay != null -> {
                        val existingKnown = nextKnownHosts.firstOrNull { it.instanceId == promotedRelay.uuid }
                        RemoteHostInstance(
                            instanceId = promotedRelay.uuid,
                            hostname = promotedRelay.name,
                            version = promotedRelay.version.ifBlank { existingKnown?.version.orEmpty() },
                            channel = RemoteConnectionChannel.CLOUD_RELAY,
                            endpointUrl = existingKnown?.endpointUrl ?: "${originPrefix.trimEnd('/')}/r/${promotedRelay.uuid}",
                            isOnline = prev.isDeviceNetworkReachable && promotedRelay.status.isReachable,
                            latencyMs = existingKnown?.latencyMs ?: 0,
                        ).also { replacementActiveHost = it }
                    }
                    nextKnownHosts.isNotEmpty() -> {
                        nextKnownHosts.firstOrNull { it.isOnline } ?: nextKnownHosts.first()
                    }
                    prev.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY -> {
                        // Preserve Cloud Relay channel metadata so Antigravity Cloud stays usable
                        // without wiping Google Relay cookies/credentials.
                        prev.activeHost.copy(
                            instanceId = "unpaired",
                            hostname = "Antigravity Cloud",
                            isOnline = false,
                        )
                    }
                    else -> null
                }
            }

            val deletedWasSelectedScope = (prev.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id == cleanId
            val nextScope: AgentsHostFilterScope = if (!deletedWasSelectedScope) {
                prev.selectedHostScope
            } else {
                val fallback = when {
                    nextActiveHost != null && nextActiveHost.instanceId != "unpaired" && nextActiveHost.isOnline ->
                        AgentsHostFilterScope.LocalHost(nextActiveHost.instanceId, nextActiveHost.hostname)
                    prev.isCloudOnline && !prev.requiresCloudSignIn ->
                        AgentsHostFilterScope.AntigravityCloud
                    else ->
                        AgentsHostFilterScope.AllHosts
                }
                nextScopeToPersist = fallback
                fallback
            }

            val isOnlineNow = nextActiveHost?.isOnline == true && nextActiveHost.instanceId != "unpaired"
            val nextSelectionGen = if (nextScope != prev.selectedHostScope) {
                prev.selectionGeneration + 1L
            } else {
                prev.selectionGeneration
            }
            prev.copy(
                activeHost = nextActiveHost,
                knownHosts = nextKnownHosts,
                availableRelayInstances = nextRelayInstances,
                selectedHostScope = nextScope,
                selectionGeneration = nextSelectionGen,
                isConnected = isOnlineNow,
                errorText = null,
                statusText = when {
                    isOnlineNow -> "Connected · ${nextActiveHost?.hostname ?: "Desktop"}"
                    prev.isCloudOnline && !prev.requiresCloudSignIn -> "Cloud Online · Local hosts offline"
                    nextActiveHost != null && nextActiveHost.instanceId != "unpaired" -> "Offline · ${nextActiveHost.hostname}"
                    else -> prev.statusText
                },
            )
        }

        hostsToPersist?.let { updated ->
            try {
                projectionStorage?.saveKnownHosts(updated)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort knownHosts cache persistence.
            }
        }
        nextScopeToPersist?.let { persistSelectedHostScopePreference(it) }
        replacementActiveHost?.let { nextHost ->
            if (nextHost.channel == RemoteConnectionChannel.CLOUD_RELAY && nextHost.instanceId != "unpaired") {
                try {
                    activeClient()?.setTargetRelayInstance(nextHost.instanceId, nextHost.hostname)
                    val saved = secretStore.loadCredentials()
                    if (saved != null && saved.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                        secretStore.saveCredentials(
                            saved.copy(
                                endpointUrlString = nextHost.endpointUrl,
                                hostname = nextHost.hostname.ifBlank { saved.hostname },
                                resolvedInstanceUuid = nextHost.instanceId,
                            ).sanitizedForCloudRelayStorage(stripSessionCookie = true),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort target sync.
                }
            }
        }
    }

    public fun setUserDisplayName(
        rawName: String?,
        persist: Boolean = true,
    ) {
        val clean = UserGreetingFormatter.formatGreetingName(rawName)
        _state.update { it.copy(userDisplayName = clean) }
        if (persist) {
            preferencesStore.putString(KEY_USER_DISPLAY_NAME, clean)
        }
    }

    /**
     * Shows the version [client] learned from the computer's own answers. Without a relay in between the
     * handshake has none: it comes later, with an answer like the one to `GetUserStatus`.
     */
    internal suspend fun publishReportedHostVersion(client: AntigravityKmpRpcClient) {
        val profile = client.capabilityProfile()
        val version = profile.reportedVersion?.takeIf { it.isNotBlank() } ?: return
        if (activeClient() !== client) return
        var updatedHosts: List<RemoteHostInstance>? = null
        _state.update { prev ->
            updatedHosts = null
            val host = prev.activeHost
            if (host == null ||
                host.channel == RemoteConnectionChannel.CLOUD_RELAY ||
                host.instanceId != profile.hostKey ||
                host.version == version
            ) {
                return@update prev
            }
            val hosts = prev.knownHosts.map { if (it.instanceId == host.instanceId) it.copy(version = version) else it }
            updatedHosts = hosts
            prev.copy(activeHost = host.copy(version = version), knownHosts = hosts)
        }
        updatedHosts?.let { hosts ->
            try {
                projectionStorage.saveKnownHosts(hosts)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Shown already; the next connect asks the computer again.
            }
        }
    }

    public fun seedVerificationConnection(
        activeHost: RemoteHostInstance,
        knownHosts: List<RemoteHostInstance>,
        statusText: String = "Demo Sandbox · Offline ESDD Fixtures",
        userDisplayName: String? = "Alex",
        isCloudOnline: Boolean = activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            !activeHost.endpointUrl.contains("127.0.0.1"),
        isDemoMode: Boolean = false,
        isConnecting: Boolean = false,
    ) {
        _state.update {
            it.copy(
                hasPairedBackend = true,
                isConnected = !isConnecting,
                isCloudOnline = isCloudOnline,
                isConnecting = isConnecting,
                isDemoMode = isDemoMode,
                lifecyclePhase = if (isConnecting) {
                    ConnectionLifecyclePhase.Connecting
                } else {
                    ConnectionLifecyclePhase.OnlineIdle
                },
                statusText = statusText,
                errorText = null,
                activeHost = activeHost,
                knownHosts = knownHosts,
                userDisplayName = UserGreetingFormatter.formatGreetingName(userDisplayName),
                lastPingLatencyMs = activeHost.latencyMs,
            )
        }
    }

    public fun clearDemoState() {
        _state.value = ConnectionState()
    }

    public fun cancelPendingConnectionAttempt() {
        connectGeneration += 1
        heartbeatArbiter.advanceGeneration("connect-cancelled")
        activeHandshakeJob?.cancel(CancellationException("Connection cancelled by user"))
        activeHandshakeJob = null
        val rollbackOptimistic = isOptimisticInitialPairing && !_state.value.isConnected
        if (rollbackOptimistic) {
            isOptimisticInitialPairing = false
        }
        _state.update { prev ->
            if (!prev.isConnecting && prev.lifecyclePhase !is ConnectionLifecyclePhase.Connecting) {
                prev
            } else {
                val keepPaired = prev.hasPairedBackend && !rollbackOptimistic
                prev.copy(
                    hasPairedBackend = keepPaired,
                    isConnecting = false,
                    lifecyclePhase = if (keepPaired) {
                        ConnectionLifecyclePhase.OfflineBackoff(
                            attempt = reconnectAttempt,
                            nextRetrySeconds = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                                reconnectAttempt,
                                powerStateProvider.isLowPowerModeEnabled,
                            ),
                        )
                    } else {
                        ConnectionLifecyclePhase.Disconnected
                    },
                    statusText = if (keepPaired) {
                        "Offline · ${prev.activeHost?.hostname ?: "Desktop"}"
                    } else {
                        "Connection cancelled"
                    },
                )
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun disconnectAndClearCredentials() {
        val activeOrigin = _state.value.activeHost?.endpointUrl?.let {
            RemoteHostInstance.parseRemoteControlTarget(it)?.relayOrigin
        } ?: SapisidHashGenerator.DEFAULT_ORIGIN
        val prevAuthUser = _state.value.activeAuthUser
        connectGeneration += 1
        heartbeatArbiter.advanceGeneration("disconnect", clearAuthExpired = true)
        isOptimisticInitialPairing = false
        stopNetworkMonitoring()
        replaceClient(null)
        reconnectAttempt = 0
        preferencesStore.putString(KEY_SELECTED_HOST_SCOPE, null)
        preferencesStore.putString(KEY_USER_DISPLAY_NAME, null)
        clearDirectCloudAccountNegativeCache(activeOrigin, prevAuthUser)
        clearDirectCloudAccountNegativeCache(activeOrigin, "0")
        AntigravityKmpRpcClient.clearCachedOriginRelayApiKey(activeOrigin)
        secretStore.clearCredentials()
        try {
            liveCookieProvider?.clearCookies()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort browser cookie cleanup.
        }
        projectionStorage.clearAll()
        _state.value = ConnectionState()
    }

    @Throws(Throwable::class)
    public suspend fun close() {
        connectGeneration += 1
        heartbeatArbiter.advanceGeneration("close")
        heartbeatArbiter.close()
        isOptimisticInitialPairing = false
        stopNetworkMonitoring()
        replaceClient(null)
    }

    private suspend fun awaitHandshakeWithHardTimeout(
        candidate: AntigravityKmpRpcClient,
        allowCrossHostFallback: Boolean,
        onRelayResolved: (suspend (RelayResolutionResult) -> Unit)? = null,
        deadlineBudget: OperationDeadlineBudget? = null,
    ): BackendHandshakeResult {
        val currentJob = currentCoroutineContext()[Job]
        activeHandshakeClient = candidate
        activeHandshakeJob = currentJob
        val result = try {
            withTimeoutOrNull(handshakeHardTimeoutMs) {
                candidate.verifyConnection(
                    allowCrossHostFallback = allowCrossHostFallback,
                    onRelayResolved = onRelayResolved,
                    deadlineBudget = deadlineBudget,
                )
            }
        } catch (e: CancellationException) {
            lastHandshakeDiagnostic = candidate.currentHandshakeDiagnostic()
            if (!currentCoroutineContext().isActive) throw e
            null
        } finally {
            lastHandshakeDiagnostic = candidate.currentHandshakeDiagnostic()
            if (activeHandshakeClient === candidate) {
                activeHandshakeClient = null
            }
            if (activeHandshakeJob === currentJob) {
                activeHandshakeJob = null
            }
        }
        if (result != null) return result
        val diag = lastHandshakeDiagnostic.ifBlank { candidate.currentHandshakeDiagnostic() }
        throw AntigravityRpcError.HttpError(
            504,
            "Cloud Relay handshake timed out after ${handshakeHardTimeoutMs / 1000}s. Check Google / VPN reachability or tap Sign in with Google. [$diag]",
        )
    }

    private suspend fun replaceClient(next: AntigravityKmpRpcClient?) {
        next?.heartbeatArbiter = heartbeatArbiter
        next?.hostSyncHealthTracker = hostSyncHealthTracker
        (taskSchedulerProvider?.invoke() ?: taskScheduler)?.let { next?.taskScheduler = it }
        val previous = clientMutex.withLock {
            val prev = currentClient
            currentClient = next
            hasActiveClientFlag = (next != null)
            prev
        }
        if (previous !== next && next != null) {
            heartbeatArbiter.advanceGeneration("client-switched", clearAuthExpired = true)
        }
        previous?.close()
    }

    private fun handleConnectFailure(
        host: RemoteHostInstance,
        error: Throwable,
        isRestoringSavedSession: Boolean,
        wasOptimisticInitial: Boolean = false,
        isBackgroundRecovery: Boolean = false,
    ) {
        if (wasOptimisticInitial) {
            isOptimisticInitialPairing = false
        }
        val isAuthError = error is AntigravityRpcError.Unauthorized
        val errMsg = ConnectionErrorWords.note(error)
        val nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
            reconnectAttempt,
            powerStateProvider.isLowPowerModeEnabled,
        )
        reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(ConnectionPowerPolicy.offlineBackoffScheduleSeconds.size)
        _state.update { prev ->
            if (isBackgroundRecovery && prev.hasPairedBackend && !isAuthError && !prev.isConnected && !prev.isConnecting) {
                val nextPhase = if (!prev.isDeviceNetworkReachable) {
                    ConnectionLifecyclePhase.NoNetwork
                } else {
                    ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, nextDelay)
                }
                return@update prev.copy(
                    lifecyclePhase = nextPhase,
                    nextReconnectAtEpochMs = if (prev.isDeviceNetworkReachable) {
                        currentTimeMillis() + (nextDelay * 1_000.0).toLong()
                    } else {
                        null
                    },
                )
            }
            val keepPaired = isRestoringSavedSession || (prev.hasPairedBackend && !wasOptimisticInitial)
            val resolvedHost = if (keepPaired) {
                val prevHost = prev.activeHost
                val incomingIsPlaceholder = host.hostname.isBlank() ||
                    host.hostname == host.instanceId ||
                    host.hostname == "Antigravity Desktop"
                val incomingWasRemoved = host.instanceId in removedRelayHosts.value
                if (prevHost != null && (incomingWasRemoved || incomingIsPlaceholder && prevHost.hostname.isNotBlank())) {
                    prevHost.copy(isOnline = false)
                } else {
                    host.copy(isOnline = false)
                }
            } else {
                prev.activeHost
            }
            val nextKnownHosts = prev.knownHosts.map { known ->
                if (known.channel == host.channel || known.instanceId == resolvedHost?.instanceId) {
                    known.copy(isOnline = false)
                } else {
                    known
                }
            }
            val nextRelayInstances = if (host.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                prev.availableRelayInstances.map { it.copy(status = RelayInstanceStatus.DISCONNECTED) }
            } else {
                prev.availableRelayInstances
            }
            val displayHostName = resolvedHost?.hostname?.takeIf { it.isNotBlank() } ?: host.hostname
            val statusText = when {
                !prev.isDeviceNetworkReachable -> "No Internet Connection"
                isAuthError && host.channel == RemoteConnectionChannel.CLOUD_RELAY -> "Google Sign-In Expired"
                isAuthError -> "Auth Expired · $displayHostName"
                else -> "Offline · $displayHostName"
            }
            prev.copy(
                hasPairedBackend = keepPaired,
                isConnected = false,
                isCloudOnline = false,
                isConnecting = false,
                requiresCloudSignIn = isAuthError && host.channel == RemoteConnectionChannel.CLOUD_RELAY,
                lastPingLatencyMs = null,
                activeHost = resolvedHost,
                knownHosts = nextKnownHosts,
                availableRelayInstances = nextRelayInstances,
                errorText = errMsg,
                statusText = statusText,
                lifecyclePhase = if (!prev.isDeviceNetworkReachable && keepPaired) {
                    ConnectionLifecyclePhase.NoNetwork
                } else if (keepPaired) {
                    ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, nextDelay)
                } else {
                    ConnectionLifecyclePhase.Disconnected
                },
                nextReconnectAtEpochMs = if (prev.isDeviceNetworkReachable && keepPaired) {
                    currentTimeMillis() + (nextDelay * 1_000.0).toLong()
                } else {
                    null
                },
            )
        }
    }

    private fun mergeHostList(
        existing: List<RemoteHostInstance>,
        incoming: List<RemoteHostInstance>,
        markAbsentCloudRelayOffline: Boolean = false,
    ): List<RemoteHostInstance> {
        val map = linkedMapOf<String, RemoteHostInstance>()
        for (h in incoming) map[h.instanceId] = h
        for (h in existing) {
            if (!map.containsKey(h.instanceId)) {
                map[h.instanceId] = if (markAbsentCloudRelayOffline && h.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                    h.copy(isOnline = false)
                } else {
                    h
                }
            }
        }
        return map.values.toList()
    }

    private fun directCloudUnavailablePrefKey(originUrl: String, authUser: String?): String {
        val normalizedOrigin = SapisidHashGenerator.normalizeOrigin(originUrl)
        val normalizedAuth = authUser?.trim().orEmpty().ifEmpty { "0" }
        return "$KEY_DIRECT_CLOUD_UNAVAILABLE_PREFIX$normalizedOrigin::$normalizedAuth"
    }

    internal fun isDirectCloudAccountNegativeCached(
        originUrl: String,
        authUser: String?,
        nowMs: Long = currentTimeMillis(),
    ): Boolean {
        val key = directCloudUnavailablePrefKey(originUrl, authUser)
        val expiryMs = preferencesStore.getString(key)?.trim()?.toLongOrNull() ?: return false
        if (expiryMs > nowMs) {
            return true
        }
        preferencesStore.putString(key, null)
        return false
    }

    internal fun recordDirectCloudAccountUnavailable(
        originUrl: String,
        authUser: String?,
        nowMs: Long = currentTimeMillis(),
    ) {
        val key = directCloudUnavailablePrefKey(originUrl, authUser)
        preferencesStore.putString(key, (nowMs + DIRECT_CLOUD_UNAVAILABLE_TTL_MS).toString())
    }

    internal fun clearDirectCloudAccountNegativeCache(
        originUrl: String,
        authUser: String?,
    ) {
        preferencesStore.putString(directCloudUnavailablePrefKey(originUrl, authUser), null)
    }

    internal suspend fun clearDirectCloudNegativeCacheAndResetClient() {
        val stateSnapshot = _state.value
        val activeOrigin = stateSnapshot.activeHost?.endpointUrl?.let {
            RemoteHostInstance.parseRemoteControlTarget(it)?.relayOrigin
        } ?: SapisidHashGenerator.DEFAULT_ORIGIN
        clearDirectCloudAccountNegativeCache(activeOrigin, stateSnapshot.activeAuthUser)
        activeClient()?.clearDirectCloudAccountUnavailable()
    }

    internal fun recordDirectCloudNegativeCacheIfObserved(client: AntigravityKmpRpcClient) {
        if (!client.hasObservedDirectCloudAccountUnavailable()) return
        val stateSnapshot = _state.value
        val activeOrigin = stateSnapshot.activeHost?.endpointUrl?.let {
            RemoteHostInstance.parseRemoteControlTarget(it)?.relayOrigin
        } ?: SapisidHashGenerator.DEFAULT_ORIGIN
        recordDirectCloudAccountUnavailable(activeOrigin, stateSnapshot.activeAuthUser)
    }

    private suspend fun attachPersistedCapabilities(client: AntigravityKmpRpcClient) {
        client.heartbeatArbiter = heartbeatArbiter
        client.hostSyncHealthTracker = hostSyncHealthTracker
        (taskSchedulerProvider?.invoke() ?: taskScheduler)?.let { client.taskScheduler = it }
        skillInventoryCache?.let { client.skillInventoryCache = it }
        val persisted = loadPersistedStrippedFieldsByHost()
        if (persisted.isNotEmpty()) {
            client.seedStrippedFieldsByHost(persisted)
        }
        client.setOnStrippedFieldLearned { hostKey, method, field ->
            recordPersistedStrippedField(hostKey, method, field)
        }
    }

    internal fun loadPersistedStrippedFieldsByHost(): Map<String, Map<String, Set<String>>> {
        val raw = preferencesStore.getString(KEY_STRIPPED_FIELDS_BY_HOST)?.trim()
        if (raw.isNullOrEmpty()) return emptyMap()
        return runCatching {
            val decoded = strippedFieldsJson.decodeFromString<Map<String, Map<String, List<String>>>>(raw)
            decoded.mapValues { (_, methods) ->
                methods.mapValues { (_, fields) -> fields.toSet() }
            }
        }.getOrDefault(emptyMap())
    }

    internal fun recordPersistedStrippedField(hostKey: String, method: String, field: String) {
        val cleanHost = hostKey.trim()
        val cleanMethod = method.trim()
        val cleanField = field.trim()
        if (cleanHost.isEmpty() || cleanMethod.isEmpty() || cleanField.isEmpty()) return
        val current = loadPersistedStrippedFieldsByHost().mapValues { (_, methods) ->
            methods.mapValues { (_, fields) -> fields.toMutableSet() }.toMutableMap()
        }.toMutableMap()
        val methodsMap = current.getOrPut(cleanHost) { linkedMapOf() }
        val fieldsSet = methodsMap.getOrPut(cleanMethod) { linkedSetOf() }
        if (!fieldsSet.add(cleanField)) return
        // Bound persisted cache size to keep preferences compact (< 2 KB).
        while (current.size > MAX_PERSISTED_CAPABILITY_HOSTS) {
            val oldestHost = current.keys.firstOrNull { it != cleanHost } ?: break
            current.remove(oldestHost)
        }
        while (methodsMap.size > MAX_PERSISTED_CAPABILITY_METHODS_PER_HOST) {
            val oldestMethod = methodsMap.keys.firstOrNull { it != cleanMethod } ?: break
            methodsMap.remove(oldestMethod)
        }
        while (fieldsSet.size > MAX_PERSISTED_CAPABILITY_FIELDS_PER_METHOD) {
            val oldestField = fieldsSet.firstOrNull { it != cleanField } ?: break
            fieldsSet.remove(oldestField)
        }
        val encoded = runCatching {
            val serializable = current.mapValues { (_, methods) ->
                methods.mapValues { (_, fields) -> fields.sorted() }
            }
            strippedFieldsJson.encodeToString(serializable)
        }.getOrNull() ?: return
        preferencesStore.putString(KEY_STRIPPED_FIELDS_BY_HOST, encoded)
    }

    internal companion object {
        private val strippedFieldsJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        private const val KEY_SELECTED_HOST_SCOPE = "antigravity.kmp.selectedHostScope.v1"
        private const val KEY_USER_DISPLAY_NAME = "antigravity.userDisplayName.v1"
        internal const val KEY_STRIPPED_FIELDS_BY_HOST = "antigravity.kmp.strippedFieldsByHost.v1"
        private const val MAX_PERSISTED_CAPABILITY_HOSTS = 16
        private const val MAX_PERSISTED_CAPABILITY_METHODS_PER_HOST = 16
        private const val MAX_PERSISTED_CAPABILITY_FIELDS_PER_METHOD = 16
        internal const val KEY_DIRECT_CLOUD_UNAVAILABLE_PREFIX = "antigravity.cloud.remoteAgentUnavailableUntilMs.v1::"
        internal const val DIRECT_CLOUD_UNAVAILABLE_TTL_MS = 24L * 60L * 60L * 1_000L
        private const val DEFAULT_HANDSHAKE_TIMEOUT_MS = 22_000L

        /** Longer than any relay list request can stay in flight. */
        private const val REMOVED_HOST_MEMORY_MS = 120_000L
        internal const val MAX_DIAGNOSTIC_EVENTS = 25

        internal fun sanitizeDiagnosticDetail(raw: String): String {
            val singleLine = raw.replace('\n', ' ').replace('\r', ' ').trim()
            val redacted = singleLine
                .replace(Regex("(?i)(cookie|authorization|x-codeium-csrf-token|sapisidhash)\\s*[:=]\\s*[^,;\\s]+"), "$1=[redacted]")
                .replace(Regex("(?i)(SAPISID|SID|HSID|SSID|APISID|SIDCC|__Secure-[^=\\s]+)=[^;\\s]+"), "$1=[redacted]")
                .replace(Regex("AIza[0-9A-Za-z_\\-]{20,}"), "[api-key-redacted]")
                .replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._\\-]+"), "Bearer [redacted]")
            return redacted.take(140)
        }

        internal fun isRawUuidPlaceholder(raw: String?): Boolean {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return true
            if (AntigravityCloudDetector.isStandardHyphenatedUuid(trimmed)) return true
            val withoutV2 = if (trimmed.endsWith("-v2", ignoreCase = true)) {
                trimmed.dropLast(3)
            } else {
                trimmed
            }
            return AntigravityCloudDetector.isStandardHyphenatedUuid(withoutV2)
        }

        internal fun friendlyPlaceholderHostName(
            raw: String?,
            channel: RemoteConnectionChannel,
        ): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() ||
                trimmed.equals("auto", ignoreCase = true) ||
                trimmed.equals("unpaired", ignoreCase = true) ||
                isRawUuidPlaceholder(trimmed)
            ) {
                return if (channel == RemoteConnectionChannel.CLOUD_RELAY) "Antigravity Desktop" else "Desktop"
            }
            return trimmed
        }

        internal fun isBackendOfflineError(error: Throwable): Boolean {
            if (error is CancellationException || error is TransportConnectionDeadException) return false
            if (error is AntigravityRpcError.HttpError &&
                (error.isDiscoveryFailure || error.isPhonePathFailure || error.isLocalCircuitOpen)
            ) {
                return false
            }
            if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)) return true
            return when (error) {
                is AntigravityRpcError.Unauthorized,
                is AntigravityRpcError.InvalidEndpoint,
                -> true
                is AntigravityRpcError.HttpError ->
                    error.statusCode == -1 || error.statusCode in setOf(502, 503, 504)
                is AntigravityRpcError.DecodingError,
                is AntigravityRpcError.InteractionRejected,
                -> false
                else -> true
            }
        }
    }
}
