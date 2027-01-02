import AntigravityData
import SwiftUI

// What the page of an ask is made of below the command: Deny, Hold to allow, and the lock with its reason.

/// The words of a button, and a ring in their place once its answer is on its way for longer than a moment.
struct WatchSendingLabel<Words: View>: View {
    let isSending: Bool
    let tint: Color
    @ViewBuilder let words: Words
    @State private var showsRing = false

    var body: some View {
        words
            .opacity(showsRing ? 0 : 1)
            .overlay { if showsRing { WatchProgressRing(size: PocketIonSpec.Ring.row, tint: tint) } }
            .task(id: isSending) {
                guard isSending else { return showsRing = false }
                do { try await Task.sleep(for: .seconds(PocketIonSpec.Wait.show)) } catch { return }
                showsRing = true
            }
    }
}

/// Hold to allow: white, 40 high, filled with green from the left in 0.85 s. Let go early, and it drains.
/// `onConfirm` says whether the answer has arrived. Until then the button stays full, and after a no it drains as
/// well, so that green never stays for something that wasn't allowed. What it feels like then is up to `onConfirm`.
public struct WatchHoldToConfirmButton: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.watchLanguage) private var language
    private let title: String
    private let holdDuration: TimeInterval
    private let isEnabled: Bool
    private let allowsTapCompletion: Bool
    private let previewProgress: Double?
    private let accessibilityId: String
    private let onConfirm: @MainActor () async -> Bool

    @State private var holdProgress: Double = 0
    @State private var isPressing = false
    /// The finger that has filled it is still down. It has to be lifted before it can hold again.
    @State private var isSpent = false
    @State private var isSending = false
    @State private var lastHapticStep = 0
    @State private var holdTask: Task<Void, Never>?

    public init(
        _ title: String,
        holdDuration: TimeInterval = WatchMotion.holdToAllowDuration,
        isEnabled: Bool = true,
        allowsTapCompletion: Bool = false,
        previewProgress: Double? = nil,
        accessibilityId: String,
        onConfirm: @escaping @MainActor () async -> Bool
    ) {
        self.title = title
        self.holdDuration = max(0.25, holdDuration)
        self.isEnabled = isEnabled
        self.allowsTapCompletion = allowsTapCompletion
        self.previewProgress = previewProgress
        self.accessibilityId = accessibilityId
        self.onConfirm = onConfirm
    }

    private var displayedProgress: Double {
        min(max(previewProgress ?? holdProgress, 0.0), 1.0)
    }

    private var canHold: Bool { isEnabled && !isSending && !allowsTapCompletion && previewProgress == nil }

    public var body: some View {
        Button {
            if isEnabled, !isSending, allowsTapCompletion { complete() }
        } label: {
            ZStack {
                Capsule()
                    .fill(WatchTheme.ink)

                // A straight edge: only the button's shape is round.
                Rectangle()
                    .fill(WatchTheme.emerald)
                    .scaleEffect(x: displayedProgress, y: 1.0, anchor: .leading)

                WatchSendingLabel(isSending: isSending, tint: WatchTheme.v2InkOnPrimaryCTA) {
                    Text(title)
                        .watchFont(.act, weight: .semibold)
                        // Beside Deny the words are wider than a 40 mm Watch, and what a hold does is never cut.
                        .lineLimit(WatchTypography.isCompactWatch ? 2 : 1)
                        .multilineTextAlignment(.center)
                        .minimumScaleFactor(WatchTypography.isCompactWatch ? Self.smallestInTwoLines : WatchTypography.shrink)
                        .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
                }
                .padding(.horizontal, WatchMetrics.sibling)
            }
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.button)
            .clipShape(Capsule())
            .contentShape(Capsule())
            .scaleEffect(isPressing && !reduceMotion ? WatchMotion.pressScale : 1.0)
            .opacity(isEnabled ? 1.0 : Self.dimmed)
        }
        .buttonStyle(.plain)
        .disabled(!isEnabled)
        .watchTouch(
            onMove: { _ in
                if canHold, !isPressing, !isSpent { beginHold() }
            },
            onLift: { _ in endHold() },
            // A call or the wrist that goes down: nobody holds it any more.
            onLoss: endHold
        )
        // No Double Tap: two fingers that touch by chance are not a finger that is held.
        .accessibilityLabel(title)
        .accessibilityValue(isSending ? PocketIonWords.sending(language) : "\(Int((displayedProgress * 100).rounded()))%")
        .accessibilityHint(PocketIonWords.doubleTapAndHold(language))
        .accessibilityIdentifier(accessibilityId)
        .onDisappear { drain(animated: false) }
    }

    static var dimmed: Double { 0.45 }
    /// Two lines of the largest text are higher than the button.
    private static var smallestInTwoLines: CGFloat { 0.6 }

    private func endHold() {
        isSpent = false
        if isPressing { drain(animated: true) }
    }

    private func beginHold() {
        holdTask?.cancel()
        isPressing = true
        lastHapticStep = 0
        WatchHaptics.click()

        let startDate = Date()
        let duration = holdDuration
        holdTask = Task { @MainActor in
            while !Task.isCancelled {
                let fraction = min(1.0, Date().timeIntervalSince(startDate) / duration)
                holdProgress = fraction

                // Tactile progress ticks at 25%, 50%, 75% while holding.
                let step = Int((fraction * 4.0).rounded(.down))
                if step > lastHapticStep && step < 4 {
                    lastHapticStep = step
                    WatchHaptics.click()
                }
                if fraction >= 1.0 {
                    isSpent = true
                    complete()
                    return
                }
                try? await Task.sleep(for: .milliseconds(16))
            }
        }
    }

    private func drain(animated: Bool) {
        holdTask?.cancel()
        holdTask = nil
        isPressing = false
        lastHapticStep = 0
        withAnimation(animated ? WatchMotion.adaptive(WatchMotion.leave, reduceMotion: reduceMotion) : nil) {
            holdProgress = 0
        }
    }

    private func complete() {
        holdTask = nil
        isPressing = false
        holdProgress = 1.0
        isSending = true
        // The last tick. `success` comes when the computer has it.
        WatchHaptics.click()
        // Not tied to the page: an answer that is on its way arrives, also when you go back.
        Task { @MainActor in
            let hasArrived = await onConfirm()
            isSending = false
            if !hasArrived { drain(animated: true) }
        }
    }
}

/// Deny: glass, as high as Hold to allow. `onDeny` says whether the answer has arrived.
struct WatchDenyButton: View {
    @Environment(\.watchLanguage) private var language
    let isSending: Bool
    let isEnabled: Bool
    let action: () -> Void

    private static var width: CGFloat {
        WatchTypography.screenWidth < WatchPillMetrics.shortWordsBelow ? 50 : 60
    }

    var body: some View {
        Button(action: action) {
            WatchSendingLabel(isSending: isSending, tint: WatchTheme.ink) {
                Text(PocketIonWords.deny(language))
                    .watchFont(.act, weight: .semibold)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(1)
                    .minimumScaleFactor(WatchTypography.shrink)
            }
            .padding(.horizontal, WatchMetrics.pair)
            .frame(width: Self.width, height: WatchMetrics.button)
            .background(WatchGlassCapsuleBackground())
            .opacity(isEnabled ? 1 : WatchHoldToConfirmButton.dimmed)
        }
        .buttonStyle(WatchTactileButtonStyle())
        .disabled(!isEnabled || isSending)
        .accessibilityLabel(PocketIonWords.deny(language))
        .accessibilityValue(isSending ? PocketIonWords.sending(language) : "")
        .accessibilityIdentifier("watch.approval.deny")
    }
}

/// On iPhone: white primary capsule beside Deny when the Watch can't show everything to allow.
/// Loses its phone sign first when the words need the room, then takes `onIPhoneShort`.
struct WatchOnIPhoneButton: View {
    @Environment(\.watchLanguage) private var language
    let isEnabled: Bool
    var accessibilityId: String = "watch.approval.openOnPhone"
    let action: () -> Void

    private var title: String { PocketIonWords.onIPhone(language) }
    private var shortTitle: String { PocketIonWords.onIPhoneShort(language) }

    var body: some View {
        Button(action: action) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 6) {
                    Image(systemName: "iphone")
                        .watchSign(13)
                        .accessibilityHidden(true)
                    Text(title)
                        .watchFont(.act, weight: .semibold)
                        .lineLimit(1)
                }
                .fixedSize(horizontal: true, vertical: false)

                Text(title)
                    .watchFont(.act, weight: .semibold)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)

                Text(shortTitle)
                    .watchFont(.act, weight: .semibold)
                    .lineLimit(1)
                    .watchShrinkingName(toNormalSize: true)
            }
            .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
            .padding(.horizontal, WatchMetrics.pair)
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.button)
            .background(Capsule().fill(WatchTheme.ink))
            .opacity(isEnabled ? 1 : WatchHoldToConfirmButton.dimmed)
        }
        .buttonStyle(WatchTactileButtonStyle())
        .disabled(!isEnabled)
        .watchPrimaryDoubleTap(enabled: isEnabled)
        .accessibilityLabel(title)
        .accessibilityIdentifier(accessibilityId)
    }
}

/// In place of the approval buttons while any part of the way from the Watch to the computer is broken:
/// one grey capsule over the whole width, sign in coral, words soft, nothing to press.
public struct WatchLockedApprovalDock: View {
    @Environment(\.watchLanguage) private var language
    private let linkState: WatchLinkState

    public init(linkState: WatchLinkState) {
        self.linkState = linkState
    }

    private var caption: String {
        linkState.dockWords(language) ?? PocketIonWords.noIPhone(language)
    }

    private var spokenReason: String {
        linkState.blockedWords(language) ?? PocketIonWords.needsIPhoneToApprove(language)
    }

    public var body: some View {
        HStack(spacing: 7) {
            Image(systemName: linkState.approvalBlockedSymbolName)
                .watchSign(13)
                .foregroundStyle(WatchTheme.coral)
                .accessibilityHidden(true)
            Text(caption)
                .watchFont(.act, weight: .semibold)
                .foregroundStyle(WatchTheme.soft)
                .lineLimit(1)
                .minimumScaleFactor(WatchTypography.shrink)
        }
        .padding(.horizontal, WatchMetrics.padding)
        .frame(maxWidth: .infinity)
        .frame(height: WatchMetrics.button)
        .background(Capsule().fill(WatchTheme.locked))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spokenReason)
        .accessibilityAddTraits(.isStaticText)
        .accessibilityIdentifier("watch.approval.blockedReason")
    }
}
