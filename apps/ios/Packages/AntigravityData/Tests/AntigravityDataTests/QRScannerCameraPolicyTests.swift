import CoreGraphics
import Foundation
import Testing
@testable import AntigravityData

struct QRScannerCameraPolicyTests {
    @Test("Auto-zoom zooms in past 2.5x up to 4.0x for small distant QR codes")
    func zoomsInUpToFourXForOpticalTelephotoHeadroom() {
        let first = QRScannerCameraPolicy.computeAutoZoomDisplayTarget(
            currentDisplayZoom: 1.0,
            maxDisplayZoom: 4.0,
            normalizedCodeMaxSide: 0.12
        )
        #expect(first == 1.8)

        let tele = QRScannerCameraPolicy.computeAutoZoomDisplayTarget(
            currentDisplayZoom: 2.5,
            maxDisplayZoom: 4.0,
            normalizedCodeMaxSide: 0.18
        )
        #expect(tele == 4.0)
    }

    @Test("Auto-zoom respects hardware max display zoom below 4.0x")
    func clampsAutoZoomToHardwareMax() {
        let target = QRScannerCameraPolicy.computeAutoZoomDisplayTarget(
            currentDisplayZoom: 1.5,
            maxDisplayZoom: 2.2,
            normalizedCodeMaxSide: 0.10
        )
        #expect(target == 2.2)
    }

    @Test("Auto-zoom zooms back out when user moves closer to QR code")
    func zoomsOutWhenCodeBecomesLarge() {
        let steppedOut = QRScannerCameraPolicy.computeAutoZoomDisplayTarget(
            currentDisplayZoom: 3.0,
            baselineDisplayZoom: 1.0,
            maxDisplayZoom: 4.0,
            normalizedCodeMaxSide: 0.68
        )
        #expect(steppedOut != nil)
        #expect((steppedOut ?? 3.0) < 2.0)
        #expect((steppedOut ?? 0.0) >= 1.0)

        let snappedToBaseline = QRScannerCameraPolicy.computeAutoZoomDisplayTarget(
            currentDisplayZoom: 1.6,
            baselineDisplayZoom: 1.0,
            maxDisplayZoom: 4.0,
            normalizedCodeMaxSide: 0.80
        )
        #expect(snappedToBaseline == 1.0)
    }

    @Test("Auto-zoom respects elevated baseline zoom on non-macro long-MFD wide cameras")
    func respectsBaselineDisplayZoomFloor() {
        let reset = QRScannerCameraPolicy.computeAutoZoomDisplayTarget(
            currentDisplayZoom: 2.4,
            baselineDisplayZoom: 1.5,
            maxDisplayZoom: 4.0,
            normalizedCodeMaxSide: 0.80
        )
        #expect(reset == 1.5)

        let alreadyAtBaseline = QRScannerCameraPolicy.computeAutoZoomDisplayTarget(
            currentDisplayZoom: 1.5,
            baselineDisplayZoom: 1.5,
            maxDisplayZoom: 4.0,
            normalizedCodeMaxSide: 0.80
        )
        #expect(alreadyAtBaseline == nil)
    }

    @Test("Auto-zoom stays stable inside the comfortable middle band")
    func deadbandPreventsZoomHunting() {
        let middle = QRScannerCameraPolicy.computeAutoZoomDisplayTarget(
            currentDisplayZoom: 2.0,
            maxDisplayZoom: 4.0,
            normalizedCodeMaxSide: 0.35
        )
        #expect(middle == nil)
    }

    @Test("No-code reset returns to baseline only after inactivity delay when zoomed in")
    func resetsZoomAfterNoCodeTimeout() {
        let tooSoon = QRScannerCameraPolicy.computeNoCodeResetZoomTarget(
            currentDisplayZoom: 2.5,
            baselineDisplayZoom: 1.0,
            maxDisplayZoom: 4.0,
            secondsSinceLastCodeObservation: 1.5
        )
        #expect(tooSoon == nil)

        let timedOut = QRScannerCameraPolicy.computeNoCodeResetZoomTarget(
            currentDisplayZoom: 2.5,
            baselineDisplayZoom: 1.0,
            maxDisplayZoom: 4.0,
            secondsSinceLastCodeObservation: QRScannerCameraPolicy.noCodeZoomResetDelaySeconds
        )
        #expect(timedOut == 1.0)

        let alreadyAtBaseline = QRScannerCameraPolicy.computeNoCodeResetZoomTarget(
            currentDisplayZoom: 1.0,
            baselineDisplayZoom: 1.0,
            maxDisplayZoom: 4.0,
            secondsSinceLastCodeObservation: 5.0
        )
        #expect(alreadyAtBaseline == nil)
    }

    @Test("Center Vision region of interest is a valid centered 60% normalized square")
    func centerVisionROIIsValid() {
        let roi = QRScannerCameraPolicy.centerVisionRegionOfInterest
        #expect(roi.minX >= 0 && roi.minY >= 0)
        #expect(roi.maxX <= 1 && roi.maxY <= 1)
        #expect(abs(roi.midX - 0.5) < 0.0001)
        #expect(abs(roi.midY - 0.5) < 0.0001)
        #expect(abs(roi.width - 0.6) < 0.0001)
        #expect(abs(roi.height - 0.6) < 0.0001)
    }

    @Test("Subject-area change recenters off-center metering even when already in continuous AF/AE")
    func recentersOffCenterContinuousMetering() {
        #expect(
            QRScannerCameraPolicy.shouldRecenterMeteringOnSubjectAreaChange(
                isContinuousFocus: true,
                isContinuousExposure: true,
                focusPointOfInterest: CGPoint(x: 0.2, y: 0.8),
                exposurePointOfInterest: CGPoint(x: 0.5, y: 0.5)
            )
        )
        #expect(
            QRScannerCameraPolicy.shouldRecenterMeteringOnSubjectAreaChange(
                isContinuousFocus: true,
                isContinuousExposure: true,
                focusPointOfInterest: CGPoint(x: 0.5, y: 0.5),
                exposurePointOfInterest: CGPoint(x: 0.85, y: 0.25)
            )
        )
        #expect(
            !QRScannerCameraPolicy.shouldRecenterMeteringOnSubjectAreaChange(
                isContinuousFocus: true,
                isContinuousExposure: true,
                focusPointOfInterest: CGPoint(x: 0.5, y: 0.5),
                exposurePointOfInterest: CGPoint(x: 0.5, y: 0.5)
            )
        )
        #expect(
            QRScannerCameraPolicy.shouldRecenterMeteringOnSubjectAreaChange(
                isContinuousFocus: false,
                isContinuousExposure: true,
                focusPointOfInterest: CGPoint(x: 0.5, y: 0.5),
                exposurePointOfInterest: CGPoint(x: 0.5, y: 0.5)
            )
        )
    }
}
