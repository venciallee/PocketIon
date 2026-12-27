import AntigravityData
import SwiftUI

// MARK: - 1. The system's alert

/// A second way to do what an alert asks about, on its own button under the first.
public struct PocketIonAlertAlternative {
    public let title: String
    public let action: () -> Void

    public init(title: String, action: @escaping () -> Void) {
        self.title = title
        self.action = action
    }
}

public extension View {
    /// Asks before something that can't be undone. `item` is what it asks about, and its words come from `AlertWords`,
    /// so every place that starts the same act asks the same.
    func pocketIonAlert<Item>(
        _ item: Binding<Item?>,
        language: AppLanguage,
        words: @escaping (Item) -> AlertWords,
        alternative: @escaping (Item) -> PocketIonAlertAlternative? = { _ in nil },
        onConfirm: @escaping (Item) -> Void
    ) -> some View {
        alert(
            item.wrappedValue.map { words($0).title } ?? "",
            isPresented: Binding(get: { item.wrappedValue != nil }, set: { if !$0 { item.wrappedValue = nil } }),
            presenting: item.wrappedValue
        ) { asked in
            Button(words(asked).action, role: .destructive) {
                item.wrappedValue = nil
                onConfirm(asked)
            }
            .accessibilityIdentifier("btn-dialog-confirm")
            if let other = alternative(asked) {
                Button(other.title, role: .destructive) {
                    item.wrappedValue = nil
                    other.action()
                }
                .accessibilityIdentifier("btn-dialog-alternative")
            }
            Button(PocketIonWords.cancel(language), role: .cancel) {
                item.wrappedValue = nil
            }
            .accessibilityIdentifier("btn-dialog-cancel")
        } message: { asked in
            Text(words(asked).message)
        }
    }

    /// The same for a page that has only one thing to ask about.
    func pocketIonAlert(
        _ words: AlertWords,
        isPresented: Binding<Bool>,
        language: AppLanguage,
        onConfirm: @escaping () -> Void
    ) -> some View {
        pocketIonAlert(
            Binding<Bool?>(get: { isPresented.wrappedValue ? true : nil }, set: { isPresented.wrappedValue = $0 != nil }),
            language: language,
            words: { _ in words },
            onConfirm: { _ in onConfirm() }
        )
    }
}

// MARK: - 2. Standardized Approval Action Pair (`Deny` + `Allow` — v3 Simple)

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
