import Foundation
import Testing
@testable import AntigravityData

@Suite("What the Watch says out loud")
struct WatchSpokenStatusTests {
    private func session(
        _ id: String,
        _ status: WatchSessionStatus,
        title: String = "Add rate limiter"
    ) -> WatchSessionSnapshot {
        var session = WatchVerificationFixtures.sample(["add"], on: "macbook-pro", now: Date(timeIntervalSince1970: 1_780_000_000)).sessions[0]
        session.cascadeId = id
        session.title = title
        session.status = status
        if status != .waitingApproval { session.need = nil }
        return session
    }

    @Test("A conversation that was working says how it ended")
    func done() {
        #expect(WatchSpokenStatus.news(from: [session("a", .running)], to: [session("a", .done)], .english) == "Add rate limiter, Done")
        #expect(WatchSpokenStatus.news(from: [session("a", .running)], to: [session("a", .done)], .zhHans) == "Add rate limiter，完成")
        #expect(WatchSpokenStatus.news(from: [session("a", .running)], to: [session("a", .error)], .english) == "Add rate limiter, Failed")
    }

    @Test("What needs you comes first, and no more than two are said")
    func order() {
        let ids = ["a", "b", "c"]
        let before = ids.map { session($0, .running, title: $0) }
        let after = [session("a", .done, title: "a"), session("b", .done, title: "b"), session("c", .waitingApproval, title: "c")]
        #expect(WatchSpokenStatus.news(from: before, to: after, .english) == "c, Needs approval. a, Done")
    }

    @Test("Nothing is said about what nobody has seen working, or what is still the same")
    func silence() {
        #expect(WatchSpokenStatus.news(from: [], to: [session("a", .done)], .english) == nil)
        #expect(WatchSpokenStatus.news(from: [session("a", .done)], to: [session("a", .done)], .english) == nil)
        #expect(WatchSpokenStatus.news(from: [session("a", .idle)], to: [session("a", .done)], .english) == nil)
        #expect(WatchSpokenStatus.news(from: [session("a", .waitingApproval)], to: [session("a", .waitingApproval)], .english) == nil)
        #expect(WatchSpokenStatus.news(from: [session("a", .waitingApproval)], to: [session("a", .running)], .english) == nil)
    }

    @Test("Without a name only the word is said")
    func noName() {
        #expect(WatchSpokenStatus.sentence("  ", "Sent", .english) == "Sent")
        #expect(WatchSpokenStatus.sentence("MacBook Pro", "Sent", .english) == "MacBook Pro, Sent")
    }

    @Test("It is on until somebody turns it off, also with the choice of an earlier version")
    func choice() throws {
        let suite = "watch-spoken-status-tests"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(WatchSpokenStatus.isOn(in: defaults))
        defaults.set(false, forKey: "pocketion.watch.voice_feedback_enabled.v1")
        #expect(!WatchSpokenStatus.isOn(in: defaults))
    }
}
