import Foundation

/// Derived UI projections, navigation, display options, conversation context menu, search, and @mentions.
extension AntigravitySessionStore {
    // MARK: - Computed Properties for Agents Home & Project Hub (`UE01`, `UE02`, `UE04`)

    public var currentWorkspace: WorkspaceInfo? {
        workspaces.first(where: { $0.workspaceUri == selectedWorkspaceUri }) ?? workspaces.first
    }

    public var selectedProject: ProjectWorkspace? {
        if AntigravityCloudDetector.isExplicitNoProjectSelection(selectedProjectId) {
            return nil
        }
        return projects.first(where: { $0.id == selectedProjectId }) ?? projects.first
    }

    public var availableWorktrees: [String] {
        selectedProject?.worktrees ?? currentWorkspace?.worktrees ?? ["main"]
    }

    /// Distinct paired local Mac/PC hosts (excluding Cloud placeholders, unpaired default,
    /// and stale Cloud Relay cache entries no longer returned by authoritative `ListInstances`).
    public var pairedLocalHosts: [RemoteHostInstance] {
        var seen = Set<String>()
        var result: [RemoteHostInstance] = []
        let authoritativeRelayIds: Set<String>? = (activeHost.channel == .cloudRelay && !availableRelayInstances.isEmpty)
            ? Set(availableRelayInstances.map(\.uuid))
            : nil
        let selectedLocalId: String? = {
            if case .localHost(let id, _) = selectedHostScope { return id }
            return nil
        }()
        for host in hosts where host.instanceId != "unpaired"
            && host.instanceId != "antigravity-cloud"
            && host.hostname.lowercased() != "cloud" {
            if let relayIds = authoritativeRelayIds,
               host.channel == .cloudRelay,
               !relayIds.contains(host.instanceId),
               host.instanceId != activeHost.instanceId,
               host.instanceId != selectedLocalId {
                continue
            }
            if seen.insert(host.instanceId).inserted {
                result.append(host)
            }
        }
        if result.isEmpty && hasPairedBackend && activeHost.instanceId != "unpaired" && activeHost.instanceId != "antigravity-cloud" {
            result.append(activeHost)
        }
        return result
    }

    /// Online paired desktop hosts for New Project creation, with authoritative live names.
    public func onlineLocalHostsForProjectCreation() -> [NewProjectOnlineHost] {
        if !hasPairedBackend {
            if isVerificationMode,
               activeHost.instanceId != "unpaired",
               activeHost.instanceId != "antigravity-cloud",
               activeHost.hostname.lowercased() != "cloud" {
                let name = activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
                return [
                    NewProjectOnlineHost(
                        instanceId: activeHost.instanceId,
                        displayName: name.isEmpty ? "Desktop" : name
                    )
                ]
            }
            return []
        }
        guard isDeviceNetworkReachable else { return [] }

        if activeHost.channel == .cloudRelay && !availableRelayInstances.isEmpty {
            var seen = Set<String>()
            return availableRelayInstances.compactMap { inst -> NewProjectOnlineHost? in
                guard inst.status.isReachable else { return nil }
                let uuid = inst.uuid.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !uuid.isEmpty, seen.insert(uuid).inserted else { return nil }
                let rawName = inst.name.trimmingCharacters(in: .whitespacesAndNewlines)
                let fallback = hosts.first(where: { $0.instanceId == uuid })?.hostname.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let resolved = rawName.isEmpty ? fallback : rawName
                guard !resolved.isEmpty else { return nil }
                return NewProjectOnlineHost(instanceId: uuid, displayName: resolved)
            }
        }

        return pairedLocalHosts.compactMap { host -> NewProjectOnlineHost? in
            guard isLocalHostOnline(instanceId: host.instanceId, hostname: host.hostname) else { return nil }
            let resolved = resolvedHostName(forInstanceUuid: host.instanceId, fallback: host.hostname)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return NewProjectOnlineHost(
                instanceId: host.instanceId,
                displayName: resolved.isEmpty ? "Desktop" : resolved
            )
        }
    }

    /// Resolves available targets and default selection for `CreateProjectSheetView`:
    /// - 0 online devices -> Cloud only (if online), never a fake "MacBook Pro"
    /// - 1 online device  -> Selected by default (unless scoped to Cloud), showing real device name
    /// - N online devices -> Default one selected (honoring active scope), switchable among online devices & Cloud
    public func resolveNewProjectTargets() -> NewProjectTargetResolution {
        let onlineHosts = onlineLocalHostsForProjectCreation()
        let cloudAvailable: Bool = {
            if !hasPairedBackend { return isVerificationMode }
            guard isDeviceNetworkReachable else { return false }
            if activeHost.channel == .cloudRelay {
                return (isCloudOnline || hasAnyOnlineLocalHost) && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }()
        return NewProjectTargetResolver.resolve(
            onlineHosts: onlineHosts,
            isCloudAvailable: cloudAvailable,
            preferredHostScope: selectedHostScope
        )
    }

    /// Resolves the currently reachable Cloud Relay instance backing `(instanceId, hostname)`,
    /// including Desktop restart / Cloud Relay UUID+suffix rotation (`sameHostFamily`) while
    /// preserving strict per-UUID isolation for separate devices sharing a plain display name.
    public func resolveReachableRelayInstance(instanceId: String?, hostname: String?) -> RelayInstanceInfo? {
        guard isDeviceNetworkReachable else { return nil }
        if activeHost.channel == .cloudRelay && isCloudReauthRequired {
            return nil
        }
        guard !availableRelayInstances.isEmpty else { return nil }
        let trimmedId = instanceId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let trimmedName = hostname?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""

        if !trimmedId.isEmpty,
           let exact = availableRelayInstances.first(where: { $0.uuid == trimmedId }) {
            if exact.status.isReachable {
                return exact
            }
            // Same physical machine after Desktop restart / Cloud Relay UUID rotation
            // (including suffix rotation or same machine-unique slug under a new UUID):
            // `matchesRotatedFamily` preserves strict per-UUID status for plain duplicate display names.
            let exactName = exact.name.trimmingCharacters(in: .whitespacesAndNewlines)
            let exactNameLower = exactName.lowercased()
            if !exactName.isEmpty,
               let rotated = availableRelayInstances.first(where: {
                   $0.uuid != exact.uuid && $0.status.isReachable
                       && $0.matchesRotatedFamily(as: exactName)
               }) {
                return rotated
            }
            let trimmedNameLower = trimmedName.lowercased()
            if !trimmedName.isEmpty && trimmedNameLower != exactNameLower,
               let rotated = availableRelayInstances.first(where: {
                   $0.uuid != exact.uuid && $0.status.isReachable
                       && $0.matchesRotatedFamily(as: trimmedName)
               }) {
                return rotated
            }
            return nil
        }
        if !trimmedName.isEmpty {
            if trimmedId.isEmpty {
                if let byName = availableRelayInstances.first(where: { $0.name == trimmedName && $0.status.isReachable }) {
                    return byName
                }
            }
            // When an explicit UUID was requested and is absent from `availableRelayInstances`,
            // ONLY allow confirmed same-machine UUID rotation (`matchesRotatedFamily`), never plain
            // duplicate display names like two separate "MacBook Pro" machines.
            if let byRotated = availableRelayInstances.first(where: {
                $0.status.isReachable && $0.matchesRotatedFamily(as: trimmedName)
            }) {
                return byRotated
            }
        }
        if !trimmedId.isEmpty || !trimmedName.isEmpty {
            return nil
        }
        return availableRelayInstances.first(where: { $0.uuid == activeHost.instanceId && $0.status.isReachable })
    }

    /// Evaluates whether a specific local host (by `instanceId` and/or `hostname`) is currently online,
    /// without falsely falling back to a different device's status.
    public func isLocalHostOnline(instanceId: String?, hostname: String?) -> Bool {
        guard isDeviceNetworkReachable else { return false }
        if activeHost.channel == .cloudRelay && isCloudReauthRequired {
            return false
        }
        let trimmedId = instanceId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let trimmedName = hostname?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""

        if activeHost.channel == .cloudRelay && !availableRelayInstances.isEmpty {
            return resolveReachableRelayInstance(instanceId: trimmedId, hostname: trimmedName) != nil
        }

        if !trimmedId.isEmpty {
            if let matched = hosts.first(where: { $0.instanceId == trimmedId }) {
                return matched.isOnline && (matched.channel == .cloudRelay || isLiveBackendConnected)
            }
            // Explicit UUID not found in hosts (or empty relay list): unknown target MUST NOT inherit
            // another device's (`activeHost`) online state.
            return false
        }
        if !trimmedName.isEmpty {
            let nameMatches = hosts.filter { $0.hostname == trimmedName }
            if !nameMatches.isEmpty {
                return nameMatches.contains { $0.isOnline && ($0.channel == .cloudRelay || isLiveBackendConnected) }
            }
            return false
        }
        return isLiveBackendConnected && activeHost.isOnline
    }

    /// Evaluates whether the host backing a specific conversation summary is currently online.
    public func isSummaryHostOnline(_ summary: CascadeSummary?) -> Bool {
        guard hasPairedBackend else { return true }
        guard isDeviceNetworkReachable else { return false }
        if let summary, isSummaryCloudRuntime(summary) {
            if activeHost.channel == .cloudRelay {
                return (isCloudOnline || hasAnyOnlineLocalHost) && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }
        return isLocalHostOnline(
            instanceId: summary?.originInstanceUuid,
            hostname: summary?.originHostName
        )
    }

    /// Evaluates whether queued Outbox turns for `summary` (defaults to `activeSummary`) can be
    /// replayed right now. Resolves the specific conversation's target host (Cloud vs local Desktop
    /// instance) rather than only checking `activeHost.isOnline`, so an offline local PC behind an
    /// online Cloud Relay never falsely displays "Queued · Retrying…" / "Send now", while Antigravity
    /// Cloud outbox turns still replay when all local Macs are offline.
    public func canReplayQueuedMessageNow(for summary: CascadeSummary? = nil) -> Bool {
        guard hasPairedBackend, isDeviceNetworkReachable else {
            return false
        }
        let resolvedSummary = summary ?? activeSummary
        if let resolvedSummary {
            if isSummaryCloudRuntime(resolvedSummary) {
                return isSummaryHostOnline(resolvedSummary)
            }
            return isLiveBackendConnected && isSummaryHostOnline(resolvedSummary)
        }
        if isActiveSessionCloud {
            if activeHost.channel == .cloudRelay {
                return (isCloudOnline || hasAnyOnlineLocalHost) && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }
        return isLiveBackendConnected && isLocalHostOnline(
            instanceId: selectedProject?.originInstanceUuid,
            hostname: selectedProject?.hostName
        )
    }

    /// Returns `true` when `cascadeId` was newly created locally in this session and has not synced server steps yet.
    public func isLocallyCreatedEmptyCascade(_ cascadeId: String) -> Bool {
        locallyCreatedEmptyCascadeIds.contains(cascadeId)
    }

    /// Matches client-side optimistic draft IDs (`cascade-new-*` or 12-char `cas-<8hex>`).
    /// Never matches real server UUIDs or ESDD fixture IDs like `cas-rate-limiter`.
    public static func isOptimisticLocalDraftId(_ cascadeId: String) -> Bool {
        if cascadeId.hasPrefix("cascade-new-") { return true }
        guard cascadeId.count == 12, cascadeId.hasPrefix("cas-") else { return false }
        let suffix = cascadeId.dropFirst(4)
        return suffix.allSatisfy { $0.isHexDigit }
    }

    /// Returns `true` for a persisted summary that represents an unsent empty local draft
    /// (zero steps and not actively running/pending/failed).
    internal static func isUnsentPersistedLocalDraft(_ summary: CascadeSummary) -> Bool {
        guard isOptimisticLocalDraftId(summary.cascadeId) else { return false }
        return summary.stepCount <= 0
            && summary.status != .inProgress
            && summary.status != .pending
            && summary.status != .error
    }

    /// Returns `true` ONLY for an unsent brand-new conversation created on this device
    /// (empty draft ID, optimistic `cas-*`/`cascade-new-*` ID, or tracked in `locallyCreatedEmptyCascadeIds`
    /// with no sent messages or optimistic send in flight).
    /// Unlike `isBrandNewEmptyCascade(_:)`, this never matches unhydrated historical server conversations
    /// whose `stepCount == 0` before `GetConversation` completes.
    public func isUnsentLocalNewConversation(_ cascadeId: String) -> Bool {
        if cascadeId.isEmpty {
            return true
        }
        // Fast-path before touching `@Observable` step caches so rendering synced conversations
        // in the drawer never registers a spurious observation dependency on `stepsByCascadeId`.
        let isLocalDraftCandidate =
            (cascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cascadeId))
            || cascadeId.hasPrefix("cascade-new-")
            || locallyCreatedEmptyCascadeIds.contains(cascadeId)
        guard isLocalDraftCandidate else {
            return false
        }
        if lastFailedSendByCascadeId[cascadeId] != nil || retryingOutboxByCascadeId[cascadeId] != nil {
            return false
        }
        let withinOptimisticSend = optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false
        if withinOptimisticSend {
            return false
        }
        guard (stepsByCascadeId[cascadeId] ?? []).isEmpty else {
            return false
        }
        if let summary = summaries.first(where: { $0.cascadeId == cascadeId }),
           summary.stepCount > 0 || summary.status == .inProgress || summary.status == .pending || summary.status == .error {
            return false
        }
        return true
    }

    /// Cancels any active conversation step polling task and clears stale loading/error indicators.
    internal func cancelActiveStepSyncAndResetLoading() {
        stepPollingTask?.cancel()
        stepPollingTask = nil
        activeStepSyncCascadeId = nil
        activeStepSyncPollsUntilIdle = false
        isSleepingBetweenStepPolls = false
        pendingStreamResyncCascadeId = nil
        stepSyncGeneration &+= 1
        isLoadingSteps = false
        isSyncingLatestSteps = false
        if let failed = lastFailedSendByCascadeId[activeCascadeId] {
            stepLoadErrorText = Self.formatSendBannerMessage(failed.errorMessage)
        } else {
            stepLoadErrorText = nil
        }
    }

    /// Returns `true` when `cascadeId` is a brand-new local/unsynced empty conversation (rather than an
    /// existing historical conversation whose steps failed or returned empty).
    public func isBrandNewEmptyCascade(_ cascadeId: String) -> Bool {
        if swarmWorkerRoutes[cascadeId] != nil { return false }
        if cascadeId.isEmpty {
            return true
        }
        if cascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cascadeId) {
            return true
        }
        if locallyCreatedEmptyCascadeIds.contains(cascadeId) {
            return true
        }
        let stepsEmpty = (stepsByCascadeId[cascadeId] ?? []).isEmpty
        if let summary = summaries.first(where: { $0.cascadeId == cascadeId }) {
            return summary.stepCount == 0 && summary.needsTitleHydration && stepsEmpty
        }
        return stepsEmpty
    }

    /// True while a scoped conversation/workspace refresh is in flight for the currently selected host scope.
    public var isRefreshingSelectedHost: Bool {
        if refreshingHostScopeKeys.contains(selectedHostScope.id) {
            return true
        }
        if case .localHost = selectedHostScope,
           refreshingHostScopeKeys.contains(AgentsHostFilterScope.allHosts.id) {
            return true
        }
        return false
    }

    /// Unified drawer-level syncing flag covering initial handshake, host switching,
    /// background/foreground full sync, and scoped drawer refresh.
    public var isDrawerSyncing: Bool {
        guard !isVerificationMode, hasPairedBackend else { return false }
        return isConnectingToBackend
            || isSwitchingHost
            || isRefreshingSummaries
            || isRefreshingSelectedHost
    }

    /// True while a scoped refresh is in flight for the specified local host.
    public func isRefreshingHost(instanceId: String?, hostname: String?) -> Bool {
        let trimmedId = instanceId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !trimmedId.isEmpty {
            let scopeKey = AgentsHostFilterScope.localHost(id: trimmedId, name: hostname ?? trimmedId).id
            if refreshingHostScopeKeys.contains(scopeKey) {
                return true
            }
        }
        return refreshingHostScopeKeys.contains(AgentsHostFilterScope.allHosts.id)
    }

    /// Evaluates whether a conversation summary belongs to `scope` (defaults to `selectedHostScope`).
    public func summaryMatchesHostScope(
        _ s: CascadeSummary,
        scope: AgentsHostFilterScope? = nil
    ) -> Bool {
        let activeScope = scope ?? selectedHostScope
        switch activeScope {
        case .allHosts:
            return true
        case .antigravityCloud:
            return s.isCloud
        case .localHost(let id, let name):
            guard !s.isCloud else { return false }
            let localHosts = pairedLocalHosts
            if localHosts.count <= 1 {
                if let originId = s.originInstanceUuid, !originId.isEmpty {
                    return originId == id || originId == activeHost.instanceId || s.originHostName == name
                }
                return true
            }
            if let originId = s.originInstanceUuid, !originId.isEmpty {
                if originId == id { return true }
                // Never bleed across two separate same-name devices when both carry explicit UUIDs.
                return false
            }
            if let originHost = s.originHostName, !originHost.isEmpty {
                return originHost == name
            }
            return activeHost.instanceId == id || activeHost.hostname == name
        }
    }

    /// Evaluates whether a project workspace card belongs to `scope` (defaults to `selectedHostScope`).
    public func projectMatchesHostScope(
        _ proj: ProjectWorkspace,
        scope: AgentsHostFilterScope? = nil
    ) -> Bool {
        let activeScope = scope ?? selectedHostScope
        switch activeScope {
        case .allHosts:
            return true
        case .antigravityCloud:
            return proj.runtime == .cloud
        case .localHost(let id, let name):
            guard proj.runtime != .cloud else { return false }
            let localHosts = pairedLocalHosts
            if localHosts.count <= 1 {
                if let originId = proj.originInstanceUuid, !originId.isEmpty {
                    return originId == id || originId == activeHost.instanceId || proj.hostName == name
                }
                return true
            }
            if let originId = proj.originInstanceUuid, !originId.isEmpty {
                if originId == id { return true }
                // Never bleed across two separate same-name devices when both carry explicit UUIDs.
                return false
            }
            if !proj.hostName.isEmpty {
                return proj.hostName == name
            }
            return activeHost.instanceId == id || activeHost.hostname == name
        }
    }

    /// Ensures `selectedProjectId` and `selectedWorkspaceUri` point to a repository belonging to
    /// `selectedHostScope` so switching devices immediately updates the composer's selected repository,
    /// while preserving explicit user selections (including "No Project") across refreshes, host switches,
    /// cold launches, and Cloud Relay reconnects.
    public func reconcileSelectedProjectForCurrentHostScope(isHostScopeSwitch: Bool = false) {
        if AntigravityCloudDetector.isExplicitNoProjectSelection(selectedProjectId) {
            selectedProjectId = AntigravityCloudDetector.noProjectDisplayName
            selectedWorkspaceUri = ""
            selectedProjectIsFallback = false
            return
        }
        let isCloudOnlyAllHosts = (selectedHostScope == .allHosts) && isCloudOnlyConnected
        let scopedNonEmpty = projects.filter { projectMatchesHostScope($0) && !$0.isNoProject }

        func findMatchingProject(_ rawId: String) -> ProjectWorkspace? {
            let trimmed = rawId.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty, !AntigravityCloudDetector.isNoProjectSlug(trimmed) else { return nil }
            if let exact = scopedNonEmpty.first(where: { $0.id == trimmed }) {
                return exact
            }
            let lower = trimmed.lowercased()
            let wantCloud = lower.hasPrefix("cloud:")
            let stripped = AntigravityCloudDetector.stripProjectScopePrefix(trimmed)
            guard !stripped.isEmpty else { return nil }
            let runtimeMatches = scopedNonEmpty.filter {
                ($0.runtime == .cloud) == wantCloud
                    && $0.name.caseInsensitiveCompare(stripped) == .orderedSame
            }
            if runtimeMatches.count == 1 {
                return runtimeMatches[0]
            }
            if !lower.hasPrefix("host:") && !wantCloud {
                let nameMatches = scopedNonEmpty.filter {
                    $0.name.caseInsensitiveCompare(stripped) == .orderedSame
                }
                if nameMatches.count == 1 {
                    return nameMatches[0]
                }
            }
            return nil
        }

        let currentMatched = findMatchingProject(selectedProjectId)
        let currentUsableInScope: Bool = {
            guard let currentMatched else { return false }
            if isCloudOnlyAllHosts && currentMatched.runtime != .cloud {
                return !selectedProjectIsFallback && !isHostScopeSwitch
            }
            return !isStrandedDefaultProject(currentMatched)
        }()
        if !isHostScopeSwitch && !selectedProjectIsFallback, currentUsableInScope, let currentMatched {
            if selectedProjectId != currentMatched.id {
                selectedProjectId = currentMatched.id
            }
            if selectedWorkspaceUri != currentMatched.workspaceUri {
                selectedWorkspaceUri = currentMatched.workspaceUri
            }
            return
        }

        if let persistedId = loadPersistedSelectedProjectId(for: selectedHostScope) {
            if AntigravityCloudDetector.isExplicitNoProjectSelection(persistedId) {
                selectedProjectId = AntigravityCloudDetector.noProjectDisplayName
                selectedWorkspaceUri = ""
                selectedProjectIsFallback = false
                return
            }
            if let persistedMatched = findMatchingProject(persistedId),
               (!isCloudOnlyAllHosts || persistedMatched.runtime == .cloud) {
                selectedProjectId = persistedMatched.id
                selectedWorkspaceUri = persistedMatched.workspaceUri
                selectedProjectIsFallback = false
                return
            }
        }

        if currentUsableInScope, let currentMatched {
            if selectedProjectId != currentMatched.id {
                selectedProjectId = currentMatched.id
            }
            if selectedWorkspaceUri != currentMatched.workspaceUri {
                selectedWorkspaceUri = currentMatched.workspaceUri
            }
            return
        }

        if let preferred = defaultProject(in: scopedNonEmpty) {
            selectedProjectId = preferred.id
            selectedWorkspaceUri = preferred.workspaceUri
            selectedProjectIsFallback = true
            return
        }
        if hasPairedBackend || isLiveBackendConnected {
            if !selectedProjectId.isEmpty { selectedProjectId = "" }
            if !selectedWorkspaceUri.isEmpty { selectedWorkspaceUri = "" }
            selectedProjectIsFallback = true
        }
    }

    /// Evaluates whether the backing runtime/host for `summary` is currently reachable.
    /// Returns `true` when unpaired (fixtures / standalone unit tests) and checks Cloud vs local host
    /// reachability individually when paired so offline cached host shards never spoof live runs.
    public func isHostOnline(for summary: CascadeSummary) -> Bool {
        guard hasPairedBackend else { return true }
        guard isDeviceNetworkReachable else { return false }
        if summary.isCloud {
            if activeHost.channel == .cloudRelay {
                return isCloudOnline && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }
        return isLocalHostOnline(
            instanceId: summary.originInstanceUuid,
            hostname: summary.originHostName
        )
    }

    /// True when at least one non-archived conversation on a currently reachable host
    /// (or any conversation in offline ESDD verification mode) is actively running or awaiting approval.
    public var hasActiveLiveTasks: Bool {
        summaries.contains { summary in
            !summary.isArchived
                && (isVerificationMode || isHostOnline(for: summary))
                && (summary.status == .waiting
                    || summary.status == .blocked
                    || summary.status == .inProgress
                    || summary.status == .pending)
        }
    }

    internal var hasActiveCloudLiveTasks: Bool {
        summaries.contains { summary in
            !summary.isArchived
                && summary.isCloud
                && (isVerificationMode || isHostOnline(for: summary))
                && (summary.status == .waiting
                    || summary.status == .blocked
                    || summary.status == .inProgress
                    || summary.status == .pending)
        }
    }

    /// Returns true when active live tasks require full local+cloud polling at `activeLiveSyncInterval`
    /// (Direct LAN, unhealthy summary push stream, or multi-host Cloud Relay exceeding the 2-stream cap).
    /// When Cloud Relay has a healthy `JetboxSubscribeToSummaries` push stream covering all reachable local hosts,
    /// active local runs receive real-time push deltas without firing heavy 10s `GetAllCascadeTrajectories` snapshots.
    internal func needsActiveLocalFullSyncPolling(
        isRelay: Bool,
        streamHealthy: Bool,
        reachableLocalCount: Int
    ) -> Bool {
        guard hasActiveLiveTasks else { return false }
        guard isRelay else { return true }
        return !streamHealthy || reachableLocalCount > 2
    }

    /// Unified waiting-approval summaries shared by Home cards, Home count, Sidebar badges, and Activity views.
    public func waitingApprovalSummaries(
        for scope: AgentsHostFilterScope,
        applyHostScope: Bool = true
    ) -> [CascadeSummary] {
        summaries
            .filter { summary in
                !summary.isArchived
                    && !isUnsentLocalNewConversation(summary.cascadeId)
                    && approvalSyncCoordinator.isSummaryWaitingForApproval(summary)
                    && (!applyHostScope || summaryMatchesHostScope(summary, scope: scope))
            }
            .sorted { $0.updatedAt < $1.updatedAt }
    }

    /// Unified Running summaries for Home, strictly excluding any conversation currently
    /// awaiting user approval so a conversation never appears simultaneously in Needs You and Running.
    /// Includes the conversations that ran when their computer was lost: `homeRunningRowState(for:)` says so.
    public func runningHomeSummaries(
        for scope: AgentsHostFilterScope,
        applyHostScope: Bool = true
    ) -> [CascadeSummary] {
        let waitingIds = Set(waitingApprovalSummaries(for: scope, applyHostScope: applyHostScope).map(\.cascadeId))
        return summaries
            .filter { summary in
                !summary.isArchived
                    && !waitingIds.contains(summary.cascadeId)
                    && !isUnsentLocalNewConversation(summary.cascadeId)
                    && (summary.isEffectivelyRunning || summary.wasRunningWhenHostWasLost)
                    && (!applyHostScope || summaryMatchesHostScope(summary, scope: scope))
            }
            .sorted { $0.updatedAt > $1.updatedAt }
    }

    /// Counts only what is known to run, unlike the rows on Home.
    public func runningCount(for scope: AgentsHostFilterScope) -> Int {
        runningHomeSummaries(for: scope).filter(\.isEffectivelyRunning).count
    }

    public func needsYouCount(for scope: AgentsHostFilterScope) -> Int {
        waitingApprovalSummaries(for: scope).count
    }

    /// Unified Home `Unread` summaries matching `SidebarTaskStatusHelper.isUnreadConversation`
    /// (`isUnread`, not archived, not waiting for approval, and not running/pending/background-working).
    /// Includes both completed (`DONE`/`UNSPECIFIED`) and failed (`ERROR`/`CANCELLED`) unread turns,
    /// sorted most recently finished first. Pure in-memory O(S) projection with zero network calls.
    public func unreadHomeSummaries(
        for scope: AgentsHostFilterScope,
        applyHostScope: Bool = true
    ) -> [CascadeSummary] {
        let waitingIds = Set(waitingApprovalSummaries(for: scope, applyHostScope: applyHostScope).map(\.cascadeId))
        let failedSendIds = Set(lastFailedSendByCascadeId.keys)
        let retryingSendIds = Set(retryingOutboxByCascadeId.keys)
        return summaries
            .filter { summary in
                !summary.isArchived
                    && !waitingIds.contains(summary.cascadeId)
                    && !summary.wasRunningWhenHostWasLost
                    && !isUnsentLocalNewConversation(summary.cascadeId)
                    && (!applyHostScope || summaryMatchesHostScope(summary, scope: scope))
                    && SidebarTaskStatusHelper.isUnreadConversation(
                        summary,
                        hasFailedSend: failedSendIds.contains(summary.cascadeId),
                        isRetryingSend: retryingSendIds.contains(summary.cascadeId)
                    )
            }
            .sorted { $0.updatedAt > $1.updatedAt }
    }

    public func unreadHomeCount(for scope: AgentsHostFilterScope, applyHostScope: Bool = true) -> Int {
        unreadHomeSummaries(for: scope, applyHostScope: applyHostScope).count
    }

    /// Evaluates live business-sync health for the active/selected host scope.
    public var currentTargetHostSyncHealth: HostSyncHealth {
        _ = syncHealthRevision
        let targetHostId: String
        switch selectedHostScope {
        case .localHost(let id, _):
            targetHostId = id.isEmpty ? activeHost.instanceId : id
        case .antigravityCloud:
            targetHostId = "cloud"
        case .allHosts:
            targetHostId = activeHost.instanceId.isEmpty ? "default-host" : activeHost.instanceId
        }
        var snapshot = hostSyncHealthTracker.snapshot(hostId: targetHostId)
        snapshot.syncState = displaySyncState(for: selectedHostScope)
        return snapshot
    }

    /// Returns true when a Running conversation's steps/approvals have not been verified recently
    /// or its host's business sync state is stale/degraded.
    public func isRunningConversationStale(_ summary: CascadeSummary, now: Date = Date()) -> Bool {
        guard summary.isEffectivelyRunning else { return false }
        let hostId = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveHost = (hostId?.isEmpty == false) ? hostId! : (summary.isCloud ? "cloud" : activeHost.instanceId)
        // When KMP engine owns sync health, mirror Android's host-level stale/degraded check
        // so Swift's inactive local ApprovalSyncCoordinator never strands Home rows on "Updated now · Syncing".
        if kmpEngine != nil {
            let resolvedKey = resolveReachableRelayInstance(
                instanceId: effectiveHost,
                hostname: summary.originHostName ?? ""
            )?.uuid ?? effectiveHost
            if let kmpState = kmpDisplayStatusByHost[resolvedKey] ?? kmpDisplayStatusByHost[effectiveHost] {
                return kmpState == .stale || kmpState == .degraded || kmpState == .reconnecting
            }
            if isSummaryStreamHealthy && now.timeIntervalSince(lastBackendActivityAt) <= 30.0 {
                return false
            }
        }
        let health = hostSyncHealthTracker.snapshot(hostId: effectiveHost)
        if health.syncState == .stale || health.syncState == .degraded {
            return true
        }
        if let conv = approvalSyncCoordinator.conversationSyncRecord(hostId: effectiveHost, cascadeId: summary.cascadeId) {
            if conv.homePresentation == "stale-running" { return true }
            if let lastVerified = conv.lastStepVerifiedAt,
               now.timeIntervalSince(lastVerified) > ApprovalSyncCoordinator.defaultRunningPriorityVerifyStaleSeconds {
                return true
            }
        }
        return false
    }

    public func recordHomeRenderedApprovals(_ renderedCascadeIds: Set<String>) {
        let targetHostId: String
        switch selectedHostScope {
        case .localHost(let id, _):
            targetHostId = id.isEmpty ? activeHost.instanceId : id
        case .antigravityCloud:
            targetHostId = "cloud"
        case .allHosts:
            targetHostId = activeHost.instanceId.isEmpty ? "default-host" : activeHost.instanceId
        }
        approvalSyncCoordinator.recordHomeRenderedApprovals(
            hostId: targetHostId,
            renderedCascadeIds: renderedCascadeIds
        )
    }

    /// Single source of truth for merging incoming summaries without allowing `RUNNING` or incomplete
    /// delta summaries to wipe confirmed `WAITING` approvals, `pendingInteractionTitle`, or `pendingWaitingSteps`.
    internal func applyApprovalPreservingSummaryMerge(
        existing: CascadeSummary,
        merged: inout CascadeSummary,
        incoming: CascadeSummary,
        stepCountAdvanced: Bool,
        timestampAdvanced: Bool,
        fromAuthoritativeKmp: Bool = false
    ) {
        let cid = merged.cascadeId
        let heldOutcome = holdAcknowledgedSummaryApproval(cascadeId: cid, summary: merged)
        if heldOutcome.held {
            merged = heldOutcome.summary
            return
        }
        let effectiveHost = merged.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
            ?? existing.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
            ?? (merged.isCloud || existing.isCloud ? "cloud" : activeHost.instanceId)
        if fromAuthoritativeKmp {
            let kmpClearedWaiting = incoming.status != .waiting
                && incoming.status != .blocked
                && incoming.pendingWaitingSteps.isEmpty
                && (incoming.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            if kmpClearedWaiting {
                stepConfirmedWaitingCascadeIds.remove(cid)
                stepConfirmedWaitingCascadeIds.remove(existing.cascadeId)
                approvalSyncCoordinator.reconcileAuthoritativeClearedSummary(
                    hostId: effectiveHost,
                    cascadeId: cid
                )
                if existing.cascadeId != cid {
                    approvalSyncCoordinator.reconcileAuthoritativeClearedSummary(
                        hostId: effectiveHost,
                        cascadeId: existing.cascadeId
                    )
                }
            }
            return
        }
        let isTrackedByCoordinator = approvalSyncCoordinator.hasPendingApproval(cascadeId: cid, hostId: effectiveHost)
            || approvalSyncCoordinator.hasPendingApproval(cascadeId: existing.cascadeId, hostId: effectiveHost)
        let isStepConfirmedWaiting = stepConfirmedWaitingCascadeIds.contains(cid)
            || stepConfirmedWaitingCascadeIds.contains(existing.cascadeId)
        let loadedSteps = stepsByCascadeId[cid] ?? stepsByCascadeId[existing.cascadeId] ?? []
        let ignoredOptimistic = unconfirmedOptimisticStepIndices(for: cid)
            .union(unconfirmedOptimisticStepIndices(for: existing.cascadeId))
        let activeExistingPendingSteps = existing.pendingWaitingSteps.filter { ws in
            ws.isWaitingForUser
                && !CascadeStep.isResolvedOrSupersededMainWaitingStep(
                    ws,
                    in: loadedSteps,
                    ignoringStepIndices: ignoredOptimistic
                )
        }
        let existingHadWaiting = existing.status == .waiting
            || existing.status == .blocked
            || !activeExistingPendingSteps.isEmpty
            || isTrackedByCoordinator
        let incomingIsNonTerminalRunningOrUnspecified = incoming.status == .unspecified
            || incoming.status == .inProgress
            || incoming.status == .pending
        let isAuthoritativeTerminal = incoming.status == .done
            || incoming.status == .error
            || incoming.status == .cancelled

        let preserveWaiting = existingHadWaiting
            && (isTrackedByCoordinator || isStepConfirmedWaiting || !activeExistingPendingSteps.isEmpty)
            && incomingIsNonTerminalRunningOrUnspecified

        if preserveWaiting {
            merged.status = existing.status == .blocked ? .blocked : .waiting
        } else if isAuthoritativeTerminal && !isTrackedByCoordinator {
            stepConfirmedWaitingCascadeIds.remove(cid)
            stepConfirmedWaitingCascadeIds.remove(existing.cascadeId)
        }

        if merged.pendingWaitingSteps.isEmpty && (merged.status == .waiting || merged.status == .blocked) {
            merged.pendingWaitingSteps = activeExistingPendingSteps
            merged.blockedSubagentCount = max(
                merged.blockedSubagentCount,
                activeExistingPendingSteps.filter(\.isSubagentWaitingStep).count
            )
        }
        if merged.status == .waiting || merged.status == .blocked {
            merged.pendingInteractionTitle = incoming.pendingInteractionTitle
                ?? merged.pendingInteractionTitle
                ?? existing.pendingInteractionTitle
        }
    }

    /// Single source of truth for merging v2.42+ activity state (`notFullyIdle`, `hasActivity`,
    /// `hasRunningSubagents`, `backgroundTaskCount`) so non-Jetbox REST snapshots
    /// (`hasAuthoritativeActivityState == false`) or stale peer IDLE frames never momentarily
    /// wipe active background/subagent runs off Home.
    internal func applyActivityStatePreservingMerge(
        existing: CascadeSummary,
        merged: inout CascadeSummary,
        incoming: CascadeSummary,
        preserveStalePeerIdle: Bool = false
    ) {
        let isTerminalErrorOrCancel = merged.status == .error || merged.status == .cancelled
        if isTerminalErrorOrCancel {
            merged.notFullyIdle = false
            merged.hasActivity = false
            merged.hasRunningSubagents = false
            merged.backgroundTaskCount = 0
        } else if preserveStalePeerIdle
            || (!incoming.hasAuthoritativeActivityState && existing.hasAuthoritativeActivityState) {
            merged.notFullyIdle = existing.notFullyIdle
            merged.hasActivity = existing.hasActivity
            merged.hasRunningSubagents = existing.hasRunningSubagents
            merged.backgroundTaskCount = existing.backgroundTaskCount
        }
        merged.wasRunningWhenHostWasLost = existing.wasRunningWhenHostWasLost
            && merged.isIdleRunStatus
            && !incoming.hasExplicitStatus
            && !incoming.hasAuthoritativeActivityState
        merged.hasAuthoritativeActivityState = existing.hasAuthoritativeActivityState || incoming.hasAuthoritativeActivityState
    }

    public func unreadCount(for scope: AgentsHostFilterScope) -> Int {
        summaries.filter {
            !$0.isArchived && summaryMatchesHostScope($0, scope: scope) && $0.isUnread
        }.count
    }

    public var runningCount: Int {
        runningCount(for: selectedHostScope)
    }

    public var runningCascadeCount: Int { runningCount }

    public var needsYouCount: Int {
        needsYouCount(for: selectedHostScope)
    }

    public var waitingApprovalCount: Int { needsYouCount }

    public var unreadCount: Int {
        unreadCount(for: selectedHostScope)
    }

    internal static func projectScopePersistenceKey(for scope: AgentsHostFilterScope) -> String {
        switch scope {
        case .allHosts:
            return "all"
        case .antigravityCloud:
            return "cloud"
        case .localHost(let id, let name):
            let normName = name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let normId = id.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            return "local:\(normName.isEmpty ? normId : normName)"
        }
    }

    internal func loadPersistedSelectedProjectMap() -> [String: String] {
        guard !isVerificationMode,
              let raw = preferencesStore.string(forKey: Self.selectedProjectByScopeDefaultsKey),
              let decoded = try? JSONDecoder().decode([String: String].self, from: Data(raw.utf8)) else {
            return [:]
        }
        return decoded
    }

    internal func persistSelectedProjectForCurrentScope(_ projectId: String) {
        guard !isVerificationMode else { return }
        let trimmed = projectId.trimmingCharacters(in: .whitespacesAndNewlines)
        var map = loadPersistedSelectedProjectMap()
        let key = Self.projectScopePersistenceKey(for: selectedHostScope)
        if trimmed.isEmpty {
            map.removeValue(forKey: key)
        } else {
            map[key] = trimmed
            map["__last__"] = trimmed
        }
        if let data = try? JSONEncoder().encode(map),
           let json = String(data: data, encoding: .utf8) {
            preferencesStore.set(json, forKey: Self.selectedProjectByScopeDefaultsKey)
        }
    }

    internal func loadPersistedSelectedProjectId(for scope: AgentsHostFilterScope? = nil) -> String? {
        guard !isVerificationMode else { return nil }
        let target = scope ?? selectedHostScope
        let map = loadPersistedSelectedProjectMap()
        let key = Self.projectScopePersistenceKey(for: target)
        if let exact = map[key], !exact.isEmpty {
            return exact
        }
        if target == .allHosts, let last = map["__last__"], !last.isEmpty {
            return last
        }
        return nil
    }

    internal func clearPersistedSelectedProjects() {
        guard !isVerificationMode else { return }
        preferencesStore.set(nil, forKey: Self.selectedProjectByScopeDefaultsKey)
    }

    internal func persistSelectedHostScope() {
        guard !isVerificationMode else { return }
        if let data = try? JSONEncoder().encode(selectedHostScope),
           let json = String(data: data, encoding: .utf8) {
            preferencesStore.set(json, forKey: Self.selectedHostScopeDefaultsKey)
        }
    }

    internal func loadPersistedSelectedHostScope() -> AgentsHostFilterScope? {
        guard !isVerificationMode,
              let raw = preferencesStore.string(forKey: Self.selectedHostScopeDefaultsKey),
              let decoded = try? JSONDecoder().decode(AgentsHostFilterScope.self, from: Data(raw.utf8)) else {
            return nil
        }
        return decoded
    }

    internal func reconcileSelectedHostScopeWithHosts() {
        guard case .localHost(let selectedId, let selectedName) = selectedHostScope else { return }
        let selectedNameTrimmed = selectedName.trimmingCharacters(in: .whitespacesAndNewlines)
        let selectedNameLower = selectedNameTrimmed.lowercased()

        func rotatedOnlineFamilyReplacement(for referenceName: String, excludingUuid: String) -> RelayInstanceInfo? {
            let refTrimmed = referenceName.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !refTrimmed.isEmpty else { return nil }
            return availableRelayInstances.first(where: { inst in
                inst.uuid != excludingUuid
                    && inst.status.isReachable
                    && inst.matchesRotatedFamily(as: refTrimmed)
            })
        }

        if let exact = hosts.first(where: { $0.instanceId == selectedId }) {
            let exactOnline = exact.isOnline
                && (availableRelayInstances.isEmpty
                    || availableRelayInstances.contains(where: { $0.uuid == exact.instanceId && $0.status.isReachable }))
            if !exactOnline {
                if let rotated = rotatedOnlineFamilyReplacement(for: exact.hostname, excludingUuid: exact.instanceId)
                    ?? rotatedOnlineFamilyReplacement(for: selectedNameTrimmed, excludingUuid: exact.instanceId) {
                    selectedHostScope = .localHost(id: rotated.uuid, name: rotated.name)
                    persistSelectedHostScope()
                    return
                }
            }
            if exact.hostname != selectedName {
                selectedHostScope = .localHost(id: exact.instanceId, name: exact.hostname)
            }
            return
        }
        if let byName = hosts.first(where: { $0.hostname == selectedName }) {
            let byNameOnline = byName.isOnline
                && (availableRelayInstances.isEmpty
                    || availableRelayInstances.contains(where: { $0.uuid == byName.instanceId && $0.status.isReachable }))
            if !byNameOnline,
               let rotated = rotatedOnlineFamilyReplacement(for: byName.hostname, excludingUuid: byName.instanceId) {
                selectedHostScope = .localHost(id: rotated.uuid, name: rotated.name)
                persistSelectedHostScope()
                return
            }
            selectedHostScope = .localHost(id: byName.instanceId, name: byName.hostname)
            return
        }
        if !selectedNameLower.isEmpty,
           let familyOnline = availableRelayInstances.first(where: {
               $0.status.isReachable && $0.sameHostFamily(as: selectedNameTrimmed)
           }) {
            selectedHostScope = .localHost(id: familyOnline.uuid, name: familyOnline.name)
            persistSelectedHostScope()
        }
    }

    /// Filtered and sorted conversation summaries driven by `quickFilter`, `displayOptions`, and `searchQuery`.
    public var filteredSummaries: [CascadeSummary] {
        let searchTokens = ConversationSearchMatcher.tokenize(searchQuery)
        let normalizedSearchQuery = searchTokens.joined(separator: " ")
        let hasSearchQuery = !searchTokens.isEmpty

        let scored: [(summary: CascadeSummary, score: Int)] = summaries.compactMap { summary in
            if displayOptions.archivedOnly {
                if !summary.isArchived { return nil }
            } else {
                if summary.isArchived { return nil }
            }
            if let branch = selectedWorktreeFilter, !branch.isEmpty, summary.branchName != branch {
                return nil
            }
            let isWaitingApproval = approvalSyncCoordinator.isSummaryWaitingForApproval(summary)
            switch quickFilter {
            case .all:
                break
            case .running:
                if isWaitingApproval || (summary.status != .inProgress && summary.status != .pending) { return nil }
            case .needsYou:
                if !isWaitingApproval { return nil }
            case .unread:
                if !summary.isUnread { return nil }
            }
            switch selectedFilterCategory {
            case .all:
                break
            case .waitingApproval:
                if !isWaitingApproval { return nil }
            case .running:
                if isWaitingApproval || (summary.status != .inProgress && summary.status != .pending) { return nil }
            case .pinned:
                if !summary.isPinned { return nil }
            case .done:
                if summary.status != .done { return nil }
            }
            guard hasSearchQuery else {
                return (summary, ConversationSearchMatcher.scoreEmptyQuery)
            }
            let resolvedProjectName = ConversationSearchMatcher.resolveProjectDisplayName(
                for: summary,
                projects: projects
            )
            guard let score = ConversationSearchMatcher.scoreConversationTokens(
                title: displayTitle(for: summary),
                projectDisplayName: resolvedProjectName,
                normalizedQuery: normalizedSearchQuery,
                tokens: searchTokens
            ) else {
                return nil
            }
            return (summary, score)
        }

        return scored
            .sorted { lhs, rhs in
                if hasSearchQuery && lhs.score != rhs.score {
                    return lhs.score > rhs.score
                }
                switch displayOptions.sortBy {
                case .title:
                    let cmp = lhs.summary.title.localizedCaseInsensitiveCompare(rhs.summary.title)
                    return displayOptions.newestFirst ? (cmp == .orderedAscending) : (cmp == .orderedDescending)
                case .lastUpdated, .dateCreated:
                    return displayOptions.newestFirst ? (lhs.summary.updatedAt > rhs.summary.updatedAt) : (lhs.summary.updatedAt < rhs.summary.updatedAt)
                }
            }
            .map(\.summary)
    }

    public var pinnedSummaries: [CascadeSummary] {
        filteredSummaries.filter { $0.isPinned }
    }

    public var unpinnedSummaries: [CascadeSummary] {
        filteredSummaries.filter { !$0.isPinned }
    }

    public func unpinnedSummaries(forProject projectSlug: String) -> [CascadeSummary] {
        unpinnedSummaries.filter { $0.projectSlug == projectSlug }
    }

    public func activeSummaries(forProject projectSlug: String) -> [CascadeSummary] {
        summaries.filter { $0.projectSlug == projectSlug && !$0.isArchived }
    }

    public func archivedSummaries(forProject projectSlug: String) -> [CascadeSummary] {
        summaries.filter { $0.projectSlug == projectSlug && $0.isArchived }
    }

    public func totalConversationCount(forProject projectSlug: String) -> Int {
        summaries.filter { $0.projectSlug == projectSlug }.count
    }

    public func automations(forProject projectSlug: String) -> [AutomationItem] {
        automations.filter { $0.projectSlug == projectSlug }
    }

    public var filteredGitHubRepos: [GitHubRepoItem] {
        let q = newProjectDraft.repoSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return availableGitHubRepos }
        return availableGitHubRepos.filter {
            $0.fullName.lowercased().contains(q) || $0.visibilityLabel.lowercased().contains(q)
        }
    }

    // MARK: - Computed Properties for Automations & Context (`UE06`, `UE08`)

    public var scheduledAutomations: [AutomationItem] {
        automations.filter { $0.section == .scheduled }
    }

    public var alwaysOnAutomations: [AutomationItem] {
        automations.filter { $0.section == .alwaysOn }
    }

    public var pausedAutomations: [AutomationItem] {
        automations.filter { $0.section == .paused }
    }

    public var filteredContextCandidates: [ContextCandidateItem] {
        let q = contextSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return contextCandidates.filter { item in
            if let cat = selectedContextCategoryFilter, item.category != cat {
                return false
            }
            if !q.isEmpty {
                return item.title.lowercased().contains(q) || item.subtitle.lowercased().contains(q)
            }
            return true
        }
    }

    public var selectedContextCount: Int {
        contextCandidates.filter { $0.isSelected }.count
    }

    // MARK: - Computed Properties for Active Chat, Question, Plan & Diff (`UE07`, `UE10`, `UE11`, `UE12`)

    internal static func resolveSummary(
        for cascadeId: String,
        in summaries: [CascadeSummary]
    ) -> CascadeSummary? {
        guard !cascadeId.isEmpty else { return nil }
        return summaries.first(where: { $0.cascadeId == cascadeId })
            ?? summaries.first(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId) })
    }

    internal func routingSummary(for cascadeId: String) -> CascadeSummary? {
        let summary = Self.resolveSummary(for: cascadeId, in: summaries)
        guard let route = swarmWorkerRoutes[cascadeId] else { return summary }
        guard var worker = summary else { return route }
        guard !worker.isCloud else { return worker }
        worker.originInstanceUuid = route.originInstanceUuid
        worker.originHostName = route.originHostName
        return worker
    }

    internal func refreshCachedActiveSummary() {
        let resolved = routingSummary(for: activeCascadeId)
        nonTrackingActiveWorkspaceURI = resolved?.workspaceUri
        if cachedActiveSummary != resolved {
            cachedActiveSummary = resolved
        }
    }

    public var activeSummary: CascadeSummary? {
        cachedActiveSummary
    }

    public var contextMenuTargetSummary: CascadeSummary? {
        summaries.first(where: { $0.cascadeId == contextMenuTargetCascadeId }) ?? summaries.first
    }

    public var activeSteps: [CascadeStep] {
        get { stepsByCascadeId[activeCascadeId] ?? [] }
        set { stepsByCascadeId[activeCascadeId] = newValue }
    }

    /// True when `displayItems` is temporarily serving a bounded synchronous tail slice while
    /// an off-main full projection of `activeSteps` is still running.
    public var isShowingTailFallbackProjection: Bool {
        _ = displayItemsRevisionByCascadeId[activeCascadeId]
        return tailFallbackProjectionCascadeIds.contains(activeCascadeId)
    }

    /// Selects a bounded synchronous tail slice (`40...160` steps) on a `> 40`-step projection
    /// cache miss so tool-heavy trailing turns do not collapse to a single turn with white space above.
    internal static func boundedTailFallbackSteps(
        from steps: [CascadeStep],
        minSteps: Int = 40,
        maxSteps: Int = 160,
        targetReadableBodySteps: Int = 4
    ) -> [CascadeStep] {
        guard steps.count > minSteps else { return steps }
        let cap = min(steps.count, max(minSteps, maxSteps))
        var readableBodyCount = 0
        var chosenCount = minSteps
        for offset in 0..<cap {
            let step = steps[steps.count - 1 - offset]
            if CascadeTimelineCompleteness.hasReadableBodyStep(step) {
                readableBodyCount += 1
            }
            if offset + 1 >= minSteps {
                chosenCount = offset + 1
                if readableBodyCount >= targetReadableBodySteps {
                    break
                }
            }
        }
        return Array(steps.suffix(chosenCount))
    }

    public var displayItems: [CascadeDisplayItem] {
        let cid = activeCascadeId
        _ = displayItemsRevisionByCascadeId[cid]
        let identityKey = currentProjectionIdentityKey(for: cid)
        if let cached = displayItemsCacheByCascadeId[cid],
           lastProjectionIdentityByCascadeId[cid] == nil || lastProjectionIdentityByCascadeId[cid] == identityKey {
            return cached
        }
        let steps = stepsByCascadeId[cid] ?? []
        guard !steps.isEmpty else { return [] }
        if !isVerificationMode && steps.count > 40 {
            if activeDisplayProjectionTasks[cid] == nil {
                scheduleOffMainChatProjection(
                    cascadeId: cid,
                    steps: steps,
                    includeEmbedHarvest: true,
                    applyStepsToStore: false,
                    expectedContentRevision: stepContentRevisionByCascadeId[cid] ?? 0,
                    expectedIdentityKey: identityKey
                )
            }
            // Never flash `[]` on a >40-step cache miss: build a bounded readable tail slice
            // synchronously while off-main projection computes the full timeline. Do NOT advance
            // `shownContentRevisionByCascadeId[cid]` here so an already in-flight full projection
            // from an earlier revision is never rejected by this temporary fallback.
            let tailFallback = CascadeDisplayItem.buildDisplayItems(
                from: CascadeStep.canonicalizeSteps(Self.boundedTailFallbackSteps(from: steps))
            )
            displayItemsCacheByCascadeId[cid] = tailFallback
            tailFallbackProjectionCascadeIds.insert(cid)
            lastProjectionIdentityByCascadeId[cid] = identityKey
            return tailFallback
        }
        let built = CascadeDisplayItem.buildDisplayItems(from: CascadeStep.canonicalizeSteps(steps))
        displayItemsCacheByCascadeId[cid] = built
        tailFallbackProjectionCascadeIds.remove(cid)
        lastProjectionIdentityByCascadeId[cid] = identityKey
        return built
    }

    public var activeTaskBoundary: TaskBoundaryPayload? {
        activeSteps.last(where: { $0.type == .taskBoundary })?.taskBoundary
    }

    /// Host-supplied turn start timestamp derived from the trailing evidence group's `metadata.startedAt`.
    /// Never resets to `Date()` when the chat screen appears or switches conversations.
    public var activeTurnStartedAt: Date? {
        CascadeDisplayItem.activeTurnStartedAt(in: displayItems)
    }

    /// Current host-supplied activity focus from the trailing evidence group (`latestFocus`), if any.
    public var activeTurnLatestFocus: String? {
        CascadeDisplayItem.activeTurnLatestFocus(in: displayItems)
    }

    /// Active step plan (`update_steps`) from the trailing turn's evidence group, if any.
    public var activeTurnStepPlan: StepPlanPayload? {
        CascadeDisplayItem.activeTurnStepPlan(in: displayItems)
    }

    /// Terminal outcome of the trailing turn (`completed`, `stopped`, or `failed`).
    public var activeTurnTerminalOutcome: CascadeEvidenceGroupOutcome {
        let cid = activeCascadeId
        let steps = stepsByCascadeId[cid] ?? []
        let terminalStatus: CortexStepStatus?
        if let cached = stepsStreamingDigestCacheByCascadeId[cid] {
            terminalStatus = cached.terminalTurnStatus
        } else {
            let computed = StepsStreamingDigest.compute(from: steps)
            stepsStreamingDigestCacheByCascadeId[cid] = computed
            terminalStatus = computed.terminalTurnStatus
        }
        if terminalStatus == .error || activeSummary?.status == .error {
            return .failed
        }
        if terminalStatus == .cancelled || activeSummary?.status == .cancelled {
            return .stopped
        }
        return .completed
    }

    public func syncSubagentWaitingStepsFromSummaries(_ updatedSummaries: [CascadeSummary]) {
        guard !updatedSummaries.isEmpty else { return }
        var next = pendingSubagentWaitingStepsByCascadeId
        var changed = false
        for summary in updatedSummaries where !summary.cascadeId.isEmpty {
            let cid = summary.cascadeId
            let existing = next[cid] ?? []
            if summary.pendingWaitingSteps.isEmpty && existing.isEmpty {
                continue
            }
            let loadedSteps = stepsByCascadeId[cid] ?? []
            let ignoredOptimistic = unconfirmedOptimisticStepIndices(for: cid)
            let mainKeys = Set(
                CascadeStep.activeMainWaitingSteps(in: loadedSteps, ignoringStepIndices: ignoredOptimistic)
                    .map(\.waitingInteractionKey)
            )
            var deduped: [CascadeStep] = []
            var seenKeys = Set<String>()
            for ws in summary.pendingWaitingSteps where ws.isWaitingForUser {
                guard !CascadeStep.isResolvedOrSupersededMainWaitingStep(
                    ws,
                    in: loadedSteps,
                    ignoringStepIndices: ignoredOptimistic
                ) else { continue }
                guard ws.isSubagentWaitingStep || !mainKeys.contains(ws.waitingInteractionKey) else { continue }
                if seenKeys.insert(ws.waitingInteractionKey).inserted {
                    deduped.append(ws)
                }
            }
            if !deduped.isEmpty {
                if existing != deduped {
                    next[cid] = deduped
                    changed = true
                }
            } else if !existing.isEmpty {
                let isAuthoritativeTerminal = summary.status == .done || summary.status == .error || summary.status == .cancelled
                let trackedByCoordinator = approvalSyncCoordinator.hasPendingApproval(
                    cascadeId: cid,
                    hostId: summary.originInstanceUuid ?? (summary.isCloud ? "cloud" : activeHost.instanceId)
                )
                if isAuthoritativeTerminal && !trackedByCoordinator {
                    next.removeValue(forKey: cid)
                    changed = true
                } else {
                    let prunedExisting = existing.filter { ws in
                        ws.isWaitingForUser
                            && !CascadeStep.isResolvedOrSupersededMainWaitingStep(
                                ws,
                                in: loadedSteps,
                                ignoringStepIndices: ignoredOptimistic
                            )
                    }
                    if prunedExisting != existing {
                        if prunedExisting.isEmpty {
                            next.removeValue(forKey: cid)
                        } else {
                            next[cid] = prunedExisting
                        }
                        changed = true
                    }
                }
            }
        }
        if changed {
            pendingSubagentWaitingStepsByCascadeId = next
        }
    }

    internal func pendingExtraWaitingSteps(for cascadeId: String) -> [CascadeStep] {
        guard !cascadeId.isEmpty else { return [] }
        let fromMap = pendingSubagentWaitingStepsByCascadeId[cascadeId] ?? []
        let fromSummary: [CascadeStep]
        if cascadeId == activeCascadeId {
            fromSummary = cachedActiveSummary?.pendingWaitingSteps ?? []
        } else {
            fromSummary = summaries.first(where: {
                $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
            })?.pendingWaitingSteps ?? []
        }
        guard !fromMap.isEmpty || !fromSummary.isEmpty else { return [] }
        let loadedSteps = stepsByCascadeId[cascadeId] ?? []
        let ignoredOptimistic = unconfirmedOptimisticStepIndices(for: cascadeId)
        var mainKeys = Set<String>()
        for step in CascadeStep.activeMainWaitingSteps(in: loadedSteps, ignoringStepIndices: ignoredOptimistic) {
            mainKeys.insert(step.waitingInteractionKey)
        }
        var out: [CascadeStep] = []
        var seen = Set<String>()
        for ws in fromMap where ws.isWaitingForUser {
            guard !CascadeStep.isResolvedOrSupersededMainWaitingStep(
                ws,
                in: loadedSteps,
                ignoringStepIndices: ignoredOptimistic
            ) else { continue }
            guard ws.isSubagentWaitingStep || !mainKeys.contains(ws.waitingInteractionKey) else { continue }
            if seen.insert(ws.waitingInteractionKey).inserted {
                out.append(ws)
            }
        }
        for ws in fromSummary where ws.isWaitingForUser {
            guard !CascadeStep.isResolvedOrSupersededMainWaitingStep(
                ws,
                in: loadedSteps,
                ignoringStepIndices: ignoredOptimistic
            ) else { continue }
            guard ws.isSubagentWaitingStep || !mainKeys.contains(ws.waitingInteractionKey) else { continue }
            if seen.insert(ws.waitingInteractionKey).inserted {
                out.append(ws)
            }
        }
        return out
    }

    public func pendingSubagentWaitingSteps(for cascadeId: String) -> [CascadeStep] {
        pendingExtraWaitingSteps(for: cascadeId).filter(\.isSubagentWaitingStep)
    }

    public var activeSubagentWaitingSteps: [CascadeStep] {
        pendingSubagentWaitingSteps(for: activeCascadeId)
    }

    internal static func isWaitingStepSuperseded(
        _ step: CascadeStep,
        by summary: CascadeSummary?
    ) -> Bool {
        guard let summary else { return false }
        if summary.status == .waiting || summary.status == .blocked { return false }
        if summary.pendingWaitingSteps.contains(where: \.isWaitingForUser) { return false }
        if step.isSubagentWaitingStep && summary.blockedSubagentCount > 0 { return false }
        switch summary.status {
        case .done, .error, .cancelled, .unspecified:
            return summary.stepCount > step.stepIndex
        case .inProgress:
            return summary.stepCount > step.stepIndex + 1
        default:
            return false
        }
    }

    public func pendingWaitingSteps(for cascadeId: String) -> [CascadeStep] {
        guard !cascadeId.isEmpty else { return [] }
        let steps = stepsByCascadeId[cascadeId] ?? []
        var hasRawMainWaiting = false
        for idx in steps.indices {
            if steps[idx].isWaitingForUser {
                hasRawMainWaiting = true
                break
            }
        }
        let extraWaitings = pendingExtraWaitingSteps(for: cascadeId)
        guard hasRawMainWaiting || !extraWaitings.isEmpty else { return [] }

        var out: [CascadeStep] = []
        var seen = Set<String>()
        let summary: CascadeSummary?
        if cascadeId == activeCascadeId {
            summary = cachedActiveSummary
        } else {
            summary = summaries.first(where: {
                $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
            })
        }
        if hasRawMainWaiting {
            let ignoredOptimisticIndices = unconfirmedOptimisticStepIndices(for: cascadeId)
            for step in CascadeStep.activeMainWaitingSteps(
                in: steps,
                ignoringStepIndices: ignoredOptimisticIndices
            ) {
                if !Self.isWaitingStepSuperseded(step, by: summary),
                   seen.insert(step.waitingInteractionKey).inserted {
                    out.append(step)
                }
            }
        }
        for step in extraWaitings {
            if !Self.isWaitingStepSuperseded(step, by: summary),
               seen.insert(step.waitingInteractionKey).inserted {
                out.append(step)
            }
        }
        return out
    }

    /// True when the active chat is showing a cached approval card while the latest step sync failed
    /// or the host is currently offline, so the card has not yet been re-verified against live Desktop state.
    public var isPendingApprovalSyncUnverified: Bool {
        !pendingWaitingSteps(for: activeCascadeId).isEmpty
            && (stepLoadErrorText != nil || !isSummaryHostOnline(activeSummary))
    }

    public var pendingWaitingStep: CascadeStep? {
        pendingWaitingSteps(for: activeCascadeId).last
    }

    public func waitingStep(at stepIndex: Int?) -> CascadeStep? {
        if let stepIndex {
            if let matched = activeSteps.first(where: { $0.stepIndex == stepIndex && $0.isWaitingForUser }) {
                return matched
            }
            if let matchedExtra = pendingExtraWaitingSteps(for: activeCascadeId).first(where: { $0.stepIndex == stepIndex && $0.isWaitingForUser }) {
                return matchedExtra
            }
        }
        return pendingWaitingStep
    }

    public var isSendingActiveMessage: Bool {
        let cid = activeCascadeId
        guard !cid.isEmpty else { return false }
        return inFlightSendCascadeIds.contains(cid) || hasInFlightSend(for: cid)
    }

    internal func clearStreamingIdleGrace(for cascadeId: String? = nil) {
        if let cascadeId,
           streamingIdleGraceCascadeId != cascadeId,
           lastObservedRawStreamingCascadeId != cascadeId {
            return
        }
        streamingIdleGraceTask?.cancel()
        streamingIdleGraceTask = nil
        lastObservedRawStreamingCascadeId = nil
        if streamingIdleGraceCascadeId != nil {
            streamingIdleGraceCascadeId = nil
        }
        if streamingIdleGraceDeadline != nil {
            streamingIdleGraceDeadline = nil
        }
    }

    internal func canAbsorbTransientIdleBlip(
        for cid: String,
        digest: StepsStreamingDigest,
        summary: CascadeSummary?
    ) -> Bool {
        let isLiveRuntime = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected || isCloudOnline)
        guard !cid.isEmpty,
              (isLiveRuntime || enableStreamingHysteresisInVerificationMode),
              !isTurnManuallyCancelled(cid),
              !digest.isEmpty,
              !digest.hasQueuedOutbox,
              digest.terminalTurnStatus == nil,
              digest.endsOnCompletedMidTurnEvidenceStep,
              lastFailedSendByCascadeId[cid] == nil,
              (pendingSubagentWaitingStepsByCascadeId[cid] ?? []).isEmpty else {
            return false
        }
        if let summary {
            if summary.status == .error
                || summary.status == .cancelled
                || summary.status == .waiting
                || summary.status == .blocked
                || !summary.pendingWaitingSteps.isEmpty {
                return false
            }
            if hasPairedBackend && !isSummaryHostOnline(summary) {
                return false
            }
        } else if hasPairedBackend && !isLiveBackendConnected {
            return false
        }
        return true
    }

    private func computeRawIsCascadeStreaming(
        for cid: String,
        digest: StepsStreamingDigest,
        summary: CascadeSummary?,
        now: Date
    ) -> Bool {
        let hasQueuedOutbox = digest.hasQueuedOutbox
        let terminalTurnStatus = digest.terminalTurnStatus
        if terminalTurnStatus == .error || terminalTurnStatus == .cancelled {
            return false
        }
        if let summary {
            if summary.status == .error || summary.status == .cancelled || summary.status == .waiting || summary.status == .blocked {
                return false
            }
        }
        let withinOptimistic = ((optimisticActiveUntilByCascadeId[cid].map { $0 > now } ?? false)
            || hasInFlightSend(for: cid))
            && !digest.isEmpty
            && !hasQueuedOutbox
            && lastFailedSendByCascadeId[cid] == nil
            && terminalTurnStatus == nil
        let summarySettledIdle = summary?.status == .done || summary?.status == .unspecified
        let hasActiveTrailing: Bool = {
            guard digest.hasActiveTrailing else { return false }
            if summarySettledIdle && !withinOptimistic {
                guard let createdAt = digest.activeTrailingCreatedAt else { return true }
                let ts = createdAt.timeIntervalSince1970
                guard ts > 1_000_000_000 else { return true }
                return now.timeIntervalSince(createdAt) <= 120.0
            }
            return true
        }()
        if hasActiveTrailing {
            return true
        }
        if let summary {
            if summary.status == .pending {
                if !isSummaryHostOnline(summary)
                    || digest.isEmpty
                    || hasQueuedOutbox {
                    return false
                }
                return true
            }
            if summary.status == .inProgress {
                if hasPairedBackend && !isSummaryHostOnline(summary) {
                    return false
                }
                return !digest.isEmpty && !hasQueuedOutbox
            }
        }
        return withinOptimistic
    }

    internal func reconcileStreamingIdleHysteresis() {
        let cid = activeCascadeId
        guard !cid.isEmpty else {
            clearStreamingIdleGrace()
            return
        }
        if let prevObserved = lastObservedRawStreamingCascadeId, prevObserved != cid {
            clearStreamingIdleGrace()
        }
        let steps = stepsByCascadeId[cid] ?? []
        let digest: StepsStreamingDigest
        if let cached = stepsStreamingDigestCacheByCascadeId[cid] {
            digest = cached
        } else {
            let computed = StepsStreamingDigest.compute(from: steps)
            stepsStreamingDigestCacheByCascadeId[cid] = computed
            digest = computed
        }
        let summary = activeSummary
        let now = streamingHysteresisNowProvider()
        let rawStreaming = computeRawIsCascadeStreaming(for: cid, digest: digest, summary: summary, now: now)
        if rawStreaming {
            lastObservedRawStreamingCascadeId = cid
            if streamingIdleGraceTask != nil || streamingIdleGraceCascadeId != nil || streamingIdleGraceDeadline != nil {
                streamingIdleGraceTask?.cancel()
                streamingIdleGraceTask = nil
                streamingIdleGraceCascadeId = nil
                streamingIdleGraceDeadline = nil
            }
            return
        }
        guard lastObservedRawStreamingCascadeId == cid,
              canAbsorbTransientIdleBlip(for: cid, digest: digest, summary: summary) else {
            clearStreamingIdleGrace()
            return
        }
        if streamingIdleGraceCascadeId != cid {
            let duration = max(0, streamingIdleGraceDurationSeconds)
            guard duration > 0 else {
                clearStreamingIdleGrace()
                return
            }
            let deadline = now.addingTimeInterval(duration)
            streamingIdleGraceCascadeId = cid
            streamingIdleGraceDeadline = deadline
            streamingIdleGraceTask?.cancel()
            let sleepNs = UInt64(duration * 1_000_000_000)
            streamingIdleGraceTask = Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: sleepNs)
                guard !Task.isCancelled, let self else { return }
                if self.streamingIdleGraceCascadeId == cid && self.streamingIdleGraceDeadline == deadline {
                    self.clearStreamingIdleGrace(for: cid)
                }
            }
        } else if let deadline = streamingIdleGraceDeadline, now >= deadline {
            clearStreamingIdleGrace(for: cid)
        }
    }

    public var isCascadeStreaming: Bool {
        let cid = activeCascadeId
        let steps = stepsByCascadeId[cid] ?? []
        let digest: StepsStreamingDigest
        if let cached = stepsStreamingDigestCacheByCascadeId[cid] {
            digest = cached
        } else {
            let computed = StepsStreamingDigest.compute(from: steps)
            stepsStreamingDigestCacheByCascadeId[cid] = computed
            digest = computed
        }
        let summary = activeSummary
        let now = streamingHysteresisNowProvider()
        let raw = computeRawIsCascadeStreaming(for: cid, digest: digest, summary: summary, now: now)
        if raw {
            lastObservedRawStreamingCascadeId = cid
        }
        return raw
    }

    /// Display-only streaming state with bounded `running -> idle` anti-flicker hysteresis (~1.8s)
    /// for chat visual surfaces (plan card, running work-group header/rail, composer Stop/Queue chrome,
    /// and previous assistant message action bar). Operational logic (`flushNextQueuedMessageIfIdle`,
    /// paging, sync, connection lifecycle) must read raw `isCascadeStreaming`.
    public var isCascadeStreamingForDisplay: Bool {
        let cid = activeCascadeId
        let steps = stepsByCascadeId[cid] ?? []
        let digest: StepsStreamingDigest
        if let cached = stepsStreamingDigestCacheByCascadeId[cid] {
            digest = cached
        } else {
            let computed = StepsStreamingDigest.compute(from: steps)
            stepsStreamingDigestCacheByCascadeId[cid] = computed
            digest = computed
        }
        let summary = activeSummary
        let now = streamingHysteresisNowProvider()
        if computeRawIsCascadeStreaming(for: cid, digest: digest, summary: summary, now: now) {
            lastObservedRawStreamingCascadeId = cid
            return true
        }
        if streamingIdleGraceCascadeId == cid,
           let deadline = streamingIdleGraceDeadline,
           now < deadline,
           canAbsorbTransientIdleBlip(for: cid, digest: digest, summary: summary) {
            return true
        }
        return false
    }

    /// `true` when the active conversation is actively running model/tool execution (and NOT paused
    /// at a waiting approval/question gate), so mid-turn Steer vs Queue operational routing applies.
    public var isMidTurnStreamingForComposer: Bool {
        isCascadeStreaming && pendingWaitingStep == nil
    }

    /// Display-only mid-turn streaming state for Composer Stop/Queue visual chrome.
    public var isMidTurnStreamingForComposerDisplay: Bool {
        isCascadeStreamingForDisplay && pendingWaitingStep == nil
    }

    /// The empty composer has Stop. A turn that waits for an answer is not over, so it can be stopped like one that runs,
    /// as long as its computer can be told.
    public var canStopTurnFromComposer: Bool {
        if isCascadeStreamingForDisplay { return true }
        return pendingWaitingStep != nil
            && !isTurnManuallyCancelled(activeCascadeId)
            && isDeviceNetworkReachable
            && isOpenConversationHostOnline
    }

    public var currentQuestionStep: StructuredQuestionStepItem? {
        guard questionSteps.indices.contains(activeQuestionStepIndex) else { return questionSteps.first }
        return questionSteps[activeQuestionStepIndex]
    }

    public var currentDiffFile: FilePatchDiff? {
        guard !activeTurnDiffs.isEmpty else { return nil }
        let clamped = min(max(0, selectedDiffFileIndex), activeTurnDiffs.count - 1)
        return activeTurnDiffs[clamped]
    }

    public var selectedDiffFilePath: String {
        get {
            currentDiffFile?.filePath
                ?? pendingSelectedDiffFilePath
                ?? (isVerificationMode ? "middleware/ratelimit.go" : "")
        }
        set {
            pendingSelectedDiffFilePath = newValue.isEmpty ? nil : newValue
            if let idx = activeTurnDiffs.firstIndex(where: { FilePatchDiff.matchesFilePath($0.filePath, newValue) }) {
                selectedDiffFileIndex = idx
            }
        }
    }

    public var totalDiffAdditions: Int {
        let sum = activeTurnDiffs.reduce(0) { $0 + $1.additions }
        if sum > 0 { return sum }
        let stepSum = activeSteps.compactMap(\.codeAction).reduce(0) { $0 + $1.additions }
        if stepSum > 0 { return stepSum }
        if isLiveBackendConnected {
            return activeSummary?.totalAdditions ?? 0
        }
        return activeSummary?.totalAdditions ?? 128
    }

    public var totalDiffDeletions: Int {
        let sum = activeTurnDiffs.reduce(0) { $0 + $1.deletions }
        if sum > 0 { return sum }
        let stepSum = activeSteps.compactMap(\.codeAction).reduce(0) { $0 + $1.deletions }
        if stepSum > 0 { return stepSum }
        if isLiveBackendConnected {
            return activeSummary?.totalDeletions ?? 0
        }
        return activeSummary?.totalDeletions ?? 14
    }

    // MARK: - Composer Suggestions (`UE07`)

    /// Custom workspace/global/plugin skills eligible for the `/` slash command menu.
    /// In live paired mode, suppresses offline ESDD fixture skills until real host skills are hydrated.
    public var effectiveCustomSkillsForSlashMenu: [SkillSummary] {
        if !isVerificationMode && (hasPairedBackend || isLiveBackendConnected) && !hasLiveCustomizationsCatalog {
            return []
        }
        return customizations.skills
    }

    /// Combined active slash command catalog (`liveSlashCommands` -> `effectiveCustomSkillsForSlashMenu` -> `allCommands`)
    /// used to encode inline `/command` and `/skill` tokens into structured `SlashCommandScopeItem`s.
    public var activeSlashCommandsForEncoding: [SlashCommandItem] {
        let customSkillItems: [SlashCommandItem] = effectiveCustomSkillsForSlashMenu.compactMap { skill in
            guard skill.isEnabled, !skill.disableSlashCommand else { return nil }
            let trimmed = skill.name.trimmingCharacters(in: .whitespacesAndNewlines)
            let cleanName = trimmed.hasPrefix("/") ? String(trimmed.dropFirst()) : trimmed
            guard !cleanName.isEmpty else { return nil }
            let scope = skill.scope.trimmingCharacters(in: .whitespacesAndNewlines)
            let cleanPath = skill.path?.trimmingCharacters(in: .whitespacesAndNewlines)
            return SlashCommandItem(
                command: "/\(cleanName)",
                title: cleanName,
                summary: skill.description.isEmpty ? "\(scope.isEmpty ? "Workspace" : scope) skill" : skill.description,
                icon: .commandCustomSkill,
                category: .customSkill,
                scopeLabel: scope.isEmpty ? "Workspace" : scope,
                slashCommandType: "SLASH_COMMAND_TYPE_SKILL",
                definitionPath: (cleanPath?.isEmpty == false) ? cleanPath : nil,
                wireName: cleanName
            )
        }
        return AntigravityRPCClient.mergeLiveSlashCommands(
            slashCommands: liveSlashCommands ?? [],
            skills: customSkillItems,
            workflows: [],
            mcpPrompts: SlashCommandItem.allCommands
        )
    }

    public var activeSlashCommandSuggestions: [SlashCommandItem] {
        guard !isSlashPopupDismissedManually else { return [] }
        return filteredSlashCommands(for: composerDraftText)
    }

    public var activeFileMentionSuggestions: [String] {
        guard let lastWord = composerDraftText.split(separator: " ").last,
              lastWord.hasPrefix("@") else {
            return []
        }
        let query = String(lastWord.dropFirst()).lowercased()
        let files: [String]
        if let indexed = currentWorkspace?.indexedFiles {
            files = indexed
        } else if isVerificationMode {
            files = [
                "internal/middleware/ratelimit.go",
                "internal/router/transfers.go",
                "internal/settlement/batch.go",
                "internal/settlement/settlement_test.go",
                "load/transfers.txt"
            ]
        } else {
            return []
        }
        if query.isEmpty { return Array(files.prefix(5)) }
        return files.filter { $0.lowercased().contains(query) }
    }

    public var canSendCurrentDraft: Bool {
        if pendingDraftConversation != nil && activeCascadeId.isEmpty && !isPendingDraftTargetHostOnline {
            return false
        }
        return !composerDraft.isBlank || !composerAttachments.isEmpty
    }


    // MARK: - Navigation & Display Options Actions (`UE01`, `UE02`)

    /// Lightweight, throttled Cloud Relay `ListInstances` refresh for UI entry points
    /// (sidebar open, `.inactive` -> `.active` foreground return, host switcher) so peer online/offline
    /// states stay fresh without issuing duplicate probes during rapid navigation.
    public func refreshAvailableRelayHostsIfStale(
        minIntervalSeconds: TimeInterval = 5.0,
        verifyEndToEnd: Bool = false
    ) async {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return }
        guard hasPairedBackend, !isConnectingToBackend, !isSwitchingHost, !isRefreshingRelayHosts else { return }
        guard activeHost.channel == .cloudRelay, (kmpEngine != nil || rpcClient != nil) else { return }
        if Date().timeIntervalSince(lastRelayTopologyProbeAt) < minIntervalSeconds {
            return
        }
        await refreshAvailableRelayHosts(verifyEndToEnd: verifyEndToEnd)
    }

    /// Refreshes the Cloud Relay host roster (`AVAILABLE HOSTS`) and optionally probes every reported-online
    /// instance end-to-end via `GetWorkspaceInfos` (`allowCrossHostFailover: false`) so stale/zombie Relay entries
    /// (such as a Mac that recently closed or slept) are truthfully marked Offline.
    ///
    /// - Returns: false when the list was asked for and didn't come.
    @discardableResult
    public func refreshAvailableRelayHosts(verifyEndToEnd: Bool = true) async -> Bool {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return true }
        guard activeHost.channel == .cloudRelay, (kmpEngine != nil || rpcClient != nil) else { return true }
        guard !isRefreshingRelayHosts else { return true }

        isRefreshingRelayHosts = true
        defer { isRefreshingRelayHosts = false }

        let generation = hostSwitchGeneration
        let allowCrossHostFallback = (selectedHostScope == .allHosts || selectedHostScope == .antigravityCloud)
        let wasOfflineBeforeProbe = !isLiveBackendConnected || !activeHost.isOnline
        let wasActiveChatHostOnline = isSummaryHostOnline(activeSummary)
        do {
            let shouldDeferSoftOffline = !verifyEndToEnd
                && !wasOfflineBeforeProbe
                && activeHost.channel == .cloudRelay
                && isDeviceNetworkReachable
            var probe: HostReachabilityProbeResult
            if let kmpEngine {
                probe = try await kmpEngine.probeHostReachability(
                    allowCrossHostFallback: allowCrossHostFallback,
                    verifyEndToEnd: verifyEndToEnd,
                    deferOfflineTransition: shouldDeferSoftOffline
                )
            } else if let client = rpcClient {
                probe = try await client.probeHostReachability(
                    timeoutInterval: 10.0,
                    allowCrossHostFallback: allowCrossHostFallback,
                    verifyEndToEnd: verifyEndToEnd,
                    preserveLiveCacheOnOffline: shouldDeferSoftOffline
                )
            } else {
                return true
            }
            if !probe.isSelectedHostOnline && shouldDeferSoftOffline {
                recordConnectionDiagnostic(
                    code: "soft-offline-pending",
                    detail: "Passive host refresh reported offline; rechecking before UI flip"
                )
                let confirmDelay = softOfflineConfirmDelaySeconds
                if confirmDelay > 0 {
                    try? await Task.sleep(nanoseconds: UInt64(confirmDelay * 1_000_000_000))
                }
                guard !Task.isCancelled,
                      generation == hostSwitchGeneration,
                      !isNetworkingSuspended,
                      isDeviceNetworkReachable else {
                    return true
                }
                if let kmpEngine {
                    probe = try await kmpEngine.probeHostReachability(
                        allowCrossHostFallback: allowCrossHostFallback,
                        verifyEndToEnd: false,
                        deferOfflineTransition: false
                    )
                } else if let client = rpcClient {
                    probe = try await client.probeHostReachability(
                        timeoutInterval: 10.0,
                        allowCrossHostFallback: allowCrossHostFallback,
                        verifyEndToEnd: false
                    )
                }
                if probe.isSelectedHostOnline {
                    recordConnectionDiagnostic(
                        code: "soft-offline-absorbed",
                        detail: "Transient passive host refresh DISCONNECTED blip absorbed on recheck"
                    )
                }
            }
            if generation != hostSwitchGeneration {
                if !probe.availableRelayInstances.isEmpty {
                    syncRelayInstancesToHosts(
                        probe.availableRelayInstances,
                        latencyMs: probe.latencyMs,
                        preferredActiveInstance: nil
                    )
                }
                return true
            }
            let currentAllowCrossHost = (selectedHostScope == .allHosts || selectedHostScope == .antigravityCloud)
            applyRelayProbeMetadata(probe, allowCrossHostFallback: currentAllowCrossHost)
            let isActiveChatHostOnlineNow = isSummaryHostOnline(activeSummary)
            if probe.isSelectedHostOnline && activeHost.isOnline {
                consecutiveSyncFailures = 0
                if wasOfflineBeforeProbe {
                    markBackendReconnected(forceReconnectedActions: true)
                } else if !wasActiveChatHostOnline && isActiveChatHostOnlineNow {
                    if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                        if lastFailedSendByCascadeId[cid] == nil {
                            stepLoadErrorText = nil
                        }
                        syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
                    }
                    flushNextQueuedMessageIfIdle()
                }
            } else {
                let hasReachablePeers = probe.availableRelayInstances.contains(where: \.status.isReachable)
                markBackendOffline(
                    error: AntigravityRPCError.httpError(
                        statusCode: 503,
                        body: "\(activeHost.hostname) is offline"
                    ),
                    preservePeerOnlineStates: hasReachablePeers,
                    preserveCloudOnline: probe.isCloudReachable || (!verifyEndToEnd && isCloudOnline)
                )
                if !wasActiveChatHostOnline && isActiveChatHostOnlineNow {
                    if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                        if lastFailedSendByCascadeId[cid] == nil {
                            stepLoadErrorText = nil
                        }
                        syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
                    }
                    flushNextQueuedMessageIfIdle()
                }
            }
            let localHostsSnapshot = pairedLocalHosts
            if !localHostsSnapshot.isEmpty {
                await projectionStore.saveKnownHosts(localHostsSnapshot)
            }
            return true
        } catch {
            guard generation == hostSwitchGeneration else { return true }
            if Self.isBackendOfflineError(error) {
                let isDefiniteOffline: Bool = {
                    if case AntigravityRPCError.unauthorized = error { return true }
                    if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) { return true }
                    if case AntigravityRPCError.httpError(let code, let body) = error,
                       code == 503 && body.lowercased().contains("no reachable") {
                        return true
                    }
                    return false
                }()
                let shouldMarkOffline: Bool
                if isDefiniteOffline || wasOfflineBeforeProbe || activeHost.channel != .cloudRelay {
                    shouldMarkOffline = true
                } else {
                    consecutiveSyncFailures += 1
                    let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                        channel: activeHost.channel,
                        error: error
                    )
                    shouldMarkOffline = consecutiveSyncFailures >= threshold
                }
                if shouldMarkOffline {
                    if kmpEngine == nil, let client = rpcClient {
                        let latestInstances = await client.currentCachedRelayInstances()
                        if !latestInstances.isEmpty {
                            let downgraded = latestInstances.map { $0.withStatus(.disconnected) }
                            syncRelayInstancesToHosts(downgraded, latencyMs: nil)
                        }
                    }
                    let isAllUnreachable: Bool = {
                        if case let AntigravityRPCError.httpError(code, body) = error,
                           code == 503 && body.localizedCaseInsensitiveContains("no reachable") {
                            return true
                        }
                        return false
                    }()
                    markBackendOffline(
                        error: error,
                        preserveCloudOnline: activeHost.channel == .cloudRelay
                            && isCloudOnline
                            && !isCloudReauthRequired
                            && !isAllUnreachable
                    )
                }
            }
            return false
        }
    }

    /// Permanently removes an offline local host from Google Cloud Relay (`ApiService/DeleteInstance`)
    /// when applicable, and prunes it from in-memory + persisted host caches. Direct (LAN) hosts exist
    /// only on this device, so removing one never calls the relay.
    ///
    /// Never deletes an actively online host or silently swallows live write RPC errors.
    @discardableResult
    public func deleteOfflineHost(instanceUuid: String) async -> Bool {
        let cleanId = instanceUuid.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanId.isEmpty, cleanId != "unpaired", cleanId != "antigravity-cloud" else {
            return false
        }
        guard !deletingHostIds.contains(cleanId) else {
            return false
        }

        let matchedRelay = availableRelayInstances.first(where: { $0.uuid == cleanId })
        let matchedKnown = hosts.first(where: { $0.instanceId == cleanId })
        let listedName = matchedRelay?.name ?? matchedKnown?.hostname
        let resolvedName = listedName ?? cleanId
        let isCurrentlyOnline: Bool = {
            if isVerificationMode {
                return matchedRelay?.status.isReachable ?? matchedKnown?.isOnline ?? false
            }
            return displaySyncState(for: .localHost(id: cleanId, name: resolvedName)) != .unavailable
        }()
        if isCurrentlyOnline {
            reportHostRemovalFailure(.hostOnline, instanceId: cleanId, hostName: listedName ?? "")
            return false
        }
        guard canRemoveOfflineHost(instanceId: cleanId) else {
            reportHostRemovalFailure(.hostInUse, instanceId: cleanId, hostName: listedName ?? "")
            return false
        }

        deletingHostIds.insert(cleanId)
        defer { deletingHostIds.remove(cleanId) }

        let isRelayHost = matchedRelay != nil
            || (matchedKnown?.channel ?? activeHost.channel) == .cloudRelay
        if !isVerificationMode {
            do {
                if let kmpEngine {
                    // Also drops the engine's own copy of the host; it skips the relay call for direct hosts.
                    try await kmpEngine.deleteRelayInstance(instanceUuid: cleanId)
                } else if isRelayHost, let client = rpcClient {
                    try await client.deleteRelayInstance(instanceUuid: cleanId)
                }
            } catch is CancellationError {
                return false
            } catch {
                let failure = Self.hostRemovalFailure(error)
                if failure == .signInExpired {
                    isCloudReauthRequired = true
                }
                reportHostRemovalFailure(failure, instanceId: cleanId, hostName: listedName ?? "")
                recordConnectionDiagnostic(
                    code: "host-delete-failed",
                    detail: "Failed removing offline host \(cleanId.prefix(8))"
                )
                return false
            }
            // Otherwise the next launch reconnects to the computer that was just removed.
            if await savedDirectSession(instanceId: cleanId) != nil {
                await secretStore.clearCredentials()
                clearPairedHostLaunchHint()
            }
        }

        var targetHostnames: Set<String> = []
        if let name = matchedRelay?.name.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty {
            targetHostnames.insert(name)
        }
        if let name = matchedKnown?.hostname.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty {
            targetHostnames.insert(name)
        }

        await forgetHost(cleanId, hostnames: targetHostnames, isRelayHost: isRelayHost)
        recordConnectionDiagnostic(
            code: "host-deleted",
            detail: "Removed offline host \(cleanId.prefix(8))"
        )
        return true
    }

    /// Immediately purges in-memory and disk-persisted host shard projections, workspaces,
    /// projects, summaries, automations, step caches, and per-host metadata for deleted or
    /// orphaned host(s). Never touches Antigravity Cloud items (`isCloud == true` / `.cloud`).
    internal func purgeHostDataAndCaches(
        instanceUuids: Set<String>,
        hostnames: Set<String> = [],
        extraHostKeys: Set<String> = []
    ) async {
        let cleanUuids = Set(
            instanceUuids
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
        )
        var remainingHostnames: Set<String> = []
        for h in hosts where !cleanUuids.contains(h.instanceId) {
            let n = h.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
            if !n.isEmpty { remainingHostnames.insert(n) }
        }
        for inst in availableRelayInstances where !cleanUuids.contains(inst.uuid) {
            let n = inst.name.trimmingCharacters(in: .whitespacesAndNewlines)
            if !n.isEmpty { remainingHostnames.insert(n) }
        }
        let legacyHostnames = Set(
            hostnames
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty && !remainingHostnames.contains($0) }
        )

        var hostKeysToRemove: Set<String> = []
        for uuid in cleanUuids {
            hostKeysToRemove.insert("host:\(uuid)")
        }
        for hostname in legacyHostnames {
            hostKeysToRemove.insert("host:\(hostname)")
        }
        for key in extraHostKeys {
            let trimmed = key.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty && trimmed != "cloud" {
                hostKeysToRemove.insert(trimmed)
            }
        }
        guard !cleanUuids.isEmpty || !legacyHostnames.isEmpty || !hostKeysToRemove.isEmpty else {
            return
        }

        func matchesOrigin(uuid: String?, hostName: String?) -> Bool {
            let u = uuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !u.isEmpty { return cleanUuids.contains(u) }
            let h = hostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return !h.isEmpty && legacyHostnames.contains(h)
        }

        var purgedCascadeIds: Set<String> = []
        let persistedShards = await projectionStore.loadAllHostProjections()
        for shard in persistedShards where !shard.isCloud && shard.hostKey != "cloud" {
            let shardUuid = shard.instanceId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let shardHost = shard.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
            let matchesShard = hostKeysToRemove.contains(shard.hostKey)
                || (!shardUuid.isEmpty && cleanUuids.contains(shardUuid))
                || (shardUuid.isEmpty && !shardHost.isEmpty && legacyHostnames.contains(shardHost))
            if matchesShard {
                hostKeysToRemove.insert(shard.hostKey)
                for s in shard.summaries where !s.isCloud && !s.cascadeId.isEmpty {
                    purgedCascadeIds.insert(s.cascadeId)
                }
            }
        }

        workspaces = workspaces.filter { ws in
            ws.isCloud || !matchesOrigin(uuid: ws.originInstanceUuid, hostName: ws.originHostName)
        }
        var removedProjectIds: Set<String> = []
        projects = projects.filter { proj in
            if proj.runtime != .cloud && matchesOrigin(uuid: proj.originInstanceUuid, hostName: proj.hostName) {
                removedProjectIds.insert(proj.id)
                return false
            }
            return true
        }
        summaries = summaries.filter { s in
            if !s.isCloud && matchesOrigin(uuid: s.originInstanceUuid, hostName: s.originHostName) {
                if !s.cascadeId.isEmpty {
                    purgedCascadeIds.insert(s.cascadeId)
                }
                return false
            }
            return true
        }
        automations = automations.filter { auto in
            let u = auto.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return u.isEmpty || !cleanUuids.contains(u)
        }
        forgetNamedAutomationReads(of: cleanUuids)

        for cid in purgedCascadeIds {
            stepsByCascadeId.removeValue(forKey: cid)
            lastFailedSendByCascadeId.removeValue(forKey: cid)
            retryingOutboxByCascadeId.removeValue(forKey: cid)
            conversationModelConfigs.removeValue(forKey: cid)
            conversationPermissionPresets.removeValue(forKey: cid)
        }

        if !activeCascadeId.isEmpty,
           purgedCascadeIds.contains(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0, activeCascadeId) }) {
            activeCascadeId = ""
        }

        if removedProjectIds.contains(selectedProjectId) {
            selectedProjectId = ""
            reconcileSelectedProjectForCurrentHostScope()
        }

        let keysToEvict = cleanUuids.union(legacyHostnames).union(hostKeysToRemove)
        for key in keysToEvict {
            summaryRevisionByHostKey.removeValue(forKey: key)
            confirmedSyncedAtByHostKey.removeValue(forKey: key)
            cachedSlashCommandsByHostId.removeValue(forKey: key)
            consecutiveSyncFailuresByHostId.removeValue(forKey: key)
            lastConfirmedOnlineAtByHostId.removeValue(forKey: key)
            hostCapabilitiesByKey.removeValue(forKey: key)
        }

        let unbindKeys = hostKeysToRemove.union(cleanUuids)
        var passedCascades = false
        for key in unbindKeys {
            await projectionStore.unbindHostAndPurgeCache(
                hostScopeKey: key,
                cascadeIds: passedCascades ? [] : purgedCascadeIds
            )
            passedCascades = true
        }
        if !passedCascades && !purgedCascadeIds.isEmpty {
            await projectionStore.unbindHostAndPurgeCache(hostScopeKey: "", cascadeIds: purgedCascadeIds)
        }

        let nonFixtureProjects = projects.filter { !Self.esddFixtureProjectIds.contains($0.id) }
        let nonFixtureSummaries = summaries.filter {
            !Self.esddFixtureCascadeIds.contains($0.cascadeId) && !isUnsentLocalNewConversation($0.cascadeId)
        }
        await projectionStore.saveProjects(nonFixtureProjects)
        await projectionStore.saveProjectedSummaries(nonFixtureSummaries)
        await projectionStore.saveAutomations(automations)
    }

    /// Self-healing cleanup triggered ONLY when an authoritative, non-empty, live Cloud Relay
    /// `ListInstances` response arrives. Removes stale Cloud Relay host shards and in-memory
    /// workspaces/projects/summaries/automations for UUIDs absent from `authoritativeInstances`,
    /// without touching Cloud runtime items, Direct LAN hosts, or offline Relay hosts still
    /// present in `listedInstances`.
    internal func pruneOrphanedCloudRelayHostsIfAuthoritative(
        _ listedInstances: [RelayInstanceInfo]
    ) async {
        let authoritativeInstances = withoutRemovedHosts(listedInstances)
        guard !authoritativeInstances.isEmpty, activeHost.channel == .cloudRelay else {
            return
        }
        let authoritativeUuids = Set(
            authoritativeInstances
                .map { $0.uuid.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
        )
        guard !authoritativeUuids.isEmpty else { return }

        let directHosts = hosts.filter { $0.channel != .cloudRelay }
        let directIds = Set(
            directHosts
                .map { $0.instanceId.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
        )
        let directHostnames = Set(
            directHosts
                .map { $0.hostname.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
        )

        func isProtectedDirectOrDefault(uuid: String, hostname: String, hostKey: String) -> Bool {
            if hostKey == "cloud" || hostKey == "host:default" { return true }
            if !uuid.isEmpty {
                if directIds.contains(uuid) { return true }
                if uuid == "unpaired" || uuid == "antigravity-cloud" { return true }
                let lower = uuid.lowercased()
                if lower.hasPrefix("direct-") || lower.hasPrefix("lan-") || lower.hasPrefix("local-") {
                    return true
                }
            }
            if !hostname.isEmpty && directHostnames.contains(hostname) { return true }
            return false
        }

        var orphanUuids: Set<String> = []
        var orphanHostnames: Set<String> = []
        var orphanHostKeys: Set<String> = []

        let persistedShards = await projectionStore.loadAllHostProjections()
        for shard in persistedShards where !shard.isCloud && shard.hostKey != "cloud" {
            let shardUuid = shard.instanceId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let shardHost = shard.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !shardUuid.isEmpty, !authoritativeUuids.contains(shardUuid) else { continue }
            guard !isProtectedDirectOrDefault(uuid: shardUuid, hostname: shardHost, hostKey: shard.hostKey) else { continue }
            orphanUuids.insert(shardUuid)
            if !shardHost.isEmpty { orphanHostnames.insert(shardHost) }
            orphanHostKeys.insert(shard.hostKey)
        }

        for ws in workspaces where !ws.isCloud {
            let u = ws.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let h = ws.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !u.isEmpty, !authoritativeUuids.contains(u) else { continue }
            guard !isProtectedDirectOrDefault(uuid: u, hostname: h, hostKey: "host:\(u)") else { continue }
            orphanUuids.insert(u)
            if !h.isEmpty { orphanHostnames.insert(h) }
        }
        for proj in projects where proj.runtime != .cloud {
            let u = proj.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let h = proj.hostName.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !u.isEmpty, !authoritativeUuids.contains(u) else { continue }
            guard !isProtectedDirectOrDefault(uuid: u, hostname: h, hostKey: "host:\(u)") else { continue }
            orphanUuids.insert(u)
            if !h.isEmpty { orphanHostnames.insert(h) }
        }
        for s in summaries where !s.isCloud {
            let u = s.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let h = s.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !u.isEmpty, !authoritativeUuids.contains(u) else { continue }
            guard !isProtectedDirectOrDefault(uuid: u, hostname: h, hostKey: "host:\(u)") else { continue }
            orphanUuids.insert(u)
            if !h.isEmpty { orphanHostnames.insert(h) }
        }
        for auto in automations {
            let u = auto.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !u.isEmpty, !authoritativeUuids.contains(u) else { continue }
            guard !isProtectedDirectOrDefault(uuid: u, hostname: "", hostKey: "host:\(u)") else { continue }
            orphanUuids.insert(u)
        }

        let staleRelayHostIds = Set(
            hosts.compactMap { host -> String? in
                guard host.channel == .cloudRelay else { return nil }
                let id = host.instanceId.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !id.isEmpty, id != activeHost.instanceId, !authoritativeUuids.contains(id) else {
                    return nil
                }
                return id
            }
        )
        let allOrphanUuids = orphanUuids.union(staleRelayHostIds)
        guard !allOrphanUuids.isEmpty || !orphanHostKeys.isEmpty else { return }
        let prunedHosts = hosts.filter { host in
            !(host.channel == .cloudRelay && allOrphanUuids.contains(host.instanceId) && host.instanceId != activeHost.instanceId)
        }
        if prunedHosts.count != hosts.count {
            hosts = prunedHosts
        }
        await purgeHostDataAndCaches(
            instanceUuids: allOrphanUuids,
            hostnames: orphanHostnames,
            extraHostKeys: orphanHostKeys
        )
        await projectionStore.saveKnownHosts(pairedLocalHosts)
    }

    @discardableResult
    internal func ensureInFlightHostRefreshTask(
        _ scope: AgentsHostFilterScope,
        forceFullSync: Bool = false,
        skipRelayListRefresh: Bool = false,
        expectedGeneration: UInt64? = nil,
        activeSwitchId: String? = nil,
        persistProjectionsAsync: Bool = false,
        isUserInitiated: Bool = false,
        gesture: String? = nil
    ) -> Task<Bool, Never> {
        let key = scope.id
        let now = ProcessInfo.processInfo.systemUptime
        let caller = gesture ?? "auto"
        let journal = refreshJournal
        if let existingTask = inFlightHostRefreshTasks[key] {
            let existingForceFull = inFlightHostRefreshForceFullByKey[key] ?? false
            let reuse = !forceFullSync || existingForceFull
            let age = Int((now - (hostRefreshStartedByKey[key] ?? now)) * 1000)
            journal.record("\(caller) \(reuse ? "join" : "replace") task=\(inFlightHostRefreshTokenByKey[key] ?? 0) ageMs=\(age) forced=\(existingForceFull) requested=\(forceFullSync) cancelled=\(existingTask.isCancelled)")
            if reuse {
                if let activeSwitchId {
                    deviceSwitchTelemetry.incrementCounters(activeSwitchId, coalescedHits: 1)
                }
                if isUserInitiated { resumePausedHosts(in: scope) }
                return existingTask
            }
            existingTask.cancel()
        }

        refreshingHostScopeKeys.insert(key)
        inFlightHostRefreshForceFullByKey[key] = forceFullSync
        nextHostRefreshToken &+= 1
        let refreshToken = nextHostRefreshToken
        inFlightHostRefreshTokenByKey[key] = refreshToken
        hostRefreshStartedByKey[key] = now
        journal.record("\(caller) start task=\(refreshToken) forced=\(forceFullSync) skipList=\(skipRelayListRefresh) \(refreshEvidence(scope))")
        let task = Task<Bool, Never> { [weak self] in
            guard let self else { return false }
            let observer: @Sendable (String) -> Void = { journal.record("\(refreshToken) \($0)") }
            let ok = await DrawerRefreshContext.$stage.withValue(observer) {
                await self.executeScopedHostRefresh(
                    scope,
                    forceFullSync: forceFullSync,
                    skipRelayListRefresh: skipRelayListRefresh,
                    expectedGeneration: expectedGeneration,
                    activeSwitchId: activeSwitchId,
                    persistProjectionsAsync: persistProjectionsAsync,
                    isUserInitiated: isUserInitiated
                )
            }
            let owner = self.inFlightHostRefreshTokenByKey[key] == refreshToken
            journal.record("\(refreshToken) end reachable=\(ok) owner=\(owner) cancelled=\(Task.isCancelled) \(self.refreshEvidence(scope))")
            if owner {
                self.hostRefreshStartedByKey.removeValue(forKey: key)
                self.inFlightHostRefreshTasks.removeValue(forKey: key)
                self.inFlightHostRefreshForceFullByKey.removeValue(forKey: key)
                self.inFlightHostRefreshTokenByKey.removeValue(forKey: key)
                self.refreshingHostScopeKeys.remove(key)
            }
            return ok
        }
        inFlightHostRefreshTasks[key] = task
        return task
    }

    /// Triggers a scoped conversation & workspace refresh for `scope`, coalescing concurrent requests targeting
    /// the exact same device/scope (`scope.id`) into a single in-flight network request while allowing independent
    /// devices to finish cleanly without cancelling each other or overwriting offline hosts' cached projections.
    @discardableResult
    public func refreshConversationsForHostScope(
        _ scope: AgentsHostFilterScope,
        forceFullSync: Bool = false,
        skipRelayListRefresh: Bool = false,
        expectedGeneration: UInt64? = nil,
        activeSwitchId: String? = nil,
        persistProjectionsAsync: Bool = false,
        isUserInitiated: Bool = false
    ) async -> Bool {
        let task = ensureInFlightHostRefreshTask(
            scope,
            forceFullSync: forceFullSync,
            skipRelayListRefresh: skipRelayListRefresh,
            expectedGeneration: expectedGeneration,
            activeSwitchId: activeSwitchId,
            persistProjectionsAsync: persistProjectionsAsync,
            isUserInitiated: isUserInitiated
        )
        return await task.value
    }

    /// Refreshes the sidebar conversation list on drawer open when the previous sync was incomplete,
    /// no conversations are loaded yet, or the last complete sync is older than `minIntervalSeconds`.
    @discardableResult
    public func refreshConversationsForDrawerIfNeeded(
        minIntervalSeconds: TimeInterval = 8.0
    ) async -> Bool {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return false }
        guard hasPairedBackend, !isConnectingToBackend, !isSwitchingHost, !isRefreshingSummaries, !isRefreshingSelectedHost else {
            return false
        }
        guard hostRefreshExecutorOverrideForTesting != nil || kmpEngine != nil || rpcClient != nil else { return false }
        let isStale = Date().timeIntervalSince(lastFullSyncAt) >= minIntervalSeconds
        if !hasIncompleteSummarySync && !summaries.isEmpty && !isStale {
            return false
        }
        return await refreshConversationsForHostScope(
            selectedHostScope,
            forceFullSync: hasIncompleteSummarySync || summaries.isEmpty,
            isUserInitiated: true
        )
    }

    internal func executeScopedHostRefresh(
        _ scope: AgentsHostFilterScope,
        forceFullSync: Bool,
        skipRelayListRefresh: Bool = false,
        expectedGeneration: UInt64? = nil,
        activeSwitchId: String? = nil,
        persistProjectionsAsync: Bool = false,
        isUserInitiated: Bool = false
    ) async -> Bool {
        let stage = DrawerRefreshContext.stage
        guard !isNetworkingSuspended else { stage?("skip=suspended"); return false }
        guard hostRefreshExecutorOverrideForTesting != nil || isDeviceNetworkReachable else { stage?("skip=no-network"); return false }

        let scopeSyncStartedAt = Date()
        let syncStartMono = deviceSwitchTelemetry.nowMs()
        let capturedGeneration = expectedGeneration ?? hostSwitchGeneration
        scopesWithSilentComputers.remove(scope.id)
        do {
            let result: ScopedWorkspaceSyncResult
            // Around the request only: tasks started while applying its result, such as polling, inherit
            // task-local values and must not pass for the user later.
            if let override = hostRefreshExecutorOverrideForTesting {
                result = try await DrawerRefreshContext.$isUserInitiated.withValue(isUserInitiated) {
                    try await override(scope)
                }
            } else if let kmpEngine {
                stage?("dispatch=kmp")
                let kmpSync = try await DrawerRefreshContext.$isUserInitiated.withValue(isUserInitiated) {
                    try await kmpEngine.refreshWorkspacesAndSummaries(
                        hostScope: scope,
                        skipRelayListRefresh: skipRelayListRefresh
                    )
                }
                let succeededUuids = Set(kmpSync.succeededInstanceUuids)
                let authoritativeUuids = Set(kmpSync.effectiveAuthoritativeSummaryInstanceUuids)
                let authoritativeWorkspaceUuids = Set(kmpSync.effectiveAuthoritativeWorkspaceInstanceUuids)
                var refreshedNames = Set(
                    kmpSync.availableRelayInstances
                        .filter { succeededUuids.contains($0.uuid) }
                        .map(\.name)
                )
                var authoritativeNames = Set(
                    kmpSync.availableRelayInstances
                        .filter { authoritativeUuids.contains($0.uuid) }
                        .map(\.name)
                )
                var authoritativeWorkspaceNames = Set(
                    kmpSync.availableRelayInstances
                        .filter { authoritativeWorkspaceUuids.contains($0.uuid) }
                        .map(\.name)
                )
                if case .localHost(let targetId, let targetName) = scope {
                    if succeededUuids.contains(targetId) {
                        refreshedNames.insert(targetName)
                    }
                    if authoritativeUuids.contains(targetId) {
                        authoritativeNames.insert(targetName)
                    }
                    if authoritativeWorkspaceUuids.contains(targetId) {
                        authoritativeWorkspaceNames.insert(targetName)
                    }
                }
                let targetReachable: Bool = {
                    switch scope {
                    case .localHost:
                        return !succeededUuids.isEmpty
                    case .antigravityCloud:
                        return kmpSync.cloudSucceeded || !kmpSync.cloudProjects.isEmpty
                    case .allHosts:
                        return (activeHost.channel != .cloudRelay) || !succeededUuids.isEmpty || kmpSync.cloudSucceeded
                    }
                }()
                let normalizedWorkspaces: [WorkspaceInfo] = kmpSync.workspaces.map { ws in
                    guard !ws.isCloud else { return ws }
                    if ws.originInstanceUuid?.isEmpty == false { return ws }
                    if case .localHost(let targetId, let targetName) = scope {
                        return WorkspaceInfo(
                            workspaceUri: ws.workspaceUri,
                            displayName: ws.displayName,
                            activeBranch: ws.activeBranch,
                            worktrees: ws.worktrees,
                            activeCascadeCount: ws.activeCascadeCount,
                            indexedFiles: ws.indexedFiles,
                            isCloud: false,
                            localProjectId: ws.localProjectId,
                            originInstanceUuid: targetId,
                            originHostName: (ws.originHostName?.isEmpty == false) ? ws.originHostName : targetName
                        )
                    }
                    return ws
                }
                result = ScopedWorkspaceSyncResult(
                    workspaces: normalizedWorkspaces,
                    summaries: kmpSync.summaries,
                    cloudProjects: kmpSync.cloudProjects,
                    cloudWarmingUp: kmpSync.cloudWarmingUp,
                    relayInstances: kmpSync.availableRelayInstances,
                    refreshedLocalHostUuids: succeededUuids,
                    refreshedLocalHostNames: refreshedNames,
                    refreshedCloud: kmpSync.cloudSucceeded,
                    targetReachable: targetReachable,
                    latencyMs: kmpSync.latencyMs,
                    hasMoreCloudPages: kmpSync.hasMoreCloudPages,
                    authoritativeSummaryLocalHostUuids: authoritativeUuids,
                    authoritativeSummaryLocalHostNames: authoritativeNames,
                    authoritativeWorkspaceLocalHostUuids: authoritativeWorkspaceUuids,
                    authoritativeWorkspaceLocalHostNames: authoritativeWorkspaceNames,
                    backgroundSyncHostUuids: Set(kmpSync.backgroundSyncInstanceUuids),
                    cloudSyncsInBackground: kmpSync.cloudSyncsInBackground
                )
            } else {
                guard let client = rpcClient else { stage?("skip=no-client"); return false }
                stage?("dispatch=swift")
                let isRelay = (activeHost.channel == .cloudRelay)
                let syncTimeout: TimeInterval = isRelay ? 14.0 : 4.0
                result = try await client.fetchScopedWorkspacesAndSummaries(
                    target: scope,
                    timeoutInterval: syncTimeout,
                    lightweightPoll: !forceFullSync && isRelay && isSummaryStreamHealthy,
                    skipRelayListRefresh: skipRelayListRefresh
                )
            }

            let tags = result.effectiveAuthoritativeSummaryLocalHostUuids.map(DrawerRefreshJournal.tag).sorted().prefix(5).joined(separator: ",")
            stage?("result reachable=\(result.targetReachable) authoritative=\(tags) cloud=\(result.refreshedCloud) summaries=\(result.summaries.count) workspaces=\(result.workspaces.count)")
            guard !isNetworkingSuspended else { stage?("skip=suspended-after-return"); return false }
            let before = sidebarSnapshotRevision
            let generationStillCurrent = (hostSwitchGeneration == capturedGeneration)
            if let activeSwitchId {
                deviceSwitchTelemetry.recordSpan(
                    activeSwitchId,
                    name: "scoped_summary_workspace_sync",
                    startedAtMonotonicMs: syncStartMono,
                    parallelGroup: "remote_sync",
                    reuseMode: skipRelayListRefresh ? .reused : .new,
                    blocking: false,
                    outcome: result.targetReachable ? "ok" : "partial"
                )
                if !generationStillCurrent {
                    deviceSwitchTelemetry.incrementCounters(activeSwitchId, staleDrops: 1)
                }
            }
            if result.targetReachable {
                let now = Date()
                if case .localHost(let id, _) = scope {
                    lastConfirmedOnlineAtByHostId[id] = now
                    summaryRevisionByHostKey["host:\(id)"] = (summaryRevisionByHostKey["host:\(id)"] ?? 0) + 1
                } else if scope == .antigravityCloud {
                    confirmedSyncedAtByHostKey["cloud"] = now
                    summaryRevisionByHostKey["cloud"] = (summaryRevisionByHostKey["cloud"] ?? 0) + 1
                }
            }
            await applyScopedHostRefreshResult(
                result,
                for: scope,
                operationStartedAt: scopeSyncStartedAt,
                isCurrentSwitchGeneration: generationStillCurrent,
                persistProjectionsAsync: persistProjectionsAsync
            )
            stage?("store revision=\(before)->\(sidebarSnapshotRevision) summaries=\(summaries.count) current=\(generationStillCurrent)")
            if scope == .allHosts, activeHost.channel == .cloudRelay, result.isOnlyFromCloud {
                scopesWithSilentComputers.insert(scope.id)
            }
            return result.targetReachable
        } catch {
            stage?("error=\(DrawerRefreshJournal.failure(error)) stale=\(hostSwitchGeneration != capturedGeneration)")
            if hostSwitchGeneration != capturedGeneration {
                if let activeSwitchId {
                    deviceSwitchTelemetry.incrementCounters(activeSwitchId, staleDrops: 1)
                }
                return false
            }
            if Self.isBackendOfflineError(error) {
                if case .localHost(let id, let name) = scope {
                    let isUnauthorized: Bool = {
                        if case AntigravityRPCError.unauthorized = error { return true }
                        return false
                    }()
                    if shouldRejectStaleOfflineTransition(
                        hostId: id,
                        hostname: name,
                        operationStartedAt: scopeSyncStartedAt,
                        isAuthError: isUnauthorized
                    ) {
                        recordConnectionDiagnostic(
                            code: "stale-offline-rejected",
                            detail: "\(name) stale scoped-sync-local-host-offline ignored after newer online confirmation"
                        )
                        return false
                    }
                    let isDefinite = isUnauthorized || ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)
                    let shouldMarkOffline: Bool
                    if activeHost.channel != .cloudRelay || isDefinite || !isLocalHostOnline(instanceId: id, hostname: name) {
                        shouldMarkOffline = true
                    } else {
                        consecutiveSyncFailures += 1
                        let baseThreshold = ConnectionPowerPolicy.offlineFailureThreshold(
                            channel: activeHost.channel,
                            error: error
                        )
                        let threshold = (activeHost.channel == .cloudRelay && isSummaryStreamHealthy)
                            ? max(baseThreshold, 3)
                            : baseThreshold
                        shouldMarkOffline = consecutiveSyncFailures >= threshold
                    }
                    if shouldMarkOffline {
                        recordConnectionDiagnostic(
                            code: "scoped-sync-local-host-offline",
                            detail: "\(name) scoped sync failed: \(ProtocolCompatibilityEngine.formatUserFacingRpcError(error))"
                        )
                        if let idx = hosts.firstIndex(where: { $0.instanceId == id || $0.hostname == name }) {
                            hosts[idx].isOnline = false
                        }
                        if activeHost.instanceId == id || activeHost.hostname == name {
                            activeHost.isOnline = false
                            isLiveBackendConnected = false
                            connectionStatusText = "Offline · \(activeHost.hostname)"
                            connectionErrorText = "\(name) is currently offline."
                        }
                    }
                }
            }
            return false
        }
    }

    internal func applyScopedHostRefreshResult(
        _ result: ScopedWorkspaceSyncResult,
        for scope: AgentsHostFilterScope,
        operationStartedAt: Date? = nil,
        isCurrentSwitchGeneration: Bool = true,
        persistProjectionsAsync: Bool = false
    ) async {
        if !result.relayInstances.isEmpty {
            let confirmedNow = Date()
            for inst in result.relayInstances where inst.status.isReachable {
                recordConfirmedHostOnline(inst.uuid, at: confirmedNow)
                recordConfirmedHostOnline(inst.name, at: confirmedNow)
            }
            syncRelayInstancesToHosts(
                result.relayInstances,
                latencyMs: result.latencyMs > 0 ? result.latencyMs : lastPingLatencyMs
            )
            if activeHost.channel == .cloudRelay {
                await pruneOrphanedCloudRelayHostsIfAuthoritative(result.relayInstances)
            }
        }
        if result.latencyMs > 0 {
            lastPingLatencyMs = result.latencyMs
        }
        cloudAgentWarmingUp = result.cloudWarmingUp

        if case .localHost(let targetId, let targetName) = scope, !result.targetReachable {
            if shouldRejectStaleOfflineTransition(
                hostId: targetId,
                hostname: targetName,
                operationStartedAt: operationStartedAt
            ) {
                recordConnectionDiagnostic(
                    code: "stale-offline-rejected",
                    detail: "\(targetName) stale scoped-sync-local-host-offline ignored after newer online confirmation"
                )
                return
            }
            let listReportsReachable: Bool = {
                if !result.relayInstances.isEmpty {
                    return result.relayInstances.contains { inst in
                        (inst.uuid == targetId || inst.name == targetName) && inst.status.isReachable
                    }
                }
                return availableRelayInstances.contains { inst in
                    (inst.uuid == targetId || inst.name == targetName) && inst.status.isReachable
                }
            }()
            if activeHost.channel == .cloudRelay && listReportsReachable {
                consecutiveSyncFailures += 1
                let baseThreshold = ConnectionPowerPolicy.offlineFailureThreshold(
                    channel: activeHost.channel,
                    error: AntigravityRPCError.httpError(
                        statusCode: 504,
                        body: "\(targetName) sync timed out"
                    )
                )
                let threshold = isSummaryStreamHealthy ? max(baseThreshold, 3) : baseThreshold
                if consecutiveSyncFailures < threshold {
                    return
                }
            }
            recordConnectionDiagnostic(
                code: "scoped-sync-local-host-offline",
                detail: "\(targetName) scoped sync unreachable (listReachable=\(listReportsReachable), failures=\(consecutiveSyncFailures))"
            )
            if let idx = hosts.firstIndex(where: { $0.instanceId == targetId || $0.hostname == targetName }) {
                hosts[idx].isOnline = false
            }
            if let rIdx = availableRelayInstances.firstIndex(where: { $0.uuid == targetId || $0.name == targetName }) {
                availableRelayInstances[rIdx] = availableRelayInstances[rIdx].withStatus(.disconnected)
            }
            if activeHost.instanceId == targetId || activeHost.hostname == targetName {
                var offlineActive = activeHost
                offlineActive.isOnline = false
                activeHost = offlineActive
                isLiveBackendConnected = false
                connectionStatusText = "Offline · \(activeHost.hostname)"
                connectionErrorText = "\(targetName) is currently offline."
                let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                    attempt: reconnectAttemptCount,
                    isLowPowerMode: isLowPowerModeEnabled
                )
                connectionLifecyclePhase = .offlineBackoff(attempt: reconnectAttemptCount, nextRetrySeconds: nextDelay)
            }
            return
        }

        consecutiveSyncFailures = 0
        lastBackendActivityAt = Date()

        var replacedLocalUuids = result.refreshedLocalHostUuids
        var replacedLocalHostNames = result.refreshedLocalHostNames
        if case .localHost(let targetId, let targetName) = scope, result.targetReachable {
            replacedLocalUuids.insert(targetId)
            replacedLocalHostNames.insert(targetName)
        }
        for inst in result.relayInstances where replacedLocalUuids.contains(inst.uuid) {
            replacedLocalHostNames.insert(inst.name)
        }
        for h in hosts where replacedLocalUuids.contains(h.instanceId) {
            replacedLocalHostNames.insert(h.hostname)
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

        if isCurrentSwitchGeneration {
            recordVerifiedSummaries(result.effectiveAuthoritativeSummaryLocalHostUuids, cloud: result.refreshedCloud)
        }
        var authoritativeLocalUuids = result.effectiveAuthoritativeSummaryLocalHostUuids
        var authoritativeLocalHostNames = result.effectiveAuthoritativeSummaryLocalHostNames
        if case .localHost(let targetId, let targetName) = scope,
           !authoritativeLocalUuids.isEmpty {
            authoritativeLocalUuids.insert(targetId)
            authoritativeLocalHostNames.insert(targetName)
        }
        for inst in result.relayInstances where authoritativeLocalUuids.contains(inst.uuid) {
            authoritativeLocalHostNames.insert(inst.name)
        }
        for h in hosts where authoritativeLocalUuids.contains(h.instanceId) {
            authoritativeLocalHostNames.insert(h.hostname)
        }

        func isAuthoritativeReplacedLocal(originUuid: String?, originHostName: String?) -> Bool {
            if let uuid = originUuid, !uuid.isEmpty {
                return authoritativeLocalUuids.contains(uuid)
            }
            if let host = originHostName, !host.isEmpty {
                return authoritativeLocalHostNames.contains(host)
            }
            return authoritativeLocalUuids.contains(activeHost.instanceId)
        }

        var authoritativeWorkspaceLocalUuids = result.effectiveAuthoritativeWorkspaceLocalHostUuids
        var authoritativeWorkspaceLocalHostNames = result.effectiveAuthoritativeWorkspaceLocalHostNames
        if case .localHost(let targetId, let targetName) = scope,
           !authoritativeWorkspaceLocalUuids.isEmpty {
            authoritativeWorkspaceLocalUuids.insert(targetId)
            authoritativeWorkspaceLocalHostNames.insert(targetName)
        }
        for inst in result.relayInstances where authoritativeWorkspaceLocalUuids.contains(inst.uuid) {
            authoritativeWorkspaceLocalHostNames.insert(inst.name)
        }
        for h in hosts where authoritativeWorkspaceLocalUuids.contains(h.instanceId) {
            authoritativeWorkspaceLocalHostNames.insert(h.hostname)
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

        let isRelayChannel = activeHost.channel == .cloudRelay
        let streamBackedSatisfaction = isRelayChannel && isSummaryStreamHealthy
        func isLocalSummarySyncSatisfied(_ uuid: String) -> Bool {
            authoritativeLocalUuids.contains(uuid)
                || result.backgroundSyncHostUuids.contains(uuid)
                || (streamBackedSatisfaction && replacedLocalUuids.contains(uuid))
        }
        let missingLocalSummaries: Bool = {
            guard isRelayChannel else { return false }
            switch scope {
            case .antigravityCloud:
                return false
            case .localHost(let targetId, _):
                return result.targetReachable && !isLocalSummarySyncSatisfied(targetId)
            case .allHosts:
                let reachableRelays = result.relayInstances.isEmpty ? availableRelayInstances : result.relayInstances
                return replacedLocalUuids.contains(where: { !isLocalSummarySyncSatisfied($0) })
                    || reachableRelays.contains(where: { $0.status.isReachable && !isLocalSummarySyncSatisfied($0.uuid) })
            }
        }()
        let cloudExpected = (scope == .antigravityCloud)
            || !result.cloudProjects.isEmpty
            || summaries.contains(where: { $0.isCloud })
        let missingCloudSummaries = isRelayChannel
            && (scope == .allHosts || scope == .antigravityCloud)
            && cloudExpected
            && !isCloudReauthRequired
            && !result.refreshedCloud
            && !result.cloudSyncsInBackground
            && !result.cloudWarmingUp
        hasIncompleteSummarySync = missingLocalSummaries || missingCloudSummaries
        if !hasIncompleteSummarySync {
            lastFullSyncAt = Date()
        }

        let incomingWsKeys = Set(result.workspaces.map { ws in
            "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? ws.originHostName ?? "local"))|\(ws.workspaceUri)"
        })
        var keptWorkspaces = workspaces.filter { ws in
            let key = "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? ws.originHostName ?? "local"))|\(ws.workspaceUri)"
            if incomingWsKeys.contains(key) { return false }
            if ws.isCloud {
                return !result.refreshedCloud
            }
            return !isAuthoritativeWorkspaceReplacedLocal(originUuid: ws.originInstanceUuid, originHostName: ws.originHostName)
        }
        keptWorkspaces.append(contentsOf: result.workspaces)

        // Ensure untouched local hosts' 0-conversation projects stay represented in `workspaces` across reconciliation
        let keptWsKeySet = Set(keptWorkspaces.map { ws in
            "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? ws.originHostName ?? "local"))|\(ws.workspaceUri.lowercased())"
        })
        for existingProj in projects where existingProj.runtime != .cloud
            && !existingProj.isNoProject
            && !existingProj.workspaceUri.isEmpty
            && !Self.esddFixtureProjectIds.contains(existingProj.id) {
            guard !isAuthoritativeWorkspaceReplacedLocal(
                originUuid: existingProj.originInstanceUuid,
                originHostName: existingProj.hostName
            ) else { continue }
            let key = "\(existingProj.originInstanceUuid ?? existingProj.hostName)|\(existingProj.workspaceUri.lowercased())"
            if !keptWsKeySet.contains(key) {
                keptWorkspaces.append(
                    WorkspaceInfo(
                        workspaceUri: existingProj.workspaceUri,
                        displayName: existingProj.name,
                        activeBranch: existingProj.activeBranch,
                        worktrees: existingProj.worktrees,
                        isCloud: false,
                        localProjectId: existingProj.localProjectId,
                        originInstanceUuid: existingProj.originInstanceUuid,
                        originHostName: existingProj.hostName
                    )
                )
            }
        }
        if keptWorkspaces != workspaces {
            workspaces = keptWorkspaces
        }

        let existingById = Dictionary(
            summaries.map { ($0.cascadeId, $0) },
            uniquingKeysWith: { lhs, rhs in rhs.updatedAt >= lhs.updatedAt ? rhs : lhs }
        )
        let now = Date()
        var shouldResyncActiveCascade = false
        var matchedExistingIds = Set<String>()
        var foregroundViewedToSync: [CascadeSummary] = []

        var mergedList: [CascadeSummary] = result.summaries.map { remote in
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
                copy.lastUserViewTime = remote.hasAuthoritativeAnnotations
                    ? remote.lastUserViewTime
                    : [existing.lastUserViewTime, remote.lastUserViewTime].compactMap { $0 }.max()
                if copy.originInstanceUuid == nil {
                    copy.originInstanceUuid = existing.originInstanceUuid
                    copy.originHostName = copy.originHostName ?? existing.originHostName
                }
                applyApprovalPreservingSummaryMerge(
                    existing: existing,
                    merged: &copy,
                    incoming: remote,
                    stepCountAdvanced: remote.stepCount > existing.stepCount,
                    timestampAdvanced: remote.isLater(than: existing),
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
                if kmpEngine == nil {
                    copy = approvalSyncCoordinator.projectSummaryWithTrackedApprovals(
                        copy,
                        hostId: copy.originInstanceUuid ?? (copy.isCloud ? "cloud" : activeHost.instanceId)
                    )
                }
                let stepCountAdvanced = copy.stepCount > existing.stepCount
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
                || copy.stepCount != remote.stepCount
                || copy.isBackgroundWorking != remote.isBackgroundWorking
                || copy.backgroundTaskCount != remote.backgroundTaskCount
                || copy.hasRunningSubagents != remote.hasRunningSubagents {
                copy.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: copy.status,
                    stepCount: copy.stepCount,
                    isUnread: copy.isUnread,
                    isBackgroundWorking: copy.isBackgroundWorking,
                    backgroundTaskCount: copy.backgroundTaskCount,
                    hasRunningSubagents: copy.hasRunningSubagents
                )
            }
            return copy
        }

        let remoteIds = Set(mergedList.map(\.cascadeId))
        let oldestReturnedCloudDate = (result.refreshedCloud && result.hasMoreCloudPages)
            ? Self.oldestCloudDate(in: mergedList)
            : nil

        // Preserve optimistic iOS sessions (`cas-*`), recently created/migrated/active chats,
        // older paged Cloud conversations beyond page 0, and ALL cached conversations belonging to untouched/offline hosts.
        let scopeRefreshNow = Date()
        for cid in remoteIds.union(matchedExistingIds) {
            recentlyCreatedCascadeExpiryById.removeValue(forKey: cid)
        }
        for existing in summaries where !remoteIds.contains(existing.cascadeId)
            && !matchedExistingIds.contains(existing.cascadeId)
            && !Self.esddFixtureCascadeIds.contains(existing.cascadeId) {
            if shouldPreserveLocalSummaryDuringRefresh(existing, now: scopeRefreshNow) {
                mergedList.insert(existing, at: 0)
            } else if existing.isCloud {
                if !result.refreshedCloud {
                    mergedList.append(existing)
                } else if let oldestReturnedCloudDate, existing.updatedAt <= oldestReturnedCloudDate {
                    mergedList.append(existing.withoutLostRun())
                }
            } else if !isAuthoritativeReplacedLocal(
                originUuid: existing.originInstanceUuid,
                originHostName: existing.originHostName
            ) {
                mergedList.append(existing)
            }
        }

        mergedList.sort { lhs, rhs in
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.cascadeId < rhs.cascadeId
        }

        let effectiveCloudProjects: [ProjectWorkspace] = result.refreshedCloud
            ? result.cloudProjects.filter { !$0.isNoProject }
            : projects.filter { $0.runtime == .cloud && !$0.isNoProject && $0.cloudProjectId != nil }
        let reconcileDefaultHostName: String = {
            if case .localHost(_, let targetName) = scope, !targetName.isEmpty {
                return targetName
            }
            return activeHost.hostname
        }()
        let reconciledProjects = Self.reconcileLiveProjects(
            workspaces: workspaces,
            summaries: &mergedList,
            existingProjects: projects,
            hostName: reconcileDefaultHostName,
            cloudProjects: effectiveCloudProjects
        )
        if reconciledProjects != projects {
            projects = reconciledProjects
        }
        if mergedList != summaries {
            summaries = mergedList
        }
        for viewedSummary in foregroundViewedToSync {
            syncViewedReadStateToBackend(cascadeId: viewedSummary.cascadeId, summary: viewedSummary)
        }

        reconcileSelectedProjectForCurrentHostScope()

        var activeHostResponded = replacedLocalUuids.contains(activeHost.instanceId)
            || replacedLocalHostNames.contains(activeHost.hostname)
        if !activeHostResponded && scope == .allHosts && activeHost.channel == .cloudRelay,
           let onlinePeerUuid = replacedLocalUuids.first,
           let onlinePeerInst = availableRelayInstances.first(where: { $0.uuid == onlinePeerUuid && $0.status.isReachable }) {
            syncRelayInstancesToHosts(
                availableRelayInstances,
                latencyMs: lastPingLatencyMs,
                preferredActiveInstance: onlinePeerInst,
                persistKeychainIfChanged: false
            )
            activeHostResponded = true
        }
        if activeHostResponded {
            if hasPairedBackend && (!isLiveBackendConnected || !activeHost.isOnline) {
                markBackendReconnected()
            } else if isLiveBackendConnected && activeHost.isOnline {
                connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
                let latencySuffix = lastPingLatencyMs.map { " · \($0)ms" } ?? ""
                connectionStatusText = "Connected · \(activeHost.hostname)\(latencySuffix)"
            }
        }

        if shouldResyncActiveCascade && !activeCascadeId.isEmpty {
            syncStepsForCascade(
                activeCascadeId,
                pollUntilIdle: activeRoute == .cascadeChat(activeCascadeId)
            )
        }

        var refreshedHostKeys = Set<String>()
        for uuid in replacedLocalUuids where !uuid.isEmpty && uuid != "unpaired" {
            refreshedHostKeys.insert("host:\(uuid)")
        }
        if refreshedHostKeys.isEmpty {
            for hostName in replacedLocalHostNames where !hostName.isEmpty {
                refreshedHostKeys.insert("host:\(hostName)")
            }
        }
        if result.refreshedCloud {
            refreshedHostKeys.insert("cloud")
            lastCloudActiveSyncAt = Date()
        }
        let syncedAt = Date()
        // A computer that only sent its projects still owes its conversation list.
        let missingListKeys = Set(
            replacedLocalUuids.filter { isRelayChannel && !isLocalSummarySyncSatisfied($0) }.map { "host:\($0)" }
        ).union(kmpEngine?.failedConversationListHostKeys ?? [])
        for key in refreshedHostKeys {
            if !missingListKeys.contains(key) { confirmedSyncedAtByHostKey[key] = syncedAt }
            summaryRevisionByHostKey[key] = (summaryRevisionByHostKey[key] ?? 0) + 1
        }
        if !refreshedHostKeys.isEmpty {
            if persistProjectionsAsync {
                let keysSnapshot = refreshedHostKeys
                Task { [weak self] in
                    await self?.persistHostProjections(refreshedHostKeys: keysSnapshot)
                }
            } else {
                await persistHostProjections(refreshedHostKeys: refreshedHostKeys)
            }
        }
        invalidatePreloadCooldowns(forHostKeys: refreshedHostKeys)
        if isCurrentSwitchGeneration {
            scheduleConversationPreload()
        }
    }

    /// Invalidates preload cooldowns and empty-title caches ONLY for cascades belonging to
    /// `hostKeys`, preserving cooldown state for all unrelated hosts across A→B→A switches.
    internal func invalidatePreloadCooldowns(forHostKeys hostKeys: Set<String>) {
        guard !hostKeys.isEmpty else { return }
        let affectedCascadeIds = Set(
            summaries.compactMap { summary -> String? in
                let key = Self.projectionHostKey(
                    isCloud: summary.isCloud,
                    instanceId: summary.originInstanceUuid,
                    hostname: summary.originHostName,
                    fallbackHostId: activeHost.instanceId,
                    fallbackHostName: activeHost.hostname
                )
                return hostKeys.contains(key) ? summary.cascadeId : nil
            }
        )
        for cid in affectedCascadeIds {
            settledEmptyTitleCascadeIds.remove(cid)
            preloadAttemptedAtByCascadeId.removeValue(forKey: cid)
        }
    }

    internal func cacheStateForScope(_ scope: AgentsHostFilterScope) -> (layer: DeviceSwitchCacheLayer, ageMs: Int64?) {
        let now = Date()
        switch scope {
        case .localHost(let id, let name):
            let hostKey = "host:\(id)"
            let syncedAt = confirmedSyncedAtByHostKey[hostKey]
            let hasItems = summaries.contains { !$0.isCloud && ($0.originInstanceUuid == id || $0.originHostName == name) }
                || projects.contains { $0.runtime != .cloud && !$0.isNoProject && ($0.originInstanceUuid == id || $0.hostName == name) }
            if hasItems || syncedAt != nil {
                let age = syncedAt.map { Int64(max(0, now.timeIntervalSince($0) * 1_000.0)) }
                return (.memory, age)
            }
            return (.none, nil)
        case .antigravityCloud:
            let syncedAt = confirmedSyncedAtByHostKey["cloud"]
            let hasItems = summaries.contains(where: \.isCloud)
                || projects.contains { $0.runtime == .cloud && !$0.isNoProject }
            if hasItems || syncedAt != nil {
                let age = syncedAt.map { Int64(max(0, now.timeIntervalSince($0) * 1_000.0)) }
                return (.memory, age)
            }
            return (.none, nil)
        case .allHosts:
            let newest = confirmedSyncedAtByHostKey.values.max() ?? (lastFullSyncAt > .distantPast ? lastFullSyncAt : nil)
            if !summaries.isEmpty || !projects.isEmpty || newest != nil {
                let age = newest.map { Int64(max(0, now.timeIntervalSince($0) * 1_000.0)) }
                return (.memory, age)
            }
            return (.none, nil)
        }
    }

    /// Serializes Keychain updates for active Cloud Relay host selection off the critical switch path,
    /// guarded by a monotonic generation so late Host A writes can never overwrite Host B.
    internal func persistActiveRelayHostCredentialsAsync(
        host: RemoteHostInstance,
        authUser: String? = nil
    ) {
        guard !isVerificationMode, host.channel == .cloudRelay else { return }
        credentialPersistGeneration &+= 1
        let expectedGen = credentialPersistGeneration
        let secretStoreRef = secretStore
        let resolvedAuthUser = authUser ?? activeAuthUser
        let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(host.endpointURL.absoluteString)
        let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
        let relayURL = URL(string: "\(originPrefix)/r/\(host.instanceId)") ?? host.endpointURL
        let previousTask = credentialPersistTask
        credentialPersistTask = Task { [weak self] in
            await previousTask?.value
            guard let self, self.credentialPersistGeneration == expectedGen else { return }
            guard let savedCreds = await secretStoreRef.loadCredentials(),
                  savedCreds.channel == .cloudRelay else {
                return
            }
            guard self.credentialPersistGeneration == expectedGen else { return }
            let updated = SavedBackendCredentials(
                endpointURLString: relayURL.absoluteString,
                channel: .cloudRelay,
                hostname: host.hostname,
                sessionCookie: savedCreds.sessionCookie,
                authUser: savedCreds.authUser ?? resolvedAuthUser,
                resolvedInstanceUuid: host.instanceId,
                relayApiKey: savedCreds.relayApiKey
            ).sanitizedForCloudRelayStorage(stripSessionCookie: false)
            if savedCreds != updated {
                await secretStoreRef.saveCredentials(updated)
            }
        }
    }

    /// Verifies that a remote mutating action targeting `targetInstanceUuid` (or Cloud when `isCloud`)
    /// has an unambiguous binding and will never cross-fire onto a different host during switching.
    public func canMutateTargetHost(
        targetInstanceUuid: String? = nil,
        isCloud: Bool = false
    ) -> Bool {
        if isVerificationMode || !hasPairedBackend { return true }
        guard isDeviceNetworkReachable else { return false }
        if isCloud {
            return isCloudOnline && !isCloudReauthRequired
        }
        let resolvedId: String? = {
            if let explicit = targetInstanceUuid, !explicit.isEmpty { return explicit }
            if case .localHost(let id, _) = selectedHostScope, !id.isEmpty { return id }
            if !activeHost.instanceId.isEmpty && activeHost.instanceId != "unpaired" { return activeHost.instanceId }
            return nil
        }()
        guard let resolvedId else {
            if let rec = deviceSwitchTelemetry.latestRecord() {
                deviceSwitchTelemetry.incrementCounters(rec.switchId, wrongTargetBlocked: 1)
            }
            return false
        }
        if case .localHost(let scopeId, _) = selectedHostScope,
           targetInstanceUuid == nil,
           scopeId != resolvedId {
            if let rec = deviceSwitchTelemetry.latestRecord() {
                deviceSwitchTelemetry.incrementCounters(rec.switchId, wrongTargetBlocked: 1)
            }
            return false
        }
        return isLocalHostOnline(instanceId: resolvedId, hostname: nil)
    }

    /// Decoupled menu tap entry that captures exact click monotonic time, returns synchronously from
    /// UIKit's `UIMenu` callback (avoiding collapse morph jank), and executes the switch on the very
    /// next main-actor turn via a store-owned task (never dropped if the menu view disappears).
    public func scheduleHostScopeSwitchFromMenu(
        _ scope: AgentsHostFilterScope,
        entryPoint: DeviceSwitchEntryPoint = .homeMenu
    ) {
        let clickedAt = deviceSwitchTelemetry.nowMs()
        if isVerificationMode {
            selectHostScope(scope, entryPoint: entryPoint, clickedAtMonotonicMs: clickedAt, forceRefresh: false)
            return
        }
        deferredMenuHostSwitchTask?.cancel()
        deferredMenuHostSwitchTask = Task { @MainActor [weak self] in
            await Task.yield()
            guard let self, !Task.isCancelled else { return }
            self.selectHostScope(scope, entryPoint: entryPoint, clickedAtMonotonicMs: clickedAt, forceRefresh: false)
        }
    }

    /// Switches the active host scope (`All Hosts`, `Antigravity Cloud`, or a specific local Mac/PC),
    /// immediately publishes local selection & cached content, and runs remote binding, verification,
    /// and incremental sync non-blockingly in the background.
    public func selectHostScope(_ scope: AgentsHostFilterScope) {
        selectHostScope(
            scope,
            entryPoint: .programmatic,
            clickedAtMonotonicMs: deviceSwitchTelemetry.nowMs(),
            forceRefresh: false
        )
    }

    public func selectHostScope(
        _ scope: AgentsHostFilterScope,
        entryPoint: DeviceSwitchEntryPoint,
        clickedAtMonotonicMs: Int64? = nil,
        forceRefresh: Bool = false
    ) {
        let clickedAt = clickedAtMonotonicMs ?? deviceSwitchTelemetry.nowMs()
        let previousScope = selectedHostScope
        let didChangeScope = (previousScope != scope)
        let sameTargetAlreadyBound: Bool = {
            guard !didChangeScope else { return false }
            if case .localHost(let id, _) = scope {
                return activeHost.instanceId == id
            }
            return true
        }()
        if sameTargetAlreadyBound && !forceRefresh && !isVerificationMode {
            reconcileSelectedProjectForCurrentHostScope(isHostScopeSwitch: false)
            return
        }

        let cacheState = cacheStateForScope(scope)
        if didChangeScope {
            selectionGeneration &+= 1
        }
        let currentSelectionGen = selectionGeneration
        let hostKey = DeviceSwitchTelemetryRecorder.scopeHostKey(scope)

        selectedHostScope = scope
        if didChangeScope { resetAutomationReadStatus() }

        // Persist scope asynchronously guarded by selectionGeneration so late Host A writes never overwrite Host B.
        Task { @MainActor [weak self] in
            guard let self, self.selectionGeneration == currentSelectionGen else { return }
            self.persistSelectedHostScope()
        }

        // Immediately isolate/restore per-host metadata so Host A's slash commands/permissions never flash on Host B.
        if case .localHost(let id, _) = scope {
            liveSlashCommands = cachedSlashCommandsByHostId[id]
            resetSlashMenuState()
        } else if scope == .antigravityCloud {
            liveSlashCommands = cachedSlashCommandsByHostId["cloud"]
            resetSlashMenuState()
        }

        let switchId = deviceSwitchTelemetry.startSwitch(
            selectionGeneration: currentSelectionGen,
            connectionGeneration: Int64(hostSwitchGeneration),
            cacheVersion: summaryRevisionByHostKey[hostKey] ?? 0,
            entryPoint: entryPoint,
            accountKey: activeAuthUser,
            fromScope: previousScope,
            toScope: scope,
            cacheLayer: cacheState.layer,
            cacheAgeMs: cacheState.ageMs,
            clickedAtMonotonicMs: clickedAt
        )

        guard !isVerificationMode, hasPairedBackend || isLiveBackendConnected else {
            if case .localHost(let id, let name) = scope,
               let matched = hosts.first(where: { $0.instanceId == id || $0.hostname == name }) {
                activeHost = matched
            }
            reconcileSelectedProjectForCurrentHostScope(isHostScopeSwitch: didChangeScope)
            deviceSwitchTelemetry.recordSelectionVisible(switchId)
            if cacheState.layer != .none {
                deviceSwitchTelemetry.recordFirstContent(switchId)
            }
            deviceSwitchTelemetry.recordInteractiveReady(switchId)
            return
        }

        // Local handover is synchronous and non-blocking; release switching indicator immediately.
        isSwitchingHost = false

        switch scope {
        case .localHost(let id, let name):
            let targetHost = resolveTargetHostInstance(id: id, name: name)
            activeHost = targetHost
            if let idx = hosts.firstIndex(where: { $0.instanceId == targetHost.instanceId }) {
                hosts[idx] = targetHost
            } else {
                hosts.insert(targetHost, at: 0)
            }
            reconcileSelectedProjectForCurrentHostScope(isHostScopeSwitch: didChangeScope)

            deviceSwitchTelemetry.recordSelectionVisible(switchId)
            if cacheState.layer != .none {
                deviceSwitchTelemetry.recordFirstContent(switchId)
            }
            deviceSwitchTelemetry.recordInteractiveReady(switchId)

            let freshAgeMs: Int64? = {
                guard let confirmedAt = lastConfirmedOnlineAtByHostId[targetHost.instanceId],
                      targetHost.isOnline else {
                    return nil
                }
                let age = Int64(max(0, Date().timeIntervalSince(confirmedAt) * 1_000.0))
                return age <= 30_000 ? age : nil
            }()
            if isCloudReauthRequired && targetHost.channel == .cloudRelay {
                isVerifyingSelectedHost = false
                verifyingTargetHostId = nil
                targetVerificationState = .authRequired(hostKey: hostKey, selectionGeneration: currentSelectionGen)
            } else if let freshAgeMs {
                isVerifyingSelectedHost = false
                verifyingTargetHostId = nil
                targetVerificationState = .verifiedReused(
                    hostKey: hostKey,
                    evidenceAgeMs: freshAgeMs,
                    selectionGeneration: currentSelectionGen
                )
                deviceSwitchTelemetry.recordRemoteReady(switchId, reusedEvidenceAgeMs: freshAgeMs)
            } else if !targetHost.isOnline {
                isVerifyingSelectedHost = false
                verifyingTargetHostId = nil
                targetVerificationState = .unverifiedOffline(
                    hostKey: hostKey,
                    lastConfirmedOnlineAt: lastConfirmedOnlineAtByHostId[targetHost.instanceId],
                    reason: "\(targetHost.hostname) is currently offline.",
                    selectionGeneration: currentSelectionGen
                )
            } else {
                isVerifyingSelectedHost = true
                verifyingTargetHostId = targetHost.instanceId
                targetVerificationState = .verifying(hostKey: hostKey, selectionGeneration: currentSelectionGen)
            }

            cancelPendingTargetRecheck()
            hostSwitchTask?.cancel()
            hostSwitchTask = Task { [weak self] in
                _ = await self?.switchActiveHost(
                    targetHost,
                    awaitRemoteVerification: false,
                    forceRefresh: forceRefresh,
                    activeSwitchId: switchId,
                    selectionGenerationSnapshot: currentSelectionGen
                )
            }

        case .antigravityCloud, .allHosts:
            reconcileSelectedProjectForCurrentHostScope(isHostScopeSwitch: didChangeScope)
            deviceSwitchTelemetry.recordSelectionVisible(switchId)
            if cacheState.layer != .none {
                deviceSwitchTelemetry.recordFirstContent(switchId)
            }
            deviceSwitchTelemetry.recordInteractiveReady(switchId)

            if isCloudReauthRequired && activeHost.channel == .cloudRelay {
                isVerifyingSelectedHost = false
                verifyingTargetHostId = nil
                targetVerificationState = .authRequired(hostKey: hostKey, selectionGeneration: currentSelectionGen)
            } else if scope == .antigravityCloud && isCloudOnline {
                isVerifyingSelectedHost = false
                verifyingTargetHostId = nil
                targetVerificationState = .verifiedReused(hostKey: hostKey, evidenceAgeMs: 0, selectionGeneration: currentSelectionGen)
                deviceSwitchTelemetry.recordRemoteReady(switchId, reusedEvidenceAgeMs: 0)
            } else {
                isVerifyingSelectedHost = true
                verifyingTargetHostId = hostKey
                targetVerificationState = .verifying(hostKey: hostKey, selectionGeneration: currentSelectionGen)
            }

            cancelPendingTargetRecheck()
            hostSwitchTask?.cancel()
            hostSwitchGeneration &+= 1
            let generation = hostSwitchGeneration
            summaryPollingTask?.cancel()
            summaryPollingTask = nil
            hostSwitchTask = Task { [weak self] in
                guard let self else { return }
                if scope == .antigravityCloud && self.activeHost.channel == .cloudRelay {
                    await self.clearDirectCloudNegativeCacheAndResetClient()
                    self.cancelAllSummaryStreams()
                }
                guard self.hostSwitchGeneration == generation else {
                    self.deviceSwitchTelemetry.markCancelled(switchId, reason: "superseded")
                    return
                }
                let ok = await self.refreshConversationsForHostScope(
                    scope,
                    forceFullSync: forceRefresh,
                    skipRelayListRefresh: false,
                    expectedGeneration: generation,
                    activeSwitchId: switchId,
                    persistProjectionsAsync: true
                )
                guard self.hostSwitchGeneration == generation else {
                    self.deviceSwitchTelemetry.markCancelled(switchId, reason: "superseded_after_sync")
                    return
                }
                self.isVerifyingSelectedHost = false
                self.verifyingTargetHostId = nil
                if ok {
                    let nowMono = self.deviceSwitchTelemetry.nowMs()
                    self.targetVerificationState = .verifiedFresh(
                        hostKey: hostKey,
                        verifiedAtMonotonicMs: nowMono,
                        selectionGeneration: currentSelectionGen
                    )
                    self.deviceSwitchTelemetry.recordFirstContent(switchId, atMonotonicMs: nowMono)
                    self.deviceSwitchTelemetry.recordRemoteReady(switchId, atMonotonicMs: nowMono)
                    self.deviceSwitchTelemetry.recordLatestReady(switchId, atMonotonicMs: nowMono)
                }
                if scope == .allHosts {
                    let reused = self.startSummarySubscriptionStream(preserveKmpStream: true)
                    self.deviceSwitchTelemetry.incrementCounters(
                        switchId,
                        subscriptionReused: reused ? 1 : 0,
                        subscriptionCreated: reused ? 0 : 1
                    )
                }
                Task { [weak self] in
                    guard let self, self.hostSwitchGeneration == generation else { return }
                    self.isHydratingSelectedHostMetadata = true
                    defer {
                        if self.hostSwitchGeneration == generation {
                            self.isHydratingSelectedHostMetadata = false
                        }
                    }
                    await self.refreshModelCatalog()
                    guard self.hostSwitchGeneration == generation else { return }
                    if self.selectedTab == .automations {
                        await self.refreshAutomations()
                    }
                    self.deviceSwitchTelemetry.recordAuxiliaryCompleted(switchId)
                }
            }
        }
    }

    private func resolveTargetHostInstance(id: String, name: String) -> RemoteHostInstance {
        if let existing = hosts.first(where: { $0.instanceId == id }) {
            return existing
        }
        if let byName = hosts.first(where: { $0.hostname == name }) {
            return byName
        }
        let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
        let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
        if let inst = availableRelayInstances.first(where: { $0.uuid == id || $0.name == name }) {
            let nextURL = URL(string: "\(originPrefix)/r/\(inst.uuid)") ?? activeHost.endpointURL
            return RemoteHostInstance(
                instanceId: inst.uuid,
                hostname: inst.name,
                version: inst.version,
                channel: .cloudRelay,
                endpointURL: nextURL,
                isOnline: inst.status.isReachable,
                latencyMs: lastPingLatencyMs ?? activeHost.latencyMs
            )
        }
        let fallbackURL = URL(string: "\(originPrefix)/r/\(id)") ?? activeHost.endpointURL
        return RemoteHostInstance(
            instanceId: id,
            hostname: name,
            version: activeHost.version,
            channel: activeHost.channel,
            endpointURL: fallbackURL,
            isOnline: isLocalHostOnline(instanceId: id, hostname: name),
            latencyMs: lastPingLatencyMs ?? activeHost.latencyMs
        )
    }

    /// Rebinds `activeHost`, `rpcClient`, Keychain target, and live summary streams to `host`
    /// without allowing cross-host failover to silently hijack a different machine if `host` is offline.
    ///
    /// - Parameter awaitRemoteVerification: `true` for Settings/Pairing callers that require verified
    ///   remote success before dismissing; `false` for fast interactive device switching where local
    ///   context handover completes immediately and remote verification/sync runs non-blockingly.
    @discardableResult
    public func switchActiveHost(
        _ host: RemoteHostInstance,
        awaitRemoteVerification: Bool = true,
        forceRefresh: Bool = false,
        activeSwitchId: String? = nil,
        selectionGenerationSnapshot: Int64? = nil
    ) async -> Bool {
        let previousChannel = activeHost.channel
        let existingRelayClient = (previousChannel == .cloudRelay) ? rpcClient : nil

        hostSwitchGeneration &+= 1
        let generation = hostSwitchGeneration
        cancelPendingTargetRecheck()
        summaryPollingTask?.cancel()
        summaryPollingTask = nil
        stepPollingTask?.cancel()
        stepPollingTask = nil

        let previousScope = selectedHostScope
        let targetScope = AgentsHostFilterScope.localHost(id: host.instanceId, name: host.hostname)
        let scopeChanged = (previousScope != targetScope)
        if scopeChanged {
            selectionGeneration &+= 1
            selectedHostScope = targetScope
            let genForPersist = selectionGeneration
            Task { @MainActor [weak self] in
                guard let self, self.selectionGeneration == genForPersist else { return }
                self.persistSelectedHostScope()
            }
        }
        let effectiveSelectionGen = selectionGenerationSnapshot ?? selectionGeneration
        let hostKey = "host:\(host.instanceId)"

        activeHost = host
        if let idx = hosts.firstIndex(where: { $0.instanceId == host.instanceId }) {
            hosts[idx] = host
        } else {
            hosts.insert(host, at: 0)
        }
        if scopeChanged {
            reconcileSelectedProjectForCurrentHostScope(isHostScopeSwitch: true)
        }

        // Only hold `isSwitchingHost` during explicit pairing/remote-verification switches;
        // fast interactive device switches keep `isSwitchingHost = false` and use non-blocking `isVerifyingSelectedHost`.
        isSwitchingHost = awaitRemoteVerification
        isVerifyingSelectedHost = true
        verifyingTargetHostId = host.instanceId
        consecutiveSyncFailures = 0
        reconnectAttemptCount = 0
        nextReconnectAt = nil
        connectionErrorText = nil
        connectionStatusText = host.isOnline
            ? "Connected · \(host.hostname)"
            : "Offline · \(host.hostname)"
        defer {
            if self.hostSwitchGeneration == generation {
                self.isSwitchingHost = false
                self.isVerifyingSelectedHost = false
                self.verifyingTargetHostId = nil
            }
        }

        if host.channel == .cloudRelay {
            hostSyncHealthTracker.advanceGeneration(hostId: host.instanceId, markSyncing: true)
            approvalSyncCoordinator.markHostCatchUpDebt(hostId: host.instanceId, reason: "host-switched")
            syncHealthRevision &+= 1
            if let client = existingRelayClient {
                let bindStartMono = deviceSwitchTelemetry.nowMs()
                await client.setTargetRelayInstance(uuid: host.instanceId, name: host.hostname)
                if let engine = kmpEngine {
                    let targetInst = availableRelayInstances.first(where: { $0.uuid == host.instanceId })
                        ?? RelayInstanceInfo(
                            uuid: host.instanceId,
                            name: host.hostname,
                            version: host.version,
                            status: host.isOnline ? .connected : .disconnected
                        )
                    do {
                        try await engine.switchToRelayInstance(targetInst)
                    } catch is CancellationError {
                        return false
                    } catch {
                        if let activeSwitchId {
                            deviceSwitchTelemetry.recordSpan(
                                activeSwitchId,
                                name: "kmp_bind_relay_target",
                                startedAtMonotonicMs: bindStartMono,
                                parallelGroup: "target_bind",
                                reuseMode: .reused,
                                blocking: false,
                                outcome: "error"
                            )
                        }
                        if self.hostSwitchGeneration == generation {
                            connectionErrorText = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
                            targetVerificationState = .unverifiedOffline(
                                hostKey: hostKey,
                                lastConfirmedOnlineAt: lastConfirmedOnlineAtByHostId[host.instanceId],
                                reason: connectionErrorText,
                                selectionGeneration: effectiveSelectionGen
                            )
                        }
                        return false
                    }
                }
                if let activeSwitchId {
                    deviceSwitchTelemetry.recordSpan(
                        activeSwitchId,
                        name: "kmp_bind_relay_target",
                        startedAtMonotonicMs: bindStartMono,
                        parallelGroup: "target_bind",
                        reuseMode: .reused,
                        blocking: false
                    )
                }
                guard self.hostSwitchGeneration == generation else { return false }

                // Offload Keychain persistence off the critical switch path via generation-serialized writer.
                persistActiveRelayHostCredentialsAsync(host: host)

                // Reconcile summary stream diff immediately after binding (reusing if target set unchanged).
                let streamReused = startSummarySubscriptionStream(preserveKmpStream: true)
                if let activeSwitchId {
                    deviceSwitchTelemetry.incrementCounters(
                        activeSwitchId,
                        subscriptionReused: streamReused ? 1 : 0,
                        subscriptionCreated: streamReused ? 0 : 1
                    )
                }

                let targetKnownAndOnline = availableRelayInstances.contains(where: {
                    $0.uuid == host.instanceId && $0.status.isReachable
                })
                let refreshed = await refreshConversationsForHostScope(
                    targetScope,
                    forceFullSync: forceRefresh,
                    skipRelayListRefresh: !forceRefresh && targetKnownAndOnline,
                    expectedGeneration: generation,
                    activeSwitchId: activeSwitchId,
                    persistProjectionsAsync: !awaitRemoteVerification
                )
                guard self.hostSwitchGeneration == generation else { return false }
                scheduleBoundedRunningApprovalCatchUp(
                    reason: .foregroundRecovery,
                    targetHostId: host.instanceId
                )

                if activeHost.instanceId != host.instanceId {
                    persistActiveRelayHostCredentialsAsync(host: activeHost)
                }

                let isVerifiedOnline = refreshed || (isLiveBackendConnected && activeHost.isOnline && lastConfirmedOnlineAtByHostId[activeHost.instanceId] != nil)
                if isVerifiedOnline {
                    let nowMono = deviceSwitchTelemetry.nowMs()
                    lastConfirmedOnlineAtByHostId[activeHost.instanceId] = Date()
                    targetVerificationState = .verifiedFresh(
                        hostKey: hostKey,
                        verifiedAtMonotonicMs: nowMono,
                        selectionGeneration: effectiveSelectionGen
                    )
                    if let activeSwitchId {
                        deviceSwitchTelemetry.recordFirstContent(activeSwitchId, atMonotonicMs: nowMono)
                        deviceSwitchTelemetry.recordRemoteReady(activeSwitchId, atMonotonicMs: nowMono)
                        deviceSwitchTelemetry.recordLatestReady(activeSwitchId, atMonotonicMs: nowMono)
                    }
                } else {
                    targetVerificationState = isCloudReauthRequired
                        ? .authRequired(hostKey: hostKey, selectionGeneration: effectiveSelectionGen)
                        : .unverifiedOffline(
                            hostKey: hostKey,
                            lastConfirmedOnlineAt: lastConfirmedOnlineAtByHostId[host.instanceId],
                            reason: connectionErrorText ?? "\(host.hostname) is offline",
                            selectionGeneration: effectiveSelectionGen
                        )
                }

                if isLiveBackendConnected && activeHost.isOnline {
                    Task { [weak self] in
                        guard let self, self.hostSwitchGeneration == generation else { return }
                        self.isHydratingSelectedHostMetadata = true
                        defer {
                            if self.hostSwitchGeneration == generation {
                                self.isHydratingSelectedHostMetadata = false
                            }
                        }
                        await self.refreshModelCatalog()
                        guard self.hostSwitchGeneration == generation else { return }
                        if self.selectedTab == .automations {
                            await self.refreshAutomations()
                        }
                        if let activeSwitchId {
                            self.deviceSwitchTelemetry.recordAuxiliaryCompleted(activeSwitchId)
                        }
                    }
                }
                return isLiveBackendConnected && activeHost.isOnline && refreshed
            }

            guard let cached = await loadSavedSessionCookie() else {
                isLiveBackendConnected = false
                connectionErrorText = "Google Sign-In required to switch to \(host.hostname)."
                connectionStatusText = "Sign in with Google"
                targetVerificationState = .authRequired(hostKey: hostKey, selectionGeneration: effectiveSelectionGen)
                return false
            }
            guard self.hostSwitchGeneration == generation else { return false }
            return await connectCloudRelay(
                relayURLString: host.endpointURL.absoluteString,
                sessionCookie: cached.cookie,
                authUser: cached.authUser ?? activeAuthUser,
                resolvedInstanceUuid: host.instanceId,
                hostName: host.hostname,
                strictTargetMatch: true
            )
        }

        let savedSession = await savedDirectSession(instanceId: host.instanceId)
        guard self.hostSwitchGeneration == generation else { return false }
        rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: savedSession?.csrfToken ?? "csrf-antigravity-ios-session-token",
            pinnedFingerprintSHA256: savedSession?.certFingerprintSHA256
        )
        let refreshed = await refreshConversationsForHostScope(
            targetScope,
            forceFullSync: forceRefresh,
            expectedGeneration: generation,
            activeSwitchId: activeSwitchId
        )
        guard self.hostSwitchGeneration == generation else { return false }
        markPermissionsHostDisconnected()
        if isLiveBackendConnected && activeHost.isOnline {
            Task { [weak self] in
                guard let self, self.hostSwitchGeneration == generation else { return }
                await self.refreshPermissionSettings(instanceUuidOverride: host.instanceId)
            }
        }
        _ = startSummarySubscriptionStream(preserveKmpStream: true)
        return isLiveBackendConnected && activeHost.isOnline && refreshed
    }

    /// Convenience wrapper for Settings / Remote Pairing host selection.
    /// Preserves the true remote verification `Bool` contract and avoids duplicate KMP calls.
    @discardableResult
    public func switchToRelayInstance(_ inst: RelayInstanceInfo) async -> Bool {
        hostSwitchTask?.cancel()
        hostSwitchTask = nil
        let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
        let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
        let relayURL = URL(string: "\(originPrefix)/r/\(inst.uuid)")
            ?? URL(string: "\(SAPISIDHashGenerator.defaultOrigin)/r/\(inst.uuid)")!
        let targetHost = RemoteHostInstance(
            instanceId: inst.uuid,
            hostname: inst.name,
            version: inst.version,
            channel: .cloudRelay,
            endpointURL: relayURL,
            isOnline: inst.status.isReachable,
            latencyMs: lastPingLatencyMs ?? activeHost.latencyMs
        )
        return await switchActiveHost(targetHost, awaitRemoteVerification: true, forceRefresh: false)
    }

    public func selectHost(_ host: RemoteHostInstance) {
        if !isVerificationMode && (hasPairedBackend || isLiveBackendConnected) {
            selectedHostScope = .localHost(id: host.instanceId, name: host.hostname)
            persistSelectedHostScope()
            hostSwitchTask?.cancel()
            hostSwitchTask = Task { [weak self] in
                _ = await self?.switchActiveHost(host)
            }
            return
        }
        activeHost = host
        selectedHostScope = .localHost(id: host.instanceId, name: host.hostname)
        rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: "csrf-antigravity-ios-session-token"
        )
    }

    /// Explicitly selects the active Home composer project (or `No Project`) and persists it for
    /// the current host scope without navigating away from the current screen.
    public func selectHomeProject(_ projectSlug: String, workspaceUri: String? = nil) {
        let trimmed = projectSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        selectedProjectIsFallback = false
        if AntigravityCloudDetector.isExplicitNoProjectSelection(trimmed) {
            selectedProjectId = AntigravityCloudDetector.noProjectDisplayName
            selectedWorkspaceUri = ""
            persistSelectedProjectForCurrentScope(AntigravityCloudDetector.noProjectDisplayName)
        } else if let project = projects.first(where: { !$0.isNoProject && $0.id == trimmed })
            ?? projects.first(where: { !$0.isNoProject && projectMatchesHostScope($0) && $0.name == trimmed })
            ?? projects.first(where: { !$0.isNoProject && $0.name == trimmed }) {
            selectedProjectId = project.id
            selectedWorkspaceUri = workspaceUri ?? project.workspaceUri
            persistSelectedProjectForCurrentScope(project.id)
        } else {
            selectedProjectId = trimmed
            if let workspaceUri {
                selectedWorkspaceUri = workspaceUri
            }
            if !trimmed.isEmpty {
                persistSelectedProjectForCurrentScope(trimmed)
            }
        }
    }

    public func selectProject(_ projectSlug: String) {
        discardPendingDraftConversation()
        discardUnsentEmptyLocalDrafts()
        selectHomeProject(projectSlug)
        selectedTab = .agents
        activeRoute = .tabRoot
    }

    public func toggleProjectExpandedInHome(_ projectSlug: String) {
        guard let idx = projects.firstIndex(where: { $0.id == projectSlug }) else { return }
        projects[idx].isExpandedInHome.toggle()
    }

    public func selectWorkspace(_ workspaceUri: String) {
        selectedWorkspaceUri = workspaceUri
        selectedWorktreeFilter = nil
        if let firstCascade = summaries.first(where: { $0.workspaceUri == workspaceUri && !$0.isArchived }) {
            selectCascade(firstCascade.cascadeId)
        }
    }

    public func selectSwarmWorker(_ workerId: String, name: String) {
        guard !workerId.isEmpty, workerId != activeCascadeId else { return }
        if let parent = routingSummary(for: activeCascadeId), !parent.isCloud,
           let uuid = parent.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
           !uuid.isEmpty, uuid != "auto", uuid != "unpaired" {
            // This route must survive drawer refresh without adding a synthetic drawer entry.
            swarmWorkerRoutes[workerId] = CascadeSummary(
                cascadeId: workerId, title: "@\(name)", projectSlug: "", workspaceUri: "",
                branchName: "", status: .unspecified, stepCount: 0, currentStepIndex: 0,
                totalSteps: 0, modelLabel: "", isCloud: false,
                originInstanceUuid: uuid, originHostName: parent.originHostName
            )
            kmpEngine?.bindSwarmWorker(workerId: workerId, workerName: name, desktopUuid: uuid, hostName: parent.originHostName)
        }
        selectCascade(workerId, prioritizeLatestRefresh: true)
    }

    public func selectCascade(_ rawCascadeId: String, prioritizeLatestRefresh: Bool = false) {
        discardPendingDraftConversation()
        let matchedIdx = summaries.firstIndex(where: { $0.cascadeId == rawCascadeId })
            ?? summaries.firstIndex(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, rawCascadeId) })
        let cascadeId = matchedIdx.map { summaries[$0].cascadeId } ?? rawCascadeId
        chatSelectionGeneration &+= 1
        // activeCascadeId.didSet records a changed selection. Reopening the same chat skips didSet.
        if Self.canonicalDraftCascadeKey(activeCascadeId) == Self.canonicalDraftCascadeKey(cascadeId) {
            kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: "select")
        }
        // Preempt unrelated speculative preloads immediately on tap so candidate prefetch never delays the active open.
        preemptNonTargetPreloads(keeping: cascadeId, targetCascadeId: cascadeId)
        discardUnsentEmptyLocalDrafts(excluding: cascadeId)
        let resolvedIdx = summaries.firstIndex(where: { $0.cascadeId == cascadeId })
        if cascadeId != rawCascadeId,
           let aliasSteps = stepsByCascadeId.removeValue(forKey: rawCascadeId),
           stepsByCascadeId[cascadeId] == nil {
            stepsByCascadeId[cascadeId] = aliasSteps
        }
        let didChangeCascade = cascadeId != activeCascadeId
        if didChangeCascade && editingQueuedMessageId != nil {
            cancelEditingQueuedMessage()
        }
        if didChangeCascade && !prioritizeLatestRefresh {
            pendingPrioritizedRefreshCascadeId = nil
        }
        if didChangeCascade && !activeCascadeId.isEmpty {
            flushPendingStepsPersistence(for: activeCascadeId)
        }
        activeCascadeId = cascadeId
        kmpEngine?.markChatOpened(cascadeId: cascadeId)
        isAutoScrollPinnedToBottom = true
        openTurnFold(for: cascadeId)
        if (stepsByCascadeId[cascadeId] ?? []).isEmpty,
           let peekedSteps = projectionStore.peekCachedSteps(cascadeId: cascadeId),
           !peekedSteps.isEmpty {
            // Populate memory immediately so `syncStepsForCascade` sees cached content (no spinner cover
            // and no redundant disk read), while keeping heavy >40-step projection off the main thread.
            stepsByCascadeId[cascadeId] = peekedSteps
            if !isVerificationMode && peekedSteps.count > 40 {
                scheduleOffMainChatProjection(
                    cascadeId: cascadeId,
                    steps: peekedSteps,
                    includeEmbedHarvest: true,
                    applyStepsToStore: false
                )
            }
        }
        if didChangeCascade && !isVerificationMode {
            activeArtifacts = []
            selectedArtifactPath = ""
            planComments = []
            conversationOverview = ConversationOverviewSnapshot()
            activeTurnDiffs = []
            turnDiffLoadFailure = nil
            artifactsLoadFailure = nil
            hasReadArtifacts = false
            selectedDiffFileIndex = 0
            selectedDiffTurn = 0
            pendingSelectedDiffFilePath = nil
            if !isUnsentLocalNewConversation(cascadeId) {
                composerAttachments = []
                isSlashPopupDismissedManually = false
            }
        }
        isSyncingLatestSteps = false
        let viewedNow = Date()
        var shouldSyncViewedAnnotation = false
        var forceSyncViewedAnnotation = false
        var canonicalCascadeIdForViewSync = cascadeId
        var viewedSummarySnapshot: CascadeSummary? = nil
        if let idx = resolvedIdx {
            canonicalCascadeIdForViewSync = summaries[idx].cascadeId
            viewedSummarySnapshot = summaries[idx]
            let wasUnread = summaries[idx].isUnread
            let isActiveOrWaiting = summaries[idx].isEffectivelyRunning
                || summaries[idx].status == .waiting
                || summaries[idx].status == .blocked
            let serverViewBehind = isServerViewBehind(summaries[idx])
            shouldSyncViewedAnnotation = !isActiveOrWaiting && (wasUnread || serverViewBehind)
            forceSyncViewedAnnotation = wasUnread
            if !isActiveOrWaiting {
                locallyViewedAtByCascadeId[cascadeId] = viewedNow
                locallyViewedAtByCascadeId[canonicalCascadeIdForViewSync] = viewedNow
                if wasUnread {
                    var updated = summaries[idx]
                    updated.isUnread = false
                    if hasPairedBackend || isLiveBackendConnected {
                        updated.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                            status: updated.status,
                            stepCount: updated.stepCount,
                            isUnread: false
                        )
                    }
                    summaries[idx] = updated
                }
            }
        }
        if let cachedSteps = stepsByCascadeId[cascadeId], !cachedSteps.isEmpty {
            if !isVerificationMode && cachedSteps.count > 40 {
                if displayItemsCacheByCascadeId[cascadeId] == nil {
                    scheduleOffMainChatProjection(
                        cascadeId: cascadeId,
                        steps: cachedSteps,
                        includeEmbedHarvest: true,
                        applyStepsToStore: false
                    )
                }
            } else {
                harvestEmbedResources(from: cachedSteps)
            }
            if let latestCfgStep = cachedSteps.last(where: {
                $0.type == .userInput && ($0.recordedExecutionMode != nil || $0.recordedModelId != nil)
            }) {
                applyRecordedConversationConfig(from: latestCfgStep)
            }
        }
        noteRequestOnOpening(cascadeId)
        activeRoute = .cascadeChat(cascadeId)
        unreadStreamingStepCount = 0
        isAutoScrollPinnedToBottom = true
        if let failed = lastFailedSendByCascadeId[cascadeId] {
            stepLoadErrorText = Self.formatSendBannerMessage(failed.errorMessage)
        }
        if shouldSyncViewedAnnotation, !isUnsentLocalNewConversation(cascadeId) {
            let selectedSummary = routingSummary(for: cascadeId) ?? viewedSummarySnapshot
            syncViewedReadStateToBackend(
                cascadeId: canonicalCascadeIdForViewSync,
                summary: selectedSummary,
                force: forceSyncViewedAnnotation
            )
        }
        if hasPairedBackend || isLiveBackendConnected {
            if isUnsentLocalNewConversation(cascadeId) {
                cancelActiveStepSyncAndResetLoading()
                if Self.isOptimisticLocalDraftId(cascadeId), (stepsByCascadeId[cascadeId] ?? []).isEmpty {
                    let storeRef = projectionStore
                    Task { [weak self] in
                        let cached = await storeRef.loadProjectedSteps(cascadeId: cascadeId)
                        guard !cached.isEmpty, let self else { return }
                        if (self.stepsByCascadeId[cascadeId] ?? []).isEmpty {
                            self.stepsByCascadeId[cascadeId] = cached
                            self.harvestEmbedResources(from: cached)
                        }
                    }
                }
                return
            }
            let selectedSummary = routingSummary(for: cascadeId)
            if prioritizeLatestRefresh && !isVerificationMode {
                let isCloudTarget = resolveEffectiveCloudRuntime(for: cascadeId, summary: selectedSummary)
                let isActivelyConnecting = !isLiveBackendConnected
                    && (isConnectingToBackend || connectionLifecyclePhase == .connecting)
                let isConfirmedOfflineLocal = hasPairedBackend
                    && !isActivelyConnecting
                    && !isCloudTarget
                    && !isSummaryHostOnline(selectedSummary)
                if !isConfirmedOfflineLocal {
                    pendingPrioritizedRefreshCascadeId = cascadeId
                }
                if isDeviceNetworkReachable && !isConfirmedOfflineLocal {
                    isSyncingLatestSteps = true
                }
                syncStepsForCascade(
                    cascadeId,
                    pollUntilIdle: true,
                    forceRefresh: !isConfirmedOfflineLocal,
                    showLatestSyncIndicator: isSyncingLatestSteps
                )
            } else {
                let cachedStepsForSelect = stepsByCascadeId[cascadeId] ?? []
                let isCloudTarget = resolveEffectiveCloudRuntime(for: cascadeId, summary: selectedSummary)
                let isActivelyConnecting = !isLiveBackendConnected
                    && (isConnectingToBackend || connectionLifecyclePhase == .connecting)
                let isConfirmedOfflineLocal = hasPairedBackend
                    && !isActivelyConnecting
                    && !isCloudTarget
                    && !isSummaryHostOnline(selectedSummary)
                let isAlreadyActiveSummary = selectedSummary.map {
                    $0.status == .inProgress || $0.status == .pending || $0.status == .waiting || $0.status == .blocked
                } ?? false
                let shouldShowStaleRevalidationPill = !isVerificationMode
                    && isDeviceNetworkReachable
                    && !isConfirmedOfflineLocal
                    && !cachedStepsForSelect.isEmpty
                    && !isAlreadyActiveSummary
                    && !CascadeStep.hasActiveTrailingStep(in: cachedStepsForSelect)
                    && !CascadeStep.hasUnansweredLatestUserTurn(in: cachedStepsForSelect)
                    && !isIdleCachedTrajectoryFresh(
                        cascadeId: cascadeId,
                        cachedSteps: cachedStepsForSelect,
                        summary: selectedSummary
                    )
                syncStepsForCascade(
                    cascadeId,
                    pollUntilIdle: true,
                    showLatestSyncIndicator: shouldShowStaleRevalidationPill
                )
            }
        } else {
            cancelActiveStepSyncAndResetLoading()
        }
    }


    // MARK: - Conversation Context Menu & Swipe Actions (`UE03`)

    private func listedIndex(of cascadeId: String) -> Int? {
        summaries.firstIndex { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId) }
    }

    private func listedConversation(_ cascadeId: String) -> CascadeSummary? {
        listedIndex(of: cascadeId).map { summaries[$0] }
    }

    internal func pinCascade(_ cascadeId: String) {
        guard let listed = listedConversation(cascadeId), !listed.isPinned else { return }
        setCascadePinned(cascadeId, isPinned: true, known: listed)
    }

    public func togglePinCascade(_ cascadeId: String) {
        guard let listed = listedConversation(cascadeId) else { return }
        setCascadePinned(cascadeId, isPinned: !listed.isPinned, known: listed)
    }

    /// Undo and Retry set a value, they never toggle: by then a refreshed list can say something else.
    /// - Parameter known: the conversation as it was at the tap. A refreshed list may have dropped it since.
    private func setCascadePinned(_ cascadeId: String, isPinned: Bool, known: CascadeSummary) {
        let existing = listedConversation(cascadeId) ?? known
        if let idx = listedIndex(of: cascadeId) {
            summaries[idx].isPinned = isPinned
            summaries[idx].hasAuthoritativeAnnotations = true
        }
        recordPendingPinOverride(cascadeId: cascadeId, isPinned: isPinned)
        let undoAction: (@MainActor () -> Void)? = isPinned
            ? { @MainActor [weak self] in self?.setCascadePinned(cascadeId, isPinned: false, known: existing) }
            : nil
        let originUuid = existing.originInstanceUuid
        let snapshot = summaries
        let storeRef = projectionStore
        let clientRef = rpcClient
        let engineRef = kmpEngine
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        let opKey = "pin:\(cascadeId)"
        let needsHostConfirm = !isVerify && (isLive || (engineRef?.supportsNativePinSync == true) || clientRef != nil)
        if needsHostConfirm {
            schedulePendingActionFeedback(
                operationKey: opKey,
                feedback: .pendingPin(isPinning: isPinned)
            )
        }
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard needsHostConfirm else {
                self?.postActionFeedback(.confirmedPin(isPinned: isPinned), onAction: undoAction)
                return
            }
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    try await engineRef.pinConversation(
                        cascadeId: cascadeId,
                        isPinned: isPinned,
                        instanceUuidOverride: originUuid
                    )
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    try await activeClient.pinCascade(
                        cascadeId: cascadeId,
                        isPinned: isPinned,
                        instanceUuidOverride: originUuid
                    )
                    await self?.refreshHostCapabilitiesFromClient()
                } else {
                    throw Self.hostOfflineError
                }
                guard let self else { return }
                self.cancelPendingActionFeedback(operationKey: opKey)
                self.postActionFeedback(.confirmedPin(isPinned: isPinned), onAction: undoAction)
            } catch {
                guard let self else { return }
                self.cancelPendingActionFeedback(operationKey: opKey)
                self.clearPendingPinOverride(cascadeId: cascadeId)
                if let idx = self.listedIndex(of: cascadeId) {
                    self.summaries[idx].isPinned = !isPinned
                }
                let reason = self.noteFailedConversationWrite(error)
                self.postActionFeedback(
                    .failedPin(isPinning: isPinned, reasonEn: reason.en, reasonZh: reason.zh),
                    onAction: { [weak self] in
                        self?.setCascadePinned(cascadeId, isPinned: isPinned, known: existing)
                    }
                )
                await storeRef.saveProjectedSummaries(self.summaries)
                await self.refreshHostCapabilitiesFromClient()
            }
        }
    }

    private static let hostOfflineError = NSError(
        domain: "AntigravityOffline",
        code: -1009,
        userInfo: [NSLocalizedDescriptionKey: "Host is offline"]
    )

    /// Marks the computer offline when that is why, and gives the reason for the toast.
    private func noteFailedConversationWrite(_ error: Error) -> (en: String, zh: String) {
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            markLocalHostOffline(
                instanceUuid: activeHost.instanceId,
                hostname: activeHost.hostname,
                error: error
            )
        }
        return resolveActionFailureReason(error)
    }

    public func toggleUnreadCascade(_ cascadeId: String) {
        guard let listed = listedConversation(cascadeId) else { return }
        setCascadeUnread(cascadeId, isUnread: !listed.isUnread, known: listed)
    }

    /// Marking as read says so, with Undo. Marking as unread shows in the row itself.
    /// - Parameter known: the conversation as it was at the tap. A refreshed list may have dropped it since.
    private func setCascadeUnread(_ cascadeId: String, isUnread: Bool, known: CascadeSummary) {
        let existing = listedConversation(cascadeId) ?? known
        let previousViewedLocal = locallyViewedAtByCascadeId[existing.cascadeId]
        applyUnreadBatchLocally(targets: [existing], isUnread: isUnread)
        if !isUnread {
            postActionFeedback(.markedRead(), onAction: { [weak self] in
                self?.setCascadeUnread(cascadeId, isUnread: true, known: existing)
            })
        }
        guard !isVerificationMode, !cascadeId.hasPrefix("cas-") else { return }
        let engineRef = kmpEngine
        let clientRef = rpcClient
        // Without a paired computer there is nothing to tell it, and the phone's own state stands.
        let isLive = isLiveBackendActive
        Task { [weak self] in
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    try await engineRef.setConversationUnread(
                        cascadeId: cascadeId,
                        isUnread: isUnread,
                        instanceUuidOverride: existing.originInstanceUuid
                    )
                    if !isUnread {
                        self?.confirmServerViewedTime(
                            cascadeId: existing.cascadeId,
                            viewedAt: max(Date(), existing.updatedAt)
                        )
                    }
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    let confirmedViewed = try await activeClient.setCascadeUnread(
                        cascadeId: cascadeId,
                        isUnread: isUnread,
                        updatedAt: existing.updatedAt,
                        instanceUuidOverride: existing.originInstanceUuid,
                        isCloud: existing.isCloud
                    )
                    if !isUnread, let confirmedViewed {
                        self?.confirmServerViewedTime(cascadeId: existing.cascadeId, viewedAt: confirmedViewed)
                    }
                    await self?.refreshHostCapabilitiesFromClient()
                } else {
                    throw Self.hostOfflineError
                }
            } catch {
                guard let self, isLive else { return }
                self.applyUnreadBatchLocally(targets: [existing], isUnread: !isUnread)
                self.clearPendingUnreadOverride(cascadeId: cascadeId)
                if !isUnread {
                    self.clearConfirmedReadGuard(cascadeId: existing.cascadeId)
                }
                self.locallyViewedAtByCascadeId[existing.cascadeId] = previousViewedLocal
                if let idx = self.listedIndex(of: cascadeId) {
                    self.summaries[idx].lastUserViewTime = existing.lastUserViewTime
                }
                let reason = self.noteFailedConversationWrite(error)
                self.postActionFeedback(
                    .failedUnread(isUnread: isUnread, reasonEn: reason.en, reasonZh: reason.zh),
                    onAction: { [weak self] in
                        self?.setCascadeUnread(cascadeId, isUnread: isUnread, known: existing)
                    }
                )
                await self.projectionStore.saveProjectedSummaries(self.summaries)
                await self.refreshHostCapabilitiesFromClient()
            }
        }
    }

    public func renameCascade(_ cascadeId: String, newTitle: String) {
        let trimmed = newTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              let idx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        let previousTitle = summaries[idx].title
        let previousHasResolvedTitle = summaries[idx].hasResolvedTitle
        summaries[idx].title = trimmed
        summaries[idx].hasResolvedTitle = true
        let originUuid = summaries[idx].originInstanceUuid
        let snapshot = summaries
        let storeRef = projectionStore
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard !isVerify else { return }
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    try await engineRef.renameConversation(
                        cascadeId: cascadeId,
                        newTitle: trimmed,
                        instanceUuidOverride: originUuid
                    )
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    try await activeClient.renameCascade(cascadeId: cascadeId, newTitle: trimmed, instanceUuidOverride: originUuid)
                    await self?.refreshHostCapabilitiesFromClient()
                } else if !cascadeId.hasPrefix("cas-") {
                    throw Self.hostOfflineError
                }
            } catch {
                guard let self, isLive else { return }
                if let rIdx = self.summaries.firstIndex(where: { $0.cascadeId == cascadeId }) {
                    self.summaries[rIdx].title = previousTitle
                    self.summaries[rIdx].hasResolvedTitle = previousHasResolvedTitle
                    await storeRef.saveProjectedSummaries(self.summaries)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    what: ("rename the conversation", "重命名对话"),
                    retry: { [weak self] in self?.renameCascade(cascadeId, newTitle: trimmed) }
                )
            }
        }
    }

    public func moveCascade(_ cascadeId: String, toProject projectSlug: String) {
        guard let idx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        let previousSlug = summaries[idx].projectSlug
        let previousUri = summaries[idx].workspaceUri
        summaries[idx].projectSlug = projectSlug
        let targetUri = projects.first(where: { $0.id == projectSlug })?.workspaceUri ?? summaries[idx].workspaceUri
        summaries[idx].workspaceUri = targetUri
        let originUuid = summaries[idx].originInstanceUuid
        let snapshot = summaries
        let storeRef = projectionStore
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard let clientRef else { return }
            do {
                try await clientRef.moveCascadeToWorkspace(cascadeId: cascadeId, workspaceUri: targetUri, instanceUuidOverride: originUuid)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let rIdx = self.summaries.firstIndex(where: { $0.cascadeId == cascadeId }) {
                    self.summaries[rIdx].projectSlug = previousSlug
                    self.summaries[rIdx].workspaceUri = previousUri
                    await storeRef.saveProjectedSummaries(self.summaries)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    what: ("move the conversation", "移动对话"),
                    retry: { [weak self] in self?.moveCascade(cascadeId, toProject: projectSlug) }
                )
            }
        }
    }

    public func setCascadeArchived(_ cascadeId: String, isArchived: Bool) {
        guard let listed = listedConversation(cascadeId) else { return }
        setCascadeArchived(cascadeId, isArchived: isArchived, listedOrKnown: listed, before: nil)
    }

    /// - Parameter before: the conversation as it was before it was archived. Undo brings it back like that, pinned or not,
    ///   also when a refreshed list has left it out.
    private func setCascadeArchived(
        _ cascadeId: String,
        isArchived: Bool,
        listedOrKnown existing: CascadeSummary,
        before: CascadeSummary?
    ) {
        let original = isArchived ? existing : (before ?? existing)
        if isArchived {
            if let idx = listedIndex(of: cascadeId) {
                summaries[idx].isArchived = true
                summaries[idx].isPinned = false
                summaries[idx].hasAuthoritativeAnnotations = true
            }
            clearPendingPinOverride(cascadeId: cascadeId)
        } else {
            var restored = existing
            restored.isArchived = false
            restored.isPinned = original.isPinned
            restored.hasAuthoritativeAnnotations = true
            putBackInList(restored)
        }
        recordPendingArchiveOverride(cascadeId: cascadeId, isArchived: isArchived)
        let originUuid = existing.originInstanceUuid
        if isArchived, activeCascadeId == cascadeId, let next = filteredSummaries.first {
            activeCascadeId = next.cascadeId
        }
        let snapshot = summaries
        let storeRef = projectionStore
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        let opKey = "archive:\(cascadeId)"
        let needsHostConfirm = !isVerify && (isLive || (engineRef?.supportsNativePinSync == true) || clientRef != nil)
        if needsHostConfirm {
            schedulePendingActionFeedback(
                operationKey: opKey,
                feedback: .pendingArchive(isArchiving: isArchived)
            )
        }
        let again: @MainActor (Bool) -> Void = { [weak self] nextArchived in
            guard let self else { return }
            self.setCascadeArchived(
                cascadeId,
                isArchived: nextArchived,
                listedOrKnown: self.listedConversation(cascadeId) ?? existing,
                before: original
            )
        }
        let undoAction: (@MainActor () -> Void)? = isArchived ? { @MainActor in again(false) } : nil
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard needsHostConfirm else {
                self?.postActionFeedback(
                    .confirmedArchive(isArchived: isArchived),
                    onAction: undoAction
                )
                return
            }
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    try await engineRef.setConversationArchived(
                        cascadeId: cascadeId,
                        isArchived: isArchived,
                        instanceUuidOverride: originUuid
                    )
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    try await activeClient.archiveCascade(cascadeId: cascadeId, isArchived: isArchived, instanceUuidOverride: originUuid)
                    await self?.refreshHostCapabilitiesFromClient()
                } else {
                    throw Self.hostOfflineError
                }
                guard let self else { return }
                self.cancelPendingActionFeedback(operationKey: opKey)
                self.postActionFeedback(
                    .confirmedArchive(isArchived: isArchived),
                    onAction: undoAction
                )
            } catch {
                guard let self else { return }
                self.cancelPendingActionFeedback(operationKey: opKey)
                self.clearPendingArchiveOverride(cascadeId: cascadeId)
                if let idx = self.listedIndex(of: cascadeId) {
                    self.summaries[idx].isArchived = !isArchived
                    self.summaries[idx].isPinned = existing.isPinned
                }
                let reason = self.noteFailedConversationWrite(error)
                self.postActionFeedback(
                    .failedArchive(isArchiving: isArchived, reasonEn: reason.en, reasonZh: reason.zh),
                    onAction: { @MainActor in again(isArchived) }
                )
                await storeRef.saveProjectedSummaries(self.summaries)
                await self.refreshHostCapabilitiesFromClient()
            }
        }
    }

    /// Takes the row's place, or puts it where its time belongs. A list that was on its way may still leave it out for a while.
    private func putBackInList(_ summary: CascadeSummary) {
        recentlyCreatedCascadeExpiryById[summary.cascadeId] = Date().addingTimeInterval(120)
        if let idx = listedIndex(of: summary.cascadeId) {
            summaries[idx] = summary
            return
        }
        let place = summaries.firstIndex { $0.updatedAt < summary.updatedAt } ?? summaries.endIndex
        summaries.insert(summary, at: place)
    }

    public func archiveCascade(_ cascadeId: String) {
        setCascadeArchived(cascadeId, isArchived: true)
    }

    public func deleteCascade(_ cascadeId: String) {
        guard let removedIdx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        let removedSummary = summaries.remove(at: removedIdx)
        let removedSteps = stepsByCascadeId.removeValue(forKey: cascadeId)
        clearPendingPinOverride(cascadeId: cascadeId)
        clearPendingArchiveOverride(cascadeId: cascadeId)
        clearPendingUnreadOverride(cascadeId: cascadeId)
        clearPendingMarkRead(cascadeId: cascadeId)
        clearConfirmedReadGuard(cascadeId: cascadeId)
        removeDraft(forCascadeId: cascadeId)
        retryingOutboxByCascadeId.removeValue(forKey: cascadeId)
        clearResolvedFailedSend(for: cascadeId)
        let originUuid = removedSummary.originInstanceUuid
        if activeCascadeId == cascadeId, let next = filteredSummaries.first {
            activeCascadeId = next.cascadeId
        }
        let snapshot = summaries
        let storeRef = projectionStore
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard !isVerify else { return }
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    try await engineRef.deleteConversation(
                        cascadeId: cascadeId,
                        instanceUuidOverride: originUuid
                    )
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    try await activeClient.deleteCascade(cascadeId: cascadeId, instanceUuidOverride: originUuid)
                    await self?.refreshHostCapabilitiesFromClient()
                } else if !cascadeId.hasPrefix("cas-") {
                    throw Self.hostOfflineError
                }
            } catch {
                guard let self, isLive else { return }
                if !self.summaries.contains(where: { $0.cascadeId == cascadeId }) {
                    let insertIdx = min(removedIdx, self.summaries.count)
                    self.summaries.insert(removedSummary, at: insertIdx)
                    if let removedSteps {
                        self.stepsByCascadeId[cascadeId] = removedSteps
                    }
                    await storeRef.saveProjectedSummaries(self.summaries)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    what: ("delete the conversation", "删除对话"),
                    retry: { [weak self] in self?.deleteCascade(cascadeId) }
                )
            }
        }
    }


    // MARK: - Full-Text Search, Slash Commands & Typo-Tolerant @Mentions

    public func runFullTextConversationSearch(_ query: String) async {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            remoteSearchResults = []
            isSearchingAllConversations = false
            return
        }
        isSearchingAllConversations = true
        defer { isSearchingAllConversations = false }

        if let client = rpcClient, (hasPairedBackend || isLiveBackendConnected),
           let remote = try? await client.searchAllConversations(query: trimmed),
           !remote.isEmpty {
            remoteSearchResults = remote
            return
        }

        // Offline/local full-text fallback across titles, previews, and loaded step contents
        let q = trimmed.lowercased()
        remoteSearchResults = summaries.filter { summary in
            if summary.title.lowercased().contains(q)
                || summary.projectSlug.lowercased().contains(q)
                || summary.statusSubtitle.lowercased().contains(q)
                || (summary.lastMessagePreview?.lowercased().contains(q) ?? false) {
                return true
            }
            if let steps = stepsByCascadeId[summary.cascadeId] {
                return steps.contains { step in
                    (step.userInput?.lowercased().contains(q) ?? false)
                        || (step.plannerResponse?.response.lowercased().contains(q) ?? false)
                }
            }
            return false
        }
    }

    public func filteredSlashCommands(
        for draft: String,
        isRemoteOverride: Bool? = nil,
        isNewConversation: Bool = false
    ) -> [SlashCommandItem] {
        let isRemote = isRemoteOverride ?? (activeSummary?.isCloud ?? false)
        return SlashCommandItem.filterForDraft(
            draft,
            isRemoteAgent: isRemote,
            customSkills: effectiveCustomSkillsForSlashMenu,
            isNewConversation: isNewConversation,
            liveCommands: (isRemote || isVerificationMode) ? nil : liveSlashCommands
        )
    }

    public func filteredMentionCandidates(for query: String) -> [ContextCandidateItem] {
        filteredMentionCandidates(
            for: query,
            isCloudSession: isActiveSessionCloud,
            workspaceUri: selectedWorkspaceUri,
            hostSearchFiles: [],
            browseFilter: nil
        )
    }

    public func filteredMentionCandidates(
        for query: String,
        isCloudSession: Bool,
        workspaceUri: String,
        hostSearchFiles: [WorkspaceFileSearchItem] = [],
        browseFilter: MentionBrowseCategory? = nil,
        activeCascadeId activeCascadeIdOverride: String? = nil,
        maxPerSection: Int = 12
    ) -> [ContextCandidateItem] {
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let liveRules = (isLive && !hasLiveCustomizationsCatalog) ? [] : customizations.rules
        let livePlugins = (isLive && !hasLiveCustomizationsCatalog) ? [] : customizations.plugins
        let indexedFiles: [String] = {
            if isCloudSession { return [] }
            let trimmedWs = workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines)
            let matching = trimmedWs.isEmpty
                ? workspaces
                : workspaces.filter { $0.workspaceUri.caseInsensitiveCompare(trimmedWs) == .orderedSame }
            return (matching.isEmpty ? workspaces : matching).flatMap(\.indexedFiles)
        }()
        let fixtures = isVerificationMode ? contextCandidates : []
        return MentionAutocompleteEngine.buildCandidates(
            query: query,
            isCloudSession: isCloudSession,
            hostSearchFiles: hostSearchFiles,
            workspaceIndexedFiles: indexedFiles,
            workspaceUri: workspaceUri,
            rules: liveRules,
            conversations: summaries.filter { !isUnsentLocalNewConversation($0.cascadeId) },
            plugins: livePlugins,
            fixtureCandidates: fixtures,
            activeCascadeId: activeCascadeIdOverride ?? activeCascadeId,
            browseFilter: browseFilter,
            maxPerSection: maxPerSection
        )
    }

    public func resolveWorkspaceBrowseRootUri(
        workspaceUri: String?,
        instanceUuidOverride: String? = nil
    ) -> String? {
        let cleanedWs = workspaceUri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if cleanedWs.hasPrefix("cloud://") { return nil }
        if !cleanedWs.isEmpty { return cleanedWs }
        let targetUuid = instanceUuidOverride?.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveTargetUuid = (targetUuid?.isEmpty == false) ? targetUuid : nil
        let roots = collectLocalWorkspaceRootsForMention(targetInstanceUuid: effectiveTargetUuid)
        return roots.count == 1 ? roots[0].uri : nil
    }

    /// Lists a workspace directory for `@`, Files, and Folders. With `onCachedResult`, the last known listing
    /// is reported at once and the returned refresh keeps those rows when the host cannot be reached.
    public func browseWorkspaceDirectoryForMention(
        directoryPath: String = "",
        workspaceRootUri: String? = nil,
        isCloudSession: Bool = false,
        instanceUuidOverride: String? = nil,
        forceRefresh: Bool = false,
        onCachedResult: (@MainActor (WorkspaceFileSearchResult) -> Void)? = nil
    ) async -> WorkspaceFileSearchResult? {
        guard !isVerificationMode, !isCloudSession else { return nil }
        let cleanedDir = directoryPath.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanedRoot = workspaceRootUri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if cleanedDir.hasPrefix("cloud://") || cleanedRoot.hasPrefix("cloud://") { return nil }

        let targetUuid = instanceUuidOverride?.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveTargetUuid = (targetUuid?.isEmpty == false) ? targetUuid : nil

        let resolvedDir: String
        let resolvedRoot: String
        if cleanedDir.isEmpty && cleanedRoot.isEmpty {
            let knownLocalWorkspaces = collectLocalWorkspaceRootsForMention(targetInstanceUuid: effectiveTargetUuid)
            if knownLocalWorkspaces.isEmpty { return nil }
            if knownLocalWorkspaces.count > 1 {
                return WorkspaceFileSearchResult(files: Self.workspaceRootFolderItems(knownLocalWorkspaces))
            }
            resolvedRoot = knownLocalWorkspaces[0].uri
            resolvedDir = resolvedRoot
        } else {
            resolvedRoot = cleanedRoot.isEmpty ? cleanedDir : cleanedRoot
            resolvedDir = cleanedDir.isEmpty ? resolvedRoot : cleanedDir
        }

        var shownFiles: [WorkspaceFileSearchItem] = []
        let showCached: @MainActor (WorkspaceFileSearchResult) -> Void = { cached in
            shownFiles = cached.files
            onCachedResult?(cached)
        }
        if let engine = kmpEngine {
            do {
                guard onCachedResult != nil else {
                    return try await engine.browseWorkspaceDirectory(
                        directoryPath: resolvedDir,
                        workspaceRootUri: resolvedRoot,
                        isCloudSession: isCloudSession,
                        instanceUuidOverride: instanceUuidOverride,
                        forceRefresh: forceRefresh
                    )
                }
                return try await Self.relayingProgress(to: showCached) { report in
                    try await engine.browseWorkspaceDirectoryWithProgress(
                        directoryPath: resolvedDir,
                        workspaceRootUri: resolvedRoot,
                        isCloudSession: isCloudSession,
                        instanceUuidOverride: instanceUuidOverride,
                        forceRefresh: forceRefresh,
                        onCachedResult: report
                    )
                }
            } catch {
                return WorkspaceFileSearchResult(
                    files: shownFiles,
                    isHostUnsupported: false,
                    unsupportedMessage: nil,
                    errorMessage: ProtocolCompatibilityEngine.formatUserFacingRpcError(error),
                    failure: SheetListFailure.from(error, channel: connectionChannel(of: instanceUuidOverride))
                )
            }
        }
        guard let client = rpcClient else { return nil }
        if onCachedResult != nil,
           let lastKnown = await client.lastKnownWorkspaceDirectory(
               directoryPath: resolvedDir,
               workspaceRootUri: resolvedRoot,
               instanceUuidOverride: instanceUuidOverride
           ), !lastKnown.isEmpty {
            showCached(WorkspaceFileSearchResult(files: lastKnown))
        }
        let result = await client.browseWorkspaceDirectory(
            directoryPath: resolvedDir,
            workspaceRootUri: resolvedRoot,
            instanceUuidOverride: instanceUuidOverride,
            forceRefresh: forceRefresh
        )
        guard let result, result.files.isEmpty, result.errorMessage != nil else { return result }
        return WorkspaceFileSearchResult(
            files: shownFiles,
            isHostUnsupported: result.isHostUnsupported,
            unsupportedMessage: result.unsupportedMessage,
            errorMessage: result.errorMessage,
            failure: result.failure
        )
    }

    /// Searches workspace files for `@`, Files, and Folders. With `onPartialResult`, known rows are reported at
    /// once and more as each host answer arrives; `typingDebounceMs` delays only the host request.
    public func searchWorkspaceFilesForMention(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String? = nil,
        limit: Int = 20,
        previousFiles: [WorkspaceFileSearchItem] = [],
        typingDebounceMs: Int = 0,
        onPartialResult: (@MainActor (WorkspaceFileSearchResult) -> Void)? = nil
    ) async -> WorkspaceFileSearchResult {
        guard !isVerificationMode, !isCloudSession else { return .empty }
        let cleanedWs = workspaceUri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if cleanedWs.hasPrefix("cloud://") { return .empty }
        let targetInstanceUuid = instanceUuidOverride?.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveTargetUuid = (targetInstanceUuid?.isEmpty == false) ? targetInstanceUuid : nil
        let knownLocalWorkspaces: [(uri: String, name: String)] = cleanedWs.isEmpty
            ? collectLocalWorkspaceRootsForMention(targetInstanceUuid: effectiveTargetUuid)
            : []
        let effectiveWorkspaceUri: String? = !cleanedWs.isEmpty
            ? cleanedWs
            : (knownLocalWorkspaces.count == 1 ? knownLocalWorkspaces[0].uri : nil)
        let rootFolders = Array(
            Self.workspaceRootFolderItems(knownLocalWorkspaces, matching: query).prefix(max(1, min(limit, 50)))
        )

        var shownFiles: [WorkspaceFileSearchItem] = []
        let showPartial: @MainActor (WorkspaceFileSearchResult) -> Void = { partial in
            shownFiles = partial.files
            onPartialResult?(partial)
        }
        // Without one workspace to search, the project folders themselves are the first rows of an open list.
        let leadingFolders = onPartialResult != nil && effectiveWorkspaceUri == nil ? rootFolders : []
        if !leadingFolders.isEmpty {
            onPartialResult?(WorkspaceFileSearchResult(files: leadingFolders))
        }

        let result: WorkspaceFileSearchResult
        if let engine = kmpEngine {
            do {
                if onPartialResult == nil {
                    result = try await engine.searchWorkspaceFiles(
                        query: query,
                        workspaceUri: effectiveWorkspaceUri,
                        isCloudSession: isCloudSession,
                        instanceUuidOverride: instanceUuidOverride,
                        limit: limit
                    )
                } else {
                    result = try await Self.relayingProgress(to: showPartial) { report in
                        try await engine.searchWorkspaceFilesWithProgress(
                            query: query,
                            workspaceUri: effectiveWorkspaceUri,
                            isCloudSession: isCloudSession,
                            instanceUuidOverride: instanceUuidOverride,
                            limit: limit,
                            previousFiles: previousFiles,
                            typingDebounceMs: typingDebounceMs,
                            onPartialResult: report
                        )
                    }
                }
            } catch {
                result = WorkspaceFileSearchResult(
                    files: shownFiles,
                    isHostUnsupported: false,
                    unsupportedMessage: nil,
                    errorMessage: ProtocolCompatibilityEngine.formatUserFacingRpcError(error),
                    failure: SheetListFailure.from(error, channel: connectionChannel(of: instanceUuidOverride))
                )
            }
        } else {
            guard let client = rpcClient else { return .empty }
            if onPartialResult != nil,
               query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
               let effectiveWorkspaceUri,
               let lastKnown = await client.lastKnownWorkspaceDirectory(
                   directoryPath: effectiveWorkspaceUri,
                   workspaceRootUri: effectiveWorkspaceUri,
                   instanceUuidOverride: instanceUuidOverride
               ), !lastKnown.isEmpty {
                showPartial(WorkspaceFileSearchResult(files: Array(lastKnown.prefix(max(1, min(limit, 50))))))
            }
            if typingDebounceMs > 0 {
                try? await Task.sleep(for: .milliseconds(typingDebounceMs))
                guard !Task.isCancelled else { return .empty }
            }
            let found = await client.searchWorkspaceFiles(
                query: query,
                workspaceUri: effectiveWorkspaceUri,
                limit: limit,
                instanceUuidOverride: instanceUuidOverride
            )
            let shownPaths = Set((leadingFolders + shownFiles).map { $0.path.lowercased() })
            result = shownPaths.isEmpty ? found : WorkspaceFileSearchResult(
                files: MentionAutocompleteEngine.mergeSearchFiles(
                    shown: shownFiles,
                    incoming: found.files.map { item in
                        var late = item
                        late.arrivedLate = !shownPaths.contains(item.path.lowercased())
                        return late
                    }
                ),
                isHostUnsupported: found.isHostUnsupported,
                unsupportedMessage: found.unsupportedMessage,
                errorMessage: found.errorMessage,
                failure: found.failure
            )
        }

        if result.files.isEmpty && !rootFolders.isEmpty {
            return WorkspaceFileSearchResult(files: rootFolders)
        }
        guard !leadingFolders.isEmpty else { return result }
        return WorkspaceFileSearchResult(
            files: MentionAutocompleteEngine.mergeSearchFiles(shown: leadingFolders, incoming: result.files),
            isHostUnsupported: result.isHostUnsupported,
            unsupportedMessage: result.unsupportedMessage,
            errorMessage: result.errorMessage,
            failure: result.failure
        )
    }

    /// Runs `operation` and hands its progress to `onProgress` on the main actor, in order. No progress
    /// arrives after the result or after the caller was cancelled.
    private static func relayingProgress<Progress: Sendable, Output: Sendable>(
        to onProgress: @MainActor (Progress) -> Void,
        operation: @escaping @Sendable (_ report: @escaping @Sendable (Progress) -> Void) async throws -> Output
    ) async throws -> Output {
        let (updates, continuation) = AsyncStream.makeStream(of: Progress.self, bufferingPolicy: .bufferingNewest(1))
        async let output: Output = {
            defer { continuation.finish() }
            return try await operation { continuation.yield($0) }
        }()
        for await update in updates {
            guard !Task.isCancelled else { break }
            onProgress(update)
        }
        return try await output
    }

    /// Prepares what `@`, Files, Folders, and `/` show first, when the composer gets focus, so the popups open with
    /// content. `/` only shows what is saved on the phone. Best effort: does nothing for cloud chats, offline hosts,
    /// or a weak network, and errors surface when the user opens the list.
    public func prewarmComposerContext(
        workspaceUri: String,
        isCloudSession: Bool,
        instanceUuidOverride: String? = nil
    ) async {
        guard !isVerificationMode, !isCloudSession, isLiveBackendConnected else { return }
        let trimmedUuid = instanceUuidOverride?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let targetUuid = trimmedUuid.isEmpty ? nil : trimmedUuid
        if let targetUuid, !isLocalHostOnline(instanceId: targetUuid, hostname: nil) { return }
        guard currentNetworkBudget(forTarget: targetUuid).allowBackgroundPreload else { return }

        async let rootListing: Void = prewarmWorkspaceRoot(workspaceUri: workspaceUri, instanceUuidOverride: targetUuid)
        let hasWorkspace = !workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        await refreshSlashCommands(workspaceUris: hasWorkspace ? [workspaceUri] : [], instanceUuidOverride: targetUuid)
        await rootListing
    }

    private func prewarmWorkspaceRoot(workspaceUri: String, instanceUuidOverride: String?) async {
        guard let root = resolveWorkspaceBrowseRootUri(
            workspaceUri: workspaceUri,
            instanceUuidOverride: instanceUuidOverride
        ) else { return }
        _ = await browseWorkspaceDirectoryForMention(
            workspaceRootUri: root,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    private static func workspaceRootFolderItems(
        _ roots: [(uri: String, name: String)],
        matching query: String = ""
    ) -> [WorkspaceFileSearchItem] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return roots.compactMap { entry in
            let rawName = entry.name.trimmingCharacters(in: CharacterSet(charactersIn: "/").union(.whitespacesAndNewlines))
            let cleanName: String = !rawName.isEmpty
                ? rawName
                : {
                    let stripped = entry.uri
                        .replacingOccurrences(of: "file://", with: "")
                        .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                    return stripped.split(separator: "/").last.map(String.init) ?? entry.uri
                }()
            let displayName = "\(cleanName)/"
            var filePath = RemoteFolderPathUtils.fileUriToPath(entry.uri)
            while filePath.count > 1 && filePath.hasSuffix("/") { filePath.removeLast() }
            let path = filePath.isEmpty ? displayName : "\(filePath)/"
            if !q.isEmpty && !displayName.lowercased().contains(q) && !path.lowercased().contains(q) {
                return nil
            }
            return WorkspaceFileSearchItem(
                path: path,
                displayName: displayName,
                uri: entry.uri,
                isDirectory: true,
                isRecent: false
            )
        }
    }

    private func collectLocalWorkspaceRootsForMention(targetInstanceUuid: String?) -> [(uri: String, name: String)] {
        var seenUris = Set<String>()
        var results: [(uri: String, name: String)] = []
        func addIfEligible(uriRaw: String, nameRaw: String, isCloud: Bool, originUuid: String?) {
            let uri = uriRaw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !isCloud, !uri.isEmpty, !uri.hasPrefix("cloud://") else { return }
            if let targetInstanceUuid {
                let origin = originUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                if !origin.isEmpty && origin.caseInsensitiveCompare(targetInstanceUuid) != .orderedSame {
                    return
                }
            }
            if seenUris.insert(uri.lowercased()).inserted {
                results.append((uri: uri, name: nameRaw.trimmingCharacters(in: .whitespacesAndNewlines)))
            }
        }
        for ws in workspaces {
            addIfEligible(uriRaw: ws.workspaceUri, nameRaw: ws.displayName, isCloud: ws.isCloud, originUuid: ws.originInstanceUuid)
        }
        for proj in projects {
            if proj.isNoProject { continue }
            addIfEligible(
                uriRaw: proj.workspaceUri,
                nameRaw: proj.name,
                isCloud: proj.runtime == .cloud,
                originUuid: proj.originInstanceUuid
            )
        }
        return results
    }
}
