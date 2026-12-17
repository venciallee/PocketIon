package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/**
 * Trigger classification for a launch or foreground resume session.
 */
public enum class LaunchResumeTrigger(public val label: String) {
    COLD_LAUNCH("cold_launch"),
    FOREGROUND_RESUME("foreground_resume"),
    BRIEF_ACTIVE("brief_active"),
    DEEP_LINK("deep_link"),
    MANUAL_RECONNECT("manual_reconnect"),
    NETWORK_RECOVERY("network_recovery");

    public companion object {
        public fun fromLabel(raw: String?): LaunchResumeTrigger =
            entries.firstOrNull { it.label.equals(raw?.trim(), ignoreCase = true) }
                ?: FOREGROUND_RESUME
    }
}

/**
 * One anonymized task span recorded inside a launch/resume timeline session.
 * Never holds raw hostnames, accounts, cookies, tokens, messages, or file paths.
 */
public data class LaunchResumeTaskSpan(
    public val taskId: String,
    public val parentId: String,
    public val attemptId: String,
    public val generation: Long,
    public val targetTag: String?,
    public val kind: String,
    public val blocking: Boolean,
    public val concurrency: Int = 1,
    public val queueMs: Long? = null,
    public val httpMs: Long? = null,
    public val retryCount: Int = 0,
    public val budgetMs: Long? = null,
    public val elapsedMs: Long,
    public val outcome: String,
    public val waitingOn: String? = null,
) {
    public fun formatCompact(): String = buildString {
        append("$taskId(parent=$parentId,att=$attemptId,gen=$generation")
        targetTag?.let { append(",t=$it") }
        append(") $kind")
        append(if (blocking) "[blk]" else "[bg]")
        if (concurrency > 1) append(" conc=$concurrency")
        append(" $outcome elapsed=${elapsedMs}ms")
        queueMs?.let { append(" q=${it}ms") }
        httpMs?.let { append(" http=${it}ms") }
        if (retryCount > 0) append(" retries=$retryCount")
        budgetMs?.let { append(" budget=${budgetMs}ms") }
        waitingOn?.takeIf { it.isNotBlank() }?.let { append(" wait=$it") }
    }
}

/**
 * Completion state for one auxiliary hydration domain (workspaces, projects, models, permissions, automations).
 */
public data class LaunchResumeHydrationEntry(
    public val domain: String,
    public val elapsedMs: Long,
    public val succeeded: Boolean,
    public val errorTag: String? = null,
) {
    public fun formatCompact(): String = buildString {
        append("$domain@${elapsedMs}ms:")
        append(if (succeeded) "ok" else (errorTag?.takeIf { it.isNotBlank() } ?: "err"))
    }
}

/**
 * Immutable privacy-safe snapshot of one launch or foreground-resume timeline.
 */
public data class LaunchResumeSessionSnapshot(
    public val sessionId: String,
    public val trigger: LaunchResumeTrigger,
    public val connectGeneration: Long,
    public val targetHostTag: String?,
    public val cacheState: String,
    public val clientOrigin: String,
    public val relayListSource: String,
    public val relayRegistrationStatus: String,
    public val targetVerificationSource: String,
    public val targetEvidenceAgeMs: Long?,
    public val connectedLatencySource: String,
    public val controlRttMs: Long?,
    public val targetRpcLatencyMs: Long?,
    public val businessSyncLatencyMs: Long?,
    public val handshakeTrace: String?,
    public val blockingDependency: String?,
    public val milestones: Map<String, Long>,
    public val platformBridgeOffsets: Map<String, Long>,
    public val tasks: List<LaunchResumeTaskSpan>,
    public val hydration: Map<String, LaunchResumeHydrationEntry>,
)

/**
 * Monotonic, privacy-safe launch & foreground-resume diagnostics timeline shared across
 * Shared KMP, Android, and iOS.
 *
 * Uses [TimeSource.Monotonic] internally so wall-clock jumps never corrupt elapsed timings.
 * Platform-side milestones (e.g. SwiftUI firstFrame / onlineVisible) are recorded via explicit
 * relative bridge offsets or upon arrival at the bridge boundary rather than subtracting
 * mismatched platform and KMP clock origins.
 */
public class LaunchResumeTimeline(
    private val clock: TimeSource = TimeSource.Monotonic,
    private val maxSessions: Int = DEFAULT_MAX_SESSIONS,
) {
    private data class ActiveSession(
        val sessionId: String,
        val trigger: LaunchResumeTrigger,
        val startMark: TimeMark,
        val connectGeneration: Long,
        val targetHostTag: String?,
        val cacheState: String = UNKNOWN,
        val clientOrigin: String = UNKNOWN,
        val relayListSource: String = UNKNOWN,
        val relayRegistrationStatus: String = UNKNOWN,
        val targetVerificationSource: String = UNKNOWN,
        val targetEvidenceAgeMs: Long? = null,
        val connectedLatencySource: String = UNKNOWN,
        val controlRttMs: Long? = null,
        val targetRpcLatencyMs: Long? = null,
        val businessSyncLatencyMs: Long? = null,
        val handshakeTrace: String? = null,
        val blockingDependency: String? = null,
        val milestones: Map<String, Long> = emptyMap(),
        val platformBridgeOffsets: Map<String, Long> = emptyMap(),
        val tasks: List<LaunchResumeTaskSpan> = emptyList(),
        val hydration: Map<String, LaunchResumeHydrationEntry> = emptyMap(),
    ) {
        fun toSnapshot(): LaunchResumeSessionSnapshot = LaunchResumeSessionSnapshot(
            sessionId = sessionId,
            trigger = trigger,
            connectGeneration = connectGeneration,
            targetHostTag = targetHostTag,
            cacheState = cacheState,
            clientOrigin = clientOrigin,
            relayListSource = relayListSource,
            relayRegistrationStatus = relayRegistrationStatus,
            targetVerificationSource = targetVerificationSource,
            targetEvidenceAgeMs = targetEvidenceAgeMs,
            connectedLatencySource = connectedLatencySource,
            controlRttMs = controlRttMs,
            targetRpcLatencyMs = targetRpcLatencyMs,
            businessSyncLatencyMs = businessSyncLatencyMs,
            handshakeTrace = handshakeTrace,
            blockingDependency = blockingDependency,
            milestones = milestones,
            platformBridgeOffsets = platformBridgeOffsets,
            tasks = tasks,
            hydration = hydration,
        )
    }

    private data class TimelineState(
        val nextLaunchSeq: Long = 1L,
        val nextResumeSeq: Long = 1L,
        val nextTaskSeq: Long = 1L,
        val sessions: List<ActiveSession> = emptyList(),
    )

    private val state = MutableStateFlow(TimelineState())

    /** Starts a fresh anonymized launch (`launch-<n>`) or resume (`resume-<n>`) timeline session. */
    public fun beginSession(
        trigger: LaunchResumeTrigger,
        connectGeneration: Long = 0L,
        targetHostId: String? = null,
        cacheState: String = UNKNOWN,
    ): String {
        val isLaunch = trigger == LaunchResumeTrigger.COLD_LAUNCH
        val targetTag = OperationDiagnosticTrace.anonymizeTag("h", targetHostId)
        val cleanCache = sanitizeToken(cacheState, fallback = UNKNOWN)
        val startMark = clock.markNow()
        val entryStage = if (isLaunch) STAGE_APP_ENTRY else STAGE_FOREGROUND
        var allocatedId = ""
        state.update { prev ->
            val seq = if (isLaunch) prev.nextLaunchSeq else prev.nextResumeSeq
            val id = if (isLaunch) "launch-$seq" else "resume-$seq"
            allocatedId = id
            val session = ActiveSession(
                sessionId = id,
                trigger = trigger,
                startMark = startMark,
                connectGeneration = connectGeneration,
                targetHostTag = targetTag,
                cacheState = cleanCache,
                milestones = mapOf(entryStage to 0L),
            )
            prev.copy(
                nextLaunchSeq = if (isLaunch) prev.nextLaunchSeq + 1L else prev.nextLaunchSeq,
                nextResumeSeq = if (isLaunch) prev.nextResumeSeq else prev.nextResumeSeq + 1L,
                sessions = (prev.sessions + session).takeLast(maxSessions),
            )
        }
        return allocatedId
    }

    /** Returns the active session ID if one has been started, or null. */
    public fun currentSessionId(): String? = state.value.sessions.lastOrNull()?.sessionId

    /** Allocates a fresh anonymized task ID (`t-<seq>`) correlated to the active launch/resume session. */
    public fun nextTaskId(): String {
        val prev = state.getAndUpdate { it.copy(nextTaskSeq = it.nextTaskSeq + 1L) }
        return "t-${prev.nextTaskSeq}"
    }

    /**
     * Marks a canonical milestone on the newest session (or a specific [sessionId] if provided).
     * First observation wins per milestone key so late/duplicate calls cannot rewrite earlier proof.
     *
     * If [platformRelativeOffsetMs] is supplied (e.g. from Swift's own monotonic clock relative to
     * Swift's entry mark), it is preserved separately under `platformBridgeOffsets` so KMP and
     * platform clock origins are never subtracted from each other.
     */
    public fun markMilestone(
        stage: String,
        sessionId: String? = null,
        connectGeneration: Long? = null,
        targetHostId: String? = null,
        platformRelativeOffsetMs: Long? = null,
    ) {
        if (stage !in ALLOWED_MILESTONES) return
        val targetTag = OperationDiagnosticTrace.anonymizeTag("h", targetHostId)
        state.update { prev ->
            val idx = findSessionIndex(prev.sessions, sessionId)
            if (idx < 0) return@update prev
            val current = prev.sessions[idx]
            if (connectGeneration != null && current.connectGeneration > 0L && connectGeneration < current.connectGeneration) {
                return@update prev
            }
            val elapsed = current.startMark.elapsedNow().inWholeMilliseconds.coerceAtLeast(0L)
            val nextMilestones = if (stage in current.milestones) {
                current.milestones
            } else {
                current.milestones + (stage to elapsed)
            }
            val nextPlatformOffsets = if (platformRelativeOffsetMs != null && stage !in current.platformBridgeOffsets) {
                current.platformBridgeOffsets + (stage to platformRelativeOffsetMs.coerceAtLeast(0L))
            } else {
                current.platformBridgeOffsets
            }
            val updated = current.copy(
                connectGeneration = maxOf(current.connectGeneration, connectGeneration ?: 0L),
                targetHostTag = current.targetHostTag ?: targetTag,
                milestones = nextMilestones,
                platformBridgeOffsets = nextPlatformOffsets,
            )
            prev.copy(sessions = prev.sessions.replaceAt(idx, updated))
        }
    }

    public fun recordClientReady(
        origin: String,
        sessionId: String? = null,
        connectGeneration: Long? = null,
    ) {
        val cleanOrigin = sanitizeToken(origin, fallback = UNKNOWN)
        state.update { prev ->
            val idx = findSessionIndex(prev.sessions, sessionId)
            if (idx < 0) return@update prev
            val current = prev.sessions[idx]
            val elapsed = current.startMark.elapsedNow().inWholeMilliseconds.coerceAtLeast(0L)
            val nextMilestones = if (STAGE_CLIENT_READY in current.milestones) {
                current.milestones
            } else {
                current.milestones + (STAGE_CLIENT_READY to elapsed)
            }
            val updated = current.copy(
                connectGeneration = maxOf(current.connectGeneration, connectGeneration ?: 0L),
                clientOrigin = cleanOrigin,
                milestones = nextMilestones,
            )
            prev.copy(sessions = prev.sessions.replaceAt(idx, updated))
        }
    }

    public fun recordRelayListed(
        source: String,
        registrationStatus: String,
        controlRttMs: Long? = null,
        targetHostId: String? = null,
        sessionId: String? = null,
        connectGeneration: Long? = null,
    ) {
        val cleanSource = sanitizeToken(source, fallback = UNKNOWN)
        val cleanReg = sanitizeToken(registrationStatus, fallback = UNKNOWN)
        val targetTag = OperationDiagnosticTrace.anonymizeTag("h", targetHostId)
        state.update { prev ->
            val idx = findSessionIndex(prev.sessions, sessionId)
            if (idx < 0) return@update prev
            val current = prev.sessions[idx]
            if (connectGeneration != null && current.connectGeneration > 0L && connectGeneration < current.connectGeneration) {
                return@update prev
            }
            val elapsed = current.startMark.elapsedNow().inWholeMilliseconds.coerceAtLeast(0L)
            val nextMilestones = if (STAGE_RELAY_LISTED in current.milestones) {
                current.milestones
            } else {
                current.milestones + (STAGE_RELAY_LISTED to elapsed)
            }
            val updated = current.copy(
                connectGeneration = maxOf(current.connectGeneration, connectGeneration ?: 0L),
                targetHostTag = targetTag ?: current.targetHostTag,
                relayListSource = cleanSource,
                relayRegistrationStatus = cleanReg,
                controlRttMs = controlRttMs?.takeIf { it > 0L } ?: current.controlRttMs,
                milestones = nextMilestones,
            )
            prev.copy(sessions = prev.sessions.replaceAt(idx, updated))
        }
    }

    public fun recordTargetVerified(
        source: String,
        targetHostId: String?,
        targetRpcLatencyMs: Long? = null,
        evidenceAgeMs: Long? = null,
        connectedLatencySource: String? = null,
        sessionId: String? = null,
        connectGeneration: Long? = null,
    ) {
        val cleanSource = sanitizeToken(source, fallback = UNKNOWN)
        val cleanLatencySource = sanitizeToken(
            connectedLatencySource ?: if (targetRpcLatencyMs != null && targetRpcLatencyMs > 0L) "target_rpc_rtt" else "fresh_evidence",
            fallback = UNKNOWN,
        )
        val targetTag = OperationDiagnosticTrace.anonymizeTag("h", targetHostId)
        state.update { prev ->
            val idx = findSessionIndex(prev.sessions, sessionId)
            if (idx < 0) return@update prev
            val current = prev.sessions[idx]
            if (connectGeneration != null && current.connectGeneration > 0L && connectGeneration < current.connectGeneration) {
                return@update prev
            }
            val elapsed = current.startMark.elapsedNow().inWholeMilliseconds.coerceAtLeast(0L)
            val nextMilestones = if (STAGE_TARGET_VERIFIED in current.milestones) {
                current.milestones
            } else {
                current.milestones + (STAGE_TARGET_VERIFIED to elapsed)
            }
            val updated = current.copy(
                connectGeneration = maxOf(current.connectGeneration, connectGeneration ?: 0L),
                targetHostTag = targetTag ?: current.targetHostTag,
                targetVerificationSource = cleanSource,
                targetEvidenceAgeMs = evidenceAgeMs?.coerceAtLeast(0L),
                targetRpcLatencyMs = targetRpcLatencyMs?.takeIf { it > 0L } ?: current.targetRpcLatencyMs,
                connectedLatencySource = cleanLatencySource,
                milestones = nextMilestones,
            )
            prev.copy(sessions = prev.sessions.replaceAt(idx, updated))
        }
    }

    public fun recordOnlinePublished(
        connectedLatencySource: String,
        handshakeTrace: String? = null,
        businessSyncLatencyMs: Long? = null,
        blockingDependency: String? = null,
        targetHostId: String? = null,
        sessionId: String? = null,
        connectGeneration: Long? = null,
    ) {
        val cleanLatencySource = sanitizeToken(connectedLatencySource, fallback = UNKNOWN)
        val cleanTrace = handshakeTrace?.trim()?.takeIf { it.isNotEmpty() }?.let { sanitizeTrace(it) }
        val cleanBlocker = blockingDependency?.trim()?.takeIf { it.isNotEmpty() }?.let { sanitizeToken(it, fallback = UNKNOWN) }
        val targetTag = OperationDiagnosticTrace.anonymizeTag("h", targetHostId)
        state.update { prev ->
            val idx = findSessionIndex(prev.sessions, sessionId)
            if (idx < 0) return@update prev
            val current = prev.sessions[idx]
            if (connectGeneration != null && current.connectGeneration > 0L && connectGeneration < current.connectGeneration) {
                return@update prev
            }
            val elapsed = current.startMark.elapsedNow().inWholeMilliseconds.coerceAtLeast(0L)
            val nextMilestones = if (STAGE_ONLINE_PUBLISHED in current.milestones) {
                current.milestones
            } else {
                current.milestones + (STAGE_ONLINE_PUBLISHED to elapsed)
            }
            val updated = current.copy(
                connectGeneration = maxOf(current.connectGeneration, connectGeneration ?: 0L),
                targetHostTag = targetTag ?: current.targetHostTag,
                connectedLatencySource = cleanLatencySource,
                businessSyncLatencyMs = businessSyncLatencyMs?.takeIf { it >= 0L } ?: current.businessSyncLatencyMs,
                handshakeTrace = cleanTrace ?: current.handshakeTrace,
                blockingDependency = cleanBlocker ?: current.blockingDependency,
                milestones = nextMilestones,
            )
            prev.copy(sessions = prev.sessions.replaceAt(idx, updated))
        }
    }

    public fun recordHandshakeTrace(
        trace: String,
        blockingDependency: String? = null,
        sessionId: String? = null,
    ) {
        val cleanTrace = sanitizeTrace(trace)
        val cleanBlocker = blockingDependency?.trim()?.takeIf { it.isNotEmpty() }?.let { sanitizeToken(it, fallback = UNKNOWN) }
        state.update { prev ->
            val idx = findSessionIndex(prev.sessions, sessionId)
            if (idx < 0) return@update prev
            val current = prev.sessions[idx]
            val updated = current.copy(
                handshakeTrace = cleanTrace,
                blockingDependency = cleanBlocker ?: current.blockingDependency,
            )
            prev.copy(sessions = prev.sessions.replaceAt(idx, updated))
        }
    }

    public fun recordTaskSpan(
        span: LaunchResumeTaskSpan,
        sessionId: String? = null,
    ) {
        state.update { prev ->
            val idx = findSessionIndex(prev.sessions, sessionId)
            if (idx < 0) return@update prev
            val current = prev.sessions[idx]
            val updated = current.copy(
                tasks = (current.tasks + span).takeLast(MAX_TASKS_PER_SESSION),
            )
            prev.copy(sessions = prev.sessions.replaceAt(idx, updated))
        }
    }

    public fun recordHydrationDone(
        domain: String,
        succeeded: Boolean,
        errorTag: String? = null,
        sessionId: String? = null,
    ) {
        val cleanDomain = sanitizeToken(domain, fallback = "aux")
        val cleanErr = errorTag?.trim()?.takeIf { it.isNotEmpty() }?.let { sanitizeToken(it, fallback = "err") }
        state.update { prev ->
            val idx = findSessionIndex(prev.sessions, sessionId)
            if (idx < 0) return@update prev
            val current = prev.sessions[idx]
            val elapsed = current.startMark.elapsedNow().inWholeMilliseconds.coerceAtLeast(0L)
            val entry = LaunchResumeHydrationEntry(
                domain = cleanDomain,
                elapsedMs = elapsed,
                succeeded = succeeded,
                errorTag = cleanErr,
            )
            val updated = current.copy(
                hydration = current.hydration + (cleanDomain to entry),
            )
            prev.copy(sessions = prev.sessions.replaceAt(idx, updated))
        }
    }

    public fun snapshots(): List<LaunchResumeSessionSnapshot> =
        state.value.sessions.map { it.toSnapshot() }

    public fun latestSnapshot(): LaunchResumeSessionSnapshot? =
        state.value.sessions.lastOrNull()?.toSnapshot()

    public fun resetForTesting() {
        state.value = TimelineState()
    }

    public fun formatReportLines(maxRecentSessions: Int = 3): List<String> {
        val sessions = state.value.sessions.takeLast(maxRecentSessions).asReversed()
        if (sessions.isEmpty()) return emptyList()
        return buildList {
            for (s in sessions) {
                val ageMs = s.startMark.elapsedNow().inWholeMilliseconds.coerceAtLeast(0L)
                val targetLabel = s.targetHostTag ?: UNKNOWN
                add(
                    "Launch/Resume ${s.sessionId} [${s.trigger.label}] age=${ageMs}ms gen=${s.connectGeneration} " +
                        "target=$targetLabel cache=${s.cacheState} client=${s.clientOrigin} " +
                        "relay=${s.relayListSource}/${s.relayRegistrationStatus}",
                )
                val verifyAge = s.targetEvidenceAgeMs?.let { "${it}ms" } ?: UNKNOWN
                val ctrlRtt = s.controlRttMs?.let { "${it}ms" } ?: UNKNOWN
                val targetRtt = s.targetRpcLatencyMs?.let { "${it}ms" } ?: UNKNOWN
                val syncMs = s.businessSyncLatencyMs?.let { "${it}ms" } ?: UNKNOWN
                val blocker = s.blockingDependency ?: "none"
                add(
                    "  Verify: src=${s.targetVerificationSource} evAge=$verifyAge " +
                        "connectedSrc=${s.connectedLatencySource} | " +
                        "ctrlRtt=$ctrlRtt targetRtt=$targetRtt bizSync=$syncMs blocker=$blocker",
                )
                val milestoneLine = ORDERED_REPORT_MILESTONES.joinToString(" ") { key ->
                    val v = s.milestones[key]?.let { "${it}ms" } ?: UNKNOWN
                    val bridgeNote = s.platformBridgeOffsets[key]?.let { "(ui+${it}ms)" } ?: ""
                    "$key=$v$bridgeNote"
                }
                add("  Milestones (+ms): $milestoneLine")
                if (s.hydration.isNotEmpty()) {
                    val hyd = s.hydration.values.joinToString(" ") { it.formatCompact() }
                    add("  HydrationDone: $hyd")
                }
                s.handshakeTrace?.takeIf { it.isNotBlank() }?.let { trace ->
                    add("  HandshakeTrace: $trace")
                }
                if (s.tasks.isNotEmpty()) {
                    add("  Tasks (${s.tasks.size}):")
                    for (task in s.tasks.takeLast(8)) {
                        add("    ${task.formatCompact()}")
                    }
                }
            }
        }
    }

    private fun findSessionIndex(sessions: List<ActiveSession>, sessionId: String?): Int {
        if (sessions.isEmpty()) return -1
        if (sessionId.isNullOrBlank()) return sessions.lastIndex
        return sessions.indexOfLast { it.sessionId == sessionId }
    }

    private fun <T> List<T>.replaceAt(index: Int, value: T): List<T> {
        val copy = toMutableList()
        copy[index] = value
        return copy
    }

    public companion object {
        public const val DEFAULT_MAX_SESSIONS: Int = 6
        public const val MAX_TASKS_PER_SESSION: Int = 24
        public const val UNKNOWN: String = "unknown"

        public const val STAGE_APP_ENTRY: String = "appEntry"
        public const val STAGE_FOREGROUND: String = "foreground"
        public const val STAGE_FIRST_FRAME: String = "firstFrame"
        public const val STAGE_FIRST_CONTENT: String = "firstContent"
        public const val STAGE_INTERACTIVE: String = "interactive"
        public const val STAGE_CREDENTIALS_READY: String = "credentialsReady"
        public const val STAGE_CLIENT_READY: String = "clientReady"
        public const val STAGE_RELAY_LISTED: String = "relayListed"
        public const val STAGE_TARGET_VERIFIED: String = "targetVerified"
        public const val STAGE_ONLINE_PUBLISHED: String = "onlinePublished"
        public const val STAGE_ONLINE_VISIBLE: String = "onlineVisible"
        public const val STAGE_SUMMARY_FIRST_FRAME: String = "summaryFirstFrame"
        public const val STAGE_CHAT_FIRST_CONTENT: String = "chatFirstContent"
        public const val STAGE_LATEST_READY: String = "latestReady"

        public val ALLOWED_MILESTONES: Set<String> = setOf(
            STAGE_APP_ENTRY,
            STAGE_FOREGROUND,
            STAGE_FIRST_FRAME,
            STAGE_FIRST_CONTENT,
            STAGE_INTERACTIVE,
            STAGE_CREDENTIALS_READY,
            STAGE_CLIENT_READY,
            STAGE_RELAY_LISTED,
            STAGE_TARGET_VERIFIED,
            STAGE_ONLINE_PUBLISHED,
            STAGE_ONLINE_VISIBLE,
            STAGE_SUMMARY_FIRST_FRAME,
            STAGE_CHAT_FIRST_CONTENT,
            STAGE_LATEST_READY,
        )

        private val ORDERED_REPORT_MILESTONES: List<String> = listOf(
            STAGE_APP_ENTRY,
            STAGE_FOREGROUND,
            STAGE_FIRST_FRAME,
            STAGE_FIRST_CONTENT,
            STAGE_INTERACTIVE,
            STAGE_CREDENTIALS_READY,
            STAGE_CLIENT_READY,
            STAGE_RELAY_LISTED,
            STAGE_TARGET_VERIFIED,
            STAGE_ONLINE_PUBLISHED,
            STAGE_ONLINE_VISIBLE,
            STAGE_SUMMARY_FIRST_FRAME,
            STAGE_CHAT_FIRST_CONTENT,
            STAGE_LATEST_READY,
        )

        private fun sanitizeToken(raw: String, fallback: String): String {
            val cleaned = raw.trim()
                .replace(Regex("[^A-Za-z0-9._:/-]"), "_")
                .take(48)
            return cleaned.ifEmpty { fallback }
        }

        private fun sanitizeTrace(raw: String): String {
            val singleLine = raw.replace('\n', ' ').replace('\r', ' ').trim()
            val redacted = singleLine
                .replace(Regex("(?i)(cookie|authorization|x-codeium-csrf-token|sapisidhash)\\s*[:=]\\s*[^,;\\s]+"), "$1=[redacted]")
                .replace(Regex("(?i)(SAPISID|SID|HSID|SSID|APISID|SIDCC|__Secure-[^=\\s]+)=[^;\\s]+"), "$1=[redacted]")
                .replace(Regex("AIza[0-9A-Za-z_\\-]{20,}"), "[api-key-redacted]")
                .replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._\\-]+"), "Bearer [redacted]")
            return redacted.take(260)
        }
    }
}
