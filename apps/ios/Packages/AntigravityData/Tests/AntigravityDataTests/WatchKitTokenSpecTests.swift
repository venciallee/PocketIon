import XCTest
@testable import AntigravityData

final class WatchKitTokenSpecTests: XCTestCase {
    func testColorTokenBudgetIsClosedAtNinePlusCTAInk() {
        XCTAssertEqual(
            WatchKitTokenSpec.colors.map(\.name),
            ["ink", "soft", "platter", "glass", "backdrop", "amber", "emerald", "coral", "blue"]
        )
        XCTAssertEqual(WatchKitTokenSpec.colors.count, 9)
        XCTAssertEqual(WatchKitTokenSpec.primaryCTAInk.name, "v2InkOnPrimaryCTA")
        XCTAssertEqual(WatchKitTokenSpec.primaryCTAInk.hexes, ["#08090A"])

        let hexByName = Dictionary(uniqueKeysWithValues: WatchKitTokenSpec.colors.map { ($0.name, $0.hexes) })
        XCTAssertEqual(hexByName["ink"], ["#F4F5F6"])
        XCTAssertEqual(hexByName["soft"], ["#9A9CA2"])
        XCTAssertEqual(hexByName["backdrop"], ["#1E2433", "#0B0D12", "#000000"])
        XCTAssertEqual(hexByName["amber"], ["#F2B866"])
        XCTAssertEqual(hexByName["emerald"], ["#6FD8A6"])
        XCTAssertEqual(hexByName["coral"], ["#F48A81"])
        XCTAssertEqual(hexByName["blue"], ["#8EB4FF"])

        XCTAssertEqual(WatchKitTokenSpec.platterOpacity, 0.11, accuracy: 0.0001)
        XCTAssertEqual(WatchKitTokenSpec.platterPressedOpacity, 0.16, accuracy: 0.0001)
        XCTAssertEqual(WatchKitTokenSpec.glassTopOpacity, 0.10, accuracy: 0.0001)
        XCTAssertEqual(WatchKitTokenSpec.glassBottomOpacity, 0.04, accuracy: 0.0001)
    }

    func testTypographyScaleIsClosedAndNeverUnder12Pt() {
        XCTAssertEqual(
            WatchKitTokenSpec.typeStyles.map(\.name),
            ["read", "act", "glance", "mono"]
        )
        XCTAssertEqual(WatchKitTokenSpec.typeStyles.count, 4)

        for style in WatchKitTokenSpec.typeStyles {
            XCTAssertGreaterThanOrEqual(
                style.regularSizePt,
                WatchKitTokenSpec.minimumDefaultFontSizePt,
                "44mm+ size for \(style.name) must be >= 12pt"
            )
            XCTAssertGreaterThanOrEqual(
                style.compactSizePt,
                WatchKitTokenSpec.minimumDefaultFontSizePt,
                "40-42mm size for \(style.name) must be >= 12pt"
            )
            XCTAssertFalse(
                style.dynamicTypeRelativeTo.isEmpty,
                "\(style.name) must scale with a Dynamic Type text style"
            )
        }

        let byName = Dictionary(uniqueKeysWithValues: WatchKitTokenSpec.typeStyles.map { ($0.name, $0) })
        XCTAssertEqual(byName["read"]?.regularSizePt, 17.0)
        XCTAssertEqual(byName["read"]?.compactSizePt, 16.0)
        XCTAssertEqual(byName["read"]?.dynamicTypeRelativeTo, "body")
        XCTAssertEqual(byName["act"]?.regularSizePt, 15.0)
        XCTAssertEqual(byName["act"]?.compactSizePt, 14.0)
        XCTAssertEqual(byName["act"]?.dynamicTypeRelativeTo, "caption2")
        XCTAssertEqual(byName["glance"]?.regularSizePt, 13.0)
        XCTAssertEqual(byName["glance"]?.compactSizePt, 12.0)
        XCTAssertEqual(byName["glance"]?.dynamicTypeRelativeTo, "footnote")
        XCTAssertEqual(byName["mono"]?.regularSizePt, 13.0)
        XCTAssertEqual(byName["mono"]?.compactSizePt, 12.0)
        XCTAssertEqual(byName["mono"]?.isMonospaced, true)
    }

    func testSpaceAndFrameGeometryBudget() {
        XCTAssertEqual(WatchKitTokenSpec.gaps, [
            "pair": 4.0,
            "sibling": 8.0,
            "padding": 12.0,
            "group": 16.0,
        ])
        XCTAssertEqual(WatchKitTokenSpec.horizontalEdges, [
            "shapeEdge": 10.0,
            "wordEdge": 16.0,
        ])
        XCTAssertEqual(WatchKitTokenSpec.heights, [
            "control": 32.0,
            "button": 40.0,
            "rowMinHeight": 54.0,
        ])
        XCTAssertEqual(WatchKitTokenSpec.corners, [
            "platter": 18.0,
            "command": 12.0,
        ])
        XCTAssertEqual(WatchKitTokenSpec.clockBandY, 18.0)
        XCTAssertEqual(WatchKitTokenSpec.controlRowY, 40.0)
        XCTAssertEqual(
            WatchKitTokenSpec.contentStartY,
            WatchKitTokenSpec.controlRowY
                + (WatchKitTokenSpec.heights["control"] ?? 0)
                + (WatchKitTokenSpec.gaps["group"] ?? 0)
        )
        XCTAssertEqual(WatchKitTokenSpec.contentStartY, 88.0)
        XCTAssertEqual(WatchKitTokenSpec.pageNameMaxWidth, 112.0)
        XCTAssertEqual(WatchKitTokenSpec.rowMarkGap, 9.0)
    }

    func testMotionCurvesAndLoopConstantsBudget() {
        XCTAssertEqual(WatchKitTokenSpec.motionCurves.map(\.name), ["move", "leave", "fade"])
        XCTAssertEqual(WatchKitTokenSpec.motionCurves.count, 3)

        let byName = Dictionary(uniqueKeysWithValues: WatchKitTokenSpec.motionCurves.map { ($0.name, $0) })
        XCTAssertEqual(byName["move"]?.durationOrResponse, 0.35)
        XCTAssertEqual(byName["move"]?.dampingFraction, 0.86)
        XCTAssertEqual(byName["leave"]?.durationOrResponse, 0.24)
        XCTAssertEqual(byName["leave"]?.dampingFraction, 1.0)
        XCTAssertEqual(byName["fade"]?.durationOrResponse, 0.20)
        XCTAssertNil(byName["fade"]?.dampingFraction)

        XCTAssertEqual(WatchKitTokenSpec.motionValues, [
            "pressScale": 0.965,
            "ringSpinDuration": 1.0,
            "waveformFPS": 30.0,
            "holdToAllowDuration": 0.85,
        ])
    }

    func testHapticsAndPartsBudget() {
        XCTAssertEqual(
            WatchKitTokenSpec.haptics,
            ["notification", "start", "stop", "click", "success", "failure"]
        )
        XCTAssertEqual(
            WatchKitTokenSpec.parts,
            ["WatchFrame", "WatchRow", "WatchCard", "WatchWords", "WatchButton", "WatchAsk", "WatchMark", "WatchToast"]
        )
        XCTAssertEqual(WatchKitTokenSpec.parts.count, 8)
        XCTAssertEqual(
            WatchKitTokenSpec.deletedLegacyComponents,
            ["WatchGlassPillButton", "WatchNavigationHeader", "WatchAmberHaloDot", "WatchBrandGlyphView"]
        )
    }
}
