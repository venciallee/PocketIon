import SwiftUI
import AntigravityData

/// What a long-press lifts off a row (UE `v2-ios-menu-home`): the row's own mark and title, one line of where and
/// how it stands, then what was last said.
struct ConversationContextPreviewCardView: View {
    /// The mark the row itself carries: an arc while it runs, a dot for anything that wants a look.
    enum Marker: Equatable {
        case running(isAnimated: Bool)
        case dot(PocketIonAccentSlot)
    }

    let title: String
    let metadataLine: TimedText
    let excerpt: String?
    let marker: Marker?

    private static let markSize: CGFloat = 13
    private static let dotSize: CGFloat = 8

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            HStack(spacing: PocketIonSpacing.s8) {
                markerView
                Text(title)
                    .pocketIonFont(.calloutSemibold, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
            }

            metadataLine
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)

            if let excerpt, !excerpt.isEmpty {
                Text(excerpt)
                    .pocketIonFont(.subhead, maxPointSize: 18)
                    .lineSpacing(PocketIonSpacing.s2)
                    .foregroundStyle(AntigravityTheme.inkLabel)
                    .lineLimit(4)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.menu, style: .continuous))
        .accessibilityIdentifier("context-preview-card")
        // It is lifted out of the page, and its sheet has no clock.
        .pageNow()
    }

    @ViewBuilder
    private var markerView: some View {
        switch marker {
        case .running(let isAnimated):
            PocketIonRingSpinner(
                isAnimated: isAnimated,
                size: Self.markSize,
                tint: AntigravityTheme.inkSecondary
            )
        case .dot(let slot):
            PocketIonStatusDot(slot: slot, diameter: Self.dotSize)
        case nil:
            EmptyView()
        }
    }
}

extension ConversationContextPreviewCardView {
    /// `placeLabel` says where it runs: the project, the computer or the cloud.
    /// `needsYou` comes from the list the row stands in: a conversation that runs can wait for you as well.
    init(
        summary: CascadeSummary,
        needsYou: Bool,
        title: String,
        placeLabel: String?,
        isAnimated: Bool,
        lang: AppLanguage
    ) {
        self.init(
            title: title,
            metadataLine: TimedText(
                [placeLabel ?? "", Self.statusLabel(for: summary, needsYou: needsYou, lang: lang)],
                summary.updatedAt,
                lang
            ),
            excerpt: Self.excerpt(for: summary, lang),
            marker: Self.marker(for: summary, needsYou: needsYou, isAnimated: isAnimated)
        )
    }

    private static func marker(for summary: CascadeSummary, needsYou: Bool, isAnimated: Bool) -> Marker? {
        if needsYou { return .dot(.amber) }
        if summary.isEffectivelyRunning { return .running(isAnimated: isAnimated) }
        if summary.status == .error { return .dot(.coral) }
        return summary.isUnread ? .dot(.emerald) : nil
    }

    private static func statusLabel(for summary: CascadeSummary, needsYou: Bool, lang: AppLanguage) -> String {
        if needsYou { return PocketIonConversationState.needsYou.word(lang) ?? "" }
        if summary.isBackgroundWorking {
            let count = summary.effectiveRunningBackgroundTaskCount
            return count == 1
                ? lang.t("1 task running", "1 个后台任务运行中")
                : lang.t("\(count) tasks running", "\(count) 个后台任务运行中")
        }
        if summary.isEffectivelyRunning { return PocketIonConversationState.running.voice(lang) ?? "" }
        if summary.status == .error { return PocketIonConversationState.failed.word(lang) ?? "" }
        return summary.modelLabel
    }

    static func excerpt(for summary: CascadeSummary, _ lang: AppLanguage) -> String? {
        [summary.lastMessagePreview, summary.pendingInteractionTitle, HomeRowLine.detail(of: summary, lang)]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !$0.isEmpty }
    }
}
