import Foundation

// What the iPhone sends for a conversation on the Watch besides its messages. Every type here is an
// optional field of `WatchSessionSnapshot` or `WatchChatBubbleItem`: an older app on either side
// leaves it out and still reads the rest.

// MARK: - Work between two messages

/// The sign in front of a step.
public enum WatchStepGlyph: String, ResilientStringEnum, CaseIterable {
    case command
    case edit
    case read
    case folder
    case search
    case web
    case browser
    case tool
    case picture
    case thought
    case subagent
    case other

    public static var unknownFallback: WatchStepGlyph { .other }
}

/// One step in the words the iPhone shows for it: Ran go test ./ratelimit
public struct WatchStepLine: Codable, Sendable, Equatable, Hashable {
    /// In the language of the iPhone.
    public var text: String
    public var glyph: WatchStepGlyph
    public var isFailed: Bool
    public var isSkipped: Bool

    public init(text: String, glyph: WatchStepGlyph, isFailed: Bool = false, isSkipped: Bool = false) {
        self.text = text
        self.glyph = glyph
        self.isFailed = isFailed
        self.isSkipped = isSkipped
    }

    private enum CodingKeys: String, CodingKey { case text, glyph, isFailed, isSkipped }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        text = try container.decode(String.self, forKey: .text)
        glyph = try container.decodeIfPresent(WatchStepGlyph.self, forKey: .glyph) ?? .other
        isFailed = try container.decodeIfPresent(Bool.self, forKey: .isFailed) ?? false
        isSkipped = try container.decodeIfPresent(Bool.self, forKey: .isSkipped) ?? false
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(text, forKey: .text)
        try container.encode(glyph, forKey: .glyph)
        if isFailed { try container.encode(true, forKey: .isFailed) }
        if isSkipped { try container.encode(true, forKey: .isSkipped) }
    }
}

public enum WatchWorkCountKind: String, ResilientStringEnum, CaseIterable {
    case edits
    case commands
    case filesRead
    case searches
    case subagents
    /// Sent by a newer iPhone. The Watch leaves the number out.
    case unknown

    public static var unknownFallback: WatchWorkCountKind { .unknown }
}

public struct WatchWorkCount: Codable, Sendable, Equatable, Hashable {
    public var kind: WatchWorkCountKind
    public var count: Int

    public init(kind: WatchWorkCountKind, count: Int) {
        self.kind = kind
        self.count = count
    }
}

public enum WatchWorkOutcome: String, ResilientStringEnum, CaseIterable {
    case completed
    case stopped
    case failed

    public static var unknownFallback: WatchWorkOutcome { .completed }
}

/// The steps between two messages in two lines: Worked 39s · 1 failed / Ran go test ./ratelimit
public struct WatchWorkLine: Codable, Sendable, Equatable, Hashable {
    public var outcome: WatchWorkOutcome
    /// `nil` when nobody measured it.
    public var seconds: Int?
    public var failedCount: Int
    /// What there was most of. The Watch names one kind only.
    public var most: WatchWorkCount?
    public var lastStep: WatchStepLine?
    /// The last request that was answered among these steps.
    public var ask: WatchSettledAsk?
    /// How far the agent is in its own list of steps: 3 of 5 done
    public var plan: WatchPlanProgress?
    /// Why the turn ended here, when it didn't end by itself.
    public var problem: String?

    public init(
        outcome: WatchWorkOutcome = .completed,
        seconds: Int? = nil,
        failedCount: Int = 0,
        most: WatchWorkCount? = nil,
        lastStep: WatchStepLine? = nil,
        ask: WatchSettledAsk? = nil,
        plan: WatchPlanProgress? = nil,
        problem: String? = nil
    ) {
        self.outcome = outcome
        self.seconds = seconds
        self.failedCount = failedCount
        self.most = most
        self.lastStep = lastStep
        self.ask = ask
        self.plan = plan
        self.problem = problem
    }

    private enum CodingKeys: String, CodingKey {
        case outcome, seconds, failedCount, most, lastStep, ask, plan, problem
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        outcome = try container.decodeIfPresent(WatchWorkOutcome.self, forKey: .outcome) ?? .completed
        seconds = try container.decodeIfPresent(Int.self, forKey: .seconds)
        failedCount = try container.decodeIfPresent(Int.self, forKey: .failedCount) ?? 0
        most = try container.decodeIfPresent(WatchWorkCount.self, forKey: .most)
        lastStep = try container.decodeIfPresent(WatchStepLine.self, forKey: .lastStep)
        ask = try container.decodeIfPresent(WatchSettledAsk.self, forKey: .ask)
        plan = try container.decodeIfPresent(WatchPlanProgress.self, forKey: .plan)
        problem = try container.decodeIfPresent(String.self, forKey: .problem)
    }

    /// One line for work that a page boundary cut in two. `later` ran last, so its last step stays.
    public func joined(with later: WatchWorkLine) -> WatchWorkLine {
        let times = [seconds, later.seconds].compactMap { $0 }
        let mostOfBoth: WatchWorkCount? = {
            guard let most else { return later.most }
            guard let other = later.most else { return most }
            if most.kind == other.kind { return WatchWorkCount(kind: most.kind, count: most.count + other.count) }
            return other.count > most.count ? other : most
        }()
        return WatchWorkLine(
            outcome: later.outcome,
            seconds: times.isEmpty ? nil : times.reduce(0, +),
            failedCount: failedCount + later.failedCount,
            most: mostOfBoth,
            lastStep: later.lastStep ?? lastStep,
            ask: later.ask ?? ask,
            plan: later.plan ?? plan,
            problem: later.problem ?? problem
        )
    }
}

public struct WatchPlanProgress: Codable, Sendable, Equatable, Hashable {
    public var done: Int
    public var total: Int

    public init(done: Int, total: Int) {
        self.done = done
        self.total = total
    }
}

// MARK: - What the Watch shows as a row

/// Things the Watch names and doesn't open.
public enum WatchFileKind: String, ResilientStringEnum, CaseIterable {
    case markdown
    case html
    case link
    case pdf
    case notebook
    case image
    case video
    case audio
    case document
    /// `detail` is the language: Go
    case code
    /// All changed files of the last turn.
    case changes
    /// `detail` is the ending in capitals: PARQUET
    case other

    public static var unknownFallback: WatchFileKind { .other }
}

/// Files with a name of their own in both languages.
public enum WatchFileRole: String, ResilientStringEnum, CaseIterable {
    case plan
    case walkthrough
    case tasks
    case none

    public static var unknownFallback: WatchFileRole { .none }
}

public struct WatchFileCard: Codable, Sendable, Equatable, Identifiable, Hashable {
    /// The full path or address, so the iPhone opens this one.
    public var path: String
    /// The file name. Empty when `role` or `kind` says it.
    public var name: String
    public var kind: WatchFileKind
    public var role: WatchFileRole?
    public var detail: String?
    /// For `.changes`.
    public var fileCount: Int?
    public var additions: Int?
    public var deletions: Int?

    public var id: String { "\(kind.rawValue)|\(path)" }

    public init(
        path: String,
        name: String,
        kind: WatchFileKind,
        role: WatchFileRole? = nil,
        detail: String? = nil,
        fileCount: Int? = nil,
        additions: Int? = nil,
        deletions: Int? = nil
    ) {
        self.path = path
        self.name = name
        self.kind = kind
        self.role = role
        self.detail = detail
        self.fileCount = fileCount
        self.additions = additions
        self.deletions = deletions
    }
}

/// What a conversation made, newest first. A read that failed is not the same as nothing made.
public struct WatchFileList: Codable, Sendable, Equatable, Hashable {
    public static let maxCards = 3

    public var cards: [WatchFileCard]
    public var moreCount: Int
    public var failure: WatchDetailFailure?

    public init(cards: [WatchFileCard], moreCount: Int = 0, failure: WatchDetailFailure? = nil) {
        self.cards = cards
        self.moreCount = moreCount
        self.failure = failure
    }

    /// The newest ones, and how many the iPhone has besides.
    public static func newest(of all: [WatchFileCard], failure: WatchDetailFailure? = nil) -> WatchFileList {
        WatchFileList(
            cards: Array(all.prefix(maxCards)),
            moreCount: max(0, all.count - maxCards),
            failure: failure
        )
    }
}

/// Part of a reply that isn't text. The nth `WatchReplyRow.placeholder` in the text stands for the nth row.
public enum WatchReplyRowKind: String, ResilientStringEnum, CaseIterable {
    /// `name` is the language, `lineCount` its length.
    case code
    /// With `columnCount` and `rowCount`.
    case table
    /// `name` is the language it is written in: Mermaid
    case diagram
    case formula
    /// With `rowCount`.
    case slides
    case widget
    /// Only the computer can show it.
    case panel
    case plugin
    case signIn
    /// A picture, a page or a file, see `file`.
    case file
    /// Sent by a newer iPhone.
    case other

    public static var unknownFallback: WatchReplyRowKind { .other }
}

public struct WatchReplyRow: Codable, Sendable, Equatable, Hashable {
    /// Alone in a paragraph where the row belongs. No Markdown has a meaning for it.
    public static let placeholder = "\u{FFFC}"

    public var kind: WatchReplyRowKind
    public var name: String?
    public var lineCount: Int?
    public var columnCount: Int?
    public var rowCount: Int?
    /// For `.file`.
    public var file: WatchFileCard?

    public init(
        kind: WatchReplyRowKind,
        name: String? = nil,
        lineCount: Int? = nil,
        columnCount: Int? = nil,
        rowCount: Int? = nil,
        file: WatchFileCard? = nil
    ) {
        self.kind = kind
        self.name = name
        self.lineCount = lineCount
        self.columnCount = columnCount
        self.rowCount = rowCount
        self.file = file
    }
}

// MARK: - What waits for the person

public enum WatchNeedKind: String, ResilientStringEnum, CaseIterable {
    case approval
    case plan
    case question
    case subagents
    /// Something only the computer can answer. Also what a newer iPhone names and this Watch doesn't know.
    case onComputer
    /// Something waits, and the iPhone hasn't loaded yet what it is.
    case unnamed

    public static var unknownFallback: WatchNeedKind { .onComputer }
}

/// The first line of a conversation that waits: Needs approval · 3m
public struct WatchNeed: Codable, Sendable, Equatable, Hashable {
    public var kind: WatchNeedKind
    /// Subagents that wait.
    public var count: Int?
    /// `nil` when nobody knows, and then no time is shown.
    public var since: Date?

    public init(kind: WatchNeedKind, count: Int? = nil, since: Date? = nil) {
        self.kind = kind
        self.count = count
        self.since = since
    }
}

/// A request that was allowed or denied, as the iPhone says it in the conversation: You allowed go test
public struct WatchSettledAsk: Codable, Sendable, Equatable, Hashable {
    public var isAllowed: Bool
    public var what: String
    public var at: Date?

    public init(isAllowed: Bool, what: String, at: Date? = nil) {
        self.isAllowed = isAllowed
        self.what = what
        self.at = at
    }
}

public struct WatchQuestionOption: Codable, Sendable, Equatable, Identifiable, Hashable {
    /// The exact words of the agent. They are the answer, so they are never cut or cleaned up.
    public var answer: String
    /// The same without its remark, for the row.
    public var title: String
    public var subtitle: String?
    public var isRecommended: Bool

    public var id: String { answer }

    public init(answer: String, title: String, subtitle: String? = nil, isRecommended: Bool = false) {
        self.answer = answer
        self.title = title
        self.subtitle = subtitle
        self.isRecommended = isRecommended
    }
}

/// A question of the agent, with what the Watch needs to answer exactly this one.
public struct WatchQuestion: Codable, Sendable, Equatable, Identifiable, Hashable {
    /// More don't fit on a wrist.
    public static let maxOptionsOnWatch = 4

    /// See `ApprovalRequestReference`. Goes back with the answer.
    public var requestId: String
    public var stepIndex: Int
    public var text: String
    /// Empty when there are none, and when the question is for the iPhone.
    public var options: [WatchQuestionOption]
    public var optionCount: Int
    public var isMultiSelect: Bool
    /// How many the agent asked in one go. Only the first one is here.
    public var questionCount: Int
    public var askedAt: Date?

    public var id: String { requestId }

    public init(
        requestId: String,
        stepIndex: Int,
        text: String,
        options: [WatchQuestionOption],
        optionCount: Int? = nil,
        isMultiSelect: Bool = false,
        questionCount: Int = 1,
        askedAt: Date? = nil
    ) {
        self.requestId = requestId
        self.stepIndex = stepIndex
        self.text = text
        self.optionCount = max(options.count, optionCount ?? 0)
        self.isMultiSelect = isMultiSelect
        self.questionCount = max(1, questionCount)
        self.askedAt = askedAt
        self.options = []
        if isAnsweredOnWatch { self.options = options }
    }

    private enum CodingKeys: String, CodingKey {
        case requestId, stepIndex, text, options, optionCount, isMultiSelect, questionCount, askedAt
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.init(
            requestId: try container.decode(String.self, forKey: .requestId),
            stepIndex: try container.decode(Int.self, forKey: .stepIndex),
            text: try container.decode(String.self, forKey: .text),
            options: try container.decodeIfPresent([WatchQuestionOption].self, forKey: .options) ?? [],
            optionCount: try container.decodeIfPresent(Int.self, forKey: .optionCount),
            isMultiSelect: try container.decodeIfPresent(Bool.self, forKey: .isMultiSelect) ?? false,
            questionCount: try container.decodeIfPresent(Int.self, forKey: .questionCount) ?? 1,
            askedAt: try container.decodeIfPresent(Date.self, forKey: .askedAt)
        )
    }

    /// One question with one answer, short enough to see all of it. Everything else is for the iPhone.
    public var isAnsweredOnWatch: Bool {
        !isMultiSelect && questionCount == 1 && optionCount <= Self.maxOptionsOnWatch
    }
}

// MARK: - Sound

/// How the sound in a `WatchVoiceAudioRequest` is packed.
public enum WatchVoiceAudioFormat: String, ResilientStringEnum, CaseIterable {
    case pcm16
    /// AAC in an MPEG-4 file.
    case aac

    public static var unknownFallback: WatchVoiceAudioFormat { .pcm16 }
}
