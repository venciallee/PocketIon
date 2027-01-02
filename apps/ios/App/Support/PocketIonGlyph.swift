import SwiftUI

/// The design's own icons, for the places where SF Symbols has none of that shape. `Assets.xcassets/Glyphs` holds them.
enum PocketIonGlyph: String {
    case branch
    /// The same branch with a heavier line, for captions.
    case branchSmall = "branch-small"
    case chat
    /// Compact downward chevron for caption-sized sheet triggers (matches the 11pt design glyph).
    case chevronDownSmall = "chevron-down-small"
    /// The system's half-filled circle swaps its sides in dark mode; this one does not.
    case contrast
    case folder
    case folderOpen = "folder-open"
    case folderPlus = "folder-plus"
    case globe
    case laptop
    case prClosed = "pr-closed"
    case prDraft = "pr-draft"
    case prMerged = "pr-merged"
    case prOpen = "pr-open"
    case puzzle
    case queue
}

/// Draws a `PocketIonGlyph` in the current foreground style. `side` is the box that the design gives the icon.
struct PocketIonGlyphView: View {
    let glyph: PocketIonGlyph
    let side: CGFloat

    init(_ glyph: PocketIonGlyph, side: CGFloat) {
        self.glyph = glyph
        self.side = side
    }

    var body: some View {
        Image("Glyphs/\(glyph.rawValue)")
            .resizable()
            .frame(width: side, height: side)
            .accessibilityHidden(true)
    }
}

extension AntigravityIconBadge where Content == AnyView {
    init(glyph: PocketIonGlyph, slot: PocketIonAccentSlot) {
        self.init(slot: slot) {
            AnyView(PocketIonGlyphView(glyph, side: 15).foregroundStyle(slot.glyphColor))
        }
    }
}

extension PocketIonRowLeading {
    static func badge(glyph: PocketIonGlyph, slot: PocketIonAccentSlot) -> PocketIonRowLeading {
        .custom(AnyView(AntigravityIconBadge(glyph: glyph, slot: slot)))
    }
}
