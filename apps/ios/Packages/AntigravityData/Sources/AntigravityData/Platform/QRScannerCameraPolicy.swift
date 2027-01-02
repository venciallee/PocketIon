import CoreGraphics
import Foundation

/// Pure zoom, ROI, and metering policies for the iOS QR scanner camera controller.
public enum QRScannerCameraPolicy {
    /// Allows multi-cam iPhones (e.g. `.builtInTripleCamera` with 3.0x optical telephoto)
    /// to smoothly switch onto optical telephoto for small desktop-monitor QR codes.
    public static let maxAutoZoomCeiling: CGFloat = 4.0

    /// Center 60% square in normalized Vision coordinates (`[0, 1] x [0, 1]`).
    /// Symmetric around `(0.5, 0.5)` so full-frame fallback crops cleanly with zero buffer copy.
    public static let centerVisionRegionOfInterest = CGRect(x: 0.2, y: 0.2, width: 0.6, height: 0.6)

    /// Minimum interval between center-ROI Vision fallback passes.
    public static let centerROIFallbackThrottleSeconds: TimeInterval = 0.50

    /// Delay without any QR observation before resetting an auto-zoomed camera back to baseline zoom.
    public static let noCodeZoomResetDelaySeconds: TimeInterval = 2.5

    /// Computes a bidirectional auto-zoom display target for an observed undecoded QR bounding box.
    /// - Returns: New display zoom factor to ramp toward, or `nil` when within the stable deadband.
    public static func computeAutoZoomDisplayTarget(
        currentDisplayZoom: CGFloat,
        baselineDisplayZoom: CGFloat = 1.0,
        maxDisplayZoom: CGFloat,
        normalizedCodeMaxSide: CGFloat
    ) -> CGFloat? {
        guard normalizedCodeMaxSide > 0.01 else {
            return nil
        }

        let floorZoom = max(1.0, min(baselineDisplayZoom, maxDisplayZoom))
        let maxAutoZoom = min(maxAutoZoomCeiling, max(floorZoom, maxDisplayZoom))

        if normalizedCodeMaxSide < 0.24 {
            guard maxAutoZoom > currentDisplayZoom + 0.15 else {
                return nil
            }
            let desiredScale = min(1.8, 0.30 / normalizedCodeMaxSide)
            let candidate = min(maxAutoZoom, currentDisplayZoom * desiredScale)
            guard candidate - currentDisplayZoom >= 0.15 else {
                return nil
            }
            return candidate
        }

        if normalizedCodeMaxSide >= 0.62 {
            guard currentDisplayZoom > floorZoom + 0.05 else {
                return nil
            }
            let desiredScale = max(0.5, 0.40 / normalizedCodeMaxSide)
            let rawCandidate = max(floorZoom, currentDisplayZoom * desiredScale)
            let candidate = rawCandidate <= floorZoom + 0.08 ? floorZoom : rawCandidate
            guard currentDisplayZoom - candidate >= 0.12 || candidate == floorZoom else {
                return nil
            }
            return candidate
        }

        return nil
    }

    /// Resets auto-zoom back to `baselineDisplayZoom` when zoomed in and no QR has been observed recently.
    public static func computeNoCodeResetZoomTarget(
        currentDisplayZoom: CGFloat,
        baselineDisplayZoom: CGFloat = 1.0,
        maxDisplayZoom: CGFloat,
        secondsSinceLastCodeObservation: TimeInterval
    ) -> CGFloat? {
        let floorZoom = max(1.0, min(baselineDisplayZoom, maxDisplayZoom))
        guard currentDisplayZoom > floorZoom + 0.05,
              secondsSinceLastCodeObservation >= noCodeZoomResetDelaySeconds else {
            return nil
        }
        return floorZoom
    }

    /// Returns `true` when a normalized capture-device point of interest is away from center `(0.5, 0.5)`.
    public static func isPointOffCenter(_ point: CGPoint, tolerance: CGFloat = 0.02) -> Bool {
        abs(point.x - 0.5) > tolerance || abs(point.y - 0.5) > tolerance
    }

    /// Returns `true` when a subject-area change should recenter AF/AE to `(0.5, 0.5)` in continuous mode.
    public static func shouldRecenterMeteringOnSubjectAreaChange(
        isContinuousFocus: Bool,
        isContinuousExposure: Bool,
        focusPointOfInterest: CGPoint?,
        exposurePointOfInterest: CGPoint?
    ) -> Bool {
        if !isContinuousFocus || !isContinuousExposure {
            return true
        }
        if let focusPointOfInterest, isPointOffCenter(focusPointOfInterest) {
            return true
        }
        if let exposurePointOfInterest, isPointOffCenter(exposurePointOfInterest) {
            return true
        }
        return false
    }
}
