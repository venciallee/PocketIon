import SwiftUI
import AntigravityData

/// Screen `W04_ARTIFACT_SUMMARY`: Watch v4 Plan / Walkthrough summary built on `WatchFrame`, `WatchWords`, `WatchMark`, and `WatchButton`.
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
        store.session(for: cascadeId)
    }

    public var body: some View {
        if let artifact = session?.artifactSummary {
            WatchArtifactSummaryContentView(
                store: store,
                cascadeId: cascadeId,
                session: session,
                artifact: artifact,
                onBack: onBack
            )
        } else {
            unavailableArtifactView
        }
    }

    private var unavailableArtifactView: some View {
        WatchFrame(
            title: "Summary",
            hasBottomDock: false,
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: "Back",
                    accessibilityId: "watch.nav.back",
                    action: onBack
                )
            },
            bodyContent: {
                WatchWords(spacing: WatchMetrics.sibling) {
                    WatchMark.tile("doc.text", tone: .neutral)
                    Text("No summary available")
                        .watchFont(.read, weight: .semibold)
                        .foregroundStyle(WatchTheme.ink)
                    Text("Open this session on iPhone to view the full plan or walkthrough.")
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                        .fixedSize(horizontal: false, vertical: true)
                    WatchQuietLink(
                        "Open on iPhone",
                        systemName: "iphone",
                        accessibilityId: "watch.artifact.openOnPhone"
                    ) {
                        store.openOnPhone(cascadeId: cascadeId, target: .artifact)
                    }
                    .padding(.top, WatchMetrics.pair)
                }
                .accessibilityIdentifier("watch.artifact.unavailable")
            },
            bottomDock: { EmptyView() }
        )
    }
}

private struct WatchArtifactSummaryContentView: View {
    @Bindable var store: WatchAppStore
    let cascadeId: String
    let session: WatchSessionSnapshot?
    let artifact: WatchArtifactSummarySnapshot
    var onBack: () -> Void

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

    var body: some View {
        let link = store.linkState(for: session)

        WatchFrame(
            title: artifact.title,
            hasBottomDock: true,
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: "Back",
                    accessibilityId: "watch.nav.back",
                    action: onBack
                )
            },
            bodyContent: {
                WatchWords(spacing: WatchMetrics.sibling) {
                    headerRow

                    VStack(alignment: .leading, spacing: WatchMetrics.pair) {
                        ForEach(Array(artifact.points.prefix(WatchArtifactSummarySnapshot.maxKeyPoints))) { point in
                            bulletPointRow(point)
                        }
                    }

                    HStack {
                        Spacer(minLength: 0)
                        WatchQuietLink(
                            "Open on iPhone",
                            systemName: "iphone",
                            accessibilityId: "watch.artifact.openOnPhone"
                        ) {
                            store.openOnPhone(cascadeId: cascadeId, target: .artifact)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(.top, WatchMetrics.pair)
                }
            },
            bottomDock: {
                if artifact.primaryAction == .proceed {
                    if link.isBlockedForApproval {
                        WatchLockedApprovalDock(
                            linkState: link,
                            buttonTitle: "Proceed",
                            accessibilityId: "watch.artifact.proceed"
                        )
                    } else {
                        WatchButton(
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
                    WatchButton(
                        "See changes",
                        enableDoubleTap: false,
                        accessibilityId: "watch.artifact.seeChanges"
                    ) {
                        store.navigationPath.append(.changes(cascadeId: cascadeId))
                    }
                    .watchPrimaryDoubleTap()
                }
            }
        )
        .onAppear {
            store.advertiseHandoff(cascadeId: cascadeId, target: .artifact)
        }
    }

    private var headerRow: some View {
        HStack(alignment: .center, spacing: WatchMetrics.sibling) {
            WatchMark.tile("doc.text.fill", tone: artifact.primaryAction == .proceed ? .blue : .neutral)

            VStack(alignment: .leading, spacing: WatchMetrics.pair / 2) {
                Text(artifact.title)
                    .watchFont(.read, weight: .semibold)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(1)
                    .minimumScaleFactor(0.9)

                if !subtitleText.isEmpty {
                    Text(subtitleText)
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func bulletPointRow(_ point: WatchArtifactPoint) -> some View {
        HStack(alignment: .top, spacing: WatchMetrics.pair) {
            Text("\u{2022}")
                .watchFont(.act)
                .foregroundStyle(WatchTheme.ink)

            renderedPointText(point.spans)
                .lineSpacing(2)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func renderedPointText(_ spans: [WatchStyledTextSpan]) -> Text {
        spans.reduce(Text("")) { acc, span in
            switch span.kind {
            case .plain:
                return acc + Text(span.text)
                    .font(WatchTypography.act)
                    .foregroundStyle(WatchTheme.ink)
            case .code:
                return acc + Text(span.text)
                    .font(WatchTypography.mono)
                    .foregroundStyle(WatchTheme.ink)
            case .metricHighlight:
                return acc + Text(span.text)
                    .font(WatchTypography.actSemibold)
                    .foregroundStyle(WatchTheme.emerald)
            }
        }
    }
}
