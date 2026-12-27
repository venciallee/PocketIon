import XCTest

/// A real page measured against `specs/ue/ue-spec.json`, which is in the test bundle: change a number there and this
/// expects the new one. The twin on Android is in `AndroidUeV5BehaviorTest`.
extension AntigravityInteractiveUITests {

    func testSettingsRowsAndSectionsFollowTheData() throws {
        let row = try iPhoneSizes("row")
        let distance = try iPhoneSizes("distance")
        let app = launchSettings(textSize: "UICTContentSizeCategoryL")

        let appearance = app.buttons["row-settings-appearance"].frame
        let language = app.buttons["row-settings-language"].frame
        let notifications = app.buttons["row-settings-notifications"].frame
        let agent = app.staticTexts["Agent"].firstMatch.frame
        attachScreenshot(named: "Settings_Sizes")

        XCTAssertEqual(appearance.height, try XCTUnwrap(row["one"]), accuracy: 0.5, "A row with one line")
        XCTAssertEqual(language.minY - appearance.maxY, 0, accuracy: 1.01, "Only a hairline between two rows of a box")
        XCTAssertEqual(appearance.minX, try XCTUnwrap(distance["edge"]), accuracy: 0.5, "A box starts at the page's edge distance")
        XCTAssertEqual(app.frame.maxX - appearance.maxX, try XCTUnwrap(distance["edge"]), accuracy: 0.5, "And ends there")
        XCTAssertEqual(agent.minY - notifications.maxY, try XCTUnwrap(distance["section"]), accuracy: 1.5, "Between two sections")
    }

    func testSettingsSubpagesKeepTheGapBetweenSections() throws {
        let section = try XCTUnwrap(try iPhoneSizes("distance")["section"])
        let app = launchSettings(textSize: "UICTContentSizeCategoryL")

        app.buttons["row-settings-notifications"].tap()
        let alerts = app.otherElements["card-notifications-preferences"]
        XCTAssertTrue(alerts.waitForExistence(timeout: 6), "Notifications must open")
        attachScreenshot(named: "Settings_Notifications")
        let title = app.staticTexts["Live progress"].firstMatch.frame
        XCTAssertEqual(title.minY - alerts.frame.maxY, section, accuracy: 1.5, "Between the alerts and Live progress")
    }

    func testSettingsRowsGrowWithLargeText() throws {
        let row = try iPhoneSizes("row")
        let app = launchSettings(textSize: "UICTContentSizeCategoryAccessibilityXL")

        let hosts = app.buttons["row-settings-hosts"]
        for _ in 0..<4 where !hosts.isHittable { app.swipeUp() }
        attachScreenshot(named: "Settings_Large_Text")
        XCTAssertGreaterThan(hosts.frame.height, try XCTUnwrap(row["two"]), "Two lines of large text need more than the least height")
        XCTAssertGreaterThanOrEqual(app.buttons["row-settings-permissions"].frame.height, try XCTUnwrap(row["one"]), "A least height")
        // At 200 % its title is 32 high. Beside the arrow it needs two lines, and all of it is there.
        let title = app.buttons["row-settings-notifications"].staticTexts["Notifications & live progress"].firstMatch
        XCTAssertGreaterThan(title.frame.height, 2 * 32, "The title wraps and isn't cut")
        // This row is drawn apart from the others, and grows like them.
        let computers = app.buttons["row-settings-hosts"].staticTexts["Computers"].firstMatch
        XCTAssertGreaterThan(computers.frame.height, 30, "Computers grows to 200 %")
    }

    private func launchSettings(textSize: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "settings", "-UIPreferredContentSizeCategoryName", textSize]
        app.launch()
        XCTAssertTrue(app.buttons["row-settings-appearance"].waitForExistence(timeout: 12), "Settings must open")
        return app
    }

    /// name → points, from one group of `size` in the data: `[what it is, iPhone, Android]`.
    func iPhoneSizes(_ group: String) throws -> [String: CGFloat] {
        let sizes = try XCTUnwrap((try designData()["size"] as? [String: Any])?[group] as? [String: [Any]])
        return sizes.compactMapValues { ($0[1] as? NSNumber).map { CGFloat(truncating: $0) } }
    }

    /// One number from `limit` in the data: `[what it is, the number]`.
    func designLimit(_ name: String) throws -> Int {
        let limit = try XCTUnwrap((try designData()["limit"] as? [String: [Any]])?[name])
        return try XCTUnwrap(limit[1] as? Int)
    }

    private func designData() throws -> [String: Any] {
        let file = try XCTUnwrap(Bundle(for: AntigravityInteractiveUITests.self).url(forResource: "ue-spec", withExtension: "json"))
        return try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: file)) as? [String: Any])
    }
}
