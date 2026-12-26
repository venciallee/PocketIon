import AntigravityData
import SwiftUI

// MARK: - 1. Floating Glass Confirm / Alert Dialog (Board 110 & Board 153)

/// Reusable floating Liquid Glass bottom-aligned confirm/alert dialog matching Board 110
/// (`110_iOS_Diff_撤销文件`: `r=34pt`, `17pt` bold headline, `15pt` secondary body with optional
/// inline monospaced highlight, stacked `50pt` full-width `.destructive` / `.prominent` + `Cancel` CTAs).
public struct PocketIonConfirmDialog: View {
    public var title: String
    public var message: String
    public var highlightedCodePrefix: String?
    public var confirmTitle: String
    public var confirmRole: PocketIonButtonRole
    public var cancelTitle: String
    public var isConfirmLoading: Bool
    public var confirmAccessibilityIdentifier: String
    public var cancelAccessibilityIdentifier: String
    public var onConfirm: () -> Void
    public var onCancel: () -> Void

    public init(
        title: String,
        message: String,
        highlightedCodePrefix: String? = nil,
        confirmTitle: String,
        confirmRole: PocketIonButtonRole = .destructive,
        cancelTitle: String = "Cancel",
        isConfirmLoading: Bool = false,
        confirmAccessibilityIdentifier: String = "btn-dialog-confirm",
        cancelAccessibilityIdentifier: String = "btn-dialog-cancel",
        onConfirm: @escaping () -> Void,
        onCancel: @escaping () -> Void
    ) {
        self.title = title
        self.message = message
        self.highlightedCodePrefix = highlightedCodePrefix
        self.confirmTitle = confirmTitle
        self.confirmRole = confirmRole
        self.cancelTitle = cancelTitle
        self.isConfirmLoading = isConfirmLoading
        self.confirmAccessibilityIdentifier = confirmAccessibilityIdentifier
        self.cancelAccessibilityIdentifier = cancelAccessibilityIdentifier
        self.onConfirm = onConfirm
        self.onCancel = onCancel
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: 34, style: .continuous)

        VStack(spacing: PocketIonSpacing.s6) {
            Text(title)
                .pocketIonFont(.headline, maxPointSize: 21)
                .fontWeight(.bold)
                .foregroundStyle(AntigravityTheme.inkReading)
                .multilineTextAlignment(.center)

            dialogMessageText
                .multilineTextAlignment(.center)
                .lineSpacing(PocketIonTypography.Style.subhead.lineSpacing)

            VStack(spacing: PocketIonSpacing.s8) {
                PocketIonCapsuleButton(
                    confirmTitle,
                    role: confirmRole,
                    size: .large,
                    isFullWidth: true,
                    isLoading: isConfirmLoading,
                    accessibilityIdentifier: confirmAccessibilityIdentifier,
                    action: onConfirm
                )

                PocketIonCapsuleButton(
                    cancelTitle,
                    role: .secondary,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: cancelAccessibilityIdentifier,
                    action: onCancel
                )
            }
            .padding(.top, PocketIonSpacing.s12)
        }
        .padding(.top, 22)
        .padding(.horizontal, 18)
        .padding(.bottom, PocketIonSpacing.s14)
        .antigravityLiquidGlassPopover(cornerRadius: 34)
        .clipShape(shape)
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityIdentifier("dialog-pocketion-confirm")
    }

    @ViewBuilder
    private var dialogMessageText: some View {
        if let code = highlightedCodePrefix, !code.isEmpty {
            let codeSegment = Text(code)
                .font(PocketIonTypography.Style.monoRegular.fixedFont)
                .foregroundStyle(AntigravityTheme.inkReading)
            let bodySegment = Text(" " + message)
                .font(PocketIonTypography.Style.subhead.fixedFont)
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Text("\(codeSegment)\(bodySegment)")
        } else {
            Text(message)
                .pocketIonFont(.subhead, maxPointSize: 19)
                .foregroundStyle(AntigravityTheme.inkSecondary)
        }
    }
}

/// Overlay presentation modifier for `PocketIonConfirmDialog` with Board 153 scrim (`0.35` dark / `0.18` light),
/// spring rise (`sheetPresent`), and Reduce Motion cross-fade (`200ms`).
public struct PocketIonConfirmDialogOverlayModifier: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Binding public var isPresented: Bool
    public var title: String
    public var message: String
    public var highlightedCodePrefix: String?
    public var confirmTitle: String
    public var confirmRole: PocketIonButtonRole
    public var cancelTitle: String
    public var isConfirmLoading: Bool
    public var onConfirm: () -> Void
    public var onCancel: (() -> Void)?

    public init(
        isPresented: Binding<Bool>,
        title: String,
        message: String,
        highlightedCodePrefix: String? = nil,
        confirmTitle: String,
        confirmRole: PocketIonButtonRole = .destructive,
        cancelTitle: String = "Cancel",
        isConfirmLoading: Bool = false,
        onConfirm: @escaping () -> Void,
        onCancel: (() -> Void)? = nil
    ) {
        self._isPresented = isPresented
        self.title = title
        self.message = message
        self.highlightedCodePrefix = highlightedCodePrefix
        self.confirmTitle = confirmTitle
        self.confirmRole = confirmRole
        self.cancelTitle = cancelTitle
        self.isConfirmLoading = isConfirmLoading
        self.onConfirm = onConfirm
        self.onCancel = onCancel
    }

    public func body(content: Content) -> some View {
        let dialogTransition: AnyTransition = reduceMotion
            ? .opacity
            : .move(edge: .bottom).combined(with: .opacity)

        content.overlay {
            if isPresented {
                ZStack(alignment: .bottom) {
                    AntigravityTheme.sheetScrimOverlay
                        .ignoresSafeArea()
                        .contentShape(Rectangle())
                        .onTapGesture {
                            dismiss()
                        }
                        .transition(.opacity)

                    PocketIonConfirmDialog(
                        title: title,
                        message: message,
                        highlightedCodePrefix: highlightedCodePrefix,
                        confirmTitle: confirmTitle,
                        confirmRole: confirmRole,
                        cancelTitle: cancelTitle,
                        isConfirmLoading: isConfirmLoading,
                        onConfirm: {
                            onConfirm()
                            isPresented = false
                        },
                        onCancel: {
                            dismiss()
                        }
                    )
                    .padding(.horizontal, PocketIonSpacing.s10)
                    .padding(.bottom, PocketIonSpacing.s10)
                    .transition(dialogTransition)
                }
                .zIndex(50)
            }
        }
        .animation(AntigravityMotion.sheetPresent(reduceMotion: reduceMotion), value: isPresented)
    }

    private func dismiss() {
        isPresented = false
        onCancel?()
    }
}

public extension View {
    /// Presents a floating Liquid Glass confirmation dialog matching Board 110 & Board 153.
    func pocketIonConfirmDialog(
        isPresented: Binding<Bool>,
        title: String,
        message: String,
        highlightedCodePrefix: String? = nil,
        confirmTitle: String,
        confirmRole: PocketIonButtonRole = .destructive,
        cancelTitle: String = "Cancel",
        isConfirmLoading: Bool = false,
        onConfirm: @escaping () -> Void,
        onCancel: (() -> Void)? = nil
    ) -> some View {
        modifier(
            PocketIonConfirmDialogOverlayModifier(
                isPresented: isPresented,
                title: title,
                message: message,
                highlightedCodePrefix: highlightedCodePrefix,
                confirmTitle: confirmTitle,
                confirmRole: confirmRole,
                cancelTitle: cancelTitle,
                isConfirmLoading: isConfirmLoading,
                onConfirm: onConfirm,
                onCancel: onCancel
            )
        )
    }
}

// MARK: - 2. Floating Glass Popover Menu (Board 023, Board 050 & Board 153)

/// Floating Liquid Glass popover menu container (`r=24pt` per `v2-ds-standard` & Board 050,
/// spring `popoverPresent: 0.30 / 0.82`, scale `0.92 → 1`).
public struct PocketIonFloatingActionMenu<Content: View>: View {
    public var width: CGFloat?
    public var cornerRadius: CGFloat
    private let content: Content

    public init(
        width: CGFloat? = nil,
        cornerRadius: CGFloat = PocketIonRadii.menu,
        @ViewBuilder content: () -> Content
    ) {
        self.width = width
        self.cornerRadius = cornerRadius
        self.content = content()
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
            content
        }
        .padding(PocketIonSpacing.s6)
        .frame(width: width)
        .antigravityLiquidGlassPopover(cornerRadius: cornerRadius)
    }
}

/// Standardized `44pt` row inside `PocketIonFloatingActionMenu` (Board 050: `22pt` icon slot,
/// `callout` label, optional subtitle, optional trailing chevron/checkmark, optional destructive coral tint).
public struct PocketIonActionMenuItem: View {
    public var title: String
    public var subtitle: String?
    public var systemImage: String
    public var isDestructive: Bool
    public var isSelected: Bool
    public var showsSubmenuChevron: Bool
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    public init(
        _ title: String,
        subtitle: String? = nil,
        systemImage: String,
        isDestructive: Bool = false,
        isSelected: Bool = false,
        showsSubmenuChevron: Bool = false,
        accessibilityIdentifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.subtitle = subtitle
        self.systemImage = systemImage
        self.isDestructive = isDestructive
        self.isSelected = isSelected
        self.showsSubmenuChevron = showsSubmenuChevron
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        let fgColor: Color = isDestructive
            ? PocketIonAccentSlot.coral.textColor
            : AntigravityTheme.inkReading

        Button {
            if isDestructive {
                AntigravityHaptics.softImpact()
            } else {
                AntigravityHaptics.selection()
            }
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s12) {
                Image(systemName: systemImage)
                    .font(.system(size: PocketIonMetrics.IconSize.row, weight: .medium))
                    .foregroundStyle(fgColor)
                    .frame(width: 22, alignment: .center)
                    .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(title)
                        .pocketIonFont(.callout, maxPointSize: 19)
                        .foregroundStyle(fgColor)
                        .lineLimit(1)
                    if let subtitle, !subtitle.isEmpty {
                        Text(subtitle)
                            .pocketIonFont(.caption1, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                if isSelected {
                    Image(systemName: "checkmark")
                        .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .accessibilityHidden(true)
                } else if showsSubmenuChevron {
                    Image(systemName: "chevron.right")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .flipsForRightToLeftLayoutDirection(true)
                        .accessibilityHidden(true)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.vertical, subtitle == nil ? 0 : PocketIonSpacing.s6)
            .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
            .contentShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }
}

/// Group separator inside `PocketIonFloatingActionMenu` (`8pt` subtle recessed divider per Board 050).
public struct PocketIonActionMenuDivider: View {
    @Environment(\.colorScheme) private var colorScheme

    public init() {}

    public var body: some View {
        Rectangle()
            .fill(colorScheme == .dark ? Color.black.opacity(0.22) : Color.black.opacity(0.06))
            .frame(height: PocketIonSpacing.s8)
            .padding(.horizontal, -PocketIonSpacing.s6)
            .padding(.vertical, PocketIonSpacing.s4)
            .accessibilityHidden(true)
    }
}

// MARK: - 3. Standardized Approval Action Pair (`Deny` + `Allow` — v3 Simple)

/// Reusable `Deny` (`104pt` inner glass) + `Allow` (`flex 1` monochrome `.prominent`, no icon) capsule pair
/// matching PocketIon UE v3 Simple (`50pt` large height, `25pt` radius, `8pt` gap, strictly ONE prominent CTA).
/// Supports an optional long-press `.contextMenu` attached exclusively to the `Allow` button.
/// Never uses Amber as a button fill.
public struct PocketIonApprovalActionPair<AllowContextMenu: View>: View {
    public var denyTitle: String
    public var allowTitle: String
    public var allowSystemImage: String?
    /// The answer that is on its way. The ring is in the button that was tapped, the other one is off.
    public var submitting: InteractionDecision?
    /// What VoiceOver says on the button while its answer is on its way.
    public var denyWorkingLabel: String?
    public var allowWorkingLabel: String?
    public var denyWidth: CGFloat
    public var denyRole: PocketIonButtonRole
    public var spacing: CGFloat
    public var buttonSize: PocketIonButtonSize
    public var denyAccessibilityIdentifier: String
    public var allowAccessibilityIdentifier: String
    public var allowAccessibilityHint: String?
    public var onDeny: () -> Void
    public var onAllow: () -> Void
    private let hasAllowContextMenu: Bool
    private let allowContextMenu: AllowContextMenu

    public init(
        denyTitle: String = "Deny",
        allowTitle: String = "Allow",
        allowSystemImage: String? = nil,
        submitting: InteractionDecision? = nil,
        denyWorkingLabel: String? = nil,
        allowWorkingLabel: String? = nil,
        denyWidth: CGFloat = 104,
        denyRole: PocketIonButtonRole = .glass,
        spacing: CGFloat = PocketIonSpacing.s8,
        buttonSize: PocketIonButtonSize = .large,
        denyAccessibilityIdentifier: String = "btn-approval-deny",
        allowAccessibilityIdentifier: String = "btn-approval-allow",
        allowAccessibilityHint: String? = nil,
        hasAllowContextMenu: Bool = true,
        onDeny: @escaping () -> Void,
        onAllow: @escaping () -> Void,
        @ViewBuilder allowContextMenu: () -> AllowContextMenu
    ) {
        self.denyTitle = denyTitle
        self.allowTitle = allowTitle
        self.allowSystemImage = allowSystemImage
        self.submitting = submitting
        self.denyWorkingLabel = denyWorkingLabel
        self.allowWorkingLabel = allowWorkingLabel
        self.denyWidth = denyWidth
        self.denyRole = denyRole
        self.spacing = spacing
        self.buttonSize = buttonSize
        self.denyAccessibilityIdentifier = denyAccessibilityIdentifier
        self.allowAccessibilityIdentifier = allowAccessibilityIdentifier
        self.allowAccessibilityHint = allowAccessibilityHint
        self.hasAllowContextMenu = hasAllowContextMenu
        self.onDeny = onDeny
        self.onAllow = onAllow
        self.allowContextMenu = allowContextMenu()
    }

    public var body: some View {
        HStack(spacing: spacing) {
            PocketIonCapsuleButton(
                denyTitle,
                role: denyRole,
                size: buttonSize,
                isFullWidth: true,
                isLoading: isDenying,
                workingLabel: denyWorkingLabel,
                accessibilityIdentifier: denyAccessibilityIdentifier,
                action: onDeny
            )
            .frame(width: denyWidth)
            .disabled(submitting != nil && !isDenying)

            allowButton
        }
    }

    private var isDenying: Bool { submitting == .reject }
    private var isAllowing: Bool { submitting == .allowOnce || submitting == .allowWithFaceID }

    @ViewBuilder
    private var allowButton: some View {
        let base = PocketIonCapsuleButton(
            allowTitle,
            systemImage: allowSystemImage,
            role: .prominent,
            size: buttonSize,
            isFullWidth: true,
            isLoading: isAllowing,
            workingLabel: allowWorkingLabel,
            accessibilityIdentifier: allowAccessibilityIdentifier,
            action: onAllow
        )
        .frame(maxWidth: .infinity)
        .disabled(submitting != nil && !isAllowing)
        .modifier(OptionalAccessibilityHintModifier(hint: allowAccessibilityHint))

        if hasAllowContextMenu {
            base.contextMenu {
                // Nothing to choose any more once the answer is on its way.
                if submitting == nil { allowContextMenu }
            }
        } else {
            base
        }
    }
}

public extension PocketIonApprovalActionPair where AllowContextMenu == EmptyView {
    init(
        denyTitle: String = "Deny",
        allowTitle: String = "Allow",
        allowSystemImage: String? = nil,
        submitting: InteractionDecision? = nil,
        denyWorkingLabel: String? = nil,
        allowWorkingLabel: String? = nil,
        denyWidth: CGFloat = 104,
        denyRole: PocketIonButtonRole = .glass,
        spacing: CGFloat = PocketIonSpacing.s8,
        buttonSize: PocketIonButtonSize = .large,
        denyAccessibilityIdentifier: String = "btn-approval-deny",
        allowAccessibilityIdentifier: String = "btn-approval-allow",
        allowAccessibilityHint: String? = nil,
        onDeny: @escaping () -> Void,
        onAllow: @escaping () -> Void
    ) {
        self.init(
            denyTitle: denyTitle,
            allowTitle: allowTitle,
            allowSystemImage: allowSystemImage,
            submitting: submitting,
            denyWorkingLabel: denyWorkingLabel,
            allowWorkingLabel: allowWorkingLabel,
            denyWidth: denyWidth,
            denyRole: denyRole,
            spacing: spacing,
            buttonSize: buttonSize,
            denyAccessibilityIdentifier: denyAccessibilityIdentifier,
            allowAccessibilityIdentifier: allowAccessibilityIdentifier,
            allowAccessibilityHint: allowAccessibilityHint,
            hasAllowContextMenu: false,
            onDeny: onDeny,
            onAllow: onAllow,
            allowContextMenu: { EmptyView() }
        )
    }
}

private struct OptionalAccessibilityHintModifier: ViewModifier {
    let hint: String?

    func body(content: Content) -> some View {
        if let hint, !hint.isEmpty {
            content.accessibilityHint(hint)
        } else {
            content
        }
    }
}
