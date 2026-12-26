import AntigravityData
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// Where this conversation runs (`v2-ios-chat-location`): the computer, the project's folder and the branch. The folder
/// and the branch show in full; a tap copies them, and the row says so.
struct ChatLocationSheet: View {
    private enum Copied: Hashable {
        case path
        case branch
    }

    @Environment(\.appLanguage) private var lang

    let computer: String
    let place: ConversationPlace
    let project: String
    /// What a tap copies. The row shows it with the home folder shortened to `~`.
    let path: String
    let branch: String
    let onReconnect: () -> Void
    let onClose: () -> Void

    @State private var copied: Copied?
    @State private var copies = 0

    private static let glyphSlot: CGFloat = 20

    var body: some View {
        PocketIonModalSheet(
            .short,
            header: .title(lang.t("Where it runs", "运行位置")),
            onClose: onClose
        ) {
            PocketIonSheetSection {
                computerRow
                if place.showsReconnect { reconnectRow }
                if path.isEmpty {
                    if !project.isEmpty { row(.symbol("folder")) { title(project) } }
                } else {
                    copyRow(
                        .path,
                        icon: .symbol("folder"),
                        name: project,
                        shown: ApprovalDisplayFormatter.abbreviateHomePath(path),
                        copiedTitle: PocketIonWords.copied(lang.t("Path", "路径"), lang),
                        hint: lang.t("Copy path", "复制路径"),
                        identifier: "btn-host-popover-copy-path"
                    )
                }
                if !branch.isEmpty {
                    copyRow(
                        .branch,
                        icon: .glyph(.branch),
                        name: lang.t("Branch", "分支"),
                        shown: branch,
                        copiedTitle: PocketIonWords.copied(lang.t("Branch", "分支"), lang),
                        hint: lang.t("Copy branch", "复制分支"),
                        identifier: "btn-host-popover-copy-branch"
                    )
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("chat-host-info-popover")
        .pageNow()
        .task(id: copies) {
            guard copies > 0 else { return }
            do {
                try await Task.sleep(for: .milliseconds(PocketIonSpec.Toast.plain))
                copied = nil
            } catch {
                return // Copied again: the next run takes the check away.
            }
        }
    }

    // MARK: - Computer

    private var computerRow: some View {
        // Each minute, so that "Last seen" never gets old.
        AtPageNow { page in
            row(.symbol(place.isCloud ? "cloud" : "laptopcomputer")) {
                title(computer)
                HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s6) {
                    PocketIonStatusDot(slot: dotSlot, diameter: PocketIonSpec.Row.dot)
                        .alignmentGuide(.firstTextBaseline) { $0[.bottom] + 1 }
                    Text(place.statusText(now: page.now, timeZone: page.timeZone, lang))
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(computer)
            .accessibilityValue(place.statusText(now: page.now, timeZone: page.timeZone, lang, style: .voice))
            .accessibilityIdentifier("chat-host-popover-hostname")
        }
    }

    private var dotSlot: PocketIonAccentSlot {
        switch place.state {
        case .online: place.isCloud ? .ionBlue : .emerald
        case .reconnecting: .amber
        case .offline: .coral
        }
    }

    private var reconnectRow: some View {
        Button {
            AntigravityHaptics.selection()
            onReconnect()
        } label: {
            row(.symbol("arrow.clockwise"), lines: 1) { title(PocketIonWords.reconnect(lang)) }
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier("btn-host-popover-reconnect")
    }

    // MARK: - Folder and branch

    private func copyRow(
        _ what: Copied,
        icon: Icon,
        name: String,
        shown: String,
        copiedTitle: String,
        hint: String,
        identifier: String
    ) -> some View {
        let isCopied = copied == what
        return Button {
            copy(what, says: copiedTitle)
        } label: {
            row(icon) {
                // On top of the name and on one line, so that nothing moves when the words change.
                title(name)
                    .opacity(isCopied ? 0 : 1)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .overlay(alignment: .topLeading) {
                        title(copiedTitle)
                            .lineLimit(1)
                            .minimumScaleFactor(0.5)
                            .opacity(isCopied ? 1 : 0)
                    }
                Text(ConversationPlace.breakable(shown))
                    .pocketIonFont(.monoRegular)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
            } trailing: {
                // At 15 the symbol is drawn 18 wide, as on the board.
                Image(systemName: isCopied ? "checkmark" : "square.on.square")
                    .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(width: Self.glyphSlot, height: Self.glyphSlot)
            }
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityElement(children: .ignore)
        .accessibilityAddTraits(.isButton)
        .accessibilityLabel("\(name), \(what == .path ? path : branch)")
        .accessibilityHint(hint)
        .accessibilityValue(isCopied ? copiedTitle : "")
        .accessibilityAction { copy(what, says: copiedTitle) }
        .accessibilityIdentifier(identifier)
    }

    private func copy(_ what: Copied, says words: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = what == .path ? path : branch
        #endif
        AntigravityHaptics.selection()
        AccessibilityNotification.Announcement(words).post()
        copied = what
        copies += 1
    }

    // MARK: - Parts

    private enum Icon {
        case symbol(String)
        case glyph(PocketIonGlyph)
    }

    @ViewBuilder
    private func picture(_ icon: Icon) -> some View {
        switch icon {
        case .symbol(let name):
            Image(systemName: name).font(.system(size: PocketIonMetrics.BareLeadGlyph.size, weight: .medium))
        case .glyph(let glyph):
            PocketIonGlyphView(glyph, side: PocketIonMetrics.IconSize.row)
        }
    }

    private func title(_ text: String) -> some View {
        Text(text)
            .pocketIonFont(.calloutSemibold)
            .foregroundStyle(AntigravityTheme.inkReading)
            .multilineTextAlignment(.leading)
            .fixedSize(horizontal: false, vertical: true)
    }

    private func row<Lines: View, Trailing: View>(
        _ icon: Icon,
        lines count: Int = 2,
        @ViewBuilder lines: () -> Lines,
        @ViewBuilder trailing: () -> Trailing = { EmptyView() }
    ) -> some View {
        HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
            picture(icon)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(width: PocketIonSpec.Row.slot)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) { lines() }
                .frame(maxWidth: .infinity, alignment: .leading)
            trailing()
        }
        .pocketIonSheetRow(lines: count)
    }
}
