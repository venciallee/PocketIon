import SwiftUI
import AntigravityData

/// Permission Gate & Question Modal (`InteractionGateSheetController`) bridging sheet presentations
/// to `StepInlineApprovalCardView` / `InlineCommandApprovalCardView` and `StructuredQuestionCardView`.
public struct InteractionGateSheetController: View {
    public enum PresentationMode: Sendable {
        case permissionGate
        case askQuestion
    }

    @Bindable public var store: AntigravitySessionStore
    public var mode: PresentationMode
    public var stepIndex: Int?

    public init(
        store: AntigravitySessionStore,
        mode: PresentationMode,
        stepIndex: Int? = nil
    ) {
        self.store = store
        self.mode = mode
        self.stepIndex = stepIndex
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    public var body: some View {
        switch mode {
        case .permissionGate:
            let targetStep = store.waitingStep(at: stepIndex)
            let subtitle: String? = targetStep.map { step in
                lang.t(
                    "Step \(step.stepIndex + 1) · \(store.activeSummary?.title ?? "Agent")",
                    "第 \(step.stepIndex + 1) 步 · \(store.activeSummary?.title ?? "Agent")"
                )
            }
            PocketIonModalSheet(
                title: lang.t("Approval Required", "需要审批"),
                subtitle: subtitle,
                isPresentedAsNativeSheet: true,
                contentHorizontalPadding: PocketIonSpacing.s16,
                contentSpacing: PocketIonSpacing.s14,
                closeAccessibilityLabel: lang.t("Close", "关闭"),
                closeAccessibilityIdentifier: "btn-close-approval-sheet",
                onClose: {
                    store.presentedSheet = nil
                }
            ) {
                if let targetStep, let effectiveReq = targetStep.effectiveRequestedInteraction {
                    StepInlineApprovalCardView(
                        store: store,
                        step: targetStep,
                        requested: effectiveReq,
                        presentationStyle: .inlineCard
                    )
                } else {
                    InlineCommandApprovalCardView(store: store)
                }
            }
            .pocketIonModalSheetPresentation(preset: .mediumLarge)

        case .askQuestion:
            StructuredQuestionCardView(
                store: store,
                stepIndex: stepIndex,
                isPresentedAsNativeSheet: true
            )
            .pocketIonModalSheetPresentation(preset: .mediumLarge)
        }
    }
}
