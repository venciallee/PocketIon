import SwiftUI
import AntigravityData

/// Screen `W04_ARTIFACT_SUMMARY`: Watch v2 · Plan / Walkthrough summary (`149_Watch_计划摘要.html`).
/// Renders the Violet capsule document badge, title + subtitle, `<= 3` concise bullet points,
/// iPhone Handoff action, and a full-width porcelain white primary CTA (`Proceed` or `See changes`).
public struct WatchArtifactSummaryView: View {
    @Bindable public var store: WatchAppStore
    public let cascadeId: String
    public var onBack: () -> Void

    public init(store: WatchAppStore, cascadeId: String, onBack: @escaping () -> Void) {
        self.store = store
        self.cascadeId = cascadeId
        self.onBack = onBack
    }

    private var session: WatchSessionSnapshot? {
        store.session(for: cascadeId) ?? store.snapshot.sessions.first
    }

    private var artifact: WatchArtifactSummarySnapshot {
        session?.artifactSummary ?? WatchVerificationFixtures.makeWalkthroughSummary()
    }

    private var isProceeded: Bool {
        store.proceededArtifactIds.contains(artifact.id)
    }

    private var subtitleText: String {
        let trimmedHeadline = artifact.headline.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedHeadline.isEmpty {
            return trimmedHeadline
        }
        return session?.title ?? ""
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            ScrollView {
                VStack(alignment: .leading, spacing: WatchMetrics.detailStackGap) {
                    WatchTopChromeBar(topInset: WatchMetrics.topSafeInsetCompact) {
                        WatchGlassCircleButton(
                            systemName: "chevron.left",
                            accessibilityLabel: "Back",
                            accessibilityId: "watch.nav.back",
                            action: onBack
                        )
                    }

                    VStack(alignment: .leading, spacing: WatchMetrics.detailStackGap) {
                        headerRow

                        VStack(alignment: .leading, spacing: WatchMetrics.bulletGap) {
                            ForEach(Array(artifact.points.prefix(WatchArtifactSummarySnapshot.maxKeyPoints))) { point in
                                bulletPointRow(point)
                            }
                        }
                        .padding(.leading, WatchSpacing.xs)

                        HStack {
                            Spacer(minLength: 0)
                            WatchSecondaryTextAction(
                                "Open on iPhone",
                                systemName: "iphone",
                                accessibilityId: "watch.artifact.openOnPhone"
                            ) {
                                store.openOnPhone(cascadeId: cascadeId, target: .artifact)
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(.top, WatchSpacing.xs)
                    }
                    .padding(.horizontal, WatchMetrics.contentHorizontalInset)
                    .padding(.bottom, WatchMetrics.scrollBottomClearanceWithCTA)
                }
            }
            .contentMargins(.vertical, 0, for: .scrollContent)
            .watchBackdrop()

            bottomActionDock
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .navigationBarBackButtonHidden(true)
        .toolbar(.hidden, for: .automatic)
        .onAppear {
            store.advertiseHandoff(cascadeId: cascadeId, target: .artifact)
        }
    }

    private var headerRow: some View {
        HStack(alignment: .center, spacing: WatchMetrics.compactRowGap) {
            WatchIconBadge(
                systemName: "doc.text.fill",
                tone: .violet,
                size: .standard
            )

            VStack(alignment: .leading, spacing: WatchSpacing.xxs) {
                Text(artifact.title)
                    .font(WatchTypography.cardTitle)
                    .foregroundStyle(WatchTheme.v2InkPrimary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.9)

                if !subtitleText.isEmpty {
                    Text(subtitleText)
                        .font(WatchTypography.metaCompact)
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func bulletPointRow(_ point: WatchArtifactPoint) -> some View {
        HStack(alignment: .top, spacing: WatchSpacing.sm) {
            Text("\u{2022}")
                .font(WatchTypography.bullet)
                .foregroundStyle(WatchTheme.v2InkBody)

            renderedPointText(point.spans)
                .lineSpacing(WatchTypography.bodyLineSpacing)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func renderedPointText(_ spans: [WatchStyledTextSpan]) -> Text {
        spans.reduce(Text("")) { acc, span in
            switch span.kind {
            case .plain:
                return acc + Text(span.text)
                    .font(WatchTypography.bullet)
                    .foregroundStyle(WatchTheme.v2InkBody)
            case .code:
                return acc + Text(span.text)
                    .font(WatchTypography.monoFileName)
                    .foregroundStyle(WatchTheme.v2InkPrimary)
            case .metricHighlight:
                return acc + Text(span.text)
                    .font(WatchTypography.bullet.weight(.semibold))
                    .foregroundStyle(WatchTheme.slotEmerald)
            }
        }
    }

    private var bottomActionDock: some View {
        let link = store.linkState(for: session)
        return WatchBottomActionDock {
            if artifact.primaryAction == .proceed {
                if link.isBlockedForApproval {
                    WatchLockedApprovalDock(
                        linkState: link,
                        buttonTitle: "Proceed",
                        accessibilityId: "watch.artifact.proceed"
                    )
                } else {
                    WatchPrimaryCTAButton(
                        isProceeded ? "Proceeding" : "Proceed",
                        isConfirmed: isProceeded,
                        enableDoubleTap: false,
                        accessibilityId: "watch.artifact.proceed"
                    ) {
                        store.proceedPlan(cascadeId: cascadeId, artifact: artifact)
                    }
                    .watchPrimaryDoubleTap(enabled: !isProceeded)
                }
            } else {
                WatchPrimaryCTAButton(
                    "See changes",
                    enableDoubleTap: false,
                    accessibilityId: "watch.artifact.seeChanges"
                ) {
                    store.navigationPath.append(.changes(cascadeId: cascadeId))
                }
                .watchPrimaryDoubleTap()
            }
        }
    }
}
