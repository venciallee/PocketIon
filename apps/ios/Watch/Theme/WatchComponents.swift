import SwiftUI
import AntigravityData

// MARK: - Ambient OLED Watch Backdrop

/// Canonical Watch v4 OLED backdrop (`#1E2433 -> #0B0D12 -> #000000`).
public struct WatchBackdropView: View {
    public init() {}

    public var body: some View {
        ZStack {
            Color.black
            WatchTheme.backdrop
        }
        .ignoresSafeArea()
    }
}

public extension View {
    func watchBackdrop() -> some View {
        background(WatchBackdropView())
    }
}

// MARK: - Tactile Press Button Styles

/// Tactile press feedback (`pressScale = 0.965`, `leave` spring, Reduce Motion safe).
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
                WatchMotion.adaptive(WatchMotion.leave, reduceMotion: reduceMotion),
                value: configuration.isPressed
            )
    }
}

/// Platter button style transitioning fill from `platter` (11%) to `platterPressed` (16%).
public struct WatchPlatterButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public var cornerRadius: CGFloat

    public init(cornerRadius: CGFloat = WatchMetrics.platterCorner) {
        self.cornerRadius = cornerRadius
    }

    public func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(configuration.isPressed ? WatchTheme.platterPressed : WatchTheme.platter)
            )
            .scaleEffect(configuration.isPressed && !reduceMotion ? WatchMotion.pressScale : 1.0)
            .animation(
                WatchMotion.adaptive(WatchMotion.leave, reduceMotion: reduceMotion),
                value: configuration.isPressed
            )
    }
}

// MARK: - Part 1 · WatchFrame (Page Name, Pinned Control Row, Scrolling Body, Optional Bottom Dock)

/// Translucent glass capsule surface reserved for the control row and Deny.
public struct WatchGlassCapsuleBackground: View {
    public init() {}

    public var body: some View {
        Capsule()
            .fill(WatchTheme.glass)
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

/// Circular 32x32 glass control button for the pinned `WatchFrame` control row (Back, Cancel, Mic).
public struct WatchGlassCircleButton: View {
    public let systemName: String
    public var foreground: Color
    public var iconSize: CGFloat
    public var iconWeight: Font.Weight
    public var accessibilityLabelText: String?
    public var accessibilityId: String?
    public var action: () -> Void

    public init(
        systemName: String,
        foreground: Color = WatchTheme.ink,
        iconSize: CGFloat = 11,
        iconWeight: Font.Weight = .semibold,
        accessibilityLabel: String? = nil,
        accessibilityId: String? = nil,
        action: @escaping () -> Void
    ) {
        self.systemName = systemName
        self.foreground = foreground
        self.iconSize = max(12, iconSize)
        self.iconWeight = iconWeight
        self.accessibilityLabelText = accessibilityLabel
        self.accessibilityId = accessibilityId
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.system(size: iconSize, weight: iconWeight))
                .foregroundStyle(foreground)
                .frame(width: WatchMetrics.control, height: WatchMetrics.control)
                .background(WatchGlassCapsuleBackground())
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityLabel(accessibilityLabelText ?? systemName)
        .accessibilityIdentifier(accessibilityId ?? systemName)
    }
}

/// Canonical Watch v4 page frame used by EVERY Watch screen:
/// - Clock band page name at `x = wordEdge (16)`, `y = 18`, `glance` semibold, `soft`, at most 112 wide (clears system clock).
/// - Pinned control row at `y = 40`, `height = 32`, `shapeEdge = 10` horizontal inset, OUTSIDE `ScrollView`.
/// - Scrollable content starting at `y = 88` (`40 + 32 + 16`), scrolling UNDER the control row with a smooth fade.
/// - Optional pinned bottom dock.
public struct WatchFrame<LeftControl: View, RightControl: View, BodyContent: View, BottomDock: View>: View {
    public let title: String
    public var titleAccessibilityId: String
    public var hasBottomDock: Bool
    public var bottomDockClearance: CGFloat?
    public var scrollable: Bool
    public var usesFullWidthControlRow: Bool
    public var scrollBehavior: WatchScrollBehavior?
    @ViewBuilder public var leftControl: () -> LeftControl
    @ViewBuilder public var rightControl: () -> RightControl
    @ViewBuilder public var bodyContent: () -> BodyContent
    @ViewBuilder public var bottomDock: () -> BottomDock

    public init(
        title: String,
        titleAccessibilityId: String = "watch.frame.pageTitle",
        hasBottomDock: Bool = false,
        bottomDockClearance: CGFloat? = nil,
        scrollable: Bool = true,
        usesFullWidthControlRow: Bool = false,
        scrollBehavior: WatchScrollBehavior? = nil,
        @ViewBuilder leftControl: @escaping () -> LeftControl,
        @ViewBuilder rightControl: @escaping () -> RightControl,
        @ViewBuilder bodyContent: @escaping () -> BodyContent,
        @ViewBuilder bottomDock: @escaping () -> BottomDock
    ) {
        self.title = title
        self.titleAccessibilityId = titleAccessibilityId
        self.hasBottomDock = hasBottomDock
        self.bottomDockClearance = bottomDockClearance
        self.scrollable = scrollable
        self.usesFullWidthControlRow = usesFullWidthControlRow
        self.scrollBehavior = scrollBehavior
        self.leftControl = leftControl
        self.rightControl = rightControl
        self.bodyContent = bodyContent
        self.bottomDock = bottomDock
    }

    private var scrollBottomClearance: CGFloat {
        if let bottomDockClearance {
            return bottomDockClearance
        }
        return hasBottomDock ? (WatchMetrics.button + WatchMetrics.padding * 2 + WatchMetrics.sibling) : WatchMetrics.group
    }

    public var body: some View {
        ZStack(alignment: .top) {
            if scrollable {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        bodyContent()
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("watch.frame.body")
                    .padding(.top, WatchMetrics.contentStartY)
                    .padding(.bottom, scrollBottomClearance)
                    .coordinateSpace(.named(WatchScrollBehavior.contentSpace))
                }
                .contentMargins(.vertical, 0, for: .scrollContent)
                .modifier(WatchScrollBehaviorModifier(behavior: scrollBehavior))

                // Static top backdrop scrim: achieves the identical smooth fade under the pinned
                // control row without forcing an offscreen `.mask` compositing pass on the entire
                // `ScrollView` whenever rows scroll or animate.
                WatchBackdropView()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .mask(
                        VStack(spacing: 0) {
                            Color.black
                                .frame(height: WatchMetrics.controlRowY + WatchMetrics.control - WatchMetrics.pair)
                            LinearGradient(
                                colors: [.black, .clear],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                            .frame(height: WatchMetrics.group + WatchMetrics.pair)
                            Color.clear
                        }
                        .ignoresSafeArea()
                    )
                    .frame(height: WatchMetrics.contentStartY, alignment: .top)
                    .clipped()
                    .allowsHitTesting(false)
            } else {
                VStack(alignment: .leading, spacing: 0) {
                    bodyContent()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("watch.frame.body")
                .padding(.top, WatchMetrics.contentStartY)
                .padding(.bottom, hasBottomDock ? scrollBottomClearance : 0)
            }

            // Clock-band page name (left of system clock)
            HStack {
                Text(title)
                    .watchFont(.glance, weight: .semibold)
                    .foregroundStyle(WatchTheme.soft)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .frame(maxWidth: WatchMetrics.pageNameMaxWidth, alignment: .leading)
                    .accessibilityIdentifier(titleAccessibilityId)
                Spacer(minLength: 0)
            }
            .padding(.leading, WatchMetrics.wordEdge)
            .padding(.top, WatchMetrics.clockBandY)
            .allowsHitTesting(false)

            // Pinned control row (OUTSIDE ScrollView)
            Group {
                if usesFullWidthControlRow {
                    leftControl()
                        .frame(maxWidth: .infinity, alignment: .leading)
                } else {
                    // A pill takes the rest of the row; a circle stands at its end.
                    HStack(spacing: WatchMetrics.sibling) {
                        leftControl()
                        rightControl()
                            .frame(maxWidth: .infinity, alignment: .trailing)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .frame(height: WatchMetrics.control)
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("watch.frame.controlRow")
            .padding(.top, WatchMetrics.controlRowY)

            if hasBottomDock {
                VStack(spacing: 0) {
                    Spacer(minLength: 0)
                    WatchBottomActionDock {
                        bottomDock()
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .watchBackdrop()
        // The system keeps 2 free at the sides of some sizes. The edges here are measured from the glass.
        .ignoresSafeArea(.container, edges: .all)
        .navigationBarBackButtonHidden(true)
        .toolbar(.hidden, for: .automatic)
    }
}

public extension WatchFrame where BottomDock == EmptyView {
    init(
        title: String,
        titleAccessibilityId: String = "watch.frame.pageTitle",
        scrollable: Bool = true,
        @ViewBuilder leftControl: @escaping () -> LeftControl,
        @ViewBuilder rightControl: @escaping () -> RightControl,
        @ViewBuilder bodyContent: @escaping () -> BodyContent
    ) {
        self.init(
            title: title,
            titleAccessibilityId: titleAccessibilityId,
            hasBottomDock: false,
            scrollable: scrollable,
            usesFullWidthControlRow: false,
            leftControl: leftControl,
            rightControl: rightControl,
            bodyContent: bodyContent,
            bottomDock: { EmptyView() }
        )
    }
}

public extension WatchFrame where RightControl == EmptyView, BottomDock == EmptyView {
    init(
        title: String,
        titleAccessibilityId: String = "watch.frame.pageTitle",
        @ViewBuilder leftControl: @escaping () -> LeftControl,
        @ViewBuilder bodyContent: @escaping () -> BodyContent
    ) {
        self.init(
            title: title,
            titleAccessibilityId: titleAccessibilityId,
            hasBottomDock: false,
            usesFullWidthControlRow: false,
            leftControl: leftControl,
            rightControl: { EmptyView() },
            bodyContent: bodyContent,
            bottomDock: { EmptyView() }
        )
    }

    init(
        title: String,
        titleAccessibilityId: String = "watch.frame.pageTitle",
        scrollable: Bool = true,
        @ViewBuilder controlRow: @escaping () -> LeftControl,
        @ViewBuilder bodyContent: @escaping () -> BodyContent
    ) {
        self.init(
            title: title,
            titleAccessibilityId: titleAccessibilityId,
            hasBottomDock: false,
            scrollable: scrollable,
            usesFullWidthControlRow: true,
            leftControl: controlRow,
            rightControl: { EmptyView() },
            bodyContent: bodyContent,
            bottomDock: { EmptyView() }
        )
    }
}

public extension WatchFrame where RightControl == EmptyView {
    init(
        title: String,
        hasBottomDock: Bool = true,
        @ViewBuilder leftControl: @escaping () -> LeftControl,
        @ViewBuilder bodyContent: @escaping () -> BodyContent,
        @ViewBuilder bottomDock: @escaping () -> BottomDock
    ) {
        self.init(
            title: title,
            hasBottomDock: hasBottomDock,
            leftControl: leftControl,
            rightControl: { EmptyView() },
            bodyContent: bodyContent,
            bottomDock: bottomDock
        )
    }
}

// MARK: - Part 2 · WatchRow (Mark/Tile + Title + Second Line, 54 pt minHeight, r18 Platter)

/// Canonical Watch v4 list row (`minHeight = 54`, `platterCorner = 18`, `platter` 11% / pressed 16%).
public struct WatchRow<Lead: View, Subtitle: View, Trailing: View>: View {
    public let title: String
    public var titleIsMonospaced: Bool
    public var minHeight: CGFloat
    public var action: (() -> Void)?
    @ViewBuilder public var lead: () -> Lead
    @ViewBuilder public var subtitle: () -> Subtitle
    @ViewBuilder public var trailing: () -> Trailing

    public init(
        title: String,
        titleIsMonospaced: Bool = false,
        minHeight: CGFloat = WatchMetrics.rowMinHeight,
        action: (() -> Void)? = nil,
        @ViewBuilder lead: @escaping () -> Lead,
        @ViewBuilder subtitle: @escaping () -> Subtitle,
        @ViewBuilder trailing: @escaping () -> Trailing
    ) {
        self.title = title
        self.titleIsMonospaced = titleIsMonospaced
        self.minHeight = minHeight
        self.action = action
        self.lead = lead
        self.subtitle = subtitle
        self.trailing = trailing
    }

    public var body: some View {
        if let action {
            Button(action: action) {
                rowContent
            }
            .buttonStyle(WatchPlatterButtonStyle(cornerRadius: WatchMetrics.platterCorner))
        } else {
            rowContent
                .background(
                    RoundedRectangle(cornerRadius: WatchMetrics.platterCorner, style: .continuous)
                        .fill(WatchTheme.platter)
                )
        }
    }

    private var rowContent: some View {
        HStack(alignment: .center, spacing: WatchMetrics.rowMarkGap) {
            lead()

            VStack(alignment: .leading, spacing: WatchMetrics.rowLineGap) {
                Text(title)
                    .watchFont(titleIsMonospaced ? .mono : .act, weight: .semibold)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(1)
                    .truncationMode(titleIsMonospaced ? .middle : .tail)

                subtitle()
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            trailing()
        }
        .padding(.horizontal, WatchMetrics.shapeEdge)
        .padding(.vertical, WatchMetrics.sibling)
        .frame(maxWidth: .infinity, minHeight: minHeight, alignment: .leading)
    }
}

public extension WatchRow where Trailing == EmptyView {
    init(
        title: String,
        titleIsMonospaced: Bool = false,
        minHeight: CGFloat = WatchMetrics.rowMinHeight,
        action: (() -> Void)? = nil,
        @ViewBuilder lead: @escaping () -> Lead,
        @ViewBuilder subtitle: @escaping () -> Subtitle
    ) {
        self.init(
            title: title,
            titleIsMonospaced: titleIsMonospaced,
            minHeight: minHeight,
            action: action,
            lead: lead,
            subtitle: subtitle,
            trailing: { EmptyView() }
        )
    }
}

public extension WatchRow where Subtitle == Text, Trailing == EmptyView {
    init(
        title: String,
        subtitle: String,
        subtitleColor: Color = WatchTheme.soft,
        titleIsMonospaced: Bool = false,
        minHeight: CGFloat = WatchMetrics.rowMinHeight,
        action: (() -> Void)? = nil,
        @ViewBuilder lead: @escaping () -> Lead
    ) {
        self.init(
            title: title,
            titleIsMonospaced: titleIsMonospaced,
            minHeight: minHeight,
            action: action,
            lead: lead,
            subtitle: {
                Text(subtitle)
                    .font(WatchTypography.glance)
                    .foregroundStyle(subtitleColor)
            },
            trailing: { EmptyView() }
        )
    }
}

// MARK: - Part 3 · WatchCard (Heading, 1-2 Lines, Optional WatchButton, r18, 12 pt Padding)

/// Canonical Watch v4 card container (`platterCorner = 18`, `padding = 12`, `platter` fill).
public struct WatchCard<Content: View>: View {
    public var fill: Color
    public var horizontalPadding: CGFloat
    public var verticalPadding: CGFloat
    @ViewBuilder public var content: () -> Content

    public init(
        fill: Color = WatchTheme.platter,
        horizontalPadding: CGFloat = WatchMetrics.padding,
        verticalPadding: CGFloat = WatchMetrics.padding,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.fill = fill
        self.horizontalPadding = horizontalPadding
        self.verticalPadding = verticalPadding
        self.content = content
    }

    public var body: some View {
        content()
            .padding(.horizontal, horizontalPadding)
            .padding(.vertical, verticalPadding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: WatchMetrics.platterCorner, style: .continuous)
                    .fill(fill)
            )
    }
}

/// Standard Watch v4 message card: heading (`read` semibold), 1–2 lines (`act` regular, `soft`), optional `WatchButton`.
public struct WatchMessageCard: View {
    public let heading: String
    public let message: String
    public var iconSystemName: String?
    public var iconColor: Color
    public var buttonTitle: String?
    public var buttonEnabled: Bool
    public var buttonDisabledOpacity: Double
    public var buttonAccessibilityId: String?
    public var buttonAction: (() -> Void)?

    public init(
        heading: String,
        message: String,
        iconSystemName: String? = nil,
        iconColor: Color = WatchTheme.coral,
        buttonTitle: String? = nil,
        buttonEnabled: Bool = true,
        buttonDisabledOpacity: Double = 0.35,
        buttonAccessibilityId: String? = nil,
        buttonAction: (() -> Void)? = nil
    ) {
        self.heading = heading
        self.message = message
        self.iconSystemName = iconSystemName
        self.iconColor = iconColor
        self.buttonTitle = buttonTitle
        self.buttonEnabled = buttonEnabled
        self.buttonDisabledOpacity = buttonDisabledOpacity
        self.buttonAccessibilityId = buttonAccessibilityId
        self.buttonAction = buttonAction
    }

    public var body: some View {
        WatchCard {
            VStack(alignment: .leading, spacing: WatchMetrics.pair) {
                HStack(spacing: WatchMetrics.pair) {
                    if let iconSystemName {
                        Image(systemName: iconSystemName)
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(iconColor)
                    }
                    Text(heading)
                        .watchFont(.read, weight: .semibold)
                        .foregroundStyle(WatchTheme.ink)
                        .lineLimit(2)
                }

                Text(message)
                    .watchFont(.act)
                    .foregroundStyle(WatchTheme.soft)
                    .fixedSize(horizontal: false, vertical: true)

                if let buttonTitle, let buttonAction {
                    WatchButton(
                        buttonTitle,
                        isEnabled: buttonEnabled,
                        disabledOpacity: buttonDisabledOpacity,
                        enableDoubleTap: false,
                        accessibilityId: buttonAccessibilityId,
                        action: buttonAction
                    )
                    .padding(.top, WatchMetrics.sibling)
                }
            }
        }
    }
}

// MARK: - Part 4 · WatchWords (Status, Capped Text, Quiet Link at wordEdge = 16)

/// Canonical Watch v4 typography container aligned to `wordEdge = 16` with `sibling = 8` spacing.
public struct WatchWords<Content: View>: View {
    public var spacing: CGFloat
    @ViewBuilder public var content: () -> Content

    public init(
        spacing: CGFloat = WatchMetrics.sibling,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.spacing = spacing
        self.content = content
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: spacing) {
            content()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, WatchMetrics.wordEdge)
    }
}

/// Quiet inline link (`glance` semibold, `soft`, optional leading SF Symbol >= 12 pt).
public struct WatchQuietLink: View {
    public let title: String
    public var systemName: String?
    public var foreground: Color
    public var accessibilityId: String?
    public var action: () -> Void

    public init(
        _ title: String,
        systemName: String? = nil,
        foreground: Color = WatchTheme.soft,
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
        Button(action: action) {
            HStack(spacing: WatchMetrics.pair) {
                if let systemName {
                    Image(systemName: systemName)
                        .font(.system(size: 13, weight: .semibold))
                }
                Text(title)
                    .watchFont(.glance, weight: .semibold)
                    .lineLimit(1)
            }
            .foregroundStyle(foreground)
            .padding(.horizontal, WatchMetrics.pair)
            .frame(minHeight: 28)
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier(accessibilityId ?? title)
    }
}

/// Compact tinted capsule status badge built strictly on `WatchIconTone` (part of `WatchWords`).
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
        HStack(spacing: WatchMetrics.pair) {
            if showsDot {
                WatchStatusDot(color: tone.color)
            } else if let systemName {
                Image(systemName: systemName)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(tone.color)
            }
            Text(text)
                .watchFont(.glance, weight: .semibold)
                .foregroundStyle(tone.color)
                .lineLimit(1)
        }
        .padding(.horizontal, WatchMetrics.shapeEdge)
        .padding(.vertical, WatchMetrics.pair)
        .background(
            Capsule()
                .fill(tone.tileFill)
                .overlay(
                    Capsule()
                        .strokeBorder(tone.tileBorder, lineWidth: 0.75)
                )
        )
        .accessibilityIdentifier(accessibilityId ?? "watch.statusPill.\(text)")
    }
}

// MARK: - Part 5 · WatchButton (White Capsule, 40 pt Tall, act Semibold)

/// Canonical Watch v4 primary button: white capsule (`WatchTheme.ink`), `40 pt` tall, `act` semibold.
public struct WatchButton: View {
    public let title: String
    public var systemName: String?
    public var isConfirmed: Bool
    public var isEnabled: Bool
    public var disabledOpacity: Double
    public var enableDoubleTap: Bool
    public var accessibilityId: String?
    public var action: () -> Void

    public init(
        _ title: String,
        systemName: String? = nil,
        isConfirmed: Bool = false,
        isEnabled: Bool = true,
        disabledOpacity: Double = 0.45,
        enableDoubleTap: Bool = true,
        accessibilityId: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.systemName = systemName
        self.isConfirmed = isConfirmed
        self.isEnabled = isEnabled
        self.disabledOpacity = disabledOpacity
        self.enableDoubleTap = enableDoubleTap
        self.accessibilityId = accessibilityId
        self.action = action
    }

    public var body: some View {
        Button {
            guard isEnabled else { return }
            action()
        } label: {
            HStack(spacing: WatchMetrics.sibling) {
                if isConfirmed {
                    Image(systemName: "checkmark")
                        .font(.system(size: 14, weight: .bold))
                } else if let systemName {
                    Image(systemName: systemName)
                        .font(.system(size: 14, weight: .semibold))
                }
                Text(title)
                    .watchFont(.act, weight: .semibold)
                    .lineLimit(1)
            }
            .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.button)
            .background(
                Capsule()
                    .fill(isConfirmed ? WatchTheme.emerald : WatchTheme.ink)
                    .opacity(isEnabled ? 1.0 : disabledOpacity)
            )
        }
        .buttonStyle(WatchTactileButtonStyle())
        .disabled(!isEnabled)
        .watchPrimaryDoubleTap(enabled: enableDoubleTap && isEnabled && !isConfirmed)
        .accessibilityIdentifier(accessibilityId ?? title)
    }
}

// MARK: - Part 6 · WatchAsk (Question, Command Well, Hold-to-Allow, Locked Dock, Bottom Dock)

/// Canonical Watch v4 Ask body combining the prompt question (`read` semibold) and `WatchCodeWell`.
public struct WatchAsk<Extra: View>: View {
    public let question: String
    public let command: String
    public var commandLineLimit: Int?
    public var questionAccessibilityId: String
    public var commandAccessibilityId: String
    @ViewBuilder public var extra: () -> Extra

    public init(
        question: String,
        command: String,
        commandLineLimit: Int? = 4,
        questionAccessibilityId: String = "watch.approval.title",
        commandAccessibilityId: String = "watch.approval.command",
        @ViewBuilder extra: @escaping () -> Extra
    ) {
        self.question = question
        self.command = command
        self.commandLineLimit = commandLineLimit
        self.questionAccessibilityId = questionAccessibilityId
        self.commandAccessibilityId = commandAccessibilityId
        self.extra = extra
    }

    public var body: some View {
        WatchWords(spacing: WatchMetrics.sibling) {
            Text(question)
                .watchFont(.read, weight: .semibold)
                .foregroundStyle(WatchTheme.ink)
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier(questionAccessibilityId)

            WatchCodeWell(
                command,
                lineLimit: commandLineLimit,
                accessibilityId: commandAccessibilityId
            )
            .padding(.horizontal, -(WatchMetrics.wordEdge - WatchMetrics.shapeEdge))

            extra()
        }
    }
}

public extension WatchAsk where Extra == EmptyView {
    init(
        question: String,
        command: String,
        commandLineLimit: Int? = 4,
        questionAccessibilityId: String = "watch.approval.title",
        commandAccessibilityId: String = "watch.approval.command"
    ) {
        self.init(
            question: question,
            command: command,
            commandLineLimit: commandLineLimit,
            questionAccessibilityId: questionAccessibilityId,
            commandAccessibilityId: commandAccessibilityId,
            extra: { EmptyView() }
        )
    }
}

/// Monospaced command well (`mono`, corner `12`, `platter` fill).
public struct WatchCodeWell: View {
    public let text: String
    public var lineLimit: Int?
    public var verticalPadding: CGFloat
    public var lineSpacing: CGFloat
    public var accessibilityId: String?

    public init(
        _ text: String,
        lineLimit: Int? = 4,
        verticalPadding: CGFloat = WatchMetrics.sibling,
        lineSpacing: CGFloat = 2,
        accessibilityId: String? = nil
    ) {
        self.text = text
        self.lineLimit = lineLimit
        self.verticalPadding = verticalPadding
        self.lineSpacing = lineSpacing
        self.accessibilityId = accessibilityId
    }

    public var body: some View {
        Text(text)
            .watchFont(.mono)
            .foregroundStyle(WatchTheme.ink)
            .lineSpacing(lineSpacing)
            .lineLimit(lineLimit)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .padding(.vertical, verticalPadding)
            .background(
                RoundedRectangle(cornerRadius: WatchMetrics.commandCorner, style: .continuous)
                    .fill(WatchTheme.platter)
            )
            .accessibilityIdentifier(accessibilityId ?? "watch.codeWell")
    }
}

/// Hold-to-Approve capsule CTA (`button = 40 pt`, white capsule, left-to-right emerald fill in `0.85 s`,
/// `WatchHaptics.click()` progress ticks while holding, `WatchHaptics.success()` on confirm).
public struct WatchHoldToConfirmButton: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public let title: String
    public var systemName: String?
    public var holdDuration: TimeInterval
    public var isEnabled: Bool
    public var allowsTapCompletion: Bool
    public var previewProgress: Double?
    public var accessibilityId: String?
    public var onConfirm: () -> Void

    @State private var holdProgress: Double = 0
    @State private var isPressing: Bool = false
    @State private var lastHapticStep: Int = 0
    @State private var holdTask: Task<Void, Never>?

    public init(
        _ title: String = "Hold to allow",
        systemName: String? = "checkmark",
        holdDuration: TimeInterval = WatchMotion.holdToAllowDuration,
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
                    .fill(WatchTheme.ink)

                // A straight edge: only the button's shape is round.
                Rectangle()
                    .fill(WatchTheme.emerald)
                    .scaleEffect(x: displayedProgress, y: 1.0, anchor: .leading)

                HStack(spacing: WatchMetrics.sibling) {
                    if let systemName {
                        Image(systemName: systemName)
                            .font(.system(size: 14, weight: .bold))
                    }
                    Text(title)
                        .watchFont(.act, weight: .semibold)
                        .lineLimit(1)
                }
                .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
            }
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.button)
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
        lastHapticStep = 0
        WatchHaptics.click()

        let startDate = Date()
        let duration = holdDuration
        holdTask = Task { @MainActor in
            while !Task.isCancelled {
                let elapsed = Date().timeIntervalSince(startDate)
                let fraction = min(1.0, elapsed / duration)
                holdProgress = fraction

                // Tactile progress ticks at 25%, 50%, 75% while holding.
                let step = Int((fraction * 4.0).rounded(.down))
                if step > lastHapticStep && step < 4 {
                    lastHapticStep = step
                    WatchHaptics.click()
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
        lastHapticStep = 0
        if animated {
            withAnimation(WatchMotion.adaptive(WatchMotion.leave, reduceMotion: reduceMotion)) {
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

/// Locked bottom dock replacing `Hold to allow` when any link in `Watch <-> iPhone <-> internet <-> host` is broken.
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
        VStack(spacing: WatchMetrics.sibling) {
            HStack(spacing: WatchMetrics.pair) {
                Image(systemName: linkState.approvalBlockedSymbolName)
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(WatchTheme.coral)
                Text(reasonText)
                    .watchFont(.glance, weight: .semibold)
                    .foregroundStyle(WatchTheme.soft)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
            }
            .frame(maxWidth: .infinity)
            .accessibilityIdentifier("watch.approval.blockedReason")

            HStack(spacing: WatchMetrics.sibling) {
                Image(systemName: "lock.fill")
                    .font(.system(size: 13, weight: .semibold))
                Text(buttonTitle)
                    .watchFont(.act, weight: .semibold)
                    .lineLimit(1)
            }
            .foregroundStyle(WatchTheme.soft)
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.button)
            .background(
                Capsule()
                    .fill(WatchTheme.platter)
            )
            .accessibilityLabel("\(buttonTitle), unavailable: \(reasonText)")
            .accessibilityAddTraits(.isButton)
            .accessibilityIdentifier(accessibilityId)
        }
    }
}

/// Bottom bezel dock with pure-OLED fade scrim so scrolled content clears cleanly behind primary CTAs.
public struct WatchBottomActionDock<Content: View>: View {
    @ViewBuilder public var content: () -> Content

    public init(@ViewBuilder content: @escaping () -> Content) {
        self.content = content
    }

    public var body: some View {
        VStack(spacing: WatchMetrics.sibling) {
            content()
        }
        .padding(.horizontal, WatchMetrics.shapeEdge)
        .padding(.top, WatchMetrics.sibling)
        .padding(.bottom, WatchMetrics.padding)
        .background(
            LinearGradient(
                colors: [Color.black.opacity(0.0), Color.black.opacity(0.92), Color.black],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea(edges: .bottom)
        )
    }
}

// MARK: - Part 7 · WatchMark (Open-Ring + Prompt, Status Dot, File/Device Tile, Progress Ring)

/// Unified Watch v4 Mark entry point covering open-ring conversation marks, status dots,
/// file/device tiles, and progress rings.
public enum WatchMark {
    public static func ring(_ variant: WatchMarkVariant, size: CGFloat = 24) -> WatchPocketIonMark {
        WatchPocketIonMark(variant: variant, size: size)
    }

    public static func dot(_ color: Color, size: CGFloat = 8) -> WatchStatusDot {
        WatchStatusDot(color: color, size: size)
    }

    public static func tile(_ systemName: String) -> WatchMarkTile {
        WatchMarkTile(systemName: systemName)
    }

    /// Goes when the last page stopped asking for a colour.
    public static func tile(_ systemName: String, tone: WatchIconTone) -> WatchMarkTile {
        WatchMarkTile(systemName: systemName)
    }

    public static func progress(
        _ value: Double? = nil,
        size: CGFloat = 18,
        tint: Color = WatchTheme.ink,
        isAnimated: Bool = true
    ) -> WatchProgressRing {
        WatchProgressRing(progress: value, size: size, tint: tint, isAnimated: isAnimated)
    }
}

/// Compact semantic status dot (defaults to 8 pt).
public struct WatchStatusDot: View {
    public let color: Color
    public var size: CGFloat

    public init(color: Color, size: CGFloat = 8) {
        self.color = color
        self.size = size
    }

    public var body: some View {
        Circle()
            .fill(color)
            .frame(width: size, height: size)
    }
}

/// Rounded tile (`28x28`, corner `9`) for a kind of computer or file. It says what a thing is, never its state, so it
/// has no colour.
public struct WatchMarkTile: View {
    /// As large as a sign of 16 on the boards, which has its own edge around it.
    private static let glyphShare: CGFloat = 12.0 / 28.0

    public let systemName: String
    public var size: CGFloat

    public init(systemName: String, size: CGFloat = 28) {
        self.systemName = systemName
        self.size = size
    }

    public var body: some View {
        Image(systemName: systemName)
            .font(.system(size: size * Self.glyphShare, weight: .semibold))
            .symbolRenderingMode(.monochrome)
            .foregroundStyle(WatchTheme.ink)
            .frame(width: size, height: size)
            .background(
                RoundedRectangle(cornerRadius: 9, style: .continuous)
                    .fill(WatchTheme.tile)
            )
    }
}

/// Visual status mode for `WatchPocketIonMark`.
public enum WatchMarkVariant: Equatable, Sendable {
    case waitingApproval
    case running(isAnimated: Bool = true)
    case done(isUnread: Bool = false)
    case error
    case idle
    case cached
    case openRingOnly(tint: Color = WatchTheme.ink)
}

/// The mark on the Watch, in the whole 24 square: ring blue and gold, prompt in ink. Only the dot in the gap says the
/// state. Idle and cached are grey. `openRingOnly` is progress and has no prompt.
public struct WatchPocketIonMark: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    #if os(watchOS)
    @Environment(\.isLuminanceReduced) private var isLuminanceReduced
    #else
    private var isLuminanceReduced: Bool { false }
    #endif
    public let variant: WatchMarkVariant
    public var size: CGFloat
    public var strokeWidth: CGFloat?

    public init(
        variant: WatchMarkVariant,
        size: CGFloat = 24,
        strokeWidth: CGFloat? = nil
    ) {
        self.variant = variant
        self.size = size
        self.strokeWidth = strokeWidth
    }

    private var scale: CGFloat { size / PocketIonSpec.Mark.grid }

    private var strokeStyle: StrokeStyle {
        let line = showsPrompt ? PocketIonSpec.Mark.watchLine : PocketIonSpec.Mark.line
        return StrokeStyle(lineWidth: strokeWidth ?? max(1.4, line * scale), lineCap: .round, lineJoin: .round)
    }

    /// The ring's one colour, or nil where it is blue and gold.
    private var ringTint: Color? {
        switch variant {
        case .waitingApproval, .running, .done, .error:
            return nil
        case .idle, .cached:
            return WatchTheme.markGrey
        case .openRingOnly(let tint):
            return tint
        }
    }

    private var showsPrompt: Bool {
        if case .openRingOnly = variant { return false }
        return true
    }

    private var gapDotColor: Color? {
        switch variant {
        case .waitingApproval:
            return WatchTheme.amber
        case .error:
            return WatchTheme.markFailedDot
        case .done(let isUnread):
            return isUnread ? WatchTheme.emerald : nil
        case .running, .idle, .cached, .openRingOnly:
            return nil
        }
    }

    private var isSpinning: Bool {
        guard case .running(isAnimated: true) = variant else { return false }
        return !reduceMotion && !isLuminanceReduced && scenePhase == .active
    }

    public var body: some View {
        // Drawn once: each frame only turns it.
        let ring = openRing
        ZStack {
            if isSpinning {
                TimelineView(.animation(minimumInterval: 1.0 / 15.0, paused: false)) { context in
                    let t = context.date.timeIntervalSinceReferenceDate
                    let angle = (t / WatchMotion.ringSpinDuration * 360.0)
                        .truncatingRemainder(dividingBy: 360.0)
                    ring.rotationEffect(.degrees(angle))
                }
            } else {
                ring
            }
            promptAndDot
        }
        .frame(width: size, height: size)
    }

    @ViewBuilder
    private var openRing: some View {
        let arc = Path { path in
            path.addArc(
                center: CGPoint(x: size / 2, y: size / 2),
                radius: PocketIonSpec.Mark.radius * scale,
                startAngle: .degrees(PocketIonSpec.Mark.start),
                endAngle: .degrees(PocketIonSpec.Mark.start + PocketIonSpec.Mark.sweep),
                clockwise: false
            )
        }
        if let ringTint {
            arc.stroke(ringTint, style: strokeStyle)
        } else {
            arc.stroke(
                LinearGradient(
                    stops: AntigravityBrandMark.ringStopsDark,
                    startPoint: Self.ringStart,
                    endPoint: Self.ringEnd
                ),
                style: strokeStyle
            )
        }
    }

    /// `AntigravityBrandMark.ringStart` and `ringEnd` are for the mark's own box. This is the whole square.
    private static let ringStart = UnitPoint(x: 0.25833, y: 0.74167)
    private static let ringEnd = UnitPoint(x: 0.74167, y: 0.25833)

    @ViewBuilder
    private var promptAndDot: some View {
        if showsPrompt {
            Path { path in
                path.move(to: CGPoint(x: 8.7 * scale, y: 9.5 * scale))
                path.addLine(to: CGPoint(x: 11.2 * scale, y: 12.0 * scale))
                path.addLine(to: CGPoint(x: 8.7 * scale, y: 14.5 * scale))
                path.move(to: CGPoint(x: 12.6 * scale, y: 14.7 * scale))
                path.addLine(to: CGPoint(x: 15.6 * scale, y: 14.7 * scale))
            }
            .stroke(ringTint ?? WatchTheme.ink, style: strokeStyle)
        }

        if let gapDotColor {
            Circle()
                .fill(gapDotColor)
                .frame(width: PocketIonSpec.Mark.dot * scale, height: PocketIonSpec.Mark.dot * scale)
                .position(x: PocketIonSpec.Mark.dotX * scale, y: PocketIonSpec.Mark.dotY * scale)
        }
    }
}

/// Determinate or spinning progress ring (`1 turn/s` = `WatchMotion.ringSpinDuration`).
public struct WatchProgressRing: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    #if os(watchOS)
    @Environment(\.isLuminanceReduced) private var isLuminanceReduced
    #else
    private var isLuminanceReduced: Bool { false }
    #endif
    public var progress: Double?
    public var size: CGFloat
    public var lineWidth: CGFloat
    public var tint: Color
    public var isAnimated: Bool

    public init(
        progress: Double? = nil,
        size: CGFloat = 18,
        lineWidth: CGFloat = 2.0,
        tint: Color = WatchTheme.ink,
        isAnimated: Bool = true
    ) {
        self.progress = progress
        self.size = size
        self.lineWidth = lineWidth
        self.tint = tint
        self.isAnimated = isAnimated
    }

    public var body: some View {
        if let progress {
            let clamped = min(max(progress, 0.0), 1.0)
            ZStack {
                Circle()
                    .stroke(WatchTheme.platter, lineWidth: lineWidth)
                Circle()
                    .trim(from: 0.0, to: max(0.06, clamped))
                    .stroke(tint, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                    .animation(WatchMotion.adaptive(WatchMotion.fade, reduceMotion: reduceMotion), value: clamped)
            }
            .frame(width: size, height: size)
        } else if isAnimated && !reduceMotion && !isLuminanceReduced && scenePhase == .active {
            TimelineView(.animation(minimumInterval: 1.0 / 15.0, paused: false)) { context in
                let t = context.date.timeIntervalSinceReferenceDate
                let angle = (t / WatchMotion.ringSpinDuration * 360.0)
                    .truncatingRemainder(dividingBy: 360.0)
                spinningRing(degrees: angle - 90.0, opacity: 1.0)
            }
        } else {
            spinningRing(degrees: -90.0, opacity: 1.0)
        }
    }

    private func spinningRing(degrees: Double, opacity: Double) -> some View {
        ZStack {
            Circle()
                .stroke(WatchTheme.platter, lineWidth: lineWidth)
            Circle()
                .trim(from: 0.0, to: 0.34)
                .stroke(tint, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                .rotationEffect(.degrees(degrees))
                .opacity(opacity)
        }
        .frame(width: size, height: size)
    }
}

/// 11-bar OLED voice waveform (`WatchMotion.waveformFPS`, pauses in AOD/inactive, single bar under Reduce Motion).
public struct WatchVoiceWaveformView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    #if os(watchOS)
    @Environment(\.isLuminanceReduced) private var isLuminanceReduced
    #else
    private var isLuminanceReduced: Bool { false }
    #endif
    public var isListening: Bool
    public var level: Double
    public var isVerificationMode: Bool

    private static let baselineHeights: [CGFloat] = [8, 16, 26, 34, 22, 30, 14, 24, 10, 18, 6]
    private static let baselineOpacities: [Double] = [0.5, 0.7, 1.0, 1.0, 0.9, 1.0, 0.7, 0.9, 0.6, 0.8, 0.5]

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
            ZStack(alignment: .leading) {
                Capsule()
                    .fill(WatchTheme.platter)
                Capsule()
                    .fill(WatchTheme.ink)
                    .scaleEffect(x: isListening ? max(0.12, min(1.0, level)) : 0.12, y: 1.0, anchor: .leading)
                    .animation(WatchMotion.fade, value: level)
            }
            .frame(width: 96, height: 6)
            .frame(height: WatchMetrics.button)
        } else if isListening && !isVerificationMode && !isLuminanceReduced && scenePhase == .active {
            TimelineView(.animation(minimumInterval: 1.0 / min(20.0, WatchMotion.waveformFPS), paused: false)) { context in
                barsRow(phase: context.date.timeIntervalSinceReferenceDate, reactive: true)
            }
        } else {
            barsRow(phase: 0, reactive: false)
        }
    }

    private func barsRow(phase: TimeInterval, reactive: Bool) -> some View {
        let clampedLevel = max(0.25, min(1.25, level))
        return HStack(spacing: WatchMetrics.pair) {
            ForEach(0..<Self.baselineHeights.count, id: \.self) { idx in
                let h: CGFloat = {
                    if !reactive { return Self.baselineHeights[idx] }
                    let wave = (sin(phase * 5.2 + Double(idx) * 0.65) + 1.0) * 0.5
                    let scaled = (6.0 + (Self.baselineHeights[idx] - 6.0) * (0.45 + 0.55 * wave)) * clampedLevel
                    return min(WatchMetrics.button, max(4.0, scaled))
                }()
                RoundedRectangle(cornerRadius: 2, style: .continuous)
                    .fill(WatchTheme.ink.opacity(Self.baselineOpacities[idx]))
                    .frame(width: 4, height: h)
            }
        }
        .frame(height: WatchMetrics.button)
    }
}

/// Monospaced `+additions −deletions` stats label (`mono`, `emerald` & `coral`).
public struct WatchDiffStatsLabel: View {
    public let additions: Int
    public let deletions: Int

    public init(additions: Int, deletions: Int) {
        self.additions = additions
        self.deletions = deletions
    }

    public var body: some View {
        (
            Text("+\(additions)")
                .foregroundStyle(WatchTheme.emerald)
            + Text(" ")
                .foregroundStyle(WatchTheme.soft)
            + Text("\u{2212}\(deletions)")
                .foregroundStyle(WatchTheme.coral)
        )
        .watchFont(.mono)
        .lineLimit(1)
    }
}

/// Smooth expand/collapse wrapper using `WatchMotion.move` / `WatchMotion.leave` (zero tap haptics).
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
        VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
            Button {
                let next = !isExpanded
                let anim = next ? WatchMotion.move : WatchMotion.leave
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

// MARK: - Part 8 · WatchToast (Single-Line Bottom Capsule Toast, glance Semibold)

/// Single-line bottom capsule toast (`glance` semibold, `ink`, crisp `glassBorder`).
public struct WatchToast: View {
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
        HStack(spacing: WatchMetrics.pair) {
            if showsClockIcon {
                Image(systemName: "clock")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(WatchTheme.amber)
            }
            Text(message)
                .watchFont(.glance, weight: .semibold)
                .foregroundStyle(WatchTheme.ink)
                .lineLimit(1)
                .truncationMode(.tail)
        }
        .padding(.horizontal, WatchMetrics.padding)
        .frame(height: WatchMetrics.control)
        .background(
            Capsule()
                .fill(Color.black.opacity(0.92))
                .overlay(
                    Capsule()
                        .fill(WatchTheme.platter)
                )
                .overlay(
                    Capsule()
                        .strokeBorder(WatchTheme.glassBorder, lineWidth: 1)
                )
        )
        .padding(.horizontal, WatchMetrics.shapeEdge)
        .padding(.bottom, WatchMetrics.padding)
        .allowsHitTesting(false)
        .accessibilityIdentifier(accessibilityId)
    }
}

// MARK: - Environment Handoff Bridge

private struct WatchOpenOnPhoneActionKey: EnvironmentKey {
    static let defaultValue: (@MainActor @Sendable () -> Void)? = nil
}

public extension EnvironmentValues {
    var watchOpenOnPhone: (@MainActor @Sendable () -> Void)? {
        get { self[WatchOpenOnPhoneActionKey.self] }
        set { self[WatchOpenOnPhoneActionKey.self] = newValue }
    }
}
