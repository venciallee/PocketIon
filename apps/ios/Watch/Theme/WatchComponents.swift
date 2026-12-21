import SwiftUI
import AntigravityData

// MARK: - Ambient OLED Watch Backdrop (`144`–`152`)

/// Signature v2 Watch OLED canvas (`radial-gradient(120% 70% at 50% 0%, #1E2433 0%, #0B0D12 55%, #000 100%)`).
/// Keeps the lower half pure `#000000` OLED black for seamless bezel blending and power efficiency.
public struct WatchBackdropView: View {
    public init() {}

    public var body: some View {
        ZStack {
            WatchTheme.canvas
            RadialGradient(
                gradient: Gradient(stops: [
                    .init(color: WatchTheme.backdropTop, location: 0.0),
                    .init(color: WatchTheme.backdropMid, location: 0.55),
                    .init(color: WatchTheme.canvas, location: 1.0)
                ]),
                center: UnitPoint(x: 0.5, y: 0.0),
                startRadius: 0,
                endRadius: WatchMetrics.baselineHeight * 0.72
            )
        }
        .ignoresSafeArea()
    }
}

public extension View {
    /// Applies the canonical v2 ambient obsidian OLED backdrop behind any Watch screen.
    func watchBackdrop() -> some View {
        background(WatchBackdropView())
    }
}

// MARK: - Tactile Press Button Style (`160`)

/// Lightweight crown-friendly tactile press style with spring scale feedback (Reduce Motion safe).
public struct WatchTactileButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public var pressedScale: CGFloat

    public init(pressedScale: CGFloat = WatchMotion.pressScale) {
        self.pressedScale = pressedScale
    }

    public func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed && !reduceMotion ? pressedScale : 1.0)
            .opacity(configuration.isPressed ? 0.88 : 1.0)
            .animation(
                WatchMotion.adaptive(WatchMotion.pressSpring, reduceMotion: reduceMotion),
                value: configuration.isPressed
            )
    }
}

// MARK: - Liquid Glass Top Chrome Surfaces (`002`, `144`–`151`)

/// Translucent crystal capsule background matching v2 dark glass controls (zero offscreen shadows).
public struct WatchGlassCapsuleBackground: View {
    public init() {}

    public var body: some View {
        Capsule()
            .fill(
                LinearGradient(
                    colors: [WatchTheme.glassTop, WatchTheme.glassBottom],
                    startPoint: .top,
                    endPoint: .bottom
                )
            )
            .overlay(
                Capsule()
                    .strokeBorder(WatchTheme.glassBorder, lineWidth: 1)
            )
            .overlay(
                Capsule()
                    .trim(from: 0.54, to: 0.96)
                    .stroke(WatchTheme.glassSpecular, lineWidth: 0.75)
                    .padding(0.75)
            )
    }
}

/// Translucent crystal circular button (`32×32pt` default) used for Watch Back (`<`) and Mic actions (`144`–`151`).
public struct WatchGlassCircleButton: View {
    public let systemName: String
    public var foreground: Color
    public var diameter: CGFloat
    public var iconSize: CGFloat
    public var iconWeight: Font.Weight
    public var accessibilityLabelText: String?
    public var accessibilityId: String?
    public var action: () -> Void

    public init(
        systemName: String,
        foreground: Color = WatchTheme.v2InkPrimary,
        diameter: CGFloat = WatchMetrics.glassCircleDiameter,
        iconSize: CGFloat = WatchMetrics.glassCircleIconSize,
        iconWeight: Font.Weight = .semibold,
        accessibilityLabel: String? = nil,
        accessibilityId: String? = nil,
        action: @escaping () -> Void
    ) {
        self.systemName = systemName
        self.foreground = foreground
        self.diameter = diameter
        self.iconSize = iconSize
        self.iconWeight = iconWeight
        self.accessibilityLabelText = accessibilityLabel
        self.accessibilityId = accessibilityId
        self.action = action
    }

    public var body: some View {
        Button {
            WatchHaptics.click()
            action()
        } label: {
            Image(systemName: systemName)
                .font(.system(size: iconSize, weight: iconWeight))
                .foregroundStyle(foreground)
                .frame(width: diameter, height: diameter)
                .background(WatchGlassCapsuleBackground())
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityLabel(accessibilityLabelText ?? systemName)
        .accessibilityIdentifier(accessibilityId ?? systemName)
    }
}

/// Translucent crystal capsule pill button (`30pt` high) with optional leading status dot (`144`).
public struct WatchGlassPillButton: View {
    public let title: String
    public var dotColor: Color?
    public var accessibilityId: String?
    public var action: () -> Void

    public init(
        title: String,
        dotColor: Color? = nil,
        accessibilityId: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.dotColor = dotColor
        self.accessibilityId = accessibilityId
        self.action = action
    }

    public var body: some View {
        Button {
            WatchHaptics.click()
            action()
        } label: {
            HStack(spacing: WatchMetrics.glassPillSpacing) {
                if let dotColor {
                    Circle()
                        .fill(dotColor)
                        .frame(width: WatchMetrics.glassPillDotSize, height: WatchMetrics.glassPillDotSize)
                }
                Text(title)
                    .font(WatchTypography.glassPill)
                    .foregroundStyle(WatchTheme.v2InkPrimary)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            .padding(.horizontal, WatchMetrics.glassPillHorizontalPadding)
            .frame(height: WatchMetrics.glassPillHeight)
            .background(WatchGlassCapsuleBackground())
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier(accessibilityId ?? title)
    }
}

/// Standardized v2 top chrome bar (`height: 32pt`) supporting leading control, optional title, and trailing slot.
public struct WatchTopChromeBar<Leading: View, Trailing: View>: View {
    public var title: String?
    public var topInset: CGFloat
    public var horizontalInset: CGFloat
    @ViewBuilder public var leading: () -> Leading
    @ViewBuilder public var trailing: () -> Trailing

    public init(
        title: String? = nil,
        topInset: CGFloat = WatchMetrics.topSafeInsetCompact,
        horizontalInset: CGFloat = WatchMetrics.chromeHorizontalInset,
        @ViewBuilder leading: @escaping () -> Leading,
        @ViewBuilder trailing: @escaping () -> Trailing
    ) {
        self.title = title
        self.topInset = topInset
        self.horizontalInset = horizontalInset
        self.leading = leading
        self.trailing = trailing
    }

    public var body: some View {
        HStack(spacing: 0) {
            leading()
            if let title {
                Text(title)
                    .font(WatchTypography.navTitle)
                    .foregroundStyle(WatchTheme.v2InkPrimary)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .padding(.leading, WatchMetrics.navTitleLeadingGap)
            }
            Spacer(minLength: WatchMetrics.listStackGap)
            trailing()
        }
        .frame(height: WatchMetrics.topBarHeight)
        .padding(.horizontal, horizontalInset)
        .padding(.top, topInset)
    }
}

public extension WatchTopChromeBar where Trailing == EmptyView {
    init(
        title: String? = nil,
        topInset: CGFloat = WatchMetrics.topSafeInsetCompact,
        horizontalInset: CGFloat = WatchMetrics.chromeHorizontalInset,
        @ViewBuilder leading: @escaping () -> Leading
    ) {
        self.init(
            title: title,
            topInset: topInset,
            horizontalInset: horizontalInset,
            leading: leading,
            trailing: { EmptyView() }
        )
    }
}

// MARK: - Closed 7-Slot Tinted Capsule Icon Badge (`002`, `145`, `146`, `149`)

/// Capsule icon badge size presets for Apple Watch (`30×26` standard list row, `26×22` compact inline card).
public enum WatchIconBadgeSize: Sendable {
    case standard
    case compact

    public var width: CGFloat {
        switch self {
        case .standard: return WatchMetrics.badgeStandardWidth
        case .compact: return WatchMetrics.badgeCompactWidth
        }
    }

    public var height: CGFloat {
        switch self {
        case .standard: return WatchMetrics.badgeStandardHeight
        case .compact: return WatchMetrics.badgeCompactHeight
        }
    }

    public var iconSize: CGFloat {
        switch self {
        case .standard: return WatchMetrics.badgeStandardIconSize
        case .compact: return WatchMetrics.badgeCompactIconSize
        }
    }
}

/// Tinted translucent capsule icon carrier drawing strictly from the 7-slot `WatchIconTone` system.
public struct WatchIconBadge<Glyph: View>: View {
    public let tone: WatchIconTone
    public var size: WatchIconBadgeSize
    @ViewBuilder public var glyph: () -> Glyph

    public init(
        tone: WatchIconTone,
        size: WatchIconBadgeSize = .standard,
        @ViewBuilder glyph: @escaping () -> Glyph
    ) {
        self.tone = tone
        self.size = size
        self.glyph = glyph
    }

    public var body: some View {
        ZStack {
            Capsule()
                .fill(
                    LinearGradient(
                        colors: [tone.badgeGradientTop, tone.badgeGradientBottom],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                )
            Capsule()
                .strokeBorder(tone.badgeBorderColor, lineWidth: 1)
            Capsule()
                .trim(from: 0.56, to: 0.94)
                .stroke(Color.white.opacity(WatchTheme.badgeSpecularOpacity), lineWidth: 0.75)
                .padding(0.75)
            glyph()
                .foregroundStyle(tone.glyphColor)
        }
        .frame(width: size.width, height: size.height)
    }
}

public struct WatchSymbolGlyph: View {
    public let systemName: String
    public let size: CGFloat
    public let weight: Font.Weight

    public init(systemName: String, size: CGFloat, weight: Font.Weight = .semibold) {
        self.systemName = systemName
        self.size = size
        self.weight = weight
    }

    public var body: some View {
        Image(systemName: systemName)
            .font(.system(size: size, weight: weight))
    }
}

public extension WatchIconBadge where Glyph == WatchSymbolGlyph {
    init(
        systemName: String,
        tone: WatchIconTone,
        size: WatchIconBadgeSize = .standard,
        weight: Font.Weight = .semibold
    ) {
        self.init(tone: tone, size: size) {
            WatchSymbolGlyph(systemName: systemName, size: size.iconSize, weight: weight)
        }
    }
}

// MARK: - Canonical Open-Ring + Prompt Brand Mark & Session Status (`003`, `144`, `146`, `147`)

/// Visual status mode for `WatchPocketIonMark` across session rows (`144`), chat header (`146`),
/// complications (`003`), and notification headers (`147`, `148`).
public enum WatchMarkVariant: Equatable, Sendable {
    /// White open ring + prompt + amber dot with `#000` knockout stroke nested inside the ring gap (`144`).
    case waitingApproval
    /// White open ring + prompt; gently breathes when `isAnimated` is true (`144`).
    case running(isAnimated: Bool = true)
    /// Emerald open ring + white prompt (`144`).
    case done
    /// Coral open ring + white prompt + coral dot in gap.
    case error
    /// Muted open ring + secondary prompt.
    case idle
    /// Static grey open ring + grey prompt for cached/offline rows, optionally preserving the amber approval dot.
    case cached(hasPendingApproval: Bool = false)
    /// Monochrome open ring + prompt in a custom tint (`003` app icon tile & empty state).
    case brandOnly(tint: Color = WatchTheme.v2InkPrimary)
    /// Open ring only (no inner prompt), used next to `4/7` step indicator in `146`.
    case openRingOnly(tint: Color = WatchTheme.v2InkGlyph)
}

/// Pure-vector PocketIon open-ring + prompt mark sampled 1:1 from `003` & `144` (`viewBox="0 0 24 24"`).
/// Renders the exact 305° open ring with top-right gap, `>_` prompt, and optional status dot in the gap.
public struct WatchPocketIonMark: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public let variant: WatchMarkVariant
    public var size: CGFloat
    public var strokeWidth: CGFloat?

    public init(
        variant: WatchMarkVariant,
        size: CGFloat = WatchMetrics.markListSize,
        strokeWidth: CGFloat? = nil
    ) {
        self.variant = variant
        self.size = size
        self.strokeWidth = strokeWidth
    }

    private var resolvedStrokeWidth: CGFloat {
        strokeWidth ?? max(1.3, size * WatchMetrics.markStrokeRatio)
    }

    private var ringColor: Color {
        switch variant {
        case .waitingApproval, .running:
            return WatchTheme.v2InkGlyph
        case .done:
            return WatchTheme.slotEmerald
        case .error:
            return WatchTheme.slotCoralGlyph
        case .idle, .cached:
            return WatchTheme.v2InkMuted
        case .brandOnly(let tint), .openRingOnly(let tint):
            return tint
        }
    }

    private var promptColor: Color {
        switch variant {
        case .waitingApproval, .running, .done, .error:
            return WatchTheme.v2InkGlyph
        case .idle:
            return WatchTheme.v2InkBody
        case .cached:
            return WatchTheme.v2InkMuted
        case .brandOnly(let tint):
            return tint
        case .openRingOnly:
            return .clear
        }
    }

    private var showsPrompt: Bool {
        if case .openRingOnly = variant { return false }
        return true
    }

    private var gapDotColor: Color? {
        switch variant {
        case .waitingApproval:
            return WatchTheme.slotAmber
        case .cached(let hasPendingApproval):
            return hasPendingApproval ? WatchTheme.slotAmber : nil
        case .error:
            return WatchTheme.slotCoralGlyph
        default:
            return nil
        }
    }

    public var body: some View {
        switch variant {
        case .running(let isAnimated) where isAnimated:
            TimelineView(.periodic(from: .now, by: reduceMotion ? 0.12 : 1.0 / 24.0)) { context in
                let t = context.date.timeIntervalSinceReferenceDate
                let pulse = 0.72 + 0.28 * ((sin(t * 2.0 * .pi / WatchMotion.stepSegmentPulseDuration) + 1.0) * 0.5)
                markCanvas(ringOpacity: pulse)
            }
        default:
            markCanvas(ringOpacity: 1.0)
        }
    }

    private func markCanvas(ringOpacity: Double) -> some View {
        let scale = size / 24.0
        let lw = resolvedStrokeWidth

        return ZStack {
            // Open ring: center (12, 12), r = 8.2, clockwise from -25° to 280° (gap centered at -52.5°).
            Path { path in
                path.addArc(
                    center: CGPoint(x: 12 * scale, y: 12 * scale),
                    radius: 8.2 * scale,
                    startAngle: .degrees(-25.0),
                    endAngle: .degrees(280.0),
                    clockwise: false
                )
            }
            .stroke(
                ringColor.opacity(ringOpacity),
                style: StrokeStyle(lineWidth: lw, lineCap: .round, lineJoin: .round)
            )

            if showsPrompt {
                // Prompt chevron `>`: M 8.7 9.5 L 11.2 12 L 8.7 14.5
                Path { path in
                    path.move(to: CGPoint(x: 8.7 * scale, y: 9.5 * scale))
                    path.addLine(to: CGPoint(x: 11.2 * scale, y: 12.0 * scale))
                    path.addLine(to: CGPoint(x: 8.7 * scale, y: 14.5 * scale))
                }
                .stroke(
                    promptColor,
                    style: StrokeStyle(lineWidth: lw, lineCap: .round, lineJoin: .round)
                )

                // Prompt underscore `_`: M 12.6 14.7 H 15.6
                Path { path in
                    path.move(to: CGPoint(x: 12.6 * scale, y: 14.7 * scale))
                    path.addLine(to: CGPoint(x: 15.6 * scale, y: 14.7 * scale))
                }
                .stroke(
                    promptColor,
                    style: StrokeStyle(lineWidth: lw, lineCap: .round, lineJoin: .round)
                )
            }

            if let dotColor = gapDotColor {
                let dotCenter = CGPoint(x: 17.05 * scale, y: 5.54 * scale)
                let dotDiameter = 3.8 * scale
                let knockoutWidth = max(0.8, 1.2 * scale)
                Circle()
                    .fill(dotColor)
                    .frame(width: dotDiameter, height: dotDiameter)
                    .overlay(
                        Circle()
                            .stroke(WatchTheme.canvas, lineWidth: knockoutWidth)
                    )
                    .position(dotCenter)
            }
        }
        .frame(width: size, height: size)
    }
}

/// Compact dark obsidian PocketIon app icon badge (`20×20pt`, `r6` default) delegating to the
/// canonical SSOT `AntigravityBrandVectorBadge` (`003`, `147`, `148`).
public struct WatchAppIconTile: View {
    public var size: CGFloat
    public var cornerRadius: CGFloat?

    public init(
        size: CGFloat = WatchMetrics.appIconTileSize,
        cornerRadius: CGFloat? = nil
    ) {
        self.size = size
        self.cornerRadius = cornerRadius
    }

    private var resolvedRadius: CGFloat {
        cornerRadius ?? (size * (WatchMetrics.appIconTileCornerRadius / WatchMetrics.appIconTileSize))
    }

    public var body: some View {
        AntigravityBrandVectorBadge(size: size, cornerRadius: resolvedRadius)
    }
}

// MARK: - Progress Ring (`154_Loading`, `146`)

/// OLED-safe determinate or indeterminate progress ring consuming `WatchMotion` timing tokens.
public struct WatchProgressRing: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public var progress: Double?
    public var size: CGFloat
    public var lineWidth: CGFloat
    public var tint: Color
    public var trackColor: Color
    public var isAnimated: Bool

    public init(
        progress: Double? = nil,
        size: CGFloat = WatchMetrics.markHeaderRingSize,
        lineWidth: CGFloat = 2.0,
        tint: Color = WatchTheme.v2InkGlyph,
        trackColor: Color = WatchTheme.v2RingTrack,
        isAnimated: Bool = true
    ) {
        self.progress = progress
        self.size = size
        self.lineWidth = lineWidth
        self.tint = tint
        self.trackColor = trackColor
        self.isAnimated = isAnimated
    }

    public var body: some View {
        if let progress {
            let clamped = min(max(progress, 0.0), 1.0)
            ZStack {
                Circle()
                    .stroke(trackColor, lineWidth: lineWidth)
                Circle()
                    .trim(from: 0.0, to: max(0.06, clamped))
                    .stroke(
                        tint,
                        style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                    )
                    .rotationEffect(.degrees(-90))
                    .animation(
                        WatchMotion.adaptive(.easeOut(duration: WatchMotion.doneCheckDrawDuration), reduceMotion: reduceMotion),
                        value: clamped
                    )
            }
            .frame(width: size, height: size)
        } else {
            WatchRunningArcView(
                size: size,
                lineWidth: lineWidth,
                isAnimated: isAnimated,
                tint: tint,
                trackColor: trackColor
            )
        }
    }
}

// MARK: - Translucent OLED Platter Card & Command Code Well (`144`–`151`)

/// Pure OLED dark translucent card container (`rgba(255,255,255,0.11)`, continuous corners).
public struct WatchPlatterCard<Content: View>: View {
    public var cornerRadius: CGFloat
    public var fill: Color
    public var horizontalPadding: CGFloat
    public var verticalPadding: CGFloat
    public var minHeight: CGFloat?
    @ViewBuilder public var content: () -> Content

    public init(
        cornerRadius: CGFloat = WatchMetrics.contentCardCornerRadius,
        fill: Color = WatchTheme.platterFill,
        horizontalPadding: CGFloat = WatchMetrics.inlineCardHorizontalPadding,
        verticalPadding: CGFloat = WatchMetrics.inlineCardVerticalPadding,
        minHeight: CGFloat? = nil,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.cornerRadius = cornerRadius
        self.fill = fill
        self.horizontalPadding = horizontalPadding
        self.verticalPadding = verticalPadding
        self.minHeight = minHeight
        self.content = content
    }

    public var body: some View {
        content()
            .padding(.horizontal, horizontalPadding)
            .padding(.vertical, verticalPadding)
            .frame(maxWidth: .infinity, minHeight: minHeight, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(fill)
            )
    }
}

/// Monospaced command preview block (`rgba(255,255,255,0.08)`, `r10`) for approval screens (`147`, `148`).
public struct WatchCodeWell: View {
    public let text: String
    public var lineLimit: Int?
    public var accessibilityId: String?

    public init(
        _ text: String,
        lineLimit: Int? = 3,
        accessibilityId: String? = nil
    ) {
        self.text = text
        self.lineLimit = lineLimit
        self.accessibilityId = accessibilityId
    }

    public var body: some View {
        Text(text)
            .font(WatchTypography.monoCommand)
            .foregroundStyle(WatchTheme.v2InkBody)
            .lineSpacing(WatchTypography.codeLineSpacing)
            .lineLimit(lineLimit)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, WatchMetrics.codeWellHorizontalPadding)
            .padding(.vertical, WatchMetrics.codeWellVerticalPadding)
            .background(
                RoundedRectangle(cornerRadius: WatchMetrics.codeWellCornerRadius, style: .continuous)
                    .fill(WatchTheme.platterFillSubtle)
            )
            .accessibilityIdentifier(accessibilityId ?? "watch.codeWell")
    }
}

// MARK: - Status Pill, File Letter Badge & Diff Stats (`144`, `150`, `151`)

/// Compact tinted capsule status pill drawing strictly from the closed 7-slot `WatchIconTone` palette.
public struct WatchStatusPill: View {
    public let text: String
    public var tone: WatchIconTone
    public var systemName: String?
    public var showsDot: Bool
    public var accessibilityId: String?

    public init(
        _ text: String,
        tone: WatchIconTone = .neutral,
        systemName: String? = nil,
        showsDot: Bool = false,
        accessibilityId: String? = nil
    ) {
        self.text = text
        self.tone = tone
        self.systemName = systemName
        self.showsDot = showsDot
        self.accessibilityId = accessibilityId
    }

    public var body: some View {
        HStack(spacing: 5) {
            if showsDot {
                Circle()
                    .fill(tone.glyphColor)
                    .frame(width: WatchMetrics.worthALookDotSize, height: WatchMetrics.worthALookDotSize)
            } else if let systemName {
                Image(systemName: systemName)
                    .font(.system(size: 10.5, weight: .semibold))
                    .foregroundStyle(tone.glyphColor)
            }
            Text(text)
                .font(WatchTypography.metaCompact)
                .fontWeight(.semibold)
                .foregroundStyle(tone.glyphColor)
                .lineLimit(1)
        }
        .padding(.horizontal, 9)
        .padding(.vertical, 4)
        .background(
            Capsule()
                .fill(tone.pillFillColor)
                .overlay(
                    Capsule()
                        .strokeBorder(tone.badgeBorderColor, lineWidth: 0.75)
                )
        )
        .accessibilityIdentifier(accessibilityId ?? "watch.statusPill.\(text)")
    }
}

/// Circular `18×18pt` file-change status badge (`A`/`M`/`D`/`R`) matching Board `150`.
public struct WatchFileChangeBadge: View {
    public let status: WatchFileStatusLetter

    public init(status: WatchFileStatusLetter) {
        self.status = status
    }

    private var tone: WatchIconTone {
        switch status {
        case .added: return .emerald
        case .modified: return .ionBlue
        case .deleted: return .coral
        case .renamed: return .violet
        }
    }

    public var body: some View {
        Text(status.rawValue)
            .font(WatchTypography.fileLetter)
            .foregroundStyle(tone.glyphColor)
            .frame(width: WatchMetrics.fileLetterDiameter, height: WatchMetrics.fileLetterDiameter)
            .background(Circle().fill(tone.pillFillColor))
            .accessibilityLabel(status.rawValue)
    }
}

/// Monospaced `+additions −deletions` stats label matching Boards `150` & `151`.
public struct WatchDiffStatsLabel: View {
    public let additions: Int
    public let deletions: Int
    public var font: Font

    public init(
        additions: Int,
        deletions: Int,
        font: Font = WatchTypography.monoStats
    ) {
        self.additions = additions
        self.deletions = deletions
        self.font = font
    }

    public var body: some View {
        (
            Text("+\(additions)")
                .foregroundStyle(WatchTheme.slotEmerald)
            + Text(" ")
                .foregroundStyle(WatchTheme.v2InkSecondary)
            + Text("\u{2212}\(deletions)")
                .foregroundStyle(WatchTheme.slotCoralGlyph)
        )
        .font(font)
        .lineLimit(1)
    }
}

// MARK: - Primary White Capsule CTA & Secondary Inline Actions (`146`–`151`)

/// High-contrast white capsule primary button (`40pt` tall, `#F4F5F6` fill / `#08090A` ink) matching Boards `146`–`151`.
public struct WatchPrimaryCTAButton: View {
    public let title: String
    public var systemName: String?
    public var height: CGFloat
    public var isConfirmed: Bool
    public var isEnabled: Bool
    public var enableDoubleTap: Bool
    public var accessibilityId: String?
    public var action: () -> Void

    public init(
        _ title: String,
        systemName: String? = nil,
        height: CGFloat = WatchMetrics.primaryCTAHeight,
        isConfirmed: Bool = false,
        isEnabled: Bool = true,
        enableDoubleTap: Bool = true,
        accessibilityId: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.systemName = systemName
        self.height = height
        self.isConfirmed = isConfirmed
        self.isEnabled = isEnabled
        self.enableDoubleTap = enableDoubleTap
        self.accessibilityId = accessibilityId
        self.action = action
    }

    public var body: some View {
        Button {
            guard isEnabled else { return }
            WatchHaptics.click()
            action()
        } label: {
            HStack(spacing: WatchMetrics.listStackGap) {
                if isConfirmed {
                    Image(systemName: "checkmark")
                        .font(.system(size: WatchMetrics.primaryCTAIconSize, weight: .bold))
                } else if let systemName {
                    Image(systemName: systemName)
                        .font(.system(size: WatchMetrics.primaryCTAIconSize, weight: .semibold))
                }
                Text(title)
                    .font(WatchTypography.cta)
                    .lineLimit(1)
            }
            .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
            .frame(maxWidth: .infinity)
            .frame(height: height)
            .background(
                Capsule()
                    .fill(isConfirmed ? WatchTheme.slotEmerald : WatchTheme.v2InkPrimary)
                    .opacity(isEnabled ? 1.0 : 0.45)
            )
        }
        .buttonStyle(WatchTactileButtonStyle())
        .disabled(!isEnabled)
        .watchPrimaryDoubleTap(enabled: enableDoubleTap && isEnabled && !isConfirmed)
        .accessibilityIdentifier(accessibilityId ?? title)
    }
}

/// Compact secondary text action (`28pt` high, `#9A9CA2`) used above the CTA dock (e.g. `Deny` / `On iPhone` on `147`, `148`).
public struct WatchSecondaryTextAction: View {
    public let title: String
    public var systemName: String?
    public var foreground: Color
    public var accessibilityId: String?
    public var action: () -> Void

    public init(
        _ title: String,
        systemName: String? = nil,
        foreground: Color = WatchTheme.v2InkSecondary,
        accessibilityId: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.systemName = systemName
        self.foreground = foreground
        self.accessibilityId = accessibilityId
        self.action = action
    }

    public var body: some View {
        Button {
            WatchHaptics.click()
            action()
        } label: {
            HStack(spacing: 4) {
                if let systemName {
                    Image(systemName: systemName)
                        .font(.system(size: 12.5, weight: .semibold))
                }
                Text(title)
                    .font(WatchTypography.secondaryAction)
                    .lineLimit(1)
            }
            .foregroundStyle(foreground)
            .padding(.horizontal, WatchMetrics.secondaryTextButtonPaddingH)
            .frame(height: WatchMetrics.secondaryTextButtonHeight)
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier(accessibilityId ?? title)
    }
}

// MARK: - Hold-to-Confirm Reusable Capsule Primitive (`147` Idle & `148` Holding)

/// Hold-to-Approve capsule CTA matching Boards `147` (idle white capsule) & `148` (holding with left-to-right
/// `#6FD8A6` emerald progress sweep behind `#08090A` ink).
///
/// Supports:
/// - Smooth press-and-hold fill (`holdDuration`, default `0.85s`) with haptic start/midpoint/success feedback.
/// - Immediate spring-back cancellation when released before 100%.
/// - Accessible Double Tap (`handGestureShortcut(.primaryAction)`) & `allowsTapCompletion` for verification/VoiceOver.
/// - Deterministic `previewProgress` (`0.0...1.0`) for static scene snapshots (e.g. `0.58` matching Board `148`).
public struct WatchHoldToConfirmButton: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public let title: String
    public var systemName: String
    public var holdDuration: TimeInterval
    public var isEnabled: Bool
    public var allowsTapCompletion: Bool
    public var previewProgress: Double?
    public var accessibilityId: String?
    public var onConfirm: () -> Void

    @State private var holdProgress: Double = 0
    @State private var isPressing: Bool = false
    @State private var didFireMidpointHaptic: Bool = false
    @State private var holdTask: Task<Void, Never>?

    public init(
        _ title: String = "Hold to allow",
        systemName: String = "checkmark",
        holdDuration: TimeInterval = WatchMetrics.holdConfirmDuration,
        isEnabled: Bool = true,
        allowsTapCompletion: Bool = false,
        previewProgress: Double? = nil,
        accessibilityId: String? = nil,
        onConfirm: @escaping () -> Void
    ) {
        self.title = title
        self.systemName = systemName
        self.holdDuration = max(0.25, holdDuration)
        self.isEnabled = isEnabled
        self.allowsTapCompletion = allowsTapCompletion
        self.previewProgress = previewProgress
        self.accessibilityId = accessibilityId
        self.onConfirm = onConfirm
    }

    private var displayedProgress: Double {
        min(max(previewProgress ?? holdProgress, 0.0), 1.0)
    }

    public var body: some View {
        Button {
            guard isEnabled else { return }
            if allowsTapCompletion {
                completeConfirmation()
            }
        } label: {
            ZStack {
                Capsule()
                    .fill(WatchTheme.v2InkPrimary)

                // Left-to-right emerald progress fill (`148`: width = progress%, #6FD8A6)
                Capsule()
                    .fill(WatchTheme.slotEmerald)
                    .scaleEffect(x: displayedProgress, y: 1.0, anchor: .leading)

                HStack(spacing: 7) {
                    Image(systemName: systemName)
                        .font(.system(size: 14, weight: .bold))
                    Text(title)
                        .font(WatchTypography.cta)
                        .lineLimit(1)
                }
                .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
            }
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.primaryCTAHeight)
            .clipShape(Capsule())
            .scaleEffect(isPressing && !reduceMotion ? WatchMotion.pressScale : 1.0)
            .opacity(isEnabled ? 1.0 : 0.45)
        }
        .buttonStyle(.plain)
        .disabled(!isEnabled)
        .simultaneousGesture(holdGesture)
        .watchPrimaryDoubleTap(enabled: isEnabled)
        .accessibilityLabel(title)
        .accessibilityValue("\(Int((displayedProgress * 100).rounded()))%")
        .accessibilityIdentifier(accessibilityId ?? "watch.holdToConfirm")
        .onDisappear {
            cancelHold(animated: false)
        }
    }

    private var holdGesture: some Gesture {
        DragGesture(minimumDistance: 0)
            .onChanged { _ in
                guard isEnabled, !allowsTapCompletion, previewProgress == nil else { return }
                if !isPressing {
                    beginHold()
                }
            }
            .onEnded { _ in
                guard !allowsTapCompletion, previewProgress == nil else { return }
                if isPressing && holdProgress < 1.0 {
                    cancelHold(animated: true)
                }
            }
    }

    private func beginHold() {
        holdTask?.cancel()
        isPressing = true
        didFireMidpointHaptic = false
        WatchHaptics.start()

        let startDate = Date()
        let duration = holdDuration
        holdTask = Task { @MainActor in
            while !Task.isCancelled {
                let elapsed = Date().timeIntervalSince(startDate)
                let fraction = min(1.0, elapsed / duration)
                holdProgress = fraction
                if fraction >= 0.5 && !didFireMidpointHaptic {
                    didFireMidpointHaptic = true
                    WatchHaptics.directionUp()
                }
                if fraction >= 1.0 {
                    completeConfirmation()
                    return
                }
                try? await Task.sleep(for: .milliseconds(16))
            }
        }
    }

    private func cancelHold(animated: Bool) {
        holdTask?.cancel()
        holdTask = nil
        isPressing = false
        didFireMidpointHaptic = false
        if animated {
            withAnimation(WatchMotion.adaptive(WatchMotion.collapseSpring, reduceMotion: reduceMotion)) {
                holdProgress = 0
            }
        } else {
            holdProgress = 0
        }
    }

    private func completeConfirmation() {
        holdTask?.cancel()
        holdTask = nil
        isPressing = false
        holdProgress = 1.0
        WatchHaptics.success()
        onConfirm()
    }
}

// MARK: - Bottom Action Dock (`146`–`151`)

/// Bottom bezel dock with pure-OLED fade scrim so scrolled content clears cleanly behind primary CTAs.
public struct WatchBottomActionDock<Content: View>: View {
    public var horizontalInset: CGFloat
    public var bottomInset: CGFloat
    @ViewBuilder public var content: () -> Content

    public init(
        horizontalInset: CGFloat = WatchMetrics.chromeHorizontalInset,
        bottomInset: CGFloat = WatchMetrics.bottomBezelInset,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.horizontalInset = horizontalInset
        self.bottomInset = bottomInset
        self.content = content
    }

    public var body: some View {
        VStack(spacing: WatchMetrics.bottomActionGap) {
            content()
        }
        .padding(.horizontal, horizontalInset)
        .padding(.top, WatchMetrics.contentStackGap)
        .padding(.bottom, bottomInset)
        .background(
            LinearGradient(
                colors: [WatchTheme.canvas.opacity(0.0), WatchTheme.canvas.opacity(0.92), WatchTheme.canvas],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea(edges: .bottom)
        )
    }
}

// MARK: - Voice Waveform (`152`, `159`)

/// OLED-safe 11-bar voice waveform matching Board `152` and Motion `159` (single level bar under Reduce Motion).
public struct WatchVoiceWaveformView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public var isListening: Bool
    public var level: Double
    public var isVerificationMode: Bool

    public init(
        isListening: Bool,
        level: Double = 0.65,
        isVerificationMode: Bool = false
    ) {
        self.isListening = isListening
        self.level = level
        self.isVerificationMode = isVerificationMode
    }

    public var body: some View {
        if reduceMotion && !isVerificationMode {
            // 159 Reduce motion: single level meter instead of bouncing bars.
            ZStack(alignment: .leading) {
                Capsule()
                    .fill(WatchTheme.platterFill)
                Capsule()
                    .fill(WatchTheme.v2InkGlyph)
                    .scaleEffect(x: isListening ? max(0.12, min(1.0, level)) : 0.12, y: 1.0, anchor: .leading)
                    .animation(WatchMotion.reduceMotionCrossfade, value: level)
            }
            .frame(width: 96, height: 6)
            .frame(height: WatchMetrics.voiceWaveformHeight)
        } else if isListening && !isVerificationMode {
            TimelineView(.periodic(from: .now, by: 1.0 / WatchMotion.voiceWaveformFPS)) { context in
                let t = context.date.timeIntervalSinceReferenceDate
                barsRow(phase: t, reactive: true)
            }
        } else {
            barsRow(phase: 0, reactive: false)
        }
    }

    private func barsRow(phase: TimeInterval, reactive: Bool) -> some View {
        let baseHeights = WatchMetrics.voiceWaveformBaselineHeights
        let baseOpacities = WatchMetrics.voiceWaveformBaselineOpacities
        let clampedLevel = max(0.25, min(1.25, level))

        return HStack(spacing: WatchMetrics.voiceBarGap) {
            ForEach(0..<baseHeights.count, id: \.self) { idx in
                let h: CGFloat = {
                    if !reactive {
                        return baseHeights[idx]
                    }
                    let wave = (sin(phase * 5.2 + Double(idx) * 0.65) + 1.0) * 0.5
                    let scaled = (6.0 + (baseHeights[idx] - 6.0) * (0.45 + 0.55 * wave)) * clampedLevel
                    return min(WatchMetrics.voiceWaveformHeight, max(4.0, scaled))
                }()
                RoundedRectangle(cornerRadius: WatchMetrics.voiceBarCornerRadius, style: .continuous)
                    .fill(WatchTheme.v2InkGlyph.opacity(baseOpacities[idx]))
                    .frame(width: WatchMetrics.voiceBarWidth, height: h)
            }
        }
        .frame(height: WatchMetrics.voiceWaveformHeight)
    }
}

// MARK: - Collapsible Section Container (`157`)

/// Smooth spring expand/collapse wrapper consuming `WatchMotion.expandSpring` / `collapseSpring` (`157`).
public struct WatchCollapsibleSection<Header: View, BodyContent: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Binding public var isExpanded: Bool
    @ViewBuilder public var header: () -> Header
    @ViewBuilder public var bodyContent: () -> BodyContent

    public init(
        isExpanded: Binding<Bool>,
        @ViewBuilder header: @escaping () -> Header,
        @ViewBuilder bodyContent: @escaping () -> BodyContent
    ) {
        self._isExpanded = isExpanded
        self.header = header
        self.bodyContent = bodyContent
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: WatchMetrics.listStackGap) {
            Button {
                WatchHaptics.click()
                let next = !isExpanded
                let anim = next ? WatchMotion.expandSpring : WatchMotion.collapseSpring
                withAnimation(WatchMotion.adaptive(anim, reduceMotion: reduceMotion)) {
                    isExpanded = next
                }
            } label: {
                header()
            }
            .buttonStyle(WatchTactileButtonStyle())

            if isExpanded {
                bodyContent()
                    .transition(.opacity)
            }
        }
    }
}

// MARK: - Locked Approval Dock (`v2-watch-approve-blocked*`)

/// Locked bottom dock replacing `Hold to allow` / `Deny` when any link in `Watch <-> iPhone <-> internet <-> host`
/// is broken. Shows the concise reason above a 40pt muted locked capsule and automatically unlocks when live again.
public struct WatchLockedApprovalDock: View {
    public let linkState: WatchLinkState
    public var buttonTitle: String
    public var accessibilityId: String

    public init(
        linkState: WatchLinkState,
        buttonTitle: String = "Hold to allow",
        accessibilityId: String = "watch.approval.allow"
    ) {
        self.linkState = linkState
        self.buttonTitle = buttonTitle
        self.accessibilityId = accessibilityId
    }

    private var reasonText: String {
        linkState.approvalBlockedReason ?? "Needs iPhone to approve"
    }

    public var body: some View {
        VStack(spacing: WatchMetrics.bottomActionGap) {
            HStack(spacing: 6) {
                Image(systemName: linkState.approvalBlockedSymbolName)
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(WatchTheme.slotCoralGlyph)
                Text(reasonText)
                    .font(WatchTypography.meta)
                    .fontWeight(.semibold)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
            }
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.secondaryTextButtonHeight)
            .accessibilityIdentifier("watch.approval.blockedReason")

            HStack(spacing: 7) {
                Image(systemName: "lock.fill")
                    .font(.system(size: 12.5, weight: .semibold))
                Text(buttonTitle)
                    .font(WatchTypography.cta)
                    .lineLimit(1)
            }
            .foregroundStyle(WatchTheme.v2InkMuted)
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.primaryCTAHeight)
            .background(
                Capsule()
                    .fill(WatchTheme.platterFillSubtle)
                    .overlay(
                        Capsule()
                            .strokeBorder(WatchTheme.platterFillSubtle, lineWidth: 1)
                    )
            )
            .accessibilityLabel("\(buttonTitle), unavailable: \(reasonText)")
            .accessibilityAddTraits(.isButton)
            .accessibilityIdentifier(accessibilityId)
        }
    }
}

// MARK: - OLED Capsule Toast Banner (`PocketIonWatchApp`)

/// Floating OLED capsule toast notification with subtle hairline rim and zero offscreen blur overhead.
public struct WatchToastBanner: View {
    public let message: String
    public var showsClockIcon: Bool
    public var accessibilityId: String

    public init(
        _ message: String,
        showsClockIcon: Bool = false,
        accessibilityId: String = "watch.toast.banner"
    ) {
        self.message = message
        self.showsClockIcon = showsClockIcon
        self.accessibilityId = accessibilityId
    }

    public var body: some View {
        HStack(spacing: 6) {
            if showsClockIcon {
                Image(systemName: "clock")
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(WatchTheme.slotAmber)
            }
            Text(message)
                .font(WatchTypography.toast)
                .foregroundStyle(WatchTheme.v2InkPrimary)
                .multilineTextAlignment(.center)
                .lineLimit(2)
                .minimumScaleFactor(0.85)
        }
        .padding(.horizontal, WatchMetrics.inlineCardHorizontalPadding)
        .padding(.vertical, 6)
        .background(
            Capsule()
                .fill(WatchTheme.obsidianWell.opacity(0.96))
                .overlay(
                    Capsule()
                        .strokeBorder(WatchTheme.glassBorder, lineWidth: 1)
                )
        )
        .padding(.horizontal, WatchSpacing.mdPlus)
        .padding(.bottom, WatchMetrics.topBarTopOffset)
        // The toast floats over the bottom CTA dock; let taps reach the buttons under it.
        .allowsHitTesting(false)
        .accessibilityIdentifier(accessibilityId)
    }
}

// MARK: - Environment Handoff Bridge (`PocketIonWatchApp` -> Approval / Child Sheets)

private struct WatchOpenOnPhoneActionKey: EnvironmentKey {
    static let defaultValue: (@MainActor @Sendable () -> Void)? = nil
}

public extension EnvironmentValues {
    /// Optional iPhone Handoff action injected by `PocketIonWatchApp` so `WatchApprovalNotificationView`
    /// (`On iPhone` in Boards `147`/`148`) triggers `WatchAppStore.openOnPhone` cleanly across targets.
    var watchOpenOnPhone: (@MainActor @Sendable () -> Void)? {
        get { self[WatchOpenOnPhoneActionKey.self] }
        set { self[WatchOpenOnPhoneActionKey.self] = newValue }
    }
}
