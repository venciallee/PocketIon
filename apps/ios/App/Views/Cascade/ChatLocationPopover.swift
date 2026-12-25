import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Where this conversation runs (UE `v2-ios-chat-location`): the computer, the project's folder and the branch as
/// three even rows. The folder and the branch show in full; a tap copies them and the copy mark becomes a check.
struct ChatLocationPopover: View {
    struct Host: Equatable {
        let name: String
        let status: String
        let slot: PocketIonAccentSlot
        let isCloud: Bool
    }

    private enum CopiedRow: Equatable {
        case path
        case branch
    }

    let lang: AppLanguage
    let host: Host
    let projectLabel: String
    /// What a tap copies. The row shows it with the home folder shortened to `~`.
    let workspacePath: String
    let branchLabel: String
    /// `nil` while the computer can be reached.
    let onReconnect: (() -> Void)?
    let onCopied: (ActionFeedback) -> Void

    @State private var copiedRow: CopiedRow?

    private static let width: CGFloat = 304
    private static let iconSlot: CGFloat = 20
    private static let rowMinHeight: CGFloat = 60

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            hostRow
            divider
            projectRow
            if !branchLabel.isEmpty {
                divider
                branchRow
            }
            if let onReconnect {
                divider
                reconnectRow(onReconnect)
            }
        }
        .padding(.vertical, PocketIonSpacing.s2)
        .frame(width: Self.width, alignment: .leading)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("chat-host-info-popover")
    }

    private var divider: some View {
        PocketIonInsetDivider(leadingInset: PocketIonSpacing.s16 + Self.iconSlot + PocketIonSpacing.s12)
    }

    private var hostRow: some View {
        row(icon: .symbol(host.isCloud ? "cloud" : "laptopcomputer")) {
            title(host.name)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("chat-host-popover-hostname")
            HStack(spacing: PocketIonSpacing.s6) {
                PocketIonStatusDot(slot: host.slot, diameter: 7)
                Text(host.status)
                    .pocketIonFont(.caption1, maxPointSize: 15)
                    .foregroundStyle(host.slot.textColor)
            }
        }
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder
    private var projectRow: some View {
        if workspacePath.isEmpty {
            row(icon: .symbol("folder")) { title(projectLabel).lineLimit(1) }
        } else {
            copyRow(
                icon: .symbol("folder"),
                name: projectLabel,
                shown: Self.tildeCollapsed(workspacePath),
                copied: .path,
                accessibilityLabel: lang.t("Copy path", "复制路径"),
                accessibilityIdentifier: "btn-host-popover-copy-path"
            )
        }
    }

    private var branchRow: some View {
        copyRow(
            icon: .glyph(.branch),
            name: lang.t("Branch", "分支"),
            shown: branchLabel,
            copied: .branch,
            accessibilityLabel: lang.t("Copy branch", "复制分支名"),
            accessibilityIdentifier: "btn-host-popover-copy-branch"
        )
    }

    private func reconnectRow(_ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            row(icon: .symbol("arrow.clockwise"), iconColor: PocketIonAccentSlot.coral.glyphColor) {
                Text(lang.t("Reconnect", "重新连接"))
                    .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
            }
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.84))
        .accessibilityIdentifier("btn-host-popover-reconnect")
    }

    private func copyRow(
        icon: RowIcon,
        name: String,
        shown: String,
        copied: CopiedRow,
        accessibilityLabel: String,
        accessibilityIdentifier: String
    ) -> some View {
        let isCopied = copiedRow == copied
        return Button {
            copy(copied)
        } label: {
            row(icon: icon) {
                title(name).lineLimit(1)
                Text(shown)
                    .pocketIonFont(.monoSmall, maxPointSize: 15)
                    .lineSpacing(PocketIonSpacing.s2)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.leading)
                    .lineLimit(3)
                    .fixedSize(horizontal: false, vertical: true)
            } trailing: {
                Image(systemName: isCopied ? "checkmark" : "square.on.square")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .medium))
                    .foregroundStyle(isCopied ? PocketIonAccentSlot.emerald.glyphColor : AntigravityTheme.inkMuted)
                    .frame(width: Self.iconSlot, height: Self.iconSlot)
            }
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.84))
        .accessibilityElement(children: .ignore)
        .accessibilityAddTraits(.isButton)
        .accessibilityLabel("\(name), \(shown)")
        .accessibilityHint(accessibilityLabel)
        .accessibilityValue(isCopied ? lang.t("Copied", "已复制") : "")
        .accessibilityIdentifier(accessibilityIdentifier)
    }

    private enum RowIcon {
        case symbol(String)
        case glyph(PocketIonGlyph)
    }

    @ViewBuilder
    private func iconView(_ icon: RowIcon) -> some View {
        switch icon {
        case .symbol(let name):
            Image(systemName: name).font(.system(size: 16, weight: .medium))
        case .glyph(let glyph):
            PocketIonGlyphView(glyph, side: 18)
        }
    }

    private func title(_ text: String) -> some View {
        Text(text)
            .pocketIonFont(.subheadSemibold, maxPointSize: 18)
            .foregroundStyle(AntigravityTheme.inkReading)
            .multilineTextAlignment(.leading)
    }

    private func row<Lines: View, Trailing: View>(
        icon: RowIcon,
        iconColor: Color = AntigravityTheme.inkSecondary,
        @ViewBuilder lines: () -> Lines,
        @ViewBuilder trailing: () -> Trailing = { EmptyView() }
    ) -> some View {
        HStack(spacing: PocketIonSpacing.s12) {
            iconView(icon)
                .foregroundStyle(iconColor)
                .frame(width: Self.iconSlot, height: Self.iconSlot)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) { lines() }
                .frame(maxWidth: .infinity, alignment: .leading)
            trailing()
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s10)
        .frame(maxWidth: .infinity, minHeight: Self.rowMinHeight)
        .contentShape(Rectangle())
    }

    private func copy(_ row: CopiedRow) {
        #if canImport(UIKit)
        UIPasteboard.general.string = row == .path ? workspacePath : branchLabel
        #endif
        AntigravityHaptics.selection()
        copiedRow = row
        onCopied(
            ActionFeedback(
                kind: .general,
                textEn: row == .path ? "Path copied" : "Branch copied",
                textZh: row == .path ? "已复制路径" : "已复制分支名",
                tone: .success
            )
        )
    }

    /// `/Users/<name>/code` reads as `~/code`.
    private static func tildeCollapsed(_ rawPath: String) -> String {
        let components = rawPath.split(separator: "/", omittingEmptySubsequences: true)
        guard components.count >= 2, components[0] == "Users" || components[0] == "home" else { return rawPath }
        let tail = components.dropFirst(2).joined(separator: "/")
        return tail.isEmpty ? "~" : "~/\(tail)"
    }
}
