import SwiftUI
import AntigravityData

// MARK: - Composer Free-Text Bridge (v3 Simple)

/// Composer integration helpers for inline docked agent questions (`v2-ios-ask-question`).
///
/// In PocketIon UE v3 Simple, typing directly in the chat composer below the docked question
/// panel IS the free-text answer (replacing the legacy in-panel `"Something else…"` row).
public enum V3DockedQuestionComposerBridge {
    /// Localized composer placeholder displayed while an agent question panel is docked above the composer.
    public static func composerPlaceholder(language: AppLanguage) -> String {
        language.t("Or type your own answer…", "或输入你的回答…")
    }

    /// Returns the active waiting `.askQuestion` / `.elicitation` step when the composer should
    /// submit free-text directly as an answer instead of starting or queueing a new chat turn.
    @MainActor
    public static func activeQuestionStep(
        in store: AntigravitySessionStore,
        stepIndex: Int? = nil
    ) -> CascadeStep? {
        guard let waiting = store.waitingStep(at: stepIndex),
              let req = waiting.effectiveRequestedInteraction,
              req.kind == .askQuestion || req.kind == .elicitation else {
            return nil
        }
        return waiting
    }

    /// Submits a free-text answer typed in the chat composer to the active waiting agent question.
    ///
    /// - Returns: `true` if a pending question step was resolved with `rawText` (caller should clear
    ///   the composer draft and skip normal message sending); `false` if text is blank or no question waits.
    @MainActor
    @discardableResult
    public static func submitFreeTextAnswer(
        _ rawText: String,
        store: AntigravitySessionStore,
        stepIndex: Int? = nil,
        onAnswered: (() -> Void)? = nil
    ) -> Bool {
        let trimmed = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        guard let waiting = activeQuestionStep(in: store, stepIndex: stepIndex) else {
            return false
        }
        store.resolveWaitingStep(
            stepIndex: waiting.stepIndex,
            decision: .answerQuestion(selectedOptions: [], customWriteIn: trimmed),
            stepOverride: waiting
        )
        store.presentedSheet = nil
        onAnswered?()
        return true
    }

    /// Creates a ready-to-wire composer submit closure for `CascadeChatViewController`.
    /// Returns `true` when the submitted text answered the active docked agent question.
    @MainActor
    public static func makeComposerSubmitHandler(
        store: AntigravitySessionStore,
        stepIndex: Int? = nil,
        onAnswered: (() -> Void)? = nil
    ) -> @MainActor (String) -> Bool {
        { rawText in
            submitFreeTextAnswer(
                rawText,
                store: store,
                stepIndex: stepIndex,
                onAnswered: onAnswered
            )
        }
    }
}

// MARK: - Option Parser & Step Model

private struct V3ParsedQuestionOption: Hashable, Sendable {
    let rawTitle: String
    let displayTitle: String
    let subtitle: String?
    let isRecommended: Bool
    let testId: String

    static func parse(_ raw: String, testId: String) -> V3ParsedQuestionOption {
        var working = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        var recommended = false
        let recommendedPatterns = [
            "(Recommended)",
            "[Recommended]",
            "· Recommended",
            "（推荐）",
            "(推荐)",
            "【推荐】",
            "· 推荐"
        ]
        for token in recommendedPatterns {
            if let range = working.range(of: token, options: .caseInsensitive) {
                recommended = true
                working.removeSubrange(range)
            }
        }
        working = working.trimmingCharacters(in: .whitespacesAndNewlines)

        var titlePart = working
        var subtitlePart: String?
        for separator in ["\n", " — ", " – ", " - "] {
            if let sepRange = working.range(of: separator) {
                let left = String(working[..<sepRange.lowerBound])
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                let right = String(working[sepRange.upperBound...])
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                if !left.isEmpty && !right.isEmpty {
                    titlePart = left
                    subtitlePart = right
                    break
                }
            }
        }
        return V3ParsedQuestionOption(
            rawTitle: raw,
            displayTitle: titlePart.isEmpty ? raw : titlePart,
            subtitle: subtitlePart,
            isRecommended: recommended,
            testId: testId
        )
    }
}

private struct V3QuestionStepModel: Identifiable, Sendable {
    let index: Int
    let prompt: String
    let subtitle: String?
    let orderedOptions: [V3ParsedQuestionOption]
    let preselectedRawTitles: Set<String>
    let isMultiSelect: Bool

    var id: Int { index }

    static func make(
        index: Int,
        questionTitle: String,
        rawOptions: [String],
        existingSelections: Set<String>,
        isMultiSelect: Bool,
        testIdPrefix: String
    ) -> V3QuestionStepModel {
        let lines = questionTitle
            .split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: true)
            .map { String($0).trimmingCharacters(in: .whitespacesAndNewlines) }
        let headline = lines.first ?? questionTitle
        let sub = lines.count > 1 ? lines[1] : nil

        let parsed = rawOptions.enumerated().map { offset, raw in
            V3ParsedQuestionOption.parse(raw, testId: "\(testIdPrefix)-\(offset)")
        }
        // Promote the agent's recommended option(s) to the top while preserving relative order.
        let recommended = parsed.filter(\.isRecommended)
        let others = parsed.filter { !$0.isRecommended }
        let ordered = recommended + others

        var preselected = existingSelections
        if preselected.isEmpty {
            if isMultiSelect {
                preselected = Set(recommended.map(\.rawTitle))
            } else if let firstRecommended = recommended.first {
                preselected = [firstRecommended.rawTitle]
            }
        }

        return V3QuestionStepModel(
            index: index,
            prompt: headline,
            subtitle: sub,
            orderedOptions: ordered,
            preselectedRawTitles: preselected,
            isMultiSelect: isMultiSelect
        )
    }
}

// MARK: - Strong Docked Glass Surface (v3 Approval & Question Surface)

/// Shared v3 docked strong-glass surface (`26pt` continuous corners) matching `v2_approval.py`'s
/// `glass(th, strong=True)` specification across iOS 26 native Liquid Glass, iOS 18–25 frosted
/// material, and Reduce Transparency mode.
private struct V3DockedGlassSurfaceModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    var cornerRadius: CGFloat = PocketIonRadii.dock

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !reduceTransparency {
            let strongTint: Color = colorScheme == .dark
                ? Color(red: 46.0 / 255.0, green: 48.0 / 255.0, blue: 53.0 / 255.0, opacity: 0.58)
                : Color.white.opacity(0.76)
            content
                .glassEffect(.regular.tint(strongTint), in: shape)
        } else {
            fallbackSurface(content, shape: shape)
        }
        #else
        fallbackSurface(content, shape: shape)
        #endif
    }

    @ViewBuilder
    private func fallbackSurface(
        _ content: Content,
        shape: RoundedRectangle
    ) -> some View {
        if reduceTransparency {
            content
                .background(shape.fill(AntigravityTheme.surfacePopover))
                .overlay(shape.strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))
        } else {
            let isDark = (colorScheme == .dark)
            let topFill = isDark
                ? Color(red: 72.0 / 255.0, green: 74.0 / 255.0, blue: 80.0 / 255.0, opacity: 0.50)
                : Color.white.opacity(0.70)
            let bottomFill = isDark
                ? Color(red: 40.0 / 255.0, green: 41.0 / 255.0, blue: 45.0 / 255.0, opacity: 0.66)
                : Color(red: 250.0 / 255.0, green: 251.0 / 255.0, blue: 252.0 / 255.0, opacity: 0.82)
            let rimStroke = isDark
                ? Color.white.opacity(0.17)
                : Color.white.opacity(0.95)
            let specularTop = isDark
                ? Color.white.opacity(0.30)
                : Color.white
            let dropShadow = isDark
                ? Color.black.opacity(0.30)
                : Color(red: 12.0 / 255.0, green: 13.0 / 255.0, blue: 16.0 / 255.0, opacity: 0.10)

            content
                .background(
                    shape
                        .fill(.ultraThinMaterial)
                        .overlay(
                            shape.fill(
                                LinearGradient(
                                    colors: [topFill, bottomFill],
                                    startPoint: .top,
                                    endPoint: .bottom
                                )
                            )
                        )
                )
                .overlay(shape.strokeBorder(rimStroke, lineWidth: 1))
                .overlay(
                    shape
                        .inset(by: 0.75)
                        .strokeBorder(
                            LinearGradient(
                                colors: [specularTop, Color.clear],
                                startPoint: .top,
                                endPoint: .bottom
                            ),
                            lineWidth: 0.75
                        )
                        .allowsHitTesting(false)
                )
                .shadow(
                    color: dropShadow,
                    radius: isDark ? 14 : 12,
                    x: 0,
                    y: isDark ? 8 : 6
                )
        }
    }
}

// MARK: - V3 Docked Inline Agent Question Panel

/// PocketIon UE v3 Simple (`v2-ios-ask-question`) docked agent question panel.
///
/// Sits directly above the chat composer on the exact same `26pt` strong-glass surface as the v3
/// approval panel:
/// - **Title**: agent question (`17pt semibold`), with optional muted `"1 of N"` counter when multi-question.
/// - **Options**: `20pt` radio circles (or checkboxes when `isMultiSelect`), recommended option promoted
///   first and pre-selected with muted `· Recommended` inline suffix, subtle `14pt` rounded selection wash.
/// - **Primary CTA**: full-width `50pt` height (`25pt` radius) prominent monochrome **`Submit`** button.
/// - **Free-text**: no in-panel `"Something else…"` row — typing in the composer below IS the free answer.
public struct V3DockedQuestionPanelView: View {
    @Bindable public var store: AntigravitySessionStore
    public var stepIndex: Int?
    public var queueCountLabel: String?
    public var usesDockedGlassSurface: Bool
    public var onSubmitted: (() -> Void)?

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @ScaledMetric(relativeTo: .subheadline) private var optionTitleMetric: CGFloat = 15

    @State private var currentStepIndex: Int = 0
    @State private var selectedByStep: [Int: Set<String>] = [:]
    @State private var hydratedIdentity: String = ""
    /// Somebody answered it elsewhere, or the run went on.
    @State private var isNoLongerWaiting = false

    private static let showcaseSteps: [V3QuestionStepModel] = [
        V3QuestionStepModel.make(
            index: 0,
            questionTitle: "Where should per-tenant limits live?",
            rawOptions: [
                "Redis (Recommended)\nShared across pods; we already run it for sessions.",
                "In-memory\nSimplest, but limits drift when pods scale.",
                "Postgres\nDurable, but adds a write per request."
            ],
            existingSelections: [],
            isMultiSelect: false,
            testIdPrefix: "q-opt-showcase"
        )
    ]

    public init(
        store: AntigravitySessionStore,
        stepIndex: Int? = nil,
        queueCountLabel: String? = nil,
        usesDockedGlassSurface: Bool = true,
        onSubmitted: (() -> Void)? = nil
    ) {
        self.store = store
        self.stepIndex = stepIndex
        self.queueCountLabel = queueCountLabel
        self.usesDockedGlassSurface = usesDockedGlassSurface
        self.onSubmitted = onSubmitted
    }

    // MARK: - Composer Bridge Convenience Forwarders

    public static func composerPlaceholder(language: AppLanguage) -> String {
        V3DockedQuestionComposerBridge.composerPlaceholder(language: language)
    }

    @MainActor
    public static func activeQuestionStep(
        in store: AntigravitySessionStore,
        stepIndex: Int? = nil
    ) -> CascadeStep? {
        V3DockedQuestionComposerBridge.activeQuestionStep(in: store, stepIndex: stepIndex)
    }

    @MainActor
    @discardableResult
    public static func submitComposerFreeText(
        _ rawText: String,
        store: AntigravitySessionStore,
        stepIndex: Int? = nil,
        onAnswered: (() -> Void)? = nil
    ) -> Bool {
        V3DockedQuestionComposerBridge.submitFreeTextAnswer(
            rawText,
            store: store,
            stepIndex: stepIndex,
            onAnswered: onAnswered
        )
    }

    @MainActor
    public static func makeComposerSubmitHandler(
        store: AntigravitySessionStore,
        stepIndex: Int? = nil,
        onAnswered: (() -> Void)? = nil
    ) -> @MainActor (String) -> Bool {
        V3DockedQuestionComposerBridge.makeComposerSubmitHandler(
            store: store,
            stepIndex: stepIndex,
            onAnswered: onAnswered
        )
    }

    // MARK: - Derived State

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var liveWaitingStep: CascadeStep? {
        guard !store.isVerificationMode else { return nil }
        return store.waitingStep(at: stepIndex)
    }

    private var displayedSteps: [V3QuestionStepModel] {
        if !store.isVerificationMode {
            if let waiting = liveWaitingStep,
               let req = waiting.effectiveRequestedInteraction {
                let expectedId = "live-q-\(waiting.stepIndex)"
                if !store.questionSteps.isEmpty,
                   store.questionSteps.first?.id.hasPrefix(expectedId) == true {
                    return store.questionSteps.enumerated().map { idx, item in
                        V3QuestionStepModel.make(
                            index: idx,
                            questionTitle: item.questionTitle,
                            rawOptions: item.options,
                            existingSelections: item.selectedOptions,
                            isMultiSelect: item.isMultiSelect,
                            testIdPrefix: "q-opt-live-\(idx)"
                        )
                    }
                }
                if let ask = req.askQuestion {
                    return [
                        V3QuestionStepModel.make(
                            index: 0,
                            questionTitle: ask.question,
                            rawOptions: ask.options,
                            existingSelections: [],
                            isMultiSelect: ask.isMultiSelect,
                            testIdPrefix: "q-opt-live-0"
                        )
                    ]
                }
                let fallbackPrompt = req.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines)
                return [
                    V3QuestionStepModel.make(
                        index: 0,
                        questionTitle: (fallbackPrompt?.isEmpty == false ? fallbackPrompt! : nil)
                            ?? lang.t("The agent needs your input", "Agent 需要你的回复"),
                        rawOptions: [],
                        existingSelections: [],
                        isMultiSelect: false,
                        testIdPrefix: "q-opt-live-0"
                    )
                ]
            }
            if !store.questionSteps.isEmpty {
                return store.questionSteps.enumerated().map { idx, item in
                    V3QuestionStepModel.make(
                        index: idx,
                        questionTitle: item.questionTitle,
                        rawOptions: item.options,
                        existingSelections: item.selectedOptions,
                        isMultiSelect: item.isMultiSelect,
                        testIdPrefix: "q-opt-live-\(idx)"
                    )
                }
            }
        }
        return Self.showcaseSteps
    }

    private var questionIdentity: String {
        let waitingKey = liveWaitingStep.map { "\($0.cascadeId):\($0.stepIndex)" } ?? "static"
        let promptsKey = displayedSteps.map(\.prompt).joined(separator: "|")
        return "\(waitingKey)::\(promptsKey)"
    }

    private var activeStep: V3QuestionStepModel {
        let list = displayedSteps
        return list[min(max(0, currentStepIndex), max(0, list.count - 1))]
    }

    private var isSubmitting: Bool {
        if let waiting = liveWaitingStep {
            return store.isSubmittingApproval(for: waiting)
        }
        return false
    }

    private var resolvedCounterLabel: String? {
        if let explicit = queueCountLabel?.trimmingCharacters(in: .whitespacesAndNewlines),
           !explicit.isEmpty {
            return explicit
        }
        let total = displayedSteps.count
        if total > 1 {
            return lang.t("\(currentStepIndex + 1) of \(total)", "\(currentStepIndex + 1) / \(total)")
        }
        return nil
    }

    private var currentSelection: Set<String> {
        guard hydratedIdentity == questionIdentity,
              let explicit = selectedByStep[activeStep.index] else {
            return activeStep.preselectedRawTitles
        }
        return explicit
    }

    private var hasCurrentSelection: Bool {
        !currentSelection.isEmpty
    }

    // MARK: - Body

    public var body: some View {
        let steps = displayedSteps
        let step = activeStep
        let isMultiStep = steps.count > 1
        let isLastStep = currentStepIndex >= steps.count - 1

        VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            // Title row: 17pt semibold question + optional muted "1 of N" counter
            VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s10) {
                    Text(step.prompt)
                        .pocketIonFont(.headline, maxPointSize: 21)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineSpacing(2)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)

                    if let counter = resolvedCounterLabel {
                        Text(counter)
                            .pocketIonFont(.footnote, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .fixedSize()
                            .accessibilityIdentifier("label-question-counter")
                    }
                }

                if let subtitle = step.subtitle, !subtitle.isEmpty {
                    Text(subtitle)
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)

            // Options list (radio or multi-select checkboxes); falls back gracefully when option-less
            if !step.orderedOptions.isEmpty {
                ViewThatFits(in: .vertical) {
                    optionsStack(for: step)
                    ScrollView(.vertical, showsIndicators: true) {
                        optionsStack(for: step)
                    }
                    .frame(maxHeight: 280)
                }
            } else {
                Text(lang.t("Type your answer in the field below.", "请在下方输入框中直接回复。"))
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.horizontal, PocketIonSpacing.s16)
            }

            if isNoLongerWaiting {
                Text(lang.t("This question is no longer waiting for an answer.", "这个问题已不再等待回答。"))
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .accessibilityIdentifier("q-not-waiting")
            }

            // Primary CTA: full-width 50pt (25pt radius) prominent monochrome Submit button
            if !step.orderedOptions.isEmpty {
                HStack(spacing: PocketIonSpacing.s8) {
                    if isMultiStep && currentStepIndex > 0 {
                        PocketIonCapsuleButton(
                            lang.t("Back", "上一步"),
                            role: .secondary,
                            size: .large,
                            isFullWidth: false,
                            accessibilityIdentifier: "q-btn-back"
                        ) {
                            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                currentStepIndex = max(0, currentStepIndex - 1)
                            }
                        }
                        .frame(minWidth: 104)
                    }

                    PocketIonCapsuleButton(
                        isLastStep ? lang.t("Submit", "提交") : lang.t("Next", "下一步"),
                        role: .prominent,
                        size: .large,
                        isFullWidth: true,
                        isLoading: isSubmitting,
                        accessibilityIdentifier: "q-btn-next"
                    ) {
                        advanceOrSubmit(steps: steps)
                    }
                    .disabled(!hasCurrentSelection)
                }
                .padding(.horizontal, PocketIonSpacing.s16)
            }
        }
        .padding(.vertical, PocketIonSpacing.s16)
        .modifier(ConditionalDockedGlassModifier(isEnabled: usesDockedGlassSurface))
        .accessibilityElement(children: .contain)
        .accessibilityLabel(lang.t("Question: \(step.prompt)", "问题：\(step.prompt)"))
        .accessibilityIdentifier("panel-docked-question")
        .task(id: questionIdentity) {
            if !store.isVerificationMode {
                store.syncActiveLiveQuestionFromSteps(stepIndex: stepIndex)
            }
            hydrateSelectionStateIfNeeded()
        }
    }

    // MARK: - Options List & Row

    private func optionsStack(for step: V3QuestionStepModel) -> some View {
        VStack(spacing: PocketIonSpacing.s2) {
            ForEach(step.orderedOptions, id: \.testId) { option in
                optionRow(option, step: step)
            }
        }
        // 6pt outer + 10pt row padding = 16pt leading alignment flush with Title and Submit CTA,
        // while the 14pt rounded selection wash extends 10pt outward into the dock margin.
        .padding(.horizontal, PocketIonSpacing.s6)
    }

    private func optionRow(
        _ option: V3ParsedQuestionOption,
        step: V3QuestionStepModel
    ) -> some View {
        let isSelected = currentSelection.contains(option.rawTitle)
        let rowShape = RoundedRectangle(cornerRadius: 14, style: .continuous)
        let selectedWash: Color = colorScheme == .dark
            ? Color.white.opacity(0.06)
            : Color(red: 12.0 / 255.0, green: 13.0 / 255.0, blue: 16.0 / 255.0, opacity: 0.04)

        return Button {
            if step.isMultiSelect || !isSelected { AntigravityHaptics.changed() }
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                if hydratedIdentity != questionIdentity {
                    hydrateSelectionStateIfNeeded()
                }
                var updated = selectedByStep[step.index] ?? step.preselectedRawTitles
                if step.isMultiSelect {
                    if isSelected {
                        updated.remove(option.rawTitle)
                    } else {
                        updated.insert(option.rawTitle)
                    }
                } else {
                    updated = [option.rawTitle]
                }
                selectedByStep[step.index] = updated
            }
        } label: {
            HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                selectionIndicator(isSelected: isSelected, isMultiSelect: step.isMultiSelect)
                    .padding(.top, 1)
                    .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    optionTitleLabel(for: option)

                    if let subtitle = option.subtitle, !subtitle.isEmpty {
                        Text(subtitle)
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineSpacing(2)
                            .multilineTextAlignment(.leading)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(PocketIonSpacing.s10)
            .background(isSelected ? selectedWash : Color.clear, in: rowShape)
            .contentShape(rowShape)
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityIdentifier(option.testId)
    }

    @ViewBuilder
    private func selectionIndicator(isSelected: Bool, isMultiSelect: Bool) -> some View {
        if isMultiSelect {
            let boxShape = RoundedRectangle(cornerRadius: 6, style: .continuous)
            if isSelected {
                ZStack {
                    boxShape
                        .fill(AntigravityTheme.inkReading)
                        .frame(width: 20, height: 20)
                    Image(systemName: "checkmark")
                        .font(.system(size: 11, weight: .bold))
                        .foregroundStyle(AntigravityTheme.canvasObsidian)
                }
            } else {
                boxShape
                    .strokeBorder(AntigravityTheme.inkMuted, lineWidth: 1.6)
                    .frame(width: 20, height: 20)
            }
        } else {
            if isSelected {
                ZStack {
                    Circle()
                        .fill(AntigravityTheme.inkReading)
                        .frame(width: 20, height: 20)
                    Circle()
                        .fill(AntigravityTheme.canvasObsidian)
                        .frame(width: 7, height: 7)
                }
            } else {
                Circle()
                    .strokeBorder(AntigravityTheme.inkMuted, lineWidth: 1.6)
                    .frame(width: 20, height: 20)
            }
        }
    }

    @ViewBuilder
    private func optionTitleLabel(for option: V3ParsedQuestionOption) -> some View {
        let titleSize = min(optionTitleMetric, 19)
        if option.isRecommended {
            let nameText = Text(option.displayTitle)
                .font(.system(size: titleSize, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkReading)
            let suffixText = Text(lang.t(" · Recommended", " · 推荐"))
                .font(.system(size: titleSize, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkMuted)
            Text("\(nameText)\(suffixText)")
                .multilineTextAlignment(.leading)
                .fixedSize(horizontal: false, vertical: true)
        } else {
            Text(option.displayTitle)
                .font(.system(size: titleSize, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkReading)
                .multilineTextAlignment(.leading)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    // MARK: - Actions & Hydration

    private func hydrateSelectionStateIfNeeded() {
        let identity = questionIdentity
        guard hydratedIdentity != identity else { return }
        hydratedIdentity = identity
        isNoLongerWaiting = false
        currentStepIndex = 0
        var defaults: [Int: Set<String>] = [:]
        for step in displayedSteps where !step.preselectedRawTitles.isEmpty {
            defaults[step.index] = step.preselectedRawTitles
        }
        selectedByStep = defaults
    }

    private func advanceOrSubmit(steps: [V3QuestionStepModel]) {
        guard !isSubmitting else { return }
        if currentStepIndex < steps.count - 1 {
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                currentStepIndex += 1
            }
        } else {
            submitSelectedAnswers(steps: steps)
        }
    }

    private func submitSelectedAnswers(steps: [V3QuestionStepModel]) {
        let waiting = store.waitingStep(at: stepIndex)
        // A verification scene has nobody who waits.
        guard waiting != nil || store.isVerificationMode else {
            isNoLongerWaiting = true
            AntigravityHaptics.failed()
            return
        }
        AntigravityHaptics.sent()
        var answers: [String] = []
        for step in steps {
            let chosen = selectedByStep[step.index] ?? step.preselectedRawTitles
            let orderedForStep = step.orderedOptions.map(\.rawTitle).filter { chosen.contains($0) }
            if orderedForStep.isEmpty {
                answers.append(contentsOf: chosen.sorted())
            } else {
                answers.append(contentsOf: orderedForStep)
            }
        }
        if let waiting {
            store.resolveWaitingStep(
                stepIndex: waiting.stepIndex,
                decision: .answerQuestion(selectedOptions: answers, customWriteIn: nil),
                stepOverride: waiting
            )
        }
        store.presentedSheet = nil
        onSubmitted?()
    }
}

private struct ConditionalDockedGlassModifier: ViewModifier {
    var isEnabled: Bool

    func body(content: Content) -> some View {
        if isEnabled {
            content.modifier(V3DockedGlassSurfaceModifier())
        } else {
            content
        }
    }
}

// MARK: - Backward-Compatible Wrapper & ESDD Showcase (`StructuredQuestionCardView`)

/// The agent's question outside the chat: in a sheet when `sheetKind` is set, else the verification scene
/// (`v2-ios-ask-question`) with the panel docked above a composer.
public struct StructuredQuestionCardView: View {
    @Bindable public var store: AntigravitySessionStore
    public var stepIndex: Int?
    public var sheetKind: PocketIonSheetKind?
    public var isDockedInline: Bool
    public var queueCountLabel: String?
    public var onSubmitted: (() -> Void)?

    @State private var composerDraftText: String = ""

    public init(
        store: AntigravitySessionStore,
        stepIndex: Int? = nil,
        sheetKind: PocketIonSheetKind? = nil,
        isDockedInline: Bool = false,
        queueCountLabel: String? = nil,
        onSubmitted: (() -> Void)? = nil
    ) {
        self.store = store
        self.stepIndex = stepIndex
        self.sheetKind = sheetKind
        self.isDockedInline = isDockedInline
        self.queueCountLabel = queueCountLabel
        self.onSubmitted = onSubmitted
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    public var body: some View {
        if isDockedInline {
            V3DockedQuestionPanelView(
                store: store,
                stepIndex: stepIndex,
                queueCountLabel: queueCountLabel,
                usesDockedGlassSurface: true,
                onSubmitted: onSubmitted
            )
        } else if let sheetKind {
            PocketIonModalSheet(
                sheetKind,
                header: sheetKind == .form
                    ? .title(lang.t("New question", "新问题"), wayOut: .cancel)
                    : .title(lang.t("Agent’s question", "Agent 的提问")),
                onClose: { store.presentedSheet = nil }
            ) {
                PocketIonSheetSection {
                    V3DockedQuestionPanelView(
                        store: store,
                        stepIndex: stepIndex,
                        queueCountLabel: queueCountLabel,
                        usesDockedGlassSurface: false,
                        onSubmitted: onSubmitted
                    )
                }
            }
            .accessibilityIdentifier("sheet-agent-question")
        } else {
            v3AskQuestionShowcaseBody
        }
    }

    // MARK: - ESDD Verification Scene (`v2-ios-ask-question`)

    private var v3AskQuestionShowcaseBody: some View {
        VStack(spacing: 0) {
            ScrollView(.vertical, showsIndicators: false) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
                    HStack {
                        Spacer(minLength: 44)
                        Text("Add a token-bucket limiter to POST /transfers.")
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

                    Text("The plan is approved. One decision before I write the store:")
                        .pocketIonFont(.subhead, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkLabel)
                        .lineSpacing(3)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, TopBarPolicy.contentTop())
                .padding(.bottom, PocketIonSpacing.s16)
                .antigravityReadableContentWidth()
            }

            VStack(spacing: PocketIonSpacing.s10) {
                V3DockedQuestionPanelView(
                    store: store,
                    stepIndex: stepIndex,
                    queueCountLabel: queueCountLabel,
                    usesDockedGlassSurface: true,
                    onSubmitted: {
                        onSubmitted?()
                        store.currentRoute = .chatAndComposer
                    }
                )

                showcaseComposerBar
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.bottom, PocketIonSpacing.s10)
            .antigravityReadableContentWidth()
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            questionBar
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }

    private var questionBar: some View {
        let navTitle = store.isVerificationMode
            ? "Add rate limiter"
            : (store.activeSummary?.title ?? lang.t("Plan interview", "规划访谈"))
        let rawProject = store.activeSummary?.projectSlug ?? ""
        let projectLabel = store.isVerificationMode
            ? "ledger-svc"
            : AntigravityCloudDetector.displayProjectLabel(
                rawProject,
                fallback: lang.t(AntigravityCloudDetector.noProjectDisplayName, "最近")
            )

        return PocketIonPageBar(keepsButtonsBesideSystemBar: true) {
            VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
                PocketIonPageBarName(navTitle)

                Text("\(projectLabel) · main")
                    .pocketIonPageBarDetailFont()
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
            }
        } leading: {
            AntigravityBackButton(
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                accessibilityLabel: lang.t("Back", "返回"),
                accessibilityIdentifier: "btn-back-from-question"
            ) {
                store.presentedSheet = nil
                store.currentRoute = .chatAndComposer
            }
        } trailing: {
            AntigravityGlassIconButton(
                systemImage: "ellipsis",
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                accessibilityLabel: lang.t("More", "更多"),
                accessibilityIdentifier: "btn-question-more"
            ) {
                store.presentedSheet = nil
                store.currentRoute = .chatAndComposer
            }
        }
    }

    private var showcaseComposerBar: some View {
        let hasText = !composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return PocketIonComposerChromeContainer(
            isExpanded: false,
            isFocused: false
        ) {
            TextField(
                V3DockedQuestionComposerBridge.composerPlaceholder(language: lang),
                text: $composerDraftText
            )
            .pocketIonFont(.callout, maxPointSize: 19)
            .foregroundStyle(AntigravityTheme.inkReading)
            .submitLabel(.send)
            .onSubmit {
                submitShowcaseComposerFreeText()
            }
            .accessibilityIdentifier("composer-question-free-answer")
            .padding(.horizontal, PocketIonMetrics.Composer.besideButton)
        } leading: {
            PocketIonComposerPlusButton {}
        } middle: {
            EmptyView()
        } trailing: {
            PocketIonComposerActionButton(
                mode: hasText ? .send : .stop,
                accessibilityIdentifier: "btn-composer-question-action"
            ) {
                if hasText {
                    submitShowcaseComposerFreeText()
                }
            }
        }
    }

    private func submitShowcaseComposerFreeText() {
        let draft = composerDraftText
        let trimmed = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        composerDraftText = ""
        if !V3DockedQuestionComposerBridge.submitFreeTextAnswer(
            trimmed,
            store: store,
            stepIndex: stepIndex,
            onAnswered: onSubmitted
        ) {
            store.composerDraftText = trimmed
            store.sendCurrentDraft()
        }
        store.currentRoute = .chatAndComposer
    }
}
