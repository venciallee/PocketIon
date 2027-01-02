package dev.antigravity.android

import dev.antigravity.android.ui.pairing.QR_AUTO_ZOOM_MAX_RATIO
import dev.antigravity.android.ui.pairing.QR_AUTO_ZOOM_MIN_RATIO
import dev.antigravity.android.ui.pairing.QR_CENTER_AF_PERIOD_MS
import dev.antigravity.android.ui.pairing.QR_ROI_FALLBACK_FRAME_STRIDE
import dev.antigravity.android.ui.pairing.QR_ROI_FALLBACK_MIN_INTERVAL_MS
import dev.antigravity.android.ui.pairing.QR_USER_TAP_AF_COOLDOWN_MS
import dev.antigravity.android.ui.pairing.QrCropRect
import dev.antigravity.android.ui.pairing.computeQrCenterRoiCropRect
import dev.antigravity.android.ui.pairing.computeSuggestedQrZoomRatio
import dev.antigravity.android.ui.pairing.shouldRunQrCenterRoiFallback
import dev.antigravity.android.ui.pairing.shouldTriggerPeriodicCenterAfAe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrScannerCameraPolicyTest {

    // region computeSuggestedQrZoomRatio

    @Test
    fun `auto zoom zooms in up to 4x optical telephoto ceiling`() {
        assertEquals(
            1.8f,
            computeSuggestedQrZoomRatio(suggestedZoom = 1.8f, currentZoom = 1.0f, minZoom = 0.6f, maxZoom = 10.0f)!!,
            0.001f,
        )
        assertEquals(
            3.0f,
            computeSuggestedQrZoomRatio(suggestedZoom = 3.0f, currentZoom = 1.8f, minZoom = 0.6f, maxZoom = 10.0f)!!,
            0.001f,
        )
        assertEquals(
            QR_AUTO_ZOOM_MAX_RATIO,
            computeSuggestedQrZoomRatio(suggestedZoom = 5.5f, currentZoom = 2.0f, minZoom = 0.6f, maxZoom = 10.0f)!!,
            0.001f,
        )
    }

    @Test
    fun `auto zoom clamps to hardware maxZoom when lower than 4x`() {
        assertEquals(
            2.6f,
            computeSuggestedQrZoomRatio(suggestedZoom = 3.8f, currentZoom = 1.0f, minZoom = 1.0f, maxZoom = 2.6f)!!,
            0.001f,
        )
    }

    @Test
    fun `auto zoom allows zooming out when delta exceeds deadband`() {
        assertEquals(
            1.98f,
            computeSuggestedQrZoomRatio(suggestedZoom = 1.98f, currentZoom = 2.35f, minZoom = 0.6f, maxZoom = 10.0f)!!,
            0.001f,
        )
        assertEquals(
            2.1f,
            computeSuggestedQrZoomRatio(suggestedZoom = 2.1f, currentZoom = 3.5f, minZoom = 1.0f, maxZoom = 4.0f)!!,
            0.001f,
        )
    }

    @Test
    fun `auto zoom resets cleanly to 1x from zoomed state`() {
        assertEquals(
            QR_AUTO_ZOOM_MIN_RATIO,
            computeSuggestedQrZoomRatio(suggestedZoom = 1.0f, currentZoom = 2.35f, minZoom = 0.6f, maxZoom = 10.0f)!!,
            0.001f,
        )
        // Small reset from 1.08x is still honored even though delta (0.08) is inside the 0.12 deadband.
        assertEquals(
            QR_AUTO_ZOOM_MIN_RATIO,
            computeSuggestedQrZoomRatio(suggestedZoom = 1.0f, currentZoom = 1.08f, minZoom = 0.6f, maxZoom = 10.0f)!!,
            0.001f,
        )
        // Auto-zoom floor never drops below 1.0x even when hardware supports 0.6x ultra-wide.
        assertEquals(
            QR_AUTO_ZOOM_MIN_RATIO,
            computeSuggestedQrZoomRatio(suggestedZoom = 0.7f, currentZoom = 2.0f, minZoom = 0.6f, maxZoom = 10.0f)!!,
            0.001f,
        )
    }

    @Test
    fun `auto zoom ignores deadband jitter and redundant resets`() {
        assertNull(computeSuggestedQrZoomRatio(suggestedZoom = 1.05f, currentZoom = 1.0f, minZoom = 0.6f, maxZoom = 4.0f))
        assertNull(computeSuggestedQrZoomRatio(suggestedZoom = 2.45f, currentZoom = 2.35f, minZoom = 1.0f, maxZoom = 4.0f))
        assertNull(computeSuggestedQrZoomRatio(suggestedZoom = 2.26f, currentZoom = 2.35f, minZoom = 1.0f, maxZoom = 4.0f))
        assertNull(computeSuggestedQrZoomRatio(suggestedZoom = 1.0f, currentZoom = 1.0f, minZoom = 0.6f, maxZoom = 4.0f))
        assertNull(computeSuggestedQrZoomRatio(suggestedZoom = 1.0f, currentZoom = 1.03f, minZoom = 0.6f, maxZoom = 4.0f))
        assertNull(computeSuggestedQrZoomRatio(suggestedZoom = Float.NaN, currentZoom = 1.0f, minZoom = 1.0f, maxZoom = 4.0f))
        assertNull(computeSuggestedQrZoomRatio(suggestedZoom = 2.0f, currentZoom = Float.POSITIVE_INFINITY, minZoom = 1.0f, maxZoom = 4.0f))
    }

    // endregion

    // region computeQrCenterRoiCropRect

    @Test
    fun `center ROI crop computes centered 55 percent region for 4 by 3 and 16 by 9 frames`() {
        val fourByThree = computeQrCenterRoiCropRect(imageWidth = 1920, imageHeight = 1440)
        assertEquals(QrCropRect(left = 432, top = 324, width = 1056, height = 792), fourByThree)
        assertInBounds(fourByThree!!, 1920, 1440)

        val sixteenByNine = computeQrCenterRoiCropRect(imageWidth = 1920, imageHeight = 1080)
        assertEquals(QrCropRect(left = 432, top = 243, width = 1056, height = 594), sixteenByNine)
        assertInBounds(sixteenByNine!!, 1920, 1080)
    }

    @Test
    fun `center ROI crop centers inside portrait and landscape ViewPort cropRects`() {
        val portraitViewport = computeQrCenterRoiCropRect(
            imageWidth = 1080,
            imageHeight = 1920,
            cropLeft = 0,
            cropTop = 420,
            cropRight = 1080,
            cropBottom = 1500,
        )
        assertNotNull(portraitViewport)
        assertEquals(QrCropRect(left = 243, top = 663, width = 594, height = 594), portraitViewport)
        assertInBounds(portraitViewport!!, 1080, 1920)

        val landscapeViewport = computeQrCenterRoiCropRect(
            imageWidth = 1920,
            imageHeight = 1440,
            cropLeft = 356,
            cropTop = 0,
            cropRight = 1563,
            cropBottom = 1440,
        )
        assertNotNull(landscapeViewport)
        assertInBounds(landscapeViewport!!, 1920, 1440)
        assertTrue(landscapeViewport.left >= 356 && landscapeViewport.right <= 1563)
        assertEquals((356 + 1563) / 2, (landscapeViewport.left + landscapeViewport.right) / 2, 1)
        assertEquals(720, (landscapeViewport.top + landscapeViewport.bottom) / 2, 1)
    }

    @Test
    fun `center ROI crop safely handles invalid, out-of-bounds, and tiny inputs`() {
        assertNull(computeQrCenterRoiCropRect(imageWidth = 0, imageHeight = 1440))
        assertNull(computeQrCenterRoiCropRect(imageWidth = 1920, imageHeight = -10))

        // Inverted cropRect falls back to full frame.
        val inverted = computeQrCenterRoiCropRect(
            imageWidth = 1920,
            imageHeight = 1440,
            cropLeft = 900,
            cropTop = 800,
            cropRight = 400,
            cropBottom = 200,
        )
        assertEquals(QrCropRect(left = 432, top = 324, width = 1056, height = 792), inverted)

        // Out-of-bounds cropRect clamps cleanly to image bounds.
        val outOfBounds = computeQrCenterRoiCropRect(
            imageWidth = 1920,
            imageHeight = 1440,
            cropLeft = -100,
            cropTop = -50,
            cropRight = 3000,
            cropBottom = 2500,
        )
        assertNotNull(outOfBounds)
        assertInBounds(outOfBounds!!, 1920, 1440)

        // Tiny image stays strictly in bounds.
        val tiny = computeQrCenterRoiCropRect(imageWidth = 120, imageHeight = 90)
        assertEquals(QrCropRect(left = 0, top = 0, width = 120, height = 90), tiny)
        assertInBounds(tiny!!, 120, 90)
    }

    // endregion

    // region shouldRunQrCenterRoiFallback

    @Test
    fun `ROI fallback enforces both frame stride and minimum time interval`() {
        assertFalse(
            shouldRunQrCenterRoiFallback(
                framesSinceLastRoi = QR_ROI_FALLBACK_FRAME_STRIDE - 1,
                nowMs = 1000L,
                lastRoiRunMs = -1L,
            ),
        )
        assertTrue(
            shouldRunQrCenterRoiFallback(
                framesSinceLastRoi = QR_ROI_FALLBACK_FRAME_STRIDE,
                nowMs = 1000L,
                lastRoiRunMs = -1L,
            ),
        )
        assertFalse(
            shouldRunQrCenterRoiFallback(
                framesSinceLastRoi = QR_ROI_FALLBACK_FRAME_STRIDE,
                nowMs = 1000L + QR_ROI_FALLBACK_MIN_INTERVAL_MS - 1L,
                lastRoiRunMs = 1000L,
            ),
        )
        assertTrue(
            shouldRunQrCenterRoiFallback(
                framesSinceLastRoi = QR_ROI_FALLBACK_FRAME_STRIDE,
                nowMs = 1000L + QR_ROI_FALLBACK_MIN_INTERVAL_MS,
                lastRoiRunMs = 1000L,
            ),
        )
    }

    // endregion

    // region shouldTriggerPeriodicCenterAfAe

    @Test
    fun `periodic center AF and AE metering respects cadence, active scan state, and user tap cooldown`() {
        // Never metered yet while actively scanning -> trigger immediately.
        assertTrue(
            shouldTriggerPeriodicCenterAfAe(
                isScanningActive = true,
                nowMs = 1000L,
                lastAutoMeteringMs = -1L,
                lastUserTapMs = -1L,
            ),
        )

        // Inactive scanning (QR already captured) -> never trigger.
        assertFalse(
            shouldTriggerPeriodicCenterAfAe(
                isScanningActive = false,
                nowMs = 10_000L,
                lastAutoMeteringMs = 1000L,
                lastUserTapMs = -1L,
            ),
        )

        // Within 3.5s cadence -> skip; at 3.5s -> trigger.
        assertFalse(
            shouldTriggerPeriodicCenterAfAe(
                isScanningActive = true,
                nowMs = 1000L + QR_CENTER_AF_PERIOD_MS - 1L,
                lastAutoMeteringMs = 1000L,
                lastUserTapMs = -1L,
            ),
        )
        assertTrue(
            shouldTriggerPeriodicCenterAfAe(
                isScanningActive = true,
                nowMs = 1000L + QR_CENTER_AF_PERIOD_MS,
                lastAutoMeteringMs = 1000L,
                lastUserTapMs = -1L,
            ),
        )

        // Recent user tap suppresses auto center AF/AE until cooldown elapses.
        val tapMs = 5000L
        assertFalse(
            shouldTriggerPeriodicCenterAfAe(
                isScanningActive = true,
                nowMs = tapMs + QR_USER_TAP_AF_COOLDOWN_MS - 1L,
                lastAutoMeteringMs = 1000L,
                lastUserTapMs = tapMs,
            ),
        )
        assertTrue(
            shouldTriggerPeriodicCenterAfAe(
                isScanningActive = true,
                nowMs = tapMs + QR_USER_TAP_AF_COOLDOWN_MS,
                lastAutoMeteringMs = 1000L,
                lastUserTapMs = tapMs,
            ),
        )
    }

    // endregion

    private fun assertInBounds(rect: QrCropRect, imageWidth: Int, imageHeight: Int) {
        assertTrue("left=${rect.left} must be >= 0", rect.left >= 0)
        assertTrue("top=${rect.top} must be >= 0", rect.top >= 0)
        assertTrue("width=${rect.width} must be >= 1", rect.width >= 1)
        assertTrue("height=${rect.height} must be >= 1", rect.height >= 1)
        assertTrue("right=${rect.right} must be <= $imageWidth", rect.right <= imageWidth)
        assertTrue("bottom=${rect.bottom} must be <= $imageHeight", rect.bottom <= imageHeight)
    }

    private fun assertEquals(expected: Int, actual: Int, delta: Int) {
        assertTrue("expected=$expected actual=$actual delta=$delta", kotlin.math.abs(expected - actual) <= delta)
    }
}
