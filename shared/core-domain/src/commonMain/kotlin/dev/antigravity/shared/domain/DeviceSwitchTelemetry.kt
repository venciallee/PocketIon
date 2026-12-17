package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.TimeSource

public enum class DeviceSwitchEntryPoint(public val label: String) {
    HOME_MENU("home_menu"),
    SETTINGS_HOSTS("settings_hosts"),
    AUTOMATIONS_PICKER("automations_picker"),
    SHARE_INTAKE("share_intake"),
    SIDEBAR("sidebar"),
    WATCH("watch"),
    DEEP_LINK("deep_link"),
    FOREGROUND_RECOVERY("foreground_recovery"),
    PROGRAMMATIC("programmatic"),
}

public enum class DeviceSwitchCacheLayer(public val label: String) {
    NONE("none"),
    MEMORY("memory"),
    DISK_PROJECTION("disk_projection"),
}

public enum class DeviceSwitchReuseMode(public val label: String) {
    REUSED("reused"),
    NEW("new"),
    COALESCED("coalesced"),
    SKIPPED("skipped"),
    CANCELLED("cancelled"),
}

/**
 * Decoupled verification state for the currently selected host target.
 *
 * Browsing cached content is allowed in every state, while remote mutating RPCs
 * require target binding to match the intended host so actions never cross-fire onto host A.
 */
public sealed interface HostTargetVerificationState {
    public val hostKey: String
    public val selectionGeneration: Long

    public data class VerifiedReused(
        override val hostKey: String,
        public val evidenceAgeMs: Long,
        override val selectionGeneration: Long,
    ) : HostTargetVerificationState

    public data class VerifiedFresh(
        override val hostKey: String,
        public val verifiedAtMonotonicMs: Long,
        override val selectionGeneration: Long,
    ) : HostTargetVerificationState

    public data class Verifying(
        override val hostKey: String,
        override val selectionGeneration: Long,
    ) : HostTargetVerificationState

    public data class UnverifiedOffline(
        override val hostKey: String,
        public val lastConfirmedOnlineAtEpochMs: Long?,
        public val reason: String?,
        override val selectionGeneration: Long,
    ) : HostTargetVerificationState

    public data class AuthRequired(
        override val hostKey: String,
        override val selectionGeneration: Long,
    ) : HostTargetVerificationState

    public val isVerified: Boolean
        get() = this is VerifiedReused || this is VerifiedFresh
}

public data class DeviceSwitchSpan(
    public val name: String,
    public val startOffsetMs: Long,
    public val durationMs: Long,
    public val parallelGroup: String? = null,
    public val reuseMode: DeviceSwitchReuseMode = DeviceSwitchReuseMode.NEW,
    public val blocking: Boolean = false,
    public val cancelReason: String? = null,
    public val outcome: String = "ok",
)

public data class DeviceSwitchTraceRecord(
    public val switchId: String,
    public val selectionGeneration: Long,
    public val connectionGeneration: Long,
    public val cacheVersion: Long,
    public val entryPoint: DeviceSwitchEntryPoint,
    public val accountHash: String,
    public val fromScopeKind: String,
    public val fromTargetHash: String,
    public val toScopeKind: String,
    public val toTargetHash: String,
    public val cacheLayer: DeviceSwitchCacheLayer,
    public val cacheAgeMs: Long?,
    public val clickedAtMonotonicMs: Long,
    public val selectionVisibleMs: Long? = null,
    public val firstContentMs: Long? = null,
    public val interactiveReadyMs: Long? = null,
    public val remoteReadyMs: Long? = null,
    public val reusedEvidenceAgeMs: Long? = null,
    public val latestReadyMs: Long? = null,
    public val auxiliaryCompletedMs: Long? = null,
    public val spans: List<DeviceSwitchSpan> = emptyList(),
    public val physicalRpcCount: Int = 0,
    public val subscriptionReusedCount: Int = 0,
    public val subscriptionCreatedCount: Int = 0,
    public val coalescedHitCount: Int = 0,
    public val microCacheHitCount: Int = 0,
    public val staleDropsCount: Int = 0,
    public val wrongTargetBlockedCount: Int = 0,
    public val cancelledReason: String? = null,
)

public data class DeviceSwitchPercentileSummary(
    public val sampleCount: Int,
    public val p50Ms: Long?,
    public val p95Ms: Long?,
    public val worstMs: Long?,
    public val worstSwitchId: String?,
)

public data class DeviceSwitchBenchmarkReport(
    public val sampleCount: Int,
    public val selectionVisible: DeviceSwitchPercentileSummary,
    public val firstContent: DeviceSwitchPercentileSummary,
    public val interactiveReady: DeviceSwitchPercentileSummary,
    public val remoteReady: DeviceSwitchPercentileSummary,
    public val latestReady: DeviceSwitchPercentileSummary,
    public val totalPhysicalRpcs: Int,
    public val totalSubscriptionReused: Int,
    public val totalSubscriptionCreated: Int,
    public val totalStaleDrops: Int,
    public val totalWrongTargetBlocked: Int,
)

public object DeviceSwitchMonotonicClock {
    private val origin = TimeSource.Monotonic.markNow()

    public fun nowMs(): Long = origin.elapsedNow().inWholeMilliseconds
}

/**
 * Privacy-safe, monotonic-clock device switch tracer.
 * Never stores cookies, secrets, raw hostnames, or message bodies.
 */
public class DeviceSwitchTelemetryRecorder(
    private val monotonicClockMs: () -> Long = DeviceSwitchMonotonicClock::nowMs,
    private val maxRecords: Int = DEFAULT_MAX_RECORDS,
) {
    private val _records = MutableStateFlow<List<DeviceSwitchTraceRecord>>(emptyList())
    public val records: StateFlow<List<DeviceSwitchTraceRecord>> = _records.asStateFlow()

    private val sequenceState = MutableStateFlow(0L)

    public fun nowMs(): Long = monotonicClockMs()

    public fun startSwitch(
        selectionGeneration: Long,
        connectionGeneration: Long,
        cacheVersion: Long,
        entryPoint: DeviceSwitchEntryPoint,
        accountKey: String,
        fromScope: AgentsHostFilterScope,
        toScope: AgentsHostFilterScope,
        cacheLayer: DeviceSwitchCacheLayer,
        cacheAgeMs: Long?,
        clickedAtMonotonicMs: Long = monotonicClockMs(),
    ): String {
        var nextSeq = 0L
        sequenceState.update { current ->
            nextSeq = current + 1L
            nextSeq
        }
        val switchId = "sw-$nextSeq"
        val record = DeviceSwitchTraceRecord(
            switchId = switchId,
            selectionGeneration = selectionGeneration,
            connectionGeneration = connectionGeneration,
            cacheVersion = cacheVersion,
            entryPoint = entryPoint,
            accountHash = anonymizeIdentifier("acct", accountKey),
            fromScopeKind = scopeKind(fromScope),
            fromTargetHash = anonymizeScopeTarget(fromScope),
            toScopeKind = scopeKind(toScope),
            toTargetHash = anonymizeScopeTarget(toScope),
            cacheLayer = cacheLayer,
            cacheAgeMs = cacheAgeMs,
            clickedAtMonotonicMs = clickedAtMonotonicMs,
        )
        _records.update { existing ->
            (existing + record).takeLast(maxRecords)
        }
        return switchId
    }

    public fun recordSelectionVisible(switchId: String, atMonotonicMs: Long = monotonicClockMs()) {
        updateRecord(switchId) { rec ->
            if (rec.selectionVisibleMs != null) rec
            else rec.copy(selectionVisibleMs = (atMonotonicMs - rec.clickedAtMonotonicMs).coerceAtLeast(0L))
        }
    }

    public fun recordFirstContent(switchId: String, atMonotonicMs: Long = monotonicClockMs()) {
        updateRecord(switchId) { rec ->
            if (rec.firstContentMs != null) rec
            else rec.copy(firstContentMs = (atMonotonicMs - rec.clickedAtMonotonicMs).coerceAtLeast(0L))
        }
    }

    public fun recordInteractiveReady(switchId: String, atMonotonicMs: Long = monotonicClockMs()) {
        updateRecord(switchId) { rec ->
            if (rec.interactiveReadyMs != null) rec
            else rec.copy(interactiveReadyMs = (atMonotonicMs - rec.clickedAtMonotonicMs).coerceAtLeast(0L))
        }
    }

    public fun recordRemoteReady(
        switchId: String,
        reusedEvidenceAgeMs: Long? = null,
        atMonotonicMs: Long = monotonicClockMs(),
    ) {
        updateRecord(switchId) { rec ->
            if (rec.remoteReadyMs != null) rec
            else rec.copy(
                remoteReadyMs = (atMonotonicMs - rec.clickedAtMonotonicMs).coerceAtLeast(0L),
                reusedEvidenceAgeMs = reusedEvidenceAgeMs,
            )
        }
    }

    public fun recordLatestReady(switchId: String, atMonotonicMs: Long = monotonicClockMs()) {
        updateRecord(switchId) { rec ->
            if (rec.latestReadyMs != null) rec
            else rec.copy(latestReadyMs = (atMonotonicMs - rec.clickedAtMonotonicMs).coerceAtLeast(0L))
        }
    }

    public fun recordAuxiliaryCompleted(switchId: String, atMonotonicMs: Long = monotonicClockMs()) {
        updateRecord(switchId) { rec ->
            rec.copy(auxiliaryCompletedMs = (atMonotonicMs - rec.clickedAtMonotonicMs).coerceAtLeast(0L))
        }
    }

    public fun recordSpan(
        switchId: String,
        name: String,
        startedAtMonotonicMs: Long,
        endedAtMonotonicMs: Long = monotonicClockMs(),
        parallelGroup: String? = null,
        reuseMode: DeviceSwitchReuseMode = DeviceSwitchReuseMode.NEW,
        blocking: Boolean = false,
        cancelReason: String? = null,
        outcome: String = "ok",
    ) {
        updateRecord(switchId) { rec ->
            val startOffset = (startedAtMonotonicMs - rec.clickedAtMonotonicMs).coerceAtLeast(0L)
            val duration = (endedAtMonotonicMs - startedAtMonotonicMs).coerceAtLeast(0L)
            val span = DeviceSwitchSpan(
                name = name,
                startOffsetMs = startOffset,
                durationMs = duration,
                parallelGroup = parallelGroup,
                reuseMode = reuseMode,
                blocking = blocking,
                cancelReason = cancelReason,
                outcome = outcome,
            )
            rec.copy(spans = rec.spans + span)
        }
    }

    public fun incrementCounters(
        switchId: String,
        physicalRpcs: Int = 0,
        subscriptionReused: Int = 0,
        subscriptionCreated: Int = 0,
        coalescedHits: Int = 0,
        microCacheHits: Int = 0,
        staleDrops: Int = 0,
        wrongTargetBlocked: Int = 0,
    ) {
        updateRecord(switchId) { rec ->
            rec.copy(
                physicalRpcCount = rec.physicalRpcCount + physicalRpcs,
                subscriptionReusedCount = rec.subscriptionReusedCount + subscriptionReused,
                subscriptionCreatedCount = rec.subscriptionCreatedCount + subscriptionCreated,
                coalescedHitCount = rec.coalescedHitCount + coalescedHits,
                microCacheHitCount = rec.microCacheHitCount + microCacheHits,
                staleDropsCount = rec.staleDropsCount + staleDrops,
                wrongTargetBlockedCount = rec.wrongTargetBlockedCount + wrongTargetBlocked,
            )
        }
    }

    public fun markCancelled(switchId: String, reason: String) {
        updateRecord(switchId) { rec ->
            if (rec.cancelledReason != null) rec else rec.copy(cancelledReason = reason)
        }
    }

    public fun latestRecord(): DeviceSwitchTraceRecord? = _records.value.lastOrNull()

    public fun recordForId(switchId: String): DeviceSwitchTraceRecord? =
        _records.value.lastOrNull { it.switchId == switchId }

    public fun buildReport(recordsSubset: List<DeviceSwitchTraceRecord> = _records.value): DeviceSwitchBenchmarkReport {
        return DeviceSwitchBenchmarkReport(
            sampleCount = recordsSubset.size,
            selectionVisible = percentileSummary(recordsSubset) { it.selectionVisibleMs },
            firstContent = percentileSummary(recordsSubset) { it.firstContentMs },
            interactiveReady = percentileSummary(recordsSubset) { it.interactiveReadyMs },
            remoteReady = percentileSummary(recordsSubset) { it.remoteReadyMs },
            latestReady = percentileSummary(recordsSubset) { it.latestReadyMs },
            totalPhysicalRpcs = recordsSubset.sumOf { it.physicalRpcCount },
            totalSubscriptionReused = recordsSubset.sumOf { it.subscriptionReusedCount },
            totalSubscriptionCreated = recordsSubset.sumOf { it.subscriptionCreatedCount },
            totalStaleDrops = recordsSubset.sumOf { it.staleDropsCount },
            totalWrongTargetBlocked = recordsSubset.sumOf { it.wrongTargetBlockedCount },
        )
    }

    public fun clear() {
        _records.value = emptyList()
    }

    private fun updateRecord(
        switchId: String,
        transform: (DeviceSwitchTraceRecord) -> DeviceSwitchTraceRecord,
    ) {
        _records.update { list ->
            val idx = list.indexOfLast { it.switchId == switchId }
            if (idx < 0) return@update list
            list.toMutableList().apply { this[idx] = transform(this[idx]) }
        }
    }

    public companion object {
        public const val DEFAULT_MAX_RECORDS: Int = 64

        public fun scopeKind(scope: AgentsHostFilterScope): String = when (scope) {
            AgentsHostFilterScope.AllHosts -> "all"
            AgentsHostFilterScope.AntigravityCloud -> "cloud"
            is AgentsHostFilterScope.LocalHost -> "local"
        }

        public fun scopeHostKey(scope: AgentsHostFilterScope): String = when (scope) {
            AgentsHostFilterScope.AllHosts -> "all"
            AgentsHostFilterScope.AntigravityCloud -> "cloud"
            is AgentsHostFilterScope.LocalHost -> "host:${scope.id}"
        }

        public fun anonymizeScopeTarget(scope: AgentsHostFilterScope): String = when (scope) {
            AgentsHostFilterScope.AllHosts -> "scope#all"
            AgentsHostFilterScope.AntigravityCloud -> "scope#cloud"
            is AgentsHostFilterScope.LocalHost -> anonymizeIdentifier("host", scope.id)
        }

        public fun anonymizeIdentifier(prefix: String, raw: String): String {
            if (raw.isBlank()) return "$prefix#none"
            // Deterministic 32-bit FNV-1a hash — never exposes raw device names, UUIDs, or accounts.
            var hash = 0x811c9dc5u
            for (ch in raw) {
                hash = hash xor ch.code.toUInt()
                hash *= 0x01000193u
            }
            val hex = hash.toString(16).padStart(8, '0')
            return "$prefix#$hex"
        }

        private fun percentileSummary(
            records: List<DeviceSwitchTraceRecord>,
            selector: (DeviceSwitchTraceRecord) -> Long?,
        ): DeviceSwitchPercentileSummary {
            val paired = records.mapNotNull { rec ->
                selector(rec)?.let { value -> value to rec.switchId }
            }.sortedBy { it.first }
            if (paired.isEmpty()) {
                return DeviceSwitchPercentileSummary(0, null, null, null, null)
            }
            val p50Idx = ((paired.size - 1) * 0.50).toInt().coerceIn(0, paired.lastIndex)
            val p95Idx = ((paired.size - 1) * 0.95).toInt().coerceIn(0, paired.lastIndex)
            val worst = paired.last()
            return DeviceSwitchPercentileSummary(
                sampleCount = paired.size,
                p50Ms = paired[p50Idx].first,
                p95Ms = paired[p95Idx].first,
                worstMs = worst.first,
                worstSwitchId = worst.second,
            )
        }
    }
}
