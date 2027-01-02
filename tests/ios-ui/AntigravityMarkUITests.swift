import CoreGraphics
import XCTest

/// The mark's colours as they are on the screen: the ring is always blue and gold and only the dot in its gap says the
/// state. Without a connection it is grey, and where the system gives the colour it has that one colour.
///
/// An extension, so that `verification/ios-simulator-runner.py` can select these tests like the others of the class.
extension AntigravityInteractiveUITests {

    func testIslandMarkSaysItsStateWithTheDotAlone() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "UE13_LIVE_ACTIVITY_SPEC", "--ui-appearance", "dark"]
        app.launch()
        let first = app.descendants(matching: .any)["live-activity-spec-running"].firstMatch
        XCTAssertTrue(first.waitForExistence(timeout: 20), "The showcase must show the compact island")
        XCTAssertTrue(waitUntilResting(first, for: 0.5))
        attachScreenshot(named: "Mark_Island")
        let pixels = try ScreenColours(of: app)

        for (phase, dot) in MarkColour.dots {
            let pill = app.descendants(matching: .any)["live-activity-spec-\(phase)"].firstMatch.frame
            // The mark is 22 points large, 12 from the left end of the island.
            let mark = CGRect(x: pill.minX + 12, y: pill.midY - 11, width: 22, height: 22)
            pixels.expectMark(at: mark, dot: dot, "island \(phase)")
        }

        let unread = app.descendants(matching: .any)["live-activity-spec-unread"].firstMatch.frame
        let count = CGRect(x: unread.midX, y: unread.minY + 4, width: unread.width / 2 - 10, height: unread.height - 8)
        XCTAssertTrue(pixels.has(MarkColour.emerald, in: count), "The number of unread replies is emerald")
        XCTAssertFalse(pixels.has(MarkColour.oldUnreadBlue, in: count), "Unread is not blue any more")

        XCTAssertTrue(
            app.descendants(matching: .any)["di-compact-not-live"].firstMatch.waitForExistence(timeout: 4),
            "The showcase must render the compact Not live tile"
        )
        XCTAssertTrue(
            app.descendants(matching: .any)["di-compact-not-live-single"].firstMatch.waitForExistence(timeout: 4),
            "The showcase must render the single-card compact Not live tile"
        )
        let expandedNotLive = app.descendants(matching: .any)["di-expanded-not-live-running"].firstMatch
        if !expandedNotLive.waitForExistence(timeout: 2) {
            app.swipeUp()
        }
        XCTAssertTrue(expandedNotLive.waitForExistence(timeout: 4), "The showcase must render expanded Not live")
        let expandedSyncing = app.descendants(matching: .any)["di-expanded-syncing"].firstMatch
        if !expandedSyncing.waitForExistence(timeout: 2) {
            app.swipeUp()
        }
        XCTAssertTrue(expandedSyncing.waitForExistence(timeout: 4), "The showcase must render expanded Syncing")
    }

    /// Something new in the Dynamic Island: the ring is drawn again, clockwise from its gap. What stands before and after
    /// is the mark itself.
    func testMarkThatWentRoundIsTheMarkItself() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "UE13E_ISLAND_NOTICE", "--ui-appearance", "dark"]
        app.launch()
        let button = app.buttons["btn-island-notice"].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 20), "The showcase of the notice must open")
        XCTAssertTrue(waitUntilResting(button, for: 0.5))

        let looks = ["connected", "offline"]
        let names = looks.flatMap { look in
            MarkColour.dots.keys.sorted().flatMap { phase in [18, 22, 28].map { "\(look)-\(phase)-\($0)" } }
        }
        // All from one look at the app: asking for each of the sixty takes half a minute.
        let frames = Self.frames(in: try app.snapshot())
        let places = try names.map { name in
            (name: name, still: try XCTUnwrap(frames["still-\(name)"]), notice: try XCTUnwrap(frames["notice-\(name)"]))
        }
        func different(_ pixels: ScreenColours) -> [String] {
            places.filter { pixels.difference($0.still, $0.notice) > MarkColour.unseen }.map(\.name)
        }
        XCTAssertEqual(different(try ScreenColours(of: app)), [], "Before anything new")

        // On a busy machine the pictures can miss a round, so there are several.
        let width = app.frame.width
        var wasHalfDrawn = false
        for round in 1...4 where !wasHalfDrawn || round <= 2 {
            button.tap()
            // The news comes a moment after the tap, and nothing here asks the app: both would wait until the ring is there.
            let end = Date().addingTimeInterval(3)
            while Date() < end, !wasHalfDrawn {
                let pixels = try ScreenColours(width: width)
                let rings = places.map { (name: $0.name, drawn: pixels.ringEnds(at: $0.notice)) }
                XCTAssertEqual(rings.filter { $0.drawn == .onlyTheLast }.map(\.name), [], "The ring comes clockwise")
                wasHalfDrawn = rings.allSatisfy { $0.drawn == .onlyTheFirst }
            }
            RunLoop.current.run(until: end.addingTimeInterval(1.5))
            XCTAssertEqual(button.value as? String, "\(round)")
            XCTAssertEqual(different(try ScreenColours(of: app)), [], "After round \(round)")
        }
        attachScreenshot(named: "Mark_Notice")
        XCTAssertTrue(wasHalfDrawn, "Every ring is drawn piece by piece: its beginning is there before its end")
    }

    private static func frames(in element: any XCUIElementSnapshot) -> [String: CGRect] {
        element.children.reduce(into: [element.identifier: element.frame]) { all, child in
            all.merge(frames(in: child)) { first, _ in first }
        }
    }

    func testActivitySheetMarksSayWhichAgentNeedsYou() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "UE07M_ACTIVITY_SWARM", "--ui-appearance", "dark"]
        app.launch()
        let first = app.buttons["swarm-member-android"].firstMatch
        XCTAssertTrue(first.waitForExistence(timeout: 20), "The activity sheet must show its agents")
        XCTAssertTrue(waitUntilResting(first, for: 0.5))
        attachScreenshot(named: "Mark_Activity")
        let pixels = try ScreenColours(of: app)

        // A finished agent has no dot: nobody has to read it.
        for (agent, dot) in [("android", MarkColour.amber), ("docs", nil), ("ios", MarkColour.coral)] {
            let card = app.buttons["swarm-member-\(agent)"].firstMatch.frame
            let mark = CGRect(x: card.minX + 12, y: card.minY + 12, width: 22, height: 22)
            pixels.expectMark(at: mark, dot: dot, "agent \(agent)")
        }
    }

    func testWidgetMarkIsGreyOfflineAndHasTheOneColourOfTheSystem() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "UE13D_WIDGETS", "--ui-appearance", "dark"]
        app.launch()
        let first = app.descendants(matching: .any)["mark-spec-connected-running-22"].firstMatch
        XCTAssertTrue(first.waitForExistence(timeout: 20), "The widget showcase must open")
        XCTAssertTrue(waitUntilResting(first, for: 0.5))
        attachScreenshot(named: "Mark_Widgets")
        let pixels = try ScreenColours(of: app)
        func frame(_ look: String, _ phase: String) -> CGRect {
            app.descendants(matching: .any)["mark-spec-\(look)-\(phase)-22"].firstMatch.frame
        }

        for (phase, dot) in MarkColour.dots {
            pixels.expectMark(at: frame("connected", phase), dot: dot, "connected \(phase)")
        }
        // A new reply and a failure stay true without a connection, everything else may be out of date.
        for (phase, dot) in MarkColour.dots where phase == "unread" || phase == "failed" {
            pixels.expectMark(at: frame("offline", phase), dot: dot, "offline \(phase)")
        }
        for phase in ["waitingApproval", "running", "completed"] {
            let mark = frame("offline", phase)
            XCTAssertFalse(pixels.isColourful(in: mark), "Not connected, \(phase): neither gradient nor dot")
            XCTAssertFalse(pixels.isEmpty(in: mark), "Not connected, \(phase): the grey mark is there")
        }
        for look in ["one-color", "offline-one-color"] {
            for phase in MarkColour.dots.keys {
                let mark = frame(look, phase)
                XCTAssertFalse(pixels.isColourful(in: mark), "\(look), \(phase): one colour, dot included")
                XCTAssertFalse(pixels.isEmpty(in: mark), "\(look), \(phase): the mark is there")
            }
        }

        let widget = app.descendants(matching: .any)["widget-spec-medium-offline-empty"].firstMatch
        XCTAssertTrue(widget.exists, "The widget without conversations must be in the showcase")
        for _ in 0..<4 where !app.frame.insetBy(dx: 0, dy: 60).contains(widget.frame) { app.swipeUp(velocity: .slow) }
        XCTAssertTrue(waitUntilResting(widget, for: 0.5))
        attachScreenshot(named: "Mark_Widget_Offline")
        let scrolled = try ScreenColours(of: app)
        XCTAssertFalse(scrolled.isColourful(in: widget.frame), "An empty widget without a connection is all grey")

        let opened = app.descendants(matching: .any)["widget-spec-small-failure-opened-connected"].firstMatch
        for _ in 0..<10 where !app.frame.insetBy(dx: 0, dy: 60).contains(opened.frame) { app.swipeUp(velocity: .slow) }
        XCTAssertTrue(waitUntilResting(opened, for: 0.5))
        attachScreenshot(named: "Mark_Widget_Failure_Opened")
        let failure = try ScreenColours(of: app)
        XCTAssertFalse(failure.has(MarkColour.coral, in: opened.frame), "The dot of a failure goes out when it is opened")
        let says = app.staticTexts.matching(NSPredicate(format: "label == %@", "Failed")).allElementsBoundByIndex
        XCTAssertTrue(says.contains { opened.frame.contains($0.frame) }, "It still says that it failed, not Done")
    }
}

// MARK: - The colours

private enum MarkColour {
    typealias RGB = SIMD3<Int>

    static let amber = RGB(0xF2, 0xB8, 0x66)
    static let emerald = RGB(0x6F, 0xD8, 0xA6)
    static let coral = RGB(0xF0, 0x71, 0x67)
    /// What unread was until now.
    static let oldUnreadBlue = RGB(0x8E, 0xB4, 0xFF)

    /// Two pictures of the same thing may differ by this much in one pixel.
    static let unseen = 24

    /// The dot of each state. `nil`: no dot.
    static let dots: [String: RGB?] = [
        "waitingApproval": amber, "unread": emerald, "failed": coral, "running": nil, "completed": nil,
    ]
}

/// The screen with all its pixels: the dot is only a few points across.
@MainActor
private struct ScreenColours {
    private struct NoPicture: Error {}

    private let width: Int
    private let height: Int
    private let scale: CGFloat
    private let bytes: [UInt8]

    init(of app: XCUIApplication) throws {
        try self.init(width: app.frame.width)
    }

    /// - Parameter screenWidth: in points.
    init(width screenWidth: CGFloat) throws {
        guard let picture = XCUIScreen.main.screenshot().image.cgImage,
              let space = CGColorSpace(name: CGColorSpace.sRGB), screenWidth > 0 else { throw NoPicture() }
        let (width, height) = (picture.width, picture.height)
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let isDrawn = bytes.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(
                data: buffer.baseAddress,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: width * 4,
                space: space,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return false }
            context.draw(picture, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard isDrawn else { throw NoPicture() }
        self.width = width
        self.height = height
        self.scale = CGFloat(width) / screenWidth
        self.bytes = bytes
    }

    private func colour(x: Int, y: Int) -> MarkColour.RGB {
        guard x >= 0, y >= 0, x < width, y < height else { return .zero }
        let start = (y * width + x) * 4
        return MarkColour.RGB(Int(bytes[start]), Int(bytes[start + 1]), Int(bytes[start + 2]))
    }

    private func colour(at point: CGPoint) -> MarkColour.RGB {
        colour(x: Int(point.x * scale), y: Int(point.y * scale))
    }

    private func contains(in frame: CGRect, _ isWanted: (MarkColour.RGB) -> Bool) -> Bool {
        let area = CGRect(
            x: frame.minX * scale, y: frame.minY * scale, width: frame.width * scale, height: frame.height * scale
        ).integral
        for y in Int(area.minY)..<Int(area.maxY) {
            for x in Int(area.minX)..<Int(area.maxX) where isWanted(colour(x: x, y: y)) { return true }
        }
        return false
    }

    private static func isNear(_ one: MarkColour.RGB, _ other: MarkColour.RGB) -> Bool {
        (0..<3).allSatisfy { abs(one[$0] - other[$0]) <= 14 }
    }

    /// The largest difference of one colour in one pixel between two places of the same size.
    func difference(_ one: CGRect, _ other: CGRect) -> Int {
        let (left, top) = (Int((one.minX * scale).rounded()), Int((one.minY * scale).rounded()))
        let (otherLeft, otherTop) = (Int((other.minX * scale).rounded()), Int((other.minY * scale).rounded()))
        var largest = 0
        for y in 0..<Int((one.height * scale).rounded()) {
            for x in 0..<Int((one.width * scale).rounded()) {
                let (a, b) = (colour(x: left + x, y: top + y), colour(x: otherLeft + x, y: otherTop + y))
                largest = max(largest, abs(a.x - b.x), abs(a.y - b.y), abs(a.z - b.z))
            }
        }
        return largest
    }

    enum RingEnds { case onlyTheFirst, onlyTheLast, alike }

    /// Which end of a ring is there while the other one isn't. It begins below the gap and goes clockwise.
    func ringEnds(at mark: CGRect) -> RingEnds {
        func brightness(_ x: CGFloat, _ y: CGFloat) -> Int {
            colour(at: CGPoint(x: mark.minX + mark.width * x, y: mark.minY + mark.height * y)).max()
        }
        let (first, last) = (brightness(0.934, 0.424), brightness(0.462, 0.061))
        if first > 90, last < 30 { return .onlyTheFirst }
        return last > 90 && first < 30 ? .onlyTheLast : .alike
    }

    func has(_ wanted: MarkColour.RGB, in frame: CGRect) -> Bool {
        contains(in: frame) { Self.isNear($0, wanted) }
    }

    /// Grey text and marks have a slight tint of their own.
    func isColourful(in frame: CGRect) -> Bool {
        contains(in: frame) { $0.max() - $0.min() > 40 }
    }

    func isEmpty(in frame: CGRect) -> Bool {
        !contains(in: frame) { $0.min() > 90 }
    }

    /// Places are shares of the mark's own box, as in `AntigravityBrandMark`.
    func expectMark(
        at mark: CGRect,
        dot: MarkColour.RGB?,
        _ name: String,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        func place(_ x: CGFloat, _ y: CGFloat) -> MarkColour.RGB {
            colour(at: CGPoint(x: mark.minX + mark.width * x, y: mark.minY + mark.height * y))
        }
        let blue = place(0.188, 0.812)
        XCTAssertTrue(blue.z > 200 && blue.z - blue.x > 90, "\(name): the ring starts blue, not \(blue)", file: file, line: line)
        let gold = place(0.914, 0.349)
        XCTAssertTrue(gold.x > 200 && gold.x - gold.z > 60, "\(name): the ring ends gold, not \(gold)", file: file, line: line)
        let inGap = place(0.7716, 0.1529)
        if let dot {
            XCTAssertTrue(Self.isNear(inGap, dot), "\(name): the dot is \(inGap), not \(dot)", file: file, line: line)
        } else {
            XCTAssertLessThan(inGap.max(), 60, "\(name): there is no dot in the gap, but \(inGap)", file: file, line: line)
        }
    }
}
