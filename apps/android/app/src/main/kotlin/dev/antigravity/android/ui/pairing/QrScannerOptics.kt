package dev.antigravity.android.ui.pairing

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import kotlin.math.hypot

/**
 * Pure optics, autofocus-recovery, and smooth auto-zoom policy for the Android QR scanner.
 *
 * Kept separate from CameraX/Compose bindings so every threshold, coordinate rotation, and
 * anti-hunting guard is deterministically unit-testable on the JVM.
 */
internal object QrScannerOptics {
    /**
     * Stay below 2.0x during automatic zoom so multi-camera Android flagships stay on the main
     * wide sensor's smooth digital zoom instead of switching physical lenses (which freezes the
     * preview and increases minimum focus distance).
     */
    const val AUTO_ZOOM_MAX_RATIO = 1.85f
    const val AUTO_ZOOM_MIN_CODE_SIDE = 0.02f
    const val AUTO_ZOOM_MAX_CODE_SIDE = 0.24f
    const val AUTO_ZOOM_TARGET_CODE_SIDE = 0.30f
    const val AUTO_ZOOM_MIN_STEP = 0.15f
    const val AUTO_ZOOM_MAX_SCALE_PER_STEP = 1.6f

    /**
     * WWDC21 barcode optics rule (matching iOS `RemoteControlQRScannerSheet`): if the back camera's
     * main lens reports a calibrated/approximate minimum focus distance longer than 140 mm, start
     * gently zoomed in so users naturally hold the phone in the sharp focus zone.
     */
    const val LONG_MIN_FOCUS_DISTANCE_MM = 140f
    const val LONG_MIN_FOCUS_INITIAL_ZOOM = 1.4f
    const val LONG_MIN_FOCUS_MAX_INITIAL_ZOOM = 1.5f

    const val INITIAL_SETTLE_MS = 700L
    const val AUTO_ZOOM_COOLDOWN_MS = 1100L
    const val AUTO_ZOOM_CONSECUTIVE_FRAMES = 2
    const val BLUR_REFOCUS_HOLD_MS = 800L
    const val BLUR_REFOCUS_COOLDOWN_MS = 2600L
    const val UNFOCUSED_HOLD_MS = 1200L
    const val UNFOCUSED_REFOCUS_COOLDOWN_MS = 3000L
    const val MAX_CONSECUTIVE_FAILED_REFOCUSES = 2
    const val SMOOTH_ZOOM_DURATION_MS = 240
    const val SMOOTH_ZOOM_MIN_DISPATCH_DELTA = 0.015f
}

internal data class UndecodedQrCandidate(
    val normalizedMaxSide: Float,
    val centerX: Float,
    val centerY: Float,
)

internal sealed interface QrScannerOpticsDecision {
    data object None : QrScannerOpticsDecision

    data class AutoZoom(val targetZoom: Float) : QrScannerOpticsDecision

    data class Refocus(val normalizedX: Float, val normalizedY: Float) : QrScannerOpticsDecision
}

/**
 * Computes the initial zoom ratio on camera bind. Only nudges above 1.0x when the hardware
 * explicitly reports a calibrated or approximate minimum focus distance > 140 mm.
 */
internal fun computeInitialQrZoomRatio(
    minZoom: Float,
    maxZoom: Float,
    minimumFocusDistanceDiopters: Float?,
    focusDistanceCalibration: Int?,
): Float {
    val safeMin = maxOf(1f, minZoom)
    val safeMax = maxOf(safeMin, maxZoom)
    val isReliableCalibration =
        focusDistanceCalibration == CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED ||
            focusDistanceCalibration == CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE
    if (!isReliableCalibration || minimumFocusDistanceDiopters == null || minimumFocusDistanceDiopters <= 0.5f) {
        return safeMin
    }
    val minFocusDistanceMm = 1000f / minimumFocusDistanceDiopters
    return if (minFocusDistanceMm > QrScannerOptics.LONG_MIN_FOCUS_DISTANCE_MM) {
        QrScannerOptics.LONG_MIN_FOCUS_INITIAL_ZOOM.coerceIn(
            safeMin,
            minOf(QrScannerOptics.LONG_MIN_FOCUS_MAX_INITIAL_ZOOM, safeMax),
        )
    } else {
        safeMin
    }
}

/**
 * Computes a smooth auto-zoom target ONLY when an undecoded QR code is genuinely small in the
 * viewfinder (`< 0.24` of the visible viewport). Large blurry QR codes return `null` so the
 * scanner never ratchets zoom up on an out-of-focus close-up.
 */
internal fun computeQrAutoZoomTarget(
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    normalizedCodeMaxSide: Float,
): Float? {
    if (
        !normalizedCodeMaxSide.isFinite() ||
        normalizedCodeMaxSide < QrScannerOptics.AUTO_ZOOM_MIN_CODE_SIDE ||
        normalizedCodeMaxSide >= QrScannerOptics.AUTO_ZOOM_MAX_CODE_SIDE
    ) {
        return null
    }
    val safeMin = maxOf(1f, minZoom)
    val upperBound = minOf(QrScannerOptics.AUTO_ZOOM_MAX_RATIO, maxOf(safeMin, maxZoom))
    val baseZoom = currentZoom.coerceIn(safeMin, upperBound)
    if (upperBound <= baseZoom + QrScannerOptics.AUTO_ZOOM_MIN_STEP) {
        return null
    }
    val desiredScale = minOf(
        QrScannerOptics.AUTO_ZOOM_MAX_SCALE_PER_STEP,
        QrScannerOptics.AUTO_ZOOM_TARGET_CODE_SIDE / normalizedCodeMaxSide,
    )
    val candidate = minOf(upperBound, baseZoom * desiredScale)
    return if (candidate - baseZoom >= QrScannerOptics.AUTO_ZOOM_MIN_STEP) candidate else null
}

/**
 * Maps an ML Kit bounding box (in rotated full-frame coordinates) onto the visible [PreviewView]
 * viewport defined by CameraX's sensor-space [cropLeft]/[cropTop]/[cropRight]/[cropBottom].
 */
internal fun mapRotatedBoundingBoxToViewport(
    boxLeft: Int,
    boxTop: Int,
    boxRight: Int,
    boxBottom: Int,
    sensorWidth: Int,
    sensorHeight: Int,
    cropLeft: Int,
    cropTop: Int,
    cropRight: Int,
    cropBottom: Int,
    rotationDegrees: Int,
): UndecodedQrCandidate? {
    val boxW = boxRight - boxLeft
    val boxH = boxBottom - boxTop
    if (boxW <= 0 || boxH <= 0 || sensorWidth <= 0 || sensorHeight <= 0) return null

    val safeCropLeft = cropLeft.coerceIn(0, sensorWidth)
    val safeCropTop = cropTop.coerceIn(0, sensorHeight)
    val safeCropRight = cropRight.coerceIn(safeCropLeft, sensorWidth)
    val safeCropBottom = cropBottom.coerceIn(safeCropTop, sensorHeight)
    val cropW = safeCropRight - safeCropLeft
    val cropH = safeCropBottom - safeCropTop
    if (cropW <= 0 || cropH <= 0) return null

    val visLeft: Int
    val visTop: Int
    val visW: Int
    val visH: Int
    when (((rotationDegrees % 360) + 360) % 360) {
        90 -> {
            visLeft = sensorHeight - safeCropBottom
            visTop = safeCropLeft
            visW = cropH
            visH = cropW
        }
        180 -> {
            visLeft = sensorWidth - safeCropRight
            visTop = sensorHeight - safeCropBottom
            visW = cropW
            visH = cropH
        }
        270 -> {
            visLeft = safeCropTop
            visTop = sensorWidth - safeCropRight
            visW = cropH
            visH = cropW
        }
        else -> {
            visLeft = safeCropLeft
            visTop = safeCropTop
            visW = cropW
            visH = cropH
        }
    }

    val normalizedMaxSide = maxOf(boxW.toFloat() / visW.toFloat(), boxH.toFloat() / visH.toFloat())
    if (!normalizedMaxSide.isFinite() || normalizedMaxSide <= 0f) return null

    val rawCenterX = (boxLeft + boxRight) * 0.5f
    val rawCenterY = (boxTop + boxBottom) * 0.5f
    val centerX = ((rawCenterX - visLeft) / visW.toFloat()).coerceIn(0.15f, 0.85f)
    val centerY = ((rawCenterY - visTop) / visH.toFloat()).coerceIn(0.15f, 0.85f)
    return UndecodedQrCandidate(
        normalizedMaxSide = normalizedMaxSide,
        centerX = centerX,
        centerY = centerY,
    )
}

/** Picks the undecoded QR candidate closest to the center of the viewfinder. */
internal fun selectPrimaryUndecodedCandidate(
    candidates: List<UndecodedQrCandidate>,
): UndecodedQrCandidate? = candidates
    .filter { it.normalizedMaxSide in QrScannerOptics.AUTO_ZOOM_MIN_CODE_SIDE..0.95f }
    .minByOrNull { hypot((it.centerX - 0.5f).toDouble(), (it.centerY - 0.5f).toDouble()) }

/**
 * Coordinates size-aware smooth auto-zoom and AF-state-aware focus recovery without interrupting
 * active CAF scans or hunting endlessly when held closer than the lens minimum focus distance.
 */
internal class QrScannerFocusZoomPolicy(
    private var sessionStartMs: Long,
) {
    private var consecutiveSmallFrames = 0
    private var lastAutoZoomMs = Long.MIN_VALUE / 2
    private var lastRefocusMs = Long.MIN_VALUE / 2
    private var largeBlurSinceMs: Long? = null
    private var unfocusedSinceMs: Long? = null
    private var consecutiveFailedRefocuses = 0

    fun reset(nowMs: Long) {
        sessionStartMs = nowMs
        consecutiveSmallFrames = 0
        lastAutoZoomMs = Long.MIN_VALUE / 2
        lastRefocusMs = Long.MIN_VALUE / 2
        largeBlurSinceMs = null
        unfocusedSinceMs = null
        consecutiveFailedRefocuses = 0
    }

    fun onCodeDecoded() {
        consecutiveSmallFrames = 0
        largeBlurSinceMs = null
        unfocusedSinceMs = null
        consecutiveFailedRefocuses = 0
    }

    fun onManualFocus(nowMs: Long) {
        lastRefocusMs = nowMs
        consecutiveSmallFrames = 0
        largeBlurSinceMs = null
        unfocusedSinceMs = null
        consecutiveFailedRefocuses = 0
    }

    fun onFocusCompleted(successful: Boolean) {
        if (successful) {
            consecutiveFailedRefocuses = 0
        } else {
            consecutiveFailedRefocuses += 1
        }
    }

    fun evaluateFrame(
        nowMs: Long,
        currentZoom: Float,
        minZoom: Float,
        maxZoom: Float,
        userManuallyAdjustedZoom: Boolean,
        isZoomAnimating: Boolean,
        afState: Int,
        undecodedCandidate: UndecodedQrCandidate?,
    ): QrScannerOpticsDecision {
        if (nowMs - sessionStartMs < QrScannerOptics.INITIAL_SETTLE_MS || isZoomAnimating) {
            consecutiveSmallFrames = 0
            return QrScannerOpticsDecision.None
        }

        // Never interrupt an active autofocus scan; a fresh passive scan also means scene motion
        // restarted CAF, so allow focus recovery again if it later stalls.
        if (afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN ||
            afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN
        ) {
            if (afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN) {
                consecutiveFailedRefocuses = 0
            }
            consecutiveSmallFrames = 0
            largeBlurSinceMs = null
            unfocusedSinceMs = null
            return QrScannerOpticsDecision.None
        }

        // 1. Small undecoded QR code -> smooth bounded auto-zoom after confirmation frames + cooldown.
        if (undecodedCandidate != null &&
            undecodedCandidate.normalizedMaxSide >= QrScannerOptics.AUTO_ZOOM_MIN_CODE_SIDE &&
            undecodedCandidate.normalizedMaxSide < QrScannerOptics.AUTO_ZOOM_MAX_CODE_SIDE
        ) {
            largeBlurSinceMs = null
            unfocusedSinceMs = null
            consecutiveSmallFrames += 1
            if (!userManuallyAdjustedZoom &&
                consecutiveSmallFrames >= QrScannerOptics.AUTO_ZOOM_CONSECUTIVE_FRAMES &&
                nowMs - lastAutoZoomMs >= QrScannerOptics.AUTO_ZOOM_COOLDOWN_MS
            ) {
                val target = computeQrAutoZoomTarget(
                    currentZoom = currentZoom,
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    normalizedCodeMaxSide = undecodedCandidate.normalizedMaxSide,
                )
                if (target != null) {
                    lastAutoZoomMs = nowMs
                    consecutiveSmallFrames = 0
                    return QrScannerOpticsDecision.AutoZoom(target)
                }
            }
            return QrScannerOpticsDecision.None
        }

        consecutiveSmallFrames = 0

        // 2. Large undecoded QR code -> never zoom in; nudge AF/AE onto the QR code itself.
        if (undecodedCandidate != null &&
            undecodedCandidate.normalizedMaxSide >= QrScannerOptics.AUTO_ZOOM_MAX_CODE_SIDE
        ) {
            unfocusedSinceMs = null
            val since = largeBlurSinceMs ?: nowMs.also { largeBlurSinceMs = it }
            if (nowMs - since >= QrScannerOptics.BLUR_REFOCUS_HOLD_MS &&
                nowMs - lastRefocusMs >= QrScannerOptics.BLUR_REFOCUS_COOLDOWN_MS &&
                consecutiveFailedRefocuses < QrScannerOptics.MAX_CONSECUTIVE_FAILED_REFOCUSES
            ) {
                lastRefocusMs = nowMs
                largeBlurSinceMs = null
                return QrScannerOpticsDecision.Refocus(
                    normalizedX = undecodedCandidate.centerX,
                    normalizedY = undecodedCandidate.centerY,
                )
            }
            return QrScannerOpticsDecision.None
        }

        largeBlurSinceMs = null

        // 3. No QR box yet (e.g. heavy blur) while hardware AF reports unfocused -> bounded center nudge.
        val isHardwareUnfocused =
            afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED ||
                afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED
        if (isHardwareUnfocused) {
            val since = unfocusedSinceMs ?: nowMs.also { unfocusedSinceMs = it }
            if (nowMs - since >= QrScannerOptics.UNFOCUSED_HOLD_MS &&
                nowMs - lastRefocusMs >= QrScannerOptics.UNFOCUSED_REFOCUS_COOLDOWN_MS &&
                consecutiveFailedRefocuses < QrScannerOptics.MAX_CONSECUTIVE_FAILED_REFOCUSES
            ) {
                lastRefocusMs = nowMs
                unfocusedSinceMs = null
                return QrScannerOpticsDecision.Refocus(normalizedX = 0.5f, normalizedY = 0.5f)
            }
        } else {
            unfocusedSinceMs = null
        }

        return QrScannerOpticsDecision.None
    }
}
