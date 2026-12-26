import AntigravityData
import SwiftUI

/// The tabs over the list of a sheet: one round track, a name and a number in each.
///
///     PocketIonSheetTabs(tabs, selection: $tab, identifier: "artifacts-filter-strip")
///
/// With large text the numbers go first. If the names still don't fit, the track scrolls sideways: no word is cut.
public struct PocketIonSheetTabs<ID: Hashable>: View {
    public struct Tab {
        let id: ID
        let identifier: String
        /// "Docs 3", or "Docs" without the number.
        let label: (_ showsCount: Bool) -> String

        public init(_ id: ID, identifier: String, label: @escaping (_ showsCount: Bool) -> String) {
            self.id = id
            self.identifier = identifier
            self.label = label
        }
    }

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private let tabs: [Tab]
    @Binding private var selection: ID
    private let identifier: String

    /// Between the track and the picked tab.
    private static var trackInset: CGFloat { PocketIonSpacing.s2 }
    private static var tabHeight: CGFloat { PocketIonSpec.Sheet.tabs - 2 * trackInset }
    /// The track is lower than a finger needs. This much more above and below takes the tap, and nothing moves for it.
    private static var touchMargin: CGFloat { max(0, (PocketIonMetrics.minTouchTargetPt - tabHeight) / 2) }

    public init(_ tabs: [Tab], selection: Binding<ID>, identifier: String) {
        self.tabs = tabs
        self._selection = selection
        self.identifier = identifier
    }

    public var body: some View {
        ViewThatFits(in: .horizontal) {
            track
            ScrollView(.horizontal) { track }
                .scrollIndicators(.hidden)
                .clipShape(Capsule())
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(identifier)
    }

    private var track: some View {
        HStack(spacing: PocketIonSpacing.s2) {
            ForEach(tabs, id: \.id) { tab(for: $0) }
        }
        .padding(Self.trackInset)
        .background(AntigravityTheme.surfaceSegmentedTrack, in: Capsule())
    }

    private func tab(for tab: Tab) -> some View {
        let isSelected = tab.id == selection
        return Button {
            guard !isSelected else { return }
            AntigravityHaptics.selection()
            withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) { selection = tab.id }
        } label: {
            Text(tab.label(!dynamicTypeSize.isAccessibilitySize))
                .pocketIonFont(.footnoteSemibold)
                .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, PocketIonSpec.Distance.inline)
                .padding(.vertical, PocketIonSpacing.s6)
                .frame(maxWidth: .infinity, minHeight: Self.tabHeight)
                .background { if isSelected { picked } }
                .padding(.vertical, Self.touchMargin)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.vertical, -Self.touchMargin)
        .accessibilityLabel(tab.label(true))
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityIdentifier(tab.identifier)
    }

    private var picked: some View {
        Capsule()
            .fill(colorScheme == .dark ? AntigravityTheme.glassButtonFill : AntigravityTheme.surfaceCard)
            .overlay { Capsule().strokeBorder(AntigravityTheme.glassControlBorder, lineWidth: 1) }
    }
}
