import XCTest

/// Not a product test. `verification/watchos-simulator-runner.py` runs this class alone, and ignores its
/// result, before `PocketIonWatchUITests`.
///
/// On a freshly booted Watch simulator the first XCTest-driven app launch pays for installing and starting
/// the UI-test runner and the simulator's accessibility server. In Batch #60 and #61 that first launch hit
/// Xcode's launch timeout (`Failed to launch … Timed out while launching application via Xcode`, 240–300 s)
/// inside the suite, which failed WTC01 and made `-retry-tests-on-failure` rerun the whole suite. A launch
/// through `simctl` does not warm that path; one launch through XCUITest does.
@MainActor
final class PocketIonWatchWarmUpTests: XCTestCase {
    func testWarmUpLaunchesAppOnce() {
        let app = XCUIApplication()
        app.launchArguments = ["--watch-verify", "W01_SESSIONS"]
        app.launchEnvironment["POCKETION_WATCH_VERIFY"] = "W01_SESSIONS"
        app.launch()
        _ = app.wait(for: .runningForeground, timeout: 30)
        app.terminate()
    }
}
