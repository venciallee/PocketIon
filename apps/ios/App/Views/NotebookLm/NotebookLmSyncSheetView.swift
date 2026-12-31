import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Single `PocketIonSheetStack` hosting the complete iOS Sync to NotebookLM flow (`v2-ios-notebooklm-*`,
/// `v2-ds-notebooklm`): Connect, Main, Format menu, Notebook Picker, New Notebook, Artifacts Picker,
/// Preview/Reading/Edited inline editor, Progress/Done/Partly, and Errors (`401`/`403`/`404`/`429`/`nothing`).
public struct NotebookLmSyncSheetView: View {
    private enum Route: Hashable {
        case notebookPicker
        case newNotebook
        case artifactsPicker
        case notePreview
        case noteReading
    }

    public let store: AntigravitySessionStore
    public let cascadeId: String
    public let conversationTitle: String
    public let preselectedArtifactPath: String?
    public let openSavedNoteDirectly: Bool
    public let onDismiss: () -> Void

    @Environment(\.openURL) private var openURL
    private var service: NotebookLmService { NotebookLmService.shared }
    private var language: AppLanguage { store.appearancePreferences.language }

    @State private var path: [Route] = []
    @State private var selectedFormat: NotebookLmFormat = .studyNotes
    @State private var selectedNotebookName: String? = nil
    @State private var selectedNotebookTitle: String? = nil
    @State private var includeConversation: Bool = true
    @State private var incrementalScope: NotebookLmIncrementalScope = .onlyNew
    @State private var markdownImageMode: NotebookLmMarkdownImageMode = .mergedIntoNote
    @State private var selectedArtifactPaths: Set<String> = []
    @State private var includeWebLinks: Bool = true
    @State private var previewEveryTime: Bool = true
    @State private var notebookSearch: String = ""
    @State private var newNotebookTitle: String = ""
    @State private var isCreatingNotebook: Bool = false
    @State private var isConnecting: Bool = false
    @State private var authError: NotebookLmError? = nil
    @State private var customClientIdInput: String = NotebookLmService.shared.customClientId
    @State private var lastSavedNote: NotebookLmSavedNote? = nil
    @State private var editorHistory: NotebookLmNoteEditorHistory = NotebookLmNoteEditorHistory(
        NotebookLmNoteDocument(title: "", blocks: [])
    )
    @State private var readingEditedAfterSync: Bool = false

    public init(
        store: AntigravitySessionStore,
        cascadeId: String,
        conversationTitle: String,
        preselectedArtifactPath: String? = nil,
        openSavedNoteDirectly: Bool = false,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.cascadeId = cascadeId
        self.conversationTitle = conversationTitle
        self.preselectedArtifactPath = preselectedArtifactPath
        self.openSavedNoteDirectly = openSavedNoteDirectly
        self.onDismiss = onDismiss
    }

    private var steps: [CascadeStep] {
        store.stepsByCascadeId[cascadeId] ?? []
    }

    private var classifiedArtifacts: [NotebookLmArtifactItem] {
        store.activeArtifacts.map { NotebookLmArtifactClassifier.classify($0) }
    }

    private var selectedArtifacts: [NotebookLmArtifactItem] {
        classifiedArtifacts.filter { $0.isSelectable && selectedArtifactPaths.contains($0.artifactPath) }
    }

    private var afterStep: Int? {
        guard lastSavedNote != nil, incrementalScope == .onlyNew else { return nil }
        return lastSavedNote?.syncedUpToStepIndex
    }

    private var totalTurns: Int {
        NotebookLmQuickCleanBuilder.countConversationTurns(steps)
    }

    private var newTurns: Int {
        guard let upTo = lastSavedNote?.syncedUpToStepIndex else { return 0 }
        return NotebookLmQuickCleanBuilder.countConversationTurns(steps, afterStepIndex: upTo)
    }

    private var extractedLinks: [(label: String, url: String)] {
        NotebookLmWebLinkExtractor.extractFromSteps(steps, afterStepIndex: afterStep)
    }

    private var activeJob: NotebookLmActiveJob? {
        service.activeJob(for: cascadeId)
    }

    private var isHostOffline: Bool {
        !store.activeHost.isOnline && !store.isLiveBackendConnected
    }

    private var hostDisplayName: String {
        store.activeHost.hostname.isEmpty ? "Computer" : store.activeHost.hostname
    }

    private var computerNames: [String] {
        var names: [String] = []
        if !store.activeHost.hostname.isEmpty { names.append(store.activeHost.hostname) }
        for h in store.hosts where !h.hostname.isEmpty { names.append(h.hostname) }
        return Array(Set(names))
    }

    private var effectiveError: NotebookLmError? {
        if let authError { return authError }
        if let job = activeJob, job.phase == .failed { return job.error }
        return nil
    }

    public var body: some View {
        PocketIonSheetStack(.short, path: $path) {
            rootPage
        } destination: { route in
            switch route {
            case .notebookPicker:
                notebookPickerPage
            case .newNotebook:
                newNotebookPage
            case .artifactsPicker:
                artifactsPickerPage
            case .notePreview:
                notePreviewPage
            case .noteReading:
                noteReadingPage
            }
        }
        .onAppear {
            initializeState()
            service.markSheetOpen(cascadeId, open: true)
        }
        .onDisappear {
            service.markSheetOpen(cascadeId, open: false)
        }
        .onChange(of: activeJob?.phase) { _, newPhase in
            guard let job = activeJob else { return }
            if newPhase == .awaitingPreview, let doc = job.draftDocument {
                editorHistory = NotebookLmNoteEditorHistory(doc)
                if !path.contains(.notePreview) { path.append(.notePreview) }
            } else if newPhase == .done || newPhase == .partlySynced {
                lastSavedNote = service.loadSavedNote(for: cascadeId)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet-notebooklm-sync")
    }

    // MARK: - Root Page (Connect / Main / Progress / Errors)

    private var rootPage: some View {
        let showError = effectiveError != nil
        let showProgress = !showError && service.isConnected && activeJob != nil &&
            activeJob?.phase != .awaitingPreview && activeJob?.phase != .failed

        return PocketIonModalSheet(
            .short,
            header: .title(PocketIonWords.syncTo(PocketIonWords.notebookApp(language), language)),
            skeleton: nil,
            onClose: onDismiss
        ) {
            if showError, let err = effectiveError {
                errorBody(err)
            } else if !service.isConnected {
                connectBody
            } else if showProgress, let job = activeJob {
                progressBody(job)
            } else {
                mainBody
            }
        } pinned: {
            if showError, let err = effectiveError {
                errorFooter(err)
            } else if !service.isConnected {
                connectFooter
            } else if showProgress, let job = activeJob {
                progressFooter(job)
            } else {
                mainFooter
            }
        }
    }

    // MARK: - 1. First-Time Connect

    private var connectBody: some View {
        VStack(spacing: PocketIonSpacing.s16) {
            VStack(spacing: PocketIonSpacing.s8) {
                Text(PocketIonWords.connectGoogleTitle(language))
                    .font(.system(size: 22, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .multilineTextAlignment(.center)
                Text(PocketIonWords.connectGoogleWhy(language))
                    .pocketIonFont(.subhead)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
            }
            .padding(.bottom, PocketIonSpacing.s4)

            PocketIonSheetSection {
                PocketIonListRow(
                    leading: .bareSymbol(systemName: "eye", color: AntigravityTheme.inkSecondary),
                    title: PocketIonWords.onlyNotebooks(language),
                    subtitle: PocketIonWords.onlyNotebooksWhy(language),
                    subtitleLineLimit: 3
                )
                PocketIonListRow(
                    leading: .bareSymbol(systemName: "lock.fill", color: AntigravityTheme.inkSecondary),
                    title: PocketIonWords.signInStaysHere(language),
                    subtitle: PocketIonWords.signInStaysHereWhy(language),
                    subtitleLineLimit: 3
                )
                PocketIonListRow(
                    leading: .bareSymbol(systemName: "person.2.fill", color: AntigravityTheme.inkSecondary),
                    title: PocketIonWords.personalAccount(language),
                    subtitle: PocketIonWords.personalAccountWhy(language),
                    subtitleLineLimit: 3
                )
            }

            Text(PocketIonWords.notebookRenamed(language))
                .pocketIonFont(.footnote)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
        }
    }

    private var connectFooter: some View {
        VStack(spacing: 4) {
            notebookLmSolidButton(PocketIonWords.connectGoogle(language), isLoading: isConnecting) {
                startGoogleConnect(forceSelectAccount: false)
            }
            .accessibilityIdentifier("btn-notebooklm-connect")
            notebookLmQuietButton(PocketIonWords.sharePdfInstead(language)) {
                shareFallbackQuickCleanPdf()
            }
            .accessibilityIdentifier("btn-notebooklm-share-pdf")
        }
    }

    // MARK: - 2. Main Configuration Sheet

    private var mainBody: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                PocketIonSheetSection {
                    Menu {
                        Section(PocketIonWords.aiDistill(language)) {
                            ForEach(NotebookLmFormat.aiFormats) { fmt in
                                Button {
                                    selectedFormat = fmt
                                    AntigravityHaptics.changed()
                                } label: {
                                    Text(fmt.label(language))
                                    Text(fmt.subtitle(language))
                                    if selectedFormat == fmt { Image(systemName: "checkmark") }
                                }
                            }
                        }
                        Section {
                            Button {
                                selectedFormat = .quickClean
                                AntigravityHaptics.changed()
                            } label: {
                                Text(NotebookLmFormat.quickClean.label(language))
                                Text(NotebookLmFormat.quickClean.subtitle(language))
                                if selectedFormat == .quickClean { Image(systemName: "checkmark") }
                            }
                        }
                    } label: {
                        PocketIonListRow(
                            title: PocketIonWords.syncFormat(language),
                            subtitle: selectedFormat.subtitle(language)
                        ) {
                            HStack(spacing: 5) {
                                Text(selectedFormat.label(language))
                                    .pocketIonFont(.callout)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                Image(systemName: "chevron.up.chevron.down")
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                            }
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("row-notebooklm-format")

                    Button {
                        path.append(.notebookPicker)
                        if service.notebooks.isEmpty {
                            Task { _ = await service.loadNotebooks() }
                        }
                    } label: {
                        PocketIonListRow(
                            title: PocketIonWords.notebook(language),
                            trailingValue: (selectedNotebookTitle?.isEmpty == false ? selectedNotebookTitle : nil)
                                ?? PocketIonWords.chooseNotebook(language),
                            showsChevron: true
                        )
                    }
                    .buttonStyle(.pocketIonRow)
                    .accessibilityIdentifier("row-notebooklm-notebook")

                    if let saved = lastSavedNote {
                        let ago = PocketIonTime.ago(Date(timeIntervalSince1970: Double(saved.syncedAtEpochMs) / 1000.0), style: .line, language)
                        Button {
                            editorHistory = NotebookLmNoteEditorHistory(saved.document)
                            readingEditedAfterSync = saved.editedAfterSync
                            path.append(.noteReading)
                        } label: {
                            PocketIonListRow(
                                title: PocketIonWords.lastNote(language),
                                subtitle: "\(saved.format.label(language)) · \(PocketIonWords.syncedAgo(ago, language))",
                                showsChevron: true
                            )
                        }
                        .buttonStyle(.pocketIonRow)
                        .accessibilityIdentifier("row-notebooklm-last-note")
                    }
                }

                if isHostOffline && selectedFormat.isAiDistill {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .foregroundStyle(AntigravityTheme.statusWaiting)
                        Text(PocketIonWords.distillNeeds(hostDisplayName, language))
                            .pocketIonFont(.footnote)
                            .foregroundStyle(AntigravityTheme.statusWaitingText)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        notebookLmTonalButton(PocketIonWords.useQuickClean(language), height: 34, fullWidth: false) {
                            selectedFormat = .quickClean
                        }
                        .accessibilityIdentifier("btn-notebooklm-use-quick-clean")
                    }
                    .padding(.horizontal, PocketIonSpacing.s4)
                } else if selectedFormat.isAiDistill {
                    Text(PocketIonWords.aiDistillWhy(language))
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.horizontal, PocketIonSpacing.s4)
                }
            }

            PocketIonSheetSection(PocketIonWords.include(language)) {
                PocketIonListRow(
                    title: PocketIonWords.thisConversation(language),
                    subtitle: "\(PocketIonWords.turns(totalTurns, language)) · \(PocketIonWords.toolOutputLeftOut(language))"
                ) {
                    Toggle("", isOn: $includeConversation)
                        .labelsHidden()
                        .tint(AntigravityTheme.statusDone)
                        .accessibilityIdentifier("switch-notebooklm-conversation")
                }

                if lastSavedNote != nil && includeConversation && newTurns > 0 {
                    Menu {
                        Button {
                            incrementalScope = .onlyNew
                        } label: {
                            Text(PocketIonWords.onlyNew(language))
                            Text(PocketIonWords.newTurns(newTurns, language))
                            if incrementalScope == .onlyNew { Image(systemName: "checkmark") }
                        }
                        Button {
                            incrementalScope = .allOfIt
                        } label: {
                            Text(PocketIonWords.allOfIt(language))
                            Text(PocketIonWords.turns(totalTurns, language))
                            if incrementalScope == .allOfIt { Image(systemName: "checkmark") }
                        }
                    } label: {
                        PocketIonListRow(
                            title: incrementalScope.label(language),
                            subtitle: incrementalScope == .onlyNew
                                ? PocketIonWords.newTurns(newTurns, language)
                                : PocketIonWords.turns(totalTurns, language)
                        ) {
                            Image(systemName: "chevron.up.chevron.down")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("row-notebooklm-scope")
                }

                if !classifiedArtifacts.isEmpty {
                    let summary = selectedArtifacts.map(\.displayName).joined(separator: ", ")
                    Button {
                        path.append(.artifactsPicker)
                    } label: {
                        PocketIonListRow(
                            title: language.t("Artifacts", "产物"),
                            subtitle: summary.isEmpty ? nil : summary,
                            trailingValue: "\(selectedArtifacts.count)",
                            showsChevron: true
                        )
                    }
                    .buttonStyle(.pocketIonRow)
                    .accessibilityIdentifier("row-notebooklm-artifacts")
                }

                if !extractedLinks.isEmpty {
                    PocketIonListRow(
                        title: PocketIonWords.webLinks(language),
                        subtitle: PocketIonWords.webPages(extractedLinks.count, language)
                    ) {
                        Toggle("", isOn: $includeWebLinks)
                            .labelsHidden()
                            .tint(AntigravityTheme.statusDone)
                            .accessibilityIdentifier("switch-notebooklm-weblinks")
                    }
                }
            }
        }
    }

    private var mainFooter: some View {
        let hasSomething = includeConversation || !selectedArtifacts.isEmpty || (includeWebLinks && !extractedLinks.isEmpty)
        let canStart = !(selectedNotebookName?.isEmpty ?? true) && hasSomething && !(isHostOffline && selectedFormat.isAiDistill)
        let label: String = {
            if selectedFormat.isAiDistill {
                return previewEveryTime ? PocketIonWords.distillAndPreview(language) : PocketIonWords.distillAndSync(language)
            }
            return previewEveryTime ? PocketIonWords.preview(language) : PocketIonWords.syncTo(PocketIonWords.notebookApp(language), language)
        }()
        return notebookLmSolidButton(label, isEnabled: canStart) {
            launchSyncOrPreview()
        }
        .accessibilityIdentifier("btn-notebooklm-primary")
    }

    // MARK: - 3. Notebook Picker & New Notebook

    private var notebookPickerPage: some View {
        let trimmed = notebookSearch.trimmingCharacters(in: .whitespacesAndNewlines)
        let filtered = trimmed.isEmpty
            ? service.notebooks
            : service.notebooks.filter { $0.displayName.localizedCaseInsensitiveContains(trimmed) }
        let usedHere = filtered.filter { $0.lastSyncedEpochMs != nil }.sorted { ($0.lastSyncedEpochMs ?? 0) > ($1.lastSyncedEpochMs ?? 0) }
        let allOther = filtered.filter { $0.lastSyncedEpochMs == nil }

        let state: PocketIonSheetState = {
            if service.isLoadingNotebooks && service.notebooks.isEmpty { return .loading }
            if service.notebooksError != nil && service.notebooks.isEmpty {
                return .failed(
                    title: PocketIonWords.couldnt(language.t("load notebooks", "加载笔记本"), language),
                    message: PocketIonWords.didntAnswer(PocketIonWords.notebookApp(language), language)
                ) {
                    Task { _ = await service.loadNotebooks() }
                }
            }
            if service.notebooks.isEmpty {
                return .empty(
                    title: PocketIonWords.noneYet(language.t("notebooks", "笔记本"), language),
                    message: PocketIonWords.firstNotebook(language)
                )
            }
            if filtered.isEmpty {
                return .empty(title: PocketIonWords.noMatches(trimmed, language), message: "")
            }
            return .content
        }()

        return PocketIonModalSheet(
            .list,
            header: .search(PocketIonWords.searchNotebooks(language), text: $notebookSearch, wayOut: .back),
            state: state,
            skeleton: .init(showsIcon: false, showsSecondLine: true)
        ) {
            if !usedHere.isEmpty {
                PocketIonSheetSection(PocketIonWords.usedHere(language)) {
                    ForEach(usedHere) { nb in
                        let subParts = [
                            nb.sourceCount.map { PocketIonWords.sources($0, language) },
                            nb.lastSyncedEpochMs.map { ms in
                                PocketIonWords.syncedAgo(PocketIonTime.ago(Date(timeIntervalSince1970: Double(ms) / 1000.0), style: .line, language), language)
                            }
                        ].compactMap { $0 }.joined(separator: " · ")
                        Button {
                            selectNotebook(nb)
                        } label: {
                            PocketIonListRow(
                                title: nb.displayName,
                                subtitle: subParts.isEmpty ? nil : subParts,
                                isSelected: nb.name == selectedNotebookName
                            )
                        }
                        .buttonStyle(.pocketIonRow)
                    }
                }
            }
            if !allOther.isEmpty {
                PocketIonSheetSection(PocketIonWords.allNotebooks(language)) {
                    ForEach(allOther) { nb in
                        let sub = nb.createTimeIso.map { PocketIonWords.createdOn(shortIsoDate($0), language) }
                        Button {
                            selectNotebook(nb)
                        } label: {
                            PocketIonListRow(
                                title: nb.displayName,
                                subtitle: sub,
                                isSelected: nb.name == selectedNotebookName
                            )
                        }
                        .buttonStyle(.pocketIonRow)
                    }
                }
            }
        } pinned: {
            notebookLmTonalButton(PocketIonWords.newNotebook(language), systemImage: "plus") {
                newNotebookTitle = conversationTitle
                path.append(.newNotebook)
            }
            .accessibilityIdentifier("btn-notebooklm-new-notebook")
        }
    }

    private var newNotebookPage: some View {
        let canCreate = !newNotebookTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !isCreatingNotebook
        return PocketIonModalSheet(
            .list,
            header: .title(PocketIonWords.newNotebook(language), wayOut: .back),
            skeleton: nil
        ) {
            PocketIonSheetSection {
                TextField(PocketIonWords.newNotebook(language), text: $newNotebookTitle)
                    .pocketIonFont(.callout)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .pocketIonSheetRow(lines: 1, hasIcon: false)
                    .accessibilityIdentifier("field-notebooklm-new-name")
            }
        } pinned: {
            notebookLmSolidButton(PocketIonWords.done(language), isEnabled: canCreate, isLoading: isCreatingNotebook) {
                createNotebookAndSelect()
            }
            .accessibilityIdentifier("btn-notebooklm-create-notebook")
        }
    }

    // MARK: - 4. Artifacts Picker

    private var artifactsPickerPage: some View {
        let supported = classifiedArtifacts.filter(\.isSelectable)
        let ordered = supported.filter { selectedArtifactPaths.contains($0.artifactPath) } +
            supported.filter { !selectedArtifactPaths.contains($0.artifactPath) }
        let unsupported = classifiedArtifacts.filter { !$0.isSelectable }
        let hasMdOrImages = supported.contains { $0.disposition.followsMarkdownImageMode }

        return PocketIonModalSheet(
            .list,
            header: .title(
                language.t("Artifacts", "产物"),
                subtitle: PocketIonWords.selected(selectedArtifacts.count, language),
                wayOut: .back
            ),
            skeleton: nil
        ) {
            if hasMdOrImages {
                PocketIonSheetSection {
                    Menu {
                        ForEach(NotebookLmMarkdownImageMode.allCases, id: \.self) { m in
                            Button {
                                markdownImageMode = m
                            } label: {
                                Text(m.label(language))
                                if markdownImageMode == m { Image(systemName: "checkmark") }
                            }
                        }
                    } label: {
                        PocketIonListRow(title: PocketIonWords.markdownAndImages(language)) {
                            HStack(spacing: 4) {
                                Text(markdownImageMode.label(language))
                                    .pocketIonFont(.subhead)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                Image(systemName: "chevron.up.chevron.down")
                                    .font(.system(size: 11, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                            }
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
            if !ordered.isEmpty {
                PocketIonSheetSection {
                    ForEach(ordered) { art in
                        let isOn = selectedArtifactPaths.contains(art.artifactPath)
                        Button {
                            if isOn { selectedArtifactPaths.remove(art.artifactPath) } else { selectedArtifactPaths.insert(art.artifactPath) }
                        } label: {
                            PocketIonListRow(
                                leading: .bareSymbol(systemName: artifactSymbol(art), color: AntigravityTheme.inkSecondary),
                                title: art.displayName,
                                subtitle: art.subtitle(language, markdownImageMode: markdownImageMode)
                            ) {
                                Image(systemName: isOn ? "checkmark.circle.fill" : "circle")
                                    .font(.system(size: 22))
                                    .foregroundStyle(isOn ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted)
                            }
                        }
                        .buttonStyle(.pocketIonRow)
                    }
                }
            }
            if !unsupported.isEmpty {
                PocketIonSheetSection(PocketIonWords.cantSyncYet(language)) {
                    ForEach(unsupported) { art in
                        PocketIonListRow(
                            leading: .bareSymbol(systemName: artifactSymbol(art), color: AntigravityTheme.inkMuted),
                            title: art.displayName,
                            subtitle: art.subtitle(language, markdownImageMode: markdownImageMode),
                            isDisabled: true
                        )
                    }
                }
            }
        } pinned: { EmptyView() }
    }

    // MARK: - 5. Preview & Reading Pages

    private var notePreviewPage: some View {
        NotebookLmNoteEditorView(
            language: language,
            mode: .preview,
            format: activeJob?.format ?? selectedFormat,
            notebookTitle: activeJob?.notebookTitle ?? selectedNotebookTitle ?? "",
            history: $editorHistory,
            goesWithItSummary: activeJob?.extraSourcesSummary ?? "",
            previewEveryTime: Binding(
                get: { previewEveryTime },
                set: { next in
                    previewEveryTime = next
                    _ = service.updatePreferences { $0.previewEveryTime = next }
                }
            ),
            isSignedOutOnPreview: effectiveError == .signedOut || !service.isConnected,
            imageBytesByPath: activeJob?.imageBytesByPath ?? [:],
            onDocumentChanged: { _ in },
            onSyncPrimary: {
                service.pushPreparedNote(store: store, cascadeId: cascadeId, document: editorHistory.current, language: language)
                path.removeAll()
            },
            onConnectAgain: { startGoogleConnect(forceSelectAccount: false) },
            onOpenInNotebookLM: { openExternalNotebookLM() },
            onSharePdf: { sharePdf(document: editorHistory.current, images: activeJob?.imageBytesByPath ?? [:]) },
            onBack: {
                service.cancelBeforeSend(cascadeId)
                if !path.isEmpty { path.removeLast() }
            }
        )
    }

    private var noteReadingPage: some View {
        NotebookLmNoteEditorView(
            language: language,
            mode: readingEditedAfterSync ? .editedAfterSync : .reading,
            format: lastSavedNote?.format ?? activeJob?.format ?? selectedFormat,
            notebookTitle: lastSavedNote?.notebookTitle ?? activeJob?.notebookTitle ?? selectedNotebookTitle ?? "",
            history: $editorHistory,
            goesWithItSummary: "",
            previewEveryTime: $previewEveryTime,
            isSignedOutOnPreview: false,
            imageBytesByPath: activeJob?.imageBytesByPath ?? [:],
            onDocumentChanged: { updatedDoc in
                readingEditedAfterSync = true
                let base = lastSavedNote ?? NotebookLmSavedNote(
                    cascadeId: cascadeId,
                    format: activeJob?.format ?? selectedFormat,
                    notebookName: selectedNotebookName ?? "",
                    notebookTitle: selectedNotebookTitle ?? "",
                    document: updatedDoc,
                    syncedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
                    syncedUpToStepIndex: steps.map(\.stepIndex).max() ?? 0,
                    editedAfterSync: true
                )
                var next = base
                next.document = updatedDoc
                next.editedAfterSync = true
                lastSavedNote = next
                service.saveNote(next)
            },
            onSyncPrimary: {
                let nbName = lastSavedNote?.notebookName ?? selectedNotebookName ?? ""
                let nbTitle = lastSavedNote?.notebookTitle ?? selectedNotebookTitle ?? nbName
                readingEditedAfterSync = false
                service.pushPreparedNote(
                    store: store,
                    cascadeId: cascadeId,
                    document: editorHistory.current,
                    language: language,
                    notebookNameOverride: nbName,
                    notebookTitleOverride: nbTitle
                )
                path.removeAll()
            },
            onConnectAgain: { startGoogleConnect(forceSelectAccount: false) },
            onOpenInNotebookLM: { openExternalNotebookLM() },
            onSharePdf: { sharePdf(document: editorHistory.current, images: activeJob?.imageBytesByPath ?? [:]) },
            onBack: {
                if openSavedNoteDirectly { onDismiss() } else if !path.isEmpty { path.removeLast() }
            }
        )
    }

    // MARK: - 6. Progress, Done, Partly & Error Pages

    private func progressBody(_ job: NotebookLmActiveJob) -> some View {
        let headline: String = {
            switch job.phase {
            case .writing: return PocketIonWords.distilling(job.format.distillingTarget(language), language)
            case .sending, .busy: return PocketIonWords.syncingTo(job.notebookTitle, language)
            case .done: return PocketIonWords.syncedTo(job.notebookTitle, language)
            case .partlySynced: return PocketIonWords.partlySynced(language)
            default: return PocketIonWords.syncingTo(job.notebookTitle, language)
            }
        }()
        let subline: String = {
            switch job.phase {
            case .writing:
                let sep = language == .zhHans ? "" : " "
                return PocketIonWords.aboutAMinute(language) + sep + PocketIonWords.goesOnWithoutYou(language)
            case .sending: return PocketIonWords.goesOnWithoutYou(language)
            case .busy:
                let waitStr = language == .zhHans ? "\(job.retryWaitSeconds) 秒" : "\(job.retryWaitSeconds)s"
                return PocketIonWords.googleBusy(waitStr, language)
            case .done: return PocketIonWords.sourcesReady(max(1, job.readyCount), language)
            case .partlySynced: return "\(job.notebookTitle) · \(PocketIonWords.sourcesReady(job.readyCount, language))"
            default: return ""
            }
        }()

        return VStack(spacing: PocketIonSpacing.s16) {
            VStack(spacing: PocketIonSpacing.s12) {
                Group {
                    if job.phase == .done {
                        Circle()
                            .fill(AntigravityTheme.statusDone.opacity(0.16))
                            .frame(width: 48, height: 48)
                            .overlay(Image(systemName: "checkmark").font(.system(size: 22, weight: .bold)).foregroundStyle(AntigravityTheme.statusDone))
                    } else if job.phase == .partlySynced {
                        Circle()
                            .fill(AntigravityTheme.statusWaiting.opacity(0.16))
                            .frame(width: 48, height: 48)
                            .overlay(Image(systemName: "exclamationmark.triangle.fill").font(.system(size: 22)).foregroundStyle(AntigravityTheme.statusWaiting))
                    } else {
                        ProgressView()
                            .scaleEffect(1.25)
                            .frame(width: 48, height: 48)
                    }
                }
                VStack(spacing: 4) {
                    Text(headline)
                        .font(.system(size: 20, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .multilineTextAlignment(.center)
                    Text(subline)
                        .pocketIonFont(.subhead)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .multilineTextAlignment(.center)
                }
            }
            .padding(.vertical, PocketIonSpacing.s8)

            PocketIonSheetSection {
                ForEach(job.sources) { source in
                    let canOpen = source.kind == .note && source.state == .ready && job.draftDocument != nil
                    let row = PocketIonListRow(
                        leading: .bareSymbol(systemName: sourceSymbol(source.kind), color: AntigravityTheme.inkSecondary),
                        title: source.title,
                        subtitle: source.state.subtitle(language),
                        subtitleColor: source.state.isFailed ? AntigravityTheme.statusErrorText : AntigravityTheme.inkSecondary,
                        showsChevron: canOpen
                    ) {
                        if source.state == .ready {
                            Image(systemName: "checkmark")
                                .font(.system(size: 15, weight: .bold))
                                .foregroundStyle(AntigravityTheme.statusDone)
                        } else if source.state.isFailed {
                            notebookLmTonalButton(PocketIonWords.retry(language), height: 34, fullWidth: false) {
                                service.retrySingleSource(store: store, cascadeId: cascadeId, sourceId: source.id, language: language)
                            }
                        } else if source.state != .queued {
                            ProgressView()
                                .scaleEffect(0.85)
                        }
                    }
                    if canOpen {
                        Button {
                            if let doc = job.draftDocument {
                                editorHistory = NotebookLmNoteEditorHistory(doc)
                                readingEditedAfterSync = false
                                path.append(.noteReading)
                            }
                        } label: { row }
                            .buttonStyle(.pocketIonRow)
                    } else {
                        row
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func progressFooter(_ job: NotebookLmActiveJob) -> some View {
        switch job.phase {
        case .writing:
            notebookLmTonalButton(PocketIonWords.cancel(language)) {
                service.cancelBeforeSend(cascadeId)
            }
        case .done, .partlySynced:
            VStack(spacing: PocketIonSpacing.s8) {
                notebookLmTonalButton(PocketIonWords.openIn(PocketIonWords.notebookApp(language), language)) {
                    openExternalNotebookLM()
                }
                notebookLmSolidButton(PocketIonWords.done(language)) {
                    service.clearJob(cascadeId)
                    onDismiss()
                }
            }
        default:
            EmptyView()
        }
    }

    @ViewBuilder
    private func errorBody(_ err: NotebookLmError) -> some View {
        let app = PocketIonWords.notebookApp(language)
        let sep = language == .zhHans ? "" : " "
        VStack(spacing: PocketIonSpacing.s12) {
            switch err {
            case .workspaceAccountNotSupported(let email):
                NotebookLmAlertCardView(
                    systemImage: "person.fill",
                    tint: AntigravityTheme.statusError,
                    title: PocketIonWords.accountNotTaken(language),
                    message: PocketIonWords.accountNotTakenWhy(language)
                )
                if let email, !email.isEmpty {
                    PocketIonSheetSection {
                        PocketIonListRow(title: email, subtitle: PocketIonWords.notConnected(language))
                    }
                }
            case .accountNotInitialized:
                NotebookLmAlertCardView(
                    systemImage: "book.closed.fill",
                    tint: AntigravityTheme.statusError,
                    title: PocketIonWords.openItOnce(language),
                    message: PocketIonWords.openItOnceWhy(language)
                )
            case .notebookFull:
                NotebookLmAlertCardView(
                    systemImage: "book.closed.fill",
                    tint: AntigravityTheme.statusError,
                    title: PocketIonWords.notebookFull(language),
                    message: PocketIonWords.notebookFullWhy(language)
                )
            case .signedOut:
                NotebookLmAlertCardView(
                    systemImage: "lock.fill",
                    tint: AntigravityTheme.statusError,
                    title: PocketIonWords.googleSignedOut(language),
                    message: PocketIonWords.noteIsKept(language)
                )
            case .clientNotConfigured:
                NotebookLmAlertCardView(
                    systemImage: "lock.fill",
                    tint: AntigravityTheme.statusError,
                    title: language.t("Google OAuth client needed", "需要配置 Google OAuth Client ID"),
                    message: language.t(
                        "Paste a personal Google Cloud OAuth Client ID (with notebook.googleapis.com enabled), or share as PDF instead.",
                        "请填入个人 Google Cloud 项目的 OAuth Client ID（需开启 notebook.googleapis.com），或改为分享 PDF 导入。"
                    )
                )
                PocketIonSheetSection {
                    TextField("123456-abc.apps.googleusercontent.com", text: $customClientIdInput)
                        .pocketIonFont(.callout)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .autocorrectionDisabled()
                        #if canImport(UIKit)
                        .textInputAutocapitalization(.never)
                        .keyboardType(.URL)
                        #endif
                        .pocketIonSheetRow(lines: 1, hasIcon: false)
                        .accessibilityIdentifier("field-notebooklm-client-id")
                }
            default:
                NotebookLmAlertCardView(
                    systemImage: "exclamationmark.triangle.fill",
                    tint: AntigravityTheme.statusError,
                    title: PocketIonWords.couldnt(language.t("sync", "同步"), language),
                    message: PocketIonWords.didntAnswer(app, language) + sep + PocketIonWords.noteKept(language)
                )
            }
        }
    }

    @ViewBuilder
    private func errorFooter(_ err: NotebookLmError) -> some View {
        let app = PocketIonWords.notebookApp(language)
        VStack(spacing: 4) {
            switch err {
            case .workspaceAccountNotSupported:
                notebookLmSolidButton(PocketIonWords.useAnotherAccount(language)) {
                    authError = nil
                    service.disconnect()
                    startGoogleConnect(forceSelectAccount: true)
                }
                notebookLmQuietButton(PocketIonWords.sharePdfInstead(language)) { shareFallbackQuickCleanPdf() }
            case .accountNotInitialized:
                notebookLmSolidButton(PocketIonWords.openWhat(app, language)) { openExternalNotebookLM() }
                notebookLmQuietButton(PocketIonWords.retry(language)) { retryAfterError() }
            case .notebookFull:
                notebookLmSolidButton(PocketIonWords.anotherNotebook(language)) {
                    authError = nil
                    service.clearJob(cascadeId)
                    path.append(.notebookPicker)
                }
                notebookLmQuietButton(PocketIonWords.openIn(app, language)) { openExternalNotebookLM() }
            case .signedOut:
                notebookLmSolidButton(PocketIonWords.connectAgain(language)) {
                    authError = nil
                    startGoogleConnect(forceSelectAccount: false)
                }
                notebookLmQuietButton(PocketIonWords.sharePdfInstead(language)) { shareFallbackQuickCleanPdf() }
            case .clientNotConfigured:
                let trimmedClientId = customClientIdInput.trimmingCharacters(in: .whitespacesAndNewlines)
                notebookLmSolidButton(
                    PocketIonWords.connectGoogle(language),
                    isEnabled: !trimmedClientId.isEmpty,
                    isLoading: isConnecting
                ) {
                    service.setCustomClientId(trimmedClientId)
                    authError = nil
                    startGoogleConnect(forceSelectAccount: false)
                }
                .accessibilityIdentifier("btn-notebooklm-save-client-id")
                notebookLmQuietButton(PocketIonWords.sharePdfInstead(language)) { shareFallbackQuickCleanPdf() }
            default:
                notebookLmSolidButton(PocketIonWords.retry(language)) { retryAfterError() }
                notebookLmQuietButton(PocketIonWords.sharePdfInstead(language)) { shareFallbackQuickCleanPdf() }
            }
        }
    }

    // MARK: - Actions & Helpers

    private func initializeState() {
        service.refreshConnectionState()
        let prefs = service.loadPreferences()
        selectedFormat = prefs.selectedFormat
        selectedNotebookName = prefs.defaultNotebookName
        selectedNotebookTitle = prefs.defaultNotebookTitle
        previewEveryTime = prefs.previewEveryTime
        markdownImageMode = prefs.markdownImageMode
        includeConversation = preselectedArtifactPath == nil
        includeWebLinks = preselectedArtifactPath == nil
        if let pre = preselectedArtifactPath {
            selectedArtifactPaths = [pre]
        } else {
            selectedArtifactPaths = Set(classifiedArtifacts.filter { $0.isSelectable && $0.defaultSelected }.map(\.artifactPath))
        }
        let saved = service.loadSavedNote(for: cascadeId)
        lastSavedNote = saved
        if openSavedNoteDirectly, let saved {
            editorHistory = NotebookLmNoteEditorHistory(saved.document)
            readingEditedAfterSync = saved.editedAfterSync
            path = [.noteReading]
        }
        if service.isConnected {
            Task {
                if case .success(let list) = await service.loadNotebooks(),
                   (selectedNotebookName?.isEmpty ?? true),
                   let first = list.first {
                    selectedNotebookName = first.name
                    selectedNotebookTitle = first.displayName
                }
            }
        }
    }

    private func startGoogleConnect(forceSelectAccount: Bool) {
        isConnecting = true
        Task {
            let res = await service.signInWithGoogle(forceSelectAccount: forceSelectAccount)
            isConnecting = false
            switch res {
            case .success:
                authError = nil
                let loadRes = await service.loadNotebooks()
                if case .success(let list) = loadRes, (selectedNotebookName?.isEmpty ?? true), let first = list.first {
                    selectedNotebookName = first.name
                    selectedNotebookTitle = first.displayName
                } else if case .failure(let err) = loadRes {
                    authError = err
                }
            case .failure(let err):
                authError = err
            }
        }
    }

    private func selectNotebook(_ nb: NotebookLmNotebook) {
        selectedNotebookName = nb.name
        selectedNotebookTitle = nb.displayName
        authError = nil
        _ = service.updatePreferences { prefs in
            prefs.defaultNotebookName = nb.name
            prefs.defaultNotebookTitle = nb.displayName
        }
        if !path.isEmpty { path.removeLast() }
    }

    private func createNotebookAndSelect() {
        let trimmed = newNotebookTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !isCreatingNotebook else { return }
        isCreatingNotebook = true
        Task {
            let res = await service.createNotebook(title: trimmed)
            isCreatingNotebook = false
            switch res {
            case .success(let nb):
                selectedNotebookName = nb.name
                selectedNotebookTitle = nb.displayName
                path.removeAll()
            case .failure(let err):
                authError = err
                path.removeAll()
            }
        }
    }

    private func launchSyncOrPreview() {
        guard let nbName = selectedNotebookName else { return }
        let nbTitle = selectedNotebookTitle ?? nbName
        _ = service.updatePreferences { prefs in
            prefs.selectedFormat = selectedFormat
            prefs.defaultNotebookName = nbName
            prefs.defaultNotebookTitle = nbTitle
            prefs.previewEveryTime = previewEveryTime
            prefs.markdownImageMode = markdownImageMode
        }
        service.startSyncJob(
            store: store,
            cascadeId: cascadeId,
            conversationTitle: conversationTitle,
            steps: steps,
            format: selectedFormat,
            notebookName: nbName,
            notebookTitle: nbTitle,
            includeConversation: includeConversation,
            incrementalScope: incrementalScope,
            syncedUpToStepIndex: lastSavedNote?.syncedUpToStepIndex,
            selectedArtifacts: selectedArtifacts,
            markdownImageMode: markdownImageMode,
            selectedWebLinks: includeWebLinks ? extractedLinks : [],
            previewBeforeSend: previewEveryTime,
            language: language,
            computerNames: computerNames
        )
    }

    private func retryAfterError() {
        authError = nil
        service.clearJob(cascadeId)
        if service.isConnected {
            launchSyncOrPreview()
        } else {
            startGoogleConnect(forceSelectAccount: false)
        }
    }

    private func openExternalNotebookLM() {
        let urlStr = selectedNotebookName.map { NotebookLmOAuthProtocol.notebookWebUrl($0) } ?? NotebookLmOAuthProtocol.notebookHomeUrl
        if let url = URL(string: urlStr) { openURL(url) }
    }

    private func shareFallbackQuickCleanPdf() {
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "yyyy-MM-dd"
        let doc = NotebookLmQuickCleanBuilder.build(
            conversationTitle: conversationTitle,
            dateIso: df.string(from: Date()),
            steps: steps,
            computerNames: computerNames
        )
        sharePdf(document: doc, images: [:])
    }

    private func sharePdf(document: NotebookLmNoteDocument, images: [String: Data]) {
        #if canImport(UIKit)
        let pdfData = service.renderNoteToPdf(document: document, imageBytesByPath: images)
        let cleanName = document.title
            .replacingOccurrences(of: "/", with: "-")
            .replacingOccurrences(of: ":", with: "-")
            .prefix(48)
        let tempUrl = FileManager.default.temporaryDirectory.appendingPathComponent("\(cleanName.isEmpty ? "note" : String(cleanName)).pdf")
        try? pdfData.write(to: tempUrl)
        guard let root = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .flatMap(\.windows)
            .first(where: \.isKeyWindow)?.rootViewController else { return }
        var top = root
        while let presented = top.presentedViewController { top = presented }
        let sheet = UIActivityViewController(activityItems: [tempUrl], applicationActivities: nil)
        if let popover = sheet.popoverPresentationController {
            popover.sourceView = top.view
            popover.sourceRect = CGRect(x: top.view.bounds.midX, y: top.view.bounds.maxY - 64, width: 1, height: 1)
            popover.permittedArrowDirections = []
        }
        top.present(sheet, animated: true)
        #endif
    }

    private func shortIsoDate(_ iso: String) -> String {
        let day = iso.components(separatedBy: "T").first ?? iso
        let inFmt = DateFormatter()
        inFmt.locale = Locale(identifier: "en_US_POSIX")
        inFmt.dateFormat = "yyyy-MM-dd"
        guard let date = inFmt.date(from: day) else { return day }
        let outFmt = DateFormatter()
        outFmt.locale = Locale(identifier: language == .zhHans ? "zh_Hans" : "en_US")
        outFmt.dateFormat = language == .zhHans ? "M月d日" : "MMM d"
        return outFmt.string(from: date)
    }

    private func artifactSymbol(_ item: NotebookLmArtifactItem) -> String {
        switch item.disposition {
        case .image: return "photo"
        case .audio: return "waveform"
        case .webLink, .unsupportedLink: return "globe"
        case .unsupportedVideo: return "play.rectangle"
        case .convertHtmlToPdf: return "chevron.left.forwardslash.chevron.right"
        default: return "doc.text"
        }
    }

    private func sourceSymbol(_ kind: NotebookLmSourceKind) -> String {
        switch kind {
        case .note: return "doc.text"
        case .webLinks, .webPage: return "globe"
        case .artifactHtml: return "chevron.left.forwardslash.chevron.right"
        case .artifactFile: return "doc"
        }
    }
}
