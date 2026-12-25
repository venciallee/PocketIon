import SwiftUI
import AntigravityData

/// What a banner is about. The tone colours its sign and gives the box a light wash; the words stay in ink.
public enum PocketIonBannerTone: Sendable, Equatable, CaseIterable {
    /// Something is on its way, so nothing is wrong yet.
    case syncing
    case offline
    case info
    case warning
    case error

    var accent: PocketIonAccentSlot? {
        switch self {
        case .syncing, .offline: return nil
        case .info: return .ionBlue
        case .warning: return .amber
        case .error: return .coral
        }
    }

    /// `nil` is the ring.
    var systemImage: String? {
        switch self {
        case .syncing: return nil
        case .offline: return "wifi.slash"
        case .info: return "info.circle.fill"
        case .warning: return "exclamationmark.triangle.fill"
        case .error: return "exclamationmark.octagon.fill"
        }
    }
}

/// Something else the banner can do, too seldom needed for its one button. It is in the menu of a long press, and
/// VoiceOver offers it as an action.
public struct PocketIonBannerExtra {
    let title: String
    let systemImage: String
    let action: () -> Void

    public init(title: String, systemImage: String, action: @escaping () -> Void) {
        self.title = title
        self.systemImage = systemImage
        self.action = action
    }
}

/// Says how things are, on the page it is about: it stays until that is no longer so, or until ×. One button at most.
/// Put it 16 from the edges of the page. Something that is over and done is a toast instead.
public struct PocketIonStatusBanner: View {
    private let title: String
    private let tone: PocketIonBannerTone
    private let subtitle: String?
    private let actionTitle: String?
    private let actionIdentifier: String?
    private let isActionWorking: Bool
    private let onAction: (() -> Void)?
    private let dismissLabel: String?
    private let dismissIdentifier: String?
    private let onDismiss: (() -> Void)?
    private let extra: PocketIonBannerExtra?
    private let language: AppLanguage
    private let accessibilityIdentifier: String

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    public init(
        title: String,
        tone: PocketIonBannerTone,
        subtitle: String? = nil,
        language: AppLanguage,
        accessibilityIdentifier: String,
        actionTitle: String? = nil,
        actionIdentifier: String? = nil,
        isActionWorking: Bool = false,
        onAction: (() -> Void)? = nil,
        dismissLabel: String? = nil,
        dismissIdentifier: String? = nil,
        onDismiss: (() -> Void)? = nil,
        extra: PocketIonBannerExtra? = nil
    ) {
        self.title = title
        self.tone = tone
        self.subtitle = subtitle
        self.language = language
        self.accessibilityIdentifier = accessibilityIdentifier
        self.actionTitle = actionTitle
        self.actionIdentifier = actionIdentifier
        self.isActionWorking = isActionWorking
        self.onAction = onAction
        self.dismissLabel = dismissLabel
        self.dismissIdentifier = dismissIdentifier
        self.onDismiss = onDismiss
        self.extra = extra
    }

    public var body: some View {
        Group {
            if dynamicTypeSize.isAccessibilitySize {
                buttonUnderWords(isFullWidth: true)
            } else {
                ViewThatFits(in: .horizontal) {
                    buttonBesideWords
                    buttonUnderWords(isFullWidth: false)
                }
            }
        }
        .padding(PocketIonSpec.Distance.inset)
        .background {
            shape.fill(AntigravityTheme.surfaceCard)
                .overlay { shape.fill(tone.accent?.softCarrierFill ?? .clear) }
        }
        .overlay { shape.strokeBorder(border, lineWidth: 1) }
        .modifier(BannerExtraMenu(extra: extra, shape: shape))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(accessibilityIdentifier)
    }

    /// With less room than this for the words, the button goes under them.
    private static let leastWordsWidth: CGFloat = 180

    private var buttonBesideWords: some View {
        HStack(spacing: PocketIonSpec.Distance.iconGap) {
            signAndWords(idealWidth: Self.leastWordsWidth)
            button(isFullWidth: false)
            closeButton
        }
    }

    private func buttonUnderWords(isFullWidth: Bool) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpec.Distance.iconGap) {
            HStack(alignment: .top, spacing: PocketIonSpec.Distance.iconGap) {
                signAndWords(idealWidth: nil)
                closeButton
            }
            button(isFullWidth: isFullWidth)
                .padding(.leading, isFullWidth ? 0 : PocketIonSpec.Icon.badge + PocketIonSpec.Distance.iconGap)
        }
    }

    private func signAndWords(idealWidth: CGFloat?) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: PocketIonSpec.Distance.iconGap) {
            sign
                .frame(width: PocketIonSpec.Icon.badge)
            words
                .frame(idealWidth: idealWidth, maxWidth: .infinity, alignment: .leading)
        }
        .accessibilityElement(children: .combine)
        .modifier(BannerExtraAccessibilityAction(extra: extra))
    }

    private var shape: RoundedRectangle {
        RoundedRectangle(cornerRadius: PocketIonSpec.Corner.box, style: .continuous)
    }

    private var border: Color {
        tone.accent?.swatchColor.opacity(0.30) ?? AntigravityTheme.cardBorder
    }

    @ViewBuilder
    private var sign: some View {
        if let systemImage = tone.systemImage {
            Image(systemName: systemImage)
                .font(.system(size: PocketIonSpec.Icon.badge, weight: .semibold))
                .foregroundStyle(tone.accent?.glyphColor ?? AntigravityTheme.inkSecondary)
                .accessibilityHidden(true)
        } else {
            AntigravityRunningArcIndicatorView(
                isAnimated: true,
                size: PocketIonSpec.Icon.badge,
                tint: AntigravityTheme.inkSecondary
            )
            .alignmentGuide(.firstTextBaseline) { $0[.bottom] - 2 }
            .accessibilityHidden(true)
        }
    }

    private var words: some View {
        VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
            Text(title)
                .pocketIonFont(.subhead)
                .foregroundStyle(AntigravityTheme.inkReading)
            if let subtitle, !subtitle.isEmpty {
                Text(subtitle)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    @ViewBuilder
    private func button(isFullWidth: Bool) -> some View {
        if let actionTitle, let onAction {
            PocketIonCapsuleButton(
                actionTitle,
                role: .secondary,
                size: .compact,
                isFullWidth: isFullWidth,
                isLoading: isActionWorking,
                accessibilityIdentifier: actionIdentifier,
                action: onAction
            )
        }
    }

    /// As big as a finger, without making the box higher or its edge wider.
    @ViewBuilder
    private var closeButton: some View {
        if let onDismiss {
            Button(action: onDismiss) {
                Image(systemName: "xmark")
                    .font(.system(size: PocketIonSpec.Icon.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: PocketIonSpec.Button.bar, height: PocketIonSpec.Button.bar)
                    .contentShape(Rectangle())
            }
            .buttonStyle(AntigravityTactileButtonStyle())
            .accessibilityLabel(dismissLabel ?? PocketIonWords.close(language))
            .accessibilityIdentifier(dismissIdentifier ?? "\(accessibilityIdentifier)-close")
            .padding(-PocketIonSpec.Distance.iconGap)
        }
    }
}

private struct BannerExtraMenu<Outline: Shape>: ViewModifier {
    let extra: PocketIonBannerExtra?
    let shape: Outline

    func body(content: Content) -> some View {
        if let extra {
            content
                .contentShape(.contextMenuPreview, shape)
                .contextMenu {
                    Button(action: extra.action) {
                        Label(extra.title, systemImage: extra.systemImage)
                    }
                }
        } else {
            content
        }
    }
}

private struct BannerExtraAccessibilityAction: ViewModifier {
    let extra: PocketIonBannerExtra?

    func body(content: Content) -> some View {
        if let extra {
            content.accessibilityAction(named: extra.title, extra.action)
        } else {
            content
        }
    }
}
