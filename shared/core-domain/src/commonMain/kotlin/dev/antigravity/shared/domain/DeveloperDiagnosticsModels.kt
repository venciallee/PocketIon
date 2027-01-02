package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.NetworkTransferDiagnostics
import dev.antigravity.shared.protocol.SessionTrafficSnapshot

/** Result of clearing rebuildable local caches without signing out. */
public data class LocalCacheClearResult(
    public val reclaimedBytes: Long = 0L,
)

/** Immutable L1/L2 cache hit-rate snapshot surfaced in Developer Options. */
public data class CacheHitCountersSnapshot(
    public val l1Hits: Long = 0L,
    public val l2Hits: Long = 0L,
    public val misses: Long = 0L,
) {
    public val totalLookups: Long
        get() = l1Hits + l2Hits + misses

    public val hitRatePercent: Int
        get() = if (totalLookups <= 0L) 0 else (((l1Hits + l2Hits) * 100L) / totalLookups).toInt()
}

/** Shared filter presets for the Developer Options protocol log viewer. */
public enum class DeveloperProtocolLogFilter(public val label: String) {
    ALL("All"),
    NET_TRANSFER("NetTransfer"),
    STEP_SYNC("StepSync"),
    CHAT_SEND("ChatSend"),
    ERROR("Error");

    public fun matches(line: String): Boolean = when (this) {
        ALL -> true
        NET_TRANSFER -> line.contains("NetTransfer", ignoreCase = true) ||
            line.contains("Large Transfers", ignoreCase = true) ||
            line.contains("MB", ignoreCase = false)
        STEP_SYNC -> line.contains("StepSync", ignoreCase = true) ||
            line.contains("CloudList", ignoreCase = true) ||
            line.contains("Stream", ignoreCase = true)
        CHAT_SEND -> line.contains("ChatSend", ignoreCase = true) ||
            line.contains("CloudSend", ignoreCase = true) ||
            line.contains("SendMsg", ignoreCase = true) ||
            line.contains("StartCascade", ignoreCase = true)
        ERROR -> line.contains("fail", ignoreCase = true) ||
            line.contains("err=", ignoreCase = true) ||
            line.contains("timeout", ignoreCase = true) ||
            line.contains("unauthorized", ignoreCase = true) ||
            line.contains("throw", ignoreCase = true) ||
            line.contains("exhausted", ignoreCase = true) ||
            line.contains("http-4", ignoreCase = true) ||
            line.contains("http-5", ignoreCase = true) ||
            line.contains("dead", ignoreCase = true)
    }
}

/** Result of one Version tap in About for unlocking Developer Options (5 rapid taps). */
public data class DeveloperUnlockTapOutcome(
    public val tapCount: Int,
    public val remainingTaps: Int,
    public val didUnlockNow: Boolean,
    public val shouldShowCountdown: Boolean,
)

/** Shared 5-tap Version unlock state machine used identically on iOS and Android About screens. */
public class DeveloperUnlockTapTracker(
    private val requiredTaps: Int = REQUIRED_TAPS,
    private val windowMs: Long = TAP_WINDOW_MS,
    private val countdownStartTap: Int = COUNTDOWN_START_TAP,
) {
    private var tapCount: Int = 0
    private var lastTapAtMs: Long = Long.MIN_VALUE

    public fun registerTap(nowMs: Long, alreadyUnlocked: Boolean): DeveloperUnlockTapOutcome {
        if (alreadyUnlocked) {
            tapCount = 0
            lastTapAtMs = nowMs
            return DeveloperUnlockTapOutcome(
                tapCount = 0,
                remainingTaps = 0,
                didUnlockNow = false,
                shouldShowCountdown = false,
            )
        }
        if (lastTapAtMs == Long.MIN_VALUE || (nowMs - lastTapAtMs) > windowMs || (nowMs - lastTapAtMs) < 0L) {
            tapCount = 1
        } else {
            tapCount += 1
        }
        lastTapAtMs = nowMs
        if (tapCount >= requiredTaps) {
            tapCount = 0
            return DeveloperUnlockTapOutcome(
                tapCount = requiredTaps,
                remainingTaps = 0,
                didUnlockNow = true,
                shouldShowCountdown = false,
            )
        }
        val remaining = (requiredTaps - tapCount).coerceAtLeast(1)
        return DeveloperUnlockTapOutcome(
            tapCount = tapCount,
            remainingTaps = remaining,
            didUnlockNow = false,
            shouldShowCountdown = tapCount >= countdownStartTap,
        )
    }

    public fun reset() {
        tapCount = 0
        lastTapAtMs = Long.MIN_VALUE
    }

    public companion object {
        public const val REQUIRED_TAPS: Int = 5
        public const val TAP_WINDOW_MS: Long = 2_000L
        public const val COUNTDOWN_START_TAP: Int = 3
    }
}

/** Shared formatter for the Developer Options sanitized diagnostic bundle. */
public object DeveloperDiagnosticsFormatter {
    public fun formatBundle(
        appVersion: String,
        osVersion: String,
        desktopVersion: String?,
        traffic: SessionTrafficSnapshot,
        trafficLines: List<String>,
        connectionReport: String,
        jankReport: String,
        memorySummary: String,
        cacheSummary: String,
    ): String = buildString {
        appendLine("=== PocketIon Diagnostic Bundle (Sanitized) ===")
        appendLine("App: $appVersion | OS: $osVersion" + (desktopVersion?.takeIf { it.isNotBlank() }?.let { " | Desktop: $it" } ?: ""))
        if (memorySummary.isNotBlank()) {
            appendLine("Memory: $memorySummary")
        }
        if (cacheSummary.isNotBlank()) {
            appendLine("Cache: $cacheSummary")
        }
        appendLine()
        appendLine("--- Session Traffic ---")
        if (trafficLines.isNotEmpty()) {
            for (line in trafficLines) appendLine(line)
        } else {
            appendLine(
                "Session Traffic: total=${NetworkTransferDiagnostics.formatByteSize(traffic.totalBytes)} " +
                    "(up=${NetworkTransferDiagnostics.formatByteSize(traffic.uploadBytes)}, " +
                    "down=${NetworkTransferDiagnostics.formatByteSize(traffic.downloadBytes)}) reqs=${traffic.requestCount}",
            )
        }
        if (jankReport.isNotBlank()) {
            appendLine()
            appendLine("--- Jank & Frame Performance ---")
            appendLine(jankReport.trimEnd())
        }
        if (connectionReport.isNotBlank()) {
            appendLine()
            appendLine("--- Network & Connection Diagnostics ---")
            appendLine(connectionReport.trimEnd())
        }
    }.trimEnd()

    public fun filterProtocolLogs(
        entries: List<String>,
        filter: DeveloperProtocolLogFilter,
        query: String,
    ): List<String> {
        val needle = query.trim()
        return entries.filter { line ->
            filter.matches(line) && (needle.isEmpty() || line.contains(needle, ignoreCase = true))
        }
    }
}
