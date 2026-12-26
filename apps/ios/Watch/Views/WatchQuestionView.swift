import AntigravityData
import SwiftUI

/// The agent asks something. Up to four choices are here, and a tap sends one.
struct WatchQuestionView: View {
    /// A tap meant for the page before must not answer.
    private static let quietTime: Duration = .milliseconds(300)
    private static let lockedOpacity: Double = 0.4

    let question: WatchQuestion
    let sending: WatchQuestionOption?
    let link: WatchLinkState
    let onAnswer: (WatchQuestionOption) -> Void

    @Environment(\.watchLanguage) private var language
    @State private var shownAt = ContinuousClock.now

    private var limit: String? { question.limit(language) }

    var body: some View {
        VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
            head
            WatchQuestionWords(words: question.text)
            if let limit {
                Text(limit)
                    .watchFont(.act)
                    .foregroundStyle(WatchTheme.soft)
                    .accessibilityIdentifier("watch.question.limit")
            }
            ForEach(question.options) { option in
                Button {
                    guard ContinuousClock.now - shownAt >= Self.quietTime else { return }
                    onAnswer(option)
                } label: {
                    WatchOptionRow(option: option, mark: option == sending ? .sending : nil)
                }
                .buttonStyle(WatchTactileButtonStyle())
                .disabled(!link.isOk || sending != nil)
                .opacity(link.isOk ? 1 : Self.lockedOpacity)
                .accessibilityIdentifier("watch.question.option")
            }
            .padding(.horizontal, WatchChatMetrics.cardOutset)
        }
        .onAppear { shownAt = .now }
    }

    @ViewBuilder private var head: some View {
        if let blocked = link.blockedAnswerWords(language) {
            WatchSignLine(words: blocked, weight: .semibold, isWhole: true) { WatchCutSign(link: link) }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("watch.question.blocked")
        } else {
            WatchNeedLine(need: WatchNeed(kind: .question, count: question.questionCount, since: question.askedAt))
        }
    }
}

/// After the tap: a check, the choice, and the work goes on.
struct WatchAnsweredView: View {
    let answer: WatchQuestionAnswer

    @Environment(\.watchLanguage) private var language

    var body: some View {
        VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
            WatchSignLine(words: PocketIonWords.answered(language), weight: .semibold, tint: WatchTheme.emerald) {
                WatchCheck(size: WatchChatMetrics.sign)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("watch.question.answered")
            WatchQuestionWords(words: answer.question.text)
            WatchOptionRow(option: answer.option, mark: .chosen)
                .padding(.horizontal, WatchChatMetrics.cardOutset)
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isSelected)
                .accessibilityIdentifier("watch.question.chosen")
        }
    }
}

private struct WatchQuestionWords: View {
    private static let tracking: CGFloat = -0.4

    let words: String

    var body: some View {
        Text(words)
            .watchFont(.read, weight: .semibold)
            .watchBoardLines(.read)
            .tracking(Self.tracking)
            .foregroundStyle(WatchTheme.ink)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityAddTraits(.isHeader)
            .accessibilityIdentifier("watch.question.text")
    }
}

private struct WatchCheck: View {
    private static let glyphShare: CGFloat = 0.85

    let size: CGFloat

    var body: some View {
        Image(systemName: "checkmark")
            .font(.system(size: size * Self.glyphShare, weight: .bold))
            .foregroundStyle(WatchTheme.emerald)
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
}

private struct WatchOptionRow: View {
    enum Mark { case sending, chosen }

    private static let edge: CGFloat = 14
    private static let lineEdge: CGFloat = 6
    private static let check: CGFloat = 15

    let option: WatchQuestionOption
    let mark: Mark?

    @Environment(\.watchLanguage) private var language

    /// What the agent says about it. Once chosen, only the choice counts.
    private var remark: String? {
        guard mark != .chosen else { return nil }
        return option.isRecommended ? PocketIonWords.recommended(language) : option.subtitle
    }

    var body: some View {
        HStack(spacing: WatchMetrics.sibling) {
            VStack(alignment: .leading, spacing: 0) {
                Text(option.title)
                    .watchFont(.act, weight: .semibold)
                    .watchBoardLines(.act)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(2)
                if let remark, !remark.isEmpty {
                    Text(remark)
                        .watchFont(.glance)
                        .watchBoardLines(.glance)
                        .foregroundStyle(WatchTheme.soft)
                        .lineLimit(1)
                }
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            switch mark {
            case .sending: WatchTurningRing()
            case .chosen: WatchCheck(size: Self.check)
            case nil: EmptyView()
            }
        }
        .padding(.horizontal, Self.edge)
        .padding(.vertical, Self.lineEdge)
        .frame(minHeight: WatchChatMetrics.touch)
        .background(
            RoundedRectangle(cornerRadius: WatchMetrics.platterCorner, style: .continuous)
                .fill(mark == nil ? WatchTheme.platter : WatchTheme.platterPressed)
        )
    }
}
