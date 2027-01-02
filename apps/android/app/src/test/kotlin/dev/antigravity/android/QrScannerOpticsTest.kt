package dev.antigravity.android

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import dev.antigravity.android.ui.pairing.QrScannerFocusZoomPolicy
import dev.antigravity.android.ui.pairing.QrScannerOptics
import dev.antigravity.android.ui.pairing.QrScannerOpticsDecision
import dev.antigravity.android.ui.pairing.UndecodedQrCandidate
import dev.antigravity.android.ui.pairing.computeInitialQrZoomRatio
import dev.antigravity.android.ui.pairing.computeQrAutoZoomTarget
import dev.antigravity.android.ui.pairing.mapRotatedBoundingBoxToViewport
import dev.antigravity.android.ui.pairing.selectPrimaryUndecodedCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrScannerOpticsTest {

    @Test
    fun `initial zoom starts at 1_4x only for reliably calibrated long minimum focus distance`() {
        // 5.5 diopters = ~182 mm minimum focus distance (> 140 mm) -> start gently zoomed in.
        assertEquals(
            1.4f,
            computeInitialQrZoomRatio(
                minZoom = 0.6f,
                maxZoom = 4.0f,
                minimumFocusDistanceDiopters = 5.5f,
                focusDistanceCalibration = CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED,
            ),
            0.01f,
        )
        assertEquals(
            1.4f,
            computeInitialQrZoomRatio(
                minZoom = 1.0f,
                maxZoom = 4.0f,
                minimumFocusDistanceDiopters = 6.5f,
                focusDistanceCalibration = CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE,
            ),
            0.01f,
        )
        // Uncalibrated HAL values are ignored to prevent bogus zoom on budget devices.
        assertEquals(
            1.0f,
            computeInitialQrZoomRatio(
                minZoom = 1.0f,
                maxZoom = 4.0f,
                minimumFocusDistanceDiopters = 5.0f,
                focusDistanceCalibration = CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED,
            ),
            0.01f,
        )
        // Short minimum focus distance (10 diopters = 100 mm) stays at 1.0x.
        assertEquals(
            1.0f,
            computeInitialQrZoomRatio(
                minZoom = 1.0f,
                maxZoom = 4.0f,
                minimumFocusDistanceDiopters = 10.0f,
                focusDistanceCalibration = CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED,
            ),
            0.01f,
        )
        // Fixed focus (0 diopters) or missing metadata stays at 1.0x.
        assertEquals(
            1.0f,
            computeInitialQrZoomRatio(
                minZoom = 1.0f,
                maxZoom = 4.0f,
                minimumFocusDistanceDiopters = 0f,
                focusDistanceCalibration = CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED,
            ),
            0.01f,
        )
    }

    @Test
    fun `auto zoom ignores large blurry QR codes and caps below 2x lens switchover`() {
        // Large blurry QR filling 55% of the viewfinder must never zoom in.
        assertNull(computeQrAutoZoomTarget(1.0f, 1.0f, 4.0f, normalizedCodeMaxSide = 0.55f))
        assertNull(computeQrAutoZoomTarget(1.0f, 1.0f, 4.0f, normalizedCodeMaxSide = 0.24f))
        // Tiny noise artifact (< 2%) is ignored.
        assertNull(computeQrAutoZoomTarget(1.0f, 1.0f, 4.0f, normalizedCodeMaxSide = 0.01f))
        // Genuinely small QR code scales smoothly up by at most 1.6x per step, capped at 1.85x.
        val firstStep = computeQrAutoZoomTarget(1.0f, 1.0f, 4.0f, normalizedCodeMaxSide = 0.14f)
        assertNotNull(firstStep)
        assertEquals(1.6f, firstStep!!, 0.01f)
        val secondStep = computeQrAutoZoomTarget(1.6f, 1.0f, 4.0f, normalizedCodeMaxSide = 0.18f)
        assertNotNull(secondStep)
        assertEquals(QrScannerOptics.AUTO_ZOOM_MAX_RATIO, secondStep!!, 0.01f)
        assertTrue(secondStep < 2.0f)
        // Near cap, micro-jitter steps (< 0.15f) are suppressed.
        assertNull(computeQrAutoZoomTarget(1.75f, 1.0f, 4.0f, normalizedCodeMaxSide = 0.15f))
    }

    @Test
    fun `policy waits for settle, confirmation frames, AF completion, and cooldown before auto zooming`() {
        val policy = QrScannerFocusZoomPolicy(sessionStartMs = 1_000L)
        val smallCode = UndecodedQrCandidate(normalizedMaxSide = 0.14f, centerX = 0.5f, centerY = 0.5f)

        // During initial settle -> None.
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(1_500L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, smallCode),
        )
        // While AF is actively scanning -> None (never interrupt AF).
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(2_000L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN, smallCode),
        )
        // First stable frame -> confirmation frame 1 -> None.
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(2_100L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, smallCode),
        )
        // Second consecutive stable frame -> smooth AutoZoom to 1.6x.
        val zoomDecision = policy.evaluateFrame(
            2_200L,
            1.0f,
            1.0f,
            4.0f,
            false,
            false,
            CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
            smallCode,
        )
        assertTrue(zoomDecision is QrScannerOpticsDecision.AutoZoom)
        assertEquals(1.6f, (zoomDecision as QrScannerOpticsDecision.AutoZoom).targetZoom, 0.01f)

        // During animation or cooldown -> None.
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(2_350L, 1.3f, 1.0f, 4.0f, false, true, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, smallCode),
        )
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(2_700L, 1.6f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, smallCode),
        )
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(2_800L, 1.6f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, smallCode),
        )

        // Manual zoom permanently suppresses auto-zoom.
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(5_000L, 1.2f, 1.0f, 4.0f, true, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, smallCode),
        )
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(5_100L, 1.2f, 1.0f, 4.0f, true, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, smallCode),
        )
    }

    @Test
    fun `large blurry QR triggers targeted refocus instead of zoom and stops hunting after repeated failure`() {
        val policy = QrScannerFocusZoomPolicy(sessionStartMs = 0L)
        val largeBlurry = UndecodedQrCandidate(normalizedMaxSide = 0.52f, centerX = 0.42f, centerY = 0.58f)

        // First sighting starts hold timer; no zoom or premature focus yet.
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(1_000L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, largeBlurry),
        )
        // After hold duration (800 ms) -> targeted refocus on the QR code, never AutoZoom.
        val firstRefocus = policy.evaluateFrame(
            1_850L,
            1.0f,
            1.0f,
            4.0f,
            false,
            false,
            CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
            largeBlurry,
        )
        assertEquals(QrScannerOpticsDecision.Refocus(0.42f, 0.58f), firstRefocus)
        policy.onFocusCompleted(successful = false)

        // Second attempt after cooldown also fails -> budget exhausted (no endless hunting).
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(4_500L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, largeBlurry),
        )
        val secondRefocus = policy.evaluateFrame(
            5_350L,
            1.0f,
            1.0f,
            4.0f,
            false,
            false,
            CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
            largeBlurry,
        )
        assertEquals(QrScannerOpticsDecision.Refocus(0.42f, 0.58f), secondRefocus)
        policy.onFocusCompleted(successful = false)

        // Third attempt suppressed while held still too close.
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(9_000L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, largeBlurry),
        )
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(10_500L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, largeBlurry),
        )

        // Once scene movement restarts CAF (PASSIVE_SCAN), recovery budget resets cleanly.
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(11_000L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN, largeBlurry),
        )
        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(11_500L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, largeBlurry),
        )
        assertEquals(
            QrScannerOpticsDecision.Refocus(0.42f, 0.58f),
            policy.evaluateFrame(12_350L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, largeBlurry),
        )
    }

    @Test
    fun `hardware passive unfocused triggers center recovery after hold duration`() {
        val policy = QrScannerFocusZoomPolicy(sessionStartMs = 0L)

        assertEquals(
            QrScannerOpticsDecision.None,
            policy.evaluateFrame(1_000L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED, null),
        )
        assertEquals(
            QrScannerOpticsDecision.Refocus(0.5f, 0.5f),
            policy.evaluateFrame(2_250L, 1.0f, 1.0f, 4.0f, false, false, CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED, null),
        )
    }

    @Test
    fun `bounding box viewport mapping handles all sensor rotations accurately`() {
        // Sensor 1000x800, centered crop (100, 50, 900, 750) -> crop 800x700.
        // At 90 deg CW: rotated frame is 800x1000, visible crop is left=50, top=100, w=700, h=800.
        val mapped90 = mapRotatedBoundingBoxToViewport(
            boxLeft = 300,
            boxTop = 400,
            boxRight = 500,
            boxBottom = 600,
            sensorWidth = 1000,
            sensorHeight = 800,
            cropLeft = 100,
            cropTop = 50,
            cropRight = 900,
            cropBottom = 750,
            rotationDegrees = 90,
        )
        assertNotNull(mapped90)
        // center = (400, 500) -> ((400-50)/700, (500-100)/800) = (0.5, 0.5)
        assertEquals(0.5f, mapped90!!.centerX, 0.001f)
        assertEquals(0.5f, mapped90.centerY, 0.001f)
        // box is 200x200 -> max(200/700, 200/800) = 200/700
        assertEquals(200f / 700f, mapped90.normalizedMaxSide, 0.001f)

        val mapped0 = mapRotatedBoundingBoxToViewport(
            boxLeft = 400,
            boxTop = 300,
            boxRight = 600,
            boxBottom = 500,
            sensorWidth = 1000,
            sensorHeight = 800,
            cropLeft = 100,
            cropTop = 50,
            cropRight = 900,
            cropBottom = 750,
            rotationDegrees = 0,
        )
        assertNotNull(mapped0)
        assertEquals(0.5f, mapped0!!.centerX, 0.001f)
        assertEquals(0.5f, mapped0.centerY, 0.001f)
        assertEquals(200f / 700f, mapped0.normalizedMaxSide, 0.001f)

        val mapped270 = mapRotatedBoundingBoxToViewport(
            boxLeft = 300,
            boxTop = 400,
            boxRight = 500,
            boxBottom = 600,
            sensorWidth = 1000,
            sensorHeight = 800,
            cropLeft = 100,
            cropTop = 50,
            cropRight = 900,
            cropBottom = 750,
            rotationDegrees = 270,
        )
        assertNotNull(mapped270)
        assertEquals(0.5f, mapped270!!.centerX, 0.001f)
        assertEquals(0.5f, mapped270.centerY, 0.001f)
    }

    @Test
    fun `selectPrimaryUndecodedCandidate prefers the QR code closest to center`() {
        val edge = UndecodedQrCandidate(normalizedMaxSide = 0.20f, centerX = 0.15f, centerY = 0.15f)
        val center = UndecodedQrCandidate(normalizedMaxSide = 0.16f, centerX = 0.48f, centerY = 0.52f)
        val noise = UndecodedQrCandidate(normalizedMaxSide = 0.01f, centerX = 0.50f, centerY = 0.50f)

        assertEquals(center, selectPrimaryUndecodedCandidate(listOf(edge, noise, center)))
    }
}
