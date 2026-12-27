import AntigravityData
import SwiftUI

/// Every part that says “it isn’t here yet” or “there is nothing here”, with made-up data
/// (`--ui-showcase waiting-and-empty`).
///
/// Not lazy, so that a UI test finds the parts below the screen too.
struct WaitingAndEmptyShowcase: View {
    @Environment(\.appLanguage) private var lang

    private static let sheetHeight: CGFloat = 320

    @State private var isWaiting = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                wait
                rings
                PocketIonSkeletonListCard(
                    label: lang.t("branches", "分支"), lines: 1, hasLead: false, identifier: "showcase-bars-one"
                )
                PocketIonSkeletonListCard(
                    label: lang.t("automations", "自动化"), lines: 2, hasLead: true, identifier: "showcase-bars-two"
                )
                rows
                failed(isWorking: false).accessibilityIdentifier("showcase-card-failed")
                failed(isWorking: true).accessibilityIdentifier("showcase-card-retrying")
                empty.accessibilityIdentifier("showcase-card-empty")
                noMatches.accessibilityIdentifier("showcase-card-no-matches")
            }
            .padding(PocketIonSpacing.s16)
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .overlay(alignment: .bottom) { capsule }
    }

    /// The same wait as it stands over the messages of a chat, for a computer with a long name.
    private var capsule: some View {
        CascadeFloatingSyncPillHost(
            pill: isWaiting ? CascadeFloatingSyncPillModel(
                title: PocketIonWords.connectingTo("MacBook Pro in the Small Studio Downstairs", lang),
                accessibilityId: "showcase-wait-capsule"
            ) : nil,
            isAnimated: true,
            retryTitle: PocketIonWords.retry(lang),
            onRetry: {}
        )
    }

    /// A wait with the real times: the test starts it and ends it.
    private var wait: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            PocketIonCapsuleButton(
                isWaiting ? lang.t("End the wait", "结束等待") : lang.t("Start the wait", "开始等待"),
                role: .secondary,
                accessibilityIdentifier: "showcase-btn-wait"
            ) {
                isWaiting.toggle()
            }
            PocketIonLoadingContent(
                isLoading: isWaiting,
                says: PocketIonWords.connectingTo("MacBook Pro", lang),
                wayOut: (PocketIonWords.retry(lang), {})
            ) {
                PocketIonRingSpinner(
                    size: PocketIonSpec.Ring.alone,
                    label: PocketIonWords.loading(lang.t("the plan", "计划"), lang)
                )
                .frame(maxWidth: .infinity)
                .accessibilityIdentifier("showcase-wait-ring")
            } content: {
                Text(verbatim: "ledger-svc")
                    .pocketIonFont(.callout)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(maxWidth: .infinity)
                    .accessibilityIdentifier("showcase-wait-content")
            }
        }
    }

    /// In a line of text, in a row, alone, and the one that stands still off the screen.
    private var rings: some View {
        HStack(spacing: PocketIonSpacing.s24) {
            ring(PocketIonSpec.Ring.inline, "showcase-ring-inline")
            ring(PocketIonSpec.Ring.row, "showcase-ring-row")
            ring(PocketIonSpec.Ring.alone, "showcase-ring-alone")
            ring(PocketIonSpec.Ring.alone, "showcase-ring-still", isAnimated: false)
        }
        .frame(maxWidth: .infinity)
    }

    private func ring(_ size: CGFloat, _ identifier: String, isAnimated: Bool = true) -> some View {
        PocketIonRingSpinner(
            isAnimated: isAnimated,
            size: size,
            label: PocketIonWords.loading(lang.t("files", "文件"), lang)
        )
        .accessibilityIdentifier(identifier)
    }

    /// What the grey rows stand for, to compare their heights.
    private var rows: some View {
        PocketIonGroupedCard {
            PocketIonListRow(title: "ledger-svc")
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("showcase-row-one")
            PocketIonListRow(title: "ledger-svc", subtitle: "main")
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("showcase-row-two")
        }
    }

    private func failed(isWorking: Bool) -> some View {
        PocketIonStateCard(
            systemImage: "exclamationmark.triangle.fill",
            slot: .coral,
            title: PocketIonWords.couldnt(lang.t("load automations", "加载自动化"), lang),
            message: PocketIonWords.didntAnswer("MacBook Pro", lang),
            actionTitle: PocketIonWords.retry(lang),
            isWorking: isWorking,
            actionIdentifier: isWorking ? "showcase-btn-retrying" : "showcase-btn-retry"
        ) {}
    }

    private var empty: some View {
        PocketIonStateCard(
            systemImage: "clock.fill",
            slot: .violet,
            title: PocketIonWords.noneYet(lang.t("automations", "自动化"), lang),
            message: lang.t("Say what should run, and when.", "说说要做什么、什么时候做。"),
            actionTitle: PocketIonWords.newAutomation(lang),
            actionIdentifier: "showcase-btn-new"
        ) {}
    }

    /// As it stands in a sheet, whose surface is one step above the page's.
    private var noMatches: some View {
        PocketIonStateCard(
            title: PocketIonWords.noMatches("settlement", lang),
            actionTitle: PocketIonWords.clearSearch(lang),
            place: .sheet,
            actionIdentifier: "showcase-btn-clear"
        ) {}
        .frame(height: Self.sheetHeight)
        .background(
            AntigravityTheme.surfaceSheet,
            in: RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
        )
    }
}
