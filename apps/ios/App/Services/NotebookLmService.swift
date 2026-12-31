import Foundation
import Security
import CryptoKit
import Observation
import AntigravityData
#if canImport(AuthenticationServices)
import AuthenticationServices
#endif
#if canImport(UIKit)
import UIKit
#endif
#if canImport(WebKit)
import WebKit
#endif

public enum NotebookLmJobPhase: Sendable, Equatable {
    case writing
    case awaitingPreview
    case sending
    case busy
    case done
    case partlySynced
    case failed
}

public struct NotebookLmActiveJob: Sendable, Equatable {
    public let cascadeId: String
    public let format: NotebookLmFormat
    public var notebookName: String
    public var notebookTitle: String
    public var phase: NotebookLmJobPhase
    public var sources: [NotebookLmSourceProgress]
    public var draftDocument: NotebookLmNoteDocument?
    public var readyCount: Int
    public var retryWaitSeconds: Int
    public var error: NotebookLmError?
    public var extraSourcesSummary: String
    public var selectedArtifacts: [NotebookLmArtifactItem]
    public var selectedWebLinks: [(label: String, url: String)]
    public var markdownImageMode: NotebookLmMarkdownImageMode
    public var maxStepIndexIncluded: Int
    public var imageBytesByPath: [String: Data]

    public var isInFlight: Bool {
        phase == .writing || phase == .sending || phase == .busy
    }

    public func menuProgressSubtitle(_ language: AppLanguage) -> String? {
        switch phase {
        case .writing:
            return PocketIonWords.sourceWriting(language)
        case .sending, .busy:
            if sources.contains(where: { $0.state == .reading }) {
                return PocketIonWords.sourceReading(language)
            }
            return PocketIonWords.sourceSending(language)
        default:
            return nil
        }
    }

    public static func == (lhs: NotebookLmActiveJob, rhs: NotebookLmActiveJob) -> Bool {
        lhs.cascadeId == rhs.cascadeId &&
            lhs.format == rhs.format &&
            lhs.notebookName == rhs.notebookName &&
            lhs.notebookTitle == rhs.notebookTitle &&
            lhs.phase == rhs.phase &&
            lhs.sources == rhs.sources &&
            lhs.draftDocument == rhs.draftDocument &&
            lhs.readyCount == rhs.readyCount &&
            lhs.retryWaitSeconds == rhs.retryWaitSeconds &&
            lhs.error == rhs.error &&
            lhs.extraSourcesSummary == rhs.extraSourcesSummary
    }
}

public struct NotebookLmRemoteSource: Sendable, Equatable {
    public let name: String
    public let displayName: String
    public let state: String
    public let errorMessage: String?
}

/// Manages Google OAuth 2.0 PKCE (`https://www.googleapis.com/auth/notebook`), Keychain token storage,
/// direct Gemini Notebook API v1 calls, on-device PDF/PNG conversion, and background sync jobs on iOS.
@MainActor
@Observable
public final class NotebookLmService {
    public static let shared = NotebookLmService()

    private static let keychainService = "com.thousandtimes.pocketion.notebooklm"
    private static let keychainAccessToken = "oauth_access_token"
    private static let keychainRefreshToken = "oauth_refresh_token"
    private static let keychainExpiryKey = "oauth_expires_at"
    private static let emailDefaultsKey = "pocketion.notebooklm.email.v1"
    private static let prefsDefaultsKey = "pocketion.notebooklm.prefs.v1"
    private static let customClientIdDefaultsKey = "pocketion.notebooklm.custom_client_id.v1"
    private static let savedNotePrefix = "pocketion.notebooklm.saved_note.v1."

    public private(set) var connectedEmail: String? = nil
    public private(set) var notebooks: [NotebookLmNotebook] = []
    public private(set) var isLoadingNotebooks: Bool = false
    public private(set) var notebooksError: NotebookLmError? = nil
    public private(set) var jobsByCascade: [String: NotebookLmActiveJob] = [:]

    @ObservationIgnored private var runningTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored private var openSheets: Set<String> = []
    #if canImport(AuthenticationServices) && canImport(UIKit)
    @ObservationIgnored private var activeAuthSession: ASWebAuthenticationSession? = nil
    @ObservationIgnored private let presentationAnchor = NotebookLmAuthPresentationProvider()
    #endif

    public var isConnected: Bool {
        guard let email = connectedEmail, !email.isEmpty else { return false }
        return readKeychain(Self.keychainAccessToken) != nil || readKeychain(Self.keychainRefreshToken) != nil
    }

    public var buildConfiguredClientId: String {
        let raw = (Bundle.main.infoDictionary?["POCKETION_GOOGLE_NOTEBOOKLM_CLIENT_ID"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if raw.isEmpty || raw.hasPrefix("$(") { return "" }
        return raw
    }

    public var customClientId: String {
        UserDefaults.standard.string(forKey: Self.customClientIdDefaultsKey)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    public func setCustomClientId(_ raw: String) {
        let clean = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if clean.isEmpty {
            UserDefaults.standard.removeObject(forKey: Self.customClientIdDefaultsKey)
        } else {
            UserDefaults.standard.set(clean, forKey: Self.customClientIdDefaultsKey)
        }
    }

    public var configuredClientId: String {
        let builtIn = buildConfiguredClientId
        return builtIn.isEmpty ? customClientId : builtIn
    }

    private init() {
        refreshConnectionState()
    }

    public func refreshConnectionState() {
        let saved = UserDefaults.standard.string(forKey: Self.emailDefaultsKey)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let hasToken = readKeychain(Self.keychainAccessToken) != nil || readKeychain(Self.keychainRefreshToken) != nil
        connectedEmail = (hasToken && !(saved?.isEmpty ?? true)) ? saved : nil
    }

    public func markSheetOpen(_ cascadeId: String, open: Bool) {
        if open { openSheets.insert(cascadeId) } else { openSheets.remove(cascadeId) }
    }

    public func activeJob(for cascadeId: String) -> NotebookLmActiveJob? {
        jobsByCascade[cascadeId]
    }

    public func clearJob(_ cascadeId: String) {
        runningTasks.removeValue(forKey: cascadeId)?.cancel()
        jobsByCascade.removeValue(forKey: cascadeId)
    }

    public func cancelBeforeSend(_ cascadeId: String) {
        guard let job = jobsByCascade[cascadeId],
              job.phase == .writing || job.phase == .awaitingPreview else { return }
        clearJob(cascadeId)
    }

    // MARK: - Preferences & Saved Notes

    public func loadPreferences() -> NotebookLmPreferences {
        guard let data = UserDefaults.standard.data(forKey: Self.prefsDefaultsKey),
              let decoded = try? JSONDecoder().decode(NotebookLmPreferences.self, from: data) else {
            return NotebookLmPreferences()
        }
        return decoded
    }

    @discardableResult
    public func updatePreferences(_ transform: (inout NotebookLmPreferences) -> Void) -> NotebookLmPreferences {
        var current = loadPreferences()
        transform(&current)
        if let data = try? JSONEncoder().encode(current) {
            UserDefaults.standard.set(data, forKey: Self.prefsDefaultsKey)
        }
        return current
    }

    public func loadSavedNote(for cascadeId: String) -> NotebookLmSavedNote? {
        guard let data = UserDefaults.standard.data(forKey: Self.savedNotePrefix + cascadeId),
              let decoded = try? JSONDecoder().decode(NotebookLmSavedNote.self, from: data) else {
            return nil
        }
        return decoded
    }

    public func saveNote(_ note: NotebookLmSavedNote) {
        if let data = try? JSONEncoder().encode(note) {
            UserDefaults.standard.set(data, forKey: Self.savedNotePrefix + note.cascadeId)
        }
    }

    public func recordNotebookUsed(name: String, displayName: String, sourceCount: Int, syncedAtMs: Int64) {
        _ = updatePreferences { prefs in
            var list = prefs.usedNotebooks.filter { $0.name != name }
            list.insert(
                NotebookLmUsedNotebookRecord(
                    name: name,
                    displayName: displayName,
                    sourceCount: sourceCount,
                    lastSyncedEpochMs: syncedAtMs
                ),
                at: 0
            )
            prefs.usedNotebooks = Array(list.prefix(30))
        }
    }

    // MARK: - Google OAuth 2.0 PKCE

    public func disconnect() {
        deleteKeychain(Self.keychainAccessToken)
        deleteKeychain(Self.keychainRefreshToken)
        deleteKeychain(Self.keychainExpiryKey)
        UserDefaults.standard.removeObject(forKey: Self.emailDefaultsKey)
        connectedEmail = nil
        notebooks = []
        notebooksError = nil
    }

    public func signInWithGoogle(forceSelectAccount: Bool = false) async -> Result<String, NotebookLmError> {
        let clientId = configuredClientId
        guard !clientId.isEmpty else {
            return .failure(.clientNotConfigured)
        }
        #if canImport(AuthenticationServices) && canImport(UIKit)
        let verifier = randomBase64Url(byteCount: 32)
        let challenge = sha256Base64Url(verifier)
        let state = randomBase64Url(byteCount: 16)
        let redirectUri = NotebookLmOAuthProtocol.redirectUri(forClientId: clientId)
        let callbackScheme = NotebookLmOAuthProtocol.redirectScheme(forClientId: clientId)
        guard let authUrl = NotebookLmOAuthProtocol.buildAuthorizeUrl(
            clientId: clientId,
            redirectUri: redirectUri,
            codeChallenge: challenge,
            state: state,
            forceSelectAccount: forceSelectAccount
        ) else {
            return .failure(.nothingSynced(detail: "Invalid authorize URL"))
        }

        let callbackResult: Result<URL, Error> = await withCheckedContinuation { continuation in
            let session = ASWebAuthenticationSession(
                url: authUrl,
                callbackURLScheme: callbackScheme
            ) { url, error in
                if let url {
                    continuation.resume(returning: .success(url))
                } else {
                    continuation.resume(returning: .failure(error ?? NotebookLmError.signedOut))
                }
            }
            session.presentationContextProvider = presentationAnchor
            session.prefersEphemeralWebBrowserSession = forceSelectAccount
            self.activeAuthSession = session
            session.start()
        }
        self.activeAuthSession = nil

        switch callbackResult {
        case .failure(let err):
            return .failure(.nothingSynced(detail: err.localizedDescription))
        case .success(let callbackUrl):
            let parsed = NotebookLmOAuthProtocol.parseRedirectCallback(callbackUrl, expectedState: state)
            guard let code = parsed.code else {
                return .failure(.nothingSynced(detail: parsed.error ?? "OAuth cancelled"))
            }
            do {
                let bundle = try await exchangeCodeForTokens(
                    clientId: clientId,
                    code: code,
                    verifier: verifier,
                    redirectUri: redirectUri
                )
                let email = (try? await fetchUserEmail(accessToken: bundle.accessToken)) ?? "Google Account"
                saveTokens(accessToken: bundle.accessToken, refreshToken: bundle.refreshToken, expiresIn: bundle.expiresIn, email: email)
                return .success(email)
            } catch let err as NotebookLmError {
                return .failure(err)
            } catch {
                return .failure(.nothingSynced(detail: error.localizedDescription))
            }
        }
        #else
        return .failure(.clientNotConfigured)
        #endif
    }

    private func requireValidAccessToken(forceRefresh: Bool = false) async throws -> String {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let expiryMs = Int64(readKeychain(Self.keychainExpiryKey) ?? "0") ?? 0
        if !forceRefresh,
           let token = readKeychain(Self.keychainAccessToken),
           !token.isEmpty,
           (expiryMs == 0 || nowMs + 60_000 < expiryMs) {
            return token
        }
        guard let refreshToken = readKeychain(Self.keychainRefreshToken), !refreshToken.isEmpty else {
            throw NotebookLmError.signedOut
        }
        let clientId = configuredClientId
        guard !clientId.isEmpty else { throw NotebookLmError.signedOut }
        let refreshed = try await refreshAccessToken(clientId: clientId, refreshToken: refreshToken)
        saveTokens(
            accessToken: refreshed.accessToken,
            refreshToken: refreshed.refreshToken ?? refreshToken,
            expiresIn: refreshed.expiresIn,
            email: connectedEmail ?? "Google Account"
        )
        return refreshed.accessToken
    }

    private func saveTokens(accessToken: String, refreshToken: String?, expiresIn: Int, email: String) {
        writeKeychain(Self.keychainAccessToken, value: accessToken)
        if let refreshToken, !refreshToken.isEmpty {
            writeKeychain(Self.keychainRefreshToken, value: refreshToken)
        }
        let expiryMs = Int64(Date().timeIntervalSince1970 * 1000) + Int64(max(expiresIn, 300)) * 1000
        writeKeychain(Self.keychainExpiryKey, value: String(expiryMs))
        UserDefaults.standard.set(email, forKey: Self.emailDefaultsKey)
        connectedEmail = email
    }

    // MARK: - Gemini Notebook API v1 REST Client

    public func loadNotebooks() async -> Result<[NotebookLmNotebook], NotebookLmError> {
        isLoadingNotebooks = true
        notebooksError = nil
        defer { isLoadingNotebooks = false }
        do {
            let remote = try await callWithAuthRefresh { token in
                try await self.apiListNotebooks(accessToken: token)
            }
            let usedMap = Dictionary(uniqueKeysWithValues: loadPreferences().usedNotebooks.map { ($0.name, $0) })
            let merged = remote.map { nb in
                if let used = usedMap[nb.name] {
                    return NotebookLmNotebook(
                        name: nb.name,
                        displayName: nb.displayName,
                        createTimeIso: nb.createTimeIso,
                        sourceCount: used.sourceCount,
                        lastSyncedEpochMs: used.lastSyncedEpochMs
                    )
                }
                return nb
            }
            notebooks = merged
            return .success(merged)
        } catch let err as NotebookLmError {
            notebooksError = err
            return .failure(err)
        } catch {
            let err = NotebookLmError.nothingSynced(detail: error.localizedDescription)
            notebooksError = err
            return .failure(err)
        }
    }

    public func createNotebook(title: String) async -> Result<NotebookLmNotebook, NotebookLmError> {
        do {
            let created = try await callWithAuthRefresh { token in
                try await self.apiCreateNotebook(accessToken: token, title: title)
            }
            notebooks = [created] + notebooks.filter { $0.name != created.name }
            _ = updatePreferences { prefs in
                prefs.defaultNotebookName = created.name
                prefs.defaultNotebookTitle = created.displayName
            }
            return .success(created)
        } catch let err as NotebookLmError {
            return .failure(err)
        } catch {
            return .failure(.nothingSynced(detail: error.localizedDescription))
        }
    }

    // MARK: - Sync Job Orchestration

    public func startSyncJob(
        store: AntigravitySessionStore,
        cascadeId: String,
        conversationTitle: String,
        steps: [CascadeStep],
        format: NotebookLmFormat,
        notebookName: String,
        notebookTitle: String,
        includeConversation: Bool,
        incrementalScope: NotebookLmIncrementalScope,
        syncedUpToStepIndex: Int?,
        selectedArtifacts: [NotebookLmArtifactItem],
        markdownImageMode: NotebookLmMarkdownImageMode,
        selectedWebLinks: [(label: String, url: String)],
        previewBeforeSend: Bool,
        language: AppLanguage,
        computerNames: [String]
    ) {
        runningTasks.removeValue(forKey: cascadeId)?.cancel()
        let afterStep = (syncedUpToStepIndex != nil && incrementalScope == .onlyNew) ? syncedUpToStepIndex : nil
        let maxStepIdx = steps.map(\.stepIndex).max() ?? (syncedUpToStepIndex ?? 0)
        let dateFormatter = DateFormatter()
        dateFormatter.locale = Locale(identifier: "en_US_POSIX")
        dateFormatter.dateFormat = "yyyy-MM-dd"
        let dateIso = dateFormatter.string(from: Date())

        let separateArtifacts = selectedArtifacts.filter { art in
            art.disposition.followsMarkdownImageMode ? (markdownImageMode == .separateSource) : true
        }
        var extraParts = separateArtifacts.map(\.displayName)
        if !selectedWebLinks.isEmpty {
            extraParts.append(PocketIonWords.webPages(selectedWebLinks.count, language))
        }
        let extraSummary = extraParts.joined(separator: " · ")

        let includePrimaryNote = includeConversation || selectedArtifacts.contains {
            $0.disposition.followsMarkdownImageMode && markdownImageMode == .mergedIntoNote
        }
        var initialSources: [NotebookLmSourceProgress] = []
        if includePrimaryNote {
            initialSources.append(NotebookLmSourceProgress(
                id: "primary-note",
                title: format.label(language),
                kind: .note,
                state: .writing
            ))
        }
        for art in separateArtifacts {
            initialSources.append(NotebookLmSourceProgress(
                id: "art-\(art.artifactPath)",
                title: art.displayName,
                kind: art.disposition == .convertHtmlToPdf ? .artifactHtml : .artifactFile,
                state: .queued,
                fileExtension: art.fileExtension,
                retryArtifactPath: art.artifactPath
            ))
        }
        if !selectedWebLinks.isEmpty {
            initialSources.append(NotebookLmSourceProgress(
                id: "web-links",
                title: PocketIonWords.webPages(selectedWebLinks.count, language),
                kind: .webLinks,
                state: .queued
            ))
        }

        jobsByCascade[cascadeId] = NotebookLmActiveJob(
            cascadeId: cascadeId,
            format: format,
            notebookName: notebookName,
            notebookTitle: notebookTitle,
            phase: .writing,
            sources: initialSources,
            draftDocument: nil,
            readyCount: 0,
            retryWaitSeconds: 0,
            error: nil,
            extraSourcesSummary: extraSummary,
            selectedArtifacts: selectedArtifacts,
            selectedWebLinks: selectedWebLinks,
            markdownImageMode: markdownImageMode,
            maxStepIndexIncluded: maxStepIdx,
            imageBytesByPath: [:]
        )

        runningTasks[cascadeId] = Task { [weak self] in
            guard let self else { return }
            var mergedMd: [(String, String)] = []
            var embeddedFigs: [(String, String)] = []
            var imageMap: [String: Data] = [:]

            if markdownImageMode == .mergedIntoNote {
                for art in selectedArtifacts {
                    if art.disposition == .markdownText {
                        let content = art.inlineContent.isEmpty
                            ? await self.fetchTextResource(store: store, cascadeId: cascadeId, uri: art.artifactPath)
                            : art.inlineContent
                        if !content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            mergedMd.append((art.displayName, content))
                        }
                    } else if art.disposition == .image {
                        if let data = await self.fetchBinaryResource(store: store, cascadeId: cascadeId, uri: art.artifactPath) {
                            imageMap[art.artifactPath] = data
                            embeddedFigs.append((art.displayName, art.artifactPath))
                        }
                    }
                }
            }

            let quickClean = NotebookLmQuickCleanBuilder.build(
                conversationTitle: conversationTitle,
                dateIso: dateIso,
                steps: steps,
                afterStepIndex: afterStep,
                mergedMarkdownArtifacts: mergedMd,
                embeddedFigures: embeddedFigs,
                computerNames: computerNames
            )

            let finalDoc: NotebookLmNoteDocument
            if format.isAiDistill && includeConversation {
                let prompt = NotebookLmDistillPromptBuilder.buildPrompt(
                    format: format,
                    conversationTitle: conversationTitle,
                    dateIso: dateIso,
                    cleanedTranscriptMarkdown: quickClean.toMarkdown(),
                    mergedArtifacts: mergedMd,
                    figureFileNames: embeddedFigs.map(\.0),
                    webLinks: selectedWebLinks
                )
                let wsUri = store.activeSummary?.workspaceUri ?? ""
                if let reply = await store.runIsolatedNotebookLmDistill(prompt: prompt, workspaceUri: wsUri),
                   !reply.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    let figLookup = Dictionary(uniqueKeysWithValues: embeddedFigs.map { ($0.0, $0.1) })
                    finalDoc = NotebookLmDistillPromptBuilder.parseDistilledReply(
                        rawReply: reply,
                        fallbackTitle: quickClean.title,
                        figureLookup: figLookup,
                        computerNames: computerNames
                    )
                } else {
                    finalDoc = quickClean
                }
            } else {
                finalDoc = quickClean
            }

            if Task.isCancelled { return }
            self.updateJob(cascadeId) { job in
                job.draftDocument = finalDoc
                job.imageBytesByPath = imageMap
            }

            if previewBeforeSend {
                self.updateJob(cascadeId) { $0.phase = .awaitingPreview }
                return
            }

            await self.executePush(store: store, cascadeId: cascadeId, document: finalDoc, imageMap: imageMap, language: language)
        }
    }

    public func pushPreparedNote(
        store: AntigravitySessionStore,
        cascadeId: String,
        document: NotebookLmNoteDocument,
        language: AppLanguage,
        notebookNameOverride: String? = nil,
        notebookTitleOverride: String? = nil
    ) {
        let existing = jobsByCascade[cascadeId]
        let saved = loadSavedNote(for: cascadeId)
        guard let targetName = notebookNameOverride ?? existing?.notebookName ?? saved?.notebookName else { return }
        let targetTitle = notebookTitleOverride ?? existing?.notebookTitle ?? saved?.notebookTitle ?? targetName
        let fmt = existing?.format ?? saved?.format ?? .studyNotes
        let imageMap = existing?.imageBytesByPath ?? [:]

        if existing == nil {
            jobsByCascade[cascadeId] = NotebookLmActiveJob(
                cascadeId: cascadeId,
                format: fmt,
                notebookName: targetName,
                notebookTitle: targetTitle,
                phase: .sending,
                sources: [NotebookLmSourceProgress(id: "primary-note", title: fmt.label(language), kind: .note, state: .sending)],
                draftDocument: document,
                readyCount: 0,
                retryWaitSeconds: 0,
                error: nil,
                extraSourcesSummary: "",
                selectedArtifacts: [],
                selectedWebLinks: [],
                markdownImageMode: .mergedIntoNote,
                maxStepIndexIncluded: saved?.syncedUpToStepIndex ?? 0,
                imageBytesByPath: imageMap
            )
        } else {
            updateJob(cascadeId) { job in
                job.notebookName = targetName
                job.notebookTitle = targetTitle
                job.draftDocument = document
                job.phase = .sending
                job.error = nil
            }
        }

        runningTasks.removeValue(forKey: cascadeId)?.cancel()
        runningTasks[cascadeId] = Task { [weak self] in
            await self?.executePush(store: store, cascadeId: cascadeId, document: document, imageMap: imageMap, language: language)
        }
    }

    public func retrySingleSource(
        store: AntigravitySessionStore,
        cascadeId: String,
        sourceId: String,
        language: AppLanguage
    ) {
        guard let job = jobsByCascade[cascadeId],
              let target = job.sources.first(where: { $0.id == sourceId }) else { return }
        Task { [weak self] in
            guard let self else { return }
            self.setSourceState(cascadeId: cascadeId, sourceId: sourceId, state: .sending)
            do {
                let remote: NotebookLmRemoteSource
                if let url = target.retryUrl, !url.isEmpty {
                    remote = try await self.callWithAuthRefresh { token in
                        try await self.apiCreateWebSource(accessToken: token, notebookName: job.notebookName, displayName: target.title, url: url, knownSourceCount: nil)
                    }
                } else if let path = target.retryArtifactPath,
                          let art = job.selectedArtifacts.first(where: { $0.artifactPath == path }) {
                    remote = try await self.callWithAuthRefresh { token in
                        try await self.uploadConvertedArtifact(store: store, cascadeId: cascadeId, accessToken: token, notebookName: job.notebookName, art: art, knownSourceCount: nil)
                    }
                } else {
                    return
                }
                self.setSourceState(cascadeId: cascadeId, sourceId: sourceId, state: .reading, remoteName: remote.name)
                let settled = try await self.callWithAuthRefresh { token in
                    try await self.pollSourcesUntilSettled(accessToken: token, notebookName: job.notebookName, targetNames: [remote.name])
                }
                let finalState: NotebookLmSourceState = settled[remote.name]?.state == "ACTIVE"
                    ? .ready
                    : (target.retryUrl != nil ? .failedPage : .failedFile)
                self.setSourceState(cascadeId: cascadeId, sourceId: sourceId, state: finalState)
                self.recomputeTerminalPhase(cascadeId: cascadeId)
            } catch {
                self.setSourceState(cascadeId: cascadeId, sourceId: sourceId, state: target.retryUrl != nil ? .failedPage : .failedFile)
            }
        }
    }

    private func executePush(
        store: AntigravitySessionStore,
        cascadeId: String,
        document: NotebookLmNoteDocument,
        imageMap: [String: Data],
        language: AppLanguage
    ) async {
        guard let job = jobsByCascade[cascadeId] else { return }
        updateJob(cascadeId) { $0.phase = .sending }

        let knownCount: Int? = try? await callWithAuthRefresh { token in
            try await self.apiListSources(accessToken: token, notebookName: job.notebookName).count
        }
        var currentCount = knownCount
        var uploadedRemoteByRowId: [String: String] = [:]

        do {
            // 1. Primary note (PDF if embedded pictures, else text_content)
            if job.sources.contains(where: { $0.id == "primary-note" }) {
                setSourceState(cascadeId: cascadeId, sourceId: "primary-note", state: .sending)
                let remote: NotebookLmRemoteSource = try await callWithRateLimitRetry(cascadeId: cascadeId) { token in
                    if document.hasEmbeddedPictures {
                        let pdfData = self.renderNoteToPdf(document: document, imageBytesByPath: imageMap)
                        return try await self.apiUploadFileSource(
                            accessToken: token,
                            notebookName: job.notebookName,
                            displayName: "\(document.title).pdf",
                            mimeType: "application/pdf",
                            bytes: pdfData,
                            knownSourceCount: currentCount
                        )
                    } else {
                        return try await self.apiCreateTextSource(
                            accessToken: token,
                            notebookName: job.notebookName,
                            displayName: document.title,
                            content: document.toMarkdown(),
                            knownSourceCount: currentCount
                        )
                    }
                }
                uploadedRemoteByRowId["primary-note"] = remote.name
                currentCount = currentCount.map { $0 + 1 }
                setSourceState(cascadeId: cascadeId, sourceId: "primary-note", state: .reading, remoteName: remote.name)
            }

            // 2. Separate artifacts
            let separateArts = job.selectedArtifacts.filter { art in
                art.disposition.followsMarkdownImageMode ? (job.markdownImageMode == .separateSource) : true
            }
            for art in separateArts {
                let rowId = "art-\(art.artifactPath)"
                setSourceState(cascadeId: cascadeId, sourceId: rowId, state: .sending)
                do {
                    let remote = try await callWithRateLimitRetry(cascadeId: cascadeId) { token in
                        try await self.uploadConvertedArtifact(
                            store: store,
                            cascadeId: cascadeId,
                            accessToken: token,
                            notebookName: job.notebookName,
                            art: art,
                            knownSourceCount: currentCount
                        )
                    }
                    uploadedRemoteByRowId[rowId] = remote.name
                    currentCount = currentCount.map { $0 + 1 }
                    setSourceState(cascadeId: cascadeId, sourceId: rowId, state: .reading, remoteName: remote.name)
                } catch let err as NotebookLmError {
                    if case .signedOut = err { throw err }
                    if case .notebookFull = err { throw err }
                    if case .workspaceAccountNotSupported = err { throw err }
                    if case .accountNotInitialized = err { throw err }
                    setSourceState(cascadeId: cascadeId, sourceId: rowId, state: .failedFile)
                }
            }

            // 3. Web links
            if !job.selectedWebLinks.isEmpty {
                setSourceState(cascadeId: cascadeId, sourceId: "web-links", state: .sending)
                var webRemotes: [(url: String, label: String, name: String)] = []
                var webFailed: [(url: String, label: String)] = []
                for link in job.selectedWebLinks {
                    do {
                        let remote = try await callWithRateLimitRetry(cascadeId: cascadeId) { token in
                            try await self.apiCreateWebSource(
                                accessToken: token,
                                notebookName: job.notebookName,
                                displayName: link.label,
                                url: link.url,
                                knownSourceCount: currentCount
                            )
                        }
                        webRemotes.append((link.url, link.label, remote.name))
                        currentCount = currentCount.map { $0 + 1 }
                    } catch let err as NotebookLmError {
                        if case .signedOut = err { throw err }
                        if case .notebookFull = err { throw err }
                        webFailed.append((link.url, link.label))
                    }
                }
                if !webFailed.isEmpty {
                    let failed = webFailed[0]
                    updateJob(cascadeId) { j in
                        j.sources = j.sources.map { row in
                            guard row.id == "web-links" else { return row }
                            var copy = row
                            copy.title = failed.label
                            copy.state = .failedPage
                            copy.retryUrl = failed.url
                            return copy
                        }
                    }
                } else if let firstRemote = webRemotes.first {
                    uploadedRemoteByRowId["web-links"] = firstRemote.name
                    setSourceState(cascadeId: cascadeId, sourceId: "web-links", state: .reading, remoteName: firstRemote.name)
                }
            }

            // 4. Poll until settled
            let allNames = Set(uploadedRemoteByRowId.values)
            if !allNames.isEmpty {
                let settled = try await callWithAuthRefresh { token in
                    try await self.pollSourcesUntilSettled(accessToken: token, notebookName: job.notebookName, targetNames: allNames)
                }
                for (rowId, remoteName) in uploadedRemoteByRowId {
                    let st = settled[remoteName]?.state
                    let finalState: NotebookLmSourceState = (st == "FAILED") ? .failedFile : .ready
                    setSourceState(cascadeId: cascadeId, sourceId: rowId, state: finalState)
                }
            }

            recomputeTerminalPhase(cascadeId: cascadeId)
            let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
            let finalJob = jobsByCascade[cascadeId]
            if finalJob?.phase == .done || finalJob?.phase == .partlySynced {
                saveNote(NotebookLmSavedNote(
                    cascadeId: cascadeId,
                    format: job.format,
                    notebookName: job.notebookName,
                    notebookTitle: job.notebookTitle,
                    document: document,
                    syncedAtEpochMs: nowMs,
                    syncedUpToStepIndex: job.maxStepIndexIncluded,
                    editedAfterSync: false,
                    extraSourcesSummary: job.extraSourcesSummary
                ))
                recordNotebookUsed(
                    name: job.notebookName,
                    displayName: job.notebookTitle,
                    sourceCount: currentCount ?? max(1, finalJob?.readyCount ?? 1),
                    syncedAtMs: nowMs
                )
                if !openSheets.contains(cascadeId) {
                    let nbTitle = job.notebookTitle
                    store.postActionFeedback(
                        ActionFeedback(
                            id: "notebooklm-synced-\(cascadeId)-\(nowMs)",
                            kind: .general,
                            textEn: PocketIonWords.syncedTo(nbTitle, .english),
                            textZh: PocketIonWords.syncedTo(nbTitle, .zhHans),
                            action: ActionFeedbackAction(
                                id: "open-notebooklm-note",
                                labelEn: PocketIonWords.open(.english),
                                labelZh: PocketIonWords.open(.zhHans)
                            ),
                            tone: .success
                        )
                    ) {
                        store.presentedSheet = .syncToNotebookLM(preselectedArtifactPath: nil, openSavedNoteDirectly: true)
                    }
                }
            }
        } catch let err as NotebookLmError {
            updateJob(cascadeId) { j in
                j.phase = .failed
                j.error = err
            }
        } catch {
            updateJob(cascadeId) { j in
                j.phase = .failed
                j.error = .nothingSynced(detail: error.localizedDescription)
            }
        }
    }

    private func recomputeTerminalPhase(cascadeId: String) {
        updateJob(cascadeId) { job in
            let ready = job.sources.filter { $0.state == .ready }.count
            let failed = job.sources.filter { $0.state.isFailed }.count
            job.readyCount = ready
            if failed == 0 && ready > 0 {
                job.phase = .done
            } else if ready > 0 && failed > 0 {
                job.phase = .partlySynced
            } else if failed > 0 {
                job.phase = .failed
                job.error = .nothingSynced(detail: "All sources failed")
            }
        }
    }

    // MARK: - On-Device PDF & SVG Rendering

    public func renderNoteToPdf(document: NotebookLmNoteDocument, imageBytesByPath: [String: Data] = [:]) -> Data {
        #if canImport(UIKit)
        let pageRect = CGRect(x: 0, y: 0, width: 612, height: 792)
        let margin: CGFloat = 44
        let contentWidth = pageRect.width - margin * 2
        let renderer = UIGraphicsPDFRenderer(bounds: pageRect)

        return renderer.pdfData { ctx in
            ctx.beginPage()
            var y: CGFloat = margin
            func ensureSpace(_ needed: CGFloat) {
                if y + needed > pageRect.height - margin {
                    ctx.beginPage()
                    y = margin
                }
            }

            let titleAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.boldSystemFont(ofSize: 18),
                .foregroundColor: UIColor.black,
            ]
            let headingAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.boldSystemFont(ofSize: 13.5),
                .foregroundColor: UIColor.black,
            ]
            let bodyAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 11),
                .foregroundColor: UIColor.darkGray,
            ]
            let codeAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.monospacedSystemFont(ofSize: 10, weight: .regular),
                .foregroundColor: UIColor.black,
            ]
            let captionAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.italicSystemFont(ofSize: 10),
                .foregroundColor: UIColor.gray,
            ]

            func drawText(_ text: String, attrs: [NSAttributedString.Key: Any], extraBottom: CGFloat = 8) {
                let ns = text as NSString
                let bounds = ns.boundingRect(
                    with: CGSize(width: contentWidth, height: .greatestFiniteMagnitude),
                    options: [.usesLineFragmentOrigin, .usesFontLeading],
                    attributes: attrs,
                    context: nil
                )
                ensureSpace(bounds.height + extraBottom)
                ns.draw(in: CGRect(x: margin, y: y, width: contentWidth, height: bounds.height + 2), withAttributes: attrs)
                y += bounds.height + extraBottom
            }

            drawText(document.title, attrs: titleAttrs, extraBottom: 14)
            var numIdx = 1
            for block in document.blocks {
                if block.kind != .numberedList { numIdx = 1 }
                switch block.kind {
                case .heading:
                    y += 6
                    drawText(block.text, attrs: headingAttrs, extraBottom: 6)
                case .text:
                    drawText(block.text, attrs: bodyAttrs, extraBottom: 8)
                case .bulletedList:
                    drawText("• \(block.text)", attrs: bodyAttrs, extraBottom: 5)
                case .numberedList:
                    drawText("\(numIdx). \(block.text)", attrs: bodyAttrs, extraBottom: 5)
                    numIdx += 1
                case .checklist:
                    drawText("\(block.checked ? "[x]" : "[ ]") \(block.text)", attrs: bodyAttrs, extraBottom: 5)
                case .codeBlock:
                    drawText(block.text, attrs: codeAttrs, extraBottom: 10)
                case .figure:
                    if let path = block.imagePath,
                       let data = imageBytesByPath[path],
                       let img = UIImage(data: data),
                       img.size.width > 0 {
                        let scale = min(contentWidth / img.size.width, 240.0 / img.size.height)
                        let w = img.size.width * scale
                        let h = img.size.height * scale
                        ensureSpace(h + 24)
                        img.draw(in: CGRect(x: margin, y: y, width: w, height: h))
                        y += h + 6
                    }
                    if !block.text.isEmpty {
                        drawText(block.text, attrs: captionAttrs, extraBottom: 10)
                    }
                }
            }
        }
        #else
        return Data(document.toMarkdown().utf8)
        #endif
    }

    public func renderHtmlToPdf(_ html: String) async -> Data? {
        #if canImport(WebKit) && canImport(UIKit)
        let webView = WKWebView(frame: CGRect(x: 0, y: 0, width: 800, height: 1120))
        let delegate = NotebookLmWebLoadDelegate()
        webView.navigationDelegate = delegate
        webView.loadHTMLString(html, baseURL: nil)
        await delegate.waitForFinish()
        try? await Task.sleep(for: .milliseconds(300))
        return try? await webView.pdf()
        #else
        return Data(html.utf8)
        #endif
    }

    public func renderSvgToPng(_ svg: String) async -> Data? {
        #if canImport(WebKit) && canImport(UIKit)
        let html = """
        <!doctype html><html><body style="margin:0;padding:16px;background:#fff;display:flex;align-items:center;justify-content:center;">
        <div style="width:1024px;">\(svg)</div></body></html>
        """
        let webView = WKWebView(frame: CGRect(x: 0, y: 0, width: 1024, height: 1024))
        let delegate = NotebookLmWebLoadDelegate()
        webView.navigationDelegate = delegate
        webView.loadHTMLString(html, baseURL: nil)
        await delegate.waitForFinish()
        try? await Task.sleep(for: .milliseconds(250))
        let cfg = WKSnapshotConfiguration()
        cfg.snapshotWidth = 2048
        guard let image = try? await webView.takeSnapshot(configuration: cfg) else { return nil }
        return image.pngData()
        #else
        return nil
        #endif
    }

    // MARK: - Private API Helpers

    private func uploadConvertedArtifact(
        store: AntigravitySessionStore,
        cascadeId: String,
        accessToken: String,
        notebookName: String,
        art: NotebookLmArtifactItem,
        knownSourceCount: Int?
    ) async throws -> NotebookLmRemoteSource {
        switch art.disposition {
        case .webLink:
            guard let url = art.urlTarget, !url.isEmpty else {
                throw NotebookLmError.nothingSynced(detail: "Missing URL")
            }
            return try await apiCreateWebSource(accessToken: accessToken, notebookName: notebookName, displayName: art.displayName, url: url, knownSourceCount: knownSourceCount)
        case .markdownText:
            let raw = art.inlineContent.isEmpty ? await fetchTextResource(store: store, cascadeId: cascadeId, uri: art.artifactPath) : art.inlineContent
            return try await apiCreateTextSource(accessToken: accessToken, notebookName: notebookName, displayName: art.displayName, content: NotebookLmRedactor.redact(raw), knownSourceCount: knownSourceCount)
        case .convertNotebookToMarkdown:
            let raw = art.inlineContent.isEmpty ? await fetchTextResource(store: store, cascadeId: cascadeId, uri: art.artifactPath) : art.inlineContent
            let md = NotebookLmJupyterConverter.toMarkdown(fileName: art.displayName, rawJson: raw)
            return try await apiCreateTextSource(accessToken: accessToken, notebookName: notebookName, displayName: art.displayName, content: md, knownSourceCount: knownSourceCount)
        case .convertCodeToMarkdown:
            let raw = art.inlineContent.isEmpty ? await fetchTextResource(store: store, cascadeId: cascadeId, uri: art.artifactPath) : art.inlineContent
            let md = NotebookLmCodeToMarkdownConverter.toMarkdown(fileName: art.displayName, rawText: raw)
            return try await apiCreateTextSource(accessToken: accessToken, notebookName: notebookName, displayName: art.displayName, content: md, knownSourceCount: knownSourceCount)
        case .convertHtmlToPdf:
            let html = art.inlineContent.isEmpty ? await fetchTextResource(store: store, cascadeId: cascadeId, uri: art.artifactPath) : art.inlineContent
            guard let pdf = await renderHtmlToPdf(html) else {
                throw NotebookLmError.nothingSynced(detail: "HTML PDF render failed")
            }
            let pdfName = art.displayName.replacingOccurrences(of: ".html", with: ".pdf").replacingOccurrences(of: ".htm", with: ".pdf")
            return try await apiUploadFileSource(accessToken: accessToken, notebookName: notebookName, displayName: pdfName, mimeType: "application/pdf", bytes: pdf, knownSourceCount: knownSourceCount)
        case .convertSvgToPng:
            let svg = art.inlineContent.isEmpty ? await fetchTextResource(store: store, cascadeId: cascadeId, uri: art.artifactPath) : art.inlineContent
            guard let png = await renderSvgToPng(svg) else {
                throw NotebookLmError.nothingSynced(detail: "SVG PNG render failed")
            }
            let pngName = art.displayName.replacingOccurrences(of: ".svg", with: ".png")
            return try await apiUploadFileSource(accessToken: accessToken, notebookName: notebookName, displayName: pngName, mimeType: "image/png", bytes: png, knownSourceCount: knownSourceCount)
        default:
            guard let data = await fetchBinaryResource(store: store, cascadeId: cascadeId, uri: art.artifactPath) else {
                throw NotebookLmError.nothingSynced(detail: "Could not read file")
            }
            return try await apiUploadFileSource(accessToken: accessToken, notebookName: notebookName, displayName: art.displayName, mimeType: art.mimeType, bytes: data, knownSourceCount: knownSourceCount)
        }
    }

    private func fetchTextResource(store: AntigravitySessionStore, cascadeId: String, uri: String) async -> String {
        guard let resolved = await store.resolveEmbedResource(uri: uri, cascadeId: cascadeId) else { return "" }
        if let txt = resolved.textContent { return txt }
        if let data = resolved.binaryData, let str = String(data: data, encoding: .utf8) { return str }
        return ""
    }

    private func fetchBinaryResource(store: AntigravitySessionStore, cascadeId: String, uri: String) async -> Data? {
        guard let resolved = await store.resolveEmbedResource(uri: uri, cascadeId: cascadeId) else { return nil }
        if let data = resolved.binaryData { return data }
        if let txt = resolved.textContent { return Data(txt.utf8) }
        return nil
    }

    private func callWithAuthRefresh<T>(_ block: (String) async throws -> T) async throws -> T {
        let token = try await requireValidAccessToken()
        do {
            return try await block(token)
        } catch NotebookLmError.signedOut {
            let refreshed = try await requireValidAccessToken(forceRefresh: true)
            return try await block(refreshed)
        }
    }

    private func callWithRateLimitRetry<T>(cascadeId: String, _ block: (String) async throws -> T) async throws -> T {
        var attempt = 0
        while true {
            do {
                return try await callWithAuthRefresh(block)
            } catch NotebookLmError.rateLimited(let retrySec) where attempt < 2 {
                attempt += 1
                var remaining = min(max(retrySec, 3), 60)
                updateJob(cascadeId) { j in
                    j.phase = .busy
                    j.retryWaitSeconds = remaining
                }
                while remaining > 0 {
                    try? await Task.sleep(for: .seconds(1))
                    remaining -= 1
                    updateJob(cascadeId) { $0.retryWaitSeconds = remaining }
                }
                updateJob(cascadeId) { j in
                    j.phase = .sending
                    j.retryWaitSeconds = 0
                }
            }
        }
    }

    private func exchangeCodeForTokens(clientId: String, code: String, verifier: String, redirectUri: String) async throws -> (accessToken: String, refreshToken: String?, expiresIn: Int) {
        try await postTokenForm([
            "grant_type": "authorization_code",
            "client_id": clientId,
            "code": code,
            "code_verifier": verifier,
            "redirect_uri": redirectUri,
        ])
    }

    private func refreshAccessToken(clientId: String, refreshToken: String) async throws -> (accessToken: String, refreshToken: String?, expiresIn: Int) {
        try await postTokenForm([
            "grant_type": "refresh_token",
            "client_id": clientId,
            "refresh_token": refreshToken,
        ])
    }

    private func postTokenForm(_ fields: [String: String]) async throws -> (accessToken: String, refreshToken: String?, expiresIn: Int) {
        var req = URLRequest(url: URL(string: NotebookLmOAuthProtocol.tokenEndpoint)!)
        req.httpMethod = "POST"
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        var comps = URLComponents()
        comps.queryItems = fields.map { URLQueryItem(name: $0.key, value: $0.value) }
        req.httpBody = Data((comps.percentEncodedQuery ?? "").utf8)
        let (data, resp) = try await URLSession.shared.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? 500
        guard status == 200,
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let access = json["access_token"] as? String else {
            throw NotebookLmError.signedOut
        }
        return (access, json["refresh_token"] as? String, (json["expires_in"] as? Int) ?? 3600)
    }

    private func fetchUserEmail(accessToken: String) async throws -> String? {
        var req = URLRequest(url: URL(string: NotebookLmOAuthProtocol.userInfoEndpoint)!)
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        let (data, resp) = try await URLSession.shared.data(for: req)
        guard (resp as? HTTPURLResponse)?.statusCode == 200,
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        return json["email"] as? String
    }

    private func apiListNotebooks(accessToken: String) async throws -> [NotebookLmNotebook] {
        var req = URLRequest(url: URL(string: "\(NotebookLmOAuthProtocol.apiBaseUrl)/v1/notebooks?pageSize=100")!)
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        let (data, resp) = try await URLSession.shared.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? 500
        guard status == 200 else { throw mapHttpError(status: status, data: data, knownSourceCount: nil) }
        let json = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        let arr = (json["notebooks"] as? [[String: Any]]) ?? []
        return arr.compactMap { obj in
            guard let name = obj["name"] as? String, !name.isEmpty else { return nil }
            let title = (obj["displayName"] as? String) ?? (obj["display_name"] as? String) ?? (obj["title"] as? String) ?? "Untitled"
            let created = (obj["createTime"] as? String) ?? (obj["create_time"] as? String)
            return NotebookLmNotebook(name: name, displayName: title, createTimeIso: created)
        }
    }

    private func apiCreateNotebook(accessToken: String, title: String) async throws -> NotebookLmNotebook {
        var req = URLRequest(url: URL(string: "\(NotebookLmOAuthProtocol.apiBaseUrl)/v1/notebooks")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONSerialization.data(withJSONObject: ["display_name": title])
        let (data, resp) = try await URLSession.shared.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? 500
        guard status == 200 || status == 201 else { throw mapHttpError(status: status, data: data, knownSourceCount: nil) }
        let json = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        let name = (json["name"] as? String) ?? ""
        let disp = (json["displayName"] as? String) ?? (json["display_name"] as? String) ?? title
        return NotebookLmNotebook(name: name, displayName: disp, createTimeIso: json["createTime"] as? String)
    }

    private func apiListSources(accessToken: String, notebookName: String) async throws -> [NotebookLmRemoteSource] {
        var req = URLRequest(url: URL(string: "\(NotebookLmOAuthProtocol.apiBaseUrl)/v1/\(notebookName)/sources?pageSize=200")!)
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        let (data, resp) = try await URLSession.shared.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? 500
        guard status == 200 else { throw mapHttpError(status: status, data: data, knownSourceCount: nil) }
        let json = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        let arr = (json["sources"] as? [[String: Any]]) ?? []
        return arr.compactMap(parseRemoteSource)
    }

    private func apiCreateTextSource(accessToken: String, notebookName: String, displayName: String, content: String, knownSourceCount: Int?) async throws -> NotebookLmRemoteSource {
        var req = URLRequest(url: URL(string: "\(NotebookLmOAuthProtocol.apiBaseUrl)/v1/\(notebookName)/sources")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONSerialization.data(withJSONObject: [
            "display_name": displayName,
            "text_content": ["text": content],
        ])
        let (data, resp) = try await URLSession.shared.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? 500
        guard status == 200 || status == 201 else { throw mapHttpError(status: status, data: data, knownSourceCount: knownSourceCount) }
        let json = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        return parseRemoteSource(json) ?? NotebookLmRemoteSource(name: "\(notebookName)/sources/unknown", displayName: displayName, state: "PROCESSING", errorMessage: nil)
    }

    private func apiCreateWebSource(accessToken: String, notebookName: String, displayName: String, url: String, knownSourceCount: Int?) async throws -> NotebookLmRemoteSource {
        var req = URLRequest(url: URL(string: "\(NotebookLmOAuthProtocol.apiBaseUrl)/v1/\(notebookName)/sources")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONSerialization.data(withJSONObject: [
            "display_name": displayName,
            "web_content": ["url": url],
        ])
        let (data, resp) = try await URLSession.shared.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? 500
        guard status == 200 || status == 201 else { throw mapHttpError(status: status, data: data, knownSourceCount: knownSourceCount) }
        let json = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        return parseRemoteSource(json) ?? NotebookLmRemoteSource(name: "\(notebookName)/sources/unknown", displayName: displayName, state: "PROCESSING", errorMessage: nil)
    }

    private func apiUploadFileSource(accessToken: String, notebookName: String, displayName: String, mimeType: String, bytes: Data, knownSourceCount: Int?) async throws -> NotebookLmRemoteSource {
        let boundary = "pocketion_nb_\(UUID().uuidString.replacingOccurrences(of: "-", with: ""))"
        var req = URLRequest(url: URL(string: "\(NotebookLmOAuthProtocol.apiBaseUrl)/upload/v1/\(notebookName)/sources:upload?uploadType=multipart")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("multipart/related; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
        let metaData = try JSONSerialization.data(withJSONObject: ["display_name": displayName])
        var body = Data()
        body.append(Data("--\(boundary)\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n".utf8))
        body.append(metaData)
        body.append(Data("\r\n--\(boundary)\r\nContent-Type: \(mimeType)\r\n\r\n".utf8))
        body.append(bytes)
        body.append(Data("\r\n--\(boundary)--\r\n".utf8))
        req.httpBody = body
        let (data, resp) = try await URLSession.shared.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? 500
        guard status == 200 || status == 201 else { throw mapHttpError(status: status, data: data, knownSourceCount: knownSourceCount) }
        let json = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        return parseRemoteSource(json) ?? NotebookLmRemoteSource(name: "\(notebookName)/sources/unknown", displayName: displayName, state: "PROCESSING", errorMessage: nil)
    }

    private func pollSourcesUntilSettled(accessToken: String, notebookName: String, targetNames: Set<String>) async throws -> [String: NotebookLmRemoteSource] {
        var latest: [String: NotebookLmRemoteSource] = [:]
        var delaySec: Double = 2.0
        for _ in 0..<25 {
            let list = try await apiListSources(accessToken: accessToken, notebookName: notebookName)
            for item in list where targetNames.contains(item.name) {
                latest[item.name] = item
            }
            if targetNames.allSatisfy({ name in
                let st = latest[name]?.state
                return st == "ACTIVE" || st == "FAILED"
            }) {
                return latest
            }
            try? await Task.sleep(for: .seconds(delaySec))
            delaySec = min(delaySec * 1.5, 8.0)
        }
        return latest
    }

    private func parseRemoteSource(_ obj: [String: Any]) -> NotebookLmRemoteSource? {
        guard let name = obj["name"] as? String, !name.isEmpty else { return nil }
        let disp = (obj["displayName"] as? String) ?? (obj["display_name"] as? String) ?? ""
        let state = (obj["state"] as? String) ?? "PROCESSING"
        let err = (obj["error"] as? [String: Any])?["message"] as? String
        return NotebookLmRemoteSource(name: name, displayName: disp, state: state, errorMessage: err)
    }

    private func mapHttpError(status: Int, data: Data, knownSourceCount: Int?) -> NotebookLmError {
        let raw = String(data: data, encoding: .utf8) ?? ""
        let lower = raw.lowercased()
        let errObj = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["error"] as? [String: Any]
        let msg = (errObj?["message"] as? String) ?? "HTTP \(status)"
        switch status {
        case 401:
            return .signedOut
        case 403:
            if lower.contains("workspace_account_not_supported") {
                return .workspaceAccountNotSupported(email: connectedEmail)
            }
            return .signedOut
        case 404 where lower.contains("account not found") || lower.contains("never signed in"):
            return .accountNotInitialized
        case 429:
            let atCap = knownSourceCount.map { $0 == 50 || $0 == 100 || $0 == 300 || $0 >= 600 } ?? false
            if atCap || lower.contains("source limit") { return .notebookFull }
            return .rateLimited(retryAfterSeconds: 15)
        default:
            return .nothingSynced(detail: msg)
        }
    }

    private func updateJob(_ cascadeId: String, transform: (inout NotebookLmActiveJob) -> Void) {
        guard var current = jobsByCascade[cascadeId] else { return }
        transform(&current)
        jobsByCascade[cascadeId] = current
    }

    private func setSourceState(cascadeId: String, sourceId: String, state: NotebookLmSourceState, remoteName: String? = nil) {
        updateJob(cascadeId) { job in
            job.sources = job.sources.map { row in
                guard row.id == sourceId else { return row }
                var copy = row
                copy.state = state
                if let remoteName { copy.remoteSourceName = remoteName }
                return copy
            }
        }
    }

    // MARK: - Keychain & PKCE Crypto

    private func writeKeychain(_ account: String, value: String) {
        deleteKeychain(account)
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Self.keychainService,
            kSecAttrAccount as String: account,
            kSecValueData as String: Data(value.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        SecItemAdd(query as CFDictionary, nil)
    }

    private func readKeychain(_ account: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Self.keychainService,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private func deleteKeychain(_ account: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Self.keychainService,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(query as CFDictionary)
    }

    private func randomBase64Url(byteCount: Int) -> String {
        var bytes = [UInt8](repeating: 0, count: byteCount)
        _ = SecRandomCopyBytes(kSecRandomDefault, byteCount, &bytes)
        return Data(bytes).base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    private func sha256Base64Url(_ input: String) -> String {
        let digest = SHA256.hash(data: Data(input.utf8))
        return Data(digest).base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }
}

#if canImport(AuthenticationServices) && canImport(UIKit)
@MainActor
private final class NotebookLmAuthPresentationProvider: NSObject, ASWebAuthenticationPresentationContextProviding {
    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows)
            .first(where: \.isKeyWindow) ?? ASPresentationAnchor()
    }
}
#endif

#if canImport(WebKit)
@MainActor
private final class NotebookLmWebLoadDelegate: NSObject, WKNavigationDelegate {
    private var continuation: CheckedContinuation<Void, Never>?
    private var finished = false

    func waitForFinish() async {
        if finished { return }
        await withCheckedContinuation { cont in
            self.continuation = cont
        }
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        finish()
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        finish()
    }

    private func finish() {
        finished = true
        continuation?.resume()
        continuation = nil
    }
}
#endif
