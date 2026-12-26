import SwiftUI
import AntigravityData

/// Multi-turn Side Question sheet (`v2-ios-side-question`, UE v3 Simple).
/// One focused surface: plain title + close, Q&A, single `Add to chat` action, and input capsule.
public struct SideQuestionSheetView: View {
    @Bindable private var store: AntigravitySessionStore
    @State private var draftText: String = ""
    @State private var isContentOccludedBelowComposer: Bool = false
    @State private var isUserScrolling: Bool = false
    @State private var voiceManager = VoiceInputManager()
    @Environment(\.dismiss) private var dismiss

    public init(store: AntigravitySessionStore) {
        self.store = store
    }

    private var lang: AppLanguage { store.appearancePreferences.language }
    private var isLiveDesktopUnsupported: Bool { !store.isVerificationMode }

    private var trimmedDraft: String {
        draftText.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public var body: some View {
        VStack(spacing: 0) {
            sheetHeader
                .padding(.horizontal, 18)
                .padding(.top, PocketIonSpacing.s14)
                .padding(.bottom, PocketIonSpacing.s10)

            ScrollViewReader { scrollProxy in
                ScrollView(.vertical, showsIndicators: true) {
                    LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                        if isLiveDesktopUnsupported {
                            Text(
                                PocketIonComputerWords.fill(
                                    lang.t("Side questions aren’t available on {name} yet.", "{name} 暂不支持旁路提问。"),
                                    store.openConversationComputerName(lang),
                                    lang
                                )
                            )
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                        }

                        if store.sideQuestionThread.messages.isEmpty {
                            if !isLiveDesktopUnsupported {
                                Text(
                                    lang.t(
                                        "Answers stay here unless you add them to the conversation.",
                                        "回答只留在这里，除非你主动添加到对话。"
                                    )
                                )
                                .font(.system(size: 14))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .fixedSize(horizontal: false, vertical: true)
                                .padding(.top, PocketIonSpacing.s8)
                            }
                        } else {
                            let messages = store.sideQuestionThread.messages
                            let lastAssistantId = messages.last(where: { !$0.isUser })?.id
                            ForEach(messages) { msg in
                                if msg.isUser {
                                    Text(msg.text)
                                        .pocketIonFont(.subhead, maxPointSize: 18)
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .fixedSize(horizontal: false, vertical: true)
                                        .padding(.horizontal, PocketIonSpacing.s14)
                                        .padding(.vertical, PocketIonSpacing.s10)
                                        .background(
                                            AntigravityTheme.surfaceBubble,
                                            in: UnevenRoundedRectangle(
                                                topLeadingRadius: 20,
                                                bottomLeadingRadius: 20,
                                                bottomTrailingRadius: 6,
                                                topTrailingRadius: 20,
                                                style: .continuous
                                            )
                                        )
                                        .frame(maxWidth: .infinity, alignment: .trailing)
                                        .id(msg.id)
                                } else {
                                    VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                                        AntigravityMarkdownView(
                                            markdown: msg.text,
                                            variant: .assistant,
                                            store: store
                                        )
                                        .contentShape(
                                            .contextMenuPreview,
                                            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                                        )
                                        .contextMenu {
                                            Button {
                                                MarkdownClipboardHelper.copyText(msg.text)
                                            } label: {
                                                Label(lang.t("Copy", "复制"), systemImage: "doc.on.doc")
                                            }
                                        } preview: {
                                            ChatMessageContextPreviewCard(
                                                style: .assistant,
                                                text: ChatMessageContextPreviewFormatter.assistantExcerpt(from: msg.text)
                                            )
                                        }

                                        if msg.id == lastAssistantId {
                                            assistantActionRow
                                        }
                                    }
                                    .id(msg.id)
                                }
                            }
                        }

                        if store.sideQuestionThread.isStreaming {
                            HStack(spacing: PocketIonSpacing.s8) {
                                PocketIonRingSpinner(
                                    isLoading: true,
                                    size: 13
                                )
                                Text(lang.t("Thinking…", "正在思考…"))
                                    .pocketIonFont(.footnote, maxPointSize: 16)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                        }

                        Color.clear
                            .frame(maxWidth: .infinity)
                            .frame(height: 1)
                            .id("side-question-bottom-anchor")
                    }
                    .padding(.horizontal, 18)
                    .padding(.vertical, PocketIonSpacing.s8)
                }
                .defaultScrollAnchor(
                    store.sideQuestionThread.messages.isEmpty ? nil : .bottom,
                    for: .initialOffset
                )
                .scrollDismissesKeyboard(.interactively)
                .antigravityDismissKeyboardOnTap()
                .antigravitySoftVerticalScrollEdges()
                .antigravityTrackBottomOcclusion(
                    isOccluded: $isContentOccludedBelowComposer,
                    isUserScrolling: $isUserScrolling
                )
                .antigravityScrollToBottomOverlay(
                    isVisible: isContentOccludedBelowComposer && !store.sideQuestionThread.messages.isEmpty,
                    scrollProxy: scrollProxy,
                    bottomAnchorId: "side-question-bottom-anchor",
                    isUserScrolling: isUserScrolling,
                    accessibilityLabel: lang.t("Scroll to bottom", "滚动到底部"),
                    accessibilityIdentifier: "btn-side-question-scroll-to-bottom"
                )
            }

            bottomInputCapsule
                .padding(.horizontal, 18)
                .padding(.top, PocketIonSpacing.s10)
                .padding(.bottom, PocketIonSpacing.s16)
        }
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .pocketIonModalSheetPresentation(preset: .mediumLarge)
        .onDisappear {
            voiceManager.stopRecording()
        }
        .accessibilityIdentifier("sheet_side_question")
    }

    // MARK: - Plain Header (`Side question` + Close `✕`)

    private var sheetHeader: some View {
        HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
            Text(lang.t("Side question", "旁路提问"))
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityAddTraits(.isHeader)

            PocketIonSheetNestedIconButton(
                systemImage: "xmark",
                diameter: 36,
                iconSize: 14,
                iconWeight: .bold,
                accessibilityLabel: PocketIonWords.close(lang),
                accessibilityIdentifier: "btn_close_side_question"
            ) {
                store.presentedSheet = nil
                dismiss()
            }
        }
    }

    // MARK: - Single Action (`↑ Add to conversation`)

    private var assistantActionRow: some View {
        HStack(spacing: 0) {
            PocketIonSheetNestedPillButton(
                lang.t("Add to conversation", "添加到对话"),
                leadingSystemImage: "arrow.up",
                foregroundColor: AntigravityTheme.inkReading,
                height: PocketIonMetrics.Button.compactHeight,
                accessibilityIdentifier: "btn_insert_btw_into_main"
            ) {
                store.insertSideQuestionAnswerIntoMain()
                dismiss()
            }

            Spacer(minLength: 0)
        }
    }

    // MARK: - Bottom 50pt Glass Input Capsule

    private var bottomInputCapsule: some View {
        let hasText = !trimmedDraft.isEmpty
        let placeholder = isLiveDesktopUnsupported
            ? lang.t("Unavailable on this computer", "这台电脑暂不支持")
            : lang.t("Ask without stopping the agent", "不打断 Agent 直接提问")
        return HStack(spacing: PocketIonSpacing.s4) {
            TextField(
                placeholder,
                text: $draftText,
                prompt: Text(placeholder).foregroundStyle(AntigravityTheme.inkMuted),
                axis: .vertical
            )
            .lineLimit(1...PocketIonMetrics.Composer.maxVisibleLines)
            .pocketIonFont(.subhead, maxPointSize: 18)
            .foregroundStyle(AntigravityTheme.inkReading)
            .disabled(isLiveDesktopUnsupported)
            .submitLabel(.send)
            .onSubmit {
                sendCurrentSideQuestion()
            }
            .accessibilityIdentifier("input_side_question")

            if hasText && !isLiveDesktopUnsupported {
                Button {
                    AntigravityHaptics.lightImpact()
                    sendCurrentSideQuestion()
                } label: {
                    Image(systemName: "arrow.up")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                        .frame(width: 40, height: 40)
                        .background(AntigravityTheme.monochromeCTABackground, in: Circle())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.92))
                .accessibilityLabel(lang.t("Send side question", "发送旁路问题"))
                .accessibilityIdentifier("btn_send_side_question")
            } else {
                Button {
                    guard !isLiveDesktopUnsupported else { return }
                    AntigravityHaptics.selection()
                    voiceManager.toggleRecording(
                        existingDraft: draftText,
                        appLanguage: lang,
                        contextTextHint: nil
                    ) { updated in
                        draftText = updated
                    }
                } label: {
                    Image(systemName: voiceManager.isRecording ? "stop.fill" : "mic")
                        .font(.system(size: voiceManager.isRecording ? 13 : 18, weight: .medium))
                        .foregroundStyle(
                            voiceManager.isRecording
                                ? AntigravityTheme.statusError
                                : AntigravityTheme.inkSecondary
                        )
                        .frame(width: 40, height: 40)
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .disabled(isLiveDesktopUnsupported)
                .opacity(isLiveDesktopUnsupported ? 0.45 : 1.0)
                .accessibilityLabel(
                    voiceManager.isRecording
                        ? lang.t("Stop voice input", "停止语音输入")
                        : lang.t("Voice input", "语音输入")
                )
                .accessibilityIdentifier("btn_send_side_question")
            }
        }
        .padding(.leading, PocketIonSpacing.s16)
        .padding(.trailing, 5)
        .padding(.vertical, 5)
        .frame(minHeight: PocketIonMetrics.Composer.pillHeight)
        .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
    }

    private func sendCurrentSideQuestion() {
        guard !isLiveDesktopUnsupported else { return }
        let q = trimmedDraft
        guard !q.isEmpty else { return }
        voiceManager.stopRecording()
        draftText = ""
        store.sendSideQuestion(q)
    }
}
