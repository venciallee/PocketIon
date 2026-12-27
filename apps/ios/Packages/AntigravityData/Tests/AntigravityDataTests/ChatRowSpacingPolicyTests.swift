import Foundation
import Testing
@testable import AntigravityData

/// Space between the rows of a conversation (`v2-ds-chat-type`, "Type and space").
struct ChatRowSpacingPolicyTests {
    private func step(_ index: Int, _ type: CortexStepType, status: CortexStepStatus = .done) -> CascadeStep {
        var step = CascadeStep(
            cascadeId: "cas-demo", stepIndex: index, type: type, status: status,
            createdAt: Date(timeIntervalSince1970: 1_800_000_000 + Double(index))
        )
        switch type {
        case .userInput: step.userInput = "Question \(index)"
        case .runCommand:
            step.runCommand = RunCommandPayload(commandId: "\(index)", commandLine: "make test", cwd: "/demo", exitCode: 0)
        default: step.plannerResponse = PlannerResponsePayload(response: "Reply \(index)")
        }
        return step
    }

    private func message(_ index: Int, _ type: CortexStepType) -> CascadeTimelineRow {
        .singleStep(step(index, type), isTrailingItem: false)
    }

    private func line(expanded: Bool = false) -> CascadeTimelineRow {
        .evidenceGroupHeader(
            groupId: "cas-demo-turn-3", stepCount: 2, hasActiveStep: false, metadata: .empty, currentStep: nil,
            isExpanded: expanded, isTrailingItem: false
        )
    }

    private func gaps(_ rows: [CascadeTimelineRow]) -> [CGFloat] {
        var policy = ChatRowSpacingPolicy()
        return rows.map { policy.gap(above: $0) }
    }

    @Test func aToolOrPageThatIsAskedForIsOnlyInItsRequest() {
        for type in [CortexStepType.mcpToolCall, .readUrlContent, .browserSubagent] {
            #expect(ChatRowSpacingPolicy.isDrawnElsewhere(step(1, type, status: .waiting)))
            #expect(!ChatRowSpacingPolicy.isDrawnElsewhere(step(1, type)))
        }
    }

    @Test func messagesAndTurns() {
        #expect(gaps([
            message(0, .userInput), message(1, .plannerResponse), message(2, .plannerResponse),
            message(3, .userInput), message(4, .userInput),
        ]) == [0, 20, 16, 32, 16])
    }

    @Test func theWorkLineBringsItsOwnSpace() {
        #expect(gaps([message(0, .userInput), line(), message(4, .plannerResponse), message(5, .userInput)]) == [0, 0, 0, 32])
        // Stopped before an answer: 12 of the line and 20 more.
        #expect(gaps([message(0, .userInput), line(), message(4, .userInput)]) == [0, 0, 20])
    }

    @Test func theAnswerUnderAnOpenLine() {
        let rail = CascadeTimelineRow.evidenceNoteRow(groupId: "cas-demo-turn-3", step: step(1, .plannerResponse))
        #expect(gaps([message(0, .userInput), line(expanded: true), rail, rail, message(4, .plannerResponse)]) == [0, 0, 0, 0, 16])
    }

    @Test func anAskInTheDockTakesNoSpace() {
        let waiting = CascadeTimelineRow.singleStep(step(2, .runCommand, status: .waiting), isTrailingItem: true)
        #expect(gaps([message(0, .userInput), message(1, .plannerResponse), waiting, message(3, .userInput)]) == [0, 20, 0, 32])
    }

    @Test func aCommandOnItsOwnIsAWorkLine() {
        #expect(gaps([message(0, .userInput), message(1, .runCommand), message(2, .plannerResponse)]) == [0, 0, 0])
    }

    @Test func theTasksLineIsLast() {
        var policy = ChatRowSpacingPolicy()
        #expect(policy.gapAboveTaskLine() == 0)
        _ = policy.gap(above: message(0, .userInput))
        #expect(policy.gapAboveTaskLine() == 20)
        _ = policy.gap(above: message(1, .plannerResponse), showsActions: true)
        #expect(policy.gapAboveTaskLine() == 12)
        policy.passLine()
        #expect(policy.gapAboveTaskLine() == 8)
        #expect(policy.gapAboveQueuedMessages() == 20)
        #expect(policy.gapAboveTaskLine() == 20)
    }

    @Test func aBlockAtTheEndIsLikeAMessage() {
        var policy = ChatRowSpacingPolicy()
        _ = policy.gap(above: message(0, .userInput))
        policy.passBlock()
        #expect(policy.gapAboveTaskLine() == 20)
        #expect(policy.gapAboveQueuedMessages() == 32)
    }
}
