import SwiftUI
import AntigravityData

/// Screen `W07_VOICE_INPUT`: Watch v4 Voice Input built on `WatchFrame`, `WatchWords`, and `WatchMark`.
public struct WatchVoiceInputView: View {
    @Bindable public var store: WatchAppStore
    public var onDismiss: () -> Void

    public init(store: WatchAppStore, onDismiss: @escaping () -> Void) {
        self.store = store
        self.onDismiss = onDismiss
    }

    private var targetTitle: String {
        store.voiceTargetDisplayTitle
    }

    private var activePhase: WatchVoiceSessionPhase {
        store.voicePhase
    }

    private var targetLinkState: WatchLinkState {
        if let targetSession = store.voiceTargetSession {
            return store.linkState(for: targetSession)
        }
        return store.homeLinkState
    }

    private var phaseTone: WatchIconTone {
        switch activePhase {
        case .listening:
            return store.voiceEngine.isMuted ? .neutral : .blue
        case .thinking:
            return .blue
        case .speaking:
            return .emerald
        case .interrupted:
            return .amber
        case .idle:
            return .neutral
        }
    }

    private var currentAverageWaveformLevel: Double {
        if store.voiceEngine.isMuted {
            return 0.18
        }
        let snapshot = store.voiceEngine.latestWaveformLevelsSnapshot()
        guard !snapshot.isEmpty else { return 0.65 }
        let avg = snapshot.reduce(0.0) { $0 + Double($1) } / Double(snapshot.count)
        return max(0.25, min(1.15, avg * 1.15))
    }

    public var body: some View {
        WatchFrame(
            title: store.isVoiceNewTask ? "New task" : "Reply",
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "xmark",
                    accessibilityLabel: "Cancel",
                    accessibilityId: "watch.voice.close",
                    action: onDismiss
                )
            },
            rightControl: {
                primaryActionControl
            },
            bodyContent: {
                VStack(spacing: WatchMetrics.group) {
                    WatchWords(spacing: WatchMetrics.sibling) {
                        targetSelectorHeader

                        if let offlineChip = targetLinkState.voiceQueueChipText {
                            offlineQueueChip(text: offlineChip, symbol: targetLinkState.approvalBlockedSymbolName)
                        } else {
                            stateVisualArea
                        }

                        transcriptArea
                    }

                    secondaryControlsShelf
                        .padding(.horizontal, WatchMetrics.shapeEdge)
                }
            }
        )
    }

    // MARK: - Pinned Primary Send / Resume Control

    @ViewBuilder
    private var primaryActionControl: some View {
        if activePhase == .interrupted {
            Button {
                store.resumeVoiceSession()
            } label: {
                HStack(spacing: WatchMetrics.pair) {
                    Text("Resume")
                        .watchFont(.act, weight: .semibold)
                        .lineLimit(1)
                    Image(systemName: "play.fill")
                        .font(.system(size: 13, weight: .bold))
                }
                .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
                .padding(.horizontal, WatchMetrics.padding)
                .frame(height: WatchMetrics.control)
                .background(Capsule().fill(WatchTheme.ink))
            }
            .buttonStyle(WatchTactileButtonStyle())
            .watchPrimaryDoubleTap()
            .accessibilityLabel("Resume")
            .accessibilityIdentifier("watch.voice.resumeButton")
        } else {
            Button {
                store.submitVoiceReply()
            } label: {
                HStack(spacing: WatchMetrics.pair) {
                    Text("Send")
                        .watchFont(.act, weight: .semibold)
                        .lineLimit(1)
                    Image(systemName: "arrow.up")
                        .font(.system(size: 14, weight: .bold))
                }
                .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
                .padding(.horizontal, WatchMetrics.padding)
                .frame(height: WatchMetrics.control)
                .background(Capsule().fill(WatchTheme.ink))
            }
            .buttonStyle(WatchTactileButtonStyle())
            .watchPrimaryDoubleTap()
            .accessibilityLabel(targetLinkState.isOk ? "Send" : "Send, queues until iPhone is back")
            .accessibilityIdentifier("watch.voice.sendButton")
        }
    }

    // MARK: - Target Selector

    private var targetSelectorHeader: some View {
        Button {
            store.cycleVoiceTargetSession()
        } label: {
            HStack(spacing: WatchMetrics.pair) {
                Text(store.isVoiceNewTask ? "Start" : "Reply to")
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
                Text(targetTitle)
                    .watchFont(.glance, weight: .semibold)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(1)
                    .truncationMode(.tail)
                Image(systemName: "chevron.down")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundStyle(WatchTheme.soft)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier("watch.voice.targetSelector")
    }

    private func offlineQueueChip(text: String, symbol: String) -> some View {
        HStack(spacing: WatchMetrics.pair) {
            Image(systemName: symbol)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(WatchTheme.soft)
            Text(text)
                .watchFont(.glance, weight: .semibold)
                .foregroundStyle(WatchTheme.soft)
                .lineLimit(1)
                .minimumScaleFactor(0.85)
        }
        .padding(.horizontal, WatchMetrics.shapeEdge)
        .frame(height: WatchMetrics.control)
        .background(WatchGlassCapsuleBackground())
        .accessibilityIdentifier("watch.voice.offlineChip")
    }

    // MARK: - Waveform & Phase Visual

    @ViewBuilder
    private var stateVisualArea: some View {
        switch activePhase {
        case .thinking:
            HStack(spacing: WatchMetrics.sibling) {
                WatchMark.progress(nil, size: 18, tint: WatchTheme.ink, isAnimated: !store.isVerificationMode)
                Text("Thinking")
                    .watchFont(.act, weight: .semibold)
                    .foregroundStyle(WatchTheme.soft)
            }
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.button)

        case .speaking:
            WatchVoiceWaveformView(
                isListening: !store.isVerificationMode,
                level: 0.85,
                isVerificationMode: store.isVerificationMode
            )
            .frame(maxWidth: .infinity)

        case .interrupted:
            VStack(alignment: .leading, spacing: WatchMetrics.pair) {
                WatchStatusPill("Paused", tone: .amber, systemName: "pause.fill")
                Text(store.voiceEngine.statusHint ?? "Paused by audio interruption")
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
                    .lineLimit(1)
            }

        case .listening:
            WatchVoiceWaveformView(
                isListening: !store.voiceEngine.isMuted,
                level: currentAverageWaveformLevel,
                isVerificationMode: store.isVerificationMode
            )
            .frame(maxWidth: .infinity)

        case .idle:
            WatchVoiceWaveformView(
                isListening: false,
                level: 0.65,
                isVerificationMode: true
            )
            .frame(maxWidth: .infinity)
        }
    }

    // MARK: - Transcript

    @ViewBuilder
    private var transcriptArea: some View {
        if store.isVerificationMode || !store.combinedVoiceDraftText.isEmpty {
            (
                Text("\u{201C}")
                    .foregroundStyle(WatchTheme.ink)
                + Text(store.voiceCommittedText)
                    .foregroundStyle(WatchTheme.ink)
                + Text(store.voicePartialWord)
                    .foregroundStyle(WatchTheme.soft)
                + Text("\u{201D}")
                    .foregroundStyle(WatchTheme.ink)
            )
            .watchFont(.read)
            .lineSpacing(2)
            .lineLimit(3)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityIdentifier("watch.voice.transcript")
        } else if activePhase == .listening || activePhase == .thinking {
            Button {
                store.launchNativeWatchDictationFallback()
            } label: {
                Text(
                    activePhase == .thinking && store.canStreamVoiceToPhone
                        ? "Transcribing on iPhone…"
                        : (store.voiceEngine.isMuted ? "Microphone muted" : "Speak your instruction…")
                )
                .watchFont(.read)
                .foregroundStyle(WatchTheme.soft)
                .lineLimit(2)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .buttonStyle(WatchTactileButtonStyle())
            .accessibilityIdentifier("watch.voice.transcript")
        } else {
            TextField(
                "Tap to dictate…",
                text: Binding(
                    get: { store.voiceCommittedText },
                    set: { newValue in
                        store.voiceCommittedText = newValue
                        store.voicePartialWord = ""
                    }
                )
            )
            .watchFont(.read)
            .foregroundStyle(WatchTheme.ink)
            .accessibilityIdentifier("watch.voice.dictationField")
        }
    }

    // MARK: - Path A Voice Controls Shelf

    private var secondaryControlsShelf: some View {
        VStack(spacing: WatchMetrics.sibling) {
            WatchStatusPill(
                activePhase.displayLabel,
                tone: phaseTone,
                showsDot: true,
                accessibilityId: "watch.voice.phaseBadge"
            )

            HStack(spacing: WatchMetrics.sibling) {
                Button {
                    store.toggleVoiceCaptureOrStop()
                } label: {
                    Group {
                        if activePhase == .listening || store.isVoiceListening {
                            RoundedRectangle(cornerRadius: 2, style: .continuous)
                                .fill(WatchTheme.ink)
                                .frame(width: 12, height: 12)
                        } else {
                            Image(systemName: "mic.fill")
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(WatchTheme.ink)
                        }
                    }
                    .frame(width: WatchMetrics.control, height: WatchMetrics.control)
                    .background(Circle().fill(WatchTheme.platter))
                }
                .buttonStyle(WatchTactileButtonStyle())
                .accessibilityLabel(activePhase == .listening ? "Stop recording" : "Start recording")
                .accessibilityIdentifier("watch.voice.stopButton")

                Button {
                    store.toggleVoiceMute()
                } label: {
                    Image(systemName: store.voiceEngine.isMuted ? "mic.slash" : "mic")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(store.voiceEngine.isMuted ? WatchTheme.coral : WatchTheme.ink)
                        .frame(width: WatchMetrics.control, height: WatchMetrics.control)
                        .background(Circle().fill(WatchTheme.platter))
                }
                .buttonStyle(WatchTactileButtonStyle())
                .accessibilityLabel(store.voiceEngine.isMuted ? "Unmute microphone" : "Mute microphone")
                .accessibilityIdentifier("watch.voice.muteButton")

                Button {
                    store.toggleVoiceFeedback()
                } label: {
                    Image(systemName: store.voiceEngine.isVoiceFeedbackEnabled ? "speaker.wave.2" : "speaker.slash")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(store.voiceEngine.isVoiceFeedbackEnabled ? WatchTheme.blue : WatchTheme.soft)
                        .frame(width: WatchMetrics.control, height: WatchMetrics.control)
                        .background(Circle().fill(WatchTheme.platter))
                }
                .buttonStyle(WatchTactileButtonStyle())
                .accessibilityLabel(
                    store.voiceEngine.isVoiceFeedbackEnabled ? "Mute voice feedback" : "Enable voice feedback"
                )
                .accessibilityIdentifier("watch.voice.speakerToggle")
            }
        }
        .frame(maxWidth: .infinity)
    }
}
