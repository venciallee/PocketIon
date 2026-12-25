import AntigravityData
import SwiftUI

/// Every state of the place on top of a conversation, each over the same made-up message (`--ui-showcase top-of-list`).
struct EarlierMessagesShowcase: View {
    let language: AppLanguage

    private struct Sample: Identifiable {
        let id: String
        let phase: HistoryPaginationPhase
        var offersMore = false
        var waitedMs: Int64 = 0
    }

    private let samples = [
        Sample(id: "nothing", phase: .idle),
        Sample(id: "just-begun", phase: .loadingRemote, waitedMs: 200),
        Sample(id: "ring", phase: .loadingRemote, waitedMs: 400),
        Sample(id: "getting", phase: .loadingRemote, waitedMs: 2_100),
        Sample(id: "slow", phase: .loadingRemote, waitedMs: 10_100),
        Sample(id: "more", phase: .idle, offersMore: true),
        Sample(id: "failed", phase: .retryableError),
        Sample(id: "offline", phase: .offlineCachedOnly),
        Sample(id: "beginning", phase: .exhaustedEarliest),
    ]

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                ForEach(samples) { sample in
                    SampleRow(phase: sample.phase, offersMore: sample.offersMore, waitedMs: sample.waitedMs, language: language)
                    Text(verbatim: "cache.ts keeps sessions for 24 hours.")
                        .pocketIonFont(.subhead, maxPointSize: PocketIonTypography.Style.subhead.basePointSize)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .frame(height: 28)
                        .accessibilityIdentifier("showcase-message-\(sample.id)")
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }

    private struct SampleRow: View {
        let phase: HistoryPaginationPhase
        let offersMore: Bool
        let language: AppLanguage
        @State private var timer: EarlierMessagesTimer

        init(phase: HistoryPaginationPhase, offersMore: Bool, waitedMs: Int64, language: AppLanguage) {
            self.phase = phase
            self.offersMore = offersMore
            self.language = language
            // A clock that stands still after `waitedMs`.
            _timer = State(initialValue: EarlierMessagesTimer(
                monotonicNowMs: { waitedMs }, sleep: { _ in throw CancellationError() }
            ))
        }

        var body: some View {
            EarlierMessagesRow(
                phase: phase, offersMore: offersMore, revealsOnTap: false, hasHiddenMessages: false,
                computer: "MacBook Pro", language: language, timer: timer, onLoad: {}, onRetry: {}
            )
            .task { await timer.follow(phase, in: "showcase", began: 0) }
        }
    }
}
