import Foundation
import Testing
@testable import AntigravityData

/// Every piece of a streamed answer goes through these, so they leave alone what did not change. The slow ways of before
/// stand here to compare with.
@Suite("A streamed answer in a long conversation")
struct StreamedAnswerTests {
    private func step(_ index: Int, _ text: String, at time: TimeInterval = 1_790_000_000) -> CascadeStep {
        CascadeStep(
            cascadeId: "c", stepIndex: index, type: .plannerResponse, status: .done,
            createdAt: Date(timeIntervalSince1970: time > 1 ? time + Double(index) : time),
            plannerResponse: PlannerResponsePayload(response: text)
        )
    }

    private func isSameList(_ left: [CascadeStep], _ right: [CascadeStep]) -> Bool {
        left.withUnsafeBufferPointer { left in right.withUnsafeBufferPointer { left.baseAddress == $0.baseAddress } }
    }

    @Test("When every step has its time, the list is not built again")
    func timesAreThere() {
        let before = (0..<300).map { step($0, "m\($0)") }
        let after = before + [step(300, "new")]
        #expect(isSameList(CascadeStep.keepingKnownTimes(of: before, in: after), after))
    }

    @Test("A step that comes without its time keeps the one that is known")
    func timeIsMissing() {
        let before = [step(0, "a"), step(1, "b"), step(2, "c", at: 0)]
        let after = [step(0, "a"), step(1, "b, longer", at: 0), step(2, "c", at: 0), step(3, "d", at: 0)]
        let kept = CascadeStep.keepingKnownTimes(of: before, in: after)
        #expect(kept.map(\.createdAt) == [before[0].createdAt, before[1].createdAt, after[2].createdAt, after[3].createdAt])
        #expect(kept[1].plannerResponse?.response == "b, longer")
    }

    private func changedByIndex(_ before: [CascadeStep], _ after: [CascadeStep]) -> [Int] {
        let old = Dictionary(uniqueKeysWithValues: before.map { ($0.stepIndex, $0) })
        let new = Dictionary(uniqueKeysWithValues: after.map { ($0.stepIndex, $0) })
        return Set(old.keys).union(new.keys).sorted().filter { old[$0] != new[$0] }
    }

    /// The whole conversation by index, as it was merged before.
    private func mergedByIndex(
        _ existing: [CascadeStep], cache: [Int: CascadeStep], _ incoming: [CascadeStep]
    ) -> [CascadeStep] {
        var steps = Dictionary(uniqueKeysWithValues: existing.map { ($0.stepIndex, $0) })
        let isStale = incoming[0].stepIndex < existing[0].stepIndex
            && incoming[incoming.count - 1].stepIndex < existing[existing.count - 1].stepIndex
        for step in incoming {
            steps[step.stepIndex] = steps[step.stepIndex].map {
                StepHistoryMergePolicy.selectRicherStep(existing: $0, incoming: step, allowOverwriteSameOrLowerRichness: !isStale)
            } ?? step
        }
        var cursor = (steps.keys.min() ?? 0) - 1
        while let cached = cache[cursor] {
            steps[cursor] = cached
            cursor -= 1
        }
        return steps.values.sorted { $0.stepIndex < $1.stepIndex }
    }

    @Test("Merging only the end gives what merging everything gave", arguments: 0..<400)
    func sameMerge(seed: UInt64) {
        var random = SeededNumbers(seed: seed)
        let first = Int.random(in: 0...12, using: &random)
        let existing = (first..<first + Int.random(in: 1...24, using: &random)).map { step($0, "m\($0)") }
        let last = existing[existing.count - 1].stepIndex
        // It touches what is there: a list that lies apart is another case.
        let from = Int.random(in: max(0, first - 2)...last + 1, using: &random)
        let incoming = (from...max(from, first - 1) + Int.random(in: 0...5, using: &random))
            .filter { $0 == from || $0 >= first - 1 || Bool.random(using: &random) }
            .map { step($0, Bool.random(using: &random) ? "m\($0)" : "m\($0), longer") }
        let cached = (0..<first).filter { _ in Int.random(in: 0...3, using: &random) > 0 }.map { ($0, step($0, "cached \($0)")) }
        let cache = Dictionary(uniqueKeysWithValues: cached)

        let result = StepHistoryMergePolicy.merge(
            existing: existing, existingRangeCache: cache, incoming: incoming,
            semantics: .liveDelta(totalLengthHint: nil, isSnapshotComplete: false)
        )
        let expected = mergedByIndex(existing, cache: cache, incoming)
        #expect(result.steps == expected)
        let changed = changedByIndex(existing, expected)
        #expect(result.changedIndices == changed)
        #expect(result.changedInterval == changed.first.flatMap { low in
            changed.last.map { StepInterval(startInclusive: low, endExclusive: $0 + 1) }
        })
    }

    @Test("What changed is found in lists with gaps, too", arguments: 0..<100)
    func sameChanges(seed: UInt64) {
        var random = SeededNumbers(seed: seed)
        func list() -> [CascadeStep] {
            (0..<14).filter { _ in Int.random(in: 0...2, using: &random) > 0 }
                .map { step($0, Int.random(in: 0...3, using: &random) == 0 ? "other" : "m\($0)") }
        }
        let (before, after) = (list(), list())
        #expect(StepHistoryMergePolicy.computeChangedIndices(before: before, after: after) == changedByIndex(before, after))
    }

    @Test("An older message that comes again at the end is not a new one")
    func unread() {
        func user(_ index: Int, id: String) -> CascadeStep {
            var step = CascadeStep(cascadeId: "c", stepIndex: index, type: .userInput, status: .done, userInput: "Hello")
            step.localDisplayId = id
            return step
        }
        let before = [user(3, id: "mine"), step(4, "Hi")]
        let after = [step(3, "Hi"), step(4, "Hi"), user(5, id: "mine"), user(6, id: "next"), step(7, " "), step(8, "Done")]
        let new = ChatUnreadTailCounter.computeUnreadTailDelta(
            previousSteps: before, newSteps: after, isPinnedToBottom: false, isSameCascade: true
        )
        #expect(new == 2)
    }
}

/// The same numbers in every run.
private struct SeededNumbers: RandomNumberGenerator {
    private var state: UInt64

    init(seed: UInt64) { state = seed &* 0x9E37_79B9_7F4A_7C15 &+ 0x1234_5678_9ABC_DEF1 }

    mutating func next() -> UInt64 {
        state ^= state << 13
        state ^= state >> 7
        state ^= state << 17
        return state
    }
}
