import Testing
@testable import AntigravityData

@Suite("Opening and closing a project in the sidebar")
struct DisclosurePlanTests {
    private let screen = DisclosurePlan.rowsNearTheScreen

    @Test("A project that fits on the screen moves as a whole")
    func short() {
        for sticks in [false, true] {
            #expect(DisclosurePlan.of(rows: 0, headerSticks: sticks) == .all)
            #expect(DisclosurePlan.of(rows: screen, headerSticks: sticks) == .all)
        }
    }

    @Test("Of hundreds of rows only the ones near the screen move")
    func long() {
        #expect(DisclosurePlan.of(rows: screen + 1, headerSticks: false) == .first(screen))
        #expect(DisclosurePlan.of(rows: 300, headerSticks: false) == .first(screen))
    }

    @Test("Under a title that sticks, the first rows are far above: nothing moves")
    func sticky() {
        #expect(DisclosurePlan.of(rows: 300, headerSticks: true) == .atOnce)
    }

    @Test("The rows that move are more than the largest iPhone shows")
    func coversTheScreen() {
        #expect(Double(screen) * 44 > 956)
    }
}
