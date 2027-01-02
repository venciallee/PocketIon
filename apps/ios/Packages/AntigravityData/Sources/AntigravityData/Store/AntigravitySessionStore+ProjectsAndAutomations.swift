import Foundation

/// Project workspace creation, scoped conversations, and Antigravity 2.0 native Automations sidecars.
extension AntigravitySessionStore {
    // MARK: - Project Creation & Scoped Conversation Actions (`UE05`)

    @discardableResult
    public func createNewProject(
        name: String? = nil,
        runtime: ProjectRuntimeTarget? = nil,
        source: ProjectSourceKind? = nil,
        selectedRepo: GitHubRepoItem? = nil,
        branchWorktree: String? = nil,
        targetHostId: String? = nil,
        targetHostName: String? = nil,
        localFolderPath: String? = nil,
        driveResourceLinks: [String]? = nil
    ) -> ProjectWorkspace {
        var draft = newProjectDraft
        if let runtime { draft.runsOn = runtime }
        if let source { draft.source = source }
        if let selectedRepo { draft.selectedRepo = selectedRepo }
        if let branchWorktree { draft.branchWorktree = branchWorktree }
        if let targetHostId { draft.targetHostId = targetHostId }
        if let targetHostName { draft.targetHostName = targetHostName }
        if let localFolderPath { draft.localFolderPath = localFolderPath }
        if let driveResourceLinks { draft.driveResourceLinks = driveResourceLinks }
        if let name, !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            draft.projectName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if draft.runsOn != .cloud {
            draft.source = .noResource
            draft.selectedRepo = nil
            draft.driveResourceLinks = []
            draft.envSetupScript = ""
        } else if draft.source == .noResource {
            draft.selectedRepo = nil
            draft.driveResourceLinks = []
        } else if draft.source == .driveFolder {
            draft.selectedRepo = nil
        }

        let isCloud = draft.runsOn == .cloud
        let slug = draft.resolvedProjectName()
        let effectiveRepo = (isCloud && draft.source == .githubRepo) ? draft.selectedRepo : nil
        let repoPath = effectiveRepo?.fullName ?? slug
        let pathDisplay = isCloud ? "cloud://\(repoPath)" : draft.resolvedLocalPathDisplay(slug: slug)
        let workspaceUri = isCloud ? "cloud://\(repoPath)" : draft.resolvedLocalWorkspaceURI(slug: slug)
        let branch = effectiveRepo?.defaultBranch ?? "main"
        let resolvedHostName: String = {
            if isCloud { return "Antigravity" }
            let explicit = draft.targetHostName.trimmingCharacters(in: .whitespacesAndNewlines)
            if !explicit.isEmpty { return explicit }
            let active = activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
            return active.isEmpty ? "Desktop" : active
        }()
        let resolvedOriginUuid: String? = {
            if isCloud { return nil }
            if let explicit = draft.targetHostId?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
                return explicit
            }
            return activeHost.instanceId == "unpaired" ? nil : activeHost.instanceId
        }()

        let created = ProjectWorkspace(
            id: slug,
            name: slug,
            pathDisplay: pathDisplay,
            workspaceUri: workspaceUri,
            runtime: draft.runsOn,
            hostName: resolvedHostName,
            activeBranch: branch,
            worktrees: [branch],
            isExpandedInHome: true,
            rulesAndSkillsCount: 4,
            originInstanceUuid: resolvedOriginUuid
        )
        let previousProjects = projects
        let previousSelectedProjectId = selectedProjectId
        let previousSelectedWorkspaceUri = selectedWorkspaceUri
        let previousSelectedProjectIsFallback = selectedProjectIsFallback
        if let existingIdx = projects.firstIndex(where: { $0.id == slug }) {
            projects[existingIdx] = created
        } else {
            projects.append(created)
        }
        selectedProjectId = created.id
        selectedWorkspaceUri = created.workspaceUri
        selectedProjectIsFallback = false
        persistSelectedProjectForCurrentScope(created.id)
        presentedSheet = nil
        selectedTab = .agents
        activeRoute = .tabRoot

        let projectsSnapshot = projects
        let storeRef = projectionStore
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        Task { [weak self] in
            await storeRef.saveProjects(projectsSnapshot)
            guard let clientRef else { return }
            do {
                let remoteCreated = try await clientRef.createProjectWorkspace(draft: draft)
                await self?.refreshHostCapabilitiesFromClient()
                if let self,
                   let idx = self.projects.firstIndex(where: { $0.id == slug }) {
                    self.projects[idx].id = remoteCreated.id
                    self.projects[idx].name = remoteCreated.name
                    self.projects[idx].pathDisplay = remoteCreated.pathDisplay
                    self.projects[idx].workspaceUri = remoteCreated.workspaceUri
                    self.projects[idx].hostName = remoteCreated.hostName
                    self.projects[idx].cloudProjectId = remoteCreated.cloudProjectId ?? self.projects[idx].cloudProjectId
                    self.projects[idx].originInstanceUuid = remoteCreated.originInstanceUuid ?? self.projects[idx].originInstanceUuid
                    if self.selectedProjectId == slug {
                        self.selectedProjectId = remoteCreated.id
                        self.selectedWorkspaceUri = remoteCreated.workspaceUri
                        self.selectedProjectIsFallback = false
                        self.persistSelectedProjectForCurrentScope(remoteCreated.id)
                    }
                    await storeRef.saveProjects(self.projects)
                }
            } catch {
                guard let self, isLive else { return }
                self.projects = previousProjects
                self.selectedProjectId = previousSelectedProjectId
                self.selectedWorkspaceUri = previousSelectedWorkspaceUri
                self.selectedProjectIsFallback = previousSelectedProjectIsFallback
                if !previousSelectedProjectIsFallback && !previousSelectedProjectId.isEmpty {
                    self.persistSelectedProjectForCurrentScope(previousSelectedProjectId)
                }
                await storeRef.saveProjects(previousProjects)
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    what: ("create the project", "创建项目"),
                    computer: created.hostName,
                    retry: { [weak self] in
                        self?.newProjectDraft = draft
                        _ = self?.createNewProject()
                    }
                )
            }
        }
        return created
    }

    // MARK: - Remote Directory Browser Helpers (`UE05` Folder Picker)

    private static let verificationSeedDirectories: Set<String> = [
        "/",
        "/Users",
        "/Users/dev",
        "/Users/dev/workspace",
        "/Users/dev/workspace/ledger-svc",
        "/Users/dev/workspace/web-console",
        "/Users/dev/workspace/design-tokens",
        "/Users/dev/Documents",
        "/Users/dev/Desktop",
        "/Users/dev/.config"
    ]

    private var allVerificationDirectories: Set<String> {
        Self.verificationSeedDirectories.union(verificationCreatedDirectories)
    }

    /// Resolves the initial directory to open in the remote folder picker for the selected desktop host.
    public func fetchRemoteHomeDirectory(targetHostId: String? = nil) async throws -> String {
        if isVerificationMode || rpcClient == nil {
            return "/Users/dev"
        }
        guard let client = rpcClient else { return "/" }
        if let home = try await client.fetchRemoteHomeDirectory(instanceUuidOverride: targetHostId),
           !home.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return home
        }
        return "/"
    }

    /// Lists subdirectories of `path` on the selected desktop host (`ReadDir`).
    public func readRemoteDirectory(
        path: String,
        targetHostId: String? = nil
    ) async throws -> [RemoteDirectoryEntry] {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        if isVerificationMode || rpcClient == nil {
            let dirs = allVerificationDirectories
            guard dirs.contains(normalized) else {
                throw AntigravityRPCError.httpError(statusCode: 500, body: "open \(normalized): no such directory")
            }
            let children = dirs.compactMap { candidate -> RemoteDirectoryEntry? in
                guard candidate != normalized else { return nil }
                guard RemoteFolderPathUtils.parentPath(of: candidate) == normalized else { return nil }
                return RemoteDirectoryEntry(
                    uri: RemoteFolderPathUtils.pathToFileUri(candidate),
                    path: candidate,
                    name: RemoteFolderPathUtils.basename(of: candidate),
                    isDirectory: true
                )
            }
            return children.sorted { lhs, rhs in
                if lhs.isHidden != rhs.isHidden { return !lhs.isHidden }
                return lhs.name.localizedCaseInsensitiveCompare(rhs.name) == .orderedAscending
            }
        }
        guard let client = rpcClient else { return [] }
        return try await client.readRemoteDirectory(pathOrUri: normalized, instanceUuidOverride: targetHostId)
    }

    /// Validates whether `path` exists and is a directory on the selected desktop host (`StatUri`).
    public func resolveRemotePathStat(
        path: String,
        targetHostId: String? = nil
    ) async throws -> RemotePathStat {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        let uri = RemoteFolderPathUtils.pathToFileUri(normalized)
        if isVerificationMode || rpcClient == nil {
            let exists = allVerificationDirectories.contains(normalized)
            return RemotePathStat(exists: exists, isDirectory: exists, normalizedUri: uri, path: normalized)
        }
        guard let client = rpcClient else {
            return RemotePathStat(exists: false, isDirectory: false, normalizedUri: uri, path: normalized)
        }
        return try await client.resolveRemotePathStat(pathOrUri: normalized, instanceUuidOverride: targetHostId)
    }

    /// Creates a new folder on the selected desktop host (`CreateDirectory`).
    /// Never swallows live RPC errors — propagates them to the folder picker for explicit user feedback.
    @discardableResult
    public func createRemoteDirectory(
        path: String,
        targetHostId: String? = nil
    ) async throws -> String {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        if isVerificationMode || rpcClient == nil {
            var cursor: String? = normalized
            while let current = cursor {
                verificationCreatedDirectories.insert(current)
                cursor = RemoteFolderPathUtils.parentPath(of: current)
            }
            return normalized
        }
        guard let client = rpcClient else { return normalized }
        return try await client.createRemoteDirectory(pathOrUri: normalized, instanceUuidOverride: targetHostId)
    }

    internal var activeLocalOriginInstanceUuid: String? {
        let trimmed = activeHost.instanceId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, trimmed != "unpaired", trimmed != "auto" else { return nil }
        return trimmed
    }

    internal static func localProjectMatchesHost(
        _ project: ProjectWorkspace,
        targetInstanceUuid: String?,
        targetHostName: String?
    ) -> Bool {
        guard project.runtime != .cloud else { return false }
        let projUuid = project.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let reqUuid = targetInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !projUuid.isEmpty && !reqUuid.isEmpty {
            return projUuid == reqUuid
        }
        let projHost = project.hostName.trimmingCharacters(in: .whitespacesAndNewlines)
        let reqHost = targetHostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !projHost.isEmpty && !reqHost.isEmpty && projHost != "Cloud" {
            return projHost == reqHost
        }
        return projUuid.isEmpty
    }

    /// Resolves a `ProjectWorkspace` for a draft or new conversation without letting an unscoped
    /// `"Recents"` / `"No Project"` slug (or same-name repo) borrow another host's or runtime's project.
    internal func resolveTargetProject(
        for rawSlug: String,
        isCloudOverride: Bool? = nil,
        preferredOriginUuid: String? = nil,
        preferredHostName: String? = nil,
        allowUnassignedMatch: Bool = true
    ) -> ProjectWorkspace? {
        let trimmed = rawSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        let lower = trimmed.lowercased()
        let isExplicitHostScoped = lower.hasPrefix("host:")
        let isExplicitCloudScoped = lower.hasPrefix("cloud:")
        let isNoProjSlug = AntigravityCloudDetector.isNoProjectSlug(trimmed)

        let targetLocalUuid: String? = {
            if let preferred = preferredOriginUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
               !preferred.isEmpty, preferred != "unpaired", preferred != "auto" {
                return preferred
            }
            if case .localHost(let scopeId, _) = selectedHostScope,
               !scopeId.isEmpty, scopeId != "unpaired", scopeId != "auto" {
                return scopeId
            }
            return activeLocalOriginInstanceUuid
        }()
        let targetLocalHostName: String = {
            if let preferred = preferredHostName?.trimmingCharacters(in: .whitespacesAndNewlines),
               !preferred.isEmpty, preferred != "Cloud" {
                return preferred
            }
            if case .localHost(_, let scopeName) = selectedHostScope, !scopeName.isEmpty {
                return scopeName
            }
            return activeHost.hostname
        }()

        if isExplicitHostScoped || isExplicitCloudScoped {
            if isNoProjSlug && !allowUnassignedMatch { return nil }
            return projects.first(where: { $0.id == trimmed })
        }

        if isNoProjSlug {
            guard allowUnassignedMatch else { return nil }
            let wantCloud = isCloudOverride ?? (selectedHostScope == .antigravityCloud)
            if wantCloud {
                return projects.first(where: { $0.isNoProject && $0.runtime == .cloud })
            }
            return projects.first(where: {
                $0.isNoProject && Self.localProjectMatchesHost(
                    $0,
                    targetInstanceUuid: targetLocalUuid,
                    targetHostName: targetLocalHostName
                )
            })
        }

        let nonNoProjCandidates = projects.filter { !$0.isNoProject }
        let runtimeFiltered: [ProjectWorkspace] = {
            if let isCloudOverride {
                return nonNoProjCandidates.filter { ($0.runtime == .cloud) == isCloudOverride }
            }
            return nonNoProjCandidates
        }()

        let preferScopedLocal: Bool = {
            if isCloudOverride == false { return true }
            if isCloudOverride == true { return false }
            if case .localHost = selectedHostScope { return true }
            return preferredOriginUuid != nil
        }()
        if preferScopedLocal {
            if let scopedLocal = runtimeFiltered.first(where: {
                ($0.id == trimmed || $0.name == trimmed)
                    && Self.localProjectMatchesHost(
                        $0,
                        targetInstanceUuid: targetLocalUuid,
                        targetHostName: targetLocalHostName
                    )
            }) {
                return scopedLocal
            }
        }

        if isCloudOverride == true || (isCloudOverride == nil && selectedHostScope == .antigravityCloud) {
            if let cloudMatch = runtimeFiltered.first(where: {
                $0.runtime == .cloud && ($0.id == trimmed || $0.name == trimmed)
            }) {
                return cloudMatch
            }
        }

        if let exact = runtimeFiltered.first(where: { $0.id == trimmed }) {
            return exact
        }
        if let activeHostNameMatch = runtimeFiltered.first(where: {
            $0.name == trimmed && Self.localProjectMatchesHost(
                $0,
                targetInstanceUuid: targetLocalUuid,
                targetHostName: targetLocalHostName
            )
        }) {
            return activeHostNameMatch
        }
        return runtimeFiltered.first(where: { $0.name == trimmed })
    }

    @discardableResult
    public func createConversationInProject(
        _ projectSlug: String,
        title: String = "New Conversation",
        initialPrompt: String? = nil,
        initialDraft: ComposerDraft? = nil,
        initialAttachments: [ComposerAttachmentChip] = [],
        isCloudOverride: Bool? = nil,
        selectedBranchName: String? = nil,
        createNewWorktree: Bool = false,
        keepingUnsentDraft unsentDraftId: String? = nil
    ) -> String {
        discardPendingDraftConversation()
        discardUnsentEmptyLocalDrafts(excluding: unsentDraftId)
        let effectiveInitialPrompt = initialPrompt ?? initialDraft?.plainText
        let hasInitialPayload = (effectiveInitialPrompt?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            || !(initialDraft?.isBlank ?? true)
            || !initialAttachments.isEmpty
        if !initialAttachments.isEmpty {
            // Clear immediately so the newly opened chat composer does not display stale pre-send chips
            composerAttachments.removeAll()
        }
        let optimisticId = "cas-\(UUID().uuidString.prefix(8).lowercased())"
        let trimmedSlug = projectSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        let project = resolveTargetProject(
            for: trimmedSlug,
            isCloudOverride: isCloudOverride
        )
        let isUnassigned = (project?.isNoProject == true) || AntigravityCloudDetector.isNoProjectSlug(trimmedSlug)
        let isCloudProj = isCloudOverride
            ?? ((project?.runtime == .cloud)
                || trimmedSlug.lowercased().hasPrefix("cloud:")
                || (project == nil && selectedHostScope == .antigravityCloud))
        let effectiveSlug: String = {
            if let project { return project.id }
            if isUnassigned {
                let hasLocalNoProj = projects.contains(where: { $0.isNoProject && $0.runtime != .cloud })
                if isCloudProj && hasLocalNoProj {
                    return "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                }
                return AntigravityCloudDetector.noProjectDisplayName
            }
            return trimmedSlug
        }()
        let cloudProjId = isUnassigned ? nil : project?.cloudProjectId
        let localProjId = (isUnassigned || isCloudProj) ? nil : project?.localProjectId
        let originUuid: String? = {
            if isCloudProj { return project?.originInstanceUuid }
            if let projUuid = project?.originInstanceUuid, !projUuid.isEmpty {
                return projUuid
            }
            if case .localHost(let scopeId, _) = selectedHostScope,
               !scopeId.isEmpty, scopeId != "unpaired", scopeId != "auto" {
                return scopeId
            }
            return activeLocalOriginInstanceUuid
        }()
        let resolvedOriginHostName: String = {
            if isCloudProj { return "Antigravity" }
            if let projHost = project?.hostName, !projHost.isEmpty, projHost != "Cloud" {
                return projHost
            }
            if case .localHost(_, let scopeName) = selectedHostScope, !scopeName.isEmpty {
                return scopeName
            }
            return activeHost.hostname
        }()
        let workspaceUri: String = {
            if isUnassigned { return "" }
            if let existingUri = project?.workspaceUri, !existingUri.isEmpty {
                return existingUri
            }
            if hasPairedBackend || isLiveBackendConnected {
                return ""
            }
            return isCloudProj ? "cloud://\(trimmedSlug)" : "file:///Users/dev/code/\(trimmedSlug)"
        }()
        let trimmedSelectedBranch = selectedBranchName?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cachedCurrentBranch = !isUnassigned && !isCloudProj && !workspaceUri.isEmpty
            ? cachedRepoBranches(forRepoUri: workspaceUri, instanceUuid: originUuid)?.currentBranchName?
                .trimmingCharacters(in: .whitespacesAndNewlines)
            : nil
        let projectBranch = project?.activeBranch.trimmingCharacters(in: .whitespacesAndNewlines)
        let currentCheckoutBranch: String = {
            if let cachedCurrentBranch, !cachedCurrentBranch.isEmpty { return cachedCurrentBranch }
            if let projectBranch, !projectBranch.isEmpty { return projectBranch }
            return ""
        }()
        let branch: String = {
            if isUnassigned { return "" }
            if let explicit = trimmedSelectedBranch, !explicit.isEmpty, explicit != ProjectWorkspace.newWorktreeOptionKey {
                return explicit
            }
            return currentCheckoutBranch
        }()
        let needsNewWorktree = !isUnassigned && !isCloudProj && !workspaceUri.isEmpty && (
            createNewWorktree
                || (trimmedSelectedBranch != nil
                    && !trimmedSelectedBranch!.isEmpty
                    && !currentCheckoutBranch.isEmpty
                    && trimmedSelectedBranch != currentCheckoutBranch)
        )
        let effectiveInitialWorkspaceUri: String = {
            if needsNewWorktree && (isVerificationMode || (!hasPairedBackend && !isLiveBackendConnected)) {
                let sanitized = branch
                    .replacingOccurrences(of: "/", with: "-")
                    .trimmingCharacters(in: CharacterSet(charactersIn: "-"))
                let slug = sanitized.isEmpty ? "worktree" : sanitized
                let trimmedBase = workspaceUri.hasSuffix("/") ? String(workspaceUri.dropLast()) : workspaceUri
                return "\(trimmedBase)-wt/\(slug)"
            }
            return workspaceUri
        }()

        let initialPreviewText: String = {
            if let p = initialPrompt?.trimmingCharacters(in: .whitespacesAndNewlines), !p.isEmpty {
                return p
            }
            if !initialAttachments.isEmpty {
                return "Attached: \(initialAttachments.map(\.label).joined(separator: ", "))"
            }
            return "Ready for instructions..."
        }()
        let newSummary = CascadeSummary(
            cascadeId: optimisticId,
            title: title,
            projectSlug: effectiveSlug,
            workspaceUri: effectiveInitialWorkspaceUri,
            branchName: branch,
            status: .done,
            stepCount: 0,
            currentStepIndex: 1,
            totalSteps: 1,
            updatedAt: Date(),
            statusSubtitle: hasInitialPayload ? "Sending..." : "Ready for instructions",
            isPinned: displayOptions.autoPinOnMessage,
            isArchived: false,
            isUnread: false,
            modelLabel: selectedModelConfig.displayName,
            lastMessagePreview: initialPreviewText,
            isCloud: isCloudProj,
            cloudProjectId: cloudProjId,
            localProjectId: localProjId,
            originInstanceUuid: originUuid,
            originHostName: resolvedOriginHostName,
            hasResolvedTitle: true,
            hasAuthoritativeAnnotations: displayOptions.autoPinOnMessage
        )
        if displayOptions.autoPinOnMessage {
            recordPendingPinOverride(cascadeId: optimisticId, isPinned: true)
        }
        summaries.removeAll { $0.cascadeId == newSummary.cascadeId }
        summaries.insert(newSummary, at: 0)
        if (hasPairedBackend || isLiveBackendConnected) && project == nil {
            let existingCloudProjects = projects.filter { $0.runtime == .cloud && $0.cloudProjectId != nil }
            var nextSummaries = summaries
            projects = Self.reconcileLiveProjects(
                workspaces: workspaces,
                summaries: &nextSummaries,
                existingProjects: projects,
                hostName: activeHost.hostname,
                cloudProjects: existingCloudProjects
            )
            summaries = nextSummaries
        }
        cancelActiveStepSyncAndResetLoading()
        stepsByCascadeId[optimisticId] = []
        recentlyCreatedCascadeExpiryById[optimisticId] = Date().addingTimeInterval(120)
        if isCloudProj {
            knownCloudCascadeIds.insert(optimisticId)
        }
        if !hasInitialPayload {
            locallyCreatedEmptyCascadeIds.insert(optimisticId)
        }
        if needsNewWorktree {
            pendingWorktreeBaseBranchByCascadeId[optimisticId] = branch
        }
        if !isVerificationMode {
            resetConversationReviewAndOverviewState()
        }
        activeCascadeId = optimisticId
        let resolvedProjectSlug = summaries.first(where: { $0.cascadeId == optimisticId })?.projectSlug ?? effectiveSlug
        selectHomeProject(resolvedProjectSlug, workspaceUri: workspaceUri)

        // When launched with an initial prompt or attachment (e.g. Home composer send), dispatch
        // synchronously through a single `sendCurrentDraft` transaction BEFORE switching `activeRoute`
        // so the user message bubble is already populated on Frame 0 (never flashing an empty/loading
        // card before the sent message appears) and `StartCascade` + `SendUserCascadeMessage` execute once.
        if hasInitialPayload {
            withSuppressedDraftPersistence {
                if let initialDraft, !initialDraft.isEmpty {
                    composerDraft = initialDraft
                } else {
                    composerDraftText = effectiveInitialPrompt ?? ""
                }
            }
            composerAttachments = initialAttachments
            sendCurrentDraft(bypassStreamingQueue: true, skipUpgradeWait: true)
            activeRoute = .cascadeChat(activeCascadeId)
            return optimisticId
        }

        activeRoute = .cascadeChat(optimisticId)

        // Keep empty drafts lazy (`cas-*`) for both Local and Cloud projects until the user submits
        // their first prompt/attachment, matching Android `createLocalDraftConversation` so opening
        // a blank chat never creates orphan `Untitled Conversation` entries on Antigravity Desktop
        // and the first Send dispatches `StartCascade` + `SendUserCascadeMessage` once cleanly.
        return optimisticId
    }

    public func createNewCascade(
        title: String = "New Agentic Session",
        branchName: String? = nil,
        initialPrompt: String? = nil,
        keepingUnsentDraft unsentDraftId: String? = nil
    ) {
        let slug: String = {
            if AntigravityCloudDetector.isExplicitNoProjectSelection(selectedProjectId) {
                if selectedHostScope == .antigravityCloud {
                    return "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                }
                return AntigravityCloudDetector.noProjectDisplayName
            }
            if let selected = selectedProject,
               !selected.id.isEmpty,
               projectMatchesHostScope(selected) {
                return selected.id
            }
            if hasPairedBackend || isLiveBackendConnected {
                if let scopedProject = projects.first(where: { projectMatchesHostScope($0) && !$0.isNoProject })
                    ?? projects.first(where: { projectMatchesHostScope($0) }) {
                    return scopedProject.id
                }
                if selectedHostScope == .antigravityCloud {
                    return "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                }
                return AntigravityCloudDetector.noProjectDisplayName
            }
            if let selected = selectedProject?.id, !selected.isEmpty {
                return selected
            }
            return isVerificationMode ? "ledger-svc" : AntigravityCloudDetector.noProjectDisplayName
        }()
        let newId = createConversationInProject(
            slug, title: title, initialPrompt: nil, keepingUnsentDraft: unsentDraftId
        )
        if let branchName, let idx = summaries.firstIndex(where: { $0.cascadeId == newId }) {
            summaries[idx].branchName = branchName
        }
        if let initialPrompt, !initialPrompt.isEmpty {
            composerDraftText = initialPrompt
            sendCurrentDraft(bypassStreamingQueue: true)
        }
    }

    public func revealProjectInFinder(_ projectSlug: String) {
        guard let project = projects.first(where: { $0.id == projectSlug || $0.name == projectSlug }),
              project.runtime != .cloud,
              !project.isNoProject,
              !project.workspaceUri.isEmpty else { return }
        let uri = project.workspaceUri
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        Task { [weak self] in
            guard let clientRef else { return }
            do {
                try await clientRef.openWorkspaceInFinder(workspaceUri: uri)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    what: ("open the project in Finder", "在访达中打开项目"),
                    retry: { [weak self] in self?.revealProjectInFinder(projectSlug) }
                )
            }
        }
    }

    public func refreshWorkspacesAndSummaries(
        forceFullSync: Bool = false,
        includeAutomations: Bool = false,
        skipRelayMetadataProbe: Bool = false,
        verifyRelayEndToEnd: Bool = false,
        targetScope: AgentsHostFilterScope? = nil,
        expectedGeneration: UInt64? = nil,
        silent: Bool = false,
        allowWhileNetworkingSuspended: Bool = false
    ) async {
        guard allowWhileNetworkingSuspended || !isNetworkingSuspended else { return }
        let generation = expectedGeneration ?? hostSwitchGeneration
        let shouldShowRefreshIndicator = !silent || summaries.isEmpty
        if shouldShowRefreshIndicator {
            activeRefreshCount += 1
            isRefreshingSummaries = true
        }
        defer {
            if shouldShowRefreshIndicator {
                activeRefreshCount = max(0, activeRefreshCount - 1)
                isRefreshingSummaries = (activeRefreshCount > 0)
            }
        }
        guard kmpEngine != nil || rpcClient != nil else { return }
        let client = rpcClient

        backgroundPollCounter += 1
        let isRelay = (activeHost.channel == .cloudRelay)
        let effectiveScope = targetScope ?? selectedHostScope
        if forceFullSync, let client {
            await client.invalidateReadMicroCache()
        }
        if isRelay && forceFullSync && effectiveScope == .antigravityCloud && !isNetworkingSuspended {
            await clearDirectCloudNegativeCacheAndResetClient()
        }
        let syncTimeout: TimeInterval = isRelay ? 14.0 : 6.0
        let useLightweight = !forceFullSync && isRelay && (backgroundPollCounter % 4 != 1) && isSummaryStreamHealthy
        let allowCrossHostFallback = (effectiveScope == .allHosts || effectiveScope == .antigravityCloud)

        var didRefreshRelayList = skipRelayMetadataProbe
        if isRelay && !skipRelayMetadataProbe {
            let probeStartedAt = Date()
            do {
                let wasOnlineBeforeProbe = isLiveBackendConnected && activeHost.isOnline
                let shouldDeferSoftOffline = !isNetworkingSuspended && !verifyRelayEndToEnd && wasOnlineBeforeProbe && isDeviceNetworkReachable
                var probe: HostReachabilityProbeResult
                if let kmpEngine {
                    probe = try await kmpEngine.probeHostReachability(
                        allowCrossHostFallback: allowCrossHostFallback,
                        verifyEndToEnd: verifyRelayEndToEnd,
                        deferOfflineTransition: shouldDeferSoftOffline
                    )
                } else if let client {
                    probe = try await client.probeHostReachability(
                        timeoutInterval: min(syncTimeout, 10.0),
                        allowCrossHostFallback: allowCrossHostFallback,
                        verifyEndToEnd: verifyRelayEndToEnd,
                        preserveLiveCacheOnOffline: shouldDeferSoftOffline
                    )
                } else {
                    return
                }
                guard self.hostSwitchGeneration == generation, (allowWhileNetworkingSuspended || !self.isNetworkingSuspended) else { return }
                if !probe.isSelectedHostOnline && shouldDeferSoftOffline {
                    recordConnectionDiagnostic(
                        code: "soft-offline-pending",
                        detail: "Sync probe reported offline; rechecking before UI flip"
                    )
                    let confirmDelay = softOfflineConfirmDelaySeconds
                    if confirmDelay > 0 {
                        try? await Task.sleep(nanoseconds: UInt64(confirmDelay * 1_000_000_000))
                    }
                    guard !Task.isCancelled,
                          self.hostSwitchGeneration == generation,
                          !self.isNetworkingSuspended,
                          self.isDeviceNetworkReachable else {
                        return
                    }
                    if let kmpEngine {
                        probe = try await kmpEngine.probeHostReachability(
                            allowCrossHostFallback: allowCrossHostFallback,
                            verifyEndToEnd: false,
                            deferOfflineTransition: false
                        )
                    } else if let client {
                        probe = try await client.probeHostReachability(
                            timeoutInterval: min(syncTimeout, 10.0),
                            allowCrossHostFallback: allowCrossHostFallback,
                            verifyEndToEnd: false
                        )
                    } else {
                        return
                    }
                    guard self.hostSwitchGeneration == generation, (allowWhileNetworkingSuspended || !self.isNetworkingSuspended) else { return }
                    if probe.isSelectedHostOnline {
                        recordConnectionDiagnostic(
                            code: "soft-offline-absorbed",
                            detail: "Transient sync probe DISCONNECTED blip absorbed on recheck"
                        )
                    }
                }
                if probe.isSelectedHostOnline {
                    recordSwiftTransportLatencySample(
                        latencyMs: probe.latencyMs,
                        targetHostId: probe.activeRelayInstance?.uuid ?? activeHost.instanceId
                    )
                }
                applyRelayProbeMetadata(probe, allowCrossHostFallback: allowCrossHostFallback)
                didRefreshRelayList = true
            } catch is CancellationError {
                return
            } catch let authErr as AntigravityRPCError {
                guard self.hostSwitchGeneration == generation, (allowWhileNetworkingSuspended || !self.isNetworkingSuspended) else { return }
                if Self.isRelayDiscoveryFailure(authErr) {
                    recordConnectionDiagnostic(code: "relay-discovery-failed", detail: authErr.localizedDescription)
                    return
                }
                recordSwiftTransportFailureSample(error: authErr, targetHostId: activeHost.instanceId)
                if case .unauthorized = authErr {
                    isCloudReauthRequired = true
                    shouldClearCookiesOnNextCloudReauth = false
                    markBackendOffline(
                        error: authErr,
                        operationStartedAt: probeStartedAt,
                        expectedGeneration: generation
                    )
                    connectionStatusText = "Google Sign-In Expired"
                    return
                }
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(authErr) {
                    let isRelayAlreadyOnline = activeHost.channel == .cloudRelay
                        && isLiveBackendConnected
                        && activeHost.isOnline
                    if isRelayAlreadyOnline && syncFailureCount(for: activeHost.instanceId) == 0 {
                        _ = incrementSyncFailureCount(for: activeHost.instanceId)
                        recordConnectionDiagnostic(
                            code: "sync-unregistered-soft-defer",
                            detail: "Deferring offline flip on 1-shot INSTANCE_NOT_REGISTERED during sync"
                        )
                        if !isNetworkingSuspended {
                            scheduleBoundedTargetRecheck(
                                delaySeconds: 1.0,
                                generation: generation,
                                reason: "1-shot INSTANCE_NOT_REGISTERED soft defer"
                            )
                        }
                        return
                    }
                    markLocalHostOffline(
                        instanceUuid: activeHost.instanceId,
                        hostname: activeHost.hostname,
                        error: authErr,
                        operationStartedAt: probeStartedAt,
                        expectedGeneration: generation
                    )
                    return
                }
                if Self.isBackendOfflineError(authErr) {
                    // Avoid double-counting a single 5GA/transport blip across probe + sync in the same call.
                    recordConnectionDiagnostic(code: "probe-transient-error", detail: authErr.localizedDescription)
                    consecutiveSyncFailures += 1
                    let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                        channel: activeHost.channel,
                        error: authErr
                    )
                    if consecutiveSyncFailures >= threshold {
                        markLocalHostOffline(
                            instanceUuid: activeHost.instanceId,
                            hostname: activeHost.hostname,
                            error: authErr,
                            operationStartedAt: probeStartedAt,
                            expectedGeneration: generation
                        )
                    } else if !isNetworkingSuspended && connectionLifecyclePhase == .connecting && isLiveBackendConnected && activeHost.isOnline {
                        connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
                    }
                    return
                }
            } catch {
                guard self.hostSwitchGeneration == generation, (allowWhileNetworkingSuspended || !self.isNetworkingSuspended) else { return }
                recordSwiftTransportFailureSample(error: error, targetHostId: activeHost.instanceId)
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                    let isRelayAlreadyOnline = activeHost.channel == .cloudRelay
                        && isLiveBackendConnected
                        && activeHost.isOnline
                    if isRelayAlreadyOnline && syncFailureCount(for: activeHost.instanceId) == 0 {
                        _ = incrementSyncFailureCount(for: activeHost.instanceId)
                        recordConnectionDiagnostic(
                            code: "sync-unregistered-soft-defer",
                            detail: "Deferring offline flip on 1-shot INSTANCE_NOT_REGISTERED during sync"
                        )
                        if !isNetworkingSuspended {
                            scheduleBoundedTargetRecheck(
                                delaySeconds: 1.0,
                                generation: generation,
                                reason: "1-shot generic INSTANCE_NOT_REGISTERED soft defer"
                            )
                        }
                        return
                    }
                    markLocalHostOffline(
                        instanceUuid: activeHost.instanceId,
                        hostname: activeHost.hostname,
                        error: error,
                        operationStartedAt: probeStartedAt,
                        expectedGeneration: generation
                    )
                    return
                }
                if Self.isBackendOfflineError(error) {
                    // Avoid double-counting a single 5GA/transport blip across probe + sync in the same call.
                    recordConnectionDiagnostic(code: "probe-transient-error", detail: error.localizedDescription)
                    consecutiveSyncFailures += 1
                    let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                        channel: activeHost.channel,
                        error: error
                    )
                    if consecutiveSyncFailures >= threshold {
                        markLocalHostOffline(
                            instanceUuid: activeHost.instanceId,
                            hostname: activeHost.hostname,
                            error: error,
                            operationStartedAt: probeStartedAt,
                            expectedGeneration: generation
                        )
                    } else if connectionLifecyclePhase == .connecting && isLiveBackendConnected && activeHost.isOnline {
                        connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
                    }
                    return
                }
            }
        }

        let targetInstanceUuid: String?
        let includeLocal: Bool
        let includeCloud: Bool
        if isRelay {
            switch effectiveScope {
            case .localHost(let id, _):
                targetInstanceUuid = id
                includeLocal = true
                includeCloud = false
            case .antigravityCloud:
                targetInstanceUuid = nil
                includeLocal = false
                includeCloud = true
            case .allHosts:
                targetInstanceUuid = nil
                includeLocal = true
                includeCloud = true
            }
        } else {
            targetInstanceUuid = nil
            includeLocal = true
            includeCloud = true
        }

        let syncStartedAt = Date()
        do {
            let federated: (
                workspaces: [WorkspaceInfo],
                summaries: [CascadeSummary],
                cloudProjects: [ProjectWorkspace],
                cloudWarmingUp: Bool,
                availableRelayInstances: [RelayInstanceInfo],
                succeededInstanceUuids: Set<String>,
                authoritativeSummaryInstanceUuids: Set<String>,
                authoritativeWorkspaceInstanceUuids: Set<String>,
                cloudSucceeded: Bool,
                hasMoreCloudPages: Bool,
                backgroundSyncInstanceUuids: Set<String>,
                cloudSyncsInBackground: Bool
            )
            if let kmpEngine {
                let kmpSync = try await kmpEngine.refreshWorkspacesAndSummaries(
                    hostScope: effectiveScope,
                    skipRelayListRefresh: didRefreshRelayList
                )
                federated = (
                    workspaces: kmpSync.workspaces,
                    summaries: kmpSync.summaries,
                    cloudProjects: kmpSync.cloudProjects,
                    cloudWarmingUp: kmpSync.cloudWarmingUp,
                    availableRelayInstances: kmpSync.availableRelayInstances,
                    succeededInstanceUuids: Set(kmpSync.succeededInstanceUuids),
                    authoritativeSummaryInstanceUuids: Set(kmpSync.effectiveAuthoritativeSummaryInstanceUuids),
                    authoritativeWorkspaceInstanceUuids: Set(kmpSync.effectiveAuthoritativeWorkspaceInstanceUuids),
                    cloudSucceeded: kmpSync.cloudSucceeded,
                    hasMoreCloudPages: kmpSync.hasMoreCloudPages,
                    backgroundSyncInstanceUuids: Set(kmpSync.backgroundSyncInstanceUuids),
                    cloudSyncsInBackground: kmpSync.cloudSyncsInBackground
                )
            } else if let client {
                let raw = try await client.fetchFederatedWorkspacesAndSummaries(
                    timeoutInterval: syncTimeout,
                    lightweightPoll: useLightweight,
                    skipRelayListRefresh: didRefreshRelayList,
                    targetInstanceUuid: targetInstanceUuid,
                    includeLocal: includeLocal,
                    includeCloud: includeCloud
                )
                let hasMoreCloudPages: Bool
                if includeCloud && raw.cloudSucceeded {
                    hasMoreCloudPages = await client.hasMoreCloudPagesInLatestSync()
                } else {
                    hasMoreCloudPages = false
                }
                federated = (
                    workspaces: raw.workspaces,
                    summaries: raw.summaries,
                    cloudProjects: raw.cloudProjects,
                    cloudWarmingUp: raw.cloudWarmingUp,
                    availableRelayInstances: raw.availableRelayInstances,
                    succeededInstanceUuids: raw.succeededInstanceUuids,
                    authoritativeSummaryInstanceUuids: raw.authoritativeSummaryInstanceUuids,
                    authoritativeWorkspaceInstanceUuids: raw.succeededInstanceUuids,
                    cloudSucceeded: raw.cloudSucceeded,
                    hasMoreCloudPages: hasMoreCloudPages,
                    backgroundSyncInstanceUuids: [],
                    cloudSyncsInBackground: false
                )
            } else {
                return
            }
            guard self.hostSwitchGeneration == generation, (allowWhileNetworkingSuspended || !self.isNetworkingSuspended) else { return }

            if isRelay, let client {
                await recordDirectCloudNegativeCacheIfObserved(from: client)
            }

            if isRelay && !federated.availableRelayInstances.isEmpty {
                syncRelayInstancesToHosts(
                    federated.availableRelayInstances,
                    latencyMs: lastPingLatencyMs
                )
                await pruneOrphanedCloudRelayHostsIfAuthoritative(federated.availableRelayInstances)
            }

            if isRelay, case .localHost(let targetId, let targetName) = effectiveScope {
                let isTargetActiveHost = targetId.isEmpty ? targetName == activeHost.hostname : targetId == activeHost.instanceId
                if federated.succeededInstanceUuids.isEmpty {
                    let listReportsReachable = federated.availableRelayInstances.contains { inst in
                        (inst.uuid == targetId || (!targetName.isEmpty && inst.matchesRotatedFamily(as: targetName)))
                            && inst.status.isReachable
                    }
                    let targetMatchesActive = activeHost.instanceId == targetId
                    let targetWasOnline = targetMatchesActive
                        ? (isLiveBackendConnected && activeHost.isOnline)
                        : (hosts.first(where: { $0.instanceId == targetId })?.isOnline == true)
                    let nextFailures = incrementSyncFailureCount(for: targetId)
                    let baseThreshold = ConnectionPowerPolicy.offlineFailureThreshold(
                        channel: activeHost.channel,
                        error: AntigravityRPCError.httpError(
                            statusCode: 504,
                            body: "\(targetName) sync timed out"
                        )
                    )
                    let threshold = (activeHost.channel == .cloudRelay && isSummaryStreamHealthy)
                        ? max(baseThreshold, 3)
                        : baseThreshold
                    if (listReportsReachable || targetWasOnline) && nextFailures < threshold {
                        if !listReportsReachable && targetMatchesActive {
                            recordConnectionDiagnostic(
                                code: "sync-empty-local-soft-defer",
                                detail: "Deferring offline flip on empty local host sync (failures=\(nextFailures))"
                            )
                            if !isNetworkingSuspended {
                                scheduleBoundedTargetRecheck(
                                    delaySeconds: 1.0,
                                    generation: generation,
                                    reason: "empty local host sync soft defer"
                                )
                            }
                        }
                        return
                    }
                    if shouldRejectStaleOfflineTransition(
                        hostId: targetId,
                        hostname: targetName,
                        operationStartedAt: syncStartedAt
                    ) {
                        recordConnectionDiagnostic(
                            code: "stale-offline-rejected",
                            detail: "\(targetName) stale sync-local-host-offline ignored after newer online confirmation"
                        )
                        return
                    }
                    recordConnectionDiagnostic(
                        code: "sync-local-host-offline",
                        detail: "\(targetName) sync returned empty (listReachable=\(listReportsReachable), failures=\(nextFailures), matchesActive=\(targetMatchesActive))"
                    )
                    // P0-C Host Ownership: strictly isolate offline transition to `targetId` —
                    // NEVER mutate `activeHost`, flip `isLiveBackendConnected = false`, or stop healthy
                    // active-host streams when another peer host is active & online.
                    if let idx = hosts.firstIndex(where: { $0.instanceId == targetId }) {
                        hosts[idx].isOnline = false
                    }
                    availableRelayInstances = availableRelayInstances.map { inst in
                        inst.uuid == targetId ? inst.withStatus(.disconnected) : inst
                    }
                    if targetMatchesActive {
                        var offlineHost = activeHost
                        offlineHost.isOnline = false
                        activeHost = offlineHost
                        isLiveBackendConnected = false
                        connectionStatusText = "Offline · \(activeHost.hostname)"
                        connectionErrorText = "\(targetName) is currently offline."
                        let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                            attempt: reconnectAttemptCount,
                            isLowPowerMode: isLowPowerModeEnabled
                        )
                        connectionLifecyclePhase = .offlineBackoff(attempt: reconnectAttemptCount, nextRetrySeconds: nextDelay)
                        if !isNetworkingSuspended {
                            ensureOfflineRecoveryLoopRunning()
                        }
                    }
                    return
                }
                for succeededUuid in federated.succeededInstanceUuids {
                    resetSyncFailureCount(for: succeededUuid)
                }
                if isTargetActiveHost,
                   let liveUuid = federated.succeededInstanceUuids.first,
                   liveUuid != activeHost.instanceId,
                   let liveInst = federated.availableRelayInstances.first(where: { $0.uuid == liveUuid }),
                   liveInst.matchesRotatedFamily(as: targetName) {
                    let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
                    let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
                    let nextURL = URL(string: "\(originPrefix)/r/\(liveInst.uuid)") ?? activeHost.endpointURL
                    let refreshedHost = RemoteHostInstance(
                        instanceId: liveInst.uuid,
                        hostname: liveInst.name,
                        version: liveInst.version,
                        channel: .cloudRelay,
                        endpointURL: nextURL,
                        isOnline: true,
                        latencyMs: lastPingLatencyMs ?? activeHost.latencyMs
                    )
                    activeHost = refreshedHost
                    if let idx = hosts.firstIndex(where: { $0.instanceId == refreshedHost.instanceId }) {
                        hosts[idx] = refreshedHost
                    } else {
                        hosts.insert(refreshedHost, at: 0)
                    }
                    if case .localHost = selectedHostScope {
                        selectedHostScope = .localHost(id: refreshedHost.instanceId, name: refreshedHost.hostname)
                        persistSelectedHostScope()
                    }
                }
            } else if isRelay && federated.succeededInstanceUuids.isEmpty && !federated.cloudSucceeded {
                if effectiveScope != .antigravityCloud,
                   !federated.availableRelayInstances.isEmpty,
                   federated.availableRelayInstances.allSatisfy({ !$0.status.isReachable }) {
                    consecutiveSyncFailures += 1
                    let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                        channel: activeHost.channel,
                        error: AntigravityRPCError.httpError(statusCode: 504, body: "Sync timed out")
                    )
                    markBackendOffline(
                        error: AntigravityRPCError.httpError(
                            statusCode: 503,
                            body: "No reachable Antigravity Desktop instances online"
                        ),
                        preserveCloudOnline: isCloudOnline
                            && !isCloudReauthRequired
                            && consecutiveSyncFailures < threshold,
                        operationStartedAt: syncStartedAt,
                        expectedGeneration: generation
                    )
                }
                return
            }

            consecutiveSyncFailures = 0
            let syncCompletedAt = Date()
            lastBackendActivityAt = syncCompletedAt
            let syncElapsedMs = Int(max(1.0, syncCompletedAt.timeIntervalSince(syncStartedAt) * 1_000.0))
            if kmpEngine != nil {
                _ = await syncAdaptiveNetworkQualityFromKmp(targetHostId: targetInstanceUuid ?? activeHost.instanceId)
            } else {
                recordSwiftTransportLatencySample(
                    latencyMs: syncElapsedMs,
                    targetHostId: targetInstanceUuid ?? activeHost.instanceId
                )
            }
            cloudAgentWarmingUp = federated.cloudWarmingUp
            let streamBackedSatisfaction = isRelay && isSummaryStreamHealthy
            func isTargetedLocalSummarySatisfied(_ uuid: String) -> Bool {
                federated.authoritativeSummaryInstanceUuids.contains(uuid)
                    || federated.backgroundSyncInstanceUuids.contains(uuid)
                    || (streamBackedSatisfaction && federated.succeededInstanceUuids.contains(uuid))
            }
            let missingTargetedLocalSummaries: Bool = {
                guard isRelay && includeLocal else { return false }
                if let targetInstanceUuid {
                    let reachable = federated.availableRelayInstances.contains(where: { $0.uuid == targetInstanceUuid && $0.status.isReachable })
                        || federated.succeededInstanceUuids.contains(targetInstanceUuid)
                    return reachable && !isTargetedLocalSummarySatisfied(targetInstanceUuid)
                }
                return federated.succeededInstanceUuids.contains(where: { !isTargetedLocalSummarySatisfied($0) })
                    || federated.availableRelayInstances.contains(where: { $0.status.isReachable && !isTargetedLocalSummarySatisfied($0.uuid) })
            }()
            let cloudExpected = !includeLocal
                || !federated.cloudProjects.isEmpty
                || summaries.contains(where: { $0.isCloud })
            let missingCloudSummaries = isRelay && includeCloud && cloudExpected && !isCloudReauthRequired && !federated.cloudSucceeded && !federated.cloudSyncsInBackground && !federated.cloudWarmingUp
            let isIncomplete = missingTargetedLocalSummaries || missingCloudSummaries
            // A Cloud-only pass inside a wider scope says nothing about a Desktop host that has not answered.
            let skippedLocalHosts = effectiveScope == .antigravityCloud && selectedHostScope != .antigravityCloud
            hasIncompleteSummarySync = isIncomplete || (skippedLocalHosts && hasIncompleteSummarySync)
            if !isIncomplete {
                if effectiveScope == .antigravityCloud {
                    lastCloudActiveSyncAt = syncCompletedAt
                } else {
                    lastFullSyncAt = syncCompletedAt
                }
            }
            if isRelay && federated.cloudSucceeded {
                isCloudOnline = !isCloudReauthRequired
                if isCloudOnlyConnected {
                    connectionErrorText = nil
                    connectionStatusText = "Cloud Online · Local hosts offline"
                }
            }

            if kmpEngine == nil && isRelay && !didRefreshRelayList && federated.availableRelayInstances.isEmpty, let client {
                let latestInstances = await client.currentCachedRelayInstances()
                if !latestInstances.isEmpty {
                    syncRelayInstancesToHosts(latestInstances)
                }
            }

            var replacedLocalUuids = federated.succeededInstanceUuids
            if isRelay, case .localHost(let targetId, _) = effectiveScope, !federated.succeededInstanceUuids.isEmpty {
                replacedLocalUuids.insert(targetId)
            }
            var replacedLocalHostNames = Set<String>()
            for inst in federated.availableRelayInstances where replacedLocalUuids.contains(inst.uuid) {
                replacedLocalHostNames.insert(inst.name)
            }
            for h in hosts where replacedLocalUuids.contains(h.instanceId) {
                replacedLocalHostNames.insert(h.hostname)
            }
            if replacedLocalUuids.contains(activeHost.instanceId) {
                replacedLocalHostNames.insert(activeHost.hostname)
            }

            func isReplacedLocal(originUuid: String?, originHostName: String?) -> Bool {
                if let uuid = originUuid, !uuid.isEmpty {
                    return replacedLocalUuids.contains(uuid)
                }
                if let host = originHostName, !host.isEmpty {
                    return replacedLocalHostNames.contains(host)
                }
                return replacedLocalUuids.contains(activeHost.instanceId)
            }

            recordVerifiedSummaries(federated.authoritativeSummaryInstanceUuids, cloud: federated.cloudSucceeded)
            var authoritativeSummaryLocalUuids = federated.authoritativeSummaryInstanceUuids
            if isRelay, case .localHost(let targetId, _) = effectiveScope, !federated.authoritativeSummaryInstanceUuids.isEmpty {
                authoritativeSummaryLocalUuids.insert(targetId)
            }
            var authoritativeSummaryLocalHostNames = Set<String>()
            for inst in federated.availableRelayInstances where authoritativeSummaryLocalUuids.contains(inst.uuid) {
                authoritativeSummaryLocalHostNames.insert(inst.name)
            }
            for h in hosts where authoritativeSummaryLocalUuids.contains(h.instanceId) {
                authoritativeSummaryLocalHostNames.insert(h.hostname)
            }
            if authoritativeSummaryLocalUuids.contains(activeHost.instanceId) {
                authoritativeSummaryLocalHostNames.insert(activeHost.hostname)
            }

            func isAuthoritativeReplacedLocal(originUuid: String?, originHostName: String?) -> Bool {
                if let uuid = originUuid, !uuid.isEmpty {
                    return authoritativeSummaryLocalUuids.contains(uuid)
                }
                if let host = originHostName, !host.isEmpty {
                    return authoritativeSummaryLocalHostNames.contains(host)
                }
                return authoritativeSummaryLocalUuids.contains(activeHost.instanceId)
            }

            var authoritativeWorkspaceLocalUuids = federated.authoritativeWorkspaceInstanceUuids
            if isRelay, case .localHost(let targetId, _) = effectiveScope, !federated.authoritativeWorkspaceInstanceUuids.isEmpty {
                authoritativeWorkspaceLocalUuids.insert(targetId)
            }
            var authoritativeWorkspaceLocalHostNames = Set<String>()
            for inst in federated.availableRelayInstances where authoritativeWorkspaceLocalUuids.contains(inst.uuid) {
                authoritativeWorkspaceLocalHostNames.insert(inst.name)
            }
            for h in hosts where authoritativeWorkspaceLocalUuids.contains(h.instanceId) {
                authoritativeWorkspaceLocalHostNames.insert(h.hostname)
            }
            if authoritativeWorkspaceLocalUuids.contains(activeHost.instanceId) {
                authoritativeWorkspaceLocalHostNames.insert(activeHost.hostname)
            }

            func isAuthoritativeWorkspaceReplacedLocal(originUuid: String?, originHostName: String?) -> Bool {
                if let uuid = originUuid, !uuid.isEmpty {
                    return authoritativeWorkspaceLocalUuids.contains(uuid)
                }
                if let host = originHostName, !host.isEmpty {
                    return authoritativeWorkspaceLocalHostNames.contains(host)
                }
                return authoritativeWorkspaceLocalUuids.contains(activeHost.instanceId)
            }

            let remoteSummaries = federated.summaries
            if isRelay {
                let incomingWsKeys = Set(federated.workspaces.map { ws in
                    "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? "local"))|\(ws.workspaceUri)"
                })
                var keptWorkspaces = workspaces.filter { ws in
                    let key = "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? "local"))|\(ws.workspaceUri)"
                    if incomingWsKeys.contains(key) { return false }
                    if ws.isCloud {
                        return !federated.cloudSucceeded
                    }
                    return !isAuthoritativeWorkspaceReplacedLocal(originUuid: ws.originInstanceUuid, originHostName: ws.originHostName)
                }
                keptWorkspaces.append(contentsOf: federated.workspaces)
                if workspaces != keptWorkspaces {
                    workspaces = keptWorkspaces
                }
            } else if !federated.workspaces.isEmpty {
                if workspaces != federated.workspaces {
                    workspaces = federated.workspaces
                }
            }

            var activeHostResponded = !isRelay || federated.succeededInstanceUuids.contains(activeHost.instanceId)
            if !activeHostResponded && isRelay && effectiveScope == .allHosts,
               let onlinePeerUuid = federated.succeededInstanceUuids.first,
               let onlinePeerInst = availableRelayInstances.first(where: { $0.uuid == onlinePeerUuid && $0.status.isReachable }) {
                // Promote activeHost to the responding online peer in All Hosts mode rather than
                // falsely marking the offline previous activeHost back to online.
                syncRelayInstancesToHosts(
                    availableRelayInstances,
                    latencyMs: lastPingLatencyMs,
                    preferredActiveInstance: onlinePeerInst,
                    persistKeychainIfChanged: false
                )
                activeHostResponded = true
            }
            if activeHostResponded && !isNetworkingSuspended {
                if hasPairedBackend && (!isLiveBackendConnected || !activeHost.isOnline) {
                    markBackendReconnected()
                } else if isLiveBackendConnected && activeHost.isOnline {
                    connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
                    if case .localHost = effectiveScope {
                        let latencySuffix = lastPingLatencyMs.map { " · \($0)ms" } ?? ""
                        connectionStatusText = "Connected · \(activeHost.hostname)\(latencySuffix)"
                    }
                    if userDisplayName == nil {
                        // The read after connecting can fail. As on Android, each sync that reaches the
                        // host asks again while the name is missing.
                        Task { [weak self] in
                            await self?.refreshUserProfile()
                        }
                    }
                }
            }

            let existingById = Dictionary(
                summaries.map { ($0.cascadeId, $0) },
                uniquingKeysWith: { lhs, rhs in rhs.updatedAt >= lhs.updatedAt ? rhs : lhs }
            )
            let hadPriorSummaries = !existingById.isEmpty
            var pendingNotificationTransitions: [(previous: CascadeSummary?, updated: CascadeSummary)] = []
            var shouldResyncActiveCascade = false
            let now = Date()
            var matchedExistingIds = Set<String>()
            var foregroundViewedToSync: [CascadeSummary] = []

            var mergedList: [CascadeSummary] = remoteSummaries.map { remote in
                var copy = remote
                let matchedExisting = existingById[remote.cascadeId]
                    ?? (remote.isCloud
                        ? summaries.first(where: {
                            $0.isCloud && AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, remote.cascadeId)
                        })
                        : nil)
                if let existing = matchedExisting {
                    matchedExistingIds.insert(existing.cascadeId)
                    copy.keepTime(of: existing)
                    if remote.isCloud {
                        let canonicalId = AntigravityCloudDetector.preferCanonicalCascadeId(
                            existingId: existing.cascadeId,
                            incomingId: remote.cascadeId
                        )
                        copy.cascadeId = canonicalId
                        if existing.cascadeId != canonicalId && activeCascadeId == existing.cascadeId {
                            activeCascadeId = canonicalId
                            if case .cascadeChat = activeRoute {
                                activeRoute = .cascadeChat(canonicalId)
                            }
                            if let cachedSteps = stepsByCascadeId.removeValue(forKey: existing.cascadeId),
                               stepsByCascadeId[canonicalId] == nil {
                                stepsByCascadeId[canonicalId] = cachedSteps
                            }
                        }
                    }
                    let hasNewActivity = remote.stepCount > existing.stepCount
                        || remote.isLater(than: existing)
                    if existing.hasResolvedTitle && !copy.hasResolvedTitle {
                        copy.title = existing.title
                        copy.hasResolvedTitle = true
                    } else if copy.hasResolvedTitle {
                        hydratingCascadeIds.remove(copy.cascadeId)
                        settledEmptyTitleCascadeIds.remove(copy.cascadeId)
                    }
                    let existingWasMisclassifiedLocal = Self.isMisclassifiedLocalSummary(existing, comparedTo: remote)
                    if existing.isCloud && !copy.isCloud && !existingWasMisclassifiedLocal {
                        copy.isCloud = true
                        copy.originHostName = "Antigravity"
                    }
                    copy.isPinned = resolveMergedPinState(
                        cascadeId: copy.cascadeId,
                        existingPinned: existing.isPinned,
                        incoming: remote,
                        now: now
                    )
                    copy.isArchived = resolveMergedArchiveState(
                        cascadeId: copy.cascadeId,
                        existingArchived: existing.isArchived,
                        incoming: remote,
                        now: now
                    )
                    copy.permissionPreset = resolveMergedPermissionPreset(
                        existingPreset: existing.permissionPreset,
                        incoming: remote
                    )
                    copy.hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || remote.hasAuthoritativeAnnotations
                    copy.stepCount = max(existing.stepCount, remote.stepCount)
                    copy.currentStepIndex = max(1, copy.stepCount)
                    copy.totalSteps = max(1, copy.stepCount)
                    copy.cloudProjectId = existingWasMisclassifiedLocal
                        ? nil
                        : (AntigravityCloudDetector.nonSentinelCloudProjectId(remote.cloudProjectId)
                            ?? AntigravityCloudDetector.nonSentinelCloudProjectId(existing.cloudProjectId))
                    copy.localProjectId = copy.isCloud ? nil : (remote.localProjectId ?? existing.localProjectId)
                    let activeGuard = resolveActiveConfirmedReadGuard(
                        cascadeId: copy.cascadeId,
                        incoming: remote,
                        now: now
                    )
                    let rawLatestViewed: Date? = remote.hasAuthoritativeAnnotations
                        ? remote.lastUserViewTime
                        : [existing.lastUserViewTime, remote.lastUserViewTime].compactMap { $0 }.max()
                    copy.lastUserViewTime = activeGuard.map { guardRec in
                        max(rawLatestViewed ?? .distantPast, guardRec.confirmedViewedAt)
                    } ?? rawLatestViewed
                    if copy.originInstanceUuid == nil {
                        copy.originInstanceUuid = existing.originInstanceUuid
                        copy.originHostName = copy.originHostName ?? existing.originHostName
                    }
                    let stepCountAdvanced = copy.stepCount > existing.stepCount
                    let timestampAdvanced = remote.isLater(than: existing)
                    applyApprovalPreservingSummaryMerge(
                        existing: existing,
                        merged: &copy,
                        incoming: remote,
                        stepCountAdvanced: stepCountAdvanced,
                        timestampAdvanced: timestampAdvanced,
                        fromAuthoritativeKmp: kmpEngine != nil
                    )
                    applyActivityStatePreservingMerge(
                        existing: existing,
                        merged: &copy,
                        incoming: remote
                    )
                    if let optimisticExpiry = optimisticActiveUntilByCascadeId[copy.cascadeId],
                       optimisticExpiry > now,
                       copy.status != .waiting && copy.status != .blocked && copy.status != .error {
                        copy.status = .inProgress
                    }
                    let settledFromRunning = existing.isEffectivelyRunning
                        && !copy.isEffectivelyRunning
                        && copy.status != .cancelled
                    let isForegroundViewing = activeRoute == .cascadeChat(copy.cascadeId)
                        || (activeRoute == .cascadeChat(activeCascadeId) && AntigravityCloudDetector.matchesCascadeIdentifier(copy.cascadeId, activeCascadeId))
                    if isForegroundViewing && !copy.isEffectivelyRunning && copy.status != .waiting && copy.status != .blocked {
                        copy.isUnread = false
                        if hasNewActivity || remote.isUnread || existing.isEffectivelyRunning || isServerViewBehind(remote) {
                            let viewedStamp = max(now, copy.updatedAt)
                            locallyViewedAtByCascadeId[copy.cascadeId] = viewedStamp
                            foregroundViewedToSync.append(copy)
                        }
                    } else if copy.isArchived {
                        copy.isUnread = false
                    } else if copy.isEffectivelyRunning {
                        copy.isUnread = false
                    } else if copy.status == .waiting || copy.status == .blocked {
                        copy.isUnread = true
                    } else if remote.hasAuthoritativeAnnotations {
                        if remote.isUnread {
                            copy.isUnread = true
                            locallyViewedAtByCascadeId.removeValue(forKey: copy.cascadeId)
                        } else if hasNewActivity || settledFromRunning {
                            let nextUnread = resolveUnreadForNewSummaryActivity(
                                existing: existing,
                                merged: copy,
                                incoming: remote,
                                stepCountAdvanced: stepCountAdvanced
                            )
                            copy.isUnread = nextUnread
                            if nextUnread {
                                locallyViewedAtByCascadeId.removeValue(forKey: copy.cascadeId)
                            }
                        } else {
                            copy.isUnread = false
                        }
                    } else if hasNewActivity || settledFromRunning {
                        let nextUnread = resolveUnreadForNewSummaryActivity(
                            existing: existing,
                            merged: copy,
                            incoming: remote,
                            stepCountAdvanced: stepCountAdvanced
                        )
                        copy.isUnread = nextUnread
                        if nextUnread {
                            locallyViewedAtByCascadeId.removeValue(forKey: copy.cascadeId)
                        }
                    } else if remote.lastUserViewTime == nil && existing.isUnread {
                        copy.isUnread = true
                    }
                    copy = approvalSyncCoordinator.projectSummaryWithTrackedApprovals(
                        copy,
                        hostId: copy.originInstanceUuid ?? (copy.isCloud ? "cloud" : activeHost.instanceId)
                    )
                    if copy.status == .waiting || copy.status == .blocked {
                        copy.pendingInteractionTitle = copy.pendingInteractionTitle
                            ?? remote.pendingInteractionTitle
                            ?? existing.pendingInteractionTitle
                    } else {
                        copy.pendingInteractionTitle = nil
                    }
                    if copy.cascadeId == activeCascadeId && (
                        hasNewActivity
                            || remote.status != existing.status
                            || copy.status == .inProgress
                            || copy.status == .pending
                    ) {
                        shouldResyncActiveCascade = true
                    }
                } else if copy.cascadeId == activeCascadeId {
                    shouldResyncActiveCascade = true
                }
                if let existing = matchedExisting {
                    if existing.status != copy.status {
                        pendingNotificationTransitions.append((previous: existing, updated: copy))
                    }
                } else if hadPriorSummaries && (copy.status == .waiting || copy.status == .blocked) {
                    pendingNotificationTransitions.append((previous: nil, updated: copy))
                }
                if !remote.hasAuthoritativeAnnotations,
                   let viewedAt = locallyViewedAtByCascadeId[copy.cascadeId],
                   copy.updatedAt <= viewedAt {
                    copy.isUnread = false
                } else if remote.hasAuthoritativeAnnotations && remote.isUnread {
                    locallyViewedAtByCascadeId.removeValue(forKey: copy.cascadeId)
                }
                let finalGuard = resolveActiveConfirmedReadGuard(
                    cascadeId: copy.cascadeId,
                    incoming: remote,
                    now: now
                )
                if let finalGuard {
                    copy.lastUserViewTime = max(copy.lastUserViewTime ?? .distantPast, finalGuard.confirmedViewedAt)
                }
                copy.isUnread = resolveMergedUnreadState(
                    cascadeId: copy.cascadeId,
                    fallbackUnread: copy.isUnread,
                    incoming: remote,
                    now: now,
                    activeGuard: finalGuard
                )
                if !copy.isUnread {
                    copy.isMarkedAsUnread = false
                } else if !remote.hasAuthoritativeAnnotations, let existing = matchedExisting {
                    copy.isMarkedAsUnread = existing.isMarkedAsUnread || remote.isMarkedAsUnread
                }
                if copy.isUnread != remote.isUnread
                    || copy.status != remote.status
                    || copy.stepCount != remote.stepCount {
                    copy.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                        status: copy.status,
                        stepCount: copy.stepCount,
                        isUnread: copy.isUnread
                    )
                }
                return copy
            }

            let remoteIds = Set(mergedList.map(\.cascadeId))
            // Only preserve older cached Cloud summaries beyond the returned page boundary when
            // `ListConversations` actually has a non-empty `nextPageToken` (`hasMoreCloudPages`).
            // Otherwise, deleted Cloud conversations/automations would linger in cache indefinitely.
            let oldestReturnedCloudDate = (federated.cloudSucceeded && federated.hasMoreCloudPages)
                ? Self.oldestCloudDate(in: mergedList)
                : nil

            // Preserve in-flight optimistic iOS sessions (`cas-*`) AND recently created/migrated/active
            // conversations not yet indexed by `GetAllCascadeTrajectories` (e.g. brand-new Cloud chats).
            let refreshNow = Date()
            var preservedIds = Set<String>()
            for local in summaries where !remoteIds.contains(local.cascadeId)
                && !matchedExistingIds.contains(local.cascadeId)
                && (hasPairedBackend || isLiveBackendConnected)
                && shouldPreserveLocalSummaryDuringRefresh(local, now: refreshNow) {
                preservedIds.insert(local.cascadeId)
                mergedList.insert(local, at: 0)
            }
            for cid in remoteIds.union(matchedExistingIds) {
                recentlyCreatedCascadeExpiryById.removeValue(forKey: cid)
            }

            // Scoped and partial syncs only replace the hosts/cloud partition that returned an authoritative
            // snapshot; cached/streamed conversations from other hosts or partial syncs stay intact.
            for existing in summaries where !remoteIds.contains(existing.cascadeId)
                && !matchedExistingIds.contains(existing.cascadeId)
                && !preservedIds.contains(existing.cascadeId)
                && !existing.cascadeId.hasPrefix("cas-")
                && !Self.esddFixtureCascadeIds.contains(existing.cascadeId) {
                if existing.isCloud {
                    if isRelay {
                        if !federated.cloudSucceeded {
                            mergedList.append(existing)
                        } else if let oldestReturnedCloudDate, existing.updatedAt <= oldestReturnedCloudDate {
                            mergedList.append(existing.withoutLostRun())
                        }
                    }
                } else if !isAuthoritativeReplacedLocal(
                    originUuid: existing.originInstanceUuid,
                    originHostName: existing.originHostName
                ) {
                    mergedList.append(existing)
                }
            }

            if hasPairedBackend || isLiveBackendConnected {
                let effectiveCloudProjects: [ProjectWorkspace] = {
                    if !federated.cloudProjects.isEmpty {
                        return federated.cloudProjects
                    }
                    return projects.filter { $0.runtime == .cloud && $0.cloudProjectId != nil }
                }()
                let currentWorkspaces = workspaces
                let currentProjects = projects
                let currentSummaries = summaries
                let currentHostName = activeHost.hostname
                let rawMerged = mergedList

                let reconciled: (projects: [ProjectWorkspace], summaries: [CascadeSummary], projectsChanged: Bool, summariesChanged: Bool)
                if !isVerificationMode && rawMerged.count > 12 {
                    reconciled = await Task.detached(priority: .utility) {
                        var sorted = rawMerged
                        sorted.sort { lhs, rhs in
                            if lhs.updatedAt != rhs.updatedAt {
                                return lhs.updatedAt > rhs.updatedAt
                            }
                            return lhs.cascadeId < rhs.cascadeId
                        }
                        let nextProjects = AntigravitySessionStore.reconcileLiveProjects(
                            workspaces: currentWorkspaces,
                            summaries: &sorted,
                            existingProjects: currentProjects,
                            hostName: currentHostName,
                            cloudProjects: effectiveCloudProjects
                        )
                        return (
                            nextProjects,
                            sorted,
                            nextProjects != currentProjects,
                            sorted != currentSummaries
                        )
                    }.value
                    guard generation == hostSwitchGeneration else { return }
                } else {
                    var sorted = rawMerged
                    sorted.sort { lhs, rhs in
                        if lhs.updatedAt != rhs.updatedAt {
                            return lhs.updatedAt > rhs.updatedAt
                        }
                        return lhs.cascadeId < rhs.cascadeId
                    }
                    let nextProjects = Self.reconcileLiveProjects(
                        workspaces: currentWorkspaces,
                        summaries: &sorted,
                        existingProjects: currentProjects,
                        hostName: currentHostName,
                        cloudProjects: effectiveCloudProjects
                    )
                    reconciled = (
                        nextProjects,
                        sorted,
                        nextProjects != currentProjects,
                        sorted != currentSummaries
                    )
                }

                if reconciled.projectsChanged {
                    projects = reconciled.projects
                }
                if reconciled.summariesChanged {
                    summaries = reconciled.summaries
                }
                if !pendingNotificationTransitions.isEmpty {
                    processSummaryNotificationTransitions(pendingNotificationTransitions)
                }
                for viewedSummary in foregroundViewedToSync {
                    syncViewedReadStateToBackend(cascadeId: viewedSummary.cascadeId, summary: viewedSummary)
                }
                if reconciled.projectsChanged {
                    reconcileSelectedProjectForCurrentHostScope()
                }
                if !isNetworkingSuspended && shouldResyncActiveCascade && !activeCascadeId.isEmpty {
                    syncStepsForCascade(
                        activeCascadeId,
                        pollUntilIdle: activeRoute == .cascadeChat(activeCascadeId)
                    )
                }
            } else {
                mergedList.sort { lhs, rhs in
                    if lhs.updatedAt != rhs.updatedAt {
                        return lhs.updatedAt > rhs.updatedAt
                    }
                    return lhs.cascadeId < rhs.cascadeId
                }
                var knownIds = Set(projects.map(\.id))
                for ws in workspaces where !knownIds.contains(ws.displayName) {
                    knownIds.insert(ws.displayName)
                    let isCloud = ws.isCloud || AntigravityCloudDetector.isCloudWorkspaceURI(ws.workspaceUri)
                    projects.insert(
                        ProjectWorkspace(
                            id: ws.displayName,
                            name: ws.displayName,
                            pathDisplay: ws.workspaceUri.replacingOccurrences(of: "file://", with: ""),
                            workspaceUri: ws.workspaceUri,
                            runtime: isCloud ? .cloud : .macBookPro,
                            hostName: isCloud ? "Cloud" : activeHost.hostname,
                            activeBranch: ws.activeBranch,
                            worktrees: ws.worktrees.isEmpty ? [ws.activeBranch] : ws.worktrees,
                            isExpandedInHome: true
                        ),
                        at: 0
                    )
                }
                for remote in mergedList {
                    if let idx = summaries.firstIndex(where: { $0.cascadeId == remote.cascadeId }) {
                        summaries[idx] = remote
                    } else {
                        summaries.append(remote)
                    }
                }
            }
            var refreshedHostKeys = Set<String>()
            if isRelay {
                for uuid in replacedLocalUuids where !uuid.isEmpty && uuid != "unpaired" {
                    refreshedHostKeys.insert("host:\(uuid)")
                }
                if federated.cloudSucceeded {
                    refreshedHostKeys.insert("cloud")
                }
            } else {
                refreshedHostKeys.insert(
                    Self.projectionHostKey(
                        isCloud: false,
                        instanceId: activeHost.instanceId,
                        hostname: activeHost.hostname,
                        fallbackHostId: activeHost.instanceId,
                        fallbackHostName: activeHost.hostname
                    )
                )
                if federated.cloudSucceeded {
                    refreshedHostKeys.insert("cloud")
                }
            }
            if !refreshedHostKeys.isEmpty {
                await persistHostProjections(refreshedHostKeys: refreshedHostKeys)
            }
            if !isNetworkingSuspended {
                invalidatePreloadCooldowns(forHostKeys: refreshedHostKeys)
                scheduleConversationPreload()
            }
        } catch {
            guard self.hostSwitchGeneration == generation else { return }
            recordSwiftTransportFailureSample(error: error, targetHostId: targetInstanceUuid ?? activeHost.instanceId)
            if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                if case .localHost(let targetId, let targetName) = effectiveScope {
                    markLocalHostOffline(
                        instanceUuid: targetId,
                        hostname: targetName,
                        error: error,
                        operationStartedAt: syncStartedAt,
                        expectedGeneration: generation
                    )
                } else {
                    markLocalHostOffline(
                        instanceUuid: activeHost.instanceId,
                        hostname: activeHost.hostname,
                        error: error,
                        operationStartedAt: syncStartedAt,
                        expectedGeneration: generation
                    )
                }
            } else if Self.isBackendOfflineError(error) {
                consecutiveSyncFailures += 1
                let failureThreshold = ConnectionPowerPolicy.offlineFailureThreshold(
                    channel: activeHost.channel,
                    error: error
                )
                if consecutiveSyncFailures >= failureThreshold {
                    let isLocalHostScope: Bool = {
                        if case .localHost = effectiveScope { return true }
                        return false
                    }()
                    if isRelay && isLocalHostScope, case .localHost(let targetId, let targetName) = effectiveScope {
                        markLocalHostOffline(
                            instanceUuid: targetId,
                            hostname: targetName,
                            error: error,
                            operationStartedAt: syncStartedAt,
                            expectedGeneration: generation
                        )
                    } else {
                        let isAllUnreachable: Bool = {
                            if case let AntigravityRPCError.httpError(code, body) = error,
                               code == 503 && body.localizedCaseInsensitiveContains("no reachable") {
                                return true
                            }
                            return false
                        }()
                        markBackendOffline(
                            error: error,
                            preservePeerOnlineStates: isRelay && isLocalHostScope,
                            preserveCloudOnline: isRelay
                                && effectiveScope != .antigravityCloud
                                && isCloudOnline
                                && !isCloudReauthRequired
                                && !isAllUnreachable,
                            operationStartedAt: syncStartedAt,
                            expectedGeneration: generation
                        )
                    }
                }
            }
            return
        }

        if !isNetworkingSuspended && isLiveBackendConnected && self.hostSwitchGeneration == generation {
            if includeAutomations {
                await refreshAutomations(silent: true)
            } else if !automations.isEmpty {
                automations = Self.reconcileAutomations(automations, with: summaries)
            }
        }
    }

    // MARK: - Automations Actions (`UE06` — Native Antigravity 2.0 Sidecars)

    /// `what` continues "Couldn’t …". Without it a read of the list failed: that asks several computers, so it isn't
    /// certain which one it was, and none is named.
    private func automationFailureMessage(_ error: Error, couldnt what: String?, originUuid: String?) -> String {
        let why = failureSentence(
            error,
            capability: .sidecarAutomations,
            computer: what == nil ? nil : automationComputerName(originInstanceUuid: originUuid),
            instanceUuid: originUuid
        )
        let shown: String
        if case AntigravityRPCError.httpError = error { shown = String(why.prefix(160)) } else { shown = why }
        guard let what else { return shown }
        return PocketIonComputerFailureWords.couldnt(what, error, why: shown, language: appearancePreferences.language)
    }

    internal static func isAutomationCancellationError(_ error: Error) -> Bool {
        if error is CancellationError {
            return true
        }
        if let urlErr = error as? URLError, urlErr.code == .cancelled {
            return true
        }
        let nsErr = error as NSError
        if nsErr.domain == NSURLErrorDomain && nsErr.code == NSURLErrorCancelled {
            return true
        }
        return false
    }

    /// Marks an error about an automation that does not exist yet, so it is not taken for a failed read.
    private static let newAutomationErrorId = "new-automation"

    /// Why the last action on this automation failed.
    public func automationActionError(for automationId: String) -> String? {
        automationsErrorAutomationId == automationId ? automationsErrorText : nil
    }

    /// `what` continues "Couldn’t …", and `originUuid` is the place that was asked: the automation's own, or the cloud.
    /// Its line is where the automation is, so what somebody did with one is felt here.
    internal func recordAutomationError(
        _ error: Error,
        silent: Bool = false,
        automationId: String? = nil,
        couldnt what: String? = nil,
        originUuid: String? = nil
    ) {
        if Self.isAutomationCancellationError(error) {
            return
        }
        defer { if automationId != nil, !silent { feelRefused(by: originUuid) } }
        let message = automationFailureMessage(error, couldnt: what, originUuid: originUuid)
        if recordExpiredSignIn(error) {
            isAutomationsAuthExpired = true
            automationsErrorText = message
            automationsErrorAutomationId = automationId
            return
        }
        if !silent || automations.isEmpty {
            automationsErrorText = message
            automationsErrorAutomationId = automationId
        }
    }

    /// Makes the app ask for a new sign-in when `error` says that the current one expired.
    @discardableResult
    internal func recordExpiredSignIn(_ error: Error) -> Bool {
        guard case AntigravityRPCError.unauthorized = error else { return false }
        let isRelay = activeHost.channel == .cloudRelay
        if isRelay {
            isCloudReauthRequired = true
            shouldClearCookiesOnNextCloudReauth = false
            markBackendOffline(error: error)
        } else {
            signInRefusedHostId = activeHost.instanceId
        }
        connectionStatusText = isRelay ? "Google Sign-In Expired" : "Offline · \(activeHost.hostname) (Auth Expired)"
        return true
    }

    /// The oldest Cloud conversation of a page. One without a time says nothing about how far the page goes back.
    internal static func oldestCloudDate(in summaries: [CascadeSummary]) -> Date? {
        summaries.filter { $0.isCloud && $0.updatedAt.timeIntervalSince1970 > 0 }.map(\.updatedAt).min()
    }

    /// Reconciles live Cascade summary state (`running`, `waiting`, `error`, `done`) onto Automations
    /// whose latest `GetSidecarEvents` payload references a `lastRunCascadeId`.
    public static func reconcileAutomations(
        _ items: [AutomationItem],
        with summaries: [CascadeSummary]
    ) -> [AutomationItem] {
        guard !items.isEmpty, !summaries.isEmpty else { return items }
        var byCascadeId: [String: CascadeSummary] = [:]
        for summary in summaries {
            byCascadeId[summary.cascadeId] = summary
        }
        return items.map { raw in
            var copy = raw
            guard let cid = copy.lastRunCascadeId, let summary = byCascadeId[cid] else {
                return copy
            }
            switch summary.status {
            case .inProgress, .pending:
                copy.isRunningNow = true
                copy.needsReview = false
                copy.lastRunText = "Running"
                copy.lastRunAt = summary.updatedAt
            case .waiting, .blocked:
                copy.isRunningNow = false
                copy.needsReview = true
                copy.lastRunText = "Needs review"
                copy.lastRunAt = summary.updatedAt
            case .error:
                copy.isRunningNow = false
                copy.needsReview = true
                let lower = copy.lastRunText.lowercased()
                if !lower.hasPrefix("failed") && !lower.hasPrefix("error") {
                    copy.lastRunText = "Failed"
                    copy.lastRunAt = summary.updatedAt
                }
            case .done:
                copy.isRunningNow = false
                if copy.lastRunText.lowercased().hasPrefix("running") {
                    copy.lastRunText = "Succeeded"
                    copy.lastRunAt = summary.updatedAt
                }
            case .unspecified, .cancelled:
                copy.isRunningNow = false
            }
            return copy
        }
    }

    internal func preferredLocalAutomationProjectSlug() -> String {
        let activeUuid = activeLocalOriginInstanceUuid
        let activeName = activeHost.hostname
        if let selected = selectedProject,
           selected.runtime != .cloud,
           !selected.isNoProject,
           Self.localProjectMatchesHost(selected, targetInstanceUuid: activeUuid, targetHostName: activeName) {
            return selected.name
        }
        if let activeHostLocal = projects.first(where: {
            !$0.isNoProject && Self.localProjectMatchesHost($0, targetInstanceUuid: activeUuid, targetHostName: activeName)
        }) {
            return activeHostLocal.name
        }
        if let firstLocal = projects.first(where: { $0.runtime != .cloud && !$0.isNoProject }) {
            return firstLocal.name
        }
        if hasPairedBackend || isLiveBackendConnected {
            return "This Computer"
        }
        return selectedProject?.id ?? (isVerificationMode ? "ledger-svc" : "")
    }

    /// Refreshes native Antigravity 2.0 Automations via KMP `listAutomations` (or Swift `rpcClient` fallback
    /// ONLY when KMP does not support native automations), querying Cloud Direct `ListTriggers` plus
    /// local `GetSidecars` + `GetSidecarEvents` across online hosts.
    public func refreshAutomations(silent: Bool = false, isScreenVisible: Bool? = nil) async {
        await readAutomations(silent: silent, isScreenVisible: isScreenVisible)
    }

    /// - Parameter onFailureBesideList: for a list that was pulled. It got nothing new, and the rows it has stay without a
    ///   banner. The page itself still says that the sign-in has expired, and why it is empty.
    private func readAutomations(
        silent: Bool,
        isScreenVisible: Bool?,
        onFailureBesideList: (() -> Void)? = nil
    ) async {
        if isVerificationMode && !isLiveBackendConnected {
            return
        }
        guard !isNetworkingSuspended, isDeviceNetworkReachable else {
            return
        }
        guard (kmpEngine != nil || rpcClient != nil), (hasPairedBackend || isLiveBackendConnected) else {
            onFailureBesideList?()
            return
        }
        let includeAllOnlineHosts: Bool = {
            if case .localHost = selectedHostScope { return false }
            return true
        }()
        let scopedTargetInstanceUuid: String? = {
            if case .localHost(let id, _) = selectedHostScope {
                let trimmed = id.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty && trimmed != "unpaired" && trimmed != "auto" {
                    return trimmed
                }
            }
            return nil
        }()
        let targetForShedding = scopedTargetInstanceUuid ?? activeLocalOriginInstanceUuid
        let effectiveScreenVisible: Bool = isScreenVisible ?? {
            if selectedTab == .automations { return true }
            if case .automationDetail = activeRoute { return true }
            return false
        }()
        if silent && shouldShedAuxiliaryMetadata(
            forTarget: targetForShedding,
            isScreenVisible: effectiveScreenVisible
        ) {
            return
        }
        if !silent {
            if !isAutomationsAuthExpired {
                automationsErrorText = nil
            }
            activeAutomationsLoadCount += 1
            isLoadingAutomations = true
        }
        defer {
            if !silent {
                activeAutomationsLoadCount = max(0, activeAutomationsLoadCount - 1)
                isLoadingAutomations = (activeAutomationsLoadCount > 0)
            }
        }
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let readGeneration = automationsReadGeneration
        do {
            async let automationsTask = Self.requestAutomations(
                engine: engineRef,
                client: clientRef,
                includeAllOnlineLocalHosts: includeAllOnlineHosts,
                targetInstanceUuid: scopedTargetInstanceUuid,
                isUserWaiting: !silent
            )
            async let optionsTask: CloudTriggerAuthState? = {
                if let engineRef {
                    return await Self.fetchKmpCloudTriggerAuthStateBestEffort(engine: engineRef)
                }
                if let clientRef {
                    return await Self.fetchClientCloudTriggerAuthStateBestEffort(client: clientRef)
                }
                return nil
            }()

            guard let result = try await automationsTask else {
                onFailureBesideList?()
                return
            }
            guard readGeneration == automationsReadGeneration else {
                return
            }
            // Commit automations and clear the loading spinner immediately once the list arrives,
            // so a slow `ListTriggerOptions` probe never holds the Automations UI hostage.
            let reconciled = Self.reconcileAutomations(
                result.list.itemsKeepingUnavailable(from: automations),
                with: summaries
            )
            let lostComputers = Set(automations.map { automationComputerId($0.originInstanceUuid) })
                .subtracting(reconciled.map { automationComputerId($0.originInstanceUuid) })
            automations = reconciled
            forgetNamedAutomationReads(of: lostComputers)
            automationSetupIssue = automationSetupIssue?.stillOpen(in: reconciled)
            if unavailableAutomationHosts != result.list.unavailableHosts {
                unavailableAutomationHosts = result.list.unavailableHosts
                isUnavailableAutomationsNoticeDismissed = false
            }
            automationsErrorText = nil
            didLastAutomationsReadFail = false
            isAutomationsAuthExpired = false
            lastAutomationsSyncAt = Date()
            if !silent {
                isLoadingAutomations = false
            }
            let storeRef = projectionStore
            Task {
                await storeRef.saveAutomations(reconciled)
            }
            var fetchedOptions = await optionsTask
            if fetchedOptions == nil, result.usedClientFallback, engineRef != nil, let clientRef {
                fetchedOptions = await Self.fetchClientCloudTriggerAuthStateBestEffort(client: clientRef)
            }
            if let fetchedOptions {
                cloudTriggerAuthState = fetchedOptions
            }
        } catch where Self.isAutomationCancellationError(error) {
            return
        } catch {
            if Task.isCancelled || readGeneration != automationsReadGeneration {
                return
            }
            let isSaidBesideList = onFailureBesideList != nil && !automations.isEmpty
            recordAutomationError(error, silent: silent || isSaidBesideList)
            if automationsErrorText != nil {
                didLastAutomationsReadFail = true
            } else if isSaidBesideList {
                didLastAutomationsReadFail = true
                onFailureBesideList?()
            }
            if didLastAutomationsReadFail {
                automationsLoadFailure = SheetListFailure.toShow(error, channel: activeHost.channel)
            }
        }
    }

    /// Asks for the automations of one computer or of all, over KMP and only when that can't over the Swift client.
    /// `nil` when there is nobody to ask.
    nonisolated static func requestAutomations(
        engine: (any AntigravityKmpEnginePort)?,
        client: AntigravityRPCClient?,
        includeAllOnlineLocalHosts: Bool,
        targetInstanceUuid: String?,
        isUserWaiting: Bool
    ) async throws -> (list: AutomationListResult, usedClientFallback: Bool)? {
        if let engine {
            let supportsAutomations = engine.supportsNativeAutomations
            let hasClient = engine.hasActiveBackendClient
            do {
                if let list = try await engine.loadAutomations(
                    includeAllOnlineLocalHosts: includeAllOnlineLocalHosts,
                    targetInstanceUuid: targetInstanceUuid,
                    isUserWaiting: isUserWaiting
                ) {
                    return (list, false)
                }
                let reason = classifyKmpFallbackReason(
                    hasKmpEngine: true,
                    kmpSupportsCapability: supportsAutomations,
                    kmpHasActiveClient: hasClient,
                    returnedEmptyOrNil: true
                )
                if !reason.allowsSwiftRpcFallback { return nil }
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                let reason = classifyKmpFallbackReason(
                    hasKmpEngine: true,
                    kmpSupportsCapability: supportsAutomations,
                    kmpHasActiveClient: hasClient,
                    returnedEmptyOrNil: false,
                    error: error
                )
                if !reason.allowsSwiftRpcFallback { throw error }
            }
        }
        guard let client else { return nil }
        // The Swift client can't read Cloud alone, only beside a computer.
        let isCloud = targetInstanceUuid == DirectOnePlatformCodec.cloudTriggerOriginUuid
        let items = try await client.listAutomations(
            includeAllOnlineLocalHosts: includeAllOnlineLocalHosts,
            targetInstanceUuid: isCloud ? nil : targetInstanceUuid
        )
        return (AutomationListResult(items: items), true)
    }

    /// Handles pull-to-refresh on the Automations tab inside an unstructured `Task` so SwiftUI
    /// `.refreshable` gesture cancellation never aborts an in-flight fetch or surfaces `CancellationError`.
    /// A list on the page stays, and a toast says that it isn't new. An empty page, or one that needs a new sign-in, says
    /// itself what is wrong. Kotlin twin: `refreshAutomationsFromPull`.
    public func refreshAutomationsFromPull() async {
        if isVerificationMode && !isLiveBackendConnected {
            return
        }
        guard hasPairedBackend || isLiveBackendConnected else { return }
        let scope = selectedHostScope
        guard !isPulledWhileOffline(displaySyncState(for: scope)) else {
            let reconnect = reconnectForPull()
            guard automationsAfterReconnect == nil else { return }
            automationsAfterReconnect = Task { @MainActor [weak self] in
                await reconnect.value
                guard let self else { return }
                if displaySyncState(for: selectedHostScope) != .unavailable {
                    await refreshAutomations(silent: true, isScreenVisible: true)
                }
                automationsAfterReconnect = nil
            }
            return
        }
        await Task { @MainActor [weak self] in
            var isToldByToast = false
            await self?.readAutomations(silent: false, isScreenVisible: true) { isToldByToast = true }
            guard let self, isToldByToast, selectedHostScope == scope, displaySyncState(for: scope) != .unavailable else {
                return
            }
            postFailedRefresh { await $0.refreshAutomationsFromPull() }
        }.value
    }

    private static func fetchKmpCloudTriggerAuthStateBestEffort(
        engine: any AntigravityKmpEnginePort
    ) async -> CloudTriggerAuthState? {
        do {
            return try await engine.listCloudTriggerOptions()
        } catch is CancellationError {
            return nil
        } catch {
            // Best-effort probe: never fail the main Automations list if Cloud Trigger options aren't supported.
            return nil
        }
    }

    private static func fetchClientCloudTriggerAuthStateBestEffort(
        client: AntigravityRPCClient
    ) async -> CloudTriggerAuthState? {
        do {
            return try await client.listCloudTriggerOptions()
        } catch is CancellationError {
            return nil
        } catch {
            // Best-effort probe: never fail the main Automations list if Cloud Trigger options aren't supported.
            return nil
        }
    }

    private func fetchCloudTriggerAuthStateBestEffort() async -> CloudTriggerAuthState? {
        if let engine = kmpEngine {
            if let kmpState = await Self.fetchKmpCloudTriggerAuthStateBestEffort(engine: engine) {
                return kmpState
            }
            if engine.hasActiveBackendClient {
                return nil
            }
        }
        if let client = rpcClient {
            return await Self.fetchClientCloudTriggerAuthStateBestEffort(client: client)
        }
        return nil
    }

    /// Resolves and strictly validates a one-time Google OAuth consent URL (`https://accounts.google.com/...`)
    /// for Cloud Automations, clears the one-time URI from memory immediately, and arms foreground return polling.
    public func beginCloudTriggerOAuthAuthorization(optionId: String? = nil) async -> URL? {
        cloudTriggerOAuthPollTask?.cancel()
        cloudTriggerOAuthPollTask = nil
        isAuthorizingCloudTriggers = true
        let start = waitClock.now()
        let hadFailed = cloudTriggerAuthNoticeIsError
        cloudTriggerAuthNotice = nil
        cloudTriggerAuthNoticeIsError = false
        defer { isAuthorizingCloudTriggers = false }

        var snapshot = cloudTriggerAuthState
        let trimmedOption = optionId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let targetOptionId: String? = {
            if let trimmedOption, !trimmedOption.isEmpty { return trimmedOption }
            return snapshot.isGlobalOAuthConsentRequired ? nil : snapshot.pendingOptionIds(for: automations).first
        }()

        var candidateUri = snapshot.resolveAuthorizeUri(optionId: targetOptionId)
        if candidateUri == nil {
            do {
                if let engine = kmpEngine, let refreshed = try await engine.listCloudTriggerOptions() {
                    snapshot = refreshed
                } else if let client = rpcClient {
                    snapshot = try await client.listCloudTriggerOptions()
                }
                cloudTriggerAuthState = snapshot
            } catch is CancellationError {
                return nil
            } catch {
                isAwaitingCloudTriggerOAuthReturn = false
                pendingCloudTriggerOAuthOptionId = nil
                sayThatCredentialsFailed("Failed to refresh credentials", isAgain: hadFailed)
                return nil
            }

            let refreshedTarget: String? = {
                if let trimmedOption, !trimmedOption.isEmpty { return trimmedOption }
                return snapshot.isGlobalOAuthConsentRequired ? nil : snapshot.pendingOptionIds(for: automations).first
            }()
            let stillRequired: Bool = {
                if let refreshedTarget, !snapshot.isGlobalOAuthConsentRequired {
                    return snapshot.options.contains(where: { $0.id == refreshedTarget && $0.oauthConsentRequired })
                }
                return snapshot.needsOAuthConsent(for: automations)
            }()
            if !stillRequired {
                isAwaitingCloudTriggerOAuthReturn = false
                pendingCloudTriggerOAuthOptionId = nil
                reportRenewedCredentials(since: start)
                return nil
            }
            candidateUri = snapshot.resolveAuthorizeUri(optionId: refreshedTarget)
        }

        // Scrub one-time authorize URI from memory immediately before opening browser.
        cloudTriggerAuthState = cloudTriggerAuthState.clearingOneTimeAuthorizeUri(optionId: targetOptionId)

        guard let validatedURL = CloudTriggerOAuthValidator.validateAuthorizeURL(candidateUri) else {
            isAwaitingCloudTriggerOAuthReturn = false
            pendingCloudTriggerOAuthOptionId = nil
            sayThatCredentialsFailed("OAuth authorization URL is not available for remote automations.", isAgain: hadFailed)
            return nil
        }

        isAwaitingCloudTriggerOAuthReturn = true
        pendingCloudTriggerOAuthOptionId = targetOptionId
        return validatedURL
    }

    /// Starts cancellable backoff polling (`[2s, 4s, 8s, 16s, 30s]`) when the user returns to the app
    /// from Safari after authorizing Cloud Automations.
    public func handleForegroundReturnForCloudTriggerOAuth(
        backoffDelaysSeconds: [Double] = [2.0, 4.0, 8.0, 16.0, 30.0]
    ) {
        guard isAwaitingCloudTriggerOAuthReturn else { return }
        if let existing = cloudTriggerOAuthPollTask, !existing.isCancelled {
            return
        }
        cloudTriggerOAuthPollTask = Task { @MainActor [weak self] in
            guard let self else { return }
            _ = await self.pollCloudTriggerOAuthCompletion(backoffDelaysSeconds: backoffDelaysSeconds)
            self.cloudTriggerOAuthPollTask = nil
        }
    }

    @discardableResult
    public func pollCloudTriggerOAuthCompletion(
        backoffDelaysSeconds: [Double] = [2.0, 4.0, 8.0, 16.0, 30.0]
    ) async -> Bool {
        guard isAwaitingCloudTriggerOAuthReturn else { return false }
        let targetOptionId = pendingCloudTriggerOAuthOptionId
        let start = waitClock.now()
        isAuthorizingCloudTriggers = true
        defer { isAuthorizingCloudTriggers = false }

        func isStillRequired(_ state: CloudTriggerAuthState) -> Bool {
            if let targetOptionId, !state.isGlobalOAuthConsentRequired {
                return state.options.contains(where: { $0.id == targetOptionId && $0.oauthConsentRequired })
            }
            return state.needsOAuthConsent(for: automations)
        }

        let delays: [Double] = [0.0] + backoffDelaysSeconds
        for waitSec in delays {
            if waitSec > 0 {
                do {
                    try await Task.sleep(nanoseconds: UInt64(waitSec * 1_000_000_000.0))
                } catch {
                    return false
                }
            }
            guard isAwaitingCloudTriggerOAuthReturn else { return false }
            guard let latest = await fetchCloudTriggerAuthStateBestEffort() else { continue }
            cloudTriggerAuthState = latest
            if !isStillRequired(latest) {
                if let targetOptionId {
                    let activeIds = automations
                        .filter { $0.isEnabled && $0.optionId == targetOptionId }
                        .map(\.id)
                    if !activeIds.isEmpty {
                        do {
                            if let engine = kmpEngine,
                               let _ = try await engine.renewCloudTriggerCredentials(triggerIds: activeIds) {
                                // Renewed via KMP engine
                            } else if let client = rpcClient {
                                _ = try await client.renewCloudTriggerCredentials(triggerIds: activeIds)
                            }
                        } catch {
                            isAwaitingCloudTriggerOAuthReturn = false
                            pendingCloudTriggerOAuthOptionId = nil
                            await reportFailedCredentialRenewal(error, isAgain: false)
                            return false
                        }
                    }
                }
                await refreshAutomations(silent: true, isScreenVisible: true)
                isAwaitingCloudTriggerOAuthReturn = false
                pendingCloudTriggerOAuthOptionId = nil
                reportRenewedCredentials(since: start)
                return true
            }
        }

        isAwaitingCloudTriggerOAuthReturn = false
        pendingCloudTriggerOAuthOptionId = nil
        cloudTriggerAuthNotice = "Account connection was not completed."
        cloudTriggerAuthNoticeIsError = false
        return false
    }

    public func renewAllCloudTriggerCredentials() async {
        guard !isRenewingTriggerCredentials else { return }
        guard kmpEngine != nil || rpcClient != nil else { return }
        isRenewingTriggerCredentials = true
        let start = waitClock.now()
        let hadFailed = cloudTriggerAuthNoticeIsError
        cloudTriggerAuthNotice = nil
        cloudTriggerAuthNoticeIsError = false
        defer { isRenewingTriggerCredentials = false }

        do {
            if let engine = kmpEngine,
               let _ = try await engine.renewCloudTriggerCredentials(triggerIds: []) {
                // Renewed via KMP engine
            } else if let client = rpcClient {
                _ = try await client.renewCloudTriggerCredentials(triggerIds: [])
            } else {
                return
            }
            await refreshAutomations(silent: true, isScreenVisible: true)
            reportRenewedCredentials(since: start)
        } catch {
            await reportFailedCredentialRenewal(error, isAgain: hadFailed)
        }
    }

    private func reportRenewedCredentials(since start: TimeInterval) {
        // The ring was in the banner, so the toast doesn't take its place.
        feelWorked(since: start)
        postActionFeedback(
            ActionFeedback(
                kind: .general,
                textEn: "Refreshed credentials for all automations.",
                textZh: "已刷新全部自动化任务的凭证。",
                tone: .success
            )
        )
    }

    /// The page of the automations says it, with its button to try again, so there is no toast.
    private func reportFailedCredentialRenewal(_ error: Error, isAgain: Bool) async {
        await noteFailedWrite(error)
        sayThatCredentialsFailed("Failed to refresh credentials", isAgain: isAgain)
    }

    /// - Parameter isAgain: the page said so already when the button was tapped
    private func sayThatCredentialsFailed(_ notice: String, isAgain: Bool) {
        cloudTriggerAuthNotice = notice
        cloudTriggerAuthNoticeIsError = true
        if !isAgain { feelRefused(by: DirectOnePlatformCodec.cloudTriggerOriginUuid) }
    }

    public func clearCloudTriggerAuthNotice() {
        cloudTriggerAuthNotice = nil
        cloudTriggerAuthNoticeIsError = false
    }

    public func resetCloudTriggerAuthState() {
        cloudTriggerOAuthPollTask?.cancel()
        cloudTriggerOAuthPollTask = nil
        cloudTriggerAuthState = CloudTriggerAuthState()
        isAuthorizingCloudTriggers = false
        isAwaitingCloudTriggerOAuthReturn = false
        pendingCloudTriggerOAuthOptionId = nil
        isRenewingTriggerCredentials = false
        cloudTriggerAuthNotice = nil
        cloudTriggerAuthNoticeIsError = false
    }

    @discardableResult
    public func createAutomationFromPrompt(_ prompt: String = "") -> AutomationItem? {
        let raw = prompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? automationPromptDraft.trimmingCharacters(in: .whitespacesAndNewlines)
            : prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !raw.isEmpty else { return nil }

        let parsed = AutomationScheduleCodec.parseNaturalLanguagePrompt(raw)
        let slug = preferredLocalAutomationProjectSlug()
        let optimisticId = parsed.sidecarId
        let item = AutomationItem(
            id: optimisticId,
            title: parsed.displayName,
            projectSlug: slug,
            scheduleSummary: "\(slug) · \(parsed.humanScheduleLabel) · Flash",
            section: .scheduled,
            nextRunText: AutomationScheduleCodec.nextFireDescription(from: parsed.cronExpression),
            lastRunText: (hasPairedBackend || isLiveBackendConnected) ? "Creating..." : "Created",
            lastRunAt: (hasPairedBackend || isLiveBackendConnected) ? nil : Date(),
            needsReview: false,
            isRunningNow: false,
            descriptionText: "\(parsed.humanScheduleLabel): \(parsed.prompt)",
            prompt: parsed.prompt,
            cronExpression: parsed.cronExpression,
            projectId: nil,
            allProjects: slug == "All projects",
            modelLabel: "Flash",
            isEnabled: true,
            isScheduleBuiltin: true
        )
        automations.insert(item, at: 0)
        automationPromptDraft = ""
        automationsErrorText = nil

        let isLive = (hasPairedBackend || isLiveBackendConnected) && (kmpEngine?.hasActiveBackendClient == true || rpcClient != nil)
        let snapshot = automations
        let storeRef = projectionStore
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let targetOriginUuid: String? = {
            if case .localHost(let id, _) = selectedHostScope {
                let trimmed = id.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty && trimmed != "unpaired" && trimmed != "auto" {
                    return trimmed
                }
            }
            return nil
        }()
        if isLive {
            isMutatingAutomation = true
        }
        let scope = selectedHostScope

        Task { [weak self] in
            if !isLive {
                await storeRef.saveAutomations(snapshot)
                return
            }
            defer {
                self?.isMutatingAutomation = false
            }
            do {
                let created: AutomationItem
                if let engineRef, engineRef.hasActiveBackendClient,
                   let kmpCreated = try await engineRef.createAutomation(
                       displayName: parsed.displayName,
                       prompt: parsed.prompt,
                       cronExpression: parsed.cronExpression,
                       projectSlug: slug,
                       projectId: nil,
                       allProjects: slug == "All projects",
                       modelArg: nil,
                       description: "\(parsed.humanScheduleLabel): \(parsed.prompt)",
                       enableImmediately: true,
                       instanceUuidOverride: targetOriginUuid
                   ) {
                    created = kmpCreated
                } else if let clientRef {
                    created = try await clientRef.createAutomation(
                        displayName: parsed.displayName,
                        prompt: parsed.prompt,
                        cronExpression: parsed.cronExpression,
                        projectSlug: slug,
                        projectId: nil,
                        allProjects: slug == "All projects",
                        modelArg: nil,
                        description: "\(parsed.humanScheduleLabel): \(parsed.prompt)",
                        enableImmediately: true,
                        instanceUuidOverride: targetOriginUuid
                    )
                } else {
                    return
                }
                guard let self else { return }
                if let idx = self.automations.firstIndex(where: { $0.id == optimisticId }) {
                    self.automations[idx] = created
                } else {
                    self.automations.insert(created, at: 0)
                }
                self.automationsErrorText = nil
                self.showSetupIssue(of: created, createdIn: scope)
                let updatedSnapshot = self.automations
                Task { @MainActor [weak self] in
                    await storeRef.saveAutomations(updatedSnapshot)
                    await self?.refreshAutomations(silent: true, isScreenVisible: true)
                }
            } catch {
                guard let self else { return }
                self.automations.removeAll { $0.id == optimisticId }
                self.recordAutomationError(
                    error,
                    automationId: optimisticId,
                    couldnt: self.appearancePreferences.language.t("create the automation", "创建自动化"),
                    originUuid: targetOriginUuid
                )
                await storeRef.saveAutomations(self.automations)
            }
        }
        return item
    }

    /// Creates a structured scheduled Automation via native `ManageSidecar(SIDECAR_ACTION_CREATE)`.
    @discardableResult
    public func createAutomation(
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String? = nil,
        allProjects: Bool = false,
        modelArg: String? = nil,
        description: String = "",
        enableImmediately: Bool = true,
        instanceUuidOverride: String? = nil
    ) async -> Bool {
        let trimmedName = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedPrompt = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedCron = cronExpression.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedName.isEmpty, !trimmedPrompt.isEmpty, !trimmedCron.isEmpty else {
            automationsErrorText = appearancePreferences.language.t(
                "Enter a name, instructions and a schedule.",
                "请填写名称、执行指令和时间安排。"
            )
            automationsErrorAutomationId = Self.newAutomationErrorId
            return false
        }

        automationsErrorText = nil
        let effectiveTargetUuid: String? = {
            if let explicit = instanceUuidOverride?.trimmingCharacters(in: .whitespacesAndNewlines),
               !explicit.isEmpty, explicit != "unpaired", explicit != "auto" {
                return explicit
            }
            if case .localHost(let id, _) = selectedHostScope {
                let trimmed = id.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty && trimmed != "unpaired" && trimmed != "auto" {
                    return trimmed
                }
            }
            return nil
        }()
        let isLive = (hasPairedBackend || isLiveBackendConnected) && (kmpEngine?.hasActiveBackendClient == true || rpcClient != nil)
        if !isLive {
            let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: trimmedCron)
            let modelBadge = AutomationScheduleCodec.formatModelBadge(modelArg ?? "Flash")
            let slugLabel = projectSlug.isEmpty ? (allProjects ? "All projects" : "This Computer") : projectSlug
            let localItem = AutomationItem(
                id: AutomationScheduleCodec.makeSidecarId(from: trimmedName),
                title: trimmedName,
                projectSlug: slugLabel,
                scheduleSummary: "\(slugLabel) · \(humanSched) · \(modelBadge)",
                section: enableImmediately ? .scheduled : .paused,
                nextRunText: enableImmediately ? AutomationScheduleCodec.nextFireDescription(from: trimmedCron) : "Paused",
                lastRunText: enableImmediately ? "Created" : "Paused · New",
                lastRunAt: enableImmediately ? Date() : nil,
                descriptionText: description,
                prompt: trimmedPrompt,
                cronExpression: trimmedCron,
                projectId: projectId,
                allProjects: allProjects,
                modelLabel: modelBadge,
                isEnabled: enableImmediately,
                isScheduleBuiltin: true
            )
            automations.insert(localItem, at: 0)
            await projectionStore.saveAutomations(automations)
            return true
        }

        let engineRef = kmpEngine
        let clientRef = rpcClient
        guard (engineRef?.hasActiveBackendClient == true) || clientRef != nil else { return false }
        let scope = selectedHostScope
        isMutatingAutomation = true
        defer { isMutatingAutomation = false }

        do {
            let created: AutomationItem
            if let engineRef, engineRef.hasActiveBackendClient,
               let kmpCreated = try await engineRef.createAutomation(
                   displayName: trimmedName,
                   prompt: trimmedPrompt,
                   cronExpression: trimmedCron,
                   projectSlug: projectSlug,
                   projectId: projectId,
                   allProjects: allProjects,
                   modelArg: modelArg,
                   description: description,
                   enableImmediately: enableImmediately,
                   instanceUuidOverride: effectiveTargetUuid
               ) {
                created = kmpCreated
            } else if let clientRef {
                created = try await clientRef.createAutomation(
                    displayName: trimmedName,
                    prompt: trimmedPrompt,
                    cronExpression: trimmedCron,
                    projectSlug: projectSlug,
                    projectId: projectId,
                    allProjects: allProjects,
                    modelArg: modelArg,
                    description: description,
                    enableImmediately: enableImmediately,
                    instanceUuidOverride: effectiveTargetUuid
                )
            } else {
                return false
            }
            automations.removeAll { $0.id == created.id }
            automations.insert(created, at: 0)
            automationsErrorText = nil
            showSetupIssue(of: created, createdIn: scope)
            // Dismiss the Create sheet immediately once the authoritative write succeeds;
            // persist cache and reconcile full list quietly in the background.
            let snapshot = automations
            let storeRef = projectionStore
            Task { @MainActor [weak self] in
                await storeRef.saveAutomations(snapshot)
                await self?.refreshAutomations(silent: true, isScreenVisible: true)
            }
            return true
        } catch {
            recordAutomationError(
                error,
                automationId: Self.newAutomationErrorId,
                couldnt: appearancePreferences.language.t("create the automation", "创建自动化"),
                originUuid: effectiveTargetUuid
            )
            return false
        }
    }

    /// Updates an existing scheduled Automation via `ManageSidecar(SIDECAR_ACTION_UPDATE)`.
    @discardableResult
    public func updateAutomation(
        automationId: String,
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String? = nil,
        allProjects: Bool = false,
        modelArg: String? = nil,
        description: String = "",
        originInstanceUuid: String? = nil
    ) async -> Bool {
        let trimmedName = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedPrompt = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedCron = cronExpression.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedName.isEmpty, !trimmedPrompt.isEmpty, !trimmedCron.isEmpty else {
            automationsErrorText = appearancePreferences.language.t(
                "Enter a name, instructions and a schedule.",
                "请填写名称、执行指令和时间安排。"
            )
            automationsErrorAutomationId = automationId
            return false
        }

        automationsErrorText = nil
        let existing = automation(automationId, originInstanceUuid: originInstanceUuid)
        // Also when the list has lost it since: never another computer that has one with the same id.
        let originUuid = originInstanceUuid.flatMap { $0.isEmpty ? nil : $0 } ?? existing?.originInstanceUuid
        // A cloud automation sends its project with the rest of the form.
        let movesProject = existing.map {
            originUuid != DirectOnePlatformCodec.cloudTriggerOriginUuid
                && projectSlug != $0.projectSlug
                && !projectSlug.isEmpty
                && !AutomationListPresentation.namesNoProject(projectSlug)
        } ?? false
        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil

        if isLive, let client = rpcClient {
            isMutatingAutomation = true
            defer { isMutatingAutomation = false }
            do {
                try await client.updateAutomation(
                    automationId: automationId,
                    displayName: trimmedName,
                    prompt: trimmedPrompt,
                    cronExpression: trimmedCron,
                    projectSlug: projectSlug,
                    projectId: projectId,
                    allProjects: allProjects,
                    movesProject: movesProject,
                    modelArg: modelArg,
                    description: description,
                    instanceUuidOverride: originUuid
                )
            } catch {
                recordAutomationError(
                    error,
                    automationId: automationId,
                    couldnt: appearancePreferences.language.t("save the automation", "保存自动化"),
                    originUuid: originUuid
                )
                return false
            }
        }

        if existing != nil, let idx = automationIndex(automationId, originInstanceUuid: originUuid ?? "") {
            let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: trimmedCron)
            // Without a model the computer uses its default; the cloud picks one itself, so its label stays.
            let isCloud = originUuid == DirectOnePlatformCodec.cloudTriggerOriginUuid
            let modelBadge = modelArg.map(AutomationScheduleCodec.formatModelBadge)
                ?? (isCloud ? automations[idx].modelLabel : nil)
                ?? "Flash"
            let slugLabel = projectSlug.isEmpty ? (allProjects ? "All projects" : "This Computer") : projectSlug
            automations[idx].title = trimmedName
            automations[idx].prompt = trimmedPrompt
            automations[idx].cronExpression = trimmedCron
            automations[idx].descriptionText = description
            automations[idx].projectSlug = slugLabel
            automations[idx].projectId = projectId
            automations[idx].allProjects = allProjects
            automations[idx].modelLabel = modelBadge
            automations[idx].modelArg = modelArg
            automations[idx].scheduleSummary = "\(slugLabel) · \(humanSched) · \(modelBadge)"
            if automations[idx].section == .scheduled {
                automations[idx].nextRunText = AutomationScheduleCodec.nextFireDescription(from: trimmedCron)
            }
        }
        let snapshot = automations
        let storeRef = projectionStore
        Task { @MainActor [weak self] in
            await storeRef.saveAutomations(snapshot)
            if isLive {
                await self?.refreshAutomations(silent: true, isScreenVisible: true)
            }
        }
        return true
    }

    /// Hides the notice only: the hosts it named still count as not read.
    public func dismissAutomationsError() {
        automationsErrorText = nil
        isUnavailableAutomationsNoticeDismissed = true
    }

    public func dismissAutomationSetupIssue() {
        automationSetupIssue = nil
    }

    /// Says what is left to do for a new automation, unless another computer is shown by now.
    private func showSetupIssue(of created: AutomationItem, createdIn scope: AgentsHostFilterScope) {
        guard let issue = created.setupIssue, Self.isSameComputer(scope, selectedHostScope) else { return }
        automationSetupIssue = issue
    }

    /// The name does not count: it can change when the computer connects again.
    static func isSameComputer(_ first: AgentsHostFilterScope, _ second: AgentsHostFilterScope) -> Bool {
        DeviceSwitchTelemetryRecorder.scopeHostKey(first) == DeviceSwitchTelemetryRecorder.scopeHostKey(second)
    }

    /// Forgets what the last read covered. The listed automations stay until the next read.
    internal func resetAutomationReadStatus() {
        automationsReadGeneration &+= 1
        didLastAutomationsReadFail = false
        // The error was about the previous hosts, except that an expired sign-in concerns them all.
        if automationsErrorAutomationId == nil, !isAutomationsAuthExpired { automationsErrorText = nil }
        lastAutomationsSyncAt = nil
        unavailableAutomationHosts = []
        isUnavailableAutomationsNoticeDismissed = false
        lookedAtForAutomations = [:]
        namedAutomationsReadAt = [:]
    }

    public func triggerAutomationNow(_ automationId: String, originInstanceUuid: String? = nil) {
        guard let idx = automationIndex(automationId, originInstanceUuid: originInstanceUuid) else { return }
        notifyUserTaskDispatched()
        let previous = automations[idx]
        let baselineTopRun = previous.recentRuns.first(where: { $0.status != .starting })
        let baselineTopRunId = baselineTopRun?.id
        let baselineCascadeId = previous.lastRunCascadeId ?? baselineTopRun?.cascadeId
        let baselineRunCount = previous.recentRuns.filter { $0.status != .starting }.count

        let startingRun = AutomationRunRecord(
            id: "starting-\(automationId)",
            status: .starting,
            at: Date(),
            summaryText: "Waiting for host to record this run…"
        )
        let withoutStaleStarting = previous.recentRuns.filter {
            $0.id != startingRun.id && $0.status != .starting
        }
        automations[idx].isRunningNow = true
        automations[idx].needsReview = false
        automations[idx].lastRunText = "Starting..."
        automations[idx].lastRunAt = nil
        automations[idx].recentRuns = [startingRun] + withoutStaleStarting
        automationsErrorText = nil

        let engineRef = kmpEngine
        let clientRef = rpcClient
        let isLive = (hasPairedBackend || isLiveBackendConnected) && (engineRef?.hasActiveBackendClient == true || clientRef != nil)
        let snapshot = automations
        let storeRef = projectionStore
        let originUuid = previous.originInstanceUuid
        let pollDelays = automationRunNowPollDelaysSeconds
        let entry = OutboxEntry(cascadeId: automationId, kind: .automationTrigger, messageText: "ManageSidecar:RUN_NOW")

        Task { [weak self] in
            // Persist optimistic state & outbox concurrently so disk I/O never delays the P0 Run RPC.
            async let persistTask: Void = {
                await storeRef.enqueueOutbox(entry)
                await storeRef.saveAutomations(snapshot)
            }()
            guard isLive else {
                _ = await persistTask
                return
            }
            do {
                let dispatchedViaKmp: Bool
                if let engineRef, engineRef.hasActiveBackendClient {
                    dispatchedViaKmp = try await engineRef.triggerAutomationNow(
                        automationId: automationId,
                        instanceUuidOverride: originUuid
                    )
                } else {
                    dispatchedViaKmp = false
                }
                if !dispatchedViaKmp {
                    guard let clientRef else {
                        _ = await persistTask
                        return
                    }
                    try await clientRef.triggerAutomationNow(
                        automationId: automationId,
                        instanceUuidOverride: originUuid
                    )
                }
                _ = await persistTask
                await storeRef.removeOutboxEntry(id: entry.id)

                // Fast targeted single-automation poll: for local sidecars, poll ONLY
                // `GetSidecarEvents(sidecarId)` (1 tiny RPC) instead of full multi-host refreshes.
                await self?.pollTriggeredAutomationRun(
                    automationId: automationId,
                    originUuid: originUuid,
                    baselineTopRunId: baselineTopRunId,
                    baselineCascadeId: baselineCascadeId,
                    baselineRunCount: baselineRunCount,
                    pollDelaysSeconds: pollDelays
                )
            } catch {
                _ = await persistTask
                guard let self else { return }
                await storeRef.removeOutboxEntry(id: entry.id)
                if let currentIdx = self.automationIndex(automationId, originInstanceUuid: originUuid ?? "") {
                    self.automations[currentIdx] = previous
                }
                self.recordAutomationError(
                    error,
                    automationId: automationId,
                    couldnt: self.appearancePreferences.language.t("run the automation", "运行自动化"),
                    originUuid: originUuid
                )
                await storeRef.saveAutomations(self.automations)
            }
        }
    }

    private func pollTriggeredAutomationRun(
        automationId: String,
        originUuid: String?,
        baselineTopRunId: String?,
        baselineCascadeId: String?,
        baselineRunCount: Int,
        pollDelaysSeconds: [TimeInterval]
    ) async {
        guard !pollDelaysSeconds.isEmpty else { return }
        let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId,
            originInstanceUuid: originUuid
        )
        let engineRef = kmpEngine
        let clientRef = rpcClient
        var detected = false

        for delaySec in pollDelaysSeconds {
            if delaySec > 0 {
                do {
                    try await Task.sleep(nanoseconds: UInt64(delaySec * 1_000_000_000.0))
                } catch {
                    return
                }
            }
            guard !Task.isCancelled else { return }

            if !isCloudTrigger {
                let runs: [AutomationRunRecord]
                if let engineRef, engineRef.hasActiveBackendClient,
                   let kmpRuns = try? await engineRef.fetchSidecarRunRecords(
                       sidecarId: automationId,
                       instanceUuidOverride: originUuid
                   ) {
                    runs = kmpRuns
                } else if let clientRef,
                          let events = try? await clientRef.getSidecarEvents(
                              sidecarId: automationId,
                              instanceUuidOverride: originUuid,
                              timeoutInterval: 4.5
                          ) {
                    runs = AntigravityRPCClient.buildRecentRunRecords(
                        sidecarId: automationId,
                        events: events
                    )
                } else {
                    continue
                }
                let top = runs.first
                let hasNewRun = top != nil && (
                    top?.id != baselineTopRunId
                        || (top?.cascadeId != nil && top?.cascadeId != baselineCascadeId)
                        || runs.count > baselineRunCount
                )
                if hasNewRun, let latest = top {
                    applyTargetedSidecarRuns(automationId: automationId, originUuid: originUuid, runs: runs, latest: latest)
                    detected = true
                    break
                }
            } else {
                let read: AutomationItem?
                do {
                    read = try await readCloudAutomation(automationId)
                } catch AntigravityRPCError.unauthorized(let message) {
                    // More reads cannot succeed before the user signs in again.
                    recordAutomationError(
                        AntigravityRPCError.unauthorized(message),
                        automationId: automationId,
                        couldnt: appearancePreferences.language.t("load the run", "加载这次运行"),
                        originUuid: originUuid
                    )
                    break
                } catch {
                    continue
                }
                if let updated = read {
                    let top = updated.recentRuns.first(where: { $0.status != .starting })
                    let hasNewRun = top != nil && (
                        top?.id != baselineTopRunId
                            || (updated.lastRunCascadeId != nil && updated.lastRunCascadeId != baselineCascadeId)
                            || updated.recentRuns.filter({ $0.status != .starting }).count > baselineRunCount
                    )
                    if hasNewRun, let idx = automationIndex(automationId, originInstanceUuid: originUuid ?? "") {
                        automations[idx] = Self.reconcileAutomations([updated], with: summaries).first ?? updated
                        detected = true
                        break
                    }
                }
            }
        }

        if detected {
            let updatedSnapshot = automations
            let storeRef = projectionStore
            Task { @MainActor [weak self] in
                await storeRef.saveAutomations(updatedSnapshot)
                await self?.refreshWorkspacesAndSummaries(
                    skipRelayMetadataProbe: true,
                    silent: true
                )
            }
        } else {
            // Fall back once quietly and clear stale `Starting…` placeholder if host didn't report a new event yet.
            if !isCloudTrigger { await refreshAutomations(silent: true, isScreenVisible: true) }
            if let idx = automationIndex(automationId, originInstanceUuid: originUuid ?? "") {
                let finishedRuns = automations[idx].recentRuns.filter { $0.status != .starting }
                if finishedRuns.first?.id == baselineTopRunId {
                    automations[idx].isRunningNow = false
                    automations[idx].lastRunText = AutomationItem.awaitingRunReportText
                    automations[idx].lastRunAt = Date()
                    automations[idx].recentRuns = finishedRuns
                }
            }
        }
    }

    /// Reads one Cloud automation without asking the Desktop hosts.
    private func readCloudAutomation(_ automationId: String) async throws -> AutomationItem? {
        if let engineRef = kmpEngine, engineRef.hasActiveBackendClient,
           let list = try await engineRef.loadAutomations(
               includeAllOnlineLocalHosts: false,
               targetInstanceUuid: DirectOnePlatformCodec.cloudTriggerOriginUuid,
               isUserWaiting: false
           ) {
            return list.items.first { $0.id == automationId }
        }
        // The Swift client cannot read Cloud alone.
        await refreshAutomations(silent: true, isScreenVisible: true)
        return automations.first { $0.id == automationId }
    }

    private func applyTargetedSidecarRuns(
        automationId: String,
        originUuid: String?,
        runs: [AutomationRunRecord],
        latest: AutomationRunRecord
    ) {
        guard let idx = automationIndex(automationId, originInstanceUuid: originUuid ?? "") else { return }
        var item = automations[idx]
        if let cid = latest.cascadeId, !cid.isEmpty {
            item.lastRunCascadeId = cid
        }
        item.lastRunAt = latest.at
        if latest.status == .failed {
            item.lastError = latest.summaryText
            item.needsReview = true
            item.isRunningNow = false
            item.lastRunText = "Failed"
        } else {
            item.lastError = nil
            item.needsReview = false
            item.isRunningNow = (latest.status == .running)
            item.lastRunText = latest.status == .running ? "Running" : "Succeeded"
        }
        item.recentRuns = runs
        let reconciled = Self.reconcileAutomations([item], with: summaries).first ?? item
        automations[idx] = reconciled
    }

    public func pauseAutomation(_ automationId: String, originInstanceUuid: String? = nil) {
        guard let idx = automationIndex(automationId, originInstanceUuid: originInstanceUuid) else { return }
        let previous = automations[idx]
        automations[idx].section = .paused
        automations[idx].isEnabled = false
        automations[idx].isRunningNow = false
        automations[idx].nextRunText = "Paused"
        automations[idx].lastRunText = "Paused"
        automations[idx].lastRunAt = Date()
        automationsErrorText = nil

        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        let snapshot = automations
        let storeRef = projectionStore
        let clientRef = rpcClient
        let originUuid = previous.originInstanceUuid

        Task { [weak self] in
            await storeRef.saveAutomations(snapshot)
            guard isLive, let clientRef else { return }
            do {
                try await clientRef.setAutomationPaused(
                    automationId: automationId,
                    isPaused: true,
                    instanceUuidOverride: originUuid
                )
                await self?.readAutomationsAfterChange(of: originUuid)
            } catch {
                guard let self else { return }
                if let currentIdx = self.automationIndex(automationId, originInstanceUuid: originUuid ?? "") {
                    self.automations[currentIdx] = previous
                }
                self.recordAutomationError(
                    error,
                    automationId: automationId,
                    couldnt: self.appearancePreferences.language.t("pause the automation", "暂停自动化"),
                    originUuid: originUuid
                )
                await storeRef.saveAutomations(self.automations)
            }
        }
    }

    public func resumeAutomation(_ automationId: String, originInstanceUuid: String? = nil) {
        guard let idx = automationIndex(automationId, originInstanceUuid: originInstanceUuid) else { return }
        let previous = automations[idx]
        let targetSection: AutomationSectionKind = previous.isScheduleBuiltin ? .scheduled : .alwaysOn
        automations[idx].section = targetSection
        automations[idx].isEnabled = true
        if targetSection == .scheduled {
            automations[idx].nextRunText = previous.cronExpression.isEmpty
                ? "Tomorrow, 08:00"
                : AutomationScheduleCodec.nextFireDescription(from: previous.cronExpression)
        } else {
            automations[idx].nextRunText = "Listening"
        }
        automations[idx].lastRunText = "Resumed"
        automations[idx].lastRunAt = Date()
        automationsErrorText = nil

        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        let snapshot = automations
        let storeRef = projectionStore
        let clientRef = rpcClient
        let originUuid = previous.originInstanceUuid

        Task { [weak self] in
            await storeRef.saveAutomations(snapshot)
            guard isLive, let clientRef else { return }
            do {
                try await clientRef.setAutomationPaused(
                    automationId: automationId,
                    isPaused: false,
                    instanceUuidOverride: originUuid
                )
                // Only now: when the computer refuses again, the notice has to stay.
                if self?.automationSetupIssue?.automationId == automationId {
                    self?.automationSetupIssue = self?.automationSetupIssue?.withoutEnabling
                }
                await self?.readAutomationsAfterChange(of: originUuid)
            } catch {
                guard let self else { return }
                if let currentIdx = self.automationIndex(automationId, originInstanceUuid: originUuid ?? "") {
                    self.automations[currentIdx] = previous
                }
                self.recordAutomationError(
                    error,
                    automationId: automationId,
                    couldnt: self.appearancePreferences.language.t("resume the automation", "恢复自动化"),
                    originUuid: originUuid
                )
                await storeRef.saveAutomations(self.automations)
            }
        }
    }

    public func deleteAutomation(_ automationId: String, originInstanceUuid: String? = nil) {
        guard let idx = automationIndex(automationId, originInstanceUuid: originInstanceUuid) else { return }
        let removed = automations.remove(at: idx)
        automationsErrorText = nil
        if automationSetupIssue?.automationId == automationId { automationSetupIssue = nil }

        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        let snapshot = automations
        let storeRef = projectionStore
        let clientRef = rpcClient
        let originUuid = removed.originInstanceUuid

        Task { [weak self] in
            await storeRef.saveAutomations(snapshot)
            guard isLive, let clientRef else { return }
            do {
                try await clientRef.deleteAutomation(
                    automationId: automationId,
                    instanceUuidOverride: originUuid
                )
                let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
                    removed.id,
                    originInstanceUuid: originUuid
                )
                if let self {
                    if isCloudTrigger,
                       let linkedCid = removed.lastRunCascadeId?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !linkedCid.isEmpty {
                        let matchingIds = self.summaries
                            .filter { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, linkedCid) }
                            .map(\.cascadeId)
                        if !matchingIds.isEmpty {
                            let matchSet = Set(matchingIds)
                            self.summaries.removeAll { matchSet.contains($0.cascadeId) }
                            for cid in matchSet {
                                self.stepsByCascadeId.removeValue(forKey: cid)
                                self.recentlyCreatedCascadeExpiryById.removeValue(forKey: cid)
                            }
                            await storeRef.saveProjectedSummaries(self.summaries)
                        }
                    }
                    await self.refreshAutomations(silent: true, isScreenVisible: true)
                    await self.refreshWorkspacesAndSummaries(
                        forceFullSync: true,
                        skipRelayMetadataProbe: true,
                        targetScope: isCloudTrigger ? .antigravityCloud : nil
                    )
                }
            } catch {
                guard let self else { return }
                let insertIdx = min(idx, self.automations.count)
                self.automations.insert(removed, at: insertIdx)
                self.recordAutomationError(
                    error,
                    automationId: automationId,
                    couldnt: self.appearancePreferences.language.t("delete the automation", "删除自动化"),
                    originUuid: originUuid
                )
                await storeRef.saveAutomations(self.automations)
            }
        }
    }

    public var selectedAutomation: AutomationItem? {
        openedAutomation(selectedAutomationId) ?? automations.first
    }

    public func openAutomationDetail(_ automationId: String, originInstanceUuid: String? = nil) {
        selectedAutomationId = automationId
        selectedAutomationOrigin = originInstanceUuid
        isSidebarPresented = false
        activeRoute = .automationDetail(automationId)
    }

    public func openAutomationEdit(_ automationId: String, originInstanceUuid: String? = nil) {
        selectedAutomationId = automationId
        selectedAutomationOrigin = originInstanceUuid
        presentedSheet = .automationEdit(automationId: automationId)
    }

    public func retryAutomationRun(automationId: String, runId: String, originInstanceUuid: String? = nil) {
        guard let idx = automationIndex(automationId, originInstanceUuid: originInstanceUuid) else { return }
        if let runIdx = automations[idx].recentRuns.firstIndex(where: { $0.id == runId }) {
            automations[idx].recentRuns[runIdx].status = .running
            automations[idx].recentRuns[runIdx].at = Date()
            automations[idx].recentRuns[runIdx].summaryText = "Retrying run..."
        }
        triggerAutomationNow(automationId, originInstanceUuid: originInstanceUuid)
    }

    public func restartAutomation(_ automationId: String, originInstanceUuid: String? = nil) {
        guard let idx = automationIndex(automationId, originInstanceUuid: originInstanceUuid) else { return }
        let originUuid = automations[idx].originInstanceUuid
        automations[idx].lastRunText = "Restarting..."
        automations[idx].lastRunAt = nil
        automationsErrorText = nil

        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        let clientRef = rpcClient
        Task { [weak self] in
            guard isLive, let clientRef else { return }
            do {
                try await clientRef.restartAutomation(
                    automationId: automationId,
                    instanceUuidOverride: originUuid
                )
                await self?.refreshAutomations(silent: true, isScreenVisible: true)
            } catch {
                guard let self else { return }
                self.recordAutomationError(
                    error,
                    automationId: automationId,
                    couldnt: self.appearancePreferences.language.t("restart the automation", "重启自动化"),
                    originUuid: originUuid
                )
            }
        }
    }

    /// Opens an unsent draft composer pre-filled with the `/automation` workflow chip and editable guided prompt,
    /// matching Antigravity Desktop's "Create with Prompt" flow.
    /// Purely client-side and synchronous: does NOT wait on Automations RPCs, does NOT call `StartCascade`,
    /// does NOT auto-send, and does NOT add an entry to `summaries` until the user taps Send on an online host.
    public func openAutomationPromptDraft(prompt: String = "", projectSlug: String? = nil) {
        let trimmedRaw = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let strippedBody: String = {
            if trimmedRaw.lowercased() == "/automation" {
                return ""
            }
            if trimmedRaw.lowercased().hasPrefix("/automation ") {
                return String(trimmedRaw.dropFirst("/automation ".count)).trimmingCharacters(in: .whitespacesAndNewlines)
            }
            return trimmedRaw
        }()
        let initialBody = strippedBody.isEmpty ? Self.defaultAutomationGuidedPrompt : strippedBody

        let localHosts = pairedLocalHosts
        let defaultHostSelection: (instanceId: String?, hostname: String) = {
            switch selectedHostScope {
            case .localHost(let id, let name):
                if let matched = localHosts.first(where: { $0.instanceId == id || $0.hostname == name }) {
                    return (matched.instanceId, matched.hostname)
                }
                let cleanId = id.trimmingCharacters(in: .whitespacesAndNewlines)
                let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
                return (cleanId.isEmpty ? nil : cleanId, cleanName.isEmpty ? activeHost.hostname : cleanName)
            case .allHosts, .antigravityCloud:
                if let activeUuid = activeLocalOriginInstanceUuid,
                   activeHost.instanceId != "antigravity-cloud",
                   isLocalHostOnline(instanceId: activeUuid, hostname: activeHost.hostname) {
                    return (activeUuid, activeHost.hostname)
                }
                if let onlineHost = localHosts.first(where: { isLocalHostOnline(instanceId: $0.instanceId, hostname: $0.hostname) }) {
                    return (onlineHost.instanceId, onlineHost.hostname)
                }
                if let activeUuid = activeLocalOriginInstanceUuid, activeHost.instanceId != "antigravity-cloud" {
                    return (activeUuid, activeHost.hostname)
                }
                if let firstLocal = localHosts.first {
                    return (firstLocal.instanceId, firstLocal.hostname)
                }
                return (nil, activeHost.hostname)
            }
        }()
        let defaultOriginUuid = defaultHostSelection.instanceId
        let defaultOriginHostName = defaultHostSelection.hostname
        let matchedProject: ProjectWorkspace? = {
            guard let explicit = projectSlug?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !explicit.isEmpty,
                  !AntigravityCloudDetector.isNoProjectSlug(explicit) else {
                return nil
            }
            return resolveTargetProject(
                for: explicit,
                isCloudOverride: false,
                preferredOriginUuid: defaultOriginUuid,
                preferredHostName: defaultOriginHostName,
                allowUnassignedMatch: false
            )
        }()
        let targetSlug = matchedProject?.id ?? AntigravityCloudDetector.noProjectDisplayName
        let workspaceUri = matchedProject?.workspaceUri ?? ""
        let draftOriginUuid: String? = {
            if let projUuid = matchedProject?.originInstanceUuid, !projUuid.isEmpty {
                return projUuid
            }
            return defaultOriginUuid
        }()
        let draftOriginHostName: String = {
            if let projHost = matchedProject?.hostName, !projHost.isEmpty, projHost != "Cloud" {
                return projHost
            }
            return defaultOriginHostName
        }()

        cancelActiveStepSyncAndResetLoading()

        pendingDraftConversation = PendingDraftConversation(
            title: "New Automation",
            projectSlug: targetSlug,
            isCloud: false,
            workflowCommand: "/automation",
            defaultGuidedPrompt: Self.defaultAutomationGuidedPrompt,
            originInstanceUuid: draftOriginUuid,
            originHostName: draftOriginHostName
        )
        if !isVerificationMode {
            resetConversationReviewAndOverviewState()
        }
        activeCascadeId = ""
        selectedProjectId = targetSlug
        selectedWorkspaceUri = workspaceUri
        let automationRef = ComposerNameRef.command(label: "/automation", kind: .slashCommand)
        let trimmedBody = initialBody.trimmingCharacters(in: .whitespacesAndNewlines)
        var draftParts: [ComposerDraftPart] = [.name(automationRef)]
        if !trimmedBody.isEmpty {
            draftParts.append(.text(" \(trimmedBody)"))
        } else {
            draftParts.append(.text(" "))
        }
        composerDraft = ComposerDraft(parts: draftParts)
        composerAttachments.removeAll()
        isSlashPopupDismissedManually = true
        activeRoute = .cascadeChat("")
    }

    /// Discards an unsent draft conversation (e.g., tapping Back before sending) without creating any backend session.
    public func discardPendingDraftConversation() {
        guard pendingDraftConversation != nil else { return }
        pendingDraftConversation = nil
        composerDraft = .empty
        composerAttachments.removeAll()
        isSlashPopupDismissedManually = false
    }

    /// Removes unsent local draft conversations (`cas-*` / `cascade-new-*` / `locallyCreatedEmptyCascadeIds`)
    /// that have no sent messages so abandoned blank drafts never linger in memory, drawers, or disk caches.
    public func discardUnsentEmptyLocalDrafts(excluding keepCascadeId: String? = nil) {
        var candidates = Set<String>()
        for summary in summaries {
            let cid = summary.cascadeId
            guard cid != keepCascadeId,
                  !Self.esddFixtureCascadeIds.contains(cid),
                  isUnsentLocalNewConversation(cid) else { continue }
            candidates.insert(cid)
        }
        for cid in locallyCreatedEmptyCascadeIds where cid != keepCascadeId {
            guard !Self.esddFixtureCascadeIds.contains(cid),
                  isUnsentLocalNewConversation(cid) else { continue }
            candidates.insert(cid)
        }
        if !activeCascadeId.isEmpty,
           activeCascadeId != keepCascadeId,
           !Self.esddFixtureCascadeIds.contains(activeCascadeId),
           isUnsentLocalNewConversation(activeCascadeId) {
            candidates.insert(activeCascadeId)
        }
        guard !candidates.isEmpty else { return }
        summaries.removeAll { candidates.contains($0.cascadeId) }
        for cid in candidates {
            stepsByCascadeId.removeValue(forKey: cid)
            locallyCreatedEmptyCascadeIds.remove(cid)
            recentlyCreatedCascadeExpiryById.removeValue(forKey: cid)
            knownCloudCascadeIds.remove(cid)
            clearPendingPinOverride(cascadeId: cid)
            clearPendingArchiveOverride(cascadeId: cid)
            conversationPermissionPresets.removeValue(forKey: cid)
            clearResolvedFailedSend(for: cid)
            if activeCascadeId == cid {
                activeCascadeId = ""
            }
        }
    }

    /// Updates the target project of the page nobody has written in yet (matching PC's `No Project ⌄` picker).
    public func updatePendingDraftProject(_ projectSlug: String) {
        guard var draft = openUnsentConversation else { return }
        let trimmed = projectSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        let nextSlug = trimmed.isEmpty ? AntigravityCloudDetector.noProjectDisplayName : trimmed
        // What ran in the cloud has no computer to stay on.
        let defaultOriginUuid = (draft.isCloud ? nil : draft.originInstanceUuid) ?? activeLocalOriginInstanceUuid
        let defaultOriginHostName = (draft.isCloud ? nil : draft.originHostName) ?? activeHost.hostname
        var project: ProjectWorkspace?

        if AntigravityCloudDetector.isNoProjectSlug(nextSlug) {
            let isCloudNoProj = nextSlug.lowercased().hasPrefix("cloud:")
            draft.projectSlug = isCloudNoProj
                ? "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                : AntigravityCloudDetector.noProjectDisplayName
            draft.isCloud = isCloudNoProj
            draft.originInstanceUuid = isCloudNoProj ? nil : defaultOriginUuid
            draft.originHostName = isCloudNoProj ? "Antigravity" : defaultOriginHostName
            selectedWorkspaceUri = ""
        } else if let proj = resolveTargetProject(
            for: nextSlug,
            isCloudOverride: nextSlug.lowercased().hasPrefix("cloud:") ? true : nil,
            preferredOriginUuid: defaultOriginUuid,
            preferredHostName: defaultOriginHostName,
            allowUnassignedMatch: false
        ), !proj.isNoProject {
            project = proj
            draft.projectSlug = proj.id
            draft.isCloud = (proj.runtime == .cloud)
            draft.originInstanceUuid = draft.isCloud
                ? proj.originInstanceUuid
                : (proj.originInstanceUuid?.isEmpty == false ? proj.originInstanceUuid : activeLocalOriginInstanceUuid)
            draft.originHostName = draft.isCloud
                ? "Antigravity"
                : ((!proj.hostName.isEmpty && proj.hostName != "Cloud") ? proj.hostName : activeHost.hostname)
            selectedWorkspaceUri = proj.workspaceUri
        } else {
            let isCloudSlug = nextSlug.lowercased().hasPrefix("cloud:")
            draft.projectSlug = nextSlug
            draft.isCloud = isCloudSlug
            draft.originInstanceUuid = isCloudSlug ? nil : defaultOriginUuid
            draft.originHostName = isCloudSlug ? "Antigravity" : defaultOriginHostName
            selectedWorkspaceUri = ""
        }
        retargetOpenPage(to: draft, project: project)
        selectedProjectId = draft.projectSlug
    }

    /// The draft keeps where it goes for itself, a new conversation in the row it already has.
    private func retargetOpenPage(to target: PendingDraftConversation, project: ProjectWorkspace?) {
        guard !activeCascadeId.isEmpty else {
            pendingDraftConversation = target
            return
        }
        guard let index = summaries.firstIndex(where: { $0.cascadeId == activeCascadeId }) else { return }
        var summary = summaries[index]
        summary.originInstanceUuid = target.originInstanceUuid
        summary.originHostName = target.originHostName
        if summary.projectSlug != target.projectSlug || summary.isCloud != target.isCloud {
            let checkedOut = target.isCloud ? nil : project.flatMap {
                cachedRepoBranches(forRepoUri: $0.workspaceUri, instanceUuid: target.originInstanceUuid)?.currentBranchName
            }
            summary.projectSlug = target.projectSlug
            summary.isCloud = target.isCloud
            summary.workspaceUri = project?.workspaceUri ?? ""
            summary.branchName = (checkedOut ?? project?.activeBranch ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            summary.cloudProjectId = project?.cloudProjectId
            summary.localProjectId = target.isCloud ? nil : project?.localProjectId
            pendingWorktreeBaseBranchByCascadeId[activeCascadeId] = nil
        }
        if target.isCloud {
            knownCloudCascadeIds.insert(activeCascadeId)
        } else {
            knownCloudCascadeIds.remove(activeCascadeId)
        }
        summaries[index] = summary
    }

    /// Synchronously switches the target desktop host of the page nobody has written in yet (zero network wait)
    /// and reconciles its selected project against the newly selected host.
    public func updatePendingDraftHost(instanceId: String, hostname: String) {
        guard var draft = openUnsentConversation else { return }
        let trimmedId = instanceId.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedName = hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        draft.originInstanceUuid = trimmedId.isEmpty ? nil : trimmedId
        draft.originHostName = trimmedName.isEmpty ? activeHost.hostname : trimmedName
        draft.isCloud = false

        let newScope = AgentsHostFilterScope.localHost(
            id: draft.originInstanceUuid ?? activeHost.instanceId,
            name: draft.originHostName ?? activeHost.hostname
        )
        if AntigravityCloudDetector.isNoProjectSlug(draft.projectSlug) {
            // Without the mark of the cloud, which it may have had.
            draft.projectSlug = AntigravityCloudDetector.noProjectDisplayName
        } else if let existingProj = projects.first(where: { $0.id == draft.projectSlug || $0.name == draft.projectSlug }) {
            let stillMatches = existingProj.runtime != .cloud
                && (pairedLocalHosts.count <= 1 || projectMatchesHostScope(existingProj, scope: newScope))
            if !stillMatches {
                draft.projectSlug = AntigravityCloudDetector.noProjectDisplayName
                selectedProjectId = draft.projectSlug
                selectedWorkspaceUri = ""
            }
        }
        retargetOpenPage(to: draft, project: nil)
    }

    /// Whether the target host of the current unsent pending draft is online and ready to send.
    /// Returns `true` when there is no pending draft or in unpaired/ESDD verification mode.
    public var isPendingDraftTargetHostOnline: Bool {
        guard let draft = pendingDraftConversation, activeCascadeId.isEmpty else { return true }
        guard hasPairedBackend || isLiveBackendConnected else { return true }
        guard isDeviceNetworkReachable else { return false }
        if draft.isCloud {
            if activeHost.channel == .cloudRelay {
                return isCloudOnline && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }
        return isLocalHostOnline(
            instanceId: draft.originInstanceUuid,
            hostname: draft.originHostName ?? activeHost.hostname
        )
    }

    /// Backwards-compatible alias that opens the interactive `/automation` prompt draft without auto-sending.
    public func createAutomationWithAgent(prompt: String = "", projectSlug: String? = nil) {
        openAutomationPromptDraft(prompt: prompt, projectSlug: projectSlug)
    }

    // MARK: - On-Demand Single-Repo Branch Cache & Periodic Refresh

    public func setHomeBranchSelection(
        projectId: String,
        branchName: String,
        createNewWorktree: Bool
    ) {
        let trimmedProjectId = projectId.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedBranch = branchName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedProjectId.isEmpty, !trimmedBranch.isEmpty else { return }
        let next = HomeBranchSelection(
            projectId: trimmedProjectId,
            branchName: trimmedBranch,
            createNewWorktree: createNewWorktree
        )
        if homeBranchSelectionByProjectId[trimmedProjectId] != next {
            homeBranchSelectionByProjectId[trimmedProjectId] = next
        }
    }

    public func clearHomeBranchSelection(projectId: String) {
        let trimmedProjectId = projectId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedProjectId.isEmpty else { return }
        if homeBranchSelectionByProjectId[trimmedProjectId] != nil {
            homeBranchSelectionByProjectId.removeValue(forKey: trimmedProjectId)
        }
    }

    public func cachedRepoBranches(forRepoUri repoUri: String, instanceUuid: String? = nil) -> RepoBranchesSnapshot? {
        let key = RepoBranchesSnapshot.cacheKey(repoUri: repoUri, instanceUuid: instanceUuid)
        if let direct = repoBranchesByKey[key] {
            return direct
        }
        if let unscoped = repoBranchesByKey[RepoBranchesSnapshot.cacheKey(repoUri: repoUri, instanceUuid: nil)] {
            return unscoped
        }
        let trimmedUuid = instanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if trimmedUuid.isEmpty {
            let normalizedUri = AntigravityCloudDetector.normalizeWorkspaceURI(repoUri, isCloud: false).lowercased()
            if !normalizedUri.isEmpty {
                let suffix = "|\(normalizedUri)"
                let matches = repoBranchesByKey.filter { $0.key.hasSuffix(suffix) }
                if matches.count == 1 {
                    return matches.first?.value
                }
            }
        }
        return nil
    }

    public func seedRepoBranchesForFixture(
        _ snapshot: RepoBranchesSnapshot,
        instanceUuid: String? = nil
    ) {
        let key = RepoBranchesSnapshot.cacheKey(repoUri: snapshot.repoUri, instanceUuid: instanceUuid)
        if repoBranchesByKey[key] != snapshot {
            repoBranchesByKey[key] = snapshot
        }
        setRepoBranchFailure(nil, forKey: key)
    }

    public func invalidateRepoBranches(forRepoUri repoUri: String, instanceUuid: String? = nil) {
        let key = RepoBranchesSnapshot.cacheKey(repoUri: repoUri, instanceUuid: instanceUuid)
        if var existing = repoBranchesByKey[key] {
            existing.fetchedAt = Date(timeIntervalSince1970: 0)
            repoBranchesByKey[key] = existing
        }
    }

    public func resetRepoBranchesCache() {
        stopPeriodicRepoBranchRefresh()
        for (_, task) in inFlightRepoBranchTasks {
            task.cancel()
        }
        inFlightRepoBranchTasks.removeAll()
        if !repoBranchesByKey.isEmpty { repoBranchesByKey.removeAll() }
        if !loadingRepoBranchKeys.isEmpty { loadingRepoBranchKeys.removeAll() }
        if !refreshingRepoBranchKeys.isEmpty { refreshingRepoBranchKeys.removeAll() }
        if !repoBranchFailureByKey.isEmpty { repoBranchFailureByKey.removeAll() }
        if !homeBranchSelectionByProjectId.isEmpty { homeBranchSelectionByProjectId.removeAll() }
        pendingWorktreeBaseBranchByCascadeId.removeAll()
    }

    /// Fetches Git branches for a single local repository on demand (`GetRepoInfos`) with TTL caching
    /// and in-flight request deduplication. When cached rows already exist, refreshes quietly without
    /// clearing rows or flashing skeletons.
    @discardableResult
    public func refreshRepoBranches(
        repoUri: String,
        instanceUuidOverride: String? = nil,
        forceRefresh: Bool = false,
        freshTTL: TimeInterval = RepoBranchesSnapshot.defaultCacheFreshTTL,
        isScreenVisible: Bool = true
    ) async -> RepoBranchesSnapshot? {
        let trimmedUri = repoUri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedUri.isEmpty,
              !AntigravityCloudDetector.isCloudWorkspaceURI(trimmedUri) else {
            return nil
        }
        let key = RepoBranchesSnapshot.cacheKey(repoUri: trimmedUri, instanceUuid: instanceUuidOverride)
        let cached = repoBranchesByKey[key]
        if !forceRefresh,
           let cached,
           cached.fetchedAt.timeIntervalSince1970 > 0,
           Date().timeIntervalSince(cached.fetchedAt) < freshTTL {
            return cached
        }
        guard !isVerificationMode else { return cached }
        guard kmpEngine != nil || rpcClient != nil else {
            if cached == nil || forceRefresh { noteNobodyAnswers(forKey: key) }
            return cached
        }
        let targetForShedding = instanceUuidOverride ?? activeLocalOriginInstanceUuid
        let isCircuitOpen = kmpEngine?.hostCircuitStateLabel(hostId: targetForShedding) == "circuit-open"
            || adaptiveNetworkTracker.isTargetTemporarilyUnreachable(targetId: targetForShedding)
        if isCircuitOpen || (!forceRefresh && shouldShedAuxiliaryMetadata(
            forTarget: targetForShedding,
            isScreenVisible: isScreenVisible
        )) {
            if cached == nil || forceRefresh, isScreenVisible { noteNobodyAnswers(forKey: key) }
            return cached
        }
        if let existingTask = inFlightRepoBranchTasks[key] {
            return await existingTask.value
        }

        let hasCached = cached != nil
        if hasCached {
            if !refreshingRepoBranchKeys.contains(key) {
                refreshingRepoBranchKeys.insert(key)
            }
        } else {
            if !loadingRepoBranchKeys.contains(key) {
                loadingRepoBranchKeys.insert(key)
            }
        }

        let engineRef = kmpEngine
        let clientRef = rpcClient
        let kmpSupportsBranches = engineRef?.supportsNativeRepoBranches ?? false
        let kmpHasClient = engineRef?.hasActiveBackendClient ?? false
        let task = Task<RepoBranchesSnapshot?, Never> { @MainActor [weak self] in
            defer {
                if let self {
                    self.inFlightRepoBranchTasks.removeValue(forKey: key)
                    if self.loadingRepoBranchKeys.contains(key) {
                        self.loadingRepoBranchKeys.remove(key)
                    }
                    if self.refreshingRepoBranchKeys.contains(key) {
                        self.refreshingRepoBranchKeys.remove(key)
                    }
                }
            }
            do {
                var fetched: RepoBranchesSnapshot? = nil
                var allowFallback = (engineRef == nil)
                // The shared engine catches what went wrong, answers with what it has, and keeps the reason.
                var engineFailure: SheetListFailure?
                if let engineRef {
                    do {
                        fetched = try await engineRef.fetchRepoBranches(
                            repoUri: trimmedUri,
                            instanceUuidOverride: instanceUuidOverride,
                            forceRefresh: forceRefresh
                        )
                        if fetched == nil {
                            let reason = Self.classifyKmpFallbackReason(
                                hasKmpEngine: true,
                                kmpSupportsCapability: kmpSupportsBranches,
                                kmpHasActiveClient: kmpHasClient,
                                returnedEmptyOrNil: true
                            )
                            allowFallback = reason.allowsSwiftRpcFallback
                        }
                        engineFailure = engineRef.repoBranchFailure(
                            repoUri: trimmedUri, instanceUuid: instanceUuidOverride
                        )
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch {
                        let reason = Self.classifyKmpFallbackReason(
                            hasKmpEngine: true,
                            kmpSupportsCapability: kmpSupportsBranches,
                            kmpHasActiveClient: kmpHasClient,
                            returnedEmptyOrNil: false,
                            error: error
                        )
                        if reason.allowsSwiftRpcFallback {
                            allowFallback = true
                        } else {
                            // Never duplicate GetRepoInfos on Swift when KMP suffered a temporary failure/timeout,
                            // and never vote GetRepoInfos failures toward host offline!
                            throw error
                        }
                    }
                }
                if fetched == nil, allowFallback, let clientRef {
                    engineFailure = nil
                    let repos = try await clientRef.getRepoInfos(
                        repoUris: [trimmedUri],
                        instanceUuidOverride: instanceUuidOverride
                    )
                    let target = AntigravityCloudDetector.normalizeWorkspaceURI(trimmedUri, isCloud: false).lowercased()
                    fetched = repos.first(where: {
                        AntigravityCloudDetector.normalizeWorkspaceURI($0.repoUri, isCloud: false).lowercased() == target
                    }) ?? repos.first
                    if fetched == nil, cached == nil, let self, !Task.isCancelled {
                        // It answered: a folder without branches is not one that is still being read.
                        self.repoBranchesByKey[key] = RepoBranchesSnapshot(
                            repoUri: AntigravityCloudDetector.normalizeWorkspaceURI(trimmedUri, isCloud: false),
                            branches: [],
                            fetchedAt: Date()
                        )
                    }
                }
                guard let self, !Task.isCancelled else { return fetched ?? cached }
                if let fetched {
                    let normalized = RepoBranchesSnapshot(
                        repoUri: AntigravityCloudDetector.normalizeWorkspaceURI(trimmedUri, isCloud: false),
                        repoPath: fetched.repoPath,
                        repoName: fetched.repoName,
                        branches: fetched.branches,
                        headCommit: fetched.headCommit,
                        fetchedAt: fetched.fetchedAt
                    )
                    if self.repoBranchesByKey[key] != normalized {
                        self.repoBranchesByKey[key] = normalized
                    }
                    self.setRepoBranchFailure(engineFailure, forKey: key)
                    self.syncProjectBranchMetadata(from: normalized, instanceUuid: instanceUuidOverride)
                    return normalized
                }
                if allowFallback, clientRef == nil, cached == nil || forceRefresh {
                    self.noteNobodyAnswers(forKey: key)
                } else {
                    self.setRepoBranchFailure(allowFallback ? nil : engineFailure, forKey: key)
                }
                return cached
            } catch where SheetListFailure.isCancellation(error) {
                return cached
            } catch {
                guard let self else { return cached }
                let channel = self.connectionChannel(of: instanceUuidOverride)
                self.setRepoBranchFailure(SheetListFailure.from(error, channel: channel), forKey: key)
                return cached
            }
        }
        inFlightRepoBranchTasks[key] = task
        return await task.value
    }

    /// Somebody waits and there is nobody to ask, so say why. A sign-in that has ended is the reason; that nobody
    /// answers says less than what the last load found out.
    private func noteNobodyAnswers(forKey key: String) {
        let known = failureWithoutClient
        let failure = known?.kind == .signIn ? known : repoBranchFailureByKey[key] ?? known
        setRepoBranchFailure(failure ?? SheetListFailure(kind: .noAnswer), forKey: key)
    }

    private func setRepoBranchFailure(_ failure: SheetListFailure?, forKey key: String) {
        if repoBranchFailureByKey[key] != failure {
            repoBranchFailureByKey[key] = failure
        }
    }

    /// Starts a periodic background refresh loop for a single selected local repository's branch catalog.
    /// Automatically cancels any previous loop when switching repositories or closing the sheet.
    public func startPeriodicRepoBranchRefresh(
        repoUri: String,
        instanceUuidOverride: String? = nil,
        interval: TimeInterval = RepoBranchesSnapshot.defaultPeriodicRefreshInterval,
        immediateIfStale: Bool = true
    ) {
        let trimmedUri = repoUri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !isVerificationMode,
              !trimmedUri.isEmpty,
              !AntigravityCloudDetector.isCloudWorkspaceURI(trimmedUri),
              interval > 0 else {
            stopPeriodicRepoBranchRefresh()
            return
        }
        let key = RepoBranchesSnapshot.cacheKey(repoUri: trimmedUri, instanceUuid: instanceUuidOverride)
        if activePeriodicBranchRepoKey == key,
           abs(activePeriodicBranchInterval - interval) < 0.01,
           repoBranchPeriodicRefreshTask != nil,
           !(repoBranchPeriodicRefreshTask?.isCancelled ?? true) {
            return
        }
        stopPeriodicRepoBranchRefresh()
        activePeriodicBranchRepoKey = key
        activePeriodicBranchInterval = interval
        repoBranchPeriodicRefreshTask = Task { @MainActor [weak self] in
            guard let self else { return }
            if immediateIfStale && self.isDeviceNetworkReachable {
                _ = await self.refreshRepoBranches(
                    repoUri: trimmedUri,
                    instanceUuidOverride: instanceUuidOverride,
                    forceRefresh: false,
                    freshTTL: RepoBranchesSnapshot.defaultCacheFreshTTL
                )
            }
            while !Task.isCancelled {
                let ns = UInt64(max(1.0, interval) * 1_000_000_000)
                try? await Task.sleep(nanoseconds: ns)
                guard !Task.isCancelled else { break }
                guard self.isDeviceNetworkReachable, (self.kmpEngine != nil || self.rpcClient != nil) else {
                    continue
                }
                let targetForShedding = instanceUuidOverride ?? self.activeLocalOriginInstanceUuid
                guard !self.shouldShedAuxiliaryMetadata(forTarget: targetForShedding) else {
                    continue
                }
                _ = await self.refreshRepoBranches(
                    repoUri: trimmedUri,
                    instanceUuidOverride: instanceUuidOverride,
                    forceRefresh: true
                )
            }
        }
    }

    public func stopPeriodicRepoBranchRefresh() {
        repoBranchPeriodicRefreshTask?.cancel()
        repoBranchPeriodicRefreshTask = nil
        activePeriodicBranchRepoKey = nil
        activePeriodicBranchInterval = 0
    }

    private func syncProjectBranchMetadata(
        from snapshot: RepoBranchesSnapshot,
        instanceUuid: String?
    ) {
        guard let currentBranch = snapshot.currentBranchName, !currentBranch.isEmpty else { return }
        let targetUri = AntigravityCloudDetector.normalizeWorkspaceURI(snapshot.repoUri, isCloud: false).lowercased()
        let orderedNames = snapshot.orderedBranches(defaultBranchHint: currentBranch).map(\.name)
        var changed = false
        var updated = projects
        for idx in updated.indices {
            let proj = updated[idx]
            guard proj.runtime != .cloud, !proj.isNoProject else { continue }
            let projUri = AntigravityCloudDetector.normalizeWorkspaceURI(proj.workspaceUri, isCloud: false).lowercased()
            let hostMatches: Bool = {
                guard let reqHost = instanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !reqHost.isEmpty,
                      let projHost = proj.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !projHost.isEmpty else {
                    return true
                }
                return reqHost.caseInsensitiveCompare(projHost) == .orderedSame
            }()
            if projUri == targetUri && hostMatches {
                let nextWorktrees = orderedNames.isEmpty ? proj.worktrees : orderedNames
                if proj.activeBranch != currentBranch || proj.worktrees != nextWorktrees {
                    updated[idx].activeBranch = currentBranch
                    updated[idx].worktrees = nextWorktrees
                    changed = true
                }
            }
        }
        if changed {
            projects = updated
        }
        var wsChanged = false
        var updatedWorkspaces = workspaces
        for idx in updatedWorkspaces.indices {
            let ws = updatedWorkspaces[idx]
            guard !ws.isCloud else { continue }
            let wsUri = AntigravityCloudDetector.normalizeWorkspaceURI(ws.workspaceUri, isCloud: false).lowercased()
            let hostMatches: Bool = {
                guard let reqHost = instanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !reqHost.isEmpty,
                      let wsHost = ws.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !wsHost.isEmpty else {
                    return true
                }
                return reqHost.caseInsensitiveCompare(wsHost) == .orderedSame
            }()
            if wsUri == targetUri && hostMatches {
                let nextWorktrees = orderedNames.isEmpty ? ws.worktrees : orderedNames
                if ws.activeBranch != currentBranch || ws.worktrees != nextWorktrees {
                    updatedWorkspaces[idx].activeBranch = currentBranch
                    updatedWorkspaces[idx].worktrees = nextWorktrees
                    wsChanged = true
                }
            }
        }
        if wsChanged {
            workspaces = updatedWorkspaces
        }
    }

}
