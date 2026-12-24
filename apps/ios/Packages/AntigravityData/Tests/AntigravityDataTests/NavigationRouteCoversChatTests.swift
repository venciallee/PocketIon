import Testing
@testable import AntigravityData

/// A screen on top of a conversation must not lose the reader's place in it.
struct NavigationRouteCoversChatTests {
    @Test(arguments: [
        AntigravityNavigationRoute.turnDiffReview, .planReview, .pairingSettings, .rulesAndSkills,
    ])
    func screenOnTopLeavesTheChatOpen(route: AntigravityNavigationRoute) {
        #expect(route.coversOpenChat)
    }

    @Test(arguments: [
        AntigravityNavigationRoute.tabRoot, .automationDetail("auto-demo"), .cascadeChat("cas-demo"),
    ])
    func leavingTheChatIsNotCoveringIt(route: AntigravityNavigationRoute) {
        #expect(!route.coversOpenChat)
    }
}
