import SwiftUI
import AntigravityData

/// A title and what is folded into it. With large text the signals have a line of their own, so that the title keeps its words.
struct SidebarTitleLine<Title: View>: View {
    let isLargeText: Bool
    let signals: SidebarSignalsView?
    @ViewBuilder let title: Title

    var body: some View {
        if isLargeText {
            VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
                title
                if let signals {
                    signals.frame(maxWidth: .infinity, alignment: .trailing)
                }
            }
        } else {
            HStack(spacing: PocketIonSpacing.s4) {
                title
                Spacer(minLength: PocketIonSpacing.s6)
                signals
            }
        }
    }
}

/// What a line hides: amber needs you, coral failed, a still ring for running, green unread.
struct SidebarSignalsView: View {
    let counts: SidebarTaskStatusCounts
    let language: AppLanguage
    let idPrefix: String
    var idSuffix: String = ""

    var body: some View {
        let signals = SidebarSignal.of(counts)
        if !signals.isEmpty {
            HStack(spacing: PocketIonSpec.Distance.inline) {
                ForEach(signals) { signal in
                    HStack(spacing: PocketIonSpacing.s4) {
                        mark(signal.filter)
                        Text("\(signal.count)")
                            .pocketIonFont(.footnote)
                            .fontWeight(.medium)
                            .monospacedDigit()
                            .foregroundStyle(numberColor(signal.filter))
                    }
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(signal.voice(language))
                    .accessibilityIdentifier(identifier(signal.filter))
                }
            }
            .fixedSize()
        }
    }

    @ViewBuilder
    private func mark(_ filter: SidebarQuickStatusFilter) -> some View {
        if let accent = accent(filter) {
            Circle()
                .fill(accent.swatchColor)
                .frame(width: PocketIonMetrics.GlassControl.statusDotDiameter, height: PocketIonMetrics.GlassControl.statusDotDiameter)
        } else {
            // Blue is for what opens something.
            // ui-standard-allow: ios-part PocketIonRingSpinner always turns, a count stands still
            AntigravityRunningArcIndicatorView(isAnimated: false, size: PocketIonSpec.Icon.inline)
        }
    }

    private func numberColor(_ filter: SidebarQuickStatusFilter) -> Color {
        accent(filter)?.textColor ?? AntigravityTheme.inkSecondary
    }

    private func accent(_ filter: SidebarQuickStatusFilter) -> PocketIonAccentSlot? {
        switch filter {
        case .waiting: .amber
        case .failed: .coral
        case .running: nil
        case .unreadDone: .emerald
        }
    }

    private func identifier(_ filter: SidebarQuickStatusFilter) -> String {
        let suffix = idSuffix.isEmpty ? "" : "-\(idSuffix)"
        return switch filter {
        case .waiting: "\(idPrefix)-waiting\(suffix)"
        case .failed: "\(idPrefix)-failed\(suffix)"
        case .running: "\(idPrefix)-running\(suffix)"
        case .unreadDone: "\(idPrefix)-done\(suffix)"
        }
    }
}

/// "9 more ⌄": the pinned conversations after the first five.
struct SidebarPinnedMoreRow: View {
    let hiddenCount: Int
    let counts: SidebarTaskStatusCounts
    let language: AppLanguage
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: PocketIonSpec.Distance.inline) {
                Text(PocketIonWords.more(hiddenCount, language))
                    .pocketIonFont(.callout)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Spacer(minLength: 0)
                SidebarSignalsView(counts: counts, language: language, idPrefix: "sidebar-pinned-more")
                SidebarDisclosureChevron(isCollapsed: false)
            }
            .padding(.horizontal, PocketIonSpec.Distance.edge)
            .frame(maxWidth: .infinity, minHeight: PocketIonSpec.Row.conversation)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(SidebarPinnedRows.moreVoice(hiddenCount: hiddenCount, counts: counts, language))
        .accessibilityHint(PocketIonWords.showAll(language))
        .accessibilityIdentifier("sidebar-pinned-more")
    }
}

extension View {
    /// The ring is drawn on the line of its box, half of the stroke outside. In the sidebar it ends where the rest does.
    func sidebarRingEndsOnTheEdge(size: CGFloat) -> some View {
        padding(.trailing, AntigravityRunningArcIndicatorView.lineWidth(size: size) / 2)
    }
}

/// `+` of a project and of Recents.
struct SidebarAddGlyph: View {
    /// The symbol is narrower than its box.
    private static let sideBearing: CGFloat = 2

    var body: some View {
        Image(systemName: "plus")
            .font(.system(size: 15, weight: .medium))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.trailing, -Self.sideBearing)
    }
}

/// Points right when closed and down when open, everywhere in the drawer. It turns with the list, see `disclose`.
struct SidebarDisclosureChevron: View {
    let isCollapsed: Bool
    /// Pointing right it is narrower than its box, pointing down it fills it.
    private static let sideBearing: CGFloat = 1.5

    var body: some View {
        Image(systemName: "chevron.right")
            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .rotationEffect(.degrees(isCollapsed ? 0 : 90))
            .frame(width: PocketIonSpacing.s12, height: PocketIonSpacing.s12)
            .offset(x: isCollapsed ? Self.sideBearing : 0)
    }
}

/// Watches the computers for the list, so that their heartbeats don't build the list again.
struct SidebarNotLiveObserver: View {
    let store: AntigravitySessionStore
    @Binding var ids: Set<String>

    var body: some View {
        Color.clear
            .accessibilityHidden(true)
            .onChange(of: store.notLiveConversationIds, initial: true) { _, current in
                if ids != current { ids = current }
            }
    }
}
