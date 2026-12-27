import Foundation

/// One stretch inside a folded turn, in the order it happened (`v2-ds-chat-type`, "When a turn ends").
/// Kept in `CascadeEvidenceGroupMetadata.segments`; empty for a plain work group.
public enum EvidenceSegment: Sendable, Equatable {
    /// Commands, edits, reads and other tool steps between two notes. Never empty.
    case work([CascadeStep])
    /// A short message the agent wrote between two stretches of work, shown where it was said.
    case note(CascadeStep)

    public var firstStep: CascadeStep? {
        switch self {
        case .work(let steps): return steps.first
        case .note(let step): return step
        }
    }

    public var lastStep: CascadeStep? {
        switch self {
        case .work(let steps): return steps.last
        case .note(let step): return step
        }
    }
}

/// Folds a finished turn into one line of work plus its answer.
///
/// A second pure pass over `CascadeDisplayItem.buildDisplayItems`: O(n) in the number of items and steps, no
/// regular expressions, no shared state. It returns its input unchanged (same array storage) when nothing folds.
/// Mirrors KMP `TurnFoldPolicy` (`dev.antigravity.shared.model`) case for case.
public enum TurnFoldPolicy {
    /// Longest note that may fold, counted in Unicode code points after trimming. Code points (not UTF-16 units,
    /// bytes or grapheme clusters) are the one unit Kotlin and Swift count the same way: a Chinese character is 1,
    /// a plain emoji is 1, a joined emoji is the number of its parts.
    public static let maxNoteCharacters = 240

    /// `turnKey` of a turn whose question is not loaded (the top of a partly loaded conversation).
    public static let headTurnKey = "head"

    /// Returns `true` when `step` is a note that may fold into the work around it: a completed agent message of one
    /// plain paragraph, at most `maxNoteCharacters` long, that asks for nothing and carries no file, picture or card.
    public static func isFoldableNote(_ step: CascadeStep) -> Bool {
        guard step.type == .plannerResponse || step.type == .notifyUser else { return false }
        guard step.status == .done || step.status == .unspecified else { return false }
        guard !step.isQueuedInOutbox, step.requestedInteraction == nil, !step.isErrorMessageStep else { return false }
        guard step.voiceSummary == nil,
              step.subagent == nil,
              step.dynamicWorkflow == nil,
              step.swarmBoard == nil,
              step.mcpToolCall == nil,
              step.attachedMedia.isEmpty else {
            return false
        }
        // Files to review render as a card or as pills under the message.
        guard let payload = step.plannerResponse, payload.referencedFiles.isEmpty else { return false }
        return isShortPlainParagraph(payload.response)
    }

    /// Stable key of the turn that contains `items[index]`: the `displayId` of the turn's confirmed `USER_INPUT`
    /// (kept from the optimistic send to the confirmed message), or `headTurnKey` when it is not loaded.
    public static func turnKey(in items: [CascadeDisplayItem], at index: Int) -> String {
        var i = min(index, items.count - 1)
        while i >= 0 {
            if let boundary = turnBoundaryStep(items[i]) { return boundary.displayId }
            i -= 1
        }
        return headTurnKey
    }

    /// `turnKey` of the last turn.
    public static func trailingTurnKey(in items: [CascadeDisplayItem]) -> String {
        turnKey(in: items, at: items.count - 1)
    }

    /// Last step index of the last turn, or `nil` when it holds no agent step yet. Remember it when a turn ends and
    /// pass it to `fold` as `foldedThroughStepIndex` if a background task wakes the agent in the same turn.
    public static func trailingTurnLastStepIndex(in items: [CascadeDisplayItem]) -> Int? {
        for item in items.reversed() {
            if turnBoundaryStep(item) != nil { return nil }
            if case .single(let step) = item, step.isQueuedInOutbox { continue }
            if let index = item.lastStepIndex { return index }
        }
        return nil
    }

    /// Folds every finished turn of `items` (raw or already folded display items).
    ///
    /// - A turn is what stands between two confirmed `USER_INPUT` items; queued outbox messages are no boundary.
    /// - The last message of a turn is its answer: it never folds, and what follows it stays as it is.
    /// - Before the answer, a run of work groups and foldable notes becomes one group, up to its last work group.
    ///   Longer messages, approvals, questions, unrecovered errors, pictures and cards stay and end the run.
    ///   In-turn auto-retried errors are already absorbed into work groups by `CascadeDisplayItem.buildDisplayItems`.
    /// - A run that is one single work group is kept as it is, with the same id.
    ///
    /// - Parameters:
    ///   - isTrailingTurnActive: the last turn is streaming or paused on an approval or a question: leave it alone.
    ///   - foldedThroughStepIndex: in an active last turn, fold up to this step exactly as the finished turn did
    ///     (a background task woke the agent: what was folded stays folded, new work shows below).
    ///   - heldTurnKeys: `turnKey`s to leave alone (part of the work was open, or the reader had scrolled up).
    public static func fold(
        _ items: [CascadeDisplayItem],
        isTrailingTurnActive: Bool,
        foldedThroughStepIndex: Int? = nil,
        heldTurnKeys: Set<String> = []
    ) -> [CascadeDisplayItem] {
        // `out` stays nil until the first merge; `copied` is how much of `items` it already holds.
        var out: [CascadeDisplayItem]?
        var copied = 0

        var turnStart = 0
        var key = headTurnKey
        while turnStart < items.count {
            if let boundary = turnBoundaryStep(items[turnStart]) {
                key = boundary.displayId
                turnStart += 1
                continue
            }
            var turnEnd = turnStart
            while turnEnd < items.count, turnBoundaryStep(items[turnEnd]) == nil { turnEnd += 1 }

            let foldEnd: Int
            if heldTurnKeys.contains(key) {
                foldEnd = turnStart
            } else if turnEnd < items.count || !isTrailingTurnActive {
                foldEnd = turnEnd
            } else if let foldedThroughStepIndex {
                foldEnd = endOfItems(through: foldedThroughStepIndex, in: items, from: turnStart, to: turnEnd)
            } else {
                foldEnd = turnStart
            }

            var answer = foldEnd - 1
            while answer >= turnStart, !isAgentMessage(items[answer]) { answer -= 1 }

            var i = turnStart
            while i < answer {
                guard isRunMember(items[i]) else {
                    i += 1
                    continue
                }
                let runStart = i
                var lastWork = -1
                while i < answer, isRunMember(items[i]) {
                    if case .evidenceGroup = items[i] { lastWork = i }
                    i += 1
                }
                if lastWork > runStart {
                    if out == nil {
                        out = []
                        out?.reserveCapacity(items.count)
                    }
                    out?.append(contentsOf: items[copied..<runStart])
                    out?.append(merge(items[runStart...lastWork]))
                    copied = lastWork + 1
                }
            }
            turnStart = turnEnd
        }

        guard var result = out else { return items }
        out = nil
        result.append(contentsOf: items[copied...])
        return result
    }

    // MARK: - Turns

    private static func turnBoundaryStep(_ item: CascadeDisplayItem) -> CascadeStep? {
        guard case .single(let step) = item, step.type == .userInput, !step.isQueuedInOutbox else { return nil }
        return step
    }

    private static func isAgentMessage(_ item: CascadeDisplayItem) -> Bool {
        guard case .single(let step) = item,
              step.type == .plannerResponse || step.type == .notifyUser,
              !step.isQueuedInOutbox,
              let response = step.plannerResponse?.response else {
            return false
        }
        return response.unicodeScalars.contains { !isSpace($0) }
    }

    private static func isRunMember(_ item: CascadeDisplayItem) -> Bool {
        switch item {
        case .evidenceGroup:
            return true
        case .single(let step):
            return isFoldableNote(step)
        }
    }

    /// End of the leading items of the turn that lie completely at or before `stepIndex`.
    private static func endOfItems(
        through stepIndex: Int,
        in items: [CascadeDisplayItem],
        from turnStart: Int,
        to turnEnd: Int
    ) -> Int {
        var end = turnStart
        for i in turnStart..<turnEnd {
            // A group without steps (a plan alone) has no index: it belongs to whatever follows it.
            guard let last = items[i].lastStepIndex else { continue }
            if last > stepIndex { break }
            end = i + 1
        }
        return end
    }

    // MARK: - One line for a run

    /// Merges a run of work groups and notes whose last item is a work group.
    private static func merge(_ run: ArraySlice<CascadeDisplayItem>) -> CascadeDisplayItem {
        var steps: [CascadeStep] = []
        var segments: [EvidenceSegment] = []
        segments.reserveCapacity(run.count)
        var hasNote = false
        var lastNote: CascadeStep?
        var merged = CascadeEvidenceGroupMetadata()
        var workedSeconds = 0
        var lastGroupId = ""
        for item in run {
            switch item {
            case .single(let note):
                segments.append(.note(note))
                hasNote = true
                lastNote = note
            case .evidenceGroup(let id, let groupSteps, let metadata):
                lastGroupId = id
                steps.append(contentsOf: groupSteps)
                if !metadata.segments.isEmpty {
                    segments.append(contentsOf: metadata.segments)
                    hasNote = true
                } else if !groupSteps.isEmpty {
                    segments.append(.work(groupSteps))
                }
                merged.absorbedThinkingSeconds += metadata.absorbedThinkingSeconds
                workedSeconds += groupSteps.resolveWorkedDurationSeconds(metadata: metadata)
                if let started = metadata.startedAt {
                    merged.startedAt = merged.startedAt.map { min($0, started) } ?? started
                }
                if let ended = metadata.endedAt {
                    merged.endedAt = merged.endedAt.map { max($0, ended) } ?? ended
                }
                if let plan = metadata.stepPlan, !plan.steps.isEmpty { merged.stepPlan = plan }
                merged.hasActiveWork = merged.hasActiveWork || metadata.hasActiveWork
                // The last group speaks for the turn.
                merged.latestFocus = metadata.latestFocus
                merged.outcome = metadata.outcome
            }
        }
        merged.cachedWorkedDurationSeconds = workedSeconds
        merged.filesChangedCount = CascadeEvidenceGroupMetadata.countDistinctChangedFiles(in: steps)
        merged.failedCommandCount = CascadeEvidenceGroupMetadata.countFailedCommands(in: steps)
        merged.commandsCount = CascadeEvidenceGroupMetadata.countCommands(in: steps)
        merged.filesReadCount = CascadeEvidenceGroupMetadata.countFilesRead(in: steps)
        merged.searchesCount = CascadeEvidenceGroupMetadata.countSearches(in: steps)
        merged.subagentsCount = CascadeEvidenceGroupMetadata.countSubagents(in: steps)
        merged.failedStepsCount = CascadeEvidenceGroupMetadata.countFailedSteps(in: steps)
        merged.segments = hasNote ? segments : []
        // The last work step is the one end of the run that older history can't move. A run whose groups hold a plan
        // and no steps is anchored on its last note instead.
        let id = (steps.last ?? lastNote).map { "\($0.cascadeId)-turn-\($0.stepIndex)" } ?? lastGroupId
        return .evidenceGroup(id: id, steps: steps, metadata: merged)
    }

    // MARK: - The shape of a note

    /// `true` when `text` is one plain Markdown paragraph of 1...`maxNoteCharacters` code points. Inline code, bold
    /// and links are fine; a second paragraph, list, heading, code fence, table, quote, rule, display formula,
    /// footnote, picture or HTML tag is not. Long texts stop at the limit instead of being read to the end.
    static func isShortPlainParagraph(_ text: String) -> Bool {
        var chars: [Unicode.Scalar] = []
        chars.reserveCapacity(maxNoteCharacters)
        var end = 0
        var count = 0
        for scalar in text.unicodeScalars {
            let space = isSpace(scalar)
            if count == 0 && space { continue }
            count += 1
            if !space {
                if count > maxNoteCharacters { return false }
                end = count
            }
            if count <= maxNoteCharacters { chars.append(scalar) }
        }
        guard end > 0 else { return false }
        chars.removeLast(chars.count - end)
        return !startsBlock(chars) && !hasPictureOrHtml(chars)
    }

    /// Looks at the head of each line for a paragraph break or a block marker.
    private static func startsBlock(_ text: [Unicode.Scalar]) -> Bool {
        var lineStart = 0
        while lineStart < text.count {
            var lineEnd = lineStart
            while lineEnd < text.count, text[lineEnd] != "\n", text[lineEnd] != "\r" { lineEnd += 1 }
            var head = lineStart
            while head < lineEnd, isSpace(text[head]) { head += 1 }
            var tail = lineEnd
            while tail > head, isSpace(text[tail - 1]) { tail -= 1 }
            if head == tail || isBlockLine(text[head..<tail]) { return true }
            lineStart = lineEnd + 1
            if lineEnd + 1 < text.count, text[lineEnd] == "\r", text[lineEnd + 1] == "\n" { lineStart += 1 }
        }
        return false
    }

    /// `line` has no outer spaces and is never empty.
    private static func isBlockLine(_ line: ArraySlice<Unicode.Scalar>) -> Bool {
        let head = line.startIndex
        let tail = line.endIndex
        func at(_ i: Int) -> Unicode.Scalar { i < tail ? line[i] : "\n" }
        let first = line[head]
        var run = head
        while run < tail, line[run] == first { run += 1 }
        let length = run - head
        switch first {
        case ">":
            return true
        case "#":
            if length <= 6 && isSpace(at(run)) { return true }
        case "-", "*", "+":
            if tail - head > 1 && isSpace(at(head + 1)) { return true }
        case "`":
            if length >= 3 && !line[run..<tail].contains("`") { return true }
        case "~":
            if length >= 3 { return true }
        case "$":
            if length >= 2 { return true }
        case "\\":
            if at(head + 1) == "[" { return true }
        case "[":
            if at(head + 1) == "^" {
                var close = head + 2
                while close < tail, line[close] != "]" { close += 1 }
                if at(close + 1) == ":" { return true }
            }
        case "0"..."9":
            var digits = head
            while digits < tail, digits - head < 9, ("0"..."9").contains(line[digits]) { digits += 1 }
            if at(digits) == "." || at(digits) == ")", digits + 1 < tail, isSpace(line[digits + 1]) { return true }
        default:
            break
        }
        return isRuleOrUnderline(line) || isTableDelimiter(line)
    }

    /// `---`, `***`, `___`, `- - -`, `===`: a rule, or the underline that makes the line above a heading.
    private static func isRuleOrUnderline(_ line: ArraySlice<Unicode.Scalar>) -> Bool {
        guard let mark = line.first, mark == "-" || mark == "*" || mark == "_" || mark == "=" else { return false }
        var marks = 0
        for c in line {
            if c == mark { marks += 1 } else if !isSpace(c) { return false }
        }
        return marks >= 3
    }

    /// The `| --- | :--: |` row that turns the lines around it into a table.
    private static func isTableDelimiter(_ line: ArraySlice<Unicode.Scalar>) -> Bool {
        var bars = 0
        var dashes = 0
        for c in line {
            switch c {
            case "|": bars += 1
            case "-": dashes += 1
            case ":": break
            default: if !isSpace(c) { return false }
            }
        }
        return bars > 0 && dashes > 0
    }

    /// A Markdown picture or an HTML / embed tag outside inline code. `<https://…>` is a link, not a tag.
    private static func hasPictureOrHtml(_ text: [Unicode.Scalar]) -> Bool {
        let end = text.count
        var i = 0
        while i < end {
            switch text[i] {
            case "\\":
                i += 2
            case "`":
                var open = i
                while open < end, text[open] == "`" { open += 1 }
                i = endOfCodeSpan(text, from: open, ticks: open - i) ?? open
            case "!":
                if i + 1 < end, text[i + 1] == "[" {
                    var j = i + 2
                    while j < end - 1 {
                        if text[j] == "]", text[j + 1] == "(" || text[j + 1] == "[" { return true }
                        j += 1
                    }
                }
                i += 1
            case "<":
                if isTag(text[(i + 1)...]) { return true }
                i += 1
            default:
                i += 1
            }
        }
        return false
    }

    /// Index after the closing run of exactly `ticks` backticks, or `nil` when the span never closes.
    private static func endOfCodeSpan(_ text: [Unicode.Scalar], from: Int, ticks: Int) -> Int? {
        var i = from
        while i < text.count {
            guard text[i] == "`" else {
                i += 1
                continue
            }
            var run = i
            while run < text.count, text[run] == "`" { run += 1 }
            if run - i == ticks { return run }
            i = run
        }
        return nil
    }

    private static let linkSchemes: [[Unicode.Scalar]] = ["https://", "http://", "mailto:"].map { Array($0.unicodeScalars) }

    /// `rest` is the text after a `<`.
    private static func isTag(_ rest: ArraySlice<Unicode.Scalar>) -> Bool {
        guard let c = rest.first else { return false }
        guard ("a"..."z").contains(c) || ("A"..."Z").contains(c) || c == "/" || c == "!" || c == "?" else { return false }
        let isLink = linkSchemes.contains { scheme in
            rest.count >= scheme.count && zip(rest, scheme).allSatisfy { lowercasedASCII($0) == $1 }
        }
        return !isLink && rest.contains(">")
    }

    private static func lowercasedASCII(_ c: Unicode.Scalar) -> Unicode.Scalar {
        ("A"..."Z").contains(c) ? Unicode.Scalar(UInt8(c.value) + 32) : c
    }

    /// The white space both platforms trim: ASCII controls and blanks, and the Unicode space separators.
    private static func isSpace(_ c: Unicode.Scalar) -> Bool {
        switch c.value {
        case 0x09...0x0D, 0x20, 0x85, 0xA0, 0x1680, 0x2000...0x200B, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000:
            return true
        default:
            return false
        }
    }
}
