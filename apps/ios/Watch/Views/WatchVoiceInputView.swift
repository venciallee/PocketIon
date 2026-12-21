import SwiftUI
import AntigravityData

/// Screen `W07_VOICE_INPUT` (Board `152_Watch_语音` & Motion `159_动效_语音输入`): Watch · 语音输入
/// Matches Board `152` 1:1 above the fold: centered `"Reply to"` + tappable target session selector,
/// `40pt` monochrome 11-bar OLED waveform (with Reduce Motion single-bar level meter fallback),
/// centered quoted transcript (`#D4D6DA` confirmed + `#9A9CA2` tentative tail, honest to Path A capture),
/// and symmetric `42pt` translucent Cancel (`×`) + filled monochrome Send (`↑`) circular buttons.
/// Secondary voice engine controls (Stop/Mic, Mute, Speaker TTS, Phase pill) live in a clean
/// below-the-fold Digital Crown shelf, while `.interrupted` surfaces `Paused` + `Resume` directly in view.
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
            return store.voiceEngine.isMuted ? .neutral : .ionBlue
        case .thinking:
            return .ionBlue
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
        ScrollView {
            VStack(spacing: WatchSpacing.md) {
                // Primary 1:1 Above-the-Fold Frame (`152_Watch_语音`)
                VStack(spacing: 0) {
                    centeredTargetHeader
                        .padding(.top, WatchSpacing.lgPlus)

                    Spacer(minLength: WatchSpacing.md)

                    VStack(spacing: WatchSpacing.lg) {
                        if let offlineChip = targetLinkState.voiceQueueChipText {
                            offlineQueueChip(text: offlineChip, symbol: targetLinkState.approvalBlockedSymbolName)
                        } else {
                            stateVisualArea
                        }
                        transcriptArea
                    }
                    .padding(.horizontal, WatchMetrics.contentHorizontalInset)

                    Spacer(minLength: WatchSpacing.md)

                    bottomActionPair
                        .padding(.bottom, WatchSpacing.lgPlus)
                }
                .frame(maxWidth: .infinity)
                .containerRelativeFrame(.vertical)

                // Below-the-Fold Path A Voice Controls Shelf (Stop/Mic, Mute, TTS Speaker, Phase Status)
                secondaryControlsShelf
                    .padding(.horizontal, WatchMetrics.contentHorizontalInset)
                    .padding(.bottom, WatchMetrics.scrollBottomClearanceList)
            }
        }
        .contentMargins(.vertical, 0, for: .scrollContent)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .watchBackdrop()
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .toolbar(.hidden, for: .automatic)
    }

    // MARK: - Centered Target Selector (`152`: "Reply to" + "Add rate limiter ⌄")

    private var centeredTargetHeader: some View {
        VStack(spacing: WatchSpacing.xxs) {
            Text(store.isVoiceNewTask ? "Start" : "Reply to")
                .font(WatchTypography.voiceTargetCaption)
                .foregroundStyle(WatchTheme.v2InkSecondary)
                .lineLimit(1)

            Button {
                WatchHaptics.click()
                store.cycleVoiceTargetSession()
            } label: {
                HStack(spacing: WatchMetrics.bulletGap) {
                    Text(targetTitle)
                        .font(WatchTypography.voiceTargetTitle)
                        .foregroundStyle(WatchTheme.v2InkPrimary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    Image(systemName: "chevron.down")
                        .font(.system(size: WatchMetrics.trailingChevronSize, weight: .bold))
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                }
                .padding(.horizontal, WatchSpacing.sm)
                .padding(.vertical, WatchSpacing.xxs)
                .contentShape(Rectangle())
            }
            .buttonStyle(WatchTactileButtonStyle())
            .accessibilityIdentifier("watch.voice.targetSelector")
        }
        .padding(.horizontal, WatchMetrics.contentHorizontalInset)
    }

    // MARK: - Offline Queue Chip (`v2-watch-voice-offline`)

    private func offlineQueueChip(text: String, symbol: String) -> some View {
        HStack(spacing: 6) {
            Image(systemName: symbol)
                .font(.system(size: 11.5, weight: .semibold))
                .foregroundStyle(WatchTheme.v2InkSecondary)
            Text(text)
                .font(WatchTypography.metaCompact)
                .fontWeight(.semibold)
                .foregroundStyle(WatchTheme.v2InkSecondary)
                .lineLimit(1)
                .minimumScaleFactor(0.85)
        }
        .padding(.horizontal, 10)
        .frame(height: 26)
        .background(WatchGlassCapsuleBackground())
        .accessibilityIdentifier("watch.voice.offlineChip")
    }

    // MARK: - Waveform & Path A Phase Visual (`152` + `159`)

    @ViewBuilder
    private var stateVisualArea: some View {
        switch activePhase {
        case .thinking:
            HStack(spacing: WatchMetrics.contentStackGap) {
                WatchProgressRing(
                    progress: nil,
                    size: WatchMetrics.markHeaderRingSize,
                    tint: WatchTheme.v2InkGlyph,
                    isAnimated: !store.isVerificationMode
                )
                Text("Thinking")
                    .font(WatchTypography.cardHeader)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
            }
            .frame(height: WatchMetrics.voiceWaveformHeight)

        case .speaking:
            WatchVoiceWaveformView(
                isListening: !store.isVerificationMode,
                level: 0.85,
                isVerificationMode: store.isVerificationMode
            )

        case .interrupted:
            VStack(spacing: WatchSpacing.xs) {
                WatchStatusPill(
                    "Paused",
                    tone: .amber,
                    systemName: "pause.fill"
                )
                Text(store.voiceEngine.statusHint ?? "Paused by audio interruption")
                    .font(WatchTypography.metaCompact)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
                    .lineLimit(1)
            }
            .frame(minHeight: WatchMetrics.voiceWaveformHeight)

        case .listening:
            WatchVoiceWaveformView(
                isListening: !store.voiceEngine.isMuted,
                level: currentAverageWaveformLevel,
                isVerificationMode: store.isVerificationMode
            )

        case .idle:
            WatchVoiceWaveformView(
                isListening: false,
                level: 0.65,
                isVerificationMode: true
            )
        }
    }

    // MARK: - Centered Quoted Transcript (`152` & `159`, Honest to Path A)

    @ViewBuilder
    private var transcriptArea: some View {
        if store.isVerificationMode || !store.combinedVoiceDraftText.isEmpty {
            (
                Text("\u{201C}")
                    .foregroundStyle(WatchTheme.v2InkBody)
                + Text(store.voiceCommittedText)
                    .foregroundStyle(WatchTheme.v2InkBody)
                + Text(store.voicePartialWord)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
                + Text("\u{201D}")
                    .foregroundStyle(WatchTheme.v2InkBody)
            )
            .font(WatchTypography.voiceTranscript)
            .lineSpacing(WatchTypography.bodyLineSpacing)
            .multilineTextAlignment(.center)
            .lineLimit(3)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity)
            .accessibilityIdentifier("watch.voice.transcript")
        } else if activePhase == .listening || activePhase == .thinking {
            Button {
                WatchHaptics.click()
                store.launchNativeWatchDictationFallback()
            } label: {
                Text(
                    activePhase == .thinking && store.canStreamVoiceToPhone
                        ? "Transcribing on iPhone…"
                        : (store.voiceEngine.isMuted ? "Microphone muted" : "Speak your instruction…")
                )
                .font(WatchTypography.voiceTranscript)
                .foregroundStyle(WatchTheme.v2InkSecondary)
                .multilineTextAlignment(.center)
                .lineLimit(2)
                .frame(maxWidth: .infinity)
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
            .font(WatchTypography.voiceTranscript)
            .foregroundStyle(WatchTheme.v2InkPrimary)
            .multilineTextAlignment(.center)
            .accessibilityIdentifier("watch.voice.dictationField")
        }
    }

    // MARK: - Symmetric 42pt Bottom Action Pair (`152`: Cancel `×` + Filled Monochrome Send `↑`)

    private var bottomActionPair: some View {
        HStack(spacing: WatchMetrics.voiceActionGap) {
            Button {
                WatchHaptics.click()
                onDismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: WatchMetrics.voiceCancelIconSize, weight: .semibold))
                    .foregroundStyle(WatchTheme.v2InkGlyph)
                    .frame(
                        width: WatchMetrics.voiceActionDiameter,
                        height: WatchMetrics.voiceActionDiameter
                    )
                    .background(
                        Circle()
                            .fill(WatchTheme.platterFill)
                    )
            }
            .buttonStyle(WatchTactileButtonStyle())
            .accessibilityLabel("Cancel")
            .accessibilityIdentifier("watch.voice.close")

            if activePhase == .interrupted {
                Button {
                    store.resumeVoiceSession()
                } label: {
                    Image(systemName: "play.fill")
                        .font(.system(size: WatchMetrics.voiceSendIconSize, weight: .bold))
                        .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
                        .frame(
                            width: WatchMetrics.voiceActionDiameter,
                            height: WatchMetrics.voiceActionDiameter
                        )
                        .background(
                            Circle()
                                .fill(WatchTheme.v2InkPrimary)
                        )
                }
                .buttonStyle(WatchTactileButtonStyle())
                .watchPrimaryDoubleTap()
                .accessibilityLabel("Resume")
                .accessibilityIdentifier("watch.voice.resumeButton")
            } else {
                Button {
                    store.submitVoiceReply()
                } label: {
                    Image(systemName: "arrow.up")
                        .font(.system(size: WatchMetrics.voiceSendIconSize, weight: .bold))
                        .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
                        .frame(
                            width: WatchMetrics.voiceActionDiameter,
                            height: WatchMetrics.voiceActionDiameter
                        )
                        .background(
                            Circle()
                                .fill(WatchTheme.v2InkPrimary)
                        )
                }
                .buttonStyle(WatchTactileButtonStyle())
                .watchPrimaryDoubleTap()
                .accessibilityLabel(targetLinkState.isOk ? "Send" : "Send, queues until iPhone is back")
                .accessibilityIdentifier("watch.voice.sendButton")
            }
        }
    }

    // MARK: - Below-the-Fold Path A Controls Shelf (Digital Crown Scroll)

    private var secondaryControlsShelf: some View {
        VStack(spacing: WatchMetrics.contentStackGap) {
            WatchStatusPill(
                activePhase.displayLabel,
                tone: phaseTone,
                showsDot: true,
                accessibilityId: "watch.voice.phaseBadge"
            )

            HStack(spacing: WatchMetrics.contentStackGap) {
                Button {
                    store.toggleVoiceCaptureOrStop()
                } label: {
                    Group {
                        if activePhase == .listening || store.isVoiceListening {
                            RoundedRectangle(cornerRadius: WatchMetrics.voiceBarCornerRadius, style: .continuous)
                                .fill(WatchTheme.v2InkPrimary)
                                .frame(width: WatchMetrics.badgeCompactIconSize, height: WatchMetrics.badgeCompactIconSize)
                        } else {
                            Image(systemName: "mic.fill")
                                .font(.system(size: WatchMetrics.badgeCompactIconSize, weight: .semibold))
                                .foregroundStyle(WatchTheme.v2InkPrimary)
                        }
                    }
                    .frame(width: WatchMetrics.compactCTAHeight, height: WatchMetrics.compactCTAHeight)
                    .background(Circle().fill(WatchTheme.platterFill))
                }
                .buttonStyle(WatchTactileButtonStyle())
                .accessibilityLabel(activePhase == .listening ? "Stop recording" : "Start recording")
                .accessibilityIdentifier("watch.voice.stopButton")

                Button {
                    store.toggleVoiceMute()
                } label: {
                    Image(systemName: store.voiceEngine.isMuted ? "mic.slash" : "mic")
                        .font(.system(size: WatchMetrics.badgeCompactIconSize, weight: .semibold))
                        .foregroundStyle(
                            store.voiceEngine.isMuted ? WatchTheme.slotCoralGlyph : WatchTheme.v2InkPrimary
                        )
                        .frame(width: WatchMetrics.compactCTAHeight, height: WatchMetrics.compactCTAHeight)
                        .background(Circle().fill(WatchTheme.platterFill))
                }
                .buttonStyle(WatchTactileButtonStyle())
                .accessibilityLabel(store.voiceEngine.isMuted ? "Unmute microphone" : "Mute microphone")
                .accessibilityIdentifier("watch.voice.muteButton")

                Button {
                    store.toggleVoiceFeedback()
                } label: {
                    Image(systemName: store.voiceEngine.isVoiceFeedbackEnabled ? "speaker.wave.2" : "speaker.slash")
                        .font(.system(size: WatchMetrics.badgeCompactIconSize, weight: .semibold))
                        .foregroundStyle(
                            store.voiceEngine.isVoiceFeedbackEnabled
                                ? WatchTheme.slotIonBlue
                                : WatchTheme.v2InkSecondary
                        )
                        .frame(width: WatchMetrics.compactCTAHeight, height: WatchMetrics.compactCTAHeight)
                        .background(Circle().fill(WatchTheme.platterFill))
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
