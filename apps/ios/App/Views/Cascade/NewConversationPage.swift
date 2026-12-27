import SwiftUI
import AntigravityData

/// The middle of a page nobody has written in yet: a tile, what to do, one line. It has no box and no button, except
/// Retry while nothing can be sent.
struct NewConversationPage: View {
    let middle: NewPageMiddle
    let lang: AppLanguage
    /// The computer is being looked for.
    var isChecking = false
    var onRetry: () -> Void = {}

    var body: some View {
        VStack(spacing: 0) {
            tile
                .accessibilityHidden(true)
            Text(middle.title(lang))
                .pocketIonFont(.title2)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("new-page-title")
                .padding(.top, PocketIonSpec.NewPage.underTile)
            if let line = middle.line(lang) {
                Text(line)
                    .pocketIonFont(.subhead)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: PocketIonSpec.NewPage.text)
                    .accessibilityIdentifier("new-page-line")
                    .padding(.top, PocketIonSpec.NewPage.underTitle)
            }
            if middle.canRetry {
                PocketIonSheetInkButton(
                    title: PocketIonWords.retry(lang),
                    size: .bar,
                    isLoading: isChecking,
                    identifier: "btn-draft-recheck-host",
                    action: onRetry
                )
                .padding(.top, PocketIonSpec.NewPage.aboveButton)
            }
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .contain)
    }

    @ViewBuilder
    private var tile: some View {
        switch middle {
        case .conversation:
            AntigravityBrandVectorBadge(size: PocketIonSpec.NewPage.tile, cornerRadius: PocketIonSpec.NewPage.corner)
        case .automation:
            glyph("clock.fill", color: PocketIonAccentSlot.violet.swatchColor)
        case .computerOffline:
            glyph("laptopcomputer", color: AntigravityTheme.inkSecondary)
        case .noInternet:
            glyph("wifi.slash", color: AntigravityTheme.inkSecondary)
        }
    }

    private func glyph(_ name: String, color: Color) -> some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonSpec.NewPage.corner, style: .continuous)
        return Image(systemName: name)
            .resizable()
            .scaledToFit()
            .fontWeight(.medium)
            .foregroundStyle(color)
            .frame(width: PocketIonSpec.NewPage.glyph, height: PocketIonSpec.NewPage.glyph)
            .frame(width: PocketIonSpec.NewPage.tile, height: PocketIonSpec.NewPage.tile)
            .background(AntigravityTheme.surfaceCard, in: shape)
            .overlay(shape.strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
    }
}
