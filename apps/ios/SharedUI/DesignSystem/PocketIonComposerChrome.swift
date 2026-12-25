import SwiftUI

// MARK: - 1. 3-Stage Composer Action Mode (Board 002 & Board 158)

/// The single morphing trailing action slot of PocketIon's 3-part composer (`+ │ text │ one action`).
/// Always occupies one `38–40pt` slot so the bar never grows sideways (Board 158).
public enum PocketIonComposerActionMode: Sendable, Equatable, Hashable {
    /// Idle & empty draft → microphone voice trigger.
    case mic
    /// Draft text or attachments present → high-contrast monochrome send (`↑`).
    case send
    /// Agent actively running & empty draft → neutral well (`#1D1E20`/`#EEF0F3`) + `12×12 r=3` coral stop square.
    case stop
    /// Inline voice recording active → inverted monochrome circle with stop square (returns to editable draft).
    case voiceStop
    /// In-place queued message editing active → high-contrast monochrome confirm (`✓`); empty draft + `✓` unsends.
    case confirmEdit
}

// MARK: - 2. 3-Stage Floating Glass Composer Chrome Container (Board 002 & Board 158)

/// Floating Liquid Glass shell for the PocketIon v2 3-part composer (`+ │ text │ one action`):
/// - Collapsed single-line: `50pt` pill (`r=25pt`, `padding: 0 5 0 4`).
/// - Expanded multi-line or with attachment chips: concentric `r=29pt` (`10pt` inner padding so the
///   `38pt` trailing action stays optically concentric per Board 158).
/// - Animates height via `AntigravityMotion.composerHeight` (`spring 0.25 / 1.0`, Reduce Motion safe).
/// - Zero `GeometryReader`, zero `UIApplication.shared`.
public struct PocketIonComposerChromeContainer<Attachments: View, Leading: View, Input: View, Trailing: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var isExpanded: Bool
    public var isFocused: Bool
    private let attachments: Attachments
    private let leading: Leading
    private let input: Input
    private let trailing: Trailing

    public init(
        isExpanded: Bool,
        isFocused: Bool = false,
        @ViewBuilder attachments: () -> Attachments,
        @ViewBuilder leading: () -> Leading,
        @ViewBuilder input: () -> Input,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.isExpanded = isExpanded
        self.isFocused = isFocused
        self.attachments = attachments()
        self.leading = leading()
        self.input = input()
        self.trailing = trailing()
    }

    public var body: some View {
        let cornerRadius: CGFloat = isExpanded
            ? PocketIonMetrics.Composer.expandedConcentricCornerRadius
            : PocketIonMetrics.Composer.pillCornerRadius
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)

        AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s6) {
            VStack(alignment: .leading, spacing: isExpanded ? PocketIonSpacing.s8 : 0) {
                attachments

                if isExpanded {
                    input
                        .padding(.horizontal, PocketIonSpacing.s6)

                    HStack(spacing: PocketIonSpacing.s6) {
                        leading
                        Spacer(minLength: PocketIonSpacing.s6)
                        trailing
                    }
                } else {
                    HStack(alignment: .center, spacing: PocketIonSpacing.s2) {
                        leading
                        input
                            .frame(maxWidth: .infinity, alignment: .leading)
                        trailing
                    }
                }
            }
            .padding(
                isExpanded
                    ? EdgeInsets(
                        top: PocketIonMetrics.Composer.expandedInnerPadding,
                        leading: PocketIonMetrics.Composer.expandedInnerPadding,
                        bottom: PocketIonMetrics.Composer.expandedInnerPadding,
                        trailing: PocketIonMetrics.Composer.expandedInnerPadding
                    )
                    : EdgeInsets(top: 4, leading: 4, bottom: 4, trailing: 5)
            )
            .frame(minHeight: PocketIonMetrics.Composer.pillHeight)
            .antigravityLiquidGlass(in: shape, isInteractive: false)
            .overlay {
                if isFocused {
                    shape
                        .strokeBorder(AntigravityTheme.specularRimFocusTop, lineWidth: 1)
                        .allowsHitTesting(false)
                }
            }
            .animation(AntigravityMotion.composerHeight(reduceMotion: reduceMotion), value: isExpanded)
        }
    }
}

public extension PocketIonComposerChromeContainer where Attachments == EmptyView {
    init(
        isExpanded: Bool,
        isFocused: Bool = false,
        @ViewBuilder leading: () -> Leading,
        @ViewBuilder input: () -> Input,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.init(
            isExpanded: isExpanded,
            isFocused: isFocused,
            attachments: { EmptyView() },
            leading: leading,
            input: input,
            trailing: trailing
        )
    }
}

// MARK: - 3. Composer `+` Trigger & Morphing Single-Slot Action Button (Board 002 & Board 158)

/// Leading `+` button inside the 3-stage composer (`42×42pt` collapsed / `38×38pt` expanded, `22pt` glyph).
public struct PocketIonComposerPlusButton: View {
    public var isExpanded: Bool
    /// One size for both states; without it the size follows `isExpanded`.
    public var slotSize: CGFloat?
    public var accessibilityLabel: String
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        isExpanded: Bool = false,
        slotSize: CGFloat? = nil,
        accessibilityLabel: String = "Add context and permissions",
        accessibilityIdentifier: String = "btn-composer-plus",
        action: @escaping () -> Void
    ) {
        self.isExpanded = isExpanded
        self.slotSize = slotSize
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        let slotSize: CGFloat = slotSize ?? (isExpanded
            ? PocketIonMetrics.Composer.actionSlotSize
            : PocketIonMetrics.Composer.plusSlotWidth)

        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            Image(systemName: "plus")
                .font(.system(size: PocketIonMetrics.IconSize.composer, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkReading)
                .frame(width: slotSize, height: slotSize)
                .contentShape(Circle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.90, pressedOpacity: 0.78))
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// Morphing single trailing action slot (`mic` → `send` → `stop` → `voiceStop` → `confirmEdit`) per Board 002, Board 158 & v3 `queued-edit`:
/// - Shares one `glassEffectID` inside the composer's `GlassEffectContainer` on iOS 26.
/// - Animates transitions with `composerActionMorph` (`160ms`, scale `0.7 → 1`) / `composerStopMorph` (`180ms`).
/// - Degrades to clean opacity cross-fade under Reduce Motion.
/// - Supports optional `showsLongPressHalo` when a long-press affordance halo is active.
public struct PocketIonComposerActionButton: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var actionMorphNamespace

    public var mode: PocketIonComposerActionMode
    public var isExpanded: Bool
    /// One size for both states; without it the size follows `isExpanded`.
    public var slotSize: CGFloat?
    public var isDisabled: Bool
    public var showsLongPressHalo: Bool
    public var accessibilityLabel: String?
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        mode: PocketIonComposerActionMode,
        isExpanded: Bool = false,
        slotSize: CGFloat? = nil,
        isDisabled: Bool = false,
        showsLongPressHalo: Bool = false,
        accessibilityLabel: String? = nil,
        accessibilityIdentifier: String = "btn-composer-action",
        action: @escaping () -> Void
    ) {
        self.mode = mode
        self.isExpanded = isExpanded
        self.slotSize = slotSize
        self.isDisabled = isDisabled
        self.showsLongPressHalo = showsLongPressHalo
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        let slotSize: CGFloat = slotSize ?? (isExpanded
            ? PocketIonMetrics.Composer.actionSlotSize
            : PocketIonMetrics.Composer.stopWellSize)
        let morphTransition: AnyTransition = reduceMotion
            ? .opacity
            : .scale(scale: PocketIonMotionSpec.composerActionInitialScale).combined(with: .opacity)

        Button {
            guard !isDisabled else { return }
            switch mode {
            case .mic:
                AntigravityHaptics.lightImpact()
            case .send, .confirmEdit:
                AntigravityHaptics.lightImpact()
            case .stop, .voiceStop:
                AntigravityHaptics.softImpact()
            }
            action()
        } label: {
            ZStack {
                switch mode {
                case .mic:
                    Image(systemName: "mic")
                        .font(.system(size: PocketIonMetrics.IconSize.toolbar, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .transition(morphTransition)

                case .send:
                    Circle()
                        .fill(AntigravityTheme.monochromeCTABackground)
                        .overlay {
                            Image(systemName: "arrow.up")
                                .font(.system(size: PocketIonMetrics.IconSize.row, weight: .bold))
                                .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                        }
                        .overlay {
                            if showsLongPressHalo {
                                Circle()
                                    .stroke(AntigravityTheme.monochromeCTABackground.opacity(0.22), lineWidth: 4)
                                    .padding(-2)
                            }
                        }
                        .transition(morphTransition)

                case .stop:
                    Circle()
                        .fill(AntigravityTheme.composerStopBackground)
                        .overlay {
                            RoundedRectangle(
                                cornerRadius: PocketIonMetrics.Composer.stopSquareCornerRadius,
                                style: .continuous
                            )
                            .fill(AntigravityTheme.composerStopIcon)
                            .frame(
                                width: PocketIonMetrics.Composer.stopSquareSize,
                                height: PocketIonMetrics.Composer.stopSquareSize
                            )
                        }
                        .transition(morphTransition)

                case .voiceStop:
                    Circle()
                        .fill(AntigravityTheme.monochromeCTABackground)
                        .overlay {
                            RoundedRectangle(
                                cornerRadius: PocketIonMetrics.Composer.stopSquareCornerRadius,
                                style: .continuous
                            )
                            .fill(AntigravityTheme.monochromeCTAForeground)
                            .frame(
                                width: PocketIonMetrics.Composer.stopSquareSize,
                                height: PocketIonMetrics.Composer.stopSquareSize
                            )
                        }
                        .transition(morphTransition)

                case .confirmEdit:
                    Circle()
                        .fill(AntigravityTheme.monochromeCTABackground)
                        .overlay {
                            Image(systemName: "checkmark")
                                .font(.system(size: PocketIonMetrics.IconSize.row, weight: .bold))
                                .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                        }
                        .transition(morphTransition)
                }
            }
            .frame(width: slotSize, height: slotSize)
            .antigravityGlassMorphID("composer-trailing-action", in: actionMorphNamespace)
            .contentShape(Circle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.90, pressedOpacity: 0.82))
        .disabled(isDisabled)
        .opacity(isDisabled ? 0.42 : 1.0)
        .animation(
            mode == .stop
                ? AntigravityMotion.composerStopMorph(reduceMotion: reduceMotion)
                : AntigravityMotion.composerActionMorph(reduceMotion: reduceMotion),
            value: mode
        )
        .accessibilityLabel(resolvedAccessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
    }

    private var resolvedAccessibilityLabel: String {
        if let accessibilityLabel { return accessibilityLabel }
        switch mode {
        case .mic: return "Voice input"
        case .send: return "Send message"
        case .stop: return "Stop agent"
        case .voiceStop: return "Stop recording"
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
                    .frame(width: 28, height: 28)
                    .contentShape(Circle())
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.88, pressedOpacity: 0.72))
            .accessibilityLabel(cancelAccessibilityLabel)
            .accessibilityIdentifier(cancelAccessibilityIdentifier)
        }
        .frame(height: 28)
        .padding(.horizontal, PocketIonSpacing.s6)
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

// MARK: - 5. Inline Voice Dictation Waveform & 2-Row Voice Bar (Board 044 & Board 159)

/// Compact inline RMS audio waveform (`3pt` bars, trailing 7-bar fade per Board 159).
/// Under Reduce Motion, renders a single horizontal level meter bar instead of scrolling bars.
/// Zero `GeometryReader`; safe for 30fps live audio level updates in leaf views.
public struct PocketIonVoiceWaveformStrip: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// Normalized RMS bar samples in `[0, 1]` (oldest → newest).
    public var samples: [CGFloat]
    public var barHeight: CGFloat
    public var barColor: Color
    public var maxVisibleBars: Int

    public init(
        samples: [CGFloat],
        barHeight: CGFloat = 28,
        barColor: Color = AntigravityTheme.inkReading,
        maxVisibleBars: Int = 24
    ) {
        self.samples = samples
        self.barHeight = barHeight
        self.barColor = barColor
        self.maxVisibleBars = max(8, maxVisibleBars)
    }

    public var body: some View {
        if reduceMotion {
            let latestLevel = min(max(samples.last ?? 0.12, 0.08), 1.0)
            ZStack(alignment: .leading) {
                Capsule()
                    .fill(AntigravityTheme.surfaceProgressTrack)
                    .frame(height: 6)
                Capsule()
                    .fill(barColor)
                    .frame(height: 6)
                    .scaleEffect(x: latestLevel, y: 1.0, anchor: .leading)
                    .animation(.easeOut(duration: 0.12), value: latestLevel)
            }
            .frame(maxWidth: .infinity, minHeight: barHeight, maxHeight: barHeight)
            .accessibilityHidden(true)
        } else {
            let tailSlice = Array(samples.suffix(maxVisibleBars))
            let padded: [CGFloat] = tailSlice.count < maxVisibleBars
                ? Array(repeating: CGFloat(0.10), count: maxVisibleBars - tailSlice.count) + tailSlice
                : tailSlice
            let fadeCount = PocketIonMotionSpec.voiceWaveformFadeTailCount

            HStack(alignment: .center, spacing: PocketIonSpacing.s4) {
                ForEach(padded.indices, id: \.self) { index in
                    let clamped = min(max(padded[index], 0.10), 1.0)
                    let height = max(4.0, barHeight * clamped)
                    let fadeOpacity: Double = {
                        if index < fadeCount {
                            return 0.22 + 0.78 * (Double(index + 1) / Double(fadeCount + 1))
                        }
                        return 1.0
                    }()

                    Capsule()
                        .fill(barColor.opacity(fadeOpacity))
                        .frame(
                            width: PocketIonMotionSpec.voiceWaveformBarWidthPt,
                            height: height
                        )
                }
            }
            .frame(maxWidth: .infinity, minHeight: barHeight, maxHeight: barHeight, alignment: .trailing)
            .accessibilityHidden(true)
        }
    }
}

/// 2-row inline floating Liquid Glass voice dictation bar matching Board 044 & Board 159:
/// - Row 1: Streaming transcript (`confirmedText` in primary ink + `tentativeText` in secondary ink).
/// - Row 2: `40pt ×` cancel circle | `PocketIonVoiceWaveformStrip` | monospaced elapsed time (`0:07`) | `40pt` inverted stop-to-edit circle.
/// - Voice NEVER auto-sends: stopping returns editable text into the composer (Board 159).
public struct PocketIonVoiceDictationBar: View {
    public var confirmedText: String
    public var tentativeText: String
    public var placeholderText: String
    public var samples: [CGFloat]
    public var elapsedText: String
    public var cancelAccessibilityLabel: String
    public var stopAccessibilityLabel: String
    public var onCancel: () -> Void
    public var onStopToEdit: () -> Void

    public init(
        confirmedText: String,
        tentativeText: String = "",
        placeholderText: String = "Listening…",
        samples: [CGFloat],
        elapsedText: String,
        cancelAccessibilityLabel: String = "Cancel dictation",
        stopAccessibilityLabel: String = "Stop recording and edit",
        onCancel: @escaping () -> Void,
        onStopToEdit: @escaping () -> Void
    ) {
        self.confirmedText = confirmedText
        self.tentativeText = tentativeText
        self.placeholderText = placeholderText
        self.samples = samples
        self.elapsedText = elapsedText
        self.cancelAccessibilityLabel = cancelAccessibilityLabel
        self.stopAccessibilityLabel = stopAccessibilityLabel
        self.onCancel = onCancel
        self.onStopToEdit = onStopToEdit
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonRadii.floatingTabBar, style: .continuous)

        VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            transcriptView
                .padding(.horizontal, PocketIonSpacing.s6)
                .lineLimit(3)

            HStack(spacing: PocketIonSpacing.s10) {
                PocketIonSheetNestedIconButton(
                    systemImage: "xmark",
                    diameter: 40,
                    iconSize: 15,
                    iconWeight: .bold,
                    accessibilityLabel: cancelAccessibilityLabel,
                    accessibilityIdentifier: "btn-voice-cancel",
                    action: onCancel
                )

                PocketIonVoiceWaveformStrip(samples: samples, barHeight: 28)

                Text(elapsedText)
                    .pocketIonFont(.monoSmall, maxPointSize: 14)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .monospacedDigit()
                    .fixedSize()

                PocketIonComposerActionButton(
                    mode: .voiceStop,
                    isExpanded: false,
                    accessibilityLabel: stopAccessibilityLabel,
                    accessibilityIdentifier: "btn-voice-stop-to-edit",
                    action: onStopToEdit
                )
            }
        }
        .padding(.horizontal, PocketIonSpacing.s10)
        .padding(.vertical, PocketIonSpacing.s10)
        .antigravityLiquidGlass(in: shape, isInteractive: false)
    }

    @ViewBuilder
    private var transcriptView: some View {
        if confirmedText.isEmpty && tentativeText.isEmpty {
            Text(placeholderText)
                .pocketIonFont(.subhead, maxPointSize: 19)
                .foregroundStyle(AntigravityTheme.inkMuted)
        } else {
            let confirmedSegment = Text(confirmedText)
                .font(PocketIonTypography.Style.subhead.fixedFont)
                .foregroundStyle(AntigravityTheme.inkReading)
            let trailing = confirmedText.isEmpty || tentativeText.isEmpty ? tentativeText : " " + tentativeText
            let tentativeSegment = Text(trailing)
                .font(PocketIonTypography.Style.subhead.fixedFont)
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Text("\(confirmedSegment)\(tentativeSegment)")
        }
    }
}
