import AntigravityData
import SwiftUI

/// Grey bars where the messages of a conversation will be: a question at the right, the lines of its answer under it.
struct MessagesLoadingBars: View {
    private static let turns = 2
    private static let answerLines = 3

    @Environment(\.appLanguage) private var lang
    @ScaledMetric(relativeTo: .callout) private var textScale: CGFloat = 1

    var body: some View {
        let scale = max(1, textScale)
        VStack(alignment: .leading, spacing: PocketIonSpacing.s28) {
            ForEach(0..<Self.turns, id: \.self) { turn in
                VStack(alignment: .leading, spacing: PocketIonSpacing.s20) {
                    WidthShareLayout(share: PocketIonSpec.Bars.titleWidths[turn], isTrailing: true) {
                        PocketIonSkeletonBar(height: PocketIonMetrics.minTouchTargetPt * scale)
                    }
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                        ForEach(0..<Self.answerLines, id: \.self) { line in
                            WidthShareLayout(share: PocketIonSpec.Bars.lineWidths[line]) {
                                PocketIonSkeletonBar(height: PocketIonSpec.Bars.title * scale)
                            }
                        }
                    }
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(PocketIonWords.loading(lang.t("messages", "消息"), lang))
        .accessibilityAddTraits(.updatesFrequently)
        .accessibilityIdentifier("chat-loading-messages")
    }
}
