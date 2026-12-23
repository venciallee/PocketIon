import Foundation

/// Space above each row of a conversation, in points (`v2-ds-chat-type`, "Type and space"). Android: `ChatRowSpacingPolicy`.
///
/// Feed it the rows from top to bottom while the list is built, never from a row's body. The work line and the live line
/// bring their own space (20 above, 12 below) because all of it is their button, so only messages need a gap.
public struct ChatRowSpacingPolicy: Sendable {
    /// Two messages in a row; an opened work line and the answer under it.
    public static let message: CGFloat = 16
    /// Your message and the first words after it: the step the work line keeps.
    public static let afterQuestion: CGFloat = 20
    /// The end of a turn, then your message.
    public static let turn: CGFloat = 32

    public static let lineTop: CGFloat = 20
    public static let lineBottom: CGFloat = 12
    /// Above the background tasks line when it follows the actions under a reply, whose buttons are taller than they look.
    public static let taskLineAfterActions: CGFloat = 12

    private enum Above {
        case nothing, question, message, messageWithActions, workLine, rail
    }

    private var above: Above = .nothing

    public init() {}

    /// - Parameter showsActions: the reply has its Copy / Fork / Good / Bad row.
    public mutating func gap(above row: CascadeTimelineRow, showsActions: Bool = false) -> CGFloat {
        guard case .singleStep(let step, _) = row else {
            if case .evidenceGroupHeader = row {
                above = .workLine
            } else {
                above = .rail
            }
            return 0
        }
        if Self.isDrawnElsewhere(step) { return 0 }
        if Self.isWorkLine(step) {
            above = .workLine
            return 0
        }
        let isQuestion = step.type == .userInput
        let gap: CGFloat
        switch above {
        case .nothing: gap = 0
        case .question: gap = isQuestion ? Self.message : Self.afterQuestion
        case .message, .messageWithActions: gap = isQuestion ? Self.turn : Self.message
        // 12 of it is the line's own.
        case .workLine: gap = isQuestion ? Self.turn - Self.lineBottom : 0
        case .rail: gap = isQuestion ? Self.turn : Self.message
        }
        above = isQuestion ? .question : (showsActions ? .messageWithActions : .message)
        return gap
    }

    /// Your messages that wait for the turn to end, drawn after everything above.
    public mutating func gapAboveQueuedMessages() -> CGFloat {
        let gap: CGFloat
        switch above {
        case .nothing: gap = 0
        case .question: gap = Self.message
        case .message, .messageWithActions, .rail: gap = Self.turn
        case .workLine: gap = Self.turn - Self.lineBottom
        }
        above = .question
        return gap
    }

    /// Something else at the end that brings its own space above and below, like the work line.
    public mutating func passLine() {
        above = .workLine
    }

    /// Something else at the end that brings its own space above but none below.
    public mutating func passBlock() {
        above = .message
    }

    /// "1 task running": the last line of the conversation.
    public func gapAboveTaskLine() -> CGFloat {
        switch above {
        case .nothing: return 0
        case .messageWithActions: return Self.taskLineAfterActions
        case .workLine: return Self.lineTop - Self.lineBottom
        case .question, .message, .rail: return Self.lineTop
        }
    }

    /// A command outside a work group is drawn as a line of its own.
    public static func isWorkLine(_ step: CascadeStep) -> Bool {
        step.type == .runCommand && step.runCommand != nil && !step.isWaitingForUser && step.status != .cancelled
    }

    /// An ask that waits in the dock above the composer leaves nothing in the conversation: no space for it either.
    public static func isDrawnElsewhere(_ step: CascadeStep) -> Bool {
        guard step.isWaitingForUser else { return false }
        switch step.type {
        case .runCommand, .viewFile, .listDirectory, .viewContentChunk, .search, .generic:
            return true
        case .userInput, .codeAction, .taskBoundary, .subagentInvocation, .dynamicWorkflow, .swarmBoard, .mcpToolCall,
             .readUrlContent, .browserSubagent, .errorMessage:
            return false
        default:
            return step.plannerResponse?.response.isEmpty ?? true
        }
    }
}
