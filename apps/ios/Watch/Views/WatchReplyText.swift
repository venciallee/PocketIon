import AntigravityData
import SwiftUI
import UIKit

/// The letters of a conversation in points, scaled with the text size.
struct WatchReplyFont: Equatable {
    /// Code is a little smaller than the words around it, and as strong.
    private static let codeStep: CGFloat = 2
    private static let signShare: CGFloat = 0.8

    var size: CGFloat

    func font(for run: WatchReplyRun) -> Font {
        let font = run.isCode
            ? Font.system(size: size - Self.codeStep, weight: run.isBold ? .semibold : .medium, design: .monospaced)
            : Font.system(size: size, weight: run.isBold ? .semibold : .regular)
        return run.isItalic ? font.italic() : font
    }

    var signFont: Font { .system(size: size * Self.signShare, weight: .medium) }

    fileprivate func platformFont(for run: WatchReplyRun) -> UIFont {
        let weight: UIFont.Weight = run.isBold ? .semibold : run.isCode ? .medium : .regular
        return run.isCode
            ? .monospacedSystemFont(ofSize: size - Self.codeStep, weight: weight)
            : .systemFont(ofSize: size, weight: weight)
    }
}

/// How many lines some words take. Read once for each width and size: a conversation is drawn often.
@MainActor
enum WatchLineCount {
    private struct Key: Hashable {
        var runs: [WatchReplyRun]
        var width: CGFloat
        var size: CGFloat
    }

    private static let maxKnown = 200
    private static let lineHeight: CGFloat = 20
    private static var known: [Key: Int] = [:]

    static func lines(of runs: [WatchReplyRun], width: CGFloat, font: WatchReplyFont) -> Int {
        let key = Key(runs: runs, width: width, size: font.size)
        if let lines = known[key] { return lines }
        let style = NSMutableParagraphStyle()
        style.minimumLineHeight = lineHeight
        style.maximumLineHeight = lineHeight
        let text = NSMutableAttributedString()
        for run in runs {
            let words = run.sign == nil ? run.text : run.text + "●"
            text.append(NSAttributedString(
                string: words, attributes: [.font: font.platformFont(for: run), .paragraphStyle: style]
            ))
        }
        let box = text.boundingRect(
            with: CGSize(width: width, height: .greatestFiniteMagnitude), options: .usesLineFragmentOrigin, context: nil
        )
        let lines = max(1, Int((box.height / lineHeight).rounded()))
        if known.count >= maxKnown { known.removeAll() }
        known[key] = lines
        return lines
    }
}

/// Words of a reply with their looks.
struct WatchRunsText: View {
    let runs: [WatchReplyRun]
    let style: WatchTypeStyle
    let font: WatchReplyFont

    @Environment(\.watchLanguage) private var language

    var body: some View {
        Group {
            if runs.contains(where: { $0.sign != nil }) {
                text.accessibilityLabel(spoken)
            } else {
                text
            }
        }
        .watchBoardLines(style)
    }

    private var text: Text {
        var whole = Text(verbatim: "")
        var words = AttributedString()
        for run in runs {
            words += styled(run)
            guard let sign = run.sign else { continue }
            whole = Text("\(whole)\(Text(words))\(Text(Image(systemName: Self.systemName(of: sign))).font(font.signFont).foregroundStyle(color(of: sign)))")
            words = AttributedString()
        }
        return Text("\(whole)\(Text(words))")
    }

    private func styled(_ run: WatchReplyRun) -> AttributedString {
        var words = AttributedString(run.text)
        words.font = font.font(for: run)
        words.foregroundColor = run.isSoft ? WatchTheme.soft : WatchTheme.ink
        if run.isStruck { words.strikethroughStyle = .single }
        return words
    }

    private func color(of sign: WatchReplyRun.Sign) -> Color {
        switch sign {
        case .done, .inProgress, .open: return WatchTheme.ink
        case .note, .tip, .important, .warning, .caution: return WatchTheme.soft
        }
    }

    private static func systemName(of sign: WatchReplyRun.Sign) -> String {
        switch sign {
        case .done: return "checkmark"
        case .inProgress: return "circle.righthalf.filled"
        case .open: return "circle"
        case .note: return "info.circle"
        case .tip: return "lightbulb"
        case .important: return "exclamationmark.bubble"
        case .warning: return "exclamationmark.triangle"
        case .caution: return "exclamationmark.circle"
        }
    }

    /// The names of the system's signs say nothing about the list.
    private var spoken: String {
        runs.map { run in
            switch run.sign {
            case .done?: return run.text + PocketIonWords.done(language) + ","
            case .inProgress?: return run.text + PocketIonWords.agentWorking(language)
            default: return run.text
            }
        }
        .joined()
    }
}

/// A reply, whole up to ten lines. Then the first ten, and a card that says how much more there is.
struct WatchReplyText: View {
    let message: WatchChatBubbleItem
    let told: WatchToldCard?
    /// Called with the card and what the iPhone should open for it.
    let onTap: (_ id: String, _ file: WatchFileCard?) -> Void

    @Environment(\.watchLanguage) private var language
    @ScaledMetric private var size: CGFloat

    init(
        message: WatchChatBubbleItem,
        told: WatchToldCard?,
        onTap: @escaping (_ id: String, _ file: WatchFileCard?) -> Void
    ) {
        self.message = message
        self.told = told
        self.onTap = onTap
        let style = WatchTypeStyle.read
        _size = ScaledMetric(
            wrappedValue: style.baseSize(compact: WatchTypography.isCompactWatch), relativeTo: style.relativeTextStyle
        )
    }

    var body: some View {
        let font = WatchReplyFont(size: size)
        let width = WatchTypography.screenWidth - 2 * WatchMetrics.wordEdge
        let cut = WatchReplyCut(message.replyParts) { WatchLineCount.lines(of: $0, width: width, font: font) }
        VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
            ForEach(Array(cut.pieces.enumerated()), id: \.offset) { index, piece in
                switch piece.part {
                case .words(let runs):
                    WatchRunsText(runs: runs, style: .read, font: font)
                        .lineLimit(piece.lineLimit)
                        .fixedSize(horizontal: false, vertical: true)
                case .row(let row):
                    card(id: "\(message.id)-\(index)", row.systemName, row.text(language), "watch.chat.replyRow", row.file)
                }
            }
            if cut.isCut || message.isTruncated {
                card(
                    id: "\(message.id)-full", "doc.text",
                    .fullReply(words: message.wordCount, language), "watch.chat.fullReply", nil
                )
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func card(
        id: String, _ systemName: String, _ text: WatchCardText, _ accessibilityId: String, _ file: WatchFileCard?
    ) -> some View {
        WatchThingCard(
            systemName: systemName, text: text, told: told?.id == id ? told?.words : nil, accessibilityId: accessibilityId
        ) {
            onTap(id, file)
        }
        .padding(.horizontal, WatchChatMetrics.cardOutset)
    }
}
