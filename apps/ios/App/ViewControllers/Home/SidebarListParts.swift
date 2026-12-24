import SwiftUI
import AntigravityData

/// Where a name starts: where the words it belongs to start.
enum SidebarNameStart {
    static let section: CGFloat = PocketIonSpec.Distance.edge
    /// `16 + 34 + 12`: badges and icons start at 16, the names of pages and projects here.
    static let project: CGFloat = PocketIonSpec.Distance.edge + PocketIonSpec.Row.slot + PocketIonSpec.Distance.iconGap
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
        .accessibilityHint(language.t("Shows them all", "全部显示"))
        .accessibilityIdentifier("sidebar-pinned-more")
    }
}

/// Points right when closed and down when open, everywhere in the drawer.
struct SidebarDisclosureChevron: View {
    let isCollapsed: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Image(systemName: "chevron.right")
            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .rotationEffect(.degrees(isCollapsed ? 0 : 90))
            .animation(reduceMotion ? nil : .easeOut(duration: 0.16), value: isCollapsed)
            // As wide as it is when it points down, so that it ends on the edge then too.
            .frame(width: PocketIonSpacing.s12, height: PocketIonSpacing.s12)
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
