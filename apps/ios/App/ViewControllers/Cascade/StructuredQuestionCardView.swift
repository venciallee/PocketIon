import SwiftUI
import AntigravityData

/// State `UE10_STRUCTURED_QUESTION` & Board `046_iOS_Agent_提问`:
/// Interactive Agent Question Sheet & Multi-Step Wizard.
public struct StructuredQuestionCardView: View {
    private struct ParsedQuestionOption: Hashable {
        let rawTitle: String
        let displayTitle: String
        let subtitle: String?
        let isRecommended: Bool

        static func parse(_ raw: String) -> ParsedQuestionOption {
            var working = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            var recommended = false
            let recommendedPatterns = ["(Recommended)", "[Recommended]", "（推荐）", "(推荐)"]
            for token in recommendedPatterns {
                if let range = working.range(of: token, options: .caseInsensitive) {
                    recommended = true
                    working.removeSubrange(range)
                    working = working.trimmingCharacters(in: .whitespacesAndNewlines)
                }
            }
            var titlePart = working
            var subtitlePart: String? = nil
            for separator in ["\n", " — ", " - "] {
                if let sepRange = working.range(of: separator) {
                    let left = String(working[..<sepRange.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
                    let right = String(working[sepRange.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
                    if !left.isEmpty && !right.isEmpty {
                        titlePart = left
                        subtitlePart = right
                        break
                    }
                }
            }
            return ParsedQuestionOption(
                rawTitle: raw,
                displayTitle: titlePart.isEmpty ? raw : titlePart,
                subtitle: subtitlePart,
                isRecommended: recommended
            )
        }
    }

    private struct QuestionStepModel: Identifiable {
        let index: Int
        let pillLabel: String
        let pillTestId: String
        let prompt: String
        let subtitle: String?
        let options: [(title: String, testId: String)]
        let isMultiSelect: Bool

        var id: Int { index }
    }

    @Bindable public var store: AntigravitySessionStore
    public var stepIndex: Int?
    public var isPresentedAsNativeSheet: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme

    @State private var currentStepIndex: Int = 1 // Default to `2 Actions` in static ESDD showcase
    @State private var completedSteps: Set<Int> = [0]
    @State private var selectedByStep: [Int: Set<String>] = [
        0: ["Dedicated audit_events table (PostgreSQL)"],
        1: [
            "Account freeze / unfreeze",
            "Limit changes",
            "Manual ledger adjustments"
        ],
        2: ["7 years (SOC2 + financial compliance)"]
    ]
    @State private var somethingElseText: String = ""
    @State private var freeformReplyText: String = ""
    @State private var voiceManager = VoiceInputManager()

    private let steps: [QuestionStepModel] = [
        QuestionStepModel(
            index: 0,
            pillLabel: "1 Storage",
            pillTestId: "q-step-1-storage",
            prompt: "Where should immutable admin audit events be stored?",
            subtitle: nil,
            options: [
                ("Dedicated audit_events table (PostgreSQL)", "q-opt-storage-pg"),
                ("Append-only Kafka topic + S3 sink", "q-opt-storage-kafka"),
                ("Both transactional DB outbox and S3 archive", "q-opt-storage-both")
            ],
            isMultiSelect: false
        ),
        QuestionStepModel(
            index: 1,
            pillLabel: "2 Actions",
            pillTestId: "q-step-2-actions",
            prompt: "Which admin actions should be audited?",
            subtitle: nil,
            options: [
                ("Account freeze / unfreeze", "q-opt-freeze"),
                ("Limit changes", "q-opt-limit"),
                ("Manual ledger adjustments", "q-opt-ledger"),
                ("Role & permission changes", "q-opt-role")
            ],
            isMultiSelect: true
        ),
        QuestionStepModel(
            index: 2,
            pillLabel: "3 Retention",
            pillTestId: "q-step-3-retention",
            prompt: "How long should audit records be retained online?",
            subtitle: nil,
            options: [
                ("90 days hot + glacier archive", "q-opt-ret-90d"),
                ("1 year hot queryable", "q-opt-ret-1y"),
                ("7 years (SOC2 + financial compliance)", "q-opt-ret-7y")
            ],
            isMultiSelect: false
        )
    ]

    public init(
        store: AntigravitySessionStore,
        stepIndex: Int? = nil,
        isPresentedAsNativeSheet: Bool = false
    ) {
        self.store = store
        self.stepIndex = stepIndex
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var displayedSteps: [QuestionStepModel] {
        if !store.isVerificationMode && !store.questionSteps.isEmpty {
            return store.questionSteps.enumerated().map { idx, item in
                let lines = item.questionTitle
                    .split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: true)
                    .map { String($0).trimmingCharacters(in: .whitespacesAndNewlines) }
                let headline = lines.first ?? item.questionTitle
                let sub = lines.count > 1 ? lines[1] : nil
                return QuestionStepModel(
                    index: idx,
                    pillLabel: "\(item.stepNumber) \(item.shortTabTitle)",
                    pillTestId: "q-step-\(idx + 1)",
                    prompt: headline,
                    subtitle: sub,
                    options: item.options.enumerated().map { oIdx, opt in (opt, "q-opt-live-\(idx)-\(oIdx)") },
                    isMultiSelect: item.isMultiSelect
                )
            }
        }
        return steps
    }

    private var activeStep: QuestionStepModel {
        let list = displayedSteps
        return list[min(max(0, currentStepIndex), max(0, list.count - 1))]
    }

    private var hasCurrentStepAnswer: Bool {
        let hasSelection = !(selectedByStep[currentStepIndex]?.isEmpty ?? true)
        let hasWriteIn = !somethingElseText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return hasSelection || hasWriteIn
    }

    public var body: some View {
        Group {
            if isPresentedAsNativeSheet {
                nativeLiquidGlassSheetBody
            } else {
                fullPageVerificationBody
            }
        }
        .task {
            if !store.isVerificationMode {
                // Clear ESDD fixture defaults before hydrating live agent questions so stale
                // sample option strings are never submitted to `HandleCascadeUserInteraction`.
                currentStepIndex = 0
                completedSteps = []
                selectedByStep = [:]
                somethingElseText = ""
                freeformReplyText = ""
                store.syncActiveLiveQuestionFromSteps(stepIndex: stepIndex)
            }
        }
        .onDisappear {
            voiceManager.stopRecording()
        }
    }

    // MARK: - Board 046 Native Liquid Glass Agent Question Sheet

    private var nativeLiquidGlassSheetBody: some View {
        let activeList = displayedSteps
        let isMultiStep = activeList.count > 1
        let isLastStep = currentStepIndex >= activeList.count - 1
        let canAdvance = hasCurrentStepAnswer
        let violet = PocketIonAccentSlot.violet

        return VStack(spacing: 0) {
            // Board 046 Header: 40×40 Violet glass circle + "Question pending" + 36×36 Close
            HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
                ZStack {
                    Circle()
                        .fill(
                            LinearGradient(
                                colors: [
                                    violet.badgeTopFill(for: colorScheme),
                                    violet.badgeBottomFill(for: colorScheme)
                                ],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        )
                    Circle()
                        .strokeBorder(violet.badgeBorderColor(for: colorScheme), lineWidth: 1)
                    Image(systemName: "bubble.left.fill")
                        .font(.system(size: 16.5, weight: .semibold))
                        .foregroundStyle(violet.glyphColor)
                }
                .frame(width: 40, height: 40)
                .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(
                        isMultiStep
                            ? lang.t(
                                "Question \(currentStepIndex + 1) of \(activeList.count)",
                                "待回答问题 · 第 \(currentStepIndex + 1)/\(activeList.count) 题"
                            )
                            : lang.t("Question pending", "待回答问题")
                    )
                    .pocketIonFont(.headline, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)

                    Text(
                        activeStep.isMultiSelect
                            ? lang.t("Select all that apply · or write your own", "可多选 · 或输入你的回复")
                            : lang.t("Choose one · or write your own", "单选 · 或输入你的回复")
                    )
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                }

                Spacer(minLength: PocketIonSpacing.s8)

                PocketIonSheetNestedIconButton(
                    systemImage: "xmark",
                    diameter: 36,
                    iconSize: 14,
                    iconWeight: .bold,
                    accessibilityLabel: lang.t(
                        "Close (the agent keeps waiting)",
                        "关闭（Agent 将继续等待）"
                    ),
                    accessibilityIdentifier: "btn-close-question-sheet"
                ) {
                    store.presentedSheet = nil
                }
            }
            .padding(.horizontal, 18)
            .padding(.top, PocketIonSpacing.s14)
            .padding(.bottom, PocketIonSpacing.s12)

            ScrollView(.vertical, showsIndicators: true) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                    if isMultiStep {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: PocketIonSpacing.s8) {
                                ForEach(activeList) { step in
                                    let isActive = step.index == currentStepIndex
                                    let isDone = (completedSteps.contains(step.index) || !(selectedByStep[step.index]?.isEmpty ?? true)) && !isActive
                                    Button {
                                        AntigravityHaptics.selection()
                                        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                            currentStepIndex = step.index
                                        }
                                    } label: {
                                        HStack(spacing: 5) {
                                            if isDone {
                                                Image(systemName: "checkmark")
                                                    .font(.system(size: 10, weight: .bold))
                                                    .foregroundStyle(AntigravityTheme.statusDone)
                                            }
                                            Text(step.pillLabel)
                                                .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                                                .foregroundStyle(
                                                    isActive
                                                        ? AntigravityTheme.pillActiveForeground
                                                        : AntigravityTheme.inkSecondary
                                                )
                                                .lineLimit(1)
                                        }
                                        .padding(.horizontal, PocketIonSpacing.s12)
                                        .frame(minHeight: PocketIonMetrics.FilterPill.height)
                                        .background(
                                            isActive ? AntigravityTheme.pillActiveBackground : AntigravityTheme.surfaceSheetChip,
                                            in: Capsule()
                                        )
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityIdentifier(step.pillTestId)
                                }
                            }
                        }
                    }

                    VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                        Text(activeStep.prompt)
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineSpacing(3)
                            .fixedSize(horizontal: false, vertical: true)

                        if let subtitle = activeStep.subtitle, !subtitle.isEmpty {
                            Text(subtitle)
                                .pocketIonFont(.footnote, maxPointSize: 16)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }

                    if !activeStep.options.isEmpty {
                        VStack(spacing: PocketIonSpacing.s8) {
                            ForEach(activeStep.options, id: \.title) { option in
                                sheetOptionRow(rawTitle: option.title, testId: option.testId)
                            }
                        }
                    }

                    // Board 046 Dashed `Something else…` write-in row (r=18, 1.5pt dashed)
                    HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
                        Image(systemName: "pencil")
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .accessibilityHidden(true)

                        TextField(
                            lang.t("Something else…", "其他补充…"),
                            text: $somethingElseText,
                            axis: .vertical
                        )
                        .pocketIonFont(.subhead, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1...3)
                        .submitLabel(.send)
                        .onSubmit {
                            if hasCurrentStepAnswer {
                                advanceOrSubmit(activeList: activeList)
                            }
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.vertical, PocketIonSpacing.s12)
                    .frame(minHeight: 48)
                    .overlay(
                        RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                            .stroke(
                                AntigravityTheme.inkMuted.opacity(0.45),
                                style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])
                            )
                    )
                    .contentShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
                    .accessibilityIdentifier("q-input-something-else")
                }
                .padding(.horizontal, 18)
                .padding(.top, PocketIonSpacing.s2)
                .padding(.bottom, PocketIonSpacing.s14)
            }
            .antigravitySoftVerticalScrollEdges()

            // Board 046 Pinned Monochrome Primary Submit CTA (50pt full pill, no harsh divider)
            HStack(spacing: PocketIonSpacing.s10) {
                if isMultiStep && currentStepIndex > 0 {
                    PocketIonCapsuleButton(
                        lang.t("Back", "上一步"),
                        role: .secondary,
                        size: .large,
                        isFullWidth: false,
                        accessibilityIdentifier: "q-btn-back"
                    ) {
                        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                            currentStepIndex -= 1
                        }
                    }
                    .frame(minWidth: PocketIonMetrics.Button.approvalDenyWidth)
                }

                PocketIonCapsuleButton(
                    isLastStep ? lang.t("Submit", "提交回答") : lang.t("Next", "下一步"),
                    role: canAdvance ? .prominent : .secondary,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: "q-btn-next"
                ) {
                    advanceOrSubmit(activeList: activeList)
                }
                .disabled(!canAdvance)
                .opacity(canAdvance ? 1.0 : 0.55)
            }
            .padding(.horizontal, 18)
            .padding(.top, PocketIonSpacing.s10)
            .padding(.bottom, PocketIonSpacing.s16)
        }
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
    }

    private func advanceOrSubmit(activeList: [QuestionStepModel]) {
        AntigravityHaptics.lightImpact()
        completedSteps.insert(currentStepIndex)
        if currentStepIndex < activeList.count - 1 {
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                currentStepIndex += 1
            }
        } else {
            submitStructuredAnswers()
        }
    }

    private func sheetOptionRow(rawTitle: String, testId: String) -> some View {
        let parsed = ParsedQuestionOption.parse(rawTitle)
        let stepSelections = selectedByStep[currentStepIndex] ?? []
        let isSelected = stepSelections.contains(rawTitle)
        let rowShape = RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)

        return Button {
            AntigravityHaptics.selection()
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                var updated = selectedByStep[currentStepIndex] ?? []
                if isSelected {
                    updated.remove(rawTitle)
                } else if activeStep.isMultiSelect {
                    updated.insert(rawTitle)
                } else {
                    updated = [rawTitle]
                }
                selectedByStep[currentStepIndex] = updated
            }
        } label: {
            HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                if activeStep.isMultiSelect {
                    if isSelected {
                        ZStack {
                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                .fill(AntigravityTheme.accentPeriwinkle)
                                .frame(width: 22, height: 22)
                            Image(systemName: "checkmark")
                                .font(.system(size: 11, weight: .bold))
                                .foregroundStyle(AntigravityTheme.surfaceCodeBlock)
                        }
                        .padding(.top, 1)
                    } else {
                        RoundedRectangle(cornerRadius: 7, style: .continuous)
                            .stroke(AntigravityTheme.inkMuted, lineWidth: 1.75)
                            .frame(width: 22, height: 22)
                            .padding(.top, 1)
                    }
                } else {
                    // Board 046 Radio: 22×22 filled Ion Blue circle with 8×8 dark center dot when selected
                    ZStack {
                        if isSelected {
                            Circle()
                                .fill(AntigravityTheme.accentPeriwinkle)
                                .frame(width: 22, height: 22)
                            Circle()
                                .fill(AntigravityTheme.surfaceCodeBlock)
                                .frame(width: 8, height: 8)
                        } else {
                            Circle()
                                .strokeBorder(AntigravityTheme.inkMuted, lineWidth: 2)
                                .frame(width: 22, height: 22)
                        }
                    }
                    .padding(.top, 1)
                }

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                        Text(parsed.displayTitle)
                            .font(.system(size: 15.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .multilineTextAlignment(.leading)

                        if parsed.isRecommended {
                            Text(lang.t("Recommended", "推荐"))
                                .pocketIonFont(.caption2Bold, maxPointSize: 13)
                                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                                .padding(.horizontal, 7)
                                .frame(height: 20)
                                .background(
                                    PocketIonAccentSlot.emerald.swatchColor.opacity(0.16),
                                    in: Capsule()
                                )
                        }
                    }

                    if let subtitle = parsed.subtitle, !subtitle.isEmpty {
                        Text(subtitle)
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .multilineTextAlignment(.leading)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.horizontal, PocketIonSpacing.s14)
            .padding(.vertical, PocketIonSpacing.s12)
            .frame(minHeight: 48, alignment: .leading)
            .background {
                if isSelected {
                    rowShape
                        .fill(AntigravityTheme.accentPeriwinkle.opacity(0.14))
                        .overlay(
                            rowShape.strokeBorder(
                                AntigravityTheme.accentPeriwinkle.opacity(0.55),
                                lineWidth: 1.5
                            )
                        )
                } else {
                    Color.clear
                        .pocketIonGlassNestedSurface(.sheetNestedGroup, in: rowShape)
                }
            }
            .contentShape(rowShape)
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985))
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityIdentifier(testId)
    }

    // MARK: - Static ESDD Full-Page Verification Layout

    private var fullPageVerificationBody: some View {
        VStack(spacing: 0) {
            topNavigationBar

            Divider()
                .overlay(AntigravityTheme.subtleDivider)

            AntigravityDuoFoldedSplitContainer {
                ScrollView {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                        HStack(alignment: .top, spacing: PocketIonSpacing.s10) {
                            Image(systemName: "sparkles")
                                .font(.system(size: 13, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .padding(.top, 4)

                            Text(
                                (!store.isVerificationMode && !store.questionSteps.isEmpty)
                                    ? lang.t("Agent needs your clarification before continuing. Tap options below or reply in your own words.", "Agent 需要你的确认才能继续。点击下方选项，或直接输入你的回复。")
                                    : lang.t("Before I draft the plan I need three decisions. Tap to answer — you can also reply in your own words.", "在起草方案前需要你确认三项决策。可点击选项作答，或直接输入说明。")
                            )
                                .pocketIonFont(.subhead, maxPointSize: 18)
                                .foregroundStyle(AntigravityTheme.inkLabel)
                                .lineSpacing(3)
                                .fixedSize(horizontal: false, vertical: true)
                        }

                        questionWizardCard
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.vertical, PocketIonSpacing.s14)
                    .antigravityReadableContentWidth()
                }
            } secondary: {
                freeformComposerBar
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.vertical, PocketIonSpacing.s10)
                    .antigravityReadableContentWidth()
            }
        }
        .background(AntigravityTheme.canvasObsidian)
    }

    // MARK: - Top Navigation Bar

    private var topNavigationBar: some View {
        let navTitle = (!store.isVerificationMode ? store.activeSummary?.title : nil) ?? "Audit log for admin actions"
        let rawProject = store.activeSummary?.projectSlug ?? ""
        let projectLabel = AntigravityCloudDetector.displayProjectLabel(
            rawProject,
            fallback: lang.t(AntigravityCloudDetector.noProjectDisplayName, "最近")
        )
        let navSub = !store.isVerificationMode
            ? "\(projectLabel) · \(lang.t("/plan interview", "/plan 需求确认")) · \(store.selectedModelConfig.displayName)"
            : "ledger-svc · /plan interview · Gemini 4 Neon"

        return HStack(spacing: PocketIonSpacing.s8) {
            AntigravityBackButton(
                diameter: 38,
                iconSize: 15.5,
                accessibilityLabel: lang.t("Back", "返回"),
                accessibilityIdentifier: "btn-back-from-question"
            ) {
                store.presentedSheet = nil
                store.currentRoute = .chatAndComposer
            }

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(navTitle)
                    .pocketIonFont(.calloutSemibold, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                Text(navSub)
                    .pocketIonFont(.caption1, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
            }

            Spacer()

            Button {
                store.presentedSheet = nil
                store.currentRoute = .chatAndComposer
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: PocketIonMetrics.minTouchTargetPt, height: PocketIonMetrics.minTouchTargetPt)
            }
            .buttonStyle(.plain)
        }
        .padding(.leading, PocketIonSpacing.s12)
        .padding(.trailing, PocketIonSpacing.s6)
        .padding(.vertical, PocketIonSpacing.s4)
    }

    // MARK: - Interactive Question Wizard Card

    private var questionWizardCard: some View {
        let activeList = displayedSteps
        return PocketIonGroupedCard(cornerRadius: PocketIonRadii.groupInSheet) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                HStack(spacing: PocketIonSpacing.s8) {
                    ForEach(activeList) { step in
                        let isActive = step.index == currentStepIndex
                        let isDone = completedSteps.contains(step.index) && !isActive
                        Button {
                            AntigravityHaptics.selection()
                            currentStepIndex = step.index
                        } label: {
                            HStack(spacing: 5) {
                                if isDone {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: 10, weight: .bold))
                                        .foregroundStyle(AntigravityTheme.statusDone)
                                }
                                Text(step.pillLabel)
                                    .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                                    .foregroundStyle(
                                        isActive
                                            ? AntigravityTheme.pillActiveForeground
                                            : AntigravityTheme.inkSecondary
                                    )
                                    .lineLimit(1)
                            }
                            .frame(maxWidth: .infinity, minHeight: PocketIonMetrics.minTouchTargetPt)
                            .background(isActive ? AntigravityTheme.pillActiveBackground : AntigravityTheme.surfaceWell)
                            .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier(step.pillTestId)
                    }
                }

                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    Text(
                        activeStep.isMultiSelect
                            ? lang.t(
                                "Question \(currentStepIndex + 1) of \(max(1, activeList.count)) · Select all that apply",
                                "第 \(currentStepIndex + 1) / \(max(1, activeList.count)) 题 · 可多选"
                            )
                            : lang.t(
                                "Question \(currentStepIndex + 1) of \(max(1, activeList.count)) · Choose one option",
                                "第 \(currentStepIndex + 1) / \(max(1, activeList.count)) 题 · 单选"
                            )
                    )
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                    Text(activeStep.prompt)
                        .font(.system(size: 18, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .fixedSize(horizontal: false, vertical: true)
                }

                VStack(spacing: PocketIonSpacing.s8) {
                    ForEach(activeStep.options, id: \.title) { option in
                        optionCheckboxRow(title: option.title, testId: option.testId)
                    }
                }

                HStack(spacing: PocketIonSpacing.s10) {
                    Image(systemName: "pencil")
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)

                    TextField(lang.t("Something else…", "其他补充…"), text: $somethingElseText)
                        .pocketIonFont(.subhead, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .frame(minHeight: 48)
                .overlay(
                    RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                        .stroke(
                            AntigravityTheme.inkMuted.opacity(0.45),
                            style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])
                        )
                )
                .accessibilityIdentifier("q-input-something-else")

                HStack(spacing: PocketIonSpacing.s10) {
                    PocketIonCapsuleButton(
                        lang.t("Back", "上一步"),
                        role: .secondary,
                        size: .large,
                        isFullWidth: false,
                        accessibilityIdentifier: "q-btn-back"
                    ) {
                        if currentStepIndex > 0 {
                            currentStepIndex -= 1
                        }
                    }
                    .frame(minWidth: PocketIonMetrics.Button.approvalDenyWidth)

                    PocketIonCapsuleButton(
                        currentStepIndex < activeList.count - 1 ? lang.t("Next", "下一步") : lang.t("Submit", "提交"),
                        role: .prominent,
                        size: .large,
                        isFullWidth: true,
                        accessibilityIdentifier: "q-btn-next"
                    ) {
                        completedSteps.insert(currentStepIndex)
                        if currentStepIndex < activeList.count - 1 {
                            currentStepIndex += 1
                        } else {
                            submitStructuredAnswers()
                        }
                    }
                }
                .padding(.top, PocketIonSpacing.s2)
            }
            .padding(PocketIonSpacing.s16)
        }
    }

    private func optionCheckboxRow(title: String, testId: String) -> some View {
        let parsed = ParsedQuestionOption.parse(title)
        let stepSelections = selectedByStep[currentStepIndex] ?? []
        let isSelected = stepSelections.contains(title)

        return Button {
            AntigravityHaptics.selection()
            var updated = selectedByStep[currentStepIndex] ?? []
            if isSelected {
                updated.remove(title)
            } else if activeStep.isMultiSelect {
                updated.insert(title)
            } else {
                updated = [title]
            }
            selectedByStep[currentStepIndex] = updated
        } label: {
            HStack(spacing: PocketIonSpacing.s12) {
                if activeStep.isMultiSelect {
                    if isSelected {
                        ZStack {
                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                .fill(AntigravityTheme.accentPeriwinkle)
                                .frame(width: 22, height: 22)
                            Image(systemName: "checkmark")
                                .font(.system(size: 11, weight: .bold))
                                .foregroundStyle(AntigravityTheme.surfaceCodeBlock)
                        }
                    } else {
                        RoundedRectangle(cornerRadius: 7, style: .continuous)
                            .stroke(AntigravityTheme.inkMuted, lineWidth: 1.75)
                            .frame(width: 22, height: 22)
                    }
                } else if isSelected {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.accentPeriwinkle)
                            .frame(width: 22, height: 22)
                        Circle()
                            .fill(AntigravityTheme.surfaceCodeBlock)
                            .frame(width: 8, height: 8)
                    }
                } else {
                    Circle()
                        .strokeBorder(AntigravityTheme.inkMuted, lineWidth: 2)
                        .frame(width: 22, height: 22)
                }

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Text(parsed.displayTitle)
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .multilineTextAlignment(.leading)
                        if parsed.isRecommended {
                            Text(lang.t("Recommended", "推荐"))
                                .pocketIonFont(.caption2Bold, maxPointSize: 13)
                                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                                .padding(.horizontal, 7)
                                .frame(height: 20)
                                .background(PocketIonAccentSlot.emerald.swatchColor.opacity(0.16), in: Capsule())
                        }
                    }
                    if let sub = parsed.subtitle {
                        Text(sub)
                            .pocketIonFont(.footnote, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }

                Spacer()
            }
            .padding(.horizontal, PocketIonSpacing.s14)
            .padding(.vertical, PocketIonSpacing.s10)
            .frame(minHeight: 50)
            .background(isSelected ? AntigravityTheme.accentPeriwinkle.opacity(0.14) : AntigravityTheme.surfaceBubble)
            .overlay(
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .stroke(
                        isSelected ? AntigravityTheme.accentPeriwinkle.opacity(0.55) : AntigravityTheme.cardBorder,
                        lineWidth: isSelected ? 1.5 : 1
                    )
            )
            .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(testId)
    }

    // MARK: - Bottom Freeform Composer Bar

    private var freeformComposerBar: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            if let voiceErr = voiceManager.errorMessage {
                Text(voiceErr)
                    .pocketIonFont(.caption1, maxPointSize: 14)
                    .foregroundStyle(AntigravityTheme.statusWaitingText)
                    .padding(.horizontal, PocketIonSpacing.s10)
            }
            HStack(spacing: PocketIonSpacing.s10) {
                TextField(
                    lang.t("Reply in your own words", "直接输入你的回复"),
                    text: Binding(
                        get: { freeformReplyText },
                        set: { newValue in
                            let previous = freeformReplyText
                            freeformReplyText = newValue
                            if newValue != previous {
                                voiceManager.handleDraftTextChanged(newValue)
                            }
                        }
                    )
                )
                    .pocketIonFont(.subhead, maxPointSize: 18)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .onChange(of: freeformReplyText) { _, newValue in
                        voiceManager.handleDraftTextChanged(newValue)
                    }
                    .onSubmit {
                        submitFreeformReply()
                    }

                Button {
                    let hasTypedText = !freeformReplyText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    if hasTypedText && !voiceManager.isRecording && !voiceManager.isStarting && !voiceManager.isRefining {
                        submitFreeformReply()
                    } else {
                        let contextHint = [freeformReplyText, activeStep.prompt]
                            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                            .filter { !$0.isEmpty }
                            .joined(separator: " ")
                        voiceManager.toggleRecording(
                            existingDraft: freeformReplyText,
                            appLanguage: lang,
                            contextTextHint: contextHint.isEmpty ? nil : contextHint
                        ) { updatedDraft in
                            freeformReplyText = updatedDraft
                        }
                    }
                } label: {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.surfaceWell)
                            .frame(width: 36, height: 36)
                        Image(systemName: voiceManager.isRecording ? "stop.fill" : "mic")
                            .font(.system(size: voiceManager.isRecording ? 12 : 15, weight: .medium))
                            .foregroundStyle(
                                voiceManager.isRecording
                                    ? AntigravityTheme.statusError
                                    : (voiceManager.isStarting || voiceManager.isRefining
                                        ? AntigravityTheme.accentPeriwinkle
                                        : AntigravityTheme.inkLabel)
                            )
                    }
                    .frame(width: PocketIonMetrics.minTouchTargetPt, height: PocketIonMetrics.minTouchTargetPt)
                }
                .buttonStyle(.plain)
                .contextMenu {
                    Section(lang.t("Voice Dictation Language", "语音识别语言")) {
                        ForEach(VoiceDictationLanguage.allCases) { option in
                            Button {
                                let contextHint = [freeformReplyText, activeStep.prompt]
                                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                                    .filter { !$0.isEmpty }
                                    .joined(separator: " ")
                                voiceManager.selectLanguage(
                                    option,
                                    existingDraft: freeformReplyText,
                                    appLanguage: lang,
                                    contextTextHint: contextHint.isEmpty ? nil : contextHint
                                ) { updatedDraft in
                                    freeformReplyText = updatedDraft
                                }
                            } label: {
                                if voiceManager.preferredLanguage == option {
                                    Label(option.localizedTitle(for: lang), systemImage: "checkmark")
                                } else {
                                    Text(option.localizedTitle(for: lang))
                                }
                            }
                        }
                    }
                }
            }
            .padding(.leading, PocketIonSpacing.s16)
            .padding(.trailing, PocketIonSpacing.s6)
            .frame(minHeight: PocketIonMetrics.Composer.pillHeight)
            .background(AntigravityTheme.surfaceCard)
            .overlay(
                Capsule()
                    .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .clipShape(Capsule())
        }
        .accessibilityIdentifier("composer-freeform-reply")
    }

    private func submitStructuredAnswers() {
        voiceManager.stopRecording()
        let orderedIndices = displayedSteps.map(\.index)
        var answers: [String] = []
        for idx in orderedIndices {
            if let selected = selectedByStep[idx] {
                let orderedForStep = displayedSteps[idx].options.map(\.title).filter { selected.contains($0) }
                if orderedForStep.isEmpty {
                    answers.append(contentsOf: selected.sorted())
                } else {
                    answers.append(contentsOf: orderedForStep)
                }
            }
        }
        let trimmedWriteIn = somethingElseText.trimmingCharacters(in: .whitespacesAndNewlines)
        if let waiting = store.waitingStep(at: stepIndex) {
            store.resolveWaitingStep(
                stepIndex: waiting.stepIndex,
                decision: .answerQuestion(
                    selectedOptions: answers,
                    customWriteIn: trimmedWriteIn.isEmpty ? nil : trimmedWriteIn
                ),
                stepOverride: waiting
            )
        }
        store.presentedSheet = nil
        if !isPresentedAsNativeSheet {
            store.currentRoute = .chatAndComposer
        }
    }

    private func submitFreeformReply() {
        voiceManager.stopRecording()
        let trimmed = freeformReplyText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        freeformReplyText = ""
        if let waiting = store.waitingStep(at: stepIndex) {
            store.resolveWaitingStep(
                stepIndex: waiting.stepIndex,
                decision: .answerQuestion(selectedOptions: [], customWriteIn: trimmed),
                stepOverride: waiting
            )
        } else {
            store.composerDraftText = trimmed
            store.sendCurrentDraft()
        }
        store.presentedSheet = nil
        if !isPresentedAsNativeSheet {
            store.currentRoute = .chatAndComposer
        }
    }
}
