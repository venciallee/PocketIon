import AntigravityData
import SwiftUI

/// What is on the page stays, and one line says that it could not be brought up to date.
/// Where nothing is on the page `LoadFailedCard` says it.
struct LoadFailedLine: View {
    let text: String
    /// It is tried again: a ring takes the place of the button's word.
    var isWorking = false
    let retryIdentifier: String
    let onRetry: () -> Void

    @Environment(\.appLanguage) private var lang

    var body: some View {
        PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
            HStack(spacing: PocketIonSpacing.s10) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                    .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                    .accessibilityHidden(true)

                Text(text)
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                    .lineLimit(3)
                    .frame(maxWidth: .infinity, alignment: .leading)

                PocketIonCapsuleButton(
                    PocketIonWords.retry(lang),
                    role: .secondary,
                    size: .compact,
                    isLoading: isWorking,
                    accessibilityIdentifier: retryIdentifier,
                    action: onRetry
                )
            }
            .padding(.leading, PocketIonSpacing.s14)
            .padding(.trailing, PocketIonSpacing.s10)
            .padding(.vertical, PocketIonSpacing.s10)
            .background(PocketIonAccentSlot.amber.swatchColor.opacity(0.10))
        }
    }
}
