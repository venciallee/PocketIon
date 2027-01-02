import AntigravityData
import SwiftUI
import UIKit

/// The place on top of the oldest message. It is as high as the longest thing it can say, whatever it says now, so that
/// no state moves the messages, at any text size.
struct EarlierMessagesPlace: View {
    let computer: String
    let language: AppLanguage

    var body: some View {
        ZStack {
            capsule(.failed)
            offlineNote(EarlierMessagesStatus.offline.words(computer: computer, language: language) ?? "")
        }
        .hidden()
        .frame(maxWidth: .infinity, minHeight: PocketIonSpec.Top.place)
    }

    private func capsule(_ status: EarlierMessagesStatus) -> some View {
        EarlierMessagesCapsule(
            status: status,
            words: status.words(computer: computer, language: language) ?? "",
            language: language
        )
    }

    private func offlineNote(_ words: String) -> some View {
        Text(words)
            .pocketIonFont(.footnote, maxPointSize: PocketIonTypography.Style.footnote.basePointSize * 2)
            .foregroundStyle(AntigravityTheme.inkMuted)
            .multilineTextAlignment(.center)
            .lineLimit(2)
    }
}

/// What stands there now (`v2-ds-top-of-list`). Only this row looks at the timer, so a ring that comes in redraws nothing else.
struct EarlierMessagesRow: View {
    let phase: HistoryPaginationPhase
    /// Nothing loads and a tap can get more: the button shows.
    let offersMore: Bool
    /// The button doesn't show, but the place can still be tapped: a page is ready on the phone.
    let revealsOnTap: Bool
    let hasHiddenMessages: Bool
    let computer: String
    let language: AppLanguage
    let timer: EarlierMessagesTimer
    let onLoad: () -> Void
    let onRetry: () -> Void

    var body: some View {
        let status = timer.status(phase, offersMore: offersMore)
        let voice = status.voice(computer: computer, language: language)
        EarlierMessagesPlace(computer: computer, language: language)
            .overlay { content(status, voice: voice ?? "") }
            .onChange(of: voice) { _, said in
                guard let said else { return }
                UIAccessibility.post(notification: .announcement, argument: said)
            }
    }

    @ViewBuilder
    private func content(_ status: EarlierMessagesStatus, voice: String) -> some View {
        switch status {
        case .nothing:
            if revealsOnTap, phase == .idle {
                Button(action: onLoad) {
                    Color.clear.contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(EarlierMessagesStatus.more.words(computer: computer, language: language) ?? "")
                .accessibilityIdentifier(Self.localId)
            }
        case .ring, .getting, .slow:
            Group {
                if let words = status.words(computer: computer, language: language) {
                    EarlierMessagesCapsule(status: status, words: words, language: language)
                } else {
                    EarlierMessagesCapsule.ring
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(voice)
            .accessibilityIdentifier(phase == .loadingLocalDelayed ? Self.localId : Self.serverId)
        case .more:
            button(status, voice: voice, id: hasHiddenMessages ? Self.localId : Self.serverId, action: onLoad)
        case .failed:
            button(status, voice: voice, id: Self.serverId, action: onRetry)
        case .offline:
            Text(voice)
                .pocketIonFont(.footnote, maxPointSize: PocketIonTypography.Style.footnote.basePointSize * 2)
                .foregroundStyle(AntigravityTheme.inkMuted)
                .multilineTextAlignment(.center)
                .lineLimit(2)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(voice)
                .accessibilityIdentifier(Self.serverId)
        case .beginning:
            HStack(spacing: PocketIonSpacing.s8) {
                line
                Text(voice)
                    .pocketIonFont(.caption1)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .fixedSize()
                line
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(voice)
            .accessibilityIdentifier("chat-beginning-of-conversation")
        }
    }

    private func button(
        _ status: EarlierMessagesStatus, voice: String, id: String, action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            EarlierMessagesCapsule(status: status, words: status.words(computer: computer, language: language) ?? "", language: language)
                .frame(minHeight: PocketIonSpec.Top.place)
                .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityLabel(voice)
        .accessibilityIdentifier(id)
    }

    private var line: some View {
        Rectangle()
            .fill(AntigravityTheme.glassHairline)
            .frame(height: 1)
    }

    private static let localId = "btn-load-earlier-messages"
    private static let serverId = "btn-load-earlier-server-history"
}

private struct EarlierMessagesCapsule: View {
    let status: EarlierMessagesStatus
    let words: String
    let language: AppLanguage
    /// Half the height of one line: round at one line, and the words stay clear of the corners at two.
    @ScaledMetric(relativeTo: .footnote) private var cornerRadius = PocketIonSpec.Top.capsule / 2

    static var ring: some View {
        PocketIonRingSpinner(size: PocketIonSpec.Top.ring, tint: AntigravityTheme.inkSecondary)
    }

    var body: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            if status.isWorking {
                Self.ring
            } else if status == .more {
                Image(systemName: "arrow.up")
                    .font(.system(size: PocketIonSpec.Icon.inline, weight: .semibold))
            }
            label
                .pocketIonFont(.footnote, maxPointSize: Self.largestText)
                .fontWeight(.medium)
                .multilineTextAlignment(.center)
                .lineLimit(2)
        }
        .foregroundStyle(status == .more ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
        .padding(.horizontal, PocketIonSpacing.s12)
        .padding(.vertical, PocketIonSpacing.s6)
        .frame(minHeight: PocketIonSpec.Top.capsule)
        .background(AntigravityTheme.attachmentChipFill, in: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
    }

    private var label: Text {
        guard status == .failed else { return Text(words) }
        // The space before Retry doesn't break: the dot and the word go to the next line together.
        let what = Text(words).foregroundStyle(AntigravityTheme.statusErrorText)
        let retry = Text("·\u{00A0}" + PocketIonWords.retry(language)).foregroundStyle(AntigravityTheme.inkReading)
        return Text("\(what) \(retry)")
    }

    /// 200 %. Beyond that two lines are not enough on a small phone.
    private static let largestText = PocketIonTypography.Style.footnote.basePointSize * 2
}
