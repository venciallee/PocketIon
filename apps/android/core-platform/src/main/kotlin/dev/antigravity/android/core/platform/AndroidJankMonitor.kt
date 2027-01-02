package dev.antigravity.android.core.platform

import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/** One recorded UI frame stall / jank sample for Developer Options. */
data class AndroidJankEvent(
    val timestampEpochMs: Long,
    val durationMs: Double,
    val screenTag: String,
    val severity: String,
)

/** Immutable snapshot of Android frame jank metrics. */
data class AndroidJankSnapshot(
    val isMonitoring: Boolean = false,
    val refreshRateHz: Int = 60,
    val totalFrames: Long = 0L,
    val jankyFrames: Long = 0L,
    val severeJankFrames: Long = 0L,
    val frozenFrames: Long = 0L,
    val maxFrameMs: Double = 0.0,
    val recentFps: Int = 0,
    val recentEvents: List<AndroidJankEvent> = emptyList(),
) {
    val jankPercent: Double
        get() = if (totalFrames <= 0L) 0.0 else (jankyFrames.toDouble() * 100.0) / totalFrames.toDouble()
}

/**
 * Opt-in Choreographer frame-interval monitor for Developer Options.
 *
 * Strictly inert (zero callbacks posted) until [setEnabled] is turned on.
 */
object AndroidJankMonitor {
    private const val MAX_RECENT_EVENTS = 20
    private const val SEVERE_JANK_MS = 100.0
    private const val FROZEN_FRAME_MS = 500.0
    private const val MAX_SANE_GAP_MS = 10_000.0

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _snapshot = MutableStateFlow(AndroidJankSnapshot())
    val snapshot: StateFlow<AndroidJankSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var currentScreenTag: String = "App"

    private var enabled: Boolean = false
    private var refreshRateHz: Float = 60f
    private var lastFrameNanos: Long = 0L
    private var totalFrames: Long = 0L
    private var jankyFrames: Long = 0L
    private var severeJankFrames: Long = 0L
    private var frozenFrames: Long = 0L
    private var maxFrameMs: Double = 0.0
    private var recentFps: Int = 0
    private var fpsWindowStartNanos: Long = 0L
    private var fpsWindowFrames: Int = 0
    private val recentEvents = ArrayDeque<AndroidJankEvent>(MAX_RECENT_EVENTS + 1)

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val keepRunning = synchronized(lock) {
                if (!enabled) return@synchronized false
                onFrameLocked(frameTimeNanos)
                true
            }
            if (keepRunning) {
                runCatching { Choreographer.getInstance().postFrameCallback(this) }
            }
        }
    }

    fun setCurrentScreen(screenTag: String) {
        val clean = screenTag.trim().take(32)
        if (clean.isNotEmpty()) currentScreenTag = clean
    }

    fun setEnabled(shouldEnable: Boolean, displayRefreshRateHz: Float = 60f) {
        val safeHz = displayRefreshRateHz.coerceIn(30f, 240f)
        val shouldStart: Boolean
        val shouldStop: Boolean
        synchronized(lock) {
            refreshRateHz = safeHz
            shouldStart = shouldEnable && !enabled
            shouldStop = !shouldEnable && enabled
            enabled = shouldEnable
            if (shouldStart || shouldStop) {
                lastFrameNanos = 0L
                fpsWindowStartNanos = 0L
                fpsWindowFrames = 0
            }
            publishSnapshotLocked()
        }
        if (shouldStart) {
            postOnMain {
                runCatching { Choreographer.getInstance().postFrameCallback(frameCallback) }
            }
        } else if (shouldStop) {
            postOnMain {
                runCatching { Choreographer.getInstance().removeFrameCallback(frameCallback) }
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            lastFrameNanos = 0L
            totalFrames = 0L
            jankyFrames = 0L
            severeJankFrames = 0L
            frozenFrames = 0L
            maxFrameMs = 0.0
            recentFps = 0
            fpsWindowStartNanos = 0L
            fpsWindowFrames = 0
            recentEvents.clear()
            publishSnapshotLocked()
        }
    }

    /** Pure frame-sample entry point so JVM unit tests can verify jank math without a live Choreographer. */
    internal fun recordFrameDeltaForTesting(deltaMs: Double, nowEpochMs: Long, screenTag: String = currentScreenTag) {
        synchronized(lock) {
            currentScreenTag = screenTag
            processFrameDeltaLocked(deltaMs, nowEpochMs)
            publishSnapshotLocked()
        }
    }

    fun formatReportLines(nowEpochMs: Long = System.currentTimeMillis()): String {
        val s = _snapshot.value
        val pctTenths = (s.jankPercent * 10.0).roundToInt()
        val maxTenths = (s.maxFrameMs * 10.0).roundToInt()
        return buildString {
            appendLine(
                "Jank Monitor: enabled=${s.isMonitoring} hz=${s.refreshRateHz} fps=${s.recentFps} " +
                    "frames=${s.totalFrames} jank=${s.jankyFrames} (${pctTenths / 10}.${pctTenths % 10}%) " +
                    "severe>100ms=${s.severeJankFrames} frozen>500ms=${s.frozenFrames} " +
                    "max=${maxTenths / 10}.${maxTenths % 10}ms",
            )
            if (s.recentEvents.isNotEmpty()) {
                appendLine("Recent Frame Stalls (${s.recentEvents.size}):")
                for (ev in s.recentEvents.take(10)) {
                    val ageSec = ((nowEpochMs - ev.timestampEpochMs).coerceAtLeast(0L)) / 1_000L
                    val msTenths = (ev.durationMs * 10.0).roundToInt()
                    appendLine("  [-${ageSec}s] ${ev.screenTag} ${msTenths / 10}.${msTenths % 10}ms (${ev.severity})")
                }
            }
        }.trimEnd()
    }

    fun readMemorySummary(): String {
        val rt = Runtime.getRuntime()
        val usedMb = ((rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)) / (1024L * 1024L)
        val maxMb = rt.maxMemory() / (1024L * 1024L)
        val nativeMb = runCatching { Debug.getNativeHeapAllocatedSize() / (1024L * 1024L) }.getOrDefault(0L)
        return "JVM ${usedMb}/${maxMb} MB · Native ${nativeMb} MB"
    }

    private fun onFrameLocked(frameTimeNanos: Long) {
        if (lastFrameNanos == 0L) {
            lastFrameNanos = frameTimeNanos
            fpsWindowStartNanos = frameTimeNanos
            fpsWindowFrames = 0
            return
        }
        val deltaMs = (frameTimeNanos - lastFrameNanos) / 1_000_000.0
        lastFrameNanos = frameTimeNanos
        // Ignore app-backgrounded gaps > 10s so resuming does not look like a 10s freeze.
        if (deltaMs <= 0.0 || deltaMs > MAX_SANE_GAP_MS) {
            fpsWindowStartNanos = frameTimeNanos
            fpsWindowFrames = 0
            return
        }
        fpsWindowFrames += 1
        val windowElapsedNs = frameTimeNanos - fpsWindowStartNanos
        val shouldPublishFps = windowElapsedNs >= 1_000_000_000L
        if (shouldPublishFps) {
            recentFps = ((fpsWindowFrames * 1_000_000_000.0) / windowElapsedNs.toDouble()).roundToInt()
            fpsWindowStartNanos = frameTimeNanos
            fpsWindowFrames = 0
        }
        val wasJanky = processFrameDeltaLocked(deltaMs, System.currentTimeMillis())
        if (shouldPublishFps || wasJanky || totalFrames % 30L == 0L) {
            publishSnapshotLocked()
        }
    }

    private fun processFrameDeltaLocked(deltaMs: Double, nowEpochMs: Long): Boolean {
        totalFrames += 1L
        if (deltaMs > maxFrameMs) maxFrameMs = deltaMs
        val expectedFrameMs = 1_000.0 / refreshRateHz.toDouble()
        val jankThresholdMs = maxOf(20.0, expectedFrameMs * 1.5)
        if (deltaMs < jankThresholdMs) return false

        jankyFrames += 1L
        val severity = when {
            deltaMs >= FROZEN_FRAME_MS -> {
                frozenFrames += 1L
                severeJankFrames += 1L
                "frozen"
            }
            deltaMs >= SEVERE_JANK_MS -> {
                severeJankFrames += 1L
                "severe"
            }
            else -> "jank"
        }
        recentEvents.addFirst(
            AndroidJankEvent(
                timestampEpochMs = nowEpochMs,
                durationMs = deltaMs,
                screenTag = currentScreenTag,
                severity = severity,
            ),
        )
        while (recentEvents.size > MAX_RECENT_EVENTS) {
            recentEvents.removeLast()
        }
        return true
    }

    private fun publishSnapshotLocked() {
        _snapshot.value = AndroidJankSnapshot(
            isMonitoring = enabled,
            refreshRateHz = refreshRateHz.roundToInt(),
            totalFrames = totalFrames,
            jankyFrames = jankyFrames,
            severeJankFrames = severeJankFrames,
            frozenFrames = frozenFrames,
            maxFrameMs = maxFrameMs,
            recentFps = recentFps,
            recentEvents = recentEvents.toList(),
        )
    }

    private fun postOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
