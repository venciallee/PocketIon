import SwiftUI
import AntigravityData

/// State `UE11_PLAN_REVIEW`: Native v2 Implementation Plan Review (`106_iOS_计划审阅`).
///
/// Aligned 1:1 with Board 106 & upstream RPC capabilities ("Make Things Simple and Safe"):
/// - Floating glass top bar (`44pt` Close/Back circle + centered `Implementation Plan` & conversation subtitle
///   + `44pt` Share circle) over a soft top scroll fade gradient
/// - Clean scrollable Markdown body (`v2 · 3m ago` + `AntigravityMarkdownView`) — no fake inline
///   selection comments (`SendPlanReviewComments` has no verified mobile RPC)
/// - Floating bottom dock: `"Want changes? Reply in the conversation."` + full-width `50pt` monochrome
///   `.prominent` `"Approve plan"` capsule CTA (`btn-plan-proceed`).
public struct ImplementationPlanReviewViewController: View {
    @Bindable public var store: AntigravitySessionStore
    private let artifactPathOverride: String?
    private let isEmbeddedInNavigationStack: Bool

    @Environment(\.dismiss) private var dismiss
    /// What the bar above and the buttons below cover of the plan.
    private static let topBarRoom: CGFloat = 70
    private static let reviewBarRoom: CGFloat = 140

    /// The words of a plan can take a read of their own. They stay on the page until there is another plan or version.
    @State private var readText: (planKey: String, text: String)? = nil
    /// How that read ended. `nil` while it runs, and as long as there was no computer to ask.
    @State private var readFailure: SheetListFailure? = nil
    /// The card whose Retry runs.
    @State private var retriedContent: PageContent? = nil

    public init(
        store: AntigravitySessionStore,
        artifactPathOverride: String? = nil,
        isEmbeddedInNavigationStack: Bool = false
    ) {
        self.store = store
        self.artifactPathOverride = artifactPathOverride
        self.isEmbeddedInNavigationStack = isEmbeddedInNavigationStack
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var livePlanArtifact: ArtifactSnapshot? {
        guard !store.isVerificationMode else { return nil }
        let visible = store.activeArtifacts.filter(\.isUserVisibleArtifact)
        if let overridePath = artifactPathOverride,
           let matched = visible.first(where: { $0.artifactPath == overridePath }) {
            return matched
        }
        return visible.first(where: { $0.artifactPath == store.selectedArtifactPath && $0.kind == .implementationPlan })
            ?? visible.first(where: { $0.kind == .implementationPlan })
            ?? visible.first(where: { $0.artifactPath == store.selectedArtifactPath })
    }

    private var isAwaitingLiveReview: Bool {
        if store.isVerificationMode { return true }
        guard let plan = livePlanArtifact else { return false }
        return plan.requestFeedback || store.pendingPlanReviewStep != nil
    }

    private var headerTitle: String {
        if store.isVerificationMode {
            return lang.t("Implementation Plan", "实施计划")
        }
        if let plan = livePlanArtifact, !plan.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return plan.title
        }
        return lang.t("Implementation Plan", "实施计划")
    }

    private var headerSubtitle: String {
        if store.isVerificationMode {
            return "Add rate limiter"
        }
        return store.activeSummary?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    private static let verificationPlanMarkdown = """
    ### Goal

    Per-tenant token bucket on `POST /transfers`, configurable, p99 overhead under 5 ms.

    ### Changes

    1. Add `middleware/ratelimit.go` with a Redis-backed bucket
    2. Read limits from `config/limits.yaml`, hot-reload on change
    3. Return **429** with `Retry-After`

    ### Verification

    1. Table-driven tests with `-race`
    2. Load test at 2000 rps against staging
    """

    private var shareableMarkdown: String {
        if store.isVerificationMode {
            return Self.verificationPlanMarkdown
        }
        return planMarkdown
    }

    public var body: some View {
        ZStack(alignment: .top) {
            AntigravityTheme.canvasObsidian.ignoresSafeArea()

            mainContent

            floatingTopBar
        }
        .overlay(alignment: .bottom) {
            if isAwaitingLiveReview && (store.isVerificationMode || livePlanArtifact != nil) {
                floatingBottomApproveDock
            }
        }
        #if os(iOS)
        .toolbar(.hidden, for: .navigationBar)
        #endif
        .pageNow()
        // Without a computer to ask the read ends at once and says nothing: it runs again when there is one.
        .task(id: "\(store.activeCascadeId)#\(store.canAskConversationComputer)") {
            guard !store.isVerificationMode else { return }
            await store.loadLiveArtifactsAndDiffs()
        }
        .task(id: "\(planKey ?? "")#\(store.canAskConversationComputer)") {
            await readPlanText()
        }
    }

    private var planKey: String? {
        livePlanArtifact.map { "\(store.activeCascadeId)#\($0.artifactPath)#\($0.version)" }
    }

    private func readPlanText() async {
        guard let plan = livePlanArtifact, let key = planKey,
              plan.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        // Without a computer to ask, what the phone has stored can still come. That nothing came then says nothing.
        let asksComputer = store.canAskConversationComputer
        readFailure = nil
        let (file, failure) = await store.readFile(plan.artifactPath)
        guard !Task.isCancelled else { return }
        if let text = file?.textContent, !text.isEmpty {
            readText = (key, text)
        } else if asksComputer {
            readFailure = failure ?? SheetListFailure(kind: .noAnswer)
        }
    }

    private func retryLoad() {
        retriedContent = pageContent == .bars ? nil : pageContent
        Task {
            await store.reachConversationComputer()
            await store.loadLiveArtifactsAndDiffs()
            await readPlanText()
            retriedContent = nil
        }
    }

    private var computer: String { store.conversationComputerName(lang) }

    private var planMarkdown: String {
        guard let plan = livePlanArtifact else { return "" }
        guard plan.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return plan.content }
        return readText?.planKey == planKey ? (readText?.text ?? "") : ""
    }

    private var pageContent: PageContent {
        guard livePlanArtifact != nil else {
            return store.artifactsPageContent(hasContent: false).orStays(retriedContent)
        }
        // The plan is known, so an answer without its words is a failure, never "no plan yet".
        return PageContent.of(
            hasContent: !planMarkdown.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
            answered: false,
            offline: store.isConversationComputerOffline,
            failure: readFailure
        ).orStays(retriedContent)
    }

    /// The plan can't be read: why, or that there is none yet.
    @ViewBuilder
    private func stateCard(_ content: PageContent) -> some View {
        switch content {
        case .refused, .offline, .failed:
            LoadFailedCard(
                store: store,
                content: content,
                computer: computer,
                what: lang.t("load the plan", "加载计划"),
                failure: livePlanArtifact == nil ? store.artifactsLoadFailure : readFailure,
                place: isEmbeddedInNavigationStack ? .sheet : .page,
                isWorking: retriedContent != nil,
                retryIdentifier: "btn-plan-retry",
                onRetry: retryLoad
            )
            .accessibilityIdentifier("plan-load-failed")
        case .empty:
            PocketIonStateCard(
                systemImage: "doc.text.fill",
                slot: .violet,
                title: PocketIonWords.noneYet(lang.t("plan", "计划"), lang),
                message: lang.t("When the agent writes one, it shows up here.", "Agent 写好计划后会显示在这里。"),
                place: isEmbeddedInNavigationStack ? .sheet : .page
            )
            .accessibilityIdentifier("plan-empty-state")
        case .content, .noMatches, .bars:
            EmptyView()
        }
    }

    // MARK: - Main Scrollable Content

    private func versionLine(for plan: ArtifactSnapshot) -> some View {
        TimedText(["v\(max(1, plan.version))"], plan.updatedAt, lang)
            .pocketIonFont(.footnote, maxPointSize: 16)
            .foregroundStyle(AntigravityTheme.inkSecondary)
    }

    /// The minutes aren't part of it: they count on in the header by themselves.
    private func versionFingerprint(of plan: ArtifactSnapshot?) -> Int {
        plan.map { $0.version.hashValue ^ $0.updatedAt.hashValue } ?? 0
    }

    @ViewBuilder
    private var mainContent: some View {
        if store.isVerificationMode {
            let plan = store.activeArtifacts.first(where: { $0.kind == .implementationPlan })
            AntigravityMarkdownDocumentView(
                markdown: Self.verificationPlanMarkdown,
                variant: .assistant,
                store: store,
                horizontalPadding: PocketIonSpacing.s20,
                topInset: Self.topBarRoom,
                bottomInset: Self.reviewBarRoom,
                headerFooterFingerprint: versionFingerprint(of: plan)
            ) {
                if let plan {
                    versionLine(for: plan)
                        .padding(.bottom, PocketIonSpacing.s14)
                }
            }
        } else {
            let content = pageContent
            PocketIonLoadingContent(
                isLoading: content == .bars,
                atOnce: isEmbeddedInNavigationStack,
                says: PocketIonWords.connectingTo(computer, lang),
                wayOut: (PocketIonWords.retry(lang), retryLoad)
            ) {
                PocketIonRingSpinner(
                    size: PocketIonSpec.Ring.alone,
                    label: PocketIonWords.loading(lang.t("the plan", "计划"), lang)
                )
            } content: {
                if content == .content, let livePlan = livePlanArtifact {
                    planDocument(livePlan)
                } else if let livePlan = livePlanArtifact {
                    planWithoutText(livePlan, content)
                } else {
                    stateCard(content)
                        .padding(.horizontal, isEmbeddedInNavigationStack ? 0 : PocketIonSpacing.s16)
                        .padding(.top, isEmbeddedInNavigationStack ? 0 : 76)
                        .frame(maxHeight: .infinity, alignment: .top)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    /// What is known of the plan stays readable around the card that says why its words aren't here.
    private func planWithoutText(_ livePlan: ArtifactSnapshot, _ content: PageContent) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                versionLine(for: livePlan)
                    .padding(.horizontal, PocketIonSpacing.s20)
                stateCard(content)
                    .padding(.horizontal, isEmbeddedInNavigationStack ? 0 : PocketIonSpacing.s16)
                if !store.planComments.isEmpty {
                    planCommentsSection
                        .padding(.horizontal, PocketIonSpacing.s20)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, Self.topBarRoom)
            .padding(.bottom, isAwaitingLiveReview ? Self.reviewBarRoom : PocketIonSpacing.s32)
        }
    }

    private func planDocument(_ livePlan: ArtifactSnapshot) -> some View {
        let hasComments = !store.planComments.isEmpty
        let fingerprint = versionFingerprint(of: livePlan) ^ (store.planComments.count &* 31) ^ (store.planComments.last?.id.hashValue ?? 0)
        return AntigravityMarkdownDocumentView(
            markdown: planMarkdown,
            variant: .assistant,
            store: store,
            horizontalPadding: PocketIonSpacing.s20,
            topInset: Self.topBarRoom,
            bottomInset: isAwaitingLiveReview ? Self.reviewBarRoom : PocketIonSpacing.s32,
            showsHeader: true,
            showsFooter: hasComments,
            headerFooterFingerprint: fingerprint,
            header: {
                versionLine(for: livePlan)
                    .padding(.bottom, PocketIonSpacing.s14)
            },
            footer: {
                if hasComments {
                    planCommentsSection
                        .padding(.top, PocketIonSpacing.s14)
                }
            }
        )
    }

    private var planCommentsSection: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            PocketIonSectionEyebrow(
                lang.t("Comments · \(store.planComments.count)", "评论 · \(store.planComments.count)")
            )
            .padding(.top, PocketIonSpacing.s8)

            PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                ForEach(Array(store.planComments.enumerated()), id: \.element.id) { idx, comment in
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                        HStack {
                            Text("\(comment.authorName) · \(comment.statusLabel)")
                                .pocketIonFont(.caption1, maxPointSize: 14)
                                .fontWeight(.semibold)
                                .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                            Spacer()
                            Text(FilePatchDiff.cleanDisplayFilePath(comment.targetFilePath))
                                .pocketIonFont(.monoSmall, maxPointSize: 13)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        Text(comment.body)
                            .pocketIonFont(.subhead, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    .padding(PocketIonSpacing.s12)

                    if idx < store.planComments.count - 1 {
                        PocketIonInsetDivider(leadingInset: PocketIonSpacing.s12)
                    }
                }
            }
        }
    }

    // MARK: - 1. Floating Top Bar (Board 106)

    private var floatingTopBar: some View {
        AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
                AntigravityGlassIconButton(
                    systemImage: isEmbeddedInNavigationStack ? "chevron.left" : "xmark",
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    iconSize: isEmbeddedInNavigationStack ? 18 : 16,
                    iconWeight: .semibold,
                    accessibilityLabel: isEmbeddedInNavigationStack ? lang.t("Back", "返回") : lang.t("Close", "关闭"),
                    accessibilityIdentifier: "btn-back-from-plan"
                ) {
                    AntigravityHaptics.selection()
                    if isEmbeddedInNavigationStack {
                        dismiss()
                    } else {
                        store.currentRoute = .chatAndComposer
                    }
                }

                VStack(spacing: PocketIonSpacing.s2) {
                    Text(headerTitle)
                        .pocketIonFont(.calloutSemibold, maxPointSize: 19)
                        .fontWeight(.bold)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)

                    if !headerSubtitle.isEmpty {
                        Text(headerSubtitle)
                            .pocketIonFont(.caption1, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity)
                .multilineTextAlignment(.center)

                if !shareableMarkdown.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    ShareLink(item: shareableMarkdown) {
                        Image(systemName: "square.and.arrow.up")
                            .font(.system(size: 17, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .frame(
                                width: PocketIonMetrics.GlassControl.iconButtonSize,
                                height: PocketIonMetrics.GlassControl.iconButtonSize
                            )
                            .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Share", "分享"))
                    .accessibilityIdentifier("btn-plan-share")
                } else {
                    Color.clear
                        .frame(
                            width: PocketIonMetrics.GlassControl.iconButtonSize,
                            height: PocketIonMetrics.GlassControl.iconButtonSize
                        )
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s10)
            .padding(.bottom, PocketIonSpacing.s4)
        }
        .antigravityTopChromeBackdrop(fadeHeight: 14)
    }

    // MARK: - 2. Floating Bottom Approve Dock (Board 106)

    private var floatingBottomApproveDock: some View {
        VStack(spacing: PocketIonSpacing.s8) {
            Text(lang.t(
                "Want changes? Reply in the conversation.",
                "需要调整？直接在对话中回复即可。"
            ))
            .pocketIonFont(.footnote, maxPointSize: 16)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .multilineTextAlignment(.center)

            PocketIonCapsuleButton(
                lang.t("Approve plan", "批准计划"),
                role: .prominent,
                size: .large,
                isFullWidth: true,
                accessibilityIdentifier: "btn-plan-proceed"
            ) {
                if let targetPath = livePlanArtifact?.artifactPath ?? store.activeArtifacts.first?.artifactPath {
                    store.approveArtifactPlan(artifactPath: targetPath)
                }
                if isEmbeddedInNavigationStack {
                    store.presentedSheet = nil
                    dismiss()
                } else {
                    store.currentRoute = .chatAndComposer
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, PocketIonSpacing.s16)
        .padding(.bottom, PocketIonSpacing.s16)
        .background(
            LinearGradient(
                stops: [
                    .init(color: AntigravityTheme.canvasObsidian.opacity(0.0), location: 0.0),
                    .init(color: AntigravityTheme.canvasObsidian.opacity(0.92), location: 0.38),
                    .init(color: AntigravityTheme.canvasObsidian, location: 1.0)
                ],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea(edges: .bottom)
        )
    }
}
