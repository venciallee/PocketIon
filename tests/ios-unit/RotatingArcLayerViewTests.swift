import AntigravityData
import UIKit
import XCTest
@testable import PocketIon

@MainActor
final class RotatingArcLayerViewTests: XCTestCase {
    private func makeViewInWindow() -> (UIWindow, CoreAnimationRotatingArcView.RotatingArcLayerView) {
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 120, height: 120))
        let view = CoreAnimationRotatingArcView.RotatingArcLayerView(frame: CGRect(x: 0, y: 0, width: 16, height: 16))
        window.addSubview(view)
        window.isHidden = false
        view.layoutIfNeeded()
        return (window, view)
    }

    private func configureSpinner(
        _ view: CoreAnimationRotatingArcView.RotatingArcLayerView,
        duration: CFTimeInterval = PocketIonSpec.Motion.Ring.turn,
        variableSweep: Bool = true,
        isAnimated: Bool = true
    ) {
        view.configure(
            size: PocketIonSpec.Ring.inline,
            trackColor: UIColor.secondaryLabel.withAlphaComponent(0.16),
            trackWidth: 1.6,
            arcColor: UIColor.label,
            arcWidth: 1.6,
            arcFraction: CGFloat(PocketIonMotionSpec.ringArcMaxFraction),
            startAngleDegrees: -90.0,
            duration: duration,
            variableSweep: variableSweep,
            isAnimated: isAnimated
        )
    }

    func testConfigureWithSameValuesRestartsAnimationsAfterStopAnimations() {
        let (window, view) = makeViewInWindow()
        defer { window.isHidden = true }

        configureSpinner(view, variableSweep: true, isAnimated: true)
        XCTAssertNotNil(view.arcLayer.animation(forKey: "spin"))
        XCTAssertNotNil(view.arcLayer.animation(forKey: "sweepMorph"))

        // Mirrors DrawerConversationCollectionCell hiding the ring when a row shows a time.
        view.stopAnimations()
        XCTAssertNil(view.arcLayer.animation(forKey: "spin"))
        XCTAssertNil(view.arcLayer.animation(forKey: "sweepMorph"))

        // Re-configuring with the exact same values while still in the window must restore both animations.
        configureSpinner(view, variableSweep: true, isAnimated: true)
        XCTAssertNotNil(view.arcLayer.animation(forKey: "spin"))
        XCTAssertNotNil(view.arcLayer.animation(forKey: "sweepMorph"))
    }

    func testConfigureRestartsAnimationsAfterAnimatedFalseThenTrue() {
        let (window, view) = makeViewInWindow()
        defer { window.isHidden = true }

        configureSpinner(view, variableSweep: true, isAnimated: true)
        XCTAssertNotNil(view.arcLayer.animation(forKey: "spin"))
        XCTAssertNotNil(view.arcLayer.animation(forKey: "sweepMorph"))

        configureSpinner(view, variableSweep: true, isAnimated: false)
        XCTAssertNil(view.arcLayer.animation(forKey: "spin"))
        XCTAssertNil(view.arcLayer.animation(forKey: "sweepMorph"))

        configureSpinner(view, variableSweep: true, isAnimated: true)
        XCTAssertNotNil(view.arcLayer.animation(forKey: "spin"))
        XCTAssertNotNil(view.arcLayer.animation(forKey: "sweepMorph"))
    }

    func testConfigureRestartsSpinAnimationWhenTimingChanges() {
        let (window, view) = makeViewInWindow()
        defer { window.isHidden = true }

        configureSpinner(view, duration: 1.0, variableSweep: true, isAnimated: true)
        XCTAssertEqual(view.arcLayer.animation(forKey: "spin")?.duration, 1.0)

        configureSpinner(view, duration: 2.0, variableSweep: true, isAnimated: true)
        XCTAssertEqual(view.arcLayer.animation(forKey: "spin")?.duration, 2.0)
        XCTAssertNotNil(view.arcLayer.animation(forKey: "sweepMorph"))
    }
}
