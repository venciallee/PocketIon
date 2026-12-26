import AntigravityData
import SwiftUI

// MARK: - 1. What the Two Buttons Are

/// The one button at the end of the composer. Always one of these, always in the same place.
public enum PocketIonComposerActionMode: Sendable, Equatable, Hashable {
    /// Nothing to send → a bare microphone.
    case mic
    /// Text or attachments → solid circle with an arrow.
    case send
    /// The agent runs and there is nothing to send → grey circle with a coral square.
    case stop
    /// Speaking → solid circle with a square. The text stays in the box.
    case voiceStop
    /// A queued message is edited → solid circle with `✓`; with no text left, `✓` unsends it.
    case confirmEdit
}

/// The button at the start of the composer.
public enum PocketIonComposerLeadingMode: Sendable, Equatable, Hashable {
    case add
    /// While speaking.
    case cancelVoice

    fileprivate var systemImage: String {
        switch self {
        case .add: return "plus"
        case .cancelVoice: return "xmark"
        }
    }
}

private extension View {
    /// Something to touch as large as the platform asks for, without a larger frame that would move the row.
    func composerTouchTarget(drawn size: CGFloat = PocketIonMetrics.Composer.button) -> some View {
        let more = (PocketIonMetrics.minTouchTargetPt - size) / 2
        return padding(more).contentShape(Rectangle()).padding(-more)
    }
}

// MARK: - 2. The Box and Its Row (`v2-ds-composer-model`)

/// The composer's box: `+ │ text │ one button` in one row that never moves.
/// With more to say, `content` goes up a line and `middle` takes its place. `leading` and `trailing` hang on the bottom
/// corners in every state, so nothing that happens above them can shift them.
/// Whoever uses it says by which spring the box grows, around it and not in it: the box and what is in it must move by the
/// same spring, or the row jumps.
public struct PocketIonComposerChromeContainer<Content: View, Leading: View, Middle: View, Trailing: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private let isExpanded: Bool
    private let isFocused: Bool
    private let rowAccessibilityIdentifier: String
    private let onTapEmptySpace: (() -> Void)?
    private let content: Content
    private let leading: Leading
    private let middle: Middle
    private let trailing: Trailing

    /// - Parameters:
    ///   - isExpanded: `content` stands above the row instead of in it.
    ///   - content: brings its own space at the sides: `textInset` above the row, `besideButton` in it.
    ///   - middle: stands between the two buttons while `isExpanded`.
    public init(
        isExpanded: Bool,
        isFocused: Bool = false,
        rowAccessibilityIdentifier: String = "",
        onTapEmptySpace: (() -> Void)? = nil,
        @ViewBuilder content: () -> Content,
        @ViewBuilder leading: () -> Leading,
        @ViewBuilder middle: () -> Middle,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.isExpanded = isExpanded
        self.isFocused = isFocused
        self.rowAccessibilityIdentifier = rowAccessibilityIdentifier
        self.onTapEmptySpace = onTapEmptySpace
        self.content = content()
        self.leading = leading()
        self.middle = middle()
        self.trailing = trailing()
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonMetrics.Composer.pillCornerRadius, style: .continuous)

        AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s6) {
            content
                .padding(.top, isExpanded ? PocketIonMetrics.Composer.topPadding : 0)
                .padding(.bottom, isExpanded ? PocketIonMetrics.Composer.besideButton : 0)
                .frame(maxWidth: .infinity, minHeight: PocketIonMetrics.Composer.pillHeight, alignment: .leading)
                .clipShape(shape)
                .overlay(alignment: .bottom) { row }
                .background { emptySpace(in: shape) }
                .antigravityLiquidGlass(in: shape, isInteractive: false)
                .overlay {
                    // Always there: a view that comes in only now would have its last size while the box still grows.
                    shape
                        .strokeBorder(AntigravityTheme.specularRimFocusTop, lineWidth: 1)
                        .opacity(isFocused ? 1 : 0)
                        .allowsHitTesting(false)
                }
                .contentShape(shape)
        }
    }

    private var row: some View {
        HStack(spacing: PocketIonMetrics.Composer.gap) {
            leading
            // Not only invisible while closed: glass that was laid out at opacity 0 is not drawn when it should show,
            // and VoiceOver still finds the button in it.
            ZStack(alignment: .leading) {
                if isExpanded { middle.transition(middleTransition) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            trailing
        }
        .frame(height: PocketIonMetrics.Composer.button)
        .padding([.horizontal, .bottom], PocketIonMetrics.Composer.inset)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(rowAccessibilityIdentifier)
        // The row moves as one thing: a glyph that changes at the same moment doesn't take its own way.
        .geometryGroup()
    }

    /// `middle` fades in where the text was, and is gone at once when the text comes back down to that place.
    private var middleTransition: AnyTransition {
        .asymmetric(
            insertion: .opacity.animation(AntigravityMotion.composerToolbarFade(reduceMotion: reduceMotion)),
            removal: .identity
        )
    }

    @ViewBuilder
    private func emptySpace(in shape: RoundedRectangle) -> some View {
        if let onTapEmptySpace {
            Color.clear
                .contentShape(shape)
                .onTapGesture(perform: onTapEmptySpace)
                .accessibilityHidden(true)
        }
    }
}

// MARK: - 3. The Two Buttons of the Row

/// The `+` at the start of the composer, `✕` while speaking. One size, one place.
public struct PocketIonComposerPlusButton: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var mode: PocketIonComposerLeadingMode
    public var accessibilityLabel: String
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        mode: PocketIonComposerLeadingMode = .add,
        accessibilityLabel: String = "Add context and permissions",
        accessibilityIdentifier: String = "btn-composer-plus",
        action: @escaping () -> Void
    ) {
        self.mode = mode
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button {
            switch mode {
            case .add: AntigravityHaptics.selection()
            case .cancelVoice: AntigravityHaptics.lightImpact()
            }
            action()
        } label: {
            ZStack {
                Image(systemName: mode.systemImage)
                    .font(.system(size: PocketIonSpec.Icon.bar, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .id(mode)
                    .transition(AntigravityMotion.composerGlyphTransition(reduceMotion: reduceMotion))
            }
            .frame(width: PocketIonMetrics.Composer.button, height: PocketIonMetrics.Composer.button)
            .composerTouchTarget()
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.90, pressedOpacity: 0.78))
        .animation(AntigravityMotion.composerActionMorph(reduceMotion: reduceMotion), value: mode)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// The one button at the end of the composer: microphone, send, stop, stop speaking or `✓`, in one size and one place.
/// One glyph gives way to the next (`composerActionMorph`), the button itself stays.
/// `showsLongPressHalo` marks that holding it does something more.
public struct PocketIonComposerActionButton: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var actionMorphNamespace

    public var mode: PocketIonComposerActionMode
    public var isDisabled: Bool
    public var showsLongPressHalo: Bool
    public var accessibilityLabel: String?
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        mode: PocketIonComposerActionMode,
        isDisabled: Bool = false,
        showsLongPressHalo: Bool = false,
        accessibilityLabel: String? = nil,
        accessibilityIdentifier: String = "btn-composer-action",
        action: @escaping () -> Void
    ) {
        self.mode = mode
        self.isDisabled = isDisabled
        self.showsLongPressHalo = showsLongPressHalo
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button {
            guard !isDisabled else { return }
            AntigravityHaptics.lightImpact()
            action()
        } label: {
            ZStack {
                face
                    .id(mode)
                    .transition(AntigravityMotion.composerGlyphTransition(reduceMotion: reduceMotion))
            }
            .frame(width: PocketIonMetrics.Composer.button, height: PocketIonMetrics.Composer.button)
            .antigravityGlassMorphID("composer-trailing-action", in: actionMorphNamespace)
            .composerTouchTarget()
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.90, pressedOpacity: 0.82))
        .disabled(isDisabled)
        .opacity(isDisabled ? PocketIonSpec.Motion.Composer.blocked : 1)
        .animation(AntigravityMotion.composerActionMorph(reduceMotion: reduceMotion), value: mode)
        .accessibilityLabel(resolvedAccessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
    }

    @ViewBuilder
    private var face: some View {
        switch mode {
        case .mic:
            Image(systemName: "mic")
                .font(.system(size: PocketIonSpec.Icon.bar, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkReading)
        case .send:
            solidCircle { glyph("arrow.up") }
                .overlay {
                    if showsLongPressHalo {
                        Circle()
                            .stroke(AntigravityTheme.monochromeCTABackground.opacity(0.22), lineWidth: 4)
                            .padding(-2)
                    }
                }
        case .stop:
            Circle()
                .fill(AntigravityTheme.composerStopBackground)
                .overlay { stopSquare(AntigravityTheme.composerStopIcon) }
        case .voiceStop:
            solidCircle { stopSquare(AntigravityTheme.monochromeCTAForeground) }
        case .confirmEdit:
            solidCircle { glyph("checkmark") }
        }
    }

    private func solidCircle<Glyph: View>(@ViewBuilder _ glyph: () -> Glyph) -> some View {
        Circle()
            .fill(AntigravityTheme.monochromeCTABackground)
            .overlay(content: glyph)
    }

    private func glyph(_ systemImage: String) -> some View {
        Image(systemName: systemImage)
            .font(.system(size: PocketIonMetrics.IconSize.row, weight: .bold))
            .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
    }

    private func stopSquare(_ color: Color) -> some View {
        RoundedRectangle(cornerRadius: PocketIonMetrics.Composer.stopSquareCornerRadius, style: .continuous)
            .fill(color)
            .frame(width: PocketIonMetrics.Composer.stopSquareSize, height: PocketIonMetrics.Composer.stopSquareSize)
    }

    private var resolvedAccessibilityLabel: String {
        if let accessibilityLabel { return accessibilityLabel }
        switch mode {
        case .mic: return "Dictate message"
        case .send: return "Send message"
        case .stop: return "Stop response"
        case .voiceStop: return "Stop dictation"
        case .confirmEdit: return "Save"
        }
    }
}

// MARK: - 3b. In-Place Queued Message Edit Header Strip (`v2-ios-queued-edit`)

/// Compact header strip docked at the top of the expanded composer while editing a queued message in place:
/// pencil glyph + `"Editing queued message"` + trailing `✕` cancel button.
/// Zero `GeometryReader`, zero `UIApplication.shared`.
public struct PocketIonComposerQueuedEditBar: View {
    public var title: String
    public var cancelAccessibilityLabel: String
    public var accessibilityIdentifier: String
    public var cancelAccessibilityIdentifier: String
    public var onCancel: () -> Void

    public init(
        title: String = "Editing queued message",
        cancelAccessibilityLabel: String = "Cancel editing",
        accessibilityIdentifier: String = "composer-queued-edit-bar",
        cancelAccessibilityIdentifier: String = "composer-btn-cancel-queued-edit",
        onCancel: @escaping () -> Void
    ) {
        self.title = title
        self.cancelAccessibilityLabel = cancelAccessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.cancelAccessibilityIdentifier = cancelAccessibilityIdentifier
        self.onCancel = onCancel
    }

    public var body: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Image(systemName: "pencil")
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .accessibilityHidden(true)

            Text(title)
                .pocketIonFont(.footnote, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)

            Button {
                AntigravityHaptics.selection()
                onCancel()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: PocketIonSpacing.s28, height: PocketIonSpacing.s28)
                    .composerTouchTarget(drawn: PocketIonSpacing.s28)
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.88, pressedOpacity: 0.72))
            .accessibilityLabel(cancelAccessibilityLabel)
            .accessibilityIdentifier(cancelAccessibilityIdentifier)
        }
        .frame(height: PocketIonSpacing.s28)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

// MARK: - 4. Floating "Queued · N" Pill Above Composer (Board 045 & Board 158)

/// Floating Liquid Glass pill docked directly above the composer when messages are queued while the agent runs.
public struct PocketIonQueuedBannerPill: View {
    public var count: Int
    public var label: String?
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        count: Int,
        label: String? = nil,
        accessibilityIdentifier: String = "btn-composer-queued-pill",
        action: @escaping () -> Void
    ) {
        self.count = count
        self.label = label
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s6) {
                Image(systemName: "text.badge.plus")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(PocketIonAccentSlot.ionBlue.glyphColor)
                    .accessibilityHidden(true)

                Text(label ?? "Queued · \(count)")
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .contentTransition(.numericText())

                Image(systemName: "chevron.right")
                    .font(.system(size: 10.5, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .flipsForRightToLeftLayoutDirection(true)
                    .accessibilityHidden(true)
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .frame(height: 32)
            .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
            .contentShape(Capsule())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.95, pressedOpacity: 0.86))
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}
