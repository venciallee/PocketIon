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
    let metadataLine: String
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

            if !metadataLine.isEmpty {
                Text(metadataLine)
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
            }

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
    }

    @ViewBuilder
    private var markerView: some View {
        switch marker {
        case .running(let isAnimated):
            AntigravityRunningArcIndicatorView(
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
    init(summary: CascadeSummary, title: String, placeLabel: String?, isAnimated: Bool, lang: AppLanguage) {
        self.init(
            title: title,
            metadataLine: Self.metadataLine(for: summary, placeLabel: placeLabel, lang: lang),
            excerpt: Self.excerpt(for: summary),
            marker: Self.marker(for: summary, isAnimated: isAnimated)
        )
    }

    private static func needsYou(_ summary: CascadeSummary) -> Bool {
        summary.status == .waiting || summary.status == .blocked
    }

    private static func marker(for summary: CascadeSummary, isAnimated: Bool) -> Marker? {
        if needsYou(summary) { return .dot(.amber) }
        if summary.isEffectivelyRunning { return .running(isAnimated: isAnimated) }
        if summary.status == .error { return .dot(.coral) }
        return summary.isUnread ? .dot(.emerald) : nil
    }

    private static func metadataLine(for summary: CascadeSummary, placeLabel: String?, lang: AppLanguage) -> String {
        let relativeTime = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, language: lang)
        return [placeLabel ?? "", statusLabel(for: summary, lang: lang), relativeTime]
            .filter { !$0.isEmpty }
            .joined(separator: " · ")
    }

    private static func statusLabel(for summary: CascadeSummary, lang: AppLanguage) -> String {
        if needsYou(summary) { return lang.t("Needs you", "待你处理") }
        if summary.isBackgroundWorking {
            let count = summary.effectiveRunningBackgroundTaskCount
            return count == 1
                ? lang.t("1 task running", "1 个后台任务运行中")
                : lang.t("\(count) tasks running", "\(count) 个后台任务运行中")
        }
        if summary.isEffectivelyRunning { return lang.t("Running", "运行中") }
        if summary.status == .error { return lang.t("Error", "出错") }
        return summary.modelLabel
    }

    private static func excerpt(for summary: CascadeSummary) -> String? {
        [summary.lastMessagePreview, summary.pendingInteractionTitle, summary.statusSubtitle]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !$0.isEmpty }
    }
}
