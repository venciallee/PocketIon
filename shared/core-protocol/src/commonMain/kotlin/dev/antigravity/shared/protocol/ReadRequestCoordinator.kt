package dev.antigravity.shared.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.max
import kotlin.math.min
import kotlin.time.TimeSource

/**
 * Priority lanes for coordinated read requests. Lower [rank] means higher priority.
 * When a higher-priority caller joins a compatible lower-priority in-flight read, the shared
 * task's effective priority is promoted to the higher lane.
 */
public enum class ReadRequestPriority(public val rank: Int) {
    P0_INTERACTIVE(0),
    P1_ACTIVE_CHAT(1),
    P2_ESSENTIAL_SYNC(2),
    P3_PRELOAD(3),
    P4_BACKGROUND(4),
}

/**
 * Freshness & probe strength hierarchy. Higher [rank] is strictly stronger.
 *
 * Compatibility rule: a caller may only join an in-flight task when
 * `inFlight.strength.rank >= caller.strength.rank`, ensuring stronger reads or E2E probes
 * never downgrade to weaker cached or background reads.
 */
public enum class ReadRequestStrength(public val rank: Int) {
    WEAK_BACKGROUND(0),
    STANDARD(1),
    FORCE_REFRESH(2),
    STRONG_PROBE(3),
}

/** Standard last-consumer departure grace windows (half-open `[0, graceMs)`). */
public enum class LastConsumerGracePolicy(public val graceMs: Long) {
    IMMEDIATE_CANCEL(0L),
    SHORT_300MS(300L),
    MEDIUM_500MS(500L),
    LONG_1000MS(1_000L),
}

/** Data invalidation reasons that advance revision counters and purge stale read reuse. */
public enum class ReadInvalidationReason(
    public val cancelsInFlightImmediately: Boolean = false,
) {
    NEW_MESSAGE,
    SAME_STEP_CONTENT_CHANGE,
    REVERT,
    WRITE_ACK,
    PERMISSION_CHANGE,
    CONVERSATION_RERUN,
    HOST_RESET,
    MANUAL_FORCE_REFRESH,
    ACCOUNT_SWITCH(cancelsInFlightImmediately = true),
    APP_SUSPEND(cancelsInFlightImmediately = true),
}

/** How a coordinated read call was satisfied. */
public enum class ReadHitKind {
    DISPATCHED_FRESH,
    IN_FLIGHT_COALESCED,
    GRACE_REJOIN,
    COMPLETED_CACHE,
    BYPASSED_UNLISTED_OR_DISABLED,
}

/** Result wrapper exposing both the decoded value and how it was obtained. */
public data class ReadExecutionOutcome<T>(
    public val value: T,
    public val hitKind: ReadHitKind,
    public val taskId: Long?,
)

/** Thrown only to the individual waiter whose own deadline expired without cancelling peer waiters. */
public class ReadWaiterTimeoutException(
    public val deadlineMs: Long,
    public val method: String,
) : Exception("Read waiter timed out after ${deadlineMs}ms [$method]")

/** Recommended monotonic completed-result TTLs (half-open `0 <= now - completedAt < ttlMs`). */
public object ReadTtlPolicy {
    public const val RUNNING_LATEST_MS: Long = 250L
    public const val COMPLETED_LATEST_MS: Long = 5_000L
    public const val SUMMARIES_MS: Long = 750L
    public const val RELAY_LIST_MS: Long = 2_000L
    public const val WORKSPACES_MS: Long = ConnectionPowerPolicy.WORKSPACE_INFOS_MICRO_CACHE_TTL_MS
    public const val PROJECTS_LIST_MS: Long = 20_000L
    public const val PROJECTS_DETAIL_MS: Long = 45_000L
    public const val MODELS_MS: Long = 120_000L
    public const val USER_CONFIG_MS: Long = ConnectionPowerPolicy.LOW_VOLATILITY_METADATA_MICRO_CACHE_TTL_MS
    public const val SWARM_ACTIVE_MS: Long = 8_000L
    public const val SWARM_SETTLED_MS: Long = 60_000L
    public const val STRONG_PROBE_MS: Long = 0L

    /** Default TTL for a whitelisted read-only RPC method when completed-result reuse is enabled. */
    public fun defaultTtlMsForMethod(
        method: String,
        isRunningConversation: Boolean = false,
    ): Long = when (method) {
        "ListInstances" -> RELAY_LIST_MS
        "GetAllCascadeTrajectories" -> SUMMARIES_MS
        "GetWorkspaceInfos", "GetWorkingDirectories", "GetStandaloneDir" -> WORKSPACES_MS
        // The store keeps the branches and knows how old they are. When it asks, the computer has to answer.
        "GetRepoInfos" -> 0L
        "GetSidecars", "GetSidecarEvents" -> PROJECTS_LIST_MS
        "GetSwarmOverview",
        "ListSwarmMembers",
        "ListSwarmMessages",
        -> if (isRunningConversation) SWARM_ACTIVE_MS else SWARM_SETTLED_MS
        "ListProjects" -> PROJECTS_LIST_MS
        "ReadProject" -> PROJECTS_DETAIL_MS
        "GetCascadeModelConfigs",
        "GetCascadeModelConfigData",
        "GetAvailableModels",
        "GetCommandModelConfigs",
        -> MODELS_MS
        "GetPermissionSettings",
        "GetUserStatus",
        "RetrieveUserQuotaSummary",
        "JetboxReadUserConfig",
        "GetUnleashData",
        "GetAllPlugins",
        "GetAllCustomAgentConfigs",
        "GetSlashCommands",
        "GetAllSkills",
        "GetAllWorkflows",
        "ListMcpPrompts",
        -> USER_CONFIG_MS
        "GetCascadeTrajectorySteps",
        "GetCascadeTrajectory",
        "StreamAgentStateUpdates(boundedPage)",
        "FetchBoundedHistoryPage",
        -> if (isRunningConversation) RUNNING_LATEST_MS else COMPLETED_LATEST_MS
        else -> 0L
    }
}

/**
 * Strict read/write split policy.
 *
 * Only methods explicitly present in [WHITELISTED_READ_ONLY_METHODS] may coalesce or reuse
 * completed results. All mutating writes (`SendUserCascadeMessage`, `HandleCascadeUserInteraction`,
 * `CancelCascadeInvocation`, `Delete*`, `StartCascade`, `Create*`, `Rename*`, etc.) are strictly
 * excluded and always execute independently.
 */
public object ReadRequestPolicy {
    public const val RELAY_LIST_INSTANCES_METHOD: String = "ListInstances"

    public val WHITELISTED_READ_ONLY_METHODS: Set<String> = setOf(
        RELAY_LIST_INSTANCES_METHOD,
        "GetAllCascadeTrajectories",
        "GetCascadeTrajectorySteps",
        "GetCascadeTrajectory",
        "GetConversation",
        "ListConversations",
        "GetConversationMetadata",
        "ListAvailableResources",
        "GetLocalUserInfo",
        "StatUri",
        "GetWorkspaceInfos",
        "GetWorkingDirectories",
        "GetRepoInfos",
        "GetStandaloneDir",
        "GetSwarmOverview",
        "ListSwarmMembers",
        "ListSwarmMessages",
        "ListProjects",
        "ReadProject",
        "GetCascadeModelConfigs",
        "GetCascadeModelConfigData",
        "GetAvailableModels",
        "GetCommandModelConfigs",
        "GetUserStatus",
        "RetrieveUserQuotaSummary",
        "GetPermissionSettings",
        "JetboxReadUserConfig",
        "GetUnleashData",
        "GetAllPlugins",
        "GetAllCustomAgentConfigs",
        "GetSlashCommands",
        "GetAllSkills",
        "GetAllWorkflows",
        "ListMcpPrompts",
        "GetSidecars",
        "GetSidecarEvents",
        "ListTriggers",
        "GetTriggerOptions",
        "SearchFiles",
        "SearchWorkspaceFiles",
        "ReadDir",
        "ReadFile",
        "ReadArtifactFile",
        "GetArtifactSnapshots",
        "GetRevisionArtifact",
        "StreamAgentStateUpdates(boundedPage)",
        "FetchBoundedHistoryPage",
    )

    public val EXPLICIT_WRITE_METHODS: Set<String> = setOf(
        "SendUserCascadeMessage",
        "HandleCascadeUserInteraction",
        "CancelCascadeInvocation",
        "StartCascade",
        "DeleteCascadeTrajectory",
        "RenameCascadeTrajectory",
        "RevertToCascadeStep",
        "CreateProject",
        "DeleteProject",
        "RenameProject",
        "UpdateProject",
        "CreateTrigger",
        "DeleteTrigger",
        "UpdateTrigger",
        "RunTrigger",
        "ManageSidecar",
        "DeleteWorkflow",
        "JetboxWriteState",
        "UpdatePermissionSettings",
    )

    public fun isWhitelistedReadOnlyMethod(method: String): Boolean =
        method in WHITELISTED_READ_ONLY_METHODS && method !in EXPLICIT_WRITE_METHODS

    public fun isMutatingWriteMethod(method: String): Boolean =
        method in EXPLICIT_WRITE_METHODS || method !in WHITELISTED_READ_ONLY_METHODS
}

/**
 * Binary-safe canonical request parameter container.
 *
 * Stores exact immutable bytes for collision-proof equality and computes a SHA-256 fingerprint
 * without ever UTF-8 stringifying arbitrary Protobuf binaries. [toString] emits only content type,
 * byte length, and hash prefix so tokens, messages, and attachments never leak into logs.
 */
public class CanonicalRequestParams private constructor(
    private val rawBytes: ByteArray,
    public val contentType: String,
    public val sha256Hex: String,
) {
    public val byteLength: Int
        get() = rawBytes.size

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CanonicalRequestParams) return false
        return contentType == other.contentType &&
            rawBytes.size == other.rawBytes.size &&
            sha256Hex == other.sha256Hex &&
            rawBytes.contentEquals(other.rawBytes)
    }

    override fun hashCode(): Int {
        var result = contentType.hashCode()
        result = 31 * result + rawBytes.size
        result = 31 * result + sha256Hex.hashCode()
        return result
    }

    override fun toString(): String =
        "CanonicalRequestParams(ct=$contentType,len=${rawBytes.size},sha=${sha256Hex.take(16)})"

    public companion object {
        private val canonicalJsonParser = Json { ignoreUnknownKeys = true }

        /** Creates binary-safe params directly from Protobuf wire bytes (never UTF-8 decoded). */
        public fun fromProtobuf(
            bytes: ByteArray,
            contentType: String = "application/proto",
        ): CanonicalRequestParams {
            val copy = bytes.copyOf()
            return CanonicalRequestParams(
                rawBytes = copy,
                contentType = contentType.trim().lowercase(),
                sha256Hex = sha256Hex(copy),
            )
        }

        /**
         * Creates binary-safe params from wire payload bytes.
         * - Binary / Protobuf payloads preserve exact bytes without UTF-8 conversion.
         * - JSON payloads are key-sorted canonically when valid JSON, otherwise kept as exact bytes.
         */
        public fun fromBytes(
            bytes: ByteArray,
            contentType: String,
        ): CanonicalRequestParams {
            val normalizedCt = contentType.trim().lowercase()
            if (normalizedCt.contains("json") && bytes.isNotEmpty()) {
                val canonicalBytes = runCatching {
                    val parsed = canonicalJsonParser.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true))
                    canonicalizeJsonElement(parsed).toString().encodeToByteArray()
                }.getOrNull()
                if (canonicalBytes != null) {
                    return CanonicalRequestParams(
                        rawBytes = canonicalBytes,
                        contentType = normalizedCt,
                        sha256Hex = sha256Hex(canonicalBytes),
                    )
                }
            }
            val copy = bytes.copyOf()
            return CanonicalRequestParams(
                rawBytes = copy,
                contentType = normalizedCt,
                sha256Hex = sha256Hex(copy),
            )
        }

        /** Creates canonical key-sorted JSON params. */
        public fun fromJson(
            element: JsonElement,
            contentType: String = "application/json",
        ): CanonicalRequestParams {
            val canonicalBytes = canonicalizeJsonElement(element).toString().encodeToByteArray()
            return CanonicalRequestParams(
                rawBytes = canonicalBytes,
                contentType = contentType.trim().lowercase(),
                sha256Hex = sha256Hex(canonicalBytes),
            )
        }

        /** Creates canonical key-sorted parameter bytes from string key/value pairs. */
        public fun fromKeyValues(
            values: Map<String, String?>,
            contentType: String = "application/x-canonical-kv",
        ): CanonicalRequestParams {
            val obj = JsonObject(
                values.entries
                    .sortedBy { it.key }
                    .associate { (k, v) -> k to JsonPrimitive(v) },
            )
            return fromJson(obj, contentType = contentType)
        }

        public fun empty(contentType: String = "application/json"): CanonicalRequestParams =
            fromProtobuf(ByteArray(0), contentType = contentType)

        private fun canonicalizeJsonElement(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> JsonObject(
                element.entries
                    .sortedBy { it.key }
                    .associate { (k, v) -> k to canonicalizeJsonElement(v) },
            )
            is JsonArray -> JsonArray(element.map { canonicalizeJsonElement(it) })
            is JsonPrimitive -> element
        }

        /** Pure-Kotlin SHA-256 hex digest (FIPS 180-4) for binary-safe parameter and secret hashing. */
        internal fun sha256Hex(data: ByteArray): String {
            val k = intArrayOf(
                0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(),
                0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
                0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3,
                0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
                0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc,
                0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
                0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(),
                0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
                0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
                0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
                0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(),
                0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
                0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5,
                0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
                0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(),
                0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
            )
            var h0 = 0x6a09e667
            var h1 = 0xbb67ae85.toInt()
            var h2 = 0x3c6ef372
            var h3 = 0xa54ff53a.toInt()
            var h4 = 0x510e527f
            var h5 = 0x9b05688c.toInt()
            var h6 = 0x1f83d9ab
            var h7 = 0x5be0cd19

            val bitLen = data.size.toLong() * 8L
            val paddedLen = ((data.size + 9 + 63) / 64) * 64
            val padded = ByteArray(paddedLen)
            data.copyInto(padded, 0, 0, data.size)
            padded[data.size] = 0x80.toByte()
            for (i in 0 until 8) {
                padded[paddedLen - 1 - i] = ((bitLen ushr (i * 8)) and 0xFFL).toByte()
            }

            val w = IntArray(64)
            var offset = 0
            while (offset < paddedLen) {
                for (i in 0 until 16) {
                    val b = offset + i * 4
                    w[i] = ((padded[b].toInt() and 0xFF) shl 24) or
                        ((padded[b + 1].toInt() and 0xFF) shl 16) or
                        ((padded[b + 2].toInt() and 0xFF) shl 8) or
                        (padded[b + 3].toInt() and 0xFF)
                }
                for (i in 16 until 64) {
                    val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
                    val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
                    w[i] = w[i - 16] + s0 + w[i - 7] + s1
                }
                var a = h0
                var b = h1
                var c = h2
                var d = h3
                var e = h4
                var f = h5
                var g = h6
                var h = h7
                for (i in 0 until 64) {
                    val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
                    val ch = (e and f) xor (e.inv() and g)
                    val temp1 = h + s1 + ch + k[i] + w[i]
                    val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
                    val maj = (a and b) xor (a and c) xor (b and c)
                    val temp2 = s0 + maj

                    h = g
                    g = f
                    f = e
                    e = d + temp1
                    d = c
                    c = b
                    b = a
                    a = temp1 + temp2
                }
                h0 += a
                h1 += b
                h2 += c
                h3 += d
                h4 += e
                h5 += f
                h6 += g
                h7 += h
                offset += 64
            }

            val out = intArrayOf(h0, h1, h2, h3, h4, h5, h6, h7)
            val hexChars = "0123456789abcdef"
            val sb = StringBuilder(64)
            for (word in out) {
                for (shift in 28 downTo 0 step 4) {
                    sb.append(hexChars[(word ushr shift) and 0xF])
                }
            }
            return sb.toString()
        }
    }
}

/**
 * Completed-result cache identity key (excludes `connectionGeneration` so valid results survive
 * benign socket reuse within TTL unless explicitly invalidated by revision/reset/account switch).
 */
public data class ReadCompletedCacheKey(
    public val accountContextHash: String,
    public val channel: String,
    public val targetHostId: String,
    public val resourceId: String,
    public val method: String,
    public val params: CanonicalRequestParams,
    public val responseFormat: String,
    public val fieldsSignature: String,
    public val protocolCapabilitySignature: String,
)

/**
 * In-flight single-flight identity key (includes `connectionGeneration` so callers on a new
 * transport generation never join an in-flight read pinned to a retired socket generation).
 */
public data class ReadInFlightKey(
    public val completedCacheKey: ReadCompletedCacheKey,
    public val connectionGeneration: Long,
)

/**
 * Canonical identity key for any read RPC.
 * Never holds raw tokens, session cookies, message text, or attachment payloads.
 */
public data class ReadRequestKey(
    public val accountContextHash: String,
    public val channel: String,
    public val targetHostId: String,
    public val resourceId: String = "",
    public val method: String,
    public val params: CanonicalRequestParams = CanonicalRequestParams.empty(),
    public val responseFormat: String = "application/json",
    public val fieldsSignature: String = "",
    public val protocolCapabilitySignature: String = "",
    public val connectionGeneration: Long = 0L,
) {
    public val completedCacheKey: ReadCompletedCacheKey
        get() = ReadCompletedCacheKey(
            accountContextHash = accountContextHash,
            channel = channel,
            targetHostId = targetHostId,
            resourceId = resourceId,
            method = method,
            params = params,
            responseFormat = responseFormat,
            fieldsSignature = fieldsSignature,
            protocolCapabilitySignature = protocolCapabilitySignature,
        )

    public val inFlightKey: ReadInFlightKey
        get() = ReadInFlightKey(
            completedCacheKey = completedCacheKey,
            connectionGeneration = connectionGeneration,
        )

    /** Privacy-safe anonymized tag for diagnostics and logs. */
    public fun anonymizedTag(): String {
        val hostTag = OperationDiagnosticTrace.anonymizeTag("h", targetHostId) ?: "h#none"
        val resTag = OperationDiagnosticTrace.anonymizeTag("r", resourceId.takeIf { it.isNotEmpty() }) ?: "r#none"
        return "$channel/$method $hostTag $resTag gen=$connectionGeneration sha=${params.sha256Hex.take(10)}"
    }

    public companion object {
        /** Deterministically hashes auth/account context without ever storing raw credentials. */
        public fun hashAccountContext(
            accountId: String?,
            authUser: String? = null,
            credentialFingerprintSeed: String? = null,
        ): String {
            val material = buildString {
                append(accountId?.trim().orEmpty())
                append('|')
                append(authUser?.trim().orEmpty())
                append('|')
                append(credentialFingerprintSeed?.trim().orEmpty())
            }
            return "acct#${CanonicalRequestParams.sha256Hex(material.encodeToByteArray()).take(16)}"
        }
    }
}

/** Per-caller options governing TTL, strength, deadline, priority, and departure grace behavior. */
public data class ReadExecutionOptions(
    public val ttlMs: Long = 0L,
    public val priority: ReadRequestPriority = ReadRequestPriority.P1_ACTIVE_CHAT,
    public val strength: ReadRequestStrength = ReadRequestStrength.STANDARD,
    public val waiterDeadlineMs: Long? = null,
    public val graceMs: Long = LastConsumerGracePolicy.SHORT_300MS.graceMs,
    public val estimatedResponseBytes: Long = 0L,
    public val isHeavyResponse: Boolean = false,
    public val isSevereCongestion: Boolean = false,
    public val onPriorityPromoted: ((ReadRequestPriority) -> Unit)? = null,
) {
    public val allowsCompletedCacheRead: Boolean
        get() = ttlMs > 0L &&
            strength != ReadRequestStrength.FORCE_REFRESH &&
            strength != ReadRequestStrength.STRONG_PROBE

    public val allowsCompletedCacheWrite: Boolean
        get() = ttlMs > 0L && strength != ReadRequestStrength.STRONG_PROBE
}

/** Half-open integer step interval `[startInclusive, endExclusive)`. */
public data class StepInterval(
    public val startInclusive: Int,
    public val endExclusive: Int,
) {
    init {
        require(startInclusive >= 0) { "startInclusive must be >= 0 (was $startInclusive)" }
        require(endExclusive > startInclusive) {
            "StepInterval must be non-empty: [$startInclusive, $endExclusive)"
        }
    }

    public val length: Int
        get() = endExclusive - startInclusive

    public fun intersects(other: StepInterval): Boolean =
        startInclusive < other.endExclusive && other.startInclusive < endExclusive

    public fun intersection(other: StepInterval): StepInterval? {
        val s = max(startInclusive, other.startInclusive)
        val e = min(endExclusive, other.endExclusive)
        return if (s < e) StepInterval(s, e) else null
    }

    /** Subtracts a list of [covered] intervals from `this`, returning sorted disjoint uncovered deltas. */
    public fun subtract(covered: List<StepInterval>): List<StepInterval> {
        if (covered.isEmpty()) return listOf(this)
        val merged = mergeDisjointOrAdjacent(covered)
        val missing = mutableListOf<StepInterval>()
        var cursor = startInclusive
        for (c in merged) {
            if (c.endExclusive <= cursor) continue
            if (c.startInclusive >= endExclusive) break
            if (c.startInclusive > cursor) {
                missing.add(StepInterval(cursor, min(c.startInclusive, endExclusive)))
            }
            cursor = max(cursor, c.endExclusive)
            if (cursor >= endExclusive) break
        }
        if (cursor < endExclusive) {
            missing.add(StepInterval(cursor, endExclusive))
        }
        return missing
    }

    public companion object {
        public fun mergeDisjointOrAdjacent(intervals: List<StepInterval>): List<StepInterval> {
            if (intervals.size <= 1) return intervals
            val sorted = intervals.sortedWith(compareBy<StepInterval> { it.startInclusive }.thenBy { it.endExclusive })
            val merged = mutableListOf<StepInterval>()
            var current = sorted.first()
            for (i in 1 until sorted.size) {
                val next = sorted[i]
                if (next.startInclusive <= current.endExclusive) {
                    current = StepInterval(current.startInclusive, max(current.endExclusive, next.endExclusive))
                } else {
                    merged.add(current)
                    current = next
                }
            }
            merged.add(current)
            return merged
        }
    }
}

/** Scope key isolating cached and in-flight step ranges by account, host, resource, format, and capability. */
public data class StepRangeScopeKey(
    public val accountContextHash: String,
    public val channel: String,
    public val targetHostId: String,
    public val resourceId: String,
    public val method: String = "GetCascadeTrajectorySteps",
    public val responseFormat: String = "application/proto",
    public val fieldsSignature: String = "",
    public val protocolCapabilitySignature: String = "",
    public val connectionGeneration: Long = 0L,
) {
    internal data class CompletedScopeKey(
        val accountContextHash: String,
        val channel: String,
        val targetHostId: String,
        val resourceId: String,
        val method: String,
        val responseFormat: String,
        val fieldsSignature: String,
        val protocolCapabilitySignature: String,
    )

    internal val completedScopeKey: CompletedScopeKey
        get() = CompletedScopeKey(
            accountContextHash = accountContextHash,
            channel = channel,
            targetHostId = targetHostId,
            resourceId = resourceId,
            method = method,
            responseFormat = responseFormat,
            fieldsSignature = fieldsSignature,
            protocolCapabilitySignature = protocolCapabilitySignature,
        )
}

/** Outcome of a bounded step-range read showing exact reused and newly dispatched deltas. */
public data class StepRangeReadOutcome<T>(
    public val steps: List<T>,
    public val dispatchedDeltas: List<StepInterval>,
    public val cachedIntervalsUsed: List<StepInterval>,
    public val inFlightIntervalsJoined: List<StepInterval>,
)

/** Immutable diagnostics snapshot for unit tests and telemetry. */
public data class ReadCoordinatorStats(
    public val sharedReadHits: Long = 0L,
    public val completedCacheHits: Long = 0L,
    public val inFlightCoalescedHits: Long = 0L,
    public val graceRejoinHits: Long = 0L,
    public val wrongReuseCount: Long = 0L,
    public val wastedCancelBytes: Long = 0L,
    public val duplicateDecodeCount: Long = 0L,
    public val totalDispatchedReads: Long = 0L,
    public val bypassedUnlistedOrDisabledCount: Long = 0L,
    public val staleWritePreventedCount: Long = 0L,
    public val priorityPromotionsCount: Long = 0L,
)

/**
 * Process-local monotonic clock (never persisted across process restarts).
 */
internal object ProcessMonotonicClock {
    private val origin = TimeSource.Monotonic.markNow()

    fun nowMs(): Long = origin.elapsedNow().inWholeMilliseconds
}

/**
 * Unified Read RequestCoordinator ("完全相同的读取只做一次").
 *
 * Guarantees:
 * - 0ms artificial debounce on the first interactive read.
 * - Strict read-only whitelist (writes are NEVER coalesced or cached).
 * - Binary-safe canonical identity keys (SHA-256 + exact byte equality; never UTF-8 stringifies Protobuf).
 * - Process-local monotonic completed-result reuse with half-open `0 <= now - completedAt < ttlMs`
 *   (read hits never extend TTL; exact boundary `age == ttlMs` re-validates; `ttlMs == 0` still
 *   coalesces eligible in-flight reads; strong probes never read/write ordinary micro-cache).
 * - Hierarchical revision stamping at dispatch so mid-flight invalidations prevent stale late
 *   responses from overwriting or refreshing newer cache entries.
 * - Atomic join-or-create under mutex, network execution & decoding outside mutex (shared decode),
 *   and strict task-identity cleanup so old tasks can never erase successors.
 * - Independent per-waiter deadlines & cancellation, strength non-downgrade, and priority promotion.
 * - Last-consumer departure grace window (300/500/1000ms) with half-open rejoin boundary, identity +
 *   refcount re-check, and immediate cancellation on heavy response / severe congestion / account
 *   switch / app suspend.
 * - Bounded step-range interval subtraction reuse (cached -> in-flight -> missing deltas only).
 */
public class ReadRequestCoordinator(
    private val monotonicClockMs: () -> Long = ProcessMonotonicClock::nowMs,
    private val operationTraceProvider: () -> OperationDiagnosticTrace = { OperationDiagnosticTrace.shared },
    private val maxCompletedCacheEntries: Int = DEFAULT_MAX_COMPLETED_CACHE_ENTRIES,
    private val heavyResponseByteThreshold: Long = DEFAULT_HEAVY_RESPONSE_BYTE_THRESHOLD,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val delayProvider: suspend (Long) -> Unit = { ms -> delay(ms) },
) {
    public constructor(
        monotonicClockMs: () -> Long = ProcessMonotonicClock::nowMs,
        operationTrace: OperationDiagnosticTrace,
        maxCompletedCacheEntries: Int = DEFAULT_MAX_COMPLETED_CACHE_ENTRIES,
        heavyResponseByteThreshold: Long = DEFAULT_HEAVY_RESPONSE_BYTE_THRESHOLD,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        delayProvider: suspend (Long) -> Unit = { ms -> delay(ms) },
    ) : this(
        monotonicClockMs = monotonicClockMs,
        operationTraceProvider = { operationTrace },
        maxCompletedCacheEntries = maxCompletedCacheEntries,
        heavyResponseByteThreshold = heavyResponseByteThreshold,
        dispatcher = dispatcher,
        delayProvider = delayProvider,
    )

    private val operationTrace: OperationDiagnosticTrace
        get() = operationTraceProvider()
    private data class DataRevisionStamp(
        val globalRevision: Long,
        val hostRevision: Long,
        val resourceRevision: Long,
    )

    private data class CompletedCacheEntry(
        val value: Any?,
        val completedAtMonotonicMs: Long,
        val ttlMs: Long,
        val dispatchedRevision: DataRevisionStamp,
        val targetHostId: String,
        val resourceId: String,
    )

    private class InFlightTask(
        val taskId: Long,
        val key: ReadInFlightKey,
        val dispatchedRevision: DataRevisionStamp,
        val strength: ReadRequestStrength,
        val ttlMs: Long,
        val allowsCompletedCacheWrite: Boolean,
        val graceMs: Long,
        val estimatedResponseBytes: Long,
        val isHeavyResponse: Boolean,
        val isSevereCongestion: Boolean,
        var effectivePriority: ReadRequestPriority,
        val onPriorityPromoted: ((ReadRequestPriority) -> Unit)?,
        val resultDeferred: CompletableDeferred<Any?> = CompletableDeferred(),
    ) {
        var activeWaiterCount: Int = 1
        var invalidated: Boolean = false
        var finished: Boolean = false
        var cancelledByGraceOrPolicy: Boolean = false
        var graceStartedAtMs: Long? = null
        var graceExpiresAtMs: Long? = null
        var graceTimerJob: Job? = null
        var underlyingJob: Job? = null

        fun isGraceExpired(nowMs: Long): Boolean {
            val expires = graceExpiresAtMs ?: return false
            return activeWaiterCount == 0 && nowMs >= expires
        }
    }

    private data class CachedStepInterval(
        val interval: StepInterval,
        val completedAtMonotonicMs: Long,
        val ttlMs: Long,
        val dispatchedRevision: DataRevisionStamp,
    )

    private class StepRangeBucket {
        val stepsByIndex: MutableMap<Int, Any?> = linkedMapOf()
        val cachedIntervals: MutableList<CachedStepInterval> = mutableListOf()
    }

    private class InFlightStepRangeTask(
        val taskId: Long,
        val scopeKey: StepRangeScopeKey,
        val interval: StepInterval,
        val dispatchedRevision: DataRevisionStamp,
        val strength: ReadRequestStrength,
        val ttlMs: Long,
        val allowsCompletedCacheWrite: Boolean,
        val graceMs: Long,
        val estimatedResponseBytes: Long,
        val isHeavyResponse: Boolean,
        val isSevereCongestion: Boolean,
        var effectivePriority: ReadRequestPriority,
        val onPriorityPromoted: ((ReadRequestPriority) -> Unit)?,
        val resultDeferred: CompletableDeferred<List<Any?>> = CompletableDeferred(),
        val transferWatch: TransferWatch = TransferWatch(),
    ) {
        var activeWaiterCount: Int = 1
        var invalidated: Boolean = false
        var finished: Boolean = false
        var cancelledByGraceOrPolicy: Boolean = false
        var graceStartedAtMs: Long? = null
        var graceExpiresAtMs: Long? = null
        var graceTimerJob: Job? = null
        var underlyingJob: Job? = null

        fun isGraceExpired(nowMs: Long): Boolean {
            val expires = graceExpiresAtMs ?: return false
            return activeWaiterCount == 0 && nowMs >= expires
        }
    }

    private val mutex = Mutex()
    private val scopeJob = SupervisorJob()
    private val coordinatorScope = CoroutineScope(
        scopeJob + dispatcher + CoroutineExceptionHandler { _, _ ->
            // Failures are propagated to waiters via CompletableDeferred; never crash host process.
        },
    )

    private var nextTaskId: Long = 1L
    private var globalRevision: Long = 0L
    private val hostRevisionByHost = mutableMapOf<String, Long>()
    private val resourceRevisionByScope = mutableMapOf<Pair<String, String>, Long>()
    private var severeCongestionActive: Boolean = false

    private val completedCache = linkedMapOf<ReadCompletedCacheKey, CompletedCacheEntry>()
    private val inFlightByKey = mutableMapOf<ReadInFlightKey, InFlightTask>()
    private val inFlightById = mutableMapOf<Long, InFlightTask>()

    private val stepRangeCache = linkedMapOf<StepRangeScopeKey.CompletedScopeKey, StepRangeBucket>()
    private val inFlightStepRanges = mutableMapOf<StepRangeScopeKey, MutableList<InFlightStepRangeTask>>()

    @kotlin.concurrent.Volatile
    private var stats = ReadCoordinatorStats()

    /** Returns an immutable snapshot of coordinator counters for diagnostics and assertions. */
    @Throws(Throwable::class)
    public suspend fun statsSnapshot(): ReadCoordinatorStats = mutex.withLock { stats }

    /** Lock-free snapshot of immutable [ReadCoordinatorStats] for synchronous diagnostics formatting. */
    public fun statsSnapshotUnsafe(): ReadCoordinatorStats = stats

    public fun formatCompactLineUnsafe(): String {
        val s = stats
        return "ReadCoordinator: dispatched=${s.totalDispatchedReads} sharedHits=${s.sharedReadHits} " +
            "coalesced=${s.inFlightCoalescedHits} cacheHits=${s.completedCacheHits} " +
            "graceRejoin=${s.graceRejoinHits} staleBlocked=${s.staleWritePreventedCount}"
    }

    /** Updates global severe-congestion state (causes immediate cancel when last waiter leaves). */
    @Throws(Throwable::class)
    public suspend fun setSevereCongestion(active: Boolean) {
        mutex.withLock {
            severeCongestionActive = active
        }
    }

    /** Returns the number of currently active in-flight tasks (for diagnostics/tests). */
    @Throws(Throwable::class)
    public suspend fun activeInFlightCount(): Int = mutex.withLock {
        inFlightById.size + inFlightStepRanges.values.sumOf { it.size }
    }

    /** Shuts down internal background scope and cancels any remaining tasks cleanly. */
    @Throws(Throwable::class)
    public suspend fun close() {
        invalidateAll(ReadInvalidationReason.APP_SUSPEND)
        scopeJob.cancel()
    }

    /** Non-suspending scope shutdown for synchronous client `close()` paths. */
    public fun shutdownNow() {
        scopeJob.cancel()
    }

    /**
     * Executes a read request through the unified coordinator and returns only the decoded value.
     * Writes and non-whitelisted RPCs strictly bypass coalescing and caching.
     */
    @Throws(Throwable::class)
    public suspend fun <T> execute(
        key: ReadRequestKey,
        options: ReadExecutionOptions = ReadExecutionOptions(),
        executor: suspend (effectivePriority: ReadRequestPriority) -> T,
    ): T = executeWithOutcome(key = key, options = options, executor = executor).value

    /**
     * Executes a read request through the unified coordinator and returns both the value and
     * the exact [ReadHitKind] (dispatched fresh, in-flight coalesced, grace rejoin, completed cache,
     * or bypassed).
     */
    @Throws(Throwable::class)
    public suspend fun <T> executeWithOutcome(
        key: ReadRequestKey,
        options: ReadExecutionOptions = ReadExecutionOptions(),
        executor: suspend (effectivePriority: ReadRequestPriority) -> T,
    ): ReadExecutionOutcome<T> {
        if (!scopeJob.isActive ||
            !ConnectionPowerPolicy.enableReadRequestCoalescing ||
            !ReadRequestPolicy.isWhitelistedReadOnlyMethod(key.method)
        ) {
            mutex.withLock {
                stats = stats.copy(bypassedUnlistedOrDisabledCount = stats.bypassedUnlistedOrDisabledCount + 1L)
            }
            val direct = executor(options.priority)
            return ReadExecutionOutcome(
                value = direct,
                hitKind = ReadHitKind.BYPASSED_UNLISTED_OR_DISABLED,
                taskId = null,
            )
        }

        var hitKind: ReadHitKind = ReadHitKind.DISPATCHED_FRESH
        var joinedTask: InFlightTask? = null
        var createdTask: InFlightTask? = null
        var cachedValue: Any? = null
        var hasCachedHit = false
        var promotedCallback: Pair<((ReadRequestPriority) -> Unit)?, ReadRequestPriority>? = null

        mutex.withLock {
            val nowMs = monotonicClockMs()

            // 1. Check monotonic completed-result cache (half-open 0 <= now - completedAt < ttlMs).
            if (options.allowsCompletedCacheRead) {
                val entry = completedCache[key.completedCacheKey]
                if (entry != null) {
                    val effectiveTtl = min(entry.ttlMs, options.ttlMs)
                    val ageMs = nowMs - entry.completedAtMonotonicMs
                    val revValid = isRevisionCurrentLocked(
                        targetHostId = key.targetHostId,
                        resourceId = key.resourceId,
                        stamp = entry.dispatchedRevision,
                    )
                    if (revValid && effectiveTtl > 0L && ageMs >= 0L && ageMs < effectiveTtl) {
                        // Read hit MUST NOT extend TTL (completedAtMonotonicMs remains untouched).
                        cachedValue = entry.value
                        hasCachedHit = true
                        hitKind = ReadHitKind.COMPLETED_CACHE
                        stats = stats.copy(
                            sharedReadHits = stats.sharedReadHits + 1L,
                            completedCacheHits = stats.completedCacheHits + 1L,
                        )
                        operationTrace.recordSharedReadHit()
                        return@withLock
                    } else {
                        // Exact boundary ageMs == ttlMs or invalidated revision -> purge & re-validate.
                        completedCache.remove(key.completedCacheKey)
                    }
                }
            }

            // 2. Check compatible in-flight task under lock (atomic join-or-create).
            val existing = inFlightByKey[key.inFlightKey]
            if (existing != null && existing.isGraceExpired(nowMs)) {
                // Half-open boundary reached (nowMs >= graceExpiresAtMs): retire expired task without resurrecting.
                retireTaskLocked(key.inFlightKey, existing, recordWastedBytes = true)
            }

            val activeExisting = inFlightByKey[key.inFlightKey]
            val canJoin = activeExisting != null &&
                !activeExisting.invalidated &&
                !activeExisting.finished &&
                !activeExisting.cancelledByGraceOrPolicy &&
                activeExisting.strength.rank >= options.strength.rank &&
                !activeExisting.isGraceExpired(nowMs)

            if (canJoin) {
                val rejoinedDuringGrace = activeExisting.activeWaiterCount == 0 && activeExisting.graceStartedAtMs != null
                if (rejoinedDuringGrace) {
                    activeExisting.graceTimerJob?.cancel()
                    activeExisting.graceTimerJob = null
                    activeExisting.graceStartedAtMs = null
                    activeExisting.graceExpiresAtMs = null
                    hitKind = ReadHitKind.GRACE_REJOIN
                    stats = stats.copy(
                        sharedReadHits = stats.sharedReadHits + 1L,
                        graceRejoinHits = stats.graceRejoinHits + 1L,
                    )
                    operationTrace.recordGraceRejoinHit()
                    operationTrace.recordSharedReadHit()
                } else {
                    hitKind = ReadHitKind.IN_FLIGHT_COALESCED
                    stats = stats.copy(
                        sharedReadHits = stats.sharedReadHits + 1L,
                        inFlightCoalescedHits = stats.inFlightCoalescedHits + 1L,
                    )
                    operationTrace.recordSharedReadHit()
                }
                activeExisting.activeWaiterCount += 1
                if (options.priority.rank < activeExisting.effectivePriority.rank) {
                    activeExisting.effectivePriority = options.priority
                    stats = stats.copy(priorityPromotionsCount = stats.priorityPromotionsCount + 1L)
                    promotedCallback = activeExisting.onPriorityPromoted to options.priority
                }
                joinedTask = activeExisting
            } else {
                // 3. Create new in-flight task atomically with current revision stamp (0ms wait before dispatch).
                val taskId = nextTaskId++
                val revStamp = currentRevisionStampLocked(key.targetHostId, key.resourceId)
                val newTask = InFlightTask(
                    taskId = taskId,
                    key = key.inFlightKey,
                    dispatchedRevision = revStamp,
                    strength = options.strength,
                    ttlMs = options.ttlMs,
                    allowsCompletedCacheWrite = options.allowsCompletedCacheWrite,
                    graceMs = options.graceMs.coerceAtLeast(0L),
                    estimatedResponseBytes = options.estimatedResponseBytes.coerceAtLeast(0L),
                    isHeavyResponse = options.isHeavyResponse ||
                        (options.estimatedResponseBytes >= heavyResponseByteThreshold && heavyResponseByteThreshold > 0L),
                    isSevereCongestion = options.isSevereCongestion,
                    effectivePriority = options.priority,
                    onPriorityPromoted = options.onPriorityPromoted,
                )
                inFlightByKey[key.inFlightKey] = newTask
                inFlightById[newTask.taskId] = newTask
                stats = stats.copy(totalDispatchedReads = stats.totalDispatchedReads + 1L)
                createdTask = newTask
            }
        }

        if (hasCachedHit) {
            @Suppress("UNCHECKED_CAST")
            return ReadExecutionOutcome(
                value = cachedValue as T,
                hitKind = ReadHitKind.COMPLETED_CACHE,
                taskId = null,
            )
        }

        // Invoke priority promotion callback outside the mutex.
        promotedCallback?.let { (callback, newPriority) ->
            callback?.invoke(newPriority)
        }

        // Dispatch newly created task immediately (0ms debounce) outside the mutex.
        if (createdTask != null) {
            launchInFlightTask(createdTask, executor)
        }

        val task = createdTask ?: joinedTask!!
        val value = awaitTaskWithWaiterIsolation<T>(
            task = task,
            waiterDeadlineMs = options.waiterDeadlineMs,
            method = key.method,
        )
        return ReadExecutionOutcome(
            value = value,
            hitKind = hitKind,
            taskId = task.taskId,
        )
    }

    private suspend fun inheritedReadContext(): kotlin.coroutines.CoroutineContext {
        val ctx = kotlin.coroutines.coroutineContext
        var inherited: kotlin.coroutines.CoroutineContext = kotlin.coroutines.EmptyCoroutineContext
        ctx[NetworkOperationContext]?.let { inherited += it }
        ctx[ActiveSchedulerPermitElement]?.let { inherited += it }
        return inherited
    }

    private suspend fun <T> launchInFlightTask(
        task: InFlightTask,
        executor: suspend (ReadRequestPriority) -> T,
    ) {
        val inherited = inheritedReadContext()
        val job = coordinatorScope.launch(context = inherited, start = CoroutineStart.LAZY) {
            try {
                val result = executor(task.effectivePriority)
                completeTaskSuccess(task, result)
            } catch (ce: CancellationException) {
                completeTaskFailure(task, ce)
                throw ce
            } catch (err: Throwable) {
                completeTaskFailure(task, err)
            }
        }
        // The task is already registered, so others may be waiting for it. Start it even if this caller is
        // cancelled while it waits for the lock; otherwise they would wait for a read that never runs.
        val shouldStart = withContext(NonCancellable) {
            mutex.withLock {
                if (task.cancelledByGraceOrPolicy || task.finished) {
                    false
                } else {
                    task.underlyingJob = job
                    true
                }
            }
        }
        if (!shouldStart) {
            job.cancel(CancellationException("Read task retired before launch"))
            if (!task.resultDeferred.isCompleted) {
                task.resultDeferred.cancel(CancellationException("Read task retired before launch"))
            }
            return
        }
        job.invokeOnCompletion { cause ->
            if (cause != null && !task.resultDeferred.isCompleted) {
                task.resultDeferred.cancel(
                    cause as? CancellationException ?: CancellationException("Read task aborted"),
                )
            }
        }
        job.start()
    }

    private suspend fun completeTaskSuccess(task: InFlightTask, value: Any?) {
        withContext(NonCancellable) {
            var shouldComplete = false
            var shouldCancel = false
            mutex.withLock {
                if (task.cancelledByGraceOrPolicy) {
                    shouldCancel = true
                    return@withLock
                }
                if (task.finished) {
                    return@withLock
                }
                task.finished = true
                shouldComplete = true
                task.graceTimerJob?.cancel()
                task.graceTimerJob = null
                task.graceStartedAtMs = null
                task.graceExpiresAtMs = null

                // Identity-safe cleanup: only remove from key map if we are still the registered task.
                inFlightById.remove(task.taskId)
                if (inFlightByKey[task.key]?.taskId == task.taskId) {
                    inFlightByKey.remove(task.key)
                }

                // Revision-checked writeback: stale late response NEVER overwrites newer revision or refreshes TTL.
                if (task.allowsCompletedCacheWrite) {
                    val revStillCurrent = !task.invalidated && isRevisionCurrentLocked(
                        targetHostId = task.key.completedCacheKey.targetHostId,
                        resourceId = task.key.completedCacheKey.resourceId,
                        stamp = task.dispatchedRevision,
                    )
                    if (revStillCurrent) {
                        val existingEntry = completedCache[task.key.completedCacheKey]
                        val existingIsNewer = existingEntry != null &&
                            isStrictlyNewerRevision(existingEntry.dispatchedRevision, task.dispatchedRevision)
                        if (!existingIsNewer) {
                            putCompletedCacheLocked(
                                cacheKey = task.key.completedCacheKey,
                                entry = CompletedCacheEntry(
                                    value = value,
                                    completedAtMonotonicMs = monotonicClockMs(),
                                    ttlMs = task.ttlMs,
                                    dispatchedRevision = task.dispatchedRevision,
                                    targetHostId = task.key.completedCacheKey.targetHostId,
                                    resourceId = task.key.completedCacheKey.resourceId,
                                ),
                            )
                        } else {
                            stats = stats.copy(staleWritePreventedCount = stats.staleWritePreventedCount + 1L)
                        }
                    } else {
                        stats = stats.copy(staleWritePreventedCount = stats.staleWritePreventedCount + 1L)
                    }
                }
            }
            when {
                shouldCancel -> if (!task.resultDeferred.isCompleted) {
                    task.resultDeferred.cancel(CancellationException("Read task cancelled by policy"))
                }
                shouldComplete -> task.resultDeferred.complete(value)
            }
        }
    }

    private suspend fun completeTaskFailure(task: InFlightTask, error: Throwable) {
        withContext(NonCancellable) {
            mutex.withLock {
                if (task.finished) return@withLock
                task.finished = true
                task.graceTimerJob?.cancel()
                task.graceTimerJob = null
                task.graceStartedAtMs = null
                task.graceExpiresAtMs = null
                inFlightById.remove(task.taskId)
                if (inFlightByKey[task.key]?.taskId == task.taskId) {
                    inFlightByKey.remove(task.key)
                }
                // Failed requests NEVER populate completed cache.
            }
            if (error is CancellationException) {
                task.resultDeferred.cancel(error)
            } else {
                task.resultDeferred.completeExceptionally(error)
            }
        }
    }

    private suspend fun <T> awaitTaskWithWaiterIsolation(
        task: InFlightTask,
        waiterDeadlineMs: Long?,
        method: String,
    ): T {
        var departed = false
        try {
            val raw: Any? = if (waiterDeadlineMs != null) {
                val boxed = withTimeoutOrNull(waiterDeadlineMs.coerceAtLeast(1L)) {
                    BoxedValue(task.resultDeferred.await())
                }
                if (boxed == null) {
                    departed = true
                    onWaiterDeparted(task)
                    throw ReadWaiterTimeoutException(waiterDeadlineMs, method)
                }
                boxed.value
            } else {
                task.resultDeferred.await()
            }
            departed = true
            onWaiterCompleted(task)
            @Suppress("UNCHECKED_CAST")
            return raw as T
        } catch (ce: CancellationException) {
            if (!departed) {
                departed = true
                withContext(NonCancellable) {
                    onWaiterDeparted(task)
                }
            }
            throw ce
        } catch (err: Throwable) {
            if (!departed) {
                departed = true
                withContext(NonCancellable) {
                    onWaiterCompleted(task)
                }
            }
            throw err
        }
    }

    private class BoxedValue(val value: Any?)

    private suspend fun onWaiterCompleted(task: InFlightTask) {
        mutex.withLock {
            if (task.activeWaiterCount > 0) {
                task.activeWaiterCount -= 1
            }
        }
    }

    private suspend fun onWaiterDeparted(task: InFlightTask) {
        mutex.withLock {
            if (task.activeWaiterCount > 0) {
                task.activeWaiterCount -= 1
            }
            if (task.finished || task.cancelledByGraceOrPolicy || task.activeWaiterCount > 0) {
                return@withLock
            }
            val immediateCancel = task.graceMs <= 0L ||
                task.isHeavyResponse ||
                task.isSevereCongestion ||
                severeCongestionActive ||
                task.invalidated
            if (immediateCancel) {
                retireTaskLocked(task.key, task, recordWastedBytes = true)
            } else {
                val nowMs = monotonicClockMs()
                task.graceStartedAtMs = nowMs
                task.graceExpiresAtMs = nowMs + task.graceMs
                task.graceTimerJob?.cancel()
                val scheduledGraceMs = task.graceMs
                task.graceTimerJob = coordinatorScope.launch {
                    delayProvider(scheduledGraceMs)
                    handleGraceTimerExpired(task)
                }
            }
        }
    }

    private suspend fun handleGraceTimerExpired(task: InFlightTask) {
        mutex.withLock {
            // Timer MUST re-check task identity (still tracked by id) and active refcount before cancelling.
            if (inFlightById[task.taskId] !== task) return@withLock
            if (task.activeWaiterCount > 0 || task.finished || task.cancelledByGraceOrPolicy) {
                return@withLock
            }
            val expiresAt = task.graceExpiresAtMs ?: return@withLock
            if (monotonicClockMs() < expiresAt) return@withLock
            retireTaskLocked(task.key, task, recordWastedBytes = true)
        }
    }

    private fun retireTaskLocked(
        key: ReadInFlightKey,
        task: InFlightTask,
        recordWastedBytes: Boolean,
    ) {
        if (task.cancelledByGraceOrPolicy) return
        task.cancelledByGraceOrPolicy = true
        task.graceTimerJob?.cancel()
        task.graceTimerJob = null
        task.graceStartedAtMs = null
        task.graceExpiresAtMs = null
        inFlightById.remove(task.taskId)
        if (inFlightByKey[key]?.taskId == task.taskId) {
            inFlightByKey.remove(key)
        }
        task.underlyingJob?.cancel(CancellationException("Read coalescer cancelled after consumer departure"))
        if (!task.resultDeferred.isCompleted) {
            task.resultDeferred.cancel(CancellationException("Read coalescer cancelled after consumer departure"))
        }
        if (recordWastedBytes && task.estimatedResponseBytes > 0L) {
            stats = stats.copy(wastedCancelBytes = stats.wastedCancelBytes + task.estimatedResponseBytes)
            operationTrace.recordWastedCancelBytes(task.estimatedResponseBytes)
        }
    }

    // MARK: - Range / Interval Subtraction Reuse (Bounded Step Ranges)

    /**
     * Executes a bounded step-range read `[requestedInterval.startInclusive, requestedInterval.endExclusive)`:
     * 1. Subtracts valid monotonic-cached intervals (same revision, half-open TTL).
     * 2. Subtracts eligible in-flight intervals (same connection generation, compatible strength, non-invalidated).
     * 3. Dispatches [fetchDelta] ONLY for the remaining uncovered delta intervals (never widens to full history).
     * 4. Merges and returns sorted steps strictly within [requestedInterval].
     */
    @Throws(Throwable::class)
    public suspend fun <T> executeStepRange(
        scopeKey: StepRangeScopeKey,
        requestedInterval: StepInterval,
        options: ReadExecutionOptions = ReadExecutionOptions(),
        stepIndexOf: (T) -> Int,
        fetchDelta: suspend (delta: StepInterval, effectivePriority: ReadRequestPriority) -> List<T>,
    ): StepRangeReadOutcome<T> {
        if (!scopeJob.isActive ||
            !ConnectionPowerPolicy.enableReadRequestCoalescing ||
            !ReadRequestPolicy.isWhitelistedReadOnlyMethod(scopeKey.method)
        ) {
            mutex.withLock {
                stats = stats.copy(bypassedUnlistedOrDisabledCount = stats.bypassedUnlistedOrDisabledCount + 1L)
            }
            val fetched = fetchDelta(requestedInterval, options.priority)
                .filter { stepIndexOf(it) in requestedInterval.startInclusive until requestedInterval.endExclusive }
                .sortedBy(stepIndexOf)
            return StepRangeReadOutcome(
                steps = fetched,
                dispatchedDeltas = listOf(requestedInterval),
                cachedIntervalsUsed = emptyList(),
                inFlightIntervalsJoined = emptyList(),
            )
        }

        val cachedSteps = mutableMapOf<Int, T>()
        val cachedIntervalsUsed = mutableListOf<StepInterval>()
        val joinedInFlightTasks = mutableListOf<InFlightStepRangeTask>()
        val inFlightIntervalsJoined = mutableListOf<StepInterval>()
        val newlyCreatedTasks = mutableListOf<InFlightStepRangeTask>()
        val promotedCallbacks = mutableListOf<Pair<((ReadRequestPriority) -> Unit)?, ReadRequestPriority>>()

        mutex.withLock {
            val nowMs = monotonicClockMs()
            val bucket = stepRangeCache[scopeKey.completedScopeKey]

            // Step 1: Subtract valid cached intervals first (unless forceRefresh / strong probe).
            val cachedCoverage = mutableListOf<StepInterval>()
            if (options.allowsCompletedCacheRead && bucket != null) {
                val iter = bucket.cachedIntervals.iterator()
                while (iter.hasNext()) {
                    val entry = iter.next()
                    val effectiveTtl = min(entry.ttlMs, options.ttlMs)
                    val ageMs = nowMs - entry.completedAtMonotonicMs
                    val revValid = isRevisionCurrentLocked(
                        targetHostId = scopeKey.targetHostId,
                        resourceId = scopeKey.resourceId,
                        stamp = entry.dispatchedRevision,
                    )
                    if (!revValid || effectiveTtl <= 0L || ageMs < 0L || ageMs >= effectiveTtl) {
                        iter.remove()
                    } else {
                        val overlap = requestedInterval.intersection(entry.interval)
                        if (overlap != null) {
                            cachedCoverage.add(overlap)
                            for (idx in overlap.startInclusive until overlap.endExclusive) {
                                if (bucket.stepsByIndex.containsKey(idx)) {
                                    @Suppress("UNCHECKED_CAST")
                                    cachedSteps[idx] = bucket.stepsByIndex[idx] as T
                                }
                            }
                        }
                    }
                }
                if (bucket.cachedIntervals.isEmpty()) {
                    bucket.stepsByIndex.clear()
                    stepRangeCache.remove(scopeKey.completedScopeKey)
                }
                if (cachedCoverage.isNotEmpty()) {
                    val mergedCached = StepInterval.mergeDisjointOrAdjacent(cachedCoverage)
                    cachedIntervalsUsed.addAll(mergedCached)
                    stats = stats.copy(
                        sharedReadHits = stats.sharedReadHits + 1L,
                        completedCacheHits = stats.completedCacheHits + 1L,
                    )
                    operationTrace.recordSharedReadHit()
                }
            }

            val missingAfterCache = requestedInterval.subtract(cachedIntervalsUsed)

            // Step 2: Subtract eligible in-flight intervals strongest-first, narrowing remainingMissing
            // as each task is joined so duplicate/overlapping weaker tasks are never joined redundantly.
            val activeList = inFlightStepRanges[scopeKey]
            val inFlightCoverage = mutableListOf<StepInterval>()
            if (missingAfterCache.isNotEmpty() && activeList != null) {
                // First retire any grace-expired in-flight range tasks.
                val expired = activeList.filter { it.isGraceExpired(nowMs) }
                for (exp in expired) {
                    retireStepRangeTaskLocked(scopeKey, exp, recordWastedBytes = true)
                }

                var remainingMissing = missingAfterCache
                val candidates = activeList
                    .filter { task ->
                        !task.invalidated &&
                            !task.finished &&
                            !task.cancelledByGraceOrPolicy &&
                            task.strength.rank >= options.strength.rank &&
                            !task.isGraceExpired(nowMs)
                    }
                    .sortedWith(
                        compareByDescending<InFlightStepRangeTask> { it.strength.rank }
                            .thenByDescending { requestedInterval.intersection(it.interval)?.length ?: 0 }
                            .thenBy { it.taskId },
                    )

                for (task in candidates) {
                    if (remainingMissing.isEmpty()) break
                    if (remainingMissing.none { it.intersects(task.interval) }) continue

                    val rejoinedDuringGrace = task.activeWaiterCount == 0 && task.graceStartedAtMs != null
                    if (rejoinedDuringGrace) {
                        task.graceTimerJob?.cancel()
                        task.graceTimerJob = null
                        task.graceStartedAtMs = null
                        task.graceExpiresAtMs = null
                        stats = stats.copy(
                            sharedReadHits = stats.sharedReadHits + 1L,
                            graceRejoinHits = stats.graceRejoinHits + 1L,
                        )
                        operationTrace.recordGraceRejoinHit()
                        operationTrace.recordSharedReadHit()
                    } else {
                        stats = stats.copy(
                            sharedReadHits = stats.sharedReadHits + 1L,
                            inFlightCoalescedHits = stats.inFlightCoalescedHits + 1L,
                        )
                        operationTrace.recordSharedReadHit()
                    }
                    task.activeWaiterCount += 1
                    if (options.priority.rank < task.effectivePriority.rank) {
                        task.effectivePriority = options.priority
                        stats = stats.copy(priorityPromotionsCount = stats.priorityPromotionsCount + 1L)
                        promotedCallbacks.add(task.onPriorityPromoted to options.priority)
                    }
                    joinedInFlightTasks.add(task)
                    requestedInterval.intersection(task.interval)?.let { inFlightCoverage.add(it) }
                    remainingMissing = remainingMissing.flatMap { it.subtract(listOf(task.interval)) }
                }
                if (inFlightCoverage.isNotEmpty()) {
                    inFlightIntervalsJoined.addAll(StepInterval.mergeDisjointOrAdjacent(inFlightCoverage))
                }
            }

            // Step 3: Compute remaining uncovered deltas and create tasks ONLY for those exact deltas.
            val totalCovered = cachedIntervalsUsed + inFlightIntervalsJoined
            val missingDeltas = requestedInterval.subtract(totalCovered)
            if (missingDeltas.isNotEmpty()) {
                val revStamp = currentRevisionStampLocked(scopeKey.targetHostId, scopeKey.resourceId)
                val list = inFlightStepRanges.getOrPut(scopeKey) { mutableListOf() }
                for (delta in missingDeltas) {
                    val deltaTask = InFlightStepRangeTask(
                        taskId = nextTaskId++,
                        scopeKey = scopeKey,
                        interval = delta,
                        dispatchedRevision = revStamp,
                        strength = options.strength,
                        ttlMs = options.ttlMs,
                        allowsCompletedCacheWrite = options.allowsCompletedCacheWrite,
                        graceMs = options.graceMs.coerceAtLeast(0L),
                        estimatedResponseBytes = options.estimatedResponseBytes.coerceAtLeast(0L),
                        isHeavyResponse = options.isHeavyResponse ||
                            (options.estimatedResponseBytes >= heavyResponseByteThreshold && heavyResponseByteThreshold > 0L),
                        isSevereCongestion = options.isSevereCongestion,
                        effectivePriority = options.priority,
                        onPriorityPromoted = options.onPriorityPromoted,
                    )
                    list.add(deltaTask)
                    newlyCreatedTasks.add(deltaTask)
                    stats = stats.copy(totalDispatchedReads = stats.totalDispatchedReads + 1L)
                }
            }
        }

        // Invoke priority promotion callbacks outside lock.
        for ((cb, newPriority) in promotedCallbacks) {
            cb?.invoke(newPriority)
        }

        // Launch newly created delta tasks immediately (0ms debounce) outside lock.
        for (deltaTask in newlyCreatedTasks) {
            launchStepRangeTask(deltaTask, stepIndexOf, fetchDelta)
        }

        val allTasksToAwait = joinedInFlightTasks + newlyCreatedTasks
        val mergedByIndex = linkedMapOf<Int, T>()
        mergedByIndex.putAll(cachedSteps)

        if (allTasksToAwait.isNotEmpty()) {
            val awaitedLists = awaitStepRangeTasksWithIsolation<T>(
                tasks = allTasksToAwait,
                waiterDeadlineMs = options.waiterDeadlineMs,
                method = scopeKey.method,
            )
            for (list in awaitedLists) {
                for (step in list) {
                    val idx = stepIndexOf(step)
                    if (idx in requestedInterval.startInclusive until requestedInterval.endExclusive) {
                        mergedByIndex[idx] = step
                    }
                }
            }
        }

        val sortedSteps = mergedByIndex.entries
            .sortedBy { it.key }
            .map { it.value }

        return StepRangeReadOutcome(
            steps = sortedSteps,
            dispatchedDeltas = newlyCreatedTasks.map { it.interval },
            cachedIntervalsUsed = cachedIntervalsUsed,
            inFlightIntervalsJoined = inFlightIntervalsJoined,
        )
    }

    private suspend fun <T> launchStepRangeTask(
        task: InFlightStepRangeTask,
        stepIndexOf: (T) -> Int,
        fetchDelta: suspend (StepInterval, ReadRequestPriority) -> List<T>,
    ) {
        val inherited = inheritedReadContext() + task.transferWatch
        val job = coordinatorScope.launch(context = inherited, start = CoroutineStart.LAZY) {
            try {
                val fetched = fetchDelta(task.interval, task.effectivePriority)
                completeStepRangeTaskSuccess(task, fetched, stepIndexOf)
            } catch (ce: CancellationException) {
                completeStepRangeTaskFailure(task, ce)
                throw ce
            } catch (err: Throwable) {
                completeStepRangeTaskFailure(task, err)
            }
        }
        // Not cancellable for the same reason as in `launchInFlightTask`.
        val shouldStart = withContext(NonCancellable) {
            mutex.withLock {
                if (task.cancelledByGraceOrPolicy || task.finished) {
                    false
                } else {
                    task.underlyingJob = job
                    true
                }
            }
        }
        if (!shouldStart) {
            job.cancel(CancellationException("Step range task retired before launch"))
            if (!task.resultDeferred.isCompleted) {
                task.resultDeferred.cancel(CancellationException("Step range task retired before launch"))
            }
            return
        }
        job.invokeOnCompletion { cause ->
            if (cause != null && !task.resultDeferred.isCompleted) {
                task.resultDeferred.cancel(
                    cause as? CancellationException ?: CancellationException("Step range read task aborted"),
                )
            }
        }
        job.start()
    }

    private suspend fun <T> completeStepRangeTaskSuccess(
        task: InFlightStepRangeTask,
        steps: List<T>,
        stepIndexOf: (T) -> Int,
    ) {
        withContext(NonCancellable) {
            var shouldComplete = false
            var shouldCancel = false
            mutex.withLock {
                if (task.cancelledByGraceOrPolicy) {
                    shouldCancel = true
                    return@withLock
                }
                if (task.finished) return@withLock
                task.finished = true
                shouldComplete = true
                task.graceTimerJob?.cancel()
                task.graceTimerJob = null
                task.graceStartedAtMs = null
                task.graceExpiresAtMs = null
                removeStepRangeTaskByIdentityLocked(task.scopeKey, task.taskId)

                if (task.allowsCompletedCacheWrite) {
                    val revStillCurrent = !task.invalidated && isRevisionCurrentLocked(
                        targetHostId = task.scopeKey.targetHostId,
                        resourceId = task.scopeKey.resourceId,
                        stamp = task.dispatchedRevision,
                    )
                    if (revStillCurrent) {
                        if (stepRangeCache.size >= maxCompletedCacheEntries &&
                            task.scopeKey.completedScopeKey !in stepRangeCache
                        ) {
                            stepRangeCache.keys.firstOrNull()?.let { stepRangeCache.remove(it) }
                        }
                        val bucket = stepRangeCache.getOrPut(task.scopeKey.completedScopeKey) { StepRangeBucket() }
                        // A skipped prefetch or a shortened page cannot cover the missing indices.
                        val received = mutableListOf<StepInterval>()
                        for (step in steps) {
                            val idx = stepIndexOf(step)
                            if (idx in task.interval.startInclusive until task.interval.endExclusive) {
                                bucket.stepsByIndex[idx] = step
                                received.add(StepInterval(idx, idx + 1))
                            }
                        }
                        for (interval in StepInterval.mergeDisjointOrAdjacent(received)) {
                            bucket.cachedIntervals.add(
                                CachedStepInterval(
                                    interval = interval,
                                    completedAtMonotonicMs = monotonicClockMs(),
                                    ttlMs = task.ttlMs,
                                    dispatchedRevision = task.dispatchedRevision,
                                ),
                            )
                        }
                    } else {
                        stats = stats.copy(staleWritePreventedCount = stats.staleWritePreventedCount + 1L)
                    }
                }
            }
            when {
                shouldCancel -> if (!task.resultDeferred.isCompleted) {
                    task.resultDeferred.cancel(CancellationException("Step range task cancelled by policy"))
                }
                shouldComplete -> {
                    @Suppress("UNCHECKED_CAST")
                    task.resultDeferred.complete(steps as List<Any?>)
                }
            }
        }
    }

    private suspend fun completeStepRangeTaskFailure(task: InFlightStepRangeTask, error: Throwable) {
        withContext(NonCancellable) {
            mutex.withLock {
                if (task.finished) return@withLock
                task.finished = true
                task.graceTimerJob?.cancel()
                task.graceTimerJob = null
                task.graceStartedAtMs = null
                task.graceExpiresAtMs = null
                removeStepRangeTaskByIdentityLocked(task.scopeKey, task.taskId)
            }
            if (error is CancellationException) {
                task.resultDeferred.cancel(error)
            } else {
                task.resultDeferred.completeExceptionally(error)
            }
        }
    }

    private suspend fun <T> awaitStepRangeTasksWithIsolation(
        tasks: List<InFlightStepRangeTask>,
        waiterDeadlineMs: Long?,
        method: String,
    ): List<List<T>> {
        var departed = false
        // The shared task downloads in its own context. Without this its readers would see a stuck transfer.
        currentCoroutineContext()[TransferWatch]?.let { watch -> tasks.forEach { watch.follow(it.transferWatch) } }
        try {
            val rawLists: List<List<Any?>> = if (waiterDeadlineMs != null) {
                val res = withTimeoutOrNull(waiterDeadlineMs.coerceAtLeast(1L)) {
                    coroutineScope {
                        tasks.map { t -> async { t.resultDeferred.await() } }.awaitAll()
                    }
                }
                if (res == null) {
                    departed = true
                    for (t in tasks) onStepRangeWaiterDeparted(t)
                    throw ReadWaiterTimeoutException(waiterDeadlineMs, method)
                }
                res
            } else {
                coroutineScope {
                    tasks.map { t -> async { t.resultDeferred.await() } }.awaitAll()
                }
            }
            departed = true
            for (t in tasks) onStepRangeWaiterCompleted(t)
            @Suppress("UNCHECKED_CAST")
            return rawLists as List<List<T>>
        } catch (ce: CancellationException) {
            if (!departed) {
                departed = true
                withContext(NonCancellable) {
                    for (t in tasks) onStepRangeWaiterDeparted(t)
                }
            }
            throw ce
        } catch (err: Throwable) {
            if (!departed) {
                departed = true
                withContext(NonCancellable) {
                    for (t in tasks) onStepRangeWaiterCompleted(t)
                }
            }
            throw err
        }
    }

    private suspend fun onStepRangeWaiterCompleted(task: InFlightStepRangeTask) {
        mutex.withLock {
            if (task.activeWaiterCount > 0) task.activeWaiterCount -= 1
        }
    }

    private suspend fun onStepRangeWaiterDeparted(task: InFlightStepRangeTask) {
        mutex.withLock {
            if (task.activeWaiterCount > 0) task.activeWaiterCount -= 1
            if (task.finished || task.cancelledByGraceOrPolicy || task.activeWaiterCount > 0) {
                return@withLock
            }
            val immediateCancel = task.graceMs <= 0L ||
                task.isHeavyResponse ||
                task.isSevereCongestion ||
                severeCongestionActive ||
                task.invalidated
            if (immediateCancel) {
                retireStepRangeTaskLocked(task.scopeKey, task, recordWastedBytes = true)
            } else {
                val nowMs = monotonicClockMs()
                task.graceStartedAtMs = nowMs
                task.graceExpiresAtMs = nowMs + task.graceMs
                task.graceTimerJob?.cancel()
                val scheduledGraceMs = task.graceMs
                val scopeKey = task.scopeKey
                val expectedTaskId = task.taskId
                task.graceTimerJob = coordinatorScope.launch {
                    delayProvider(scheduledGraceMs)
                    handleStepRangeGraceExpired(scopeKey, expectedTaskId)
                }
            }
        }
    }

    private suspend fun handleStepRangeGraceExpired(scopeKey: StepRangeScopeKey, expectedTaskId: Long) {
        mutex.withLock {
            val current = inFlightStepRanges[scopeKey]?.firstOrNull { it.taskId == expectedTaskId } ?: return@withLock
            if (current.activeWaiterCount > 0 || current.finished || current.cancelledByGraceOrPolicy) {
                return@withLock
            }
            val expiresAt = current.graceExpiresAtMs ?: return@withLock
            if (monotonicClockMs() < expiresAt) return@withLock
            retireStepRangeTaskLocked(scopeKey, current, recordWastedBytes = true)
        }
    }

    private fun retireStepRangeTaskLocked(
        scopeKey: StepRangeScopeKey,
        task: InFlightStepRangeTask,
        recordWastedBytes: Boolean,
    ) {
        if (task.cancelledByGraceOrPolicy) return
        task.cancelledByGraceOrPolicy = true
        task.graceTimerJob?.cancel()
        task.graceTimerJob = null
        task.graceStartedAtMs = null
        task.graceExpiresAtMs = null
        removeStepRangeTaskByIdentityLocked(scopeKey, task.taskId)
        task.underlyingJob?.cancel(CancellationException("Step range read cancelled after consumer departure"))
        if (!task.resultDeferred.isCompleted) {
            task.resultDeferred.cancel(CancellationException("Step range read cancelled after consumer departure"))
        }
        if (recordWastedBytes && task.estimatedResponseBytes > 0L) {
            stats = stats.copy(wastedCancelBytes = stats.wastedCancelBytes + task.estimatedResponseBytes)
            operationTrace.recordWastedCancelBytes(task.estimatedResponseBytes)
        }
    }

    private fun removeStepRangeTaskByIdentityLocked(scopeKey: StepRangeScopeKey, taskId: Long) {
        val list = inFlightStepRanges[scopeKey] ?: return
        list.removeAll { it.taskId == taskId }
        if (list.isEmpty()) {
            inFlightStepRanges.remove(scopeKey)
        }
    }

    // MARK: - Data Revision Invalidation

    /**
     * Precisely invalidates a single resource (e.g. one conversation on a host) on new message,
     * same-step content update, revert, write ACK, or conversation re-run.
     */
    @Throws(Throwable::class)
    public suspend fun invalidateResource(
        targetHostId: String,
        resourceId: String,
        reason: ReadInvalidationReason,
    ) {
        mutex.withLock {
            val scope = targetHostId to resourceId
            resourceRevisionByScope[scope] = (resourceRevisionByScope[scope] ?: 0L) + 1L

            val cacheIter = completedCache.entries.iterator()
            while (cacheIter.hasNext()) {
                val entry = cacheIter.next().value
                if (entry.targetHostId == targetHostId && entry.resourceId == resourceId) {
                    cacheIter.remove()
                }
            }
            val stepIter = stepRangeCache.entries.iterator()
            while (stepIter.hasNext()) {
                val k = stepIter.next().key
                if (k.targetHostId == targetHostId && k.resourceId == resourceId) {
                    stepIter.remove()
                }
            }

            for (task in inFlightById.values.toList()) {
                val ck = task.key.completedCacheKey
                if (ck.targetHostId == targetHostId && ck.resourceId == resourceId) {
                    task.invalidated = true
                    if (reason.cancelsInFlightImmediately) {
                        retireTaskLocked(task.key, task, recordWastedBytes = true)
                    }
                }
            }
            for ((scopeKey, list) in inFlightStepRanges.entries.toList()) {
                if (scopeKey.targetHostId == targetHostId && scopeKey.resourceId == resourceId) {
                    for (task in list.toList()) {
                        task.invalidated = true
                        if (reason.cancelsInFlightImmediately) {
                            retireStepRangeTaskLocked(scopeKey, task, recordWastedBytes = true)
                        }
                    }
                }
            }
        }
    }

    /**
     * Invalidates all cached reads and marks in-flight reads stale for [targetHostId]
     * (e.g. host write ACK, permission change, host transport reset).
     */
    @Throws(Throwable::class)
    public suspend fun invalidateHost(
        targetHostId: String,
        reason: ReadInvalidationReason,
    ) {
        mutex.withLock {
            hostRevisionByHost[targetHostId] = (hostRevisionByHost[targetHostId] ?: 0L) + 1L

            val cacheIter = completedCache.entries.iterator()
            while (cacheIter.hasNext()) {
                if (cacheIter.next().value.targetHostId == targetHostId) {
                    cacheIter.remove()
                }
            }
            val stepIter = stepRangeCache.entries.iterator()
            while (stepIter.hasNext()) {
                if (stepIter.next().key.targetHostId == targetHostId) {
                    stepIter.remove()
                }
            }

            for (task in inFlightById.values.toList()) {
                if (task.key.completedCacheKey.targetHostId == targetHostId) {
                    task.invalidated = true
                    if (reason.cancelsInFlightImmediately) {
                        retireTaskLocked(task.key, task, recordWastedBytes = true)
                    }
                }
            }
            for ((scopeKey, list) in inFlightStepRanges.entries.toList()) {
                if (scopeKey.targetHostId == targetHostId) {
                    for (task in list.toList()) {
                        task.invalidated = true
                        if (reason.cancelsInFlightImmediately) {
                            retireStepRangeTaskLocked(scopeKey, task, recordWastedBytes = true)
                        }
                    }
                }
            }
        }
    }

    /**
     * Invalidates all cached reads across all hosts (e.g. account switch, app suspend, full pool reset).
     * For [ReadInvalidationReason.ACCOUNT_SWITCH] and [ReadInvalidationReason.APP_SUSPEND], also
     * immediately cancels all in-flight tasks without waiting for a grace window.
     */
    @Throws(Throwable::class)
    public suspend fun invalidateAll(reason: ReadInvalidationReason) {
        mutex.withLock {
            globalRevision += 1L
            completedCache.clear()
            stepRangeCache.clear()
            for (task in inFlightById.values.toList()) {
                task.invalidated = true
                if (reason.cancelsInFlightImmediately) {
                    retireTaskLocked(task.key, task, recordWastedBytes = true)
                }
            }
            for ((scopeKey, list) in inFlightStepRanges.entries.toList()) {
                for (task in list.toList()) {
                    task.invalidated = true
                    if (reason.cancelsInFlightImmediately) {
                        retireStepRangeTaskLocked(scopeKey, task, recordWastedBytes = true)
                    }
                }
            }
        }
    }

    private fun currentRevisionStampLocked(targetHostId: String, resourceId: String): DataRevisionStamp =
        DataRevisionStamp(
            globalRevision = globalRevision,
            hostRevision = hostRevisionByHost[targetHostId] ?: 0L,
            resourceRevision = resourceRevisionByScope[targetHostId to resourceId] ?: 0L,
        )

    private fun isRevisionCurrentLocked(
        targetHostId: String,
        resourceId: String,
        stamp: DataRevisionStamp,
    ): Boolean {
        val current = currentRevisionStampLocked(targetHostId, resourceId)
        return current == stamp
    }

    private fun isStrictlyNewerRevision(existing: DataRevisionStamp, incoming: DataRevisionStamp): Boolean =
        existing.globalRevision > incoming.globalRevision ||
            existing.hostRevision > incoming.hostRevision ||
            existing.resourceRevision > incoming.resourceRevision

    private fun putCompletedCacheLocked(
        cacheKey: ReadCompletedCacheKey,
        entry: CompletedCacheEntry,
    ) {
        if (completedCache.size >= maxCompletedCacheEntries && cacheKey !in completedCache) {
            completedCache.keys.firstOrNull()?.let { completedCache.remove(it) }
        }
        completedCache[cacheKey] = entry
    }

    public companion object {
        public const val DEFAULT_MAX_COMPLETED_CACHE_ENTRIES: Int = 128
        public const val DEFAULT_HEAVY_RESPONSE_BYTE_THRESHOLD: Long = 512L * 1024L
    }
}
