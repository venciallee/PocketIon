import SwiftUI
import AntigravityData

/// A question beside the conversation (`v2-ios-side-question`). The answer stays here until it is added to the conversation.
public struct SideQuestionSheetView: View {
    @Bindable private var store: AntigravitySessionStore
    @State private var draftText: String = ""
    @State private var voiceManager = VoiceInputManager()
    @State private var messageTextSelectionPresentation: MessageTextSelectionPresentation? = nil
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private static let end = "side-question-bottom-anchor"

    public init(store: AntigravitySessionStore) {
        self.store = store
    }

    private var lang: AppLanguage { store.appearancePreferences.language }
    private var isLiveDesktopUnsupported: Bool { !store.isSideQuestionSupportedForActiveConversation }
    private var messages: [SideQuestionMessage] { store.sideQuestionThread.messages }

    private var trimmedDraft: String {
        draftText.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public var body: some View {
        ScrollViewReader { scroll in
            sheet
                .task { scroll.scrollTo(Self.end, anchor: .bottom) }
                .onChange(of: messages.count) { _, _ in
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        scroll.scrollTo(Self.end, anchor: .bottom)
                    }
                }
        }
        #if os(iOS)
        .fullScreenCover(item: $messageTextSelectionPresentation) { presentation in
            MessageTextSelectionView(
                text: presentation.text,
                onClose: { messageTextSelectionPresentation = nil }
            )
            .environment(\.appLanguage, lang)
            .environment(\.pocketIonToastStore, store)
        }
        #else
        .sheet(item: $messageTextSelectionPresentation) { presentation in
            MessageTextSelectionView(
                text: presentation.text,
                onClose: { messageTextSelectionPresentation = nil }
            )
            .environment(\.appLanguage, lang)
            .environment(\.pocketIonToastStore, store)
        }
        #endif
        .onDisappear {
            voiceManager.stopRecording()
        }
    }

    private var sheet: some View {
        PocketIonModalSheet(
            .list,
            header: .title(lang.t("Side question", "旁路提问")),
            state: state,
            isDirty: !trimmedDraft.isEmpty,
            lastRow: isLiveDesktopUnsupported && !messages.isEmpty ? .note(unsupported) : nil,
            identifiers: .init(close: "btn_close_side_question"),
            onClose: { store.presentedSheet = nil }
        ) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                ForEach(messages) { message in
                    if message.isUser { question(message) } else { answer(message) }
                }
                if store.sideQuestionThread.isStreaming { thinking }
                Color.clear
                    .frame(height: 1)
                    .id(Self.end)
            }
        } pinned: {
            VStack(spacing: PocketIonSpacing.s8) {
                if messages.contains(where: { !$0.isUser }) && !store.sideQuestionThread.isStreaming {
                    PocketIonSheetPinnedButton(
                        lang.t("Add to conversation", "添加到对话"),
                        accessibilityIdentifier: "btn_insert_btw_into_main"
                    ) {
                        store.insertSideQuestionAnswerIntoMain()
                        dismiss()
                    }
                }
                bottomInputCapsule
            }
        }
        .accessibilityIdentifier("sheet_side_question")
    }

    private var unsupported: String {
        named(lang.t("Side questions aren’t available on {name} yet.", "{name} 暂不支持旁路提问。"))
    }

    private func named(_ sentence: String) -> String {
        PocketIonComputerWords.fill(sentence, store.openConversationComputerName(lang), lang)
    }

    private var state: PocketIonSheetState {
        guard messages.isEmpty, !store.sideQuestionThread.isStreaming else { return .content }
        return .empty(
            title: lang.t("No side question yet", "还没有旁路提问"),
            message: isLiveDesktopUnsupported
                ? unsupported
                : lang.t("Answers stay here unless you add them to the conversation.", "回答只留在这里，除非你主动添加到对话。")
        )
    }

    // MARK: - What was asked and answered

    private func question(_ message: SideQuestionMessage) -> some View {
        Text(message.text)
            .pocketIonFont(.subhead, maxPointSize: 18)
            .foregroundStyle(AntigravityTheme.inkReading)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s12)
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
            .contentShape(
                .contextMenuPreview,
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
            )
            .contextMenu {
                Button {
                    MarkdownClipboardHelper.copyText(message.text)
                } label: {
                    Label(lang.t("Copy", "复制"), systemImage: "doc.on.doc")
                }
                Button {
                    messageTextSelectionPresentation = MessageTextSelectionPresentation(
                        text: message.text,
                        allowsQuote: false
                    )
                } label: {
                    Label(PocketIonWords.selectText(lang), systemImage: "selection.pin.in.out")
                }
            } preview: {
                ChatMessageContextPreviewCard(
                    style: .user,
                    text: ChatMessageContextPreviewFormatter.userExcerpt(
                        promptText: message.text,
                        isChinese: lang == .zhHans
                    )
                )
            }
            .frame(maxWidth: .infinity, alignment: .trailing)
    }

    private func answer(_ message: SideQuestionMessage) -> some View {
        AntigravityMarkdownView(markdown: message.text, variant: .assistant, store: store)
            .contentShape(
                .contextMenuPreview,
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
            )
            .contextMenu {
                Button {
                    MarkdownClipboardHelper.copyText(message.text)
                } label: {
                    Label(lang.t("Copy", "复制"), systemImage: "doc.on.doc")
                }
                Button {
                    messageTextSelectionPresentation = MessageTextSelectionPresentation(
                        text: message.text,
                        allowsQuote: false
                    )
                } label: {
                    Label(PocketIonWords.selectText(lang), systemImage: "selection.pin.in.out")
                }
            } preview: {
                ChatMessageContextPreviewCard(
                    style: .assistant,
                    text: ChatMessageContextPreviewFormatter.assistantExcerpt(from: message.text)
                )
            }
    }

    private var thinking: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            PocketIonRingSpinner(size: PocketIonSpec.Ring.inline)
            Text(PocketIonWords.nowThinking(lang))
                .pocketIonFont(.footnote)
                .foregroundStyle(AntigravityTheme.inkSecondary)
        }
    }

    // MARK: - Asking

    private var bottomInputCapsule: some View {
        let hasText = !trimmedDraft.isEmpty
        let placeholder = isLiveDesktopUnsupported
            ? named(lang.t("Not available on {name} yet", "{name} 暂不支持"))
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
                    AntigravityHaptics.sent()
                    sendCurrentSideQuestion()
                } label: {
                    Image(systemName: "arrow.up")
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .bold))
                        .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                        .frame(
                            width: PocketIonMetrics.GlassControl.iconButtonSize,
                            height: PocketIonMetrics.GlassControl.iconButtonSize
                        )
                        .background(AntigravityTheme.monochromeCTABackground, in: Circle())
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .accessibilityLabel(lang.t("Send side question", "发送旁路问题"))
                .accessibilityIdentifier("btn_send_side_question")
            } else {
                Button {
                    guard !isLiveDesktopUnsupported else { return }
                    AntigravityHaptics.sent()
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
                        .frame(
                            width: PocketIonMetrics.GlassControl.iconButtonSize,
                            height: PocketIonMetrics.GlassControl.iconButtonSize
                        )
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
        .padding(.trailing, PocketIonSpacing.s4)
        .padding(.vertical, PocketIonSpacing.s4)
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
