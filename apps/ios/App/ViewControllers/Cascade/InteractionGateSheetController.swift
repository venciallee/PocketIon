import SwiftUI
import AntigravityData

/// Thin docked interaction gate wrapper bridging `.permissionGate` and `.askQuestion`
/// to `StepInlineApprovalCardView` and `V3DockedQuestionPanelView`.
///
/// In PocketIon UE v3 Simple, agent questions dock directly above the composer on the same
/// strong-glass surface as approvals — never wrapped in modal bottom-sheet chrome, icon badges,
/// `"Question pending"` headers, or close buttons.
public struct InteractionGateSheetController: View {
    public enum PresentationMode: Sendable {
        case permissionGate
        case askQuestion
    }

    @Bindable public var store: AntigravitySessionStore
    public var mode: PresentationMode
    public var stepIndex: Int?
    public var queueCountLabel: String?
    public var isDockedInline: Bool
    public var onSubmitted: (() -> Void)?

    public init(
        store: AntigravitySessionStore,
        mode: PresentationMode,
        stepIndex: Int? = nil,
        queueCountLabel: String? = nil,
        isDockedInline: Bool = true,
        onSubmitted: (() -> Void)? = nil
    ) {
        self.store = store
        self.mode = mode
        self.stepIndex = stepIndex
        self.queueCountLabel = queueCountLabel
        self.isDockedInline = isDockedInline
        self.onSubmitted = onSubmitted
    }

    public var body: some View {
        switch mode {
        case .permissionGate:
            let targetStep = store.waitingStep(at: stepIndex)
            let approvalView = Group {
                if let targetStep, let effectiveReq = targetStep.effectiveRequestedInteraction {
                    StepInlineApprovalCardView(
                        store: store,
                        step: targetStep,
                        requested: effectiveReq,
                        presentationStyle: isDockedInline ? .docked : .inlineCard
                    )
                } else {
                    InlineCommandApprovalCardView(store: store)
                }
            }

            if isDockedInline {
                approvalView
            } else {
                VStack(spacing: 0) {
                    approvalView
                        .padding(PocketIonSpacing.s16)
                    Spacer(minLength: 0)
                }
                .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
                .pocketIonModalSheetPresentation(preset: .mediumLarge)
            }

        case .askQuestion:
            V3DockedQuestionPanelView(
                store: store,
                stepIndex: stepIndex,
                queueCountLabel: queueCountLabel,
                usesDockedGlassSurface: isDockedInline,
                onSubmitted: onSubmitted
            )
        }
    }
}

/// Semantic v3 alias for callers docking interaction gates directly above the chat composer.
public typealias V3DockedInteractionGateView = InteractionGateSheetController
