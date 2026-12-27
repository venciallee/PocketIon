import SwiftUI
import AntigravityData

/// What a banner is about. The tone colours its sign and gives the box a light wash; the words stay in ink.
public enum PocketIonBannerTone: Sendable, Equatable, CaseIterable {
    /// Something is on its way, so nothing is wrong yet.
    case syncing
    case offline
    /// Good to know: nothing is wrong, nothing opens and nothing goes on, so it has no colour.
    case note
    case info
    case warning
    case error

    var accent: PocketIonAccentSlot? {
        switch self {
        case .syncing, .offline, .note: return nil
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
        case .note, .info: return "info.circle.fill"
        case .warning: return "exclamationmark.triangle.fill"
        case .error: return "exclamationmark.octagon.fill"
        }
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
    private let dismissIdentifier: String?
    private let onDismiss: (() -> Void)?
    private let onOpen: (() -> Void)?
    private let language: AppLanguage
    private let accessibilityIdentifier: String

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    /// - Parameter onOpen: a tap on the words, for more than the one button can do. An arrow behind the title shows it.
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
        dismissIdentifier: String? = nil,
        onDismiss: (() -> Void)? = nil,
        onOpen: (() -> Void)? = nil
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
        self.dismissIdentifier = dismissIdentifier
        self.onDismiss = onDismiss
        self.onOpen = onOpen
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

    @ViewBuilder
    private func signAndWords(idealWidth: CGFloat?) -> some View {
        if let onOpen {
            Button(action: onOpen) {
                signAndText(idealWidth: idealWidth)
                    .contentShape(Rectangle())
            }
            .buttonStyle(AntigravityTactileButtonStyle())
            .accessibilityIdentifier("\(accessibilityIdentifier)-open")
        } else {
            signAndText(idealWidth: idealWidth)
        }
    }

    private func signAndText(idealWidth: CGFloat?) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: PocketIonSpec.Distance.iconGap) {
            sign
                .frame(width: PocketIonSpec.Icon.badge)
            words
                .frame(idealWidth: idealWidth, maxWidth: .infinity, alignment: .leading)
        }
        .accessibilityElement(children: .combine)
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
            PocketIonRingSpinner(size: PocketIonSpec.Ring.row, tint: AntigravityTheme.inkSecondary)
                .alignmentGuide(.firstTextBaseline) { $0[.bottom] - 2 }
        }
    }

    private var words: some View {
        VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
            titleText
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

    private var titleText: Text {
        guard onOpen != nil else { return Text(title) }
        let arrow = Text(Image(systemName: "chevron.right"))
            .font(.system(size: PocketIonSpec.Icon.inline, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkMuted)
        return Text("\(title) \(arrow)")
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

    @ViewBuilder
    private var closeButton: some View {
        if let onDismiss {
            PocketIonBannerCloseButton(
                language: language,
                identifier: dismissIdentifier ?? "\(accessibilityIdentifier)-close",
                action: onDismiss
            )
        }
    }
}

/// The × of a banner. As big as a finger, without making the box higher or its edge wider.
public struct PocketIonBannerCloseButton: View {
    private let language: AppLanguage
    private let identifier: String
    private let action: () -> Void

    public init(language: AppLanguage, identifier: String, action: @escaping () -> Void) {
        self.language = language
        self.identifier = identifier
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            Image(systemName: "xmark")
                .font(.system(size: PocketIonSpec.Icon.inline, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(width: PocketIonSpec.Button.bar, height: PocketIonSpec.Button.bar)
                .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityLabel(PocketIonWords.close(language))
        .accessibilityIdentifier(identifier)
        .padding(-PocketIonSpec.Distance.iconGap)
    }
}
