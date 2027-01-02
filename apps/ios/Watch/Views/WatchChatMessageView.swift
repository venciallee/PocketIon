import AntigravityData
import SwiftUI

/// One thing in a conversation: your words, a reply with the work before it, or a line about its state.
struct WatchChatItemView: View {
    let content: WatchConversationPage.Content
    let store: WatchAppStore
    let cascadeId: String
    let told: WatchToldCard?
    var onReview: (() -> Void)? = nil
    let onTap: (_ id: String, _ file: WatchFileCard?) -> Void

    @Environment(\.watchLanguage) private var language

    var body: some View {
        switch content {
        case .own(let message):
            WatchOwnMessageView(message: message, told: told, onTap: onTap) { commandId in
                store.retryQueuedMessage(commandId: commandId)
            }
        case .reply(let message, let head):
            VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                if let head { tappableHeadLine(head) }
                WatchReplyText(message: message, told: told, onTap: onTap)
            }
        case .line(let head, let words):
            let block = VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                headLine(head)
                if let words, !words.isEmpty { reading(words) }
            }
            if case .need = head, let onReview {
                block
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
                    .onTapGesture(perform: onReview)
            } else {
                block
            }
        case .onComputer(let need):
            VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                headLine(.need(need))
                reading(PocketIonWords.onlyOnComputer(language))
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("watch.chat.onComputer")
        case .problem(let problem, let retry):
            problemView(problem, retry: retry)
        case .question(let question, let sending):
            WatchQuestionView(question: question, sending: sending, link: store.linkState(for: store.session(for: cascadeId))) {
                store.answerQuestion(question, with: $0, in: cascadeId)
            }
            .id(question.requestId)
        case .answered(let answer):
            WatchAnsweredView(answer: answer)
        }
    }

    @ViewBuilder private func tappableHeadLine(_ head: WatchConversationPage.Head) -> some View {
        if case .need = head, let onReview {
            headLine(head)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
                .onTapGesture(perform: onReview)
        } else {
            headLine(head)
        }
    }

    @ViewBuilder private func headLine(_ head: WatchConversationPage.Head) -> some View {
        switch head {
        case .work(let work): WatchWorkView(work: work)
        case .need(let need): WatchNeedLine(need: need)
        case .cut(let link): WatchCutLine(link: link, snapshot: store.snapshot)
        }
    }

    private func reading(_ words: String) -> some View {
        Text(words)
            .watchFont(.read)
            .watchBoardLines(.read)
            .foregroundStyle(WatchTheme.ink)
            .fixedSize(horizontal: false, vertical: true)
    }

    private func problemView(_ problem: String, retry: String) -> some View {
        VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
            Text(PocketIonWords.stopped(language))
                .watchFont(.glance, weight: .semibold)
                .watchBoardLines(.glance)
                .foregroundStyle(WatchTheme.coral)
            reading(problem)
            Button {
                store.send(retry, to: .reply(cascadeId: cascadeId))
            } label: {
                Text(PocketIonWords.retry(language))
                    .watchFont(.act, weight: .semibold)
                    .foregroundStyle(WatchTheme.ink)
                    .frame(maxWidth: .infinity)
                    .frame(height: WatchMetrics.button)
                    .background(WatchGlassCapsuleBackground())
                    .watchTouchHeight(WatchMetrics.button)
            }
            .buttonStyle(WatchTactileButtonStyle())
            .padding(.top, WatchMetrics.pair)
            .padding(.horizontal, WatchChatMetrics.cardOutset)
            .accessibilityIdentifier("watch.chat.retryTurn")
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("watch.chat.problem")
    }
}

// MARK: - Your own words

/// A bubble at the right. Longer than ten lines it is a card, and what was sent along stands under it.
struct WatchOwnMessageView: View {
    private static let padding = EdgeInsets(top: 9, leading: 13, bottom: 9, trailing: 13)
    private static let cardWidth: CGFloat = 174
    private static let cardHeight: CGFloat = 50
    private static let cardGap: CGFloat = 8
    private static let clock: CGFloat = 11
    private static let attachmentGap: CGFloat = 5

    let message: WatchChatBubbleItem
    let told: WatchToldCard?
    let onTap: (_ id: String, _ file: WatchFileCard?) -> Void
    let onSendAgain: (_ commandId: String) -> Void

    @Environment(\.watchLanguage) private var language
    @ScaledMetric private var size: CGFloat

    init(
        message: WatchChatBubbleItem,
        told: WatchToldCard?,
        onTap: @escaping (_ id: String, _ file: WatchFileCard?) -> Void,
        onSendAgain: @escaping (_ commandId: String) -> Void
    ) {
        self.message = message
        self.told = told
        self.onTap = onTap
        self.onSendAgain = onSendAgain
        let style = WatchTypeStyle.act
        _size = ScaledMetric(
            wrappedValue: style.baseSize(compact: WatchTypography.isCompactWatch), relativeTo: style.relativeTextStyle
        )
    }

    private var isWaiting: Bool { message.isOnItsWay }

    private var isLong: Bool {
        if message.isTruncated || message.lineCount ?? 0 > WatchReplyCut.maxLines { return true }
        let width = WatchTypography.screenWidth - 2 * WatchMetrics.wordEdge - Self.padding.leading - Self.padding.trailing
        let lines = WatchLineCount.lines(of: runs, width: width, font: WatchReplyFont(size: size))
        return lines > WatchReplyCut.maxLines
    }

    /// Commands and names stand out: /plan move @limiter.go
    private var runs: [WatchReplyRun] {
        var rest = Substring(message.text)
        var runs: [WatchReplyRun] = []
        for name in message.names ?? [] {
            guard let place = rest.range(of: name) else { continue }
            runs.append(WatchReplyRun(String(rest[..<place.lowerBound])))
            runs.append(WatchReplyRun(name, isBold: true))
            rest = rest[place.upperBound...]
        }
        return (runs + [WatchReplyRun(String(rest))]).filter { !$0.text.isEmpty }
    }

    var body: some View {
        VStack(alignment: .trailing, spacing: WatchMetrics.sibling) {
            if isLong {
                card
            } else if !message.text.isEmpty {
                bubble
            }
            ForEach(Array((message.rows ?? []).enumerated()), id: \.offset) { _, row in attachment(row) }
            switch message.deliveryState {
            case .queued: queuedLine
            case .failed: notSentLine
            case .delivered, nil: EmptyView()
            }
        }
        .frame(maxWidth: .infinity, alignment: .trailing)
    }

    private var bubble: some View {
        let words = WatchRunsText(runs: runs, style: .act, font: WatchReplyFont(size: size))
        // One that needs a second line takes the whole width.
        return ViewThatFits(in: .horizontal) {
            words
            words
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(Self.padding)
        .watchBubble(isWaiting: isWaiting)
        .accessibilityIdentifier("watch.chat.ownMessage")
    }

    private var card: some View {
        let firstLine = message.text.split(separator: "\n").first.map(String.init) ?? ""
        let text = WatchCardText.ownText(firstLine: firstLine, lines: message.lineCount, language)
        return Button {
            onTap(message.id, nil)
        } label: {
            HStack(spacing: Self.cardGap) {
                WatchMark.tile("doc.text")
                VStack(alignment: .leading, spacing: WatchMetrics.rowLineGap) {
                    Text(text.name)
                        .watchFont(.act, weight: .semibold)
                        .foregroundStyle(WatchTheme.ink)
                        .lineLimit(1)
                    WatchThingKind(text: text, told: told?.id == message.id ? told?.words : nil)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.leading, WatchMetrics.shapeEdge)
            .padding(.trailing, WatchMetrics.padding)
            .frame(maxWidth: Self.cardWidth, minHeight: Self.cardHeight)
            .watchBubble(isWaiting: isWaiting)
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityElement(children: .combine)
        .accessibilityHint(PocketIonWords.onIPhone(language))
        .accessibilityIdentifier("watch.chat.ownText")
    }

    /// 2 images, brand.pdf
    private func attachment(_ row: WatchReplyRow) -> some View {
        HStack(spacing: Self.attachmentGap) {
            Image(systemName: row.systemName)
                .font(.system(size: Self.clock, weight: .medium))
                .accessibilityHidden(true)
            Text(row.text(language).name)
                .watchFont(.glance)
                .lineLimit(1)
                .truncationMode(.middle)
        }
        .foregroundStyle(WatchTheme.soft)
    }

    private var clock: some View {
        Image(systemName: "clock")
            .font(.system(size: Self.clock, weight: .semibold))
            .foregroundStyle(message.deliveryState == .failed ? WatchTheme.coral : WatchTheme.amber)
            .accessibilityHidden(true)
    }

    private var queuedLine: some View {
        HStack(spacing: WatchMetrics.pair) {
            clock
            // The reason has the name of a computer in it. It gets a little smaller, and then a second line.
            ViewThatFits(in: .horizontal) {
                queuedWords.watchFont(.glance).watchBoardLines(.glance).lineLimit(1)
                queuedWords.watchFont(.glance, scale: WatchTypography.shrink).watchBoardLines(.glance).lineLimit(1)
                queuedWords.watchFont(.glance).watchBoardLines(.glance).lineLimit(2)
            }
        }
        // The clock is taller than the words. Without this the page is a point too long and opens scrolled.
        .padding(.bottom, -1)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("watch.chat.queuedTail")
    }

    private var queuedWords: Text {
        Text(PocketIonWords.queued(language)).fontWeight(.semibold).foregroundStyle(WatchTheme.amber)
            + Text(message.queuedReason.map { " · \($0)" } ?? "").foregroundStyle(WatchTheme.soft)
    }

    private var notSentLine: some View {
        HStack(spacing: WatchMetrics.pair) {
            clock
            (Text(PocketIonWords.notSent(language)).fontWeight(.semibold).foregroundStyle(WatchTheme.coral)
                + Text(message.commandId == nil ? "" : " ·").foregroundStyle(WatchTheme.soft))
                .watchFont(.glance)
                .watchBoardLines(.glance)
                .accessibilityLabel(PocketIonWords.notSent(language))
                .accessibilityIdentifier("watch.chat.failedTail")
            if let commandId = message.commandId {
                Button {
                    onSendAgain(commandId)
                } label: {
                    Text(PocketIonWords.sendAgain(language))
                        .watchFont(.glance, weight: .semibold)
                        .watchBoardLines(.glance)
                        .foregroundStyle(WatchTheme.ink)
                        .watchTouchHeight(WatchChatMetrics.ring)
                }
                .buttonStyle(WatchTactileButtonStyle())
                .accessibilityIdentifier("watch.chat.sendAgain")
            }
        }
        .lineLimit(1)
        .minimumScaleFactor(0.8)
    }
}
