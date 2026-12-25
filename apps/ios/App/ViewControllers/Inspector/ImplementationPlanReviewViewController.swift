import SwiftUI
import AntigravityData

/// State `UE11_PLAN_REVIEW`: Native v2 Implementation Plan Review (`106_iOS_计划审阅`).
///
/// Aligned 1:1 with Board 106 & upstream RPC capabilities ("Make Things Simple and Safe"):
/// - Floating glass top bar (`44pt` Close/Back circle + centered `Implementation Plan` & conversation subtitle
///   + `44pt` Share circle) over a soft top scroll fade gradient
/// - Clean scrollable Markdown body (`v2 · 3 min ago` + `AntigravityMarkdownView`) — no fake inline
///   selection comments (`SendPlanReviewComments` has no verified mobile RPC)
/// - Floating bottom dock: `"Want changes? Reply in the conversation."` + full-width `50pt` monochrome
///   `.prominent` `"Approve plan"` capsule CTA (`btn-plan-proceed`).
public struct ImplementationPlanReviewViewController: View {
    @Bindable public var store: AntigravitySessionStore
    private let artifactPathOverride: String?
    private let isEmbeddedInNavigationStack: Bool

    @Environment(\.dismiss) private var dismiss
    @State private var resolvedLiveContent: String? = nil
    @State private var isLoadingLiveContent: Bool = false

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
        guard let livePlan = livePlanArtifact else { return "" }
        let trimmed = livePlan.content.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? (resolvedLiveContent ?? "") : livePlan.content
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
        .task(id: store.activeCascadeId) {
            guard !store.isVerificationMode else { return }
            resolvedLiveContent = nil
            await store.loadLiveArtifactsAndDiffs()
            if let plan = livePlanArtifact,
               plan.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                isLoadingLiveContent = true
                defer { isLoadingLiveContent = false }
                let resolved = await store.resolveEmbedResource(uri: plan.artifactPath)
                resolvedLiveContent = resolved?.textContent
            }
        }
    }

    // MARK: - Main Scrollable Content

    @ViewBuilder
    private var mainContent: some View {
        if store.isVerificationMode {
            let meta = lang.t("v2 · 3 min ago", "v2 · 3 分钟前")
            AntigravityMarkdownDocumentView(
                markdown: Self.verificationPlanMarkdown,
                variant: .assistant,
                store: store,
                horizontalPadding: PocketIonSpacing.s20,
                topInset: 70,
                bottomInset: 140,
                headerFooterFingerprint: meta.hashValue
            ) {
                Text(meta)
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.bottom, PocketIonSpacing.s14)
            }
        } else if let livePlan = livePlanArtifact {
            let effectiveMarkdown = livePlan.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                ? (resolvedLiveContent ?? "")
                : livePlan.content
            let meta = "v\(max(1, livePlan.version)) · \(Self.relativeTimeString(from: livePlan.updatedAt, lang: lang))"

            if effectiveMarkdown.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                ScrollView {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                        Text(meta)
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)

                        if isLoadingLiveContent {
                            HStack(spacing: PocketIonSpacing.s10) {
                                PocketIonRingSpinner(isLoading: true, size: 16, respectsShowDelay: false)
                                Text(lang.t("Loading plan content…", "正在加载计划内容…"))
                                    .pocketIonFont(.footnote, maxPointSize: 16)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                            .padding(.vertical, PocketIonSpacing.s12)
                        } else {
                            PocketIonStateCard(
                                systemImage: "doc.text.fill",
                                slot: .neutral,
                                title: lang.t("Plan content unavailable", "暂无法加载计划内容"),
                                message: lang.t(
                                    "This host did not return markdown content for this implementation plan.",
                                    "当前主机未返回此实施计划的文档内容。"
                                )
                            )
                            .padding(.top, PocketIonSpacing.s8)
                        }

                        if !store.planComments.isEmpty {
                            planCommentsSection
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s20)
                    .padding(.top, 70)
                    .padding(.bottom, isAwaitingLiveReview ? 140 : PocketIonSpacing.s32)
                }
            } else {
                let hasComments = !store.planComments.isEmpty
                let fingerprint = meta.hashValue ^ (store.planComments.count &* 31) ^ (store.planComments.last?.id.hashValue ?? 0)
                AntigravityMarkdownDocumentView(
                    markdown: effectiveMarkdown,
                    variant: .assistant,
                    store: store,
                    horizontalPadding: PocketIonSpacing.s20,
                    topInset: 70,
                    bottomInset: isAwaitingLiveReview ? 140 : PocketIonSpacing.s32,
                    showsHeader: true,
                    showsFooter: hasComments,
                    headerFooterFingerprint: fingerprint,
                    header: {
                        Text(meta)
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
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
        } else if store.isLoadingTurnDiffs {
            VStack(spacing: PocketIonSpacing.s12) {
                PocketIonRingSpinner(isLoading: true, size: 22, respectsShowDelay: false)
                Text(lang.t("Loading implementation plan…", "正在加载实施计划…"))
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            VStack(spacing: 0) {
                PocketIonStateCard(
                    systemImage: "doc.text.fill",
                    slot: .violet,
                    title: lang.t("No implementation plan yet", "当前对话暂无实施计划"),
                    message: lang.t(
                        "When the agent writes an implementation plan for this conversation, it will appear here.",
                        "当智能体为此对话生成实施计划时，将显示在这里。"
                    )
                )
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, 76)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            .accessibilityIdentifier("plan-empty-state")
        }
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

    private static func relativeTimeString(from date: Date, lang: AppLanguage) -> String {
        let seconds = max(0, Int(Date().timeIntervalSince(date)))
        if seconds < 60 { return lang.t("just now", "刚刚") }
        let minutes = seconds / 60
        if minutes < 60 { return lang.t("\(minutes) min ago", "\(minutes) 分钟前") }
        let hours = minutes / 60
        if hours < 24 { return lang.t("\(hours) hr ago", "\(hours) 小时前") }
        let days = hours / 24
        return lang.t("\(days)d ago", "\(days) 天前")
    }
}
