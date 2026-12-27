import Foundation

// What the Watch writes for the parts of a conversation. Every word comes from specs/ue/ue-spec.json.

/// A line with an end that can be left out: Worked 39s, then 1 failed
public struct WatchWorkTitle: Sendable, Equatable {
    public var text: String
    /// Goes first when there is no room for both.
    public var detail: String?
    public var isDetailFailed = false
    public var isFailed = false

    /// The whole line, as VoiceOver says it.
    public var sentence: String { [text, detail].compactMap { $0 }.joined(separator: ", ") }
}

public extension WatchWorkLine {
    /// `nil` when there is nothing to say about the work but its last step.
    func title(style: PocketIonTime.Style = .row, _ language: AppLanguage) -> WatchWorkTitle? {
        let took = seconds.map { PocketIonTime.took($0, style: style, language) }
        switch outcome {
        case .stopped:
            return WatchWorkTitle(text: took.map { PocketIonWords.stoppedAfter($0, language) } ?? PocketIonWords.stopped(language))
        case .failed:
            let failed = PocketIonConversationState.failed.word(language) ?? ""
            return WatchWorkTitle(text: took.map { PocketIonWords.failedAfter($0, language) } ?? failed, isFailed: true)
        case .completed:
            let count = failedCount > 0 ? PocketIonWords.commandsFailed(failedCount, language) : most?.words(language)
            guard let took else {
                return count.map { WatchWorkTitle(text: $0, isFailed: failedCount > 0) }
            }
            return WatchWorkTitle(
                text: PocketIonWords.worked(took, language), detail: count, isDetailFailed: failedCount > 0
            )
        }
    }
}

public extension WatchWorkCount {
    func words(_ language: AppLanguage) -> String? {
        guard count > 0 else { return nil }
        switch kind {
        case .edits: return PocketIonWords.edits(count, language)
        case .commands: return PocketIonWords.commands(count, language)
        case .filesRead: return PocketIonWords.filesRead(count, language)
        case .searches: return PocketIonWords.searches(count, language)
        case .subagents: return PocketIonWords.subagents(count, language)
        case .unknown: return nil
        }
    }
}

public extension WatchPlanProgress {
    /// 3 of 5 done
    func words(_ language: AppLanguage) -> String {
        PocketIonWords.partDone("\(done)" + PocketIonWords.outOf("\(total)", language), language)
    }
}

public extension WatchSettledAsk {
    /// You allowed go test
    func words(_ language: AppLanguage) -> String {
        isAllowed ? PocketIonWords.youAllowed(what, language) : PocketIonWords.youDenied(what, language)
    }
}

public extension WatchNeed {
    /// Needs approval, 1 subagent blocked
    func words(_ language: AppLanguage) -> String {
        switch kind {
        case .approval: return PocketIonConversationState.needsYou.word(language) ?? ""
        case .plan: return PocketIonWords.planToReview(language)
        case .question:
            let count = count ?? 1
            return count > 1 ? PocketIonWords.questions(count, language) : PocketIonWords.question(language)
        case .subagents: return PocketIonWords.subagentsBlocked(max(1, count ?? 1), language)
        case .onComputer, .unnamed: return PocketIonWords.needsYou(language)
        }
    }
}

public extension WatchQuestion {
    /// Why the Watch shows no buttons for this one: Pick any of 6, 1 of 3. `nil` when it does.
    func limit(_ language: AppLanguage) -> String? {
        if questionCount > 1 { return "1" + PocketIonWords.outOf("\(questionCount)", language) }
        if isMultiSelect { return PocketIonWords.pickAnyOf(optionCount, language) }
        return optionCount > Self.maxOptionsOnWatch ? PocketIonWords.pickOneOf(optionCount, language) : nil
    }
}

// MARK: - Cards

/// The two lines of a card on the Watch.
public struct WatchCardText: Sendable, Equatable {
    public var name: String
    public var kind: String?
    /// +40 −6 in place of a kind.
    public var additions: Int?
    public var deletions: Int?

    public init(name: String, kind: String? = nil, additions: Int? = nil, deletions: Int? = nil) {
        self.name = name
        self.kind = kind
        self.additions = additions
        self.deletions = deletions
    }

    /// Full reply, 1,240 words
    public static func fullReply(words: Int?, _ language: AppLanguage) -> WatchCardText {
        WatchCardText(name: PocketIonWords.fullReply(language), kind: words.map { grouped($0) { PocketIonWords.words($0, language) } })
    }

    /// The first line of a long message of one's own, and Text · 214 lines
    public static func ownText(firstLine: String, lines: Int?, _ language: AppLanguage) -> WatchCardText {
        let count = lines.flatMap { $0 > 1 ? grouped($0) { PocketIonWords.lines($0, language) } : nil }
        return WatchCardText(name: firstLine, kind: joined(PocketIonWords.text(language), count))
    }

    /// 1,240 words in place of 1240 words.
    private static func grouped(_ count: Int, _ words: (Int) -> String) -> String {
        words(count).replacingOccurrences(of: "\(count)", with: count.formatted(.number.locale(Locale(identifier: "en_US"))))
    }

    static func joined(_ parts: String?...) -> String? {
        let known = parts.compactMap { $0 }.filter { !$0.isEmpty }
        return known.isEmpty ? nil : known.joined(separator: " · ")
    }
}

public extension WatchFileCard {
    func text(_ language: AppLanguage) -> WatchCardText {
        if kind == .changes {
            return WatchCardText(
                name: PocketIonWords.filesChanged(fileCount ?? 1, language), additions: additions ?? 0, deletions: deletions ?? 0
            )
        }
        let kindWords = kindText(language)
        let shown = nameText(language)
        guard !shown.isEmpty else {
            return WatchCardText(name: kindWords ?? PocketIonWords.newKind(language))
        }
        return WatchCardText(name: shown, kind: kindWords)
    }

    private func nameText(_ language: AppLanguage) -> String {
        switch role {
        case .plan: return PocketIonWords.planFile(language)
        case .walkthrough: return PocketIonWords.walkthroughFile(language)
        case .tasks: return PocketIonWords.tasksFile(language)
        case .none?, nil: break
        }
        guard name.isEmpty else { return name }
        if kind == .image, let count = fileCount, count > 1 { return PocketIonWords.images(count, language) }
        return kind == .link ? PocketIonWords.preview(language) : ""
    }

    private func kindText(_ language: AppLanguage) -> String? {
        switch kind {
        case .markdown: return "Markdown"
        case .html: return PocketIonWords.htmlPage(language)
        case .link: return detail
        case .pdf: return "PDF"
        case .notebook: return PocketIonWords.notebook(language)
        case .image: return name.isEmpty && fileCount ?? 1 > 1 ? nil : PocketIonWords.image(language)
        case .video: return PocketIonWords.video(language)
        case .audio: return PocketIonWords.audio(language)
        case .document: return detail.map { PocketIonWords.whatDocument($0, language) }
        case .code, .other: return detail
        case .changes: return nil
        }
    }
}

public extension WatchReplyRow {
    func text(_ language: AppLanguage) -> WatchCardText {
        switch kind {
        case .code:
            return WatchCardText(
                name: PocketIonWords.codeBlock(language),
                kind: WatchCardText.joined(name, lineCount.map { PocketIonWords.lines($0, language) })
            )
        case .table:
            return WatchCardText(
                name: PocketIonWords.table(language),
                kind: WatchCardText.joined(
                    columnCount.map { PocketIonWords.columns($0, language) }, rowCount.map { PocketIonWords.rows($0, language) }
                )
            )
        case .diagram: return WatchCardText(name: PocketIonWords.diagram(language), kind: name)
        case .formula: return WatchCardText(name: PocketIonWords.formula(language), kind: name)
        case .slides:
            return WatchCardText(name: PocketIonWords.slides(language), kind: rowCount.map { PocketIonWords.slides($0, language) })
        case .widget:
            return WatchCardText(name: name ?? PocketIonWords.widget(language), kind: PocketIonWords.interactive(language))
        case .panel:
            return WatchCardText(name: name ?? PocketIonWords.widget(language), kind: PocketIonWords.onYourComputer(language))
        case .plugin:
            return WatchCardText(
                name: name.map { PocketIonWords.whatPlugin($0, language) } ?? PocketIonWords.pluginCard(language),
                kind: PocketIonWords.onIPhone(language)
            )
        case .signIn: return WatchCardText(name: PocketIonWords.signInCard(language), kind: PocketIonWords.onIPhone(language))
        case .file:
            return file?.text(language) ?? WatchReplyRow(kind: .other).text(language)
        case .other:
            return WatchCardText(name: PocketIonWords.newKind(language), kind: PocketIonWords.updatePocketIon(language))
        }
    }
}
