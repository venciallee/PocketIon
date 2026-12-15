import SwiftUI
import AntigravityData

/// Multi-turn `/btw` Read-Only Side Question sheet (Board `047_iOS_btw_旁路提问`).
/// Keeps main conversation context clean while letting the user insert answers on demand.
public struct SideQuestionSheetView: View {
    @Bindable private var store: AntigravitySessionStore
    @State private var draftText: String = ""
    @State private var didCopyLatest: Bool = false
    @State private var isContentOccludedBelowComposer: Bool = false
    @State private var isUserScrolling: Bool = false
    @State private var voiceManager = VoiceInputManager()
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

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
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s14)
                .padding(.bottom, PocketIonSpacing.s10)

            if isLiveDesktopUnsupported {
                PocketIonSheetNestedCard {
                    HStack(alignment: .top, spacing: PocketIonSpacing.s10) {
                        Image(systemName: "info.circle.fill")
                            .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                            .foregroundStyle(PocketIonAccentSlot.amber.glyphColor)
                            .padding(.top, 2)
                        Text(
                            lang.t(
                                "/btw side questions are not supported by Antigravity Desktop yet.",
                                "Antigravity 桌面端暂不支持 /btw 旁路提问。"
                            )
                        )
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.vertical, PocketIonSpacing.s12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.bottom, PocketIonSpacing.s8)
            }

            ScrollViewReader { scrollProxy in
                ScrollView(.vertical, showsIndicators: true) {
                    LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                        if store.sideQuestionThread.messages.isEmpty {
                            emptyStateCard
                        } else {
                            let messages = store.sideQuestionThread.messages
                            let lastAssistantId = messages.last(where: { !$0.isUser })?.id
                            ForEach(messages) { msg in
                                if msg.isUser {
                                    HStack {
                                        Spacer(minLength: 48)
                                        Text(msg.text)
                                            .pocketIonFont(.subhead, maxPointSize: 18)
                                            .foregroundStyle(AntigravityTheme.inkReading)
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
                                    }
                                    .id(msg.id)
                                } else {
                                    VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                                        AntigravityMarkdownView(
                                            markdown: msg.text,
                                            variant: .assistant,
                                            store: store
                                        )

                                        if msg.id == lastAssistantId {
                                            assistantActionRow(answerText: msg.text)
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
                                Text(lang.t("Thinking on side thread…", "正在旁路线程中思考…"))
                                    .pocketIonFont(.footnote, maxPointSize: 16)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                        }

                        Color.clear
                            .frame(maxWidth: .infinity)
                            .frame(height: 1)
                            .id("side-question-bottom-anchor")
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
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
                .padding(.horizontal, PocketIonSpacing.s16)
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

    // MARK: - Board 047 Sheet Header (40×40 Cyan Glass Circle + Live Arc Subtitle + 36×36 Close)

    private var sheetHeader: some View {
        let cyan = PocketIonAccentSlot.cyan
        return HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
            ZStack {
                Circle()
                    .fill(
                        LinearGradient(
                            colors: [
                                cyan.badgeTopFill(for: colorScheme),
                                cyan.badgeBottomFill(for: colorScheme)
                            ],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                Circle()
                    .strokeBorder(cyan.badgeBorderColor(for: colorScheme), lineWidth: 1)
                Image(systemName: "bubble.left.fill")
                    .font(.system(size: 16.5, weight: .semibold))
                    .foregroundStyle(cyan.glyphColor)
            }
            .frame(width: 40, height: 40)
            .accessibilityHidden(true)

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(lang.t("Side question", "旁路提问"))
                    .pocketIonFont(.headline, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)

                HStack(spacing: PocketIonSpacing.s6) {
                    if !isLiveDesktopUnsupported {
                        PocketIonRingSpinner(
                            isLoading: true,
                            size: 11
                        )
                    }
                    Text(
                        isLiveDesktopUnsupported
                            ? lang.t("Unavailable on Desktop host", "桌面端主机暂不支持")
                            : lang.t("Read-only · main run continues", "只读 · 主任务继续运行")
                    )
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            if !store.sideQuestionThread.messages.isEmpty {
                PocketIonSheetNestedIconButton(
                    systemImage: "trash",
                    diameter: 36,
                    iconSize: 14,
                    iconTint: AntigravityTheme.inkSecondary,
                    accessibilityLabel: lang.t("Clear", "清空"),
                    accessibilityIdentifier: "btn_clear_side_question"
                ) {
                    store.resetSideQuestionThread()
                }
            }

            PocketIonSheetNestedIconButton(
                systemImage: "xmark",
                diameter: 36,
                iconSize: 14,
                iconWeight: .bold,
                accessibilityLabel: lang.t("Close", "关闭"),
                accessibilityIdentifier: "btn_close_side_question"
            ) {
                store.presentedSheet = nil
                dismiss()
            }
        }
    }

    // MARK: - Board 047 Action Row (`↑ Insert into main conversation` + Circular Copy)

    private func assistantActionRow(answerText: String) -> some View {
        HStack(spacing: PocketIonSpacing.s8) {
            PocketIonSheetNestedPillButton(
                lang.t("Insert into main conversation", "插入主对话"),
                leadingSystemImage: "arrow.up",
                foregroundColor: AntigravityTheme.inkReading,
                height: PocketIonMetrics.Button.compactHeight,
                accessibilityIdentifier: "btn_insert_btw_into_main"
            ) {
                store.insertSideQuestionAnswerIntoMain()
                dismiss()
            }

            PocketIonSheetNestedIconButton(
                systemImage: didCopyLatest ? "checkmark" : "doc.on.doc",
                diameter: PocketIonMetrics.Button.compactHeight,
                iconSize: 14.5,
                iconTint: didCopyLatest ? AntigravityTheme.statusDone : AntigravityTheme.inkSecondary,
                accessibilityLabel: didCopyLatest ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"),
                accessibilityIdentifier: "btn_copy_btw_answer"
            ) {
                MarkdownClipboardHelper.copyText(answerText)
                withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                    didCopyLatest = true
                }
                Task { @MainActor in
                    try? await Task.sleep(for: .seconds(1.5))
                    withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                        didCopyLatest = false
                    }
                }
            }

            Spacer(minLength: 0)
        }
    }

    // MARK: - Empty State

    private var emptyStateCard: some View {
        VStack(spacing: PocketIonSpacing.s8) {
            Image(systemName: "bubble.left.and.text.bubble.right")
                .font(.system(size: 26, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkMuted)
            Text(lang.t("Ask a quick `/btw` follow-up", "发起快捷 `/btw` 旁路提问"))
                .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                .foregroundStyle(AntigravityTheme.inkReading)
            Text(
                lang.t(
                    "Inspect code, verify edge cases, or clarify design choices without interrupting the main agent turn.",
                    "在不打断主 Agent 任务的情况下，随时查看代码、验证边界情况或澄清设计方案。"
                )
            )
            .pocketIonFont(.footnote, maxPointSize: 16)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, PocketIonSpacing.s32)
        .padding(.horizontal, PocketIonSpacing.s16)
    }

    // MARK: - Board 047 Bottom 50pt Glass Input Capsule

    private var bottomInputCapsule: some View {
        let hasText = !trimmedDraft.isEmpty
        return HStack(spacing: PocketIonSpacing.s6) {
            TextField(
                isLiveDesktopUnsupported
                    ? lang.t("Unavailable on Desktop host", "桌面端暂不支持")
                    : (store.sideQuestionThread.messages.isEmpty
                        ? lang.t("Ask a side question…", "输入旁路问题…")
                        : lang.t("Ask another side question", "继续提一个旁路问题")),
                text: $draftText,
                axis: .vertical
            )
            .lineLimit(1...4)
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
