import Foundation
import Testing
@testable import AntigravityData

@Suite("Hold to speak")
struct WatchHoldToSpeakTests {
    private let start = Date(timeIntervalSince1970: 1_800_000_000)

    private func after(_ seconds: TimeInterval) -> Date { start.addingTimeInterval(seconds) }

    private func held() -> WatchHoldToSpeak {
        var speak = WatchHoldToSpeak()
        _ = speak.fingerLanded(at: start)
        return speak
    }

    @Test("Recording starts as the finger lands")
    func startsAtOnce() {
        var speak = WatchHoldToSpeak()
        #expect(speak.fingerLanded(at: start) == [.startHaptic, .startRecording])
        #expect(speak.phase == .holding)
        #expect(speak.isRecording)
        #expect(speak.fingerLanded(at: after(0.1)) == [], "One finger starts one recording")
    }

    @Test("Letting go sends")
    func letGo() {
        var speak = held()
        #expect(speak.fingerLifted(at: after(2)) == [.stopHaptic, .send])
        #expect(speak == WatchHoldToSpeak())
    }

    @Test("Under 0.3 s it was a tap, under 0.5 s there is nothing to send", arguments: [
        (0.0, WatchHoldToSpeak.Phase.handsFree, [WatchHoldToSpeak.Effect]()),
        (0.29, .handsFree, []),
        (0.31, .idle, [.throwAway]),
        (0.49, .idle, [.throwAway]),
        (0.51, .idle, [.stopHaptic, .send]),
    ])
    func howLong(seconds: TimeInterval, phase: WatchHoldToSpeak.Phase, effects: [WatchHoldToSpeak.Effect]) {
        var speak = held()
        #expect(speak.fingerLifted(at: after(seconds)) == effects)
        #expect(speak.phase == phase)
    }

    @Test("16 off arms the cancel, back within 8 takes it back, and each clicks once")
    func slidesOffAndBack() {
        var speak = held()
        #expect(speak.fingerMoved(distanceOffPill: 15.9) == [])
        #expect(speak.fingerMoved(distanceOffPill: 16) == [.clickHaptic])
        #expect(speak.phase == .offPill)
        #expect(speak.fingerMoved(distanceOffPill: 40) == [])
        #expect(speak.fingerMoved(distanceOffPill: 9) == [], "Between the two numbers nothing changes")
        #expect(speak.fingerMoved(distanceOffPill: 8) == [.clickHaptic])
        #expect(speak.phase == .holding)
        #expect(speak.isRecording)
    }

    @Test("Let go off the pill, it is thrown away without a buzz, however long it was", arguments: [0.1, 0.4, 5.0])
    func letGoOffThePill(seconds: TimeInterval) {
        var speak = held()
        _ = speak.fingerMoved(distanceOffPill: 20)
        #expect(speak.fingerLifted(distanceOffPill: 20, at: after(seconds)) == [.throwAway])
        #expect(speak.phase == .idle)
    }

    @Test("Hands free: the next tap sends, a finger that slides away doesn't")
    func handsFree() {
        var speak = held()
        _ = speak.fingerLifted(at: after(0.1))
        #expect(speak.fingerLanded(at: after(4)) == [])
        #expect(speak.fingerLifted(distanceOffPill: 30, at: after(4.2)) == [])
        #expect(speak.phase == .handsFree)
        _ = speak.fingerLanded(at: after(6))
        #expect(speak.fingerLifted(at: after(6.1)) == [.stopHaptic, .send])
    }

    @Test("Without a finger, one double tap starts and the next one sends")
    func activated() {
        var speak = WatchHoldToSpeak()
        #expect(speak.activated(at: start) == [.startHaptic, .startRecording])
        #expect(speak.phase == .handsFree)
        #expect(speak.activated(at: after(3)) == [.stopHaptic, .send])
    }

    @Test("A double tap doesn't end what a finger holds")
    func activatedWhileHeld() {
        var speak = held()
        #expect(speak.activated(at: after(1)) == [])
        #expect(speak.phase == .holding)
    }

    @Test("At 30 s it buzzes, stops recording and waits for the finger")
    func limit() {
        var speak = held()
        #expect(speak.reachedLimit() == [.stopRecording, .stopHaptic])
        #expect(speak.phase == .holding)
        #expect(speak.reachedLimit() == [])
        #expect(speak.fingerLifted(at: after(33)) == [.send], "It buzzed already")
    }

    @Test("A call or a wrist that went down keeps what was said and waits for a tap")
    func interrupted() {
        var speak = held()
        #expect(speak.interrupted() == [.stopRecording])
        #expect(speak.phase == .handsFree)
        #expect(!speak.isRecording)
        #expect(speak.fingerLifted(at: after(2)) == [], "The finger that held it is gone: nothing goes out by itself")
        #expect(speak.interrupted() == [])
        #expect(speak.activated(at: after(9)) == [.send])
    }

    @Test("Cancel throws away, in every phase")
    func cancel() {
        var speak = held()
        #expect(speak.cancelled() == [.throwAway])
        #expect(speak.fingerLifted(at: after(2)) == [], "The finger that was still down sends nothing")
        #expect(speak.cancelled() == [], "Nothing left to throw away")
    }

    @Test("Without a microphone nothing was started, and lifting the finger does nothing")
    func noMicrophone() {
        var speak = held()
        speak.couldNotRecord()
        #expect(speak.phase == .idle)
        #expect(speak.fingerLifted(at: after(2)) == [])
        #expect(speak.fingerLanded(at: after(3)) == [.startHaptic, .startRecording])
    }
}
