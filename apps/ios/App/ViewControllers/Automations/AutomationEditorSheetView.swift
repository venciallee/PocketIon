import SwiftUI
import AntigravityData

/// New automation (UE `v2-ios-automation-new`): Instructions first with the cursor waiting, then Schedule, then
/// Options. Only the instructions are needed to create one.
struct AutomationEditorSheetView: View {
    @Bindable var store: AntigravitySessionStore
    let onDismiss: () -> Void

    private var lang: AppLanguage { store.appearancePreferences.language }

    private static let defaultProjectToken = "__default__"
    private static let allProjectsToken = "__all__"

    @State private var displayName: String
    @State private var promptText: String
    @State private var schedule: AutomationSchedule
    /// The cron a prompt such as "every 15 minutes" asked for, used while the form has no words for it.
    @State private var promptCron: String
    @State private var selectedProjectToken: String
    @State private var selectedModelArg: String?
    @State private var selectedModelLabel: String
    @State private var isSubmitting: Bool = false
    @State private var submitError: String? = nil
    @State private var isShowingSignIn: Bool = false
    @FocusState private var isInstructionsFocused: Bool

    init(
        store: AntigravitySessionStore,
        initialPromptSeed: String = "",
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.onDismiss = onDismiss

        let seed = initialPromptSeed.trimmingCharacters(in: .whitespacesAndNewlines)
        let parsed = seed.isEmpty ? nil : AutomationScheduleCodec.parseNaturalLanguagePrompt(seed)
        _displayName = State(initialValue: parsed?.displayName ?? "")
        _promptText = State(initialValue: parsed?.prompt ?? "")
        _schedule = State(
            initialValue: parsed.map { AutomationSchedule(cron: $0.cronExpression) } ?? AutomationSchedule(cadence: .daily)
        )
        _promptCron = State(initialValue: parsed?.cronExpression ?? "")
        _selectedProjectToken = State(initialValue: Self.defaultProjectToken)
        _selectedModelArg = State(initialValue: nil)
        _selectedModelLabel = State(initialValue: store.selectedModelConfig.displayName)
    }

    private var runsIn: AgentsHostFilterScope { store.newAutomationScope }

    /// The cloud picks the model itself and can't open an automation to every project.
    private var runsInCloud: Bool { runsIn == .antigravityCloud }

    private var projects: [ProjectWorkspace] { store.automationProjects(in: runsIn) }

    private var targetDisplayLabel: String {
        if selectedProjectToken == Self.defaultProjectToken {
            return lang.t("None", "无")
        }
        if selectedProjectToken == Self.allProjectsToken {
            return lang.t("All projects", "所有项目")
        }
        return selectedProjectToken
    }

    private var resolvedProjectParams: (slug: String, projectId: String?, allProjects: Bool) {
        if selectedProjectToken == Self.allProjectsToken {
            return ("All projects", nil, true)
        }
        if selectedProjectToken == Self.defaultProjectToken {
            return ("This Computer", nil, false)
        }
        let localId = projects.first(where: { $0.name == selectedProjectToken })?.localProjectId
        return (selectedProjectToken, localId, false)
    }

    private var hasValidPrompt: Bool {
        !promptText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private var canSubmit: Bool {
        !isSubmitting && hasValidPrompt
    }

    /// Something typed would be lost.
    private var isDirty: Bool {
        hasValidPrompt || !displayName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        PocketIonModalSheet(
            .form,
            header: .title(PocketIonWords.newAutomation(lang), wayOut: .cancel),
            action: .init(
                lang.t("Create", "创建"),
                isEnabled: hasValidPrompt,
                isWorking: { isSubmitting },
                workingLabel: lang.t("Saving…", "保存中…")
            ) {
                Task { await submit() }
            },
            isDirty: isDirty,
            identifiers: .init(action: "btn-automation-editor-submit"),
            onClose: onDismiss
        ) {
            if let err = submitError, !err.isEmpty {
                AutomationSaveErrorBanner(
                    message: err,
                    lang: lang,
                    onSignIn: store.automationsNeedSignIn ? { isShowingSignIn = true } : nil
                )
            }

            AutomationInstructionsSection(
                lang: lang,
                text: $promptText,
                isFocused: $isInstructionsFocused,
                accessibilityIdentifier: "field-automation-editor-prompt"
            )

            AutomationScheduleSection(
                lang: lang,
                schedule: $schedule,
                customLabel: AutomationScheduleCodec.humanReadableSchedule(from: promptCron, language: lang, clock: .page),
                repeatIdentifier: "picker-automation-editor-repeat",
                timeIdentifier: "picker-automation-editor-time"
            )

            VStack(alignment: .leading, spacing: PocketIonPopupSpec.underTitle) {
                PocketIonSheetSection(lang.t("Options", "选项")) {
                    if !runsInCloud { modelMenu }
                    projectMenu
                    AutomationNameRow(
                        lang: lang,
                        text: $displayName,
                        accessibilityIdentifier: "field-automation-editor-name"
                    )
                }
                PocketIonPageNote(AutomationFormText.runNote(host: store.automationHostName(of: runsIn), lang: lang))
            }
        }
        .task {
            // The one field that is needed has the cursor; a prompt that came along is left alone to read.
            if promptText.isEmpty { isInstructionsFocused = true }
        }
        .googleSignInSheet(isPresented: $isShowingSignIn, store: store) { submitError = nil }
    }

    private func pickModel(_ modelArg: String?, label: String) {
        if modelArg != selectedModelArg { AntigravityHaptics.changed() }
        selectedModelArg = modelArg
        selectedModelLabel = label
    }

    private func pickProject(_ token: String) {
        if token != selectedProjectToken { AntigravityHaptics.changed() }
        selectedProjectToken = token
    }

    private var modelMenu: some View {
        Menu {
            Button {
                pickModel(nil, label: store.selectedModelConfig.displayName)
            } label: {
                Text(lang.t("\(store.selectedModelConfig.displayName) (Default)", "\(store.selectedModelConfig.displayName)（默认）"))
            }
            Divider()
            ForEach(store.availableModels.filter { !$0.isDisabled }) { model in
                Button {
                    pickModel(model.modelId, label: model.displayName)
                } label: {
                    if selectedModelArg == model.modelId {
                        Label(model.displayName, systemImage: "checkmark")
                    } else {
                        Text(model.displayName)
                    }
                }
            }
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: "sparkles", slot: .neutral),
                title: lang.t("Model", "模型"),
                trailingValue: selectedModelLabel,
                showsChevron: true,
                minHeight: PocketIonSpacing.streamCardMinHeight
            )
        }
        .accessibilityIdentifier("picker-automation-editor-model")
    }

    private var projectMenu: some View {
        Menu {
            Button(lang.t("None", "无")) {
                pickProject(Self.defaultProjectToken)
            }
            if !runsInCloud {
                Button(lang.t("All projects", "所有项目")) {
                    pickProject(Self.allProjectsToken)
                }
            }
            if !projects.isEmpty {
                Divider()
                ForEach(projects) { proj in
                    Button(proj.name) {
                        pickProject(proj.name)
                    }
                }
            }
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: "folder.fill", slot: .neutral),
                title: lang.t("Project", "项目"),
                trailingValue: targetDisplayLabel,
                showsChevron: true,
                minHeight: PocketIonSpacing.streamCardMinHeight
            )
        }
        .accessibilityIdentifier("picker-automation-editor-project")
    }

    private func submit() async {
        guard canSubmit else { return }
        isSubmitting = true
        submitError = nil
        defer { isSubmitting = false }

        let trimmedPrompt = promptText.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveTitle = AutomationFormText.effectiveName(typed: displayName, instructions: trimmedPrompt)

        let cron = schedule.cron ?? promptCron
        let target = resolvedProjectParams
        let start = ContinuousClock.now
        let success = await store.createAutomation(
            displayName: effectiveTitle,
            prompt: trimmedPrompt,
            cronExpression: cron,
            projectSlug: target.slug,
            projectId: target.projectId,
            allProjects: target.allProjects,
            modelArg: selectedModelArg,
            description: "\(AutomationScheduleCodec.humanReadableSchedule(from: cron)): \(trimmedPrompt)",
            enableImmediately: true,
            instanceUuidOverride: runsInCloud ? DirectOnePlatformCodec.cloudTriggerOriginUuid : nil
        )
        // The store plays what was refused.
        if success {
            AntigravityHaptics.ended(worked: true, since: start)
            onDismiss()
        } else {
            submitError = store.automationsErrorText ?? PocketIonWords.couldnt(lang.t("save the automation", "保存自动化"), lang)
        }
    }
}
