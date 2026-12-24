import SwiftUI
import UIKit
import AntigravityData

// MARK: - The one surface in a reply

internal extension View {
    /// Card fill, corner 16, no border and nothing framed inside: code, a diff, files, a plugin, a sound, a diagram.
    func markdownSurface() -> some View {
        frame(maxWidth: .infinity, alignment: .leading)
            .background(AntigravityTheme.surfaceCard)
            .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.contentSurface, style: .continuous))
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

    private static let height: CGFloat = 30
    private static let touchHeight: CGFloat = 44

    var body: some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            HStack(spacing: 6) {
                Image(systemName: "arrow.up.left.and.arrow.down.right")
                    .font(.system(size: 11, weight: .semibold))
                    .frame(width: 13, height: 13)
                Text(lang.t("Expand", "展开"))
                    .font(.system(size: 13, weight: .semibold))
                    .lineLimit(1)
                    .fixedSize()
            }
            .foregroundStyle(AntigravityTheme.inkReading)
            .padding(.horizontal, 12)
            .frame(height: Self.height)
            .background(AntigravityTheme.surfaceTonalCapsule, in: Capsule())
            .frame(height: Self.touchHeight)
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.8))
        // The touch area is taller than the capsule; the layout only counts the capsule.
        .padding(.vertical, (Self.height - Self.touchHeight) / 2)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// Under something that is cut off: what is in view at the left, Expand at the right.
internal struct MarkdownFootLine: View {
    let text: String
    let accessibilityLabel: String
    let accessibilityIdentifier: String
    let onExpand: () -> Void

    var body: some View {
        HStack(spacing: 16) {
            Text(verbatim: text)
                .markdownText(.footnote)
                .monospacedDigit()
                .foregroundStyle(AntigravityTheme.inkMuted)
                .lineLimit(1)
                .truncationMode(.middle)
                .frame(maxWidth: .infinity, alignment: .leading)
            MarkdownExpandCapsule(
                accessibilityLabel: accessibilityLabel,
                accessibilityIdentifier: accessibilityIdentifier,
                action: onExpand
            )
        }
        .padding(.top, 8)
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
        HStack(spacing: 8) {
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
                    .font(.system(size: 14, weight: .regular))
                    .foregroundStyle(didCopy ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted)
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .padding(.vertical, -2)
            .accessibilityLabel(copyLabel)
        }
        .padding(.leading, 16)
        .frame(minHeight: 40)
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
    @ViewBuilder let icon: Icon
    @ViewBuilder let trailing: Trailing

    var body: some View {
        HStack(spacing: 12) {
            icon
                .frame(width: 24, height: 24)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 0) {
                Text(verbatim: title)
                    .markdownText(.rowTitle)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .truncationMode(.middle)
                if !subtitle.isEmpty {
                    Text(verbatim: subtitle)
                        .markdownText(.footnote)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            trailing
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .frame(minHeight: 60)
        .contentShape(Rectangle())
    }
}

internal struct MarkdownRowChevron: View {
    var body: some View {
        Image(systemName: "chevron.right")
            .font(.system(size: 12, weight: .semibold))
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

    @Environment(\.appLanguage) private var lang

    var body: some View {
        HStack(spacing: 8) {
            PocketIonRingSpinner(size: 14, tint: AntigravityTheme.inkSecondary)
            Text(verbatim: name)
                .markdownText(.footnote)
                .foregroundStyle(AntigravityTheme.inkMuted)
                .lineLimit(1)
                .truncationMode(.middle)
        }
        .padding(.horizontal, 16)
        .frame(maxWidth: .infinity)
        .frame(height: height)
        .markdownSurface()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(lang.t("Loading \(name)", "正在加载 \(name)"))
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
        HStack(spacing: 16) {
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
                    Text(lang.t("Retry", "重试"))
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
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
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
            return language.t("Google sign-in expired", "Google 登录已过期")
        case .host:
            guard let name = computerName(store) else {
                return language.t("The host rejected access", "主机拒绝了访问")
            }
            return language.t("\(name) rejected access", "\(name) 拒绝了访问")
        case nil:
            break
        }
        guard let name = computerName(store) else {
            return language.t("On your computer, which can't be reached", "在你的电脑上，目前连接不上")
        }
        if !store.activeHost.isOnline || !store.isLiveBackendConnected {
            return language.t("On \(name), which is offline", "在 \(name) 上，它目前离线")
        }
        return language.t("Couldn't load it from \(name)", "无法从 \(name) 加载")
    }
}

// MARK: - Full screen

internal extension View {
    /// `fullScreenCover` that fades under Reduce Motion instead of sliding up.
    func markdownFullScreenCover<Page: View>(
        isPresented: Binding<Bool>,
        @ViewBuilder page: @escaping () -> Page
    ) -> some View {
        modifier(MarkdownFullScreenCover(isPresented: isPresented, page: page))
    }
}

private struct MarkdownFullScreenCover<Page: View>: ViewModifier {
    @Binding var isPresented: Bool
    @ViewBuilder let page: () -> Page

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        if #available(iOS 27.0, *) {
            content.fullScreenCover(isPresented: $isPresented) {
                if reduceMotion {
                    page().navigationTransition(.crossFade)
                } else {
                    page()
                }
            }
        } else {
            content
                .fullScreenCover(isPresented: $isPresented) {
                    if reduceMotion { MarkdownPageFadingIn(page: page) } else { page() }
                }
                .transaction(value: isPresented) { transaction in
                    if reduceMotion { transaction.disablesAnimations = true }
                }
        }
    }
}

/// Before iOS 27 a cover only slides. It comes without that, and what is on it fades in over the reply.
private struct MarkdownPageFadingIn<Page: View>: View {
    @ViewBuilder let page: () -> Page

    @State private var isShown = false

    var body: some View {
        page()
            .opacity(isShown ? 1 : 0)
            .presentationBackground(.clear)
            .onAppear {
                withAnimation(.easeOut(duration: PocketIonMotionSpec.pageReduceMotionFadeDuration)) { isShown = true }
            }
    }
}

/// Close at the left, what it is in the middle, share at the right: a table, a page or a diagram on its own screen.
internal struct MarkdownFullScreenFrame<Extra: View, Content: View>: View {
    let title: String
    let subtitle: String
    let closeIdentifier: String
    let shareIdentifier: String
    let onShare: (() -> Void)?
    /// A second button beside Share, if the content has one.
    @ViewBuilder let extra: Extra
    @ViewBuilder let content: Content

    @Environment(\.dismiss) private var dismiss
    @Environment(\.appLanguage) private var lang

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                AntigravityGlassIconButton(
                    systemImage: "xmark",
                    diameter: 44,
                    iconSize: 17,
                    accessibilityLabel: lang.t("Close", "关闭"),
                    accessibilityIdentifier: closeIdentifier
                ) {
                    dismiss()
                }
                Spacer(minLength: 0)
                AntigravityGlassEffectGroup(spacing: 8) {
                    HStack(spacing: 8) {
                        extra
                        if let onShare {
                            AntigravityGlassIconButton(
                                systemImage: "square.and.arrow.up",
                                diameter: 44,
                                iconSize: 17,
                                accessibilityLabel: lang.t("Share", "分享"),
                                accessibilityIdentifier: shareIdentifier,
                                action: onShare
                            )
                        }
                    }
                }
            }
            .overlay {
                VStack(spacing: 0) {
                    Text(verbatim: title)
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                    if !subtitle.isEmpty {
                        Text(verbatim: subtitle)
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }
                .lineLimit(1)
                .truncationMode(.middle)
                // Two buttons at the right at most; the title stays in the middle.
                .padding(.horizontal, 104)
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isHeader)
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 16)
            content
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }
}

/// The system share sheet.
internal struct MarkdownShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
