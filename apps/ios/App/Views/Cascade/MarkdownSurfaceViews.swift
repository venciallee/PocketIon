import SwiftUI
import UIKit
import AntigravityData

// MARK: - The one surface in a reply

internal extension View {
    /// Card fill, reply corner (`16pt`), no border and nothing framed inside: code, a diff, files, a plugin, a sound, a diagram, changed files.
    func markdownSurface() -> some View {
        frame(maxWidth: .infinity, alignment: .leading)
            .background(AntigravityTheme.surfaceCard)
            .clipShape(RoundedRectangle(cornerRadius: PocketIonSpec.Corner.reply, style: .continuous))
    }
}

// MARK: - Caption and foot line

/// What a picture, a video, a page or a sound is called. One line, 8 pt under it.
internal struct MarkdownCaption: View {
    let text: String

    var body: some View {
        Text(verbatim: text)
            .markdownText(.footnote)
            .foregroundStyle(AntigravityTheme.inkMuted)
            .lineLimit(1)
            .truncationMode(.middle)
            .padding(.top, MarkdownSpacing.caption)
    }
}

/// Shows the rest of what is cut off here. The only Expand button in a reply.
internal struct MarkdownExpandCapsule: View {
    let accessibilityLabel: String
    let accessibilityIdentifier: String
    let action: () -> Void

    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var textSize

    private static let leastHeight: CGFloat = 30
    private static let touchHeight: CGFloat = 44

    static func height(at textSize: DynamicTypeSize) -> CGFloat {
        max(leastHeight, MarkdownTextStyle.footnote.metrics(at: textSize).lineHeight + 12)
    }

    var body: some View {
        let word = MarkdownTextStyle.footnote.metrics(at: textSize)
        let height = Self.height(at: textSize)
        let touchHeight = max(Self.touchHeight, height)
        Button {
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s6) {
                Image(systemName: "arrow.up.left.and.arrow.down.right")
                    .font(.system(size: PocketIonMetrics.IconSize.inline * word.scale, weight: .semibold))
                    .frame(width: 13 * word.scale, height: 13 * word.scale)
                Text(lang.t("Expand", "展开"))
                    .markdownText(.footnote, weight: .semibold)
                    .lineLimit(1)
                    .fixedSize()
            }
            .foregroundStyle(AntigravityTheme.inkReading)
            .padding(.horizontal, PocketIonSpacing.s12)
            .frame(height: height)
            .background(AntigravityTheme.surfaceTonalCapsule, in: Capsule())
            .frame(height: touchHeight)
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        // The touch area is taller than the capsule; the layout only counts the capsule.
        .padding(.vertical, (height - touchHeight) / 2)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// Under something that is cut off: what is in view at the left, Expand at the right.
internal struct MarkdownFootLine: View {
    let text: String
    /// Set for a text that changes and is never cut, a count: the longest it gets, so nothing moves when it changes.
    var longestText: String?
    let accessibilityLabel: String
    let accessibilityIdentifier: String
    let onExpand: () -> Void

    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        Group {
            if longestText != nil || textSize.isAccessibilitySize {
                // Without room for both, Expand goes under the text.
                ViewThatFits(in: .horizontal) {
                    oneLine
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                        words.lineLimit(longestText == nil ? 1 : nil)
                        capsule.frame(maxWidth: .infinity, alignment: .trailing)
                    }
                }
            } else {
                oneLine
            }
        }
        .padding(.top, PocketIonSpacing.s8)
    }

    private var oneLine: some View {
        HStack(spacing: PocketIonSpacing.s16) {
            words
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
            capsule
        }
    }

    private var words: some View {
        ZStack(alignment: .topLeading) {
            if let longestText { Text(verbatim: longestText).hidden() }
            Text(verbatim: text)
        }
        .markdownText(.footnote)
        .monospacedDigit()
        .foregroundStyle(AntigravityTheme.inkMuted)
        .truncationMode(.middle)
    }

    private var capsule: some View {
        MarkdownExpandCapsule(
            accessibilityLabel: accessibilityLabel,
            accessibilityIdentifier: accessibilityIdentifier,
            action: onExpand
        )
    }
}

// MARK: - Head of a code surface

internal struct MarkdownSurfaceHeader: View {
    let name: String
    let copyLabel: String
    let onCopy: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var didCopy = false
    @State private var copyCount = 0

    var body: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Text(verbatim: name)
                .markdownText(.footnote)
                .foregroundStyle(AntigravityTheme.inkMuted)
                .lineLimit(1)
                .truncationMode(.middle)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button {
                onCopy()
                copyCount += 1
            } label: {
                Image(systemName: didCopy ? "checkmark" : "doc.on.doc")
                    .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .regular))
                    .foregroundStyle(didCopy ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted)
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .padding(.vertical, -2)
            .accessibilityLabel(copyLabel)
        }
        .padding(.leading, PocketIonSpacing.s16)
        .frame(minHeight: PocketIonMetrics.GlassControl.iconButtonSize)
        .task(id: copyCount) {
            guard copyCount > 0 else { return }
            withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) { didCopy = true }
            try? await Task.sleep(for: .seconds(1.6))
            guard !Task.isCancelled else { return }
            withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) { didCopy = false }
        }
    }
}

// MARK: - A row on a surface

internal enum MarkdownSurfaceMetrics {
    /// Lines between rows start where the names do: 16 + 24 + 12.
    static let separatorInset: CGFloat = 52
}

/// 60 pt row: 24 pt icon slot, a name, a line about it, and what it does at the right.
internal struct MarkdownSurfaceRow<Icon: View, Trailing: View>: View {
    let title: String
    let subtitle: String
    var wrapsTitle: Bool = false
    var subtitleTruncation: Text.TruncationMode = .tail
    @ViewBuilder let icon: Icon
    @ViewBuilder let trailing: Trailing

    var body: some View {
        HStack(spacing: PocketIonSpacing.s12) {
            icon
                .frame(width: 24, height: 24)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 0) {
                Text(verbatim: title)
                    .markdownText(.rowTitle)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(wrapsTitle ? nil : 1)
                    .truncationMode(.middle)
                    .fixedSize(horizontal: false, vertical: wrapsTitle)
                if !subtitle.isEmpty {
                    Text(verbatim: subtitle)
                        .markdownText(.footnote)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                        .truncationMode(subtitleTruncation)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            trailing
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s8)
        .frame(minHeight: 60)
        .contentShape(Rectangle())
    }
}

internal struct MarkdownRowChevron: View {
    var body: some View {
        Image(systemName: "chevron.right")
            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkMuted)
            .frame(width: 14, height: 14)
            .accessibilityHidden(true)
    }
}

// MARK: - Still loading, or not reachable

/// As big as what comes, so nothing moves when it does.
internal struct MarkdownLoadingSurface: View {
    let name: String
    let height: CGFloat
    var isAnimated: Bool = true

    @Environment(\.appLanguage) private var lang

    var body: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            PocketIonRingSpinner(
                isAnimated: isAnimated,
                size: PocketIonSpec.Ring.inline,
                tint: AntigravityTheme.inkSecondary
            )
            Text(verbatim: name)
                .markdownText(.footnote)
                .foregroundStyle(AntigravityTheme.inkMuted)
                .lineLimit(1)
                .truncationMode(.middle)
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .frame(maxWidth: .infinity)
        .frame(height: height)
        .markdownSurface()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(PocketIonWords.loading(name, lang))
    }
}

/// A file that isn't here: its name, why, and Retry.
internal struct MarkdownUnavailableRow: View {
    let name: String
    let reason: String
    /// Nil when trying again can't help.
    let onRetry: (() -> Void)?

    @Environment(\.appLanguage) private var lang

    var body: some View {
        HStack(spacing: PocketIonSpacing.s16) {
            VStack(alignment: .leading, spacing: 0) {
                Text(verbatim: name)
                    .markdownText(.cell)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .truncationMode(.middle)
                Text(verbatim: reason)
                    .markdownText(.cell)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            if let onRetry {
                Button(action: onRetry) {
                    Text(PocketIonWords.retry(lang))
                        .markdownText(.cell, weight: .medium)
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .lineLimit(1)
                        .fixedSize()
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s16)
        .markdownSurface()
    }
}

/// Why something from the computer isn't here.
@MainActor
internal enum MarkdownHostNotice {
    static func computerName(_ store: AntigravitySessionStore?) -> String? {
        let name = DeviceGroupingHelper.cleanDeviceLabel(store?.activeHost.hostname, fallback: "")
        return name.isEmpty ? nil : name
    }

    /// `refusal` is set if the sign-in was refused. That comes before "offline": without a sign-in nobody can tell
    /// whether the computer is on, and the app then lists every computer as offline.
    static func reason(
        store: AntigravitySessionStore?,
        language: AppLanguage,
        refusal: EmbedSignInRefusal? = nil
    ) -> String {
        guard let store else {
            return language.t("On your computer", "在你的电脑上")
        }
        if !store.isDeviceNetworkReachable {
            return language.t("This phone is offline", "手机当前没有网络")
        }
        switch refusal {
        case .google:
            return PocketIonWords.googleSignInExpired(language)
        case .host:
            return PocketIonComputerWords.refusedAccess(computerName(store), language)
        case nil:
            break
        }
        guard let name = computerName(store) else {
            return language.t("On your computer, which can’t be reached", "在你的电脑上，目前连接不上")
        }
        if !store.activeHost.isOnline || !store.isLiveBackendConnected {
            return language.t("On \(name), which is offline", "在 \(name) 上，它目前离线")
        }
        return language.t("Couldn’t load it from \(name)", "无法从 \(name) 加载")
    }
}

// MARK: - Share sheet

/// The system share sheet.
internal struct MarkdownShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

internal extension View {
    /// Opens the system share sheet with a text.
    func sharesText(_ text: Binding<String?>) -> some View {
        sheet(isPresented: Binding(get: { text.wrappedValue != nil }, set: { if !$0 { text.wrappedValue = nil } })) {
            if let shared = text.wrappedValue {
                MarkdownShareSheet(items: [shared]).ignoresSafeArea()
            }
        }
    }
}
