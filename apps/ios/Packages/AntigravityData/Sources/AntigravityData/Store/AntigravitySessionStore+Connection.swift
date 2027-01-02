import Foundation
#if canImport(os)
import os
#endif

/// Backend login, pairing, Cloud Relay / Direct LAN auth, lifecycle suspension, and network path handling.
extension AntigravitySessionStore {
    #if canImport(os)
    private static let cloudRelayLogger = Logger(
        subsystem: "com.thousandtimes.pocketion",
        category: "CloudRelay"
    )
    #endif

    internal static func logCloudRelayDiagnostic(_ message: String) {
        #if canImport(os)
        cloudRelayLogger.notice("\(message, privacy: .public)")
        #endif
        print("[CloudRelay] \(message)")
    }

    // MARK: - Live Backend Login, Pairing & Streaming Actions

    /// Computes the canonical shard key (`"cloud"` or `"host:<uuid|hostname>"`) for per-host disk caching.
    internal static func projectionHostKey(
        isCloud: Bool,
        instanceId: String?,
        hostname: String?,
        fallbackHostId: String,
        fallbackHostName: String
    ) -> String {
        if isCloud {
            return "cloud"
        }
        if let uuid = instanceId?.trimmingCharacters(in: .whitespacesAndNewlines),
           !uuid.isEmpty, uuid != "unpaired" {
            return "host:\(uuid)"
        }
        if let name = hostname?.trimmingCharacters(in: .whitespacesAndNewlines),
           !name.isEmpty {
            return "host:\(name)"
        }
        let trimmedFallbackId = fallbackHostId.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedFallbackId.isEmpty && trimmedFallbackId != "unpaired" {
            return "host:\(trimmedFallbackId)"
        }
        let trimmedFallbackName = fallbackHostName.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedFallbackName.isEmpty {
            return "host:\(trimmedFallbackName)"
        }
        return "host:default"
    }

    /// Persists per-host sharded projections (`hosts/host_<key>.json`), paired host roster (`hosts_projection.json`),
    /// and backward-compatible global projections. When `refreshedHostKeys` is provided, only those refreshed shards
    /// are rewritten on disk so offline hosts' cached shards are never overwritten or touched.
    internal func persistHostProjections(refreshedHostKeys: Set<String>? = nil) async {
        let nonFixtureSummaries = summaries.filter {
            !Self.esddFixtureCascadeIds.contains($0.cascadeId)
                && !isUnsentLocalNewConversation($0.cascadeId)
        }
        let nonFixtureProjects = projects.filter { !Self.esddFixtureProjectIds.contains($0.id) }
        let fallbackId = activeHost.instanceId
        let fallbackName = activeHost.hostname

        var summariesByKey: [String: [CascadeSummary]] = [:]
        var projectsByKey: [String: [ProjectWorkspace]] = [:]
        var metaByKey: [String: (instanceId: String?, hostname: String, isCloud: Bool)] = [:]

        for s in nonFixtureSummaries {
            let key = Self.projectionHostKey(
                isCloud: s.isCloud,
                instanceId: s.originInstanceUuid,
                hostname: s.originHostName,
                fallbackHostId: fallbackId,
                fallbackHostName: fallbackName
            )
            summariesByKey[key, default: []].append(s)
            if metaByKey[key] == nil {
                metaByKey[key] = s.isCloud
                    ? (nil, "Antigravity", true)
                    : (s.originInstanceUuid, s.originHostName ?? fallbackName, false)
            }
        }

        for p in nonFixtureProjects {
            let isCloud = (p.runtime == .cloud)
            let key = Self.projectionHostKey(
                isCloud: isCloud,
                instanceId: p.originInstanceUuid,
                hostname: p.hostName,
                fallbackHostId: fallbackId,
                fallbackHostName: fallbackName
            )
            projectsByKey[key, default: []].append(p)
            if metaByKey[key] == nil {
                metaByKey[key] = isCloud
                    ? (nil, "Antigravity", true)
                    : (p.originInstanceUuid, p.hostName.isEmpty ? fallbackName : p.hostName, false)
            }
        }

        let keysToWrite: Set<String> = {
            if let refreshedHostKeys, !refreshedHostKeys.isEmpty {
                return refreshedHostKeys
            }
            return Set(summariesByKey.keys).union(projectsByKey.keys)
        }()

        let now = Date()
        var shardsToSave: [HostProjectionSnapshot] = []
        for key in keysToWrite {
            let meta: (instanceId: String?, hostname: String, isCloud: Bool) = {
                if let existing = metaByKey[key] {
                    return existing
                }
                if key == "cloud" {
                    return (nil, "Antigravity", true)
                }
                let rawId = key.hasPrefix("host:") ? String(key.dropFirst("host:".count)) : key
                let matchedHost = hosts.first(where: { $0.instanceId == rawId || $0.hostname == rawId })
                return (matchedHost?.instanceId ?? rawId, matchedHost?.hostname ?? rawId, false)
            }()
            shardsToSave.append(
                HostProjectionSnapshot(
                    hostKey: key,
                    instanceId: meta.instanceId,
                    hostname: meta.hostname,
                    isCloud: meta.isCloud,
                    summaries: summariesByKey[key] ?? [],
                    projects: projectsByKey[key] ?? [],
                    updatedAt: now
                )
            )
        }

        let localHostsSnapshot = pairedLocalHosts
        let storeRef = projectionStore
        await storeRef.saveHostProjections(shardsToSave)
        if !localHostsSnapshot.isEmpty {
            await storeRef.saveKnownHosts(localHostsSnapshot)
        }
        // Avoid redundant global double-writes when per-host shards already persisted cleanly;
        // cold-start hydration reads per-host shards directly.
        if shardsToSave.isEmpty {
            await storeRef.saveProjects(nonFixtureProjects)
            await storeRef.saveProjectedSummaries(nonFixtureSummaries)
        }
    }

    /// Instantly hydrates cached per-host conversations, projects, and paired host roster from disk (`<10ms`)
    /// BEFORE waiting on the live network handshake so cold launches show all online/offline hosts immediately.
    public func hydratePersistedHostProjectionsIfNeeded(
        savedCredentials: SavedBackendCredentials? = nil,
        deferStepWarmup: Bool = false,
        isBackgroundRecovery: Bool = false,
        preloadedShards: [HostProjectionSnapshot]? = nil,
        preloadedKnownHosts: [RemoteHostInstance]? = nil
    ) async {
        guard !isVerificationMode else { return }
        if isBackgroundRecovery && hasPairedBackend {
            return
        }

        let shards: [HostProjectionSnapshot]
        let savedKnownHosts: [RemoteHostInstance]
        if let preloadedShards, let preloadedKnownHosts {
            shards = preloadedShards
            savedKnownHosts = preloadedKnownHosts
        } else {
            async let loadedShards = projectionStore.loadAllHostProjections()
            async let loadedHosts = projectionStore.loadKnownHosts()
            shards = await loadedShards
            savedKnownHosts = await loadedHosts
        }

        var hydratedHosts: [RemoteHostInstance] = []
        var seenHostIds = Set<String>()

        func appendOfflineHostIfNeeded(_ host: RemoteHostInstance) {
            guard host.instanceId != "unpaired", !host.instanceId.isEmpty else { return }
            if seenHostIds.insert(host.instanceId).inserted {
                var offlineCopy = host
                offlineCopy.isOnline = false
                hydratedHosts.append(offlineCopy)
            }
        }

        for savedHost in savedKnownHosts {
            appendOfflineHostIfNeeded(savedHost)
        }

        var primaryOfflineHost: RemoteHostInstance? = nil
        if let saved = savedCredentials {
            let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(saved.endpointURLString)
            let credId: String = {
                if let resolved = saved.resolvedInstanceUuid, !resolved.isEmpty {
                    return resolved
                }
                if let parsedId = parsedTarget?.instanceId, !parsedId.isEmpty {
                    return parsedId
                }
                if saved.channel == .directHost, let host = URL(string: saved.endpointURLString)?.host {
                    return "direct-\(host)"
                }
                return saved.hostname
            }()
            let credURL = URL(string: saved.endpointURLString)
                ?? URL(string: SAPISIDHashGenerator.defaultOrigin)!
            let credHost = RemoteHostInstance(
                instanceId: credId,
                hostname: saved.hostname,
                channel: saved.channel,
                endpointURL: credURL,
                isOnline: false,
                certificateFingerprintSHA256: saved.certFingerprintSHA256 ?? ""
            )
            if let existing = hydratedHosts.first(where: { $0.instanceId == credId || $0.hostname == saved.hostname }) {
                primaryOfflineHost = existing
            } else {
                appendOfflineHostIfNeeded(credHost)
                primaryOfflineHost = credHost
            }
        }

        // Also surface any offline local host discovered in cached shards even if `hosts_projection.json` wasn't saved yet
        let defaultChannel: RemoteConnectionChannel = savedCredentials?.channel ?? activeHost.channel
        for shard in shards where !shard.isCloud {
            let shardId = (shard.instanceId?.isEmpty == false)
                ? shard.instanceId!
                : (shard.hostKey.hasPrefix("host:") ? String(shard.hostKey.dropFirst("host:".count)) : shard.hostKey)
            guard !shardId.isEmpty, shardId != "default", shardId != "unpaired" else { continue }
            if !hydratedHosts.contains(where: { $0.instanceId == shardId || $0.hostname == shard.hostname }) {
                let fallbackURL = URL(string: "\(SAPISIDHashGenerator.defaultOrigin)/r/\(shardId)")
                    ?? activeHost.endpointURL
                appendOfflineHostIfNeeded(
                    RemoteHostInstance(
                        instanceId: shardId,
                        hostname: shard.hostname.isEmpty ? shardId : shard.hostname,
                        channel: defaultChannel,
                        endpointURL: fallbackURL,
                        isOnline: false
                    )
                )
            }
        }

        var mergedSummariesById: [String: CascadeSummary] = [:]
        var cachedProjects: [ProjectWorkspace] = []
        var cachedCloudProjects: [ProjectWorkspace] = []
        var cachedWorkspaces: [WorkspaceInfo] = []
        var seenWorkspaceKeys = Set<String>()

        for shard in shards {
            for rawSummary in shard.summaries where !Self.esddFixtureCascadeIds.contains(rawSummary.cascadeId)
                && !Self.isUnsentPersistedLocalDraft(rawSummary) {
                var s = rawSummary
                // Disk-cached projections capture whatever transient running/pending/background status
                // existed at last persist time. Demote to idle until an online host confirms a live run
                // on handshake, preventing offline hosts or rotated legacy shards from resurrecting phantom runs.
                if s.isEffectivelyRunning {
                    if s.status == .inProgress || s.status == .pending {
                        s.status = .unspecified
                    }
                    s.notFullyIdle = false
                    s.hasActivity = false
                    s.hasRunningSubagents = false
                    s.backgroundTaskCount = 0
                    s.statusSubtitle = Self.formatStaleRunningStatusSubtitle(
                        for: rawSummary,
                        isHostOnline: false
                    )
                }
                let resolvedUnread = resolveMergedUnreadState(
                    cascadeId: s.cascadeId,
                    fallbackUnread: s.isUnread,
                    incoming: s
                )
                if resolvedUnread != s.isUnread {
                    s.isUnread = resolvedUnread
                    s.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                        status: s.status,
                        stepCount: s.stepCount,
                        isUnread: resolvedUnread,
                        isBackgroundWorking: s.isBackgroundWorking,
                        backgroundTaskCount: s.backgroundTaskCount,
                        hasRunningSubagents: s.hasRunningSubagents
                    )
                }
                if let existing = mergedSummariesById[s.cascadeId] {
                    if s.updatedAt > existing.updatedAt || s.stepCount > existing.stepCount {
                        mergedSummariesById[s.cascadeId] = s
                    }
                } else {
                    mergedSummariesById[s.cascadeId] = s
                }
            }
            for p in shard.projects where !Self.esddFixtureProjectIds.contains(p.id) {
                cachedProjects.append(p)
                if p.runtime == .cloud {
                    if !p.isNoProject {
                        cachedCloudProjects.append(p)
                    }
                } else if !p.isNoProject && !p.workspaceUri.isEmpty {
                    let wsKey = "\(p.originInstanceUuid ?? p.hostName)|\(p.workspaceUri.lowercased())"
                    if seenWorkspaceKeys.insert(wsKey).inserted {
                        cachedWorkspaces.append(
                            WorkspaceInfo(
                                workspaceUri: p.workspaceUri,
                                displayName: p.name,
                                activeBranch: p.activeBranch,
                                worktrees: p.worktrees,
                                isCloud: false,
                                localProjectId: p.localProjectId,
                                originInstanceUuid: p.originInstanceUuid,
                                originHostName: p.hostName
                            )
                        )
                    }
                }
            }
        }

        var hydratedSummaries = mergedSummariesById.values.sorted { lhs, rhs in
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.cascadeId < rhs.cascadeId
        }

        guard savedCredentials != nil || !hydratedSummaries.isEmpty || !cachedProjects.isEmpty else {
            return
        }

        if !hydratedHosts.isEmpty {
            hosts = hydratedHosts
            if let primaryOfflineHost {
                activeHost = primaryOfflineHost
            } else if activeHost.instanceId == "unpaired", let first = hydratedHosts.first {
                activeHost = first
            }
            if availableRelayInstances.isEmpty {
                let relayHosts = hydratedHosts.filter { $0.channel == .cloudRelay }
                if !relayHosts.isEmpty {
                    availableRelayInstances = relayHosts.map { host in
                        RelayInstanceInfo(
                            uuid: host.instanceId,
                            name: host.hostname,
                            version: host.version,
                            status: .disconnected
                        )
                    }
                }
            }
        }

        if let savedScope = loadPersistedSelectedHostScope() {
            selectedHostScope = savedScope
            reconcileSelectedHostScopeWithHosts()
        }

        if !hydratedSummaries.isEmpty || !cachedProjects.isEmpty {
            let reconciled = Self.reconcileLiveProjects(
                workspaces: cachedWorkspaces,
                summaries: &hydratedSummaries,
                existingProjects: cachedProjects,
                hostName: activeHost.hostname,
                cloudProjects: cachedCloudProjects
            )
            workspaces = cachedWorkspaces
            projects = reconciled
            summaries = hydratedSummaries
            if selectedProjectId.isEmpty {
                selectedProjectIsFallback = true
            }
            reconcileSelectedProjectForCurrentHostScope()
            if activeCascadeId.isEmpty {
                activeCascadeId = hydratedSummaries.first?.cascadeId ?? ""
            }

            if deferStepWarmup {
                // On cold launch (`deferStepWarmup == true`), warm only the active conversation
                // off-main (instead of a 24-chat main-thread burst) so launch reaches an
                // interactive Home screen immediately with zero main-thread stalls.
                if !activeCascadeId.isEmpty {
                    let targetCid = activeCascadeId
                    let storeRef = projectionStore
                    Task(priority: .utility) { [weak self] in
                        let cachedSteps = await storeRef.loadProjectedSteps(cascadeId: targetCid)
                        guard !cachedSteps.isEmpty, let self else { return }
                        await MainActor.run {
                            if (self.stepsByCascadeId[targetCid] ?? []).isEmpty {
                                self.scheduleOffMainChatProjection(
                                    cascadeId: targetCid,
                                    steps: cachedSteps,
                                    includeEmbedHarvest: true,
                                    applyStepsToStore: true
                                )
                            }
                            self.applyHydratedMetadataIfNeeded(cascadeId: targetCid, steps: cachedSteps, persist: false)
                        }
                    }
                }
            } else {
                // Explicit synchronous warmup (`deferStepWarmup == false`): warm up to 24
                // prioritized conversations immediately.
                let maxWarmCount = 24
                var idsToWarm: [String] = []
                var seenWarm = Set<String>()
                if !activeCascadeId.isEmpty, seenWarm.insert(activeCascadeId).inserted {
                    idsToWarm.append(activeCascadeId)
                }
                for s in hydratedSummaries where !s.isArchived
                    && (s.status == .inProgress || s.status == .pending || s.status == .waiting || s.status == .blocked) {
                    if seenWarm.insert(s.cascadeId).inserted {
                        idsToWarm.append(s.cascadeId)
                    }
                    if idsToWarm.count >= maxWarmCount { break }
                }
                for s in hydratedSummaries where !s.isArchived && s.isPinned {
                    if seenWarm.insert(s.cascadeId).inserted {
                        idsToWarm.append(s.cascadeId)
                    }
                    if idsToWarm.count >= maxWarmCount { break }
                }
                for s in hydratedSummaries where s.needsTitleHydration {
                    if seenWarm.insert(s.cascadeId).inserted {
                        idsToWarm.append(s.cascadeId)
                    }
                    if idsToWarm.count >= maxWarmCount { break }
                }
                for s in hydratedSummaries where !s.isArchived {
                    if seenWarm.insert(s.cascadeId).inserted {
                        idsToWarm.append(s.cascadeId)
                    }
                    if idsToWarm.count >= maxWarmCount { break }
                }
                if !idsToWarm.isEmpty {
                    let warmedBatch = await projectionStore.loadProjectedStepsBatch(cascadeIds: idsToWarm)
                    for (cid, cachedSteps) in warmedBatch where !cachedSteps.isEmpty {
                        if (stepsByCascadeId[cid] ?? []).isEmpty {
                            stepsByCascadeId[cid] = cachedSteps
                            harvestEmbedResources(from: cachedSteps)
                        }
                        applyHydratedMetadataIfNeeded(cascadeId: cid, steps: cachedSteps, persist: false)
                    }
                }
            }
        }

        if deferStepWarmup {
            let storeRef = projectionStore
            Task(priority: .utility) { [weak self] in
                let cachedAutomations = (await storeRef.loadAutomations()).filter {
                    !Self.esddFixtureAutomationIds.contains($0.id)
                }
                await MainActor.run { [weak self] in
                    guard let self else { return }
                    if self.automations.isEmpty && !cachedAutomations.isEmpty {
                        self.automations = cachedAutomations
                    }
                }
                await self?.hydratePersistedDeliveryState()
            }
        } else {
            let cachedAutomations = (await projectionStore.loadAutomations()).filter {
                !Self.esddFixtureAutomationIds.contains($0.id)
            }
            if automations.isEmpty && !cachedAutomations.isEmpty {
                automations = cachedAutomations
            }
            await hydratePersistedDeliveryState()
        }

        if let saved = savedCredentials {
            persistPairedHostLaunchHint(from: saved)
            isOptimisticInitialPairing = false
        }
        if !summaries.isEmpty || !stepsByCascadeId.isEmpty {
            cacheRevalidationWatermarkAt = Date()
        }
        hasPairedBackend = true
        isLiveBackendConnected = false
        isInitialSessionCheckComplete = true
        if savedCredentials != nil {
            // Hold isConnectingToBackend=true across the async KMP init handoff so an early
            // .active scenePhase callback cannot fire a racing restoreSavedBackendSession().
            isConnectingToBackend = true
        }
        connectionLifecyclePhase = savedCredentials != nil ? .connecting : .offlineBackoff(attempt: 0, nextRetrySeconds: 3)
        connectionStatusText = savedCredentials != nil
            ? "Connecting · \(activeHost.hostname)..."
            : "Offline · \(activeHost.hostname)"
    }

    // MARK: - Fast Frame-0 Launch & Non-Secret Launch Hint

    internal func persistPairedHostLaunchHint(_ hint: PairedHostLaunchHint) {
        guard !isVerificationMode else { return }
        if let data = try? JSONEncoder().encode(hint),
           let json = String(data: data, encoding: .utf8) {
            preferencesStore.set(json, forKey: Self.pairedHostLaunchHintDefaultsKey)
        }
    }

    internal func persistPairedHostLaunchHint(from credentials: SavedBackendCredentials) {
        persistPairedHostLaunchHint(PairedHostLaunchHint(credentials: credentials))
    }

    internal func loadPairedHostLaunchHint() -> PairedHostLaunchHint? {
        guard !isVerificationMode,
              let raw = preferencesStore.string(forKey: Self.pairedHostLaunchHintDefaultsKey),
              let decoded = try? JSONDecoder().decode(PairedHostLaunchHint.self, from: Data(raw.utf8)) else {
            return nil
        }
        return decoded
    }

    internal static let directCloudUnavailableDefaultsPrefix = "antigravity.cloud.remoteAgentUnavailableUntilMs.v1::"
    internal static let directCloudUnavailableTTLMs: Int64 = 24 * 60 * 60 * 1_000

    internal static func directCloudUnavailablePrefKey(originURLString: String, authUser: String?) -> String {
        let normalizedOrigin = SAPISIDHashGenerator.normalizeOrigin(originURLString)
        let normalizedAuth = (authUser?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            ? authUser!.trimmingCharacters(in: .whitespacesAndNewlines)
            : "0"
        return "\(directCloudUnavailableDefaultsPrefix)\(normalizedOrigin)::\(normalizedAuth)"
    }

    internal func isDirectCloudAccountNegativeCached(
        originURLString: String,
        authUser: String?,
        now: Date = Date()
    ) -> Bool {
        guard !isVerificationMode else { return false }
        let key = Self.directCloudUnavailablePrefKey(originURLString: originURLString, authUser: authUser)
        guard let raw = preferencesStore.string(forKey: key)?.trimmingCharacters(in: .whitespacesAndNewlines),
              let expiryMs = Int64(raw) else {
            return false
        }
        let nowMs = Int64(now.timeIntervalSince1970 * 1_000.0)
        if expiryMs > nowMs {
            return true
        }
        preferencesStore.set(nil, forKey: key)
        return false
    }

    internal func recordDirectCloudAccountUnavailable(
        originURLString: String,
        authUser: String?,
        now: Date = Date()
    ) {
        guard !isVerificationMode else { return }
        let key = Self.directCloudUnavailablePrefKey(originURLString: originURLString, authUser: authUser)
        let expiryMs = Int64(now.timeIntervalSince1970 * 1_000.0) + Self.directCloudUnavailableTTLMs
        preferencesStore.set(String(expiryMs), forKey: key)
    }

    internal func clearDirectCloudAccountNegativeCache(
        originURLString: String,
        authUser: String?
    ) {
        guard !isVerificationMode else { return }
        let key = Self.directCloudUnavailablePrefKey(originURLString: originURLString, authUser: authUser)
        preferencesStore.set(nil, forKey: key)
    }

    internal func clearDirectCloudNegativeCacheAndResetClient() async {
        let originPrefix = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)?.relayOrigin
            ?? SAPISIDHashGenerator.defaultOrigin
        clearDirectCloudAccountNegativeCache(originURLString: originPrefix, authUser: activeAuthUser)
        await rpcClient?.clearDirectCloudAccountUnavailable()
    }

    internal func recordDirectCloudNegativeCacheIfObserved(from client: AntigravityRPCClient) async {
        guard await client.hasObservedDirectCloudAccountUnavailable() else { return }
        let originPrefix = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)?.relayOrigin
            ?? SAPISIDHashGenerator.defaultOrigin
        recordDirectCloudAccountUnavailable(originURLString: originPrefix, authUser: activeAuthUser)
    }

    internal func clearPairedHostLaunchHint() {
        guard !isVerificationMode else { return }
        preferencesStore.set(nil, forKey: Self.pairedHostLaunchHintDefaultsKey)
    }

    /// Immediately transitions the UI into the Conversations shell (or deep-linked chat) with a non-blocking
    /// loading state before the remote network handshake finishes so the app never stalls on the Welcome screen.
    public func beginOptimisticConnectingSession(
        hostName: String,
        channel: RemoteConnectionChannel,
        endpointURLString: String,
        instanceId: String? = nil,
        deepLinkedConversationId: String? = nil,
        isRestoringSaved: Bool = false
    ) {
        guard !isVerificationMode else { return }
        let displayHost = RemoteHostInstance.friendlyPlaceholderHostName(
            from: hostName,
            channel: channel
        )
        let fallbackURL = URL(string: SAPISIDHashGenerator.defaultOrigin)!
        let resolvedURL = URL(string: endpointURLString.trimmingCharacters(in: .whitespacesAndNewlines)) ?? fallbackURL
        let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(endpointURLString)
        let resolvedId: String = {
            if let explicit = instanceId?.trimmingCharacters(in: .whitespacesAndNewlines),
               !explicit.isEmpty, explicit != "unpaired" {
                return explicit
            }
            if let parsedId = parsedTarget?.instanceId, !parsedId.isEmpty {
                return parsedId
            }
            if channel == .directHost, let host = resolvedURL.host, !host.isEmpty {
                return "direct-\(host)"
            }
            return displayHost
        }()

        let placeholderHost = RemoteHostInstance(
            instanceId: resolvedId,
            hostname: displayHost,
            channel: channel,
            endpointURL: resolvedURL,
            isOnline: false
        )
        hosts.removeAll { $0.instanceId == "unpaired" }
        if !hosts.contains(where: { $0.instanceId == placeholderHost.instanceId }) {
            hosts.insert(placeholderHost, at: 0)
        }
        if activeHost.instanceId == "unpaired" || activeHost.instanceId == placeholderHost.instanceId || !hasPairedBackend {
            activeHost = placeholderHost
        }
        unansweredRelayLink = channel == .cloudRelay ? endpointURLString : nil

        let alreadyVerified = hasPairedBackend && !isOptimisticInitialPairing
        if !isRestoringSaved {
            isCloudReauthRequired = false
            isAutomationsAuthExpired = false
            isPresentingCloudReauthSheet = false
            shouldClearCookiesOnNextCloudReauth = false
        }
        hasPairedBackend = true
        isLiveBackendConnected = false
        isInitialSessionCheckComplete = true
        isConnectingToBackend = true
        isOptimisticInitialPairing = !isRestoringSaved && !alreadyVerified
        connectionErrorText = nil
        connectionLifecyclePhase = .connecting
        connectionStatusText = "Connecting · \(displayHost)..."

        if let cid = deepLinkedConversationId?.trimmingCharacters(in: .whitespacesAndNewlines), !cid.isEmpty {
            activeCascadeId = cid
            activeRoute = .cascadeChat(cid)
        } else if activeRoute == .pairingSettings {
            activeRoute = .tabRoot
        }
    }

    /// Immediately clears expired Google Sign-In flags and transitions into `.connecting` state on the
    /// exact frame `CloudRelaySignInSheet` completes authentication, before sheet teardown or async RPCs finish.
    public func beginCloudRelayReauthReconnect(targetRelayURLString: String = "") {
        guard !isVerificationMode else { return }
        let trimmedTarget = targetRelayURLString.trimmingCharacters(in: .whitespacesAndNewlines)
        let parsed = RemoteHostInstance.parseRemoteControlTarget(trimmedTarget)
        let existingHostName: String = {
            guard activeHost.instanceId != "unpaired",
                  activeHost.hostname != "Antigravity Desktop",
                  !RemoteHostInstance.isRawUuidPlaceholder(activeHost.hostname) else {
                return ""
            }
            return activeHost.hostname
        }()
        let displayHost = RemoteHostInstance.friendlyPlaceholderHostName(
            from: existingHostName.isEmpty ? (parsed?.instanceId ?? "Antigravity Desktop") : existingHostName,
            channel: .cloudRelay
        )
        isCloudReauthRequired = false
        isAutomationsAuthExpired = false
        isPresentingCloudReauthSheet = false
        shouldClearCookiesOnNextCloudReauth = false
        connectionErrorText = nil
        unansweredRelayLink = trimmedTarget
        isConnectingToBackend = true
        connectionLifecyclePhase = .connecting
        connectionStatusText = "Connecting · \(displayHost)..."
    }

    internal func applySwiftRelayResolvedProgress(
        selected: RelayInstanceInfo,
        allInstances: [RelayInstanceInfo],
        matchedAuthUser: String,
        originPrefix: String
    ) {
        isCloudReauthRequired = false
        isAutomationsAuthExpired = false
        isPresentingCloudReauthSheet = false
        shouldClearCookiesOnNextCloudReauth = false
        connectionErrorText = nil
        if !allInstances.isEmpty {
            availableRelayInstances = withoutRemovedHosts(allInstances)
        }
        let trimmedAuth = matchedAuthUser.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedAuth.isEmpty {
            activeAuthUser = trimmedAuth
        }
        let resolvedName = selected.name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !resolvedName.isEmpty,
              resolvedName != "Antigravity Desktop",
              !RemoteHostInstance.isRawUuidPlaceholder(resolvedName) else {
            return
        }
        var updated = activeHost
        let resolvedUuid = selected.uuid.trimmingCharacters(in: .whitespacesAndNewlines)
        if !resolvedUuid.isEmpty && resolvedUuid != "unpaired" {
            updated.instanceId = resolvedUuid
            if let resolvedURL = URL(string: "\(originPrefix)/r/\(resolvedUuid)") {
                updated.endpointURL = resolvedURL
            }
        }
        updated.hostname = resolvedName
        if !selected.version.isEmpty {
            updated.version = selected.version
        }
        updated.isOnline = selected.status.isReachable
        activeHost = updated
        unansweredRelayLink = nil
        if let idx = hosts.firstIndex(where: {
            $0.instanceId == updated.instanceId
                || RemoteHostInstance.isRawUuidPlaceholder($0.hostname)
                || $0.hostname == "Antigravity Desktop"
        }) {
            hosts[idx] = updated
        }
        connectionStatusText = "Syncing · \(resolvedName)..."
    }

    /// Synchronous (`<1ms`) Frame-0 launch preparation run inside `AntigravityApp.init()`:
    /// - Returning paired users and env-configured launches enter the Conversations screen on Frame 0
    ///   (with inline loading) instead of flashing or blocking on `AntigravityWelcomeView`.
    /// - Brand-new unpaired users immediately resolve `isInitialSessionCheckComplete = true` so
    ///   "Scan Remote Control QR" renders without a "Checking saved connection..." spinner.
    public func prepareFastLaunchSessionState(
        environment: [String: String] = ProcessInfo.processInfo.environment
    ) {
        guard !isVerificationMode else {
            isLaunchDataReady = true
            return
        }

        if let relayURL = environment["ANTIGRAVITY_RELAY_URL"]?.trimmingCharacters(in: .whitespacesAndNewlines),
           !relayURL.isEmpty {
            let parsed = RemoteHostInstance.parseRemoteControlTarget(relayURL)
            let hostName = environment["ANTIGRAVITY_HOST_NAME"]?.trimmingCharacters(in: .whitespacesAndNewlines)
            let displayHost = (hostName?.isEmpty == false ? hostName! : nil)
                ?? (parsed?.instanceId.isEmpty == false ? parsed!.instanceId : "Antigravity Desktop")
            beginOptimisticConnectingSession(
                hostName: displayHost,
                channel: .cloudRelay,
                endpointURLString: relayURL,
                instanceId: parsed?.instanceId,
                deepLinkedConversationId: parsed?.conversationId,
                isRestoringSaved: false
            )
            isLaunchDataReady = true
            return
        }

        if let backendURL = environment["ANTIGRAVITY_BACKEND_URL"]?.trimmingCharacters(in: .whitespacesAndNewlines),
           !backendURL.isEmpty {
            let hostName = environment["ANTIGRAVITY_HOST_NAME"]?.trimmingCharacters(in: .whitespacesAndNewlines)
            beginOptimisticConnectingSession(
                hostName: (hostName?.isEmpty == false ? hostName! : "Desktop"),
                channel: .directHost,
                endpointURLString: backendURL,
                isRestoringSaved: false
            )
            isLaunchDataReady = true
            return
        }

        let launchHint = loadPairedHostLaunchHint()

        if let hint = launchHint {
            if let savedScope = loadPersistedSelectedHostScope() {
                selectedHostScope = savedScope
            }
            beginOptimisticConnectingSession(
                hostName: hint.hostname,
                channel: hint.channel,
                endpointURLString: hint.endpointURLString,
                instanceId: hint.instanceId,
                isRestoringSaved: true
            )
        } else {
            hasPairedBackend = false
            isLiveBackendConnected = false
            isConnectingToBackend = false
            isOptimisticInitialPairing = false
            isInitialSessionCheckComplete = true
            isLaunchDataReady = true
        }
    }

    /// Loads Keychain credentials and immediately hydrates cached per-host projections from disk (`<10ms`)
    /// so cached conversations appear right away before any KMP runtime or network handshake completes.
    /// If a stale launch hint existed without backing Keychain credentials (e.g. device restore), cleanly resets
    /// back to the unpaired Welcome screen.
    public func hydrateSavedSessionFromDisk(
        deferStepWarmup: Bool = false,
        isBackgroundRecovery: Bool = false
    ) async -> SavedBackendCredentials? {
        guard !isVerificationMode else { return nil }
        // Read disk projections concurrently with Keychain XPC so cold launch hydrates cached
        // summaries and projects without serializing behind Keychain latency.
        async let preloadedShardsTask = projectionStore.loadAllHostProjections()
        async let preloadedHostsTask = projectionStore.loadKnownHosts()
        guard var saved = await secretStore.loadCredentials() else {
            _ = await (preloadedShardsTask, preloadedHostsTask)
            if !isBackgroundRecovery {
                clearPairedHostLaunchHint()
                if hasPairedBackend && !isLiveBackendConnected && !isOptimisticInitialPairing && rpcClient == nil {
                    hasPairedBackend = false
                    isConnectingToBackend = false
                    connectionLifecyclePhase = .disconnected
                    connectionStatusText = "Not Connected"
                    hosts.removeAll()
                    activeRoute = .tabRoot
                }
                isInitialSessionCheckComplete = true
            }
            return nil
        }
        if saved.channel == .cloudRelay {
            // Preserve any legacy Keychain sessionCookie transiently in-memory so `connectSavedCredentials`
            // can perform a one-time migration into `WKWebsiteDataStore` if needed, then strip it on disk.
            let sanitized = saved.sanitizedForCloudRelayStorage(stripSessionCookie: false)
            saved = sanitized
        }
        persistPairedHostLaunchHint(from: saved)
        let (preloadedShards, preloadedHosts) = await (preloadedShardsTask, preloadedHostsTask)
        await hydratePersistedHostProjectionsIfNeeded(
            savedCredentials: saved,
            deferStepWarmup: deferStepWarmup,
            isBackgroundRecovery: isBackgroundRecovery,
            preloadedShards: preloadedShards,
            preloadedKnownHosts: preloadedHosts
        )
        return saved
    }

    /// `hydrateSavedSessionFromDisk` for the first page. Whatever comes of it, the launch picture may go.
    public func hydrateForLaunch() async -> SavedBackendCredentials? {
        defer { isLaunchDataReady = true }
        return await hydrateSavedSessionFromDisk(deferStepWarmup: true)
    }

    /// Connects live using already-loaded `SavedBackendCredentials` (preserving offline cache on failure).
    @discardableResult
    public func connectSavedCredentials(
        _ saved: SavedBackendCredentials,
        isBackgroundRecovery: Bool = false
    ) async -> Bool {
        switch saved.channel {
        case .directHost:
            return await connectDirectLAN(
                endpointURLString: saved.endpointURLString,
                csrfToken: saved.csrfToken ?? "",
                certSHA256: saved.certFingerprintSHA256,
                hostName: saved.hostname,
                isRestoringSavedSession: true,
                isBackgroundRecovery: isBackgroundRecovery
            )
        case .cloudRelay:
            let hasExplicitLocalScope: Bool = {
                if case .localHost = loadPersistedSelectedHostScope() {
                    return true
                }
                return false
            }()
            let originPrefix = RemoteHostInstance.parseRemoteControlTarget(saved.endpointURLString)?.relayOrigin
                ?? SAPISIDHashGenerator.defaultOrigin
            let liveCookie = (await liveCookieReader?(originPrefix))?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let legacyCookie = SAPISIDHashGenerator.sanitizeGoogleRelayCookieHeader(saved.sessionCookie ?? "")
            if liveCookie.isEmpty && !legacyCookie.isEmpty {
                // One-time upgrade migration into WebKit Cookie Jar so future launches read strictly from browser storage.
                await liveCookieSeeder?(originPrefix, legacyCookie)
            }
            let strippedForDisk = saved.sanitizedForCloudRelayStorage(stripSessionCookie: true)
            if strippedForDisk != saved && (!liveCookie.isEmpty || liveCookieSeeder != nil) {
                await secretStore.saveCredentials(strippedForDisk)
            }
            let effectiveCookie = !liveCookie.isEmpty ? liveCookie : legacyCookie
            return await connectCloudRelayInternal(
                relayURLString: saved.endpointURLString,
                sessionCookie: effectiveCookie,
                authUser: saved.authUser,
                resolvedInstanceUuid: saved.resolvedInstanceUuid,
                relayApiKey: saved.relayApiKey,
                deepLinkedConversationId: nil,
                hostName: saved.hostname,
                isRestoringSavedSession: true,
                strictTargetMatch: hasExplicitLocalScope,
                ignoreCachedRelayApiKey: false,
                skipLiveCookieRead: true,
                isBackgroundRecovery: isBackgroundRecovery
            )
        }
    }

    /// Restores saved Keychain credentials on launch: instantly hydrates cached per-host projections from disk
    /// (`<10ms`) so both online and offline hosts' conversations appear immediately, then connects live to merge fresh data.
    @discardableResult
    public func restoreSavedBackendSession(isBackgroundRecovery: Bool = false) async -> Bool {
        guard let saved = await hydrateSavedSessionFromDisk(isBackgroundRecovery: isBackgroundRecovery) else {
            return false
        }
        return await connectSavedCredentials(saved, isBackgroundRecovery: isBackgroundRecovery)
    }

    /// Reads the active Google Cloud Relay session cookie by merging the live browser Cookie Jar (`WKWebsiteDataStore`)
    /// with Hardware Keychain fallback so scanning a new QR code connects without redundant re-authentication.
    public func loadSavedSessionCookie() async -> (cookie: String, authUser: String?)? {
        let saved = await secretStore.loadCredentials()
        let originPrefix = RemoteHostInstance.parseRemoteControlTarget(saved?.endpointURLString ?? "")?.relayOrigin
            ?? SAPISIDHashGenerator.defaultOrigin
        let live = (await liveCookieReader?(originPrefix)) ?? ""
        let merged = SAPISIDHashGenerator.mergeRelayCookieHeaders(
            fallbackCookieHeader: saved?.sessionCookie ?? "",
            liveCookieHeader: live
        )
        guard !merged.isEmpty else {
            return nil
        }
        return (merged, saved?.authUser)
    }

    /// Parses and connects via QR / Deep Link URI:
    /// - Official Antigravity Desktop QR: `https://antigravity.google.com/r/<instance-id>?p=c%2F<cascadeId>`
    /// - Optional LAN / Bridge Deep Link: `antigravity://pair?url=https://192.168.1.20:8787&csrf=<token>&sha256=<fp>&name=MacBook%20Pro`
    @discardableResult
    public func connectWithPairingURI(_ rawURI: String, fallbackCookie: String = "") async -> Bool {
        let trimmed = rawURI.trimmingCharacters(in: .whitespacesAndNewlines)
        if let link = DirectPairingLink(trimmed) {
            return await connectDirectLAN(
                endpointURLString: link.endpointURLString,
                csrfToken: link.csrfToken,
                certSHA256: link.certSHA256,
                hostName: link.name ?? "Desktop"
            )
        }

        if let target = RemoteHostInstance.parseRemoteControlTarget(trimmed) {
            lastScannedRelayURL = target.canonicalRelayURLString
            var effectiveCookie = fallbackCookie.trimmingCharacters(in: .whitespacesAndNewlines)
            var savedAuthUser = target.authUser
            if effectiveCookie.isEmpty, let cached = await loadSavedSessionCookie() {
                effectiveCookie = cached.cookie
                if savedAuthUser == nil {
                    savedAuthUser = cached.authUser
                }
            }
            let displayHost = RemoteHostInstance.friendlyPlaceholderHostName(
                from: target.instanceId,
                channel: .cloudRelay
            )
            return await connectCloudRelay(
                relayURLString: trimmed,
                sessionCookie: effectiveCookie,
                authUser: savedAuthUser,
                deepLinkedConversationId: target.conversationId,
                hostName: displayHost
            )
        }

        return await connectDirectLAN(endpointURLString: trimmed, csrfToken: fallbackCookie)
    }

    /// Connects directly to Mac `language_server` or `mac-companion-bridge.py` over LAN / Tailscale
    /// using `x-codeium-csrf-token` + SHA-256 certificate pinning / TOFU.
    @discardableResult
    public func connectDirectLAN(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String? = nil,
        hostName: String = "Desktop",
        isRestoringSavedSession: Bool = false,
        isBackgroundRecovery: Bool = false
    ) async -> Bool {
        let wasOptimisticInitial = isOptimisticInitialPairing && !isRestoringSavedSession
        if isInteractiveDemoMode {
            isInteractiveDemoMode = false
            isVerificationMode = false
            hasLiveCustomizationsCatalog = false
            customizations = .empty
            customizationsLoadPhase = .idle
            customizationsErrorMessage = nil
            customizationsHostName = nil
            customizationsScopeKey = nil
        }
        guard let url = URL(string: endpointURLString.trimmingCharacters(in: .whitespacesAndNewlines)),
              url.scheme != nil else {
            if wasOptimisticInitial {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
            }
            if !isBackgroundRecovery {
                isConnectingToBackend = false
                connectionErrorText = "Invalid endpoint URL: \(endpointURLString)"
            }
            return false
        }

        if !isBackgroundRecovery {
            unansweredRelayLink = nil
            isConnectingToBackend = true
            connectionErrorText = nil
            connectionStatusText = "Handshaking with \(url.host ?? endpointURLString)..."
        }
        defer {
            if !isBackgroundRecovery {
                isConnectingToBackend = false
                if !isLiveBackendConnected && stepPollingTask == nil {
                    isLoadingSteps = false
                    isSyncingLatestSteps = false
                }
            }
        }

        let hostInstance = RemoteHostInstance(
            instanceId: "direct-\(url.host ?? "mac")",
            hostname: hostName,
            channel: .directHost,
            endpointURL: url,
            isOnline: true,
            certificateFingerprintSHA256: certSHA256 ?? "TOFU-LOCAL-TLS"
        )
        let candidateClient = AntigravityRPCClient(
            host: hostInstance,
            csrfToken: csrfToken,
            pinnedFingerprintSHA256: certSHA256
        )

        do {
            let handshake: BackendHandshakeResult
            if let kmpEngine {
                handshake = try await kmpEngine.connectDirectLan(
                    endpointURLString: url.absoluteString,
                    csrfToken: csrfToken,
                    certSHA256: certSHA256,
                    hostName: hostName,
                    isRestoringSavedSession: isRestoringSavedSession
                )
            } else {
                handshake = try await candidateClient.verifyConnection()
            }
            isCloudReauthRequired = false
            isPresentingCloudReauthSheet = false
            shouldClearCookiesOnNextCloudReauth = false
            applyVerifiedLiveConnection(
                host: hostInstance,
                client: candidateClient,
                handshake: handshake
            )
            Task { [weak self] in
                await self?.refreshCustomizations(skillRead: .savedOnly)
            }
            startKmpSummarySubscriptionIfNeeded()
            let savedCredentials = SavedBackendCredentials(
                endpointURLString: url.absoluteString,
                channel: .directHost,
                hostname: hostName,
                csrfToken: csrfToken,
                certFingerprintSHA256: certSHA256
            )
            persistPairedHostLaunchHint(from: savedCredentials)
            await secretStore.saveCredentials(savedCredentials)
            return true
        } catch let AntigravityRPCError.unauthorized(reason) {
            let errMsg = "Authentication rejected (401/403): check x-codeium-csrf-token. \(reason)"
            let statusMsg = "Auth Failed · Invalid CSRF Token"
            if isRestoringSavedSession || (hasPairedBackend && !wasOptimisticInitial) {
                signInRefusedHostId = hostInstance.instanceId
                await applyOfflinePairedSession(
                    host: hostInstance,
                    client: candidateClient,
                    errorText: errMsg,
                    statusText: "Offline · \(hostName) (Auth Expired)",
                    isBackgroundRecovery: isBackgroundRecovery
                )
            } else {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
                connectionErrorText = errMsg
                connectionStatusText = statusMsg
            }
            return false
        } catch {
            let errMsg = "Connection failed: \(error.localizedDescription)"
            if signInRefusedHostId == hostInstance.instanceId { signInRefusedHostId = nil }
            if isRestoringSavedSession || (hasPairedBackend && !wasOptimisticInitial) {
                await applyOfflinePairedSession(
                    host: hostInstance,
                    client: candidateClient,
                    errorText: errMsg,
                    statusText: "Offline · \(hostName)",
                    isBackgroundRecovery: isBackgroundRecovery
                )
            } else {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
                connectionErrorText = errMsg
                connectionStatusText = "Unreachable · \(url.host ?? endpointURLString)"
            }
            return false
        }
    }

    ///Resolves HTTP redirects for official Google shortlinks (`g.co`, `c.gle`, `goo.gl`, `*.page.link`)
    /// using an ephemeral `URLSession` (without attaching session cookies) so the target `/r/<instance-id>` is discovered.
    nonisolated private static func resolveShortlinkRedirectIfNeeded(_ urlString: String) async -> String? {
        guard let url = URL(string: urlString) else { return nil }
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 6
        config.timeoutIntervalForResource = 10
        let session = URLSession(configuration: config)
        defer { session.finishTasksAndInvalidate() }

        var headReq = URLRequest(url: url)
        headReq.httpMethod = "HEAD"
        if let (_, resp) = try? await session.data(for: headReq),
           let finalStr = resp.url?.absoluteString,
           finalStr != urlString,
           RemoteHostInstance.parseRemoteControlTarget(finalStr) != nil {
            return finalStr
        }

        var getReq = URLRequest(url: url)
        getReq.httpMethod = "GET"
        if let (_, resp) = try? await session.data(for: getReq),
           let finalStr = resp.url?.absoluteString,
           finalStr != urlString,
           RemoteHostInstance.parseRemoteControlTarget(finalStr) != nil {
            return finalStr
        }
        return nil
    }

    /// Connects to official Google Cloud Remote Control Relay (`https://antigravity.google.com/r/<instance-id>`)
    /// via `devtools_jetski_boq_api_proto.ApiService` (`ListInstances` + `ProxyCommand` + `SAPISIDHASH`).
    @discardableResult
    public func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String? = nil,
        resolvedInstanceUuid: String? = nil,
        relayApiKey: String? = nil,
        deepLinkedConversationId: String? = nil,
        hostName: String = "Antigravity Desktop",
        isRestoringSavedSession: Bool = false,
        strictTargetMatch: Bool = false,
        ignoreCachedRelayApiKey: Bool = false
    ) async -> Bool {
        await connectCloudRelayInternal(
            relayURLString: relayURLString,
            sessionCookie: sessionCookie,
            authUser: authUser,
            resolvedInstanceUuid: resolvedInstanceUuid,
            relayApiKey: relayApiKey,
            deepLinkedConversationId: deepLinkedConversationId,
            hostName: hostName,
            isRestoringSavedSession: isRestoringSavedSession,
            strictTargetMatch: strictTargetMatch,
            ignoreCachedRelayApiKey: ignoreCachedRelayApiKey,
            skipLiveCookieRead: false
        )
    }

    @discardableResult
    internal func connectCloudRelayInternal(
        relayURLString: String,
        sessionCookie: String,
        authUser: String? = nil,
        resolvedInstanceUuid: String? = nil,
        relayApiKey: String? = nil,
        deepLinkedConversationId: String? = nil,
        hostName: String = "Antigravity Desktop",
        isRestoringSavedSession: Bool = false,
        strictTargetMatch: Bool = false,
        ignoreCachedRelayApiKey: Bool = false,
        skipLiveCookieRead: Bool = false,
        isBackgroundRecovery: Bool = false
    ) async -> Bool {
        let wasOptimisticInitial = isOptimisticInitialPairing && !isRestoringSavedSession
        if isInteractiveDemoMode {
            isInteractiveDemoMode = false
            isVerificationMode = false
            hasLiveCustomizationsCatalog = false
            customizations = .empty
            customizationsLoadPhase = .idle
            customizationsErrorMessage = nil
            customizationsHostName = nil
            customizationsScopeKey = nil
        }
        let trimmedInput = relayURLString.trimmingCharacters(in: .whitespacesAndNewlines)
        var parsedTarget = RemoteHostInstance.parseRemoteControlTarget(
            trimmedInput.isEmpty ? SAPISIDHashGenerator.defaultOrigin : trimmedInput
        )
        var canonicalURLString = parsedTarget?.canonicalRelayURLString ?? trimmedInput
        guard URL(string: canonicalURLString)?.scheme != nil else {
            if wasOptimisticInitial {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
            }
            isConnectingToBackend = false
            connectionErrorText = "Invalid Remote Control QR link: \(relayURLString)"
            return false
        }

        lastScannedRelayURL = canonicalURLString
        let earlyOriginPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
        let hasFreshExplicitAuthCookies = !isRestoringSavedSession
            && SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(sessionCookie)
        let liveCookieInput: String = (skipLiveCookieRead || hasFreshExplicitAuthCookies)
            ? ""
            : ((await liveCookieReader?(earlyOriginPrefix))?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
        var trimmedCookie: String = {
            if isRestoringSavedSession {
                return SAPISIDHashGenerator.mergeRelayCookieHeaders(
                    fallbackCookieHeader: sessionCookie,
                    liveCookieHeader: liveCookieInput
                )
            }
            return SAPISIDHashGenerator.mergeRelayCookieHeaders(
                fallbackCookieHeader: liveCookieInput,
                liveCookieHeader: sessionCookie
            )
        }()
        var silentRenewedApiKey: String? = nil
        var silentRenewedAuthUser: String? = nil
        if trimmedCookie.isEmpty, let renewer = liveSessionRenewer {
            let reason = isRestoringSavedSession ? "cold-start-missing-cookie" : "connect-missing-cookie"
            if let outcome = await renewer(earlyOriginPrefix, reason),
               !outcome.requiresInteractiveSignIn,
               let renewedRaw = outcome.cookieHeader {
                let sanitizedRenewed = SAPISIDHashGenerator.sanitizeGoogleRelayCookieHeader(renewedRaw)
                if SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(sanitizedRenewed) {
                    trimmedCookie = sanitizedRenewed
                    silentRenewedApiKey = outcome.relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
                    silentRenewedAuthUser = outcome.authUser?.trimmingCharacters(in: .whitespacesAndNewlines)
                }
            }
        }
        guard !trimmedCookie.isEmpty else {
            let fallbackName = parsedTarget?.instanceId.isEmpty == false ? parsedTarget!.instanceId : hostName
            Self.logCloudRelayDiagnostic(
                "Handshake auth required: no Google session cookies in WKWebsiteDataStore/Keychain target=\(fallbackName) restore=\(isRestoringSavedSession)"
            )
            if wasOptimisticInitial {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
            }
            isConnectingToBackend = false
            isLiveBackendConnected = false
            isCloudReauthRequired = true
            shouldClearCookiesOnNextCloudReauth = false
            if hasPairedBackend {
                let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                    attempt: 0,
                    isLowPowerMode: isLowPowerModeEnabled
                )
                connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
            } else {
                connectionLifecyclePhase = .disconnected
            }
            connectionErrorText = "Google Sign-In required: sign in once to pair with \(fallbackName)."
            connectionStatusText = "Google Sign-In Expired"
            if !isVerificationMode && hasPairedBackend && !isAnyCloudSignInSheetPresented {
                isPresentingCloudReauthSheet = true
            }
            return false
        }

        if !isBackgroundRecovery {
            hostSwitchGeneration &+= 1
        }
        let generation = hostSwitchGeneration
        if !isBackgroundRecovery {
            if !strictTargetMatch {
                hostSwitchTask?.cancel()
                hostSwitchTask = nil
            }
            cancelAllSummaryStreams()
            summaryPollingTask?.cancel()
            summaryPollingTask = nil
            stepPollingTask?.cancel()
            stepPollingTask = nil
            activeStepSyncCascadeId = nil
            activeStepSyncPollsUntilIdle = false
            isSleepingBetweenStepPolls = false
            pendingStreamResyncCascadeId = nil

            unansweredRelayLink = trimmedInput
            isConnectingToBackend = true
            connectionLifecyclePhase = .connecting
            connectionErrorText = nil
        }
        if hasFreshExplicitAuthCookies || !isRestoringSavedSession {
            isCloudReauthRequired = false
            isAutomationsAuthExpired = false
            isPresentingCloudReauthSheet = false
            shouldClearCookiesOnNextCloudReauth = false
        }
        defer {
            if !isBackgroundRecovery && self.hostSwitchGeneration == generation {
                self.isConnectingToBackend = false
                self.isSwitchingHost = false
                if !self.isLiveBackendConnected && self.stepPollingTask == nil {
                    self.isLoadingSteps = false
                    self.isSyncingLatestSteps = false
                }
                if !self.isLiveBackendConnected && self.connectionLifecyclePhase == .connecting {
                    self.connectionLifecyclePhase = self.hasPairedBackend
                        ? .offlineBackoff(
                            attempt: 0,
                            nextRetrySeconds: ConnectionPowerPolicy.offlineBackoffBaseDelay(
                                attempt: 0,
                                isLowPowerMode: self.isLowPowerModeEnabled
                            )
                        )
                        : .disconnected
                }
            }
        }

        if parsedTarget?.requiresRedirectResolution == true,
           let origURL = parsedTarget?.originalURLString {
            if !isBackgroundRecovery {
                connectionStatusText = "Resolving Remote Control link..."
            }
            if let resolvedStr = await Self.resolveShortlinkRedirectIfNeeded(origURL),
               let resolvedTarget = RemoteHostInstance.parseRemoteControlTarget(resolvedStr) {
                parsedTarget = resolvedTarget
                canonicalURLString = resolvedTarget.canonicalRelayURLString
                lastScannedRelayURL = canonicalURLString
                if !isBackgroundRecovery { unansweredRelayLink = canonicalURLString }
            }
        }

        guard let url = URL(string: canonicalURLString), url.scheme != nil else {
            if wasOptimisticInitial {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
            }
            if !isBackgroundRecovery {
                connectionErrorText = "Invalid Remote Control QR link: \(relayURLString)"
            }
            return false
        }

        let targetBadge = parsedTarget?.instanceId.isEmpty == false ? parsedTarget!.instanceId : "Cloud Relay"
        if !isBackgroundRecovery {
            connectionStatusText = "Pairing with \(targetBadge) via Google Cloud Relay..."
        }

        let effectiveAuthUser = authUser
            ?? (silentRenewedAuthUser?.isEmpty == false ? silentRenewedAuthUser : nil)
            ?? parsedTarget?.authUser
        let initialInstanceId = parsedTarget?.instanceId.isEmpty == false ? parsedTarget!.instanceId : "auto"
        let deepLinkConv = deepLinkedConversationId ?? parsedTarget?.conversationId
        let initialOriginPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
        let trimmedExplicitKey = relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedSilentKey = silentRenewedApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
        var effectiveRelayApiKey: String? = (trimmedExplicitKey?.isEmpty == false ? trimmedExplicitKey : nil)
            ?? (trimmedSilentKey?.isEmpty == false ? trimmedSilentKey : nil)
        if effectiveRelayApiKey == nil && !ignoreCachedRelayApiKey && !SAPISIDHashGenerator.isLoopbackOrigin(initialOriginPrefix) {
            if let originCachedKey = await secretStore.loadRelayWebApiKey(forOrigin: initialOriginPrefix) {
                effectiveRelayApiKey = originCachedKey
            } else if let savedCredsKey = await secretStore.loadCredentials()?.relayApiKey?
                .trimmingCharacters(in: .whitespacesAndNewlines),
                      !savedCredsKey.isEmpty {
                effectiveRelayApiKey = savedCredsKey
            }
        }

        let hostInstance = RemoteHostInstance(
            instanceId: resolvedInstanceUuid ?? initialInstanceId,
            hostname: hostName,
            channel: .cloudRelay,
            endpointURL: url,
            isOnline: true
        )
        if !isRestoringSavedSession {
            // The user chose this computer again.
            removedRelayHosts[hostInstance.instanceId] = nil
        }
        let liveSetter = liveCookieSetter
        let liveRenewer = liveSessionRenewer
        let candidateClient = AntigravityRPCClient(
            host: hostInstance,
            sessionCookie: trimmedCookie,
            authUser: effectiveAuthUser,
            resolvedInstanceUuid: resolvedInstanceUuid,
            relayApiKey: effectiveRelayApiKey,
            onSetCookieReceived: { originURLString, setCookies in
                await liveSetter?(originURLString, setCookies)
            },
            onSilentSessionRenew: liveRenewer
        )

        let handshakeURLString = canonicalURLString
        let handshakeApiKey = effectiveRelayApiKey
        let handshakeCookie = trimmedCookie
        let activeEngine = kmpEngine
        if isRestoringSavedSession {
            if isDirectCloudAccountNegativeCached(originURLString: initialOriginPrefix, authUser: effectiveAuthUser) {
                await candidateClient.seedDirectCloudAccountUnavailable(true)
            }
        } else {
            clearDirectCloudAccountNegativeCache(originURLString: initialOriginPrefix, authUser: effectiveAuthUser)
            if hasFreshExplicitAuthCookies {
                await candidateClient.setSuppressSilentRenewalDuringHandshake(true)
            }
        }
        let engineLabel = activeEngine?.engineName ?? "Swift-URLSession"
        let cookieSummary = SAPISIDHashGenerator.summarizeCookieNames(handshakeCookie)
        let keySummary = handshakeApiKey.map { "len:\($0.count)" } ?? "none"
        Self.logCloudRelayDiagnostic(
            "Handshake start engine=\(engineLabel) origin=\(initialOriginPrefix) target=\(targetBadge) authUser=\(effectiveAuthUser ?? "auto") key=\(keySummary) ck=\(cookieSummary) restore=\(isRestoringSavedSession) strict=\(strictTargetMatch)"
        )
        if activeEngine != nil {
            // Subscribe to KMP connectionState before awaiting handshake so `onRelayResolved`
            // (~1 RTT) immediately updates the top host pill from placeholder to real hostname.
            startKmpConnectionStateSubscriptionIfNeeded()
        }

        do {
            let handshake: BackendHandshakeResult = try await withThrowingTaskGroup(of: BackendHandshakeResult.self) { group in
                group.addTask {
                    if let activeEngine {
                        return try await activeEngine.connectCloudRelay(
                            relayURLString: handshakeURLString,
                            sessionCookie: handshakeCookie,
                            authUser: effectiveAuthUser,
                            resolvedInstanceUuid: resolvedInstanceUuid,
                            relayApiKey: handshakeApiKey,
                            hostName: hostName,
                            isRestoringSavedSession: isRestoringSavedSession,
                            strictTargetMatch: strictTargetMatch
                        )
                    } else {
                        return try await candidateClient.verifyConnection(
                            allowCrossHostFallback: !strictTargetMatch,
                            onRelayResolved: { [weak self] selected, allInstances, matchedAuthUser in
                                await MainActor.run {
                                    guard let self, self.hostSwitchGeneration == generation else { return }
                                    if isBackgroundRecovery && !selected.status.isReachable {
                                        return
                                    }
                                    self.applySwiftRelayResolvedProgress(
                                        selected: selected,
                                        allInstances: allInstances,
                                        matchedAuthUser: matchedAuthUser,
                                        originPrefix: initialOriginPrefix
                                    )
                                }
                            }
                        )
                    }
                }
                group.addTask {
                    try await Task.sleep(nanoseconds: 28_000_000_000)
                    let diag: String = {
                        if let activeEngine {
                            let kmpDiag = activeEngine.lastHandshakeDiagnostic
                            if !kmpDiag.isEmpty {
                                return kmpDiag
                            }
                            return "engine=\(activeEngine.engineName) origin=\(initialOriginPrefix) key=\(keySummary) ck=\(cookieSummary) trace=no-kmp-trace"
                        }
                        return candidateClient.currentHandshakeDiagnostic()
                    }()
                    throw AntigravityRPCError.httpError(
                        statusCode: 504,
                        body: "Cloud Relay handshake timed out after 28s. Check Google / VPN reachability or tap Sign in with Google. [\(diag)]"
                    )
                }
                guard let first = try await group.next() else {
                    throw AntigravityRPCError.httpError(statusCode: 504, body: "Cloud Relay handshake cancelled")
                }
                group.cancelAll()
                return first
            }
            guard self.hostSwitchGeneration == generation else { return false }

            let finalHostName = handshake.resolvedHostname ?? hostName
            let finalUuid = handshake.resolvedInstanceUuid ?? hostInstance.instanceId
            let finalAuthUser = handshake.resolvedAuthUser ?? effectiveAuthUser ?? "0"
            let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
            if await candidateClient.hasObservedDirectCloudAccountUnavailable() {
                recordDirectCloudAccountUnavailable(originURLString: originPrefix, authUser: finalAuthUser)
                if let effectiveAuthUser, effectiveAuthUser != finalAuthUser {
                    recordDirectCloudAccountUnavailable(originURLString: originPrefix, authUser: effectiveAuthUser)
                }
            } else if handshake.isCloudReachable {
                clearDirectCloudAccountNegativeCache(originURLString: originPrefix, authUser: finalAuthUser)
            }
            let finalRelayURL = URL(string: "\(originPrefix)/r/\(finalUuid)") ?? url
            let handshakeApiKey = handshake.resolvedRelayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
            let kmpSavedApiKey: String? = (kmpEngine != nil && (handshakeApiKey?.isEmpty != false))
                ? await secretStore.loadCredentials()?.relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
                : nil
            let candidateApiKey = await candidateClient.currentRelayApiKey()
            let finalRelayApiKey = (handshakeApiKey?.isEmpty == false ? handshakeApiKey : nil)
                ?? candidateApiKey
                ?? effectiveRelayApiKey
                ?? (kmpSavedApiKey?.isEmpty == false ? kmpSavedApiKey : nil)

            Self.logCloudRelayDiagnostic(
                "Handshake OK engine=\(engineLabel) host=\(finalHostName) online=\(handshake.isSelectedHostOnline) instances=\(handshake.availableRelayInstances.count) workspaces=\(handshake.workspaces.count) summaries=\(handshake.summaries.count) authUser=\(finalAuthUser) latencyMs=\(handshake.latencyMs)"
            )

            if kmpEngine != nil {
                await candidateClient.seedRelayState(
                    resolvedInstanceUuid: finalUuid,
                    authUser: finalAuthUser,
                    relayApiKey: finalRelayApiKey,
                    relayInstances: handshake.availableRelayInstances,
                    cloudConversationIds: handshake.summaries.filter(\.isCloud).map(\.cascadeId)
                )
            }

            let verifiedHost = RemoteHostInstance(
                instanceId: finalUuid,
                hostname: finalHostName,
                version: handshake.serverVersion,
                channel: .cloudRelay,
                endpointURL: finalRelayURL,
                isOnline: handshake.isSelectedHostOnline,
                latencyMs: handshake.latencyMs
            )

            availableRelayInstances = withoutRemovedHosts(handshake.availableRelayInstances)
            activeAuthUser = finalAuthUser
            applyVerifiedLiveConnection(
                host: verifiedHost,
                client: candidateClient,
                handshake: handshake
            )
            startKmpSummarySubscriptionIfNeeded()

            // Sync all Cloud Relay instances (online & offline) into `hosts` so Home reflects per-device reachability
            let activeRelayInst = handshake.availableRelayInstances.first(where: { $0.uuid == finalUuid })
            syncRelayInstancesToHosts(
                handshake.availableRelayInstances,
                latencyMs: handshake.latencyMs,
                preferredActiveInstance: activeRelayInst,
                persistKeychainIfChanged: false
            )
            if !handshake.availableRelayInstances.isEmpty {
                await pruneOrphanedCloudRelayHostsIfAuthoritative(handshake.availableRelayInstances)
            }

            if let finalRelayApiKey,
               !finalRelayApiKey.isEmpty,
               !SAPISIDHashGenerator.isLoopbackOrigin(originPrefix) {
                await secretStore.saveRelayWebApiKey(finalRelayApiKey, forOrigin: originPrefix)
            }

            let hasMultipleLocalHosts = pairedLocalHosts.count > 1
            if strictTargetMatch {
                selectedHostScope = .localHost(id: finalUuid, name: finalHostName)
                persistSelectedHostScope()
            } else if isRestoringSavedSession {
                if let savedScope = loadPersistedSelectedHostScope() {
                    selectedHostScope = savedScope
                    reconcileSelectedHostScopeWithHosts()
                } else if hasMultipleLocalHosts {
                    selectedHostScope = .localHost(id: finalUuid, name: finalHostName)
                    persistSelectedHostScope()
                } else {
                    selectedHostScope = .allHosts
                }
            } else if hasMultipleLocalHosts && initialInstanceId != "auto" {
                selectedHostScope = .localHost(id: finalUuid, name: finalHostName)
                persistSelectedHostScope()
            } else {
                selectedHostScope = .allHosts
            }
            kmpEngine?.syncSelectedHostScope(selectedHostScope)

            if !handshake.isSelectedHostOnline {
                isLiveBackendConnected = false
                isCloudOnline = handshake.isCloudReachable
                var offlineHost = verifiedHost
                offlineHost.isOnline = false
                activeHost = offlineHost
                if let idx = hosts.firstIndex(where: { $0.instanceId == offlineHost.instanceId }) {
                    hosts[idx] = offlineHost
                }
                let isLocalHostScope: Bool = {
                    if case .localHost = selectedHostScope { return true }
                    return false
                }()
                if handshake.isCloudReachable && !isLocalHostScope {
                    connectionStatusText = "Cloud Online · Local hosts offline"
                    connectionErrorText = nil
                } else {
                    connectionStatusText = "Offline · \(finalHostName)"
                    connectionErrorText = "\(finalHostName) is currently offline. Ensure Remote Control is enabled on that machine."
                }
                let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                    attempt: 0,
                    isLowPowerMode: isLowPowerModeEnabled
                )
                connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
            }

            isCloudReauthRequired = false
            isAutomationsAuthExpired = false
            isPresentingCloudReauthSheet = false
            shouldClearCookiesOnNextCloudReauth = false

            // Browser Cookie Jar (`WKWebsiteDataStore`) is the single persisted source of truth;
            // never duplicate Google session cookies into Keychain or overwrite live WebKit cookies
            // with the unused pre-handshake Swift `candidateClient` snapshot.
            let savedCredentials = SavedBackendCredentials(
                endpointURLString: finalRelayURL.absoluteString,
                channel: .cloudRelay,
                hostname: finalHostName,
                sessionCookie: nil,
                authUser: finalAuthUser,
                resolvedInstanceUuid: finalUuid,
                relayApiKey: finalRelayApiKey
            ).sanitizedForCloudRelayStorage(stripSessionCookie: true)
            persistPairedHostLaunchHint(from: savedCredentials)
            await secretStore.saveCredentials(savedCredentials)

            if removedRelayHosts[finalUuid] != nil {
                // Removed while this connection was being made.
                await forgetHost(finalUuid, hostnames: [finalHostName], isRelayHost: true)
            }

            if let deepLinkConv, !deepLinkConv.isEmpty {
                selectCascade(deepLinkConv)
            }
            return true
        } catch let AntigravityRPCError.unauthorized(reason) {
            guard self.hostSwitchGeneration == generation else { return false }
            Self.logCloudRelayDiagnostic("Handshake Unauthorized engine=\(engineLabel) reason=\(reason)")
            if !SAPISIDHashGenerator.isLoopbackOrigin(initialOriginPrefix) {
                await secretStore.clearRelayWebApiKey(forOrigin: initialOriginPrefix)
            }
            isCloudReauthRequired = true
            // Preserve `accounts.google.com` SSO cookies in WebKit so re-sign-in is 1-tap or silent
            // (users still have the explicit "Use another account" inside the sign-in sheet).
            shouldClearCookiesOnNextCloudReauth = false
            let errMsg = "Google session unauthorized: please sign in again. (\(reason))"
            if isRestoringSavedSession {
                await applyOfflinePairedSession(
                    host: hostInstance,
                    client: candidateClient,
                    errorText: errMsg,
                    statusText: "Google Sign-In Expired",
                    isBackgroundRecovery: isBackgroundRecovery
                )
            } else {
                if wasOptimisticInitial {
                    isOptimisticInitialPairing = false
                    hasPairedBackend = false
                }
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
                connectionErrorText = errMsg
                connectionStatusText = "Google Sign-In Expired"
            }
            if !isVerificationMode && hasPairedBackend && !isAnyCloudSignInSheetPresented {
                isPresentingCloudReauthSheet = true
            }
            return false
        } catch let AntigravityRPCError.httpError(code, body) {
            guard self.hostSwitchGeneration == generation else { return false }
            Self.logCloudRelayDiagnostic("Handshake HTTP error engine=\(engineLabel) status=\(code) detail=\(body)")
            if !SAPISIDHashGenerator.isLoopbackOrigin(initialOriginPrefix),
               (body.contains("keyErr") || SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: code, responseBody: body)) {
                await secretStore.clearRelayWebApiKey(forOrigin: initialOriginPrefix)
            }
            let errMsg = "Cloud Relay error (\(code)): \(body)"
            let offlineHost = (activeHost.channel == .cloudRelay
                && activeHost.instanceId != "unpaired"
                && activeHost.hostname != "Antigravity Desktop"
                && !RemoteHostInstance.isRawUuidPlaceholder(activeHost.hostname))
                ? activeHost
                : hostInstance
            if isRestoringSavedSession || (hasPairedBackend && !wasOptimisticInitial) {
                await applyOfflinePairedSession(
                    host: offlineHost,
                    client: candidateClient,
                    errorText: errMsg,
                    statusText: "Offline · \(offlineHost.hostname)",
                    isBackgroundRecovery: isBackgroundRecovery
                )
            } else {
                if wasOptimisticInitial {
                    isOptimisticInitialPairing = false
                    hasPairedBackend = false
                }
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
                connectionErrorText = errMsg
                connectionStatusText = "Cloud Relay Handshake Failed"
            }
            return false
        } catch {
            guard self.hostSwitchGeneration == generation else { return false }
            Self.logCloudRelayDiagnostic("Handshake failed engine=\(engineLabel) error=\(error.localizedDescription)")
            let errMsg = "Cloud Relay handshake failed: \(error.localizedDescription)"
            let offlineHost = (activeHost.channel == .cloudRelay
                && activeHost.instanceId != "unpaired"
                && activeHost.hostname != "Antigravity Desktop"
                && !RemoteHostInstance.isRawUuidPlaceholder(activeHost.hostname))
                ? activeHost
                : hostInstance
            if isRestoringSavedSession || (hasPairedBackend && !wasOptimisticInitial) {
                await applyOfflinePairedSession(
                    host: offlineHost,
                    client: candidateClient,
                    errorText: errMsg,
                    statusText: "Offline · \(offlineHost.hostname)",
                    isBackgroundRecovery: isBackgroundRecovery
                )
            } else {
                if wasOptimisticInitial {
                    isOptimisticInitialPairing = false
                    hasPairedBackend = false
                }
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
                connectionErrorText = errMsg
                connectionStatusText = "Cloud Relay Disconnected"
            }
            return false
        }
    }

    /// Immediately aborts any in-flight pairing/reconnect UI spinner so the user can retry or sign in again.
    public func cancelPendingConnectionAttempt() {
        hostSwitchGeneration &+= 1
        hostSwitchTask?.cancel()
        hostSwitchTask = nil
        kmpEngine?.cancelPendingConnectionAttempt()
        isConnectingToBackend = false
        isSwitchingHost = false
        if stepPollingTask == nil {
            isLoadingSteps = false
            isSyncingLatestSteps = false
        }
        if isOptimisticInitialPairing && !isLiveBackendConnected {
            isOptimisticInitialPairing = false
            hasPairedBackend = false
        }
        if !isLiveBackendConnected && connectionLifecyclePhase == .connecting {
            connectionLifecyclePhase = .disconnected
        }
        if connectionStatusText.hasPrefix("Pairing") || connectionStatusText.hasPrefix("Connecting") || connectionStatusText.hasPrefix("Resolving") {
            connectionStatusText = hasPairedBackend ? "Offline · \(activeHost.hostname)" : "Not Connected"
        }
    }

    /// Enters Offline Interactive Demo Mode populated with rich sample projects, conversations,
    /// structured questions, implementation plan, and turn diffs — zero network activity required.
    public func enterInteractiveDemoMode() {
        let demo = Self.makeESDDVerificationStore()
        hosts = demo.hosts
        activeHost = demo.activeHost
        projects = demo.projects
        workspaces = demo.workspaces
        selectedWorkspaceUri = demo.selectedWorkspaceUri
        selectedProjectId = demo.projects.first?.id ?? ""
        summaries = demo.summaries
        automations = demo.automations
        contextCandidates = OfflineDemo.contextCandidates(demo.contextCandidates)
        questionSteps = demo.questionSteps
        activeQuestionStepIndex = demo.activeQuestionStepIndex
        planChanges = demo.planChanges
        planComments = demo.planComments
        activeCascadeId = demo.activeCascadeId
        stepsByCascadeId = OfflineDemo.steps(written: demo.stepsByCascadeId, summaries: demo.summaries)
        activeArtifacts = demo.activeArtifacts
        activeTurnDiffs = demo.activeTurnDiffs
        selectedDiffTurn = demo.selectedDiffTurn
        selectedDiffFileIndex = demo.selectedDiffFileIndex
        activeLineCommentDraft = demo.activeLineCommentDraft
        selectedModelConfig = demo.selectedModelConfig
        availableModels = demo.availableModels
        usageQuota = demo.usageQuota
        userDisplayName = demo.userDisplayName
        customizations = demo.customizations
        customizationsLoadPhase = .loaded
        customizationsErrorMessage = nil
        customizationsHostName = demo.activeHost.hostname
        customizationsScopeKey = "global"
        isRefreshingCustomizations = false
        hasLiveCustomizationsCatalog = false
        isVerificationMode = true
        isInteractiveDemoMode = true
        composerAttachments = []
        clearAllComposerDrafts(clearPersisted: false)
        isInitialSessionCheckComplete = true
        hasPairedBackend = true
        isLiveBackendConnected = true
        isCloudOnline = true
        isConnectingToBackend = false
        connectionErrorText = nil
        connectionLifecyclePhase = .onlineIdle
        connectionStatusText = "Offline Demo · Sample Workspace"
        lastPingLatencyMs = demo.activeHost.latencyMs
        selectedHostScope = .allHosts
        selectedTab = .agents
        activeRoute = .tabRoot
    }

    /// Cleanly exits Offline Interactive Demo Mode, clearing sample fixtures and restoring
    /// live networking readiness so the user can pair a real Desktop or Cloud Relay host.
    public func exitInteractiveDemoMode() async {
        await disconnectBackendAndClearKeychain()
    }

    public func disconnectBackendAndClearKeychain() async {
        kmpDisplayStatusByHost.removeAll()
        pendingApprovalChecks.removeAll()
        approvalCheckProgressByCascadeId.removeAll()
        approvalCheckRounds.removeAll()
        let prevOrigin = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)?.relayOrigin
            ?? SAPISIDHashGenerator.defaultOrigin
        let prevAuth = activeAuthUser
        clearDirectCloudAccountNegativeCache(originURLString: prevOrigin, authUser: prevAuth)
        clearDirectCloudAccountNegativeCache(originURLString: prevOrigin, authUser: "0")
        let wasInteractiveDemo = isInteractiveDemoMode
        isInteractiveDemoMode = false
        if wasInteractiveDemo {
            isVerificationMode = false
        }
        hostSwitchGeneration &+= 1
        hostSwitchTask?.cancel()
        hostSwitchTask = nil
        kmpConnectionStateTask?.cancel()
        kmpConnectionStateTask = nil
        kmpChatDeliveryStateTask?.cancel()
        kmpChatDeliveryStateTask = nil
        kmpTrackedFailedSendCascadeIds.removeAll()
        kmpPendingOutboxCount = 0
        retryingOutboxByCascadeId.removeAll()
        outboxAutoReplayTask?.cancel()
        outboxAutoReplayTask = nil
        for task in unsentQueuedTombstoneDismissTasks.values {
            task.cancel()
        }
        unsentQueuedTombstoneDismissTasks.removeAll()
        unsentQueuedMessages.removeAll()
        cancelAllSummaryStreams()
        cancelConversationPreload()
        boundedApprovalCatchUpTask?.cancel()
        boundedApprovalCatchUpTask = nil
        let bgHostId: String = {
            if case .localHost(let id, _) = selectedHostScope, !id.isEmpty { return id }
            return activeHost.instanceId
        }()
        if !bgHostId.isEmpty && bgHostId != "unpaired" {
            approvalSyncCoordinator.markHostCatchUpDebt(hostId: bgHostId, reason: "app-background")
        }
        preloadPersistDebounceTask?.cancel()
        preloadPersistDebounceTask = nil
        pendingPersistHostKeys.removeAll()
        settledEmptyTitleCascadeIds.removeAll()
        preloadAttemptedAtByCascadeId.removeAll()
        unreadablePreloadCascadeIds.removeAll()
        summaryPollingTask?.cancel()
        summaryPollingTask = nil
        stepPollingTask?.cancel()
        stepPollingTask = nil
        activeStepSyncCascadeId = nil
        activeStepSyncPollsUntilIdle = false
        activeForegroundStepSyncCount = 0
        isSleepingBetweenStepPolls = false
        pendingStreamResyncCascadeId = nil
        isLoadingSteps = false
        isSyncingLatestSteps = false
        for meta in inFlightPreloadMetaByCascadeId.values {
            meta.isTakenOver = true
        }
        inFlightPreloadMetaByCascadeId.removeAll()
        for task in inFlightPreloadTasksByCascadeId.values {
            task.cancel()
        }
        inFlightPreloadTasksByCascadeId.removeAll()
        syncedStepsMarkerByCascadeId.removeAll()
        pendingOptimisticTurnsByCascadeId.removeAll()
        serverPendingSteersByCascadeId.removeAll()
        for task in inFlightServerQueueTasks.values {
            task.cancel()
        }
        inFlightServerQueueTasks.removeAll()
        inFlightServerQueueIds.removeAll()
        for task in orphanQueueReapTasksByCascadeId.values {
            task.cancel()
        }
        orphanQueueReapTasksByCascadeId.removeAll()
        pendingDeletedQueuedByCascadeId.removeAll()
        heldForEditServerQueueIdsByCascadeId.removeAll()
        for task in queueServerMutationTaskByCascadeId.values {
            task.cancel()
        }
        queueServerMutationTaskByCascadeId.removeAll()
        confirmedServerStepsByCascadeId.removeAll()
        confirmedMessageMappingsByCascadeId.removeAll()
        inFlightClientMessageIds.removeAll()
        stepMergeRevisionByCascadeId.removeAll()
        inFlightSwiftOutboxIds.removeAll()
        for entries in inFlightSendEntriesByChainKey.values {
            for entry in entries {
                userStoppedSendTokens.insert(entry.token)
                entry.task.cancel()
            }
        }
        inFlightSendEntriesByChainKey.removeAll()
        userStoppedSendTokens.removeAll()
        inFlightSendTailByChainKey.removeAll()
        sendChainAliasByCascadeId.removeAll()
        inFlightSendCountByChainKey.removeAll()
        syncObservedInFlightSendCascadeIds()
        displayItemsCacheByCascadeId.removeAll()
        foldedTimelineByCascadeId.removeAll()
        stepsStreamingDigestCacheByCascadeId.removeAll()
        migratedCascadeIdByDraftId.removeAll()
        migratedSourceCascadeIdByNewId.removeAll()
        selectedProjectIsFallback = false
        networkMonitor.stop()
        hasPairedBackend = false
        isLiveBackendConnected = false
        isCloudOnline = false
        isConnectingToBackend = false
        isOptimisticInitialPairing = false
        isSwitchingHost = false
        activeRefreshCount = 0
        isRefreshingSummaries = false
        selectedHostScope = .allHosts
        if !isVerificationMode {
            preferencesStore.set(nil, forKey: Self.selectedHostScopeDefaultsKey)
            clearPersistedSelectedProjects()
            clearPairedHostLaunchHint()
        }
        cloudAgentWarmingUp = false
        consecutiveSyncFailures = 0
        reconnectAttemptCount = 0
        nextReconnectAt = nil
        backgroundPollCounter = 0
        lastBackendActivityAt = .distantPast
        lastRelayTopologyProbeAt = .distantPast
        lastFullSyncAt = .distantPast
        lastCloudActiveSyncAt = .distantPast
        lastBackgroundedAt = nil
        hasIncompleteSummarySync = false
        lastStreamReopenAttemptAt = .distantPast
        pendingOutboxCount = 0
        connectionLifecyclePhase = .disconnected
        resetAutomationReadStatus()
        activeAutomationsLoadCount = 0
        isLoadingAutomations = false
        isMutatingAutomation = false
        automationsErrorText = nil
        automationSetupIssue = nil
        isAutomationsAuthExpired = false
        resetCloudTriggerAuthState()
        hostCapabilitiesByKey.removeAll()
        compatibilityNoticeText = nil
        isCloudReauthRequired = false
        isPresentingCloudReauthSheet = false
        shouldClearCookiesOnNextCloudReauth = false
        pendingDraftConversation = nil
        optimisticActiveUntilByCascadeId.removeAll()
        syncedConfigCascadeIds.removeAll()
        swarmWorkerRoutes.removeAll()
        locallyCreatedEmptyCascadeIds.removeAll()
        rpcClient = nil
        lastPingLatencyMs = nil
        availableRelayInstances = []
        connectionErrorText = nil
        connectionStatusText = "Not Connected"
        deferredMenuHostSwitchTask?.cancel()
        deferredMenuHostSwitchTask = nil
        credentialPersistTask?.cancel()
        credentialPersistTask = nil
        for (key, task) in inFlightHostRefreshTasks {
            refreshJournal.record("\(inFlightHostRefreshTokenByKey[key] ?? 0) cancel-request suspended=\(isNetworkingSuspended)")
            task.cancel()
        }
        hostRefreshStartedByKey.removeAll()
        inFlightHostRefreshTasks.removeAll()
        inFlightHostRefreshForceFullByKey.removeAll()
        refreshingHostScopeKeys.removeAll()
        isVerifyingSelectedHost = false
        verifyingTargetHostId = nil
        isHydratingSelectedHostMetadata = false
        targetVerificationState = nil
        cachedSlashCommandsByHostId.removeAll()
        liveSlashCommands = nil
        resetSlashMenuState(cancelsRefreshes: true)
        lastConfirmedOnlineAtByHostId.removeAll()
        summaryRevisionByHostKey.removeAll()
        confirmedSyncedAtByHostKey.removeAll()
        deviceSwitchTelemetry.clear()
        isRefreshingRelayHosts = false
        if !isVerificationMode {
            hasLiveCustomizationsCatalog = false
            hosts = []
            projects = []
            workspaces = []
            summaries = []
            automations = []
            customizations = .empty
            customizationsLoadPhase = .idle
            customizationsErrorMessage = nil
            customizationsHostName = nil
            customizationsScopeKey = nil
            isRefreshingCustomizations = false
            stepsByCascadeId = [:]
            recentlyCreatedCascadeExpiryById.removeAll()
            knownCloudCascadeIds.removeAll()
            optimisticActiveUntilByCascadeId.removeAll()
            lastFailedSendByCascadeId.removeAll()
            activeArtifacts = []
            activeTurnDiffs = []
            turnDiffLoadFailure = nil
            artifactsLoadFailure = nil
            modelCatalogFailure = nil
            hasReadArtifacts = false
            planChanges = []
            planComments = []
            composerAttachments = []
            clearAllComposerDrafts(clearPersisted: !wasInteractiveDemo)
            selectedProjectId = ""
            selectedWorkspaceUri = ""
            activeCascadeId = ""
            activeRoute = .tabRoot
            userDisplayName = nil
            availableModels = CascadeModelConfig.liveDefaultCatalog
            selectedModelConfig = CascadeModelConfig.liveDefaultCatalog[0]
            conversationModelConfigs.removeAll()
            availableAgents = ["Default"]
            hasLiveModelCatalog = false
            hasFreshModelCatalogForSession = false
            modelCatalogScopeKey = nil
            lastModelCatalogSyncedAt = nil
            isRefreshingModels = false
            accountPlanDisplayName = nil
            isStarterOrFreeTier = false
            upgradeSubscriptionUri = nil
            conversationPermissionPresets.removeAll()
            draftLocalPermissionOverride = nil
            draftRemotePermissionOverride = nil
            markPermissionsHostDisconnected()
            syncedPermissionHostName = nil
            permissionSyncError = nil
        }
        preferencesStore.set(nil, forKey: Self.userDisplayNameDefaultsKey)
        clearAllPendingMarkReadsOnDisconnect()
        LiveQueueSnapshotStore.clear()
        await shareBridge.clearShares()
        _ = await projectionStore.drainOutbox()
        await projectionStore.clearCachedProjections()
        await secretStore.clearCredentials()
        await liveCookieCleaner?()
        await kmpEngine?.disconnectAndClearCredentials()
    }

    // MARK: - Connection Diagnostics & Short-Background Grace Window

    public func recordConnectionDiagnostic(code: String, detail: String) {
        let sanitized = Self.sanitizeDiagnosticDetail(detail)
        let event = ConnectionDiagnosticEvent(
            timestamp: Date(),
            code: String(code.trimmingCharacters(in: .whitespacesAndNewlines).prefix(40)),
            detail: sanitized
        )
        recentConnectionDiagnostics.append(event)
        if recentConnectionDiagnostics.count > 25 {
            recentConnectionDiagnostics.removeFirst(recentConnectionDiagnostics.count - 25)
        }
    }

    public func connectionDiagnosticsReport() -> String {
        var lines: [String] = []
        if let engine = kmpEngine {
            lines.append("Runtime Engine: \(engine.engineName)")
        } else {
            lines.append("Runtime Engine: swift-only (KMP unavailable)")
        }
        if let history = refreshJournal.recentHistory() { lines.append(history) }
        lines.append(refreshJournal.report())
        if let kmpReport = kmpEngine?.connectionDiagnosticsReport,
           !kmpReport.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            lines.append(kmpReport)
            let swiftFallbackTrace = AntigravityRPCClient.recentProtocolDiagnosticsSnapshot()
            if !swiftFallbackTrace.isEmpty {
                lines.append("Swift Fallback Protocol Trace (\(swiftFallbackTrace.count)):")
                for entry in swiftFallbackTrace {
                    lines.append("  \(entry)")
                }
            }
        } else {
            let channelLabel = activeHost.channel == .cloudRelay ? "Cloud Relay" : "Direct LAN"
            let transportLabel: String = {
                if isUsingShortPollingFallback { return "HTTP Short-Polling Fallback" }
                if isSummaryStreamHealthy { return "Push Stream Active" }
                if isLiveBackendConnected { return "Unary HTTP / Reconnecting Stream" }
                return "Idle"
            }()
            let networkLabel = !isDeviceNetworkReachable
                ? "Unavailable"
                : (isNetworkExpensiveOrConstrained ? "Cellular / Constrained" : "Reachable")
            lines.append("Channel: \(channelLabel)")
            lines.append("Status: \(connectionStatusText)")
            lines.append("Transport: \(transportLabel)")
            lines.append("Network: \(networkLabel) | Suspended: \(isNetworkingSuspended)")
            let swiftTrace = AntigravityRPCClient.recentProtocolDiagnosticsSnapshot()
            if !swiftTrace.isEmpty {
                lines.append("Recent Protocol Trace (\(swiftTrace.count)):")
                for entry in swiftTrace {
                    lines.append("  \(entry)")
                }
            }
        }
        if !lines.joined(separator: "\n").contains("Host Sync Health:") {
            let selectedTargetId: String? = {
                if case .localHost(let id, _) = selectedHostScope, !id.isEmpty { return id }
                return nil
            }()
            let diagLines = approvalSyncCoordinator.formatDiagnosticsLines(
                hostHealthTracker: hostSyncHealthTracker,
                selectedHostId: selectedTargetId,
                activeHostId: activeHost.instanceId,
                resolvedHostId: activeHost.instanceId,
                streamHostId: isSummaryStreamHealthy ? activeHost.instanceId : nil
            )
            lines.append(contentsOf: diagLines)
        }
        let iosTimelineLines = launchResumeTimeline.formatReportLines()
        if !iosTimelineLines.isEmpty {
            lines.append(contentsOf: iosTimelineLines)
        }
        if !recentConnectionDiagnostics.isEmpty {
            let now = Date()
            lines.append("iOS Session Events (\(recentConnectionDiagnostics.count)):")
            for event in recentConnectionDiagnostics.reversed() {
                let ageSec = max(0, Int(now.timeIntervalSince(event.timestamp)))
                lines.append("  [-\(ageSec)s] \(event.code): \(event.detail)")
            }
        }
        let deliveryDiagLines = messageDeliveryDiagnostics.formatReportLines()
        if !deliveryDiagLines.isEmpty {
            lines.append(contentsOf: deliveryDiagLines)
        }
        if let watchDiagLines = watchDiagnosticsLinesProvider?(), !watchDiagLines.isEmpty {
            lines.append(contentsOf: watchDiagLines)
        }
        return lines.joined(separator: "\n")
    }

    public func syncDeveloperOptionsStateFromEngine() {
        if let engine = kmpEngine {
            developerOptionsEnabled = engine.developerOptionsEnabled
            jankMonitorEnabled = engine.jankMonitorEnabled
            relaySegmentProbeEnabled = engine.relaySegmentProbeEnabled
        }
    }

    public func setDeveloperOptionsEnabled(_ enabled: Bool) {
        UserDefaults.standard.set(enabled, forKey: "pocketion.developer_options.enabled.v1")
        kmpEngine?.setDeveloperOptionsEnabled(enabled)
        developerOptionsEnabled = enabled
        if enabled {
            let savedJank = UserDefaults.standard.object(forKey: "pocketion.developer_options.jank_monitor.v1") as? Bool ?? true
            jankMonitorEnabled = kmpEngine?.jankMonitorEnabled ?? savedJank
            relaySegmentProbeEnabled = kmpEngine?.relaySegmentProbeEnabled ?? relaySegmentProbeEnabled
        } else {
            jankMonitorEnabled = false
        }
    }

    public func setJankMonitorEnabled(_ enabled: Bool) {
        let effective = enabled && developerOptionsEnabled
        UserDefaults.standard.set(effective, forKey: "pocketion.developer_options.jank_monitor.v1")
        kmpEngine?.setJankMonitorEnabled(effective)
        jankMonitorEnabled = effective
    }

    public func setDeveloperRelaySegmentProbeEnabled(_ enabled: Bool) {
        UserDefaults.standard.set(enabled, forKey: "pocketion.developer_options.relay_probe.v1")
        kmpEngine?.setDeveloperRelaySegmentProbeEnabled(enabled)
        relaySegmentProbeEnabled = enabled
    }

    public func sessionTrafficSnapshot() -> DeveloperSessionTrafficSnapshot {
        kmpEngine?.sessionTrafficSnapshot() ?? DeveloperSessionTrafficSnapshot()
    }

    public func resetSessionTrafficStats() {
        kmpEngine?.resetSessionTrafficStats()
    }

    public func recentLargeTransferLines() -> [String] {
        kmpEngine?.recentLargeTransferLines() ?? []
    }

    public func recentProtocolTraceEntries() -> [String] {
        let kmpLines = kmpEngine?.recentProtocolTraceEntries() ?? []
        if !kmpLines.isEmpty {
            return kmpLines
        }
        return AntigravityRPCClient.recentProtocolDiagnosticsSnapshot()
    }

    public func operationCacheCountersSnapshot() -> DeveloperCacheHitCountersSnapshot {
        kmpEngine?.operationCacheCountersSnapshot() ?? DeveloperCacheHitCountersSnapshot()
    }

    public func localProjectionCacheStats() async -> DeveloperProjectionCacheStats {
        if let engine = kmpEngine {
            return await engine.localProjectionCacheStats()
        }
        return DeveloperProjectionCacheStats()
    }

    public func clearLocalCachesPreservingSession() async -> Int64 {
        let kmpFreed: Int64
        if let engine = kmpEngine {
            kmpFreed = await engine.clearLocalCachesPreservingSession()
        } else {
            kmpFreed = 0
        }
        return kmpFreed
    }

    public func formatSanitizedDiagnosticBundle(
        appVersion: String,
        osVersion: String,
        memorySummary: String,
        jankReport: String,
        cacheSummary: String
    ) -> String {
        if let engine = kmpEngine {
            let kmpBundle = engine.formatSanitizedDiagnosticBundle(
                appVersion: appVersion,
                osVersion: osVersion,
                memorySummary: memorySummary,
                jankReport: jankReport,
                cacheSummary: cacheSummary
            )
            if !kmpBundle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return kmpBundle
            }
        }
        var lines: [String] = [
            "=== PocketIon Diagnostic Bundle (Sanitized) ===",
            "App: \(appVersion) | OS: \(osVersion)",
            "Memory: \(memorySummary)",
            "Cache: \(cacheSummary)",
            "",
            "--- Jank & Frame Performance ---",
            jankReport,
            "",
            "--- Network & Connection Diagnostics ---",
            connectionDiagnosticsReport()
        ]
        return lines.joined(separator: "\n")
    }

    internal static func sanitizeDiagnosticDetail(_ raw: String) -> String {
        var text = raw
            .replacingOccurrences(of: "\n", with: " ")
            .replacingOccurrences(of: "\r", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let patterns: [(String, String)] = [
            ("(?i)(cookie|authorization|x-codeium-csrf-token|sapisidhash)\\s*[:=]\\s*[^,;\\s]+", "$1=[redacted]"),
            ("(?i)(SAPISID|SID|HSID|SSID|APISID|SIDCC|__Secure-[^=\\s]+)=[^;\\s]+", "$1=[redacted]"),
            ("AIza[0-9A-Za-z_\\-]{20,}", "[api-key-redacted]"),
            ("(?i)Bearer\\s+[A-Za-z0-9._\\-]+", "Bearer [redacted]")
        ]
        for (pattern, replacement) in patterns {
            if let regex = try? NSRegularExpression(pattern: pattern) {
                let range = NSRange(text.startIndex..<text.endIndex, in: text)
                text = regex.stringByReplacingMatches(in: text, options: [], range: range, withTemplate: replacement)
            }
        }
        return String(text.prefix(140))
    }

    /// Cancels any pending short-background suspension timer (e.g. user switched back within 12s).
    public func cancelPendingBackgroundSuspension() {
        backgroundGraceGeneration += 1
        pendingBackgroundSuspensionTask?.cancel()
        pendingBackgroundSuspensionTask = nil
    }

    /// Defers background networking suspension by `shortBackgroundGraceSeconds` (12s default)
    /// so brief app switches (2FA, messaging, copy-paste) keep warm HTTP/2 connections and push
    /// streams alive without triggering cold reconnects.
    public func scheduleBackgroundSuspensionWithGrace(onSuspended: (@MainActor () -> Void)? = nil) {
        guard !isVerificationMode else {
            onSuspended?()
            return
        }
        guard !isNetworkingSuspended else {
            onSuspended?()
            return
        }
        cancelPendingBackgroundSuspension()
        let grace = shortBackgroundGraceSeconds
        guard grace > 0 else {
            suspendNetworkingForBackground()
            onSuspended?()
            return
        }
        let scheduledGeneration = backgroundGraceGeneration
        let wasBackgroundedAtSchedule = !isAppInForeground
        recordConnectionDiagnostic(code: "bg-grace-start", detail: "Holding warm connection for \(Int(grace))s")
        pendingBackgroundSuspensionTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(grace * 1_000_000_000))
            guard let self, !Task.isCancelled else { return }
            guard self.backgroundGraceGeneration == scheduledGeneration else {
                onSuspended?()
                return
            }
            self.pendingBackgroundSuspensionTask = nil
            guard !(wasBackgroundedAtSchedule && self.isAppInForeground) else {
                onSuspended?()
                return
            }
            self.suspendNetworkingForBackground()
            onSuspended?()
        }
    }

    /// Triggers a throttled, non-blocking recovery probe when the user interacts with host controls
    /// while the session is sitting in `offlineBackoff`, so they never stare at a stale countdown.
    public func triggerPassiveOfflineRecoveryIfNeeded(minIntervalSeconds: TimeInterval = 3.0) {
        guard !isVerificationMode,
              hasPairedBackend,
              !isNetworkingSuspended,
              !isConnectingToBackend,
              isDeviceNetworkReachable,
              !isCloudReauthRequired,
              connectionLifecyclePhase.isOfflineBackoff else {
            return
        }
        let now = Date()
        guard now.timeIntervalSince(lastPassiveOfflineRecoveryAttemptAt) >= minIntervalSeconds else {
            return
        }
        lastPassiveOfflineRecoveryAttemptAt = now
        recordConnectionDiagnostic(code: "passive-recovery", detail: "User interaction accelerated offline backoff")
        Task { [weak self] in
            await self?.reconnectNow(userInitiated: false)
        }
    }

    // MARK: - Foreground / Screen-Off Lifecycle & Network Path Control

    /// Immediately suspends all streams, heartbeats, backoff timers, step polling, and `NWPathMonitor`
    /// when the device locks, sleeps, or enters the background so battery & radio overhead is zero.
    public func suspendNetworkingForBackground() {
        cancelPendingBackgroundSuspension()
        guard !isVerificationMode else { return }
        guard !isNetworkingSuspended else { return }
        lastBackgroundedAt = Date()
        backgroundSuspensionCycleId &+= 1
        lastBackgroundActionPoolResetAt = nil
        isAppInForegroundForPaging = false
        cancelSpeculativeHistoryPrefetch(cascadeId: nil, reason: "app-background")
        flushPendingStepsPersistence()
        flushPendingComposerDraftPersistence(force: true)
        isNetworkingSuspended = true
        foregroundResumeTask?.cancel()
        foregroundResumeTask = nil
        isResettingTransportForForegroundResume = false
        pendingStepSyncAfterForegroundResetCascadeId = nil
        recordConnectionDiagnostic(code: "bg-suspend", detail: "Suspended streams and timers for background")
        cancelPendingTargetRecheck()
        networkPathReconnectTask?.cancel()
        networkPathReconnectTask = nil
        isRetryingAfterLostNetwork = false
        hostSwitchTask?.cancel()
        hostSwitchTask = nil
        deferredMenuHostSwitchTask?.cancel()
        deferredMenuHostSwitchTask = nil
        for (key, task) in inFlightHostRefreshTasks {
            refreshJournal.record("\(inFlightHostRefreshTokenByKey[key] ?? 0) cancel-request suspended=\(isNetworkingSuspended)")
            task.cancel()
        }
        hostRefreshStartedByKey.removeAll()
        inFlightHostRefreshTasks.removeAll()
        inFlightHostRefreshForceFullByKey.removeAll()
        refreshingHostScopeKeys.removeAll()
        isVerifyingSelectedHost = false
        verifyingTargetHostId = nil
        kmpConnectionStateTask?.cancel()
        kmpConnectionStateTask = nil
        kmpChatDeliveryStateTask?.cancel()
        kmpChatDeliveryStateTask = nil
        outboxAutoReplayTask?.cancel()
        outboxAutoReplayTask = nil
        for task in unsentQueuedTombstoneDismissTasks.values {
            task.cancel()
        }
        unsentQueuedTombstoneDismissTasks.removeAll()
        unsentQueuedMessages.removeAll()
        cancelAllSummaryStreams()
        cancelConversationPreload()
        boundedApprovalCatchUpTask?.cancel()
        boundedApprovalCatchUpTask = nil
        let bgHostId: String = {
            if case .localHost(let id, _) = selectedHostScope, !id.isEmpty { return id }
            return activeHost.instanceId
        }()
        if !bgHostId.isEmpty && bgHostId != "unpaired" {
            approvalSyncCoordinator.markHostCatchUpDebt(hostId: bgHostId, reason: "app-background")
        }
        summaryPollingTask?.cancel()
        summaryPollingTask = nil
        stepPollingTask?.cancel()
        stepPollingTask = nil
        isLoadingSteps = false
        isSyncingLatestSteps = false
        networkMonitor.stop()
        kmpEngine?.onBackground()
        if hasPairedBackend || isLiveBackendConnected {
            connectionLifecyclePhase = .suspended
        }
    }

    /// True when either the KMP engine or Swift RPC client is initialized and ready to dispatch
    /// unary RPCs (such as background Live Activity approvals or cancellations).
    public var hasLiveActionTransport: Bool {
        kmpEngine != nil || rpcClient != nil
    }

    /// Resets potentially stale HTTP/2 connection pools when a background Live Activity or Watch intent
    /// executes while foreground networking is suspended, without spinning up foreground streams.
    public func resetTransportConnectionPoolsForBackgroundAction(reason: String = "live-activity-action") async {
        guard !isVerificationMode, isNetworkingSuspended else { return }
        await kmpEngine?.resetTransportConnectionPool(reason: reason, force: true)
        await rpcClient?.resetTransportConnectionPool(reason: reason, force: true)
        lastResetBackgroundSuspensionCycleId = backgroundSuspensionCycleId
        lastBackgroundActionPoolResetAt = Date()
    }

    /// Ensures background Watch/notification actions have a fresh transport pool after suspension,
    /// resetting at most once per background suspension cycle (or after 20s idle) so consecutive
    /// Watch polls reuse warm HTTP/2 connections instead of paying TLS+H2 handshake latency every time.
    public func ensureBackgroundActionTransportReady(
        force: Bool = false,
        reason: String = "watch-background-action",
        idleResetInterval: TimeInterval = 20.0
    ) async {
        guard !isVerificationMode, isNetworkingSuspended else { return }
        let needsCycleReset = (lastResetBackgroundSuspensionCycleId != backgroundSuspensionCycleId)
        let idleElapsed = lastBackgroundActionPoolResetAt.map { Date().timeIntervalSince($0) } ?? .infinity
        if force || needsCycleReset || idleElapsed >= idleResetInterval {
            await resetTransportConnectionPoolsForBackgroundAction(reason: reason)
        }
    }

    /// Resumes connectivity cleanly when the screen unlocks or the app returns to `.active`:
    /// performs a single coalesced reconciliation pass (upgrading when a stronger caller arrives)
    /// without unconditionally tearing down healthy HTTP/2 pools.
    public func resumeNetworkingFromForeground(
        requireStrongVerify: Bool = false,
        trigger: LaunchResumeTrigger = .foregroundResume
    ) async {
        isAppInForegroundForPaging = true
        cancelPendingBackgroundSuspension()
        guard !isVerificationMode else { return }
        let requestedStrength = requireStrongVerify ? 2 : 1
        if let existingTask = foregroundResumeTask {
            let needsStrongUpgrade = requestedStrength > foregroundResumeStrength
            await existingTask.value
            if needsStrongUpgrade {
                await resumeNetworkingFromForeground(requireStrongVerify: true, trigger: trigger)
                return
            }
            if !isNetworkingSuspended,
               !isResettingTransportForForegroundResume,
               case .cascadeChat(let cid) = activeRoute,
               !cid.isEmpty,
               !isUnsentLocalNewConversation(cid),
               !hasActiveStepSync(for: cid),
               (isSyncingLatestSteps || (stepsByCascadeId[cid] ?? []).isEmpty) {
                syncStepsForCascade(
                    cid,
                    pollUntilIdle: true,
                    forceRefresh: (stepsByCascadeId[cid] ?? []).isEmpty,
                    showLatestSyncIndicator: isSyncingLatestSteps
                )
            }
            return
        }
        foregroundResumeStrength = requestedStrength
        let task = Task { @MainActor [weak self] in
            guard let self else { return }
            await self.performResumeNetworkingFromForeground(
                requireStrongVerify: requireStrongVerify,
                trigger: trigger
            )
        }
        foregroundResumeTask = task
        await task.value
        if foregroundResumeTask == task {
            foregroundResumeTask = nil
            foregroundResumeStrength = 0
        }
    }

    private func performResumeNetworkingFromForeground(
        requireStrongVerify: Bool = false,
        trigger: LaunchResumeTrigger = .foregroundResume
    ) async {
        defer {
            if !isAnyCloudSignInSheetPresented { recheckPendingApprovals() }
        }
        let wasSuspended = isNetworkingSuspended
        let backgroundElapsed = lastBackgroundedAt.map { Date().timeIntervalSince($0) } ?? .infinity
        lastBackgroundedAt = nil
        lastBackgroundActionPoolResetAt = nil
        isNetworkingSuspended = false
        if backgroundElapsed >= 15.0 {
            markAllStepCachesStaleForRevalidation()
        }
        let cacheState = (!summaries.isEmpty || !hosts.isEmpty) ? "hit" : "miss"
        let effectiveTrigger: LaunchResumeTrigger = (!wasSuspended && !requireStrongVerify && isLiveBackendConnected)
            ? .briefActive
            : trigger
        _ = launchResumeTimeline.beginSession(
            trigger: effectiveTrigger,
            connectGeneration: Int(hostSwitchGeneration),
            targetHostId: activeHost.instanceId,
            cacheState: cacheState
        )
        kmpEngine?.beginLaunchOrResumeSession(
            triggerLabel: effectiveTrigger.rawValue,
            targetHostId: activeHost.instanceId,
            cacheState: cacheState
        )
        if cacheState == "hit" {
            if let offset = launchResumeTimeline.markMilestone(LaunchResumeTimeline.stageFirstContent, targetHostId: activeHost.instanceId) {
                kmpEngine?.markLaunchResumeMilestone(
                    stage: LaunchResumeTimeline.stageFirstContent,
                    targetHostId: activeHost.instanceId,
                    platformRelativeOffsetMs: Int64(offset)
                )
            }
        }
        refreshJournal.record("foreground suspended=\(wasSuspended) \(refreshEvidence(selectedHostScope))")
        recordConnectionDiagnostic(code: "fg-resume", detail: "Resuming foreground networking (wasSuspended=\(wasSuspended))")
        startNetworkPathMonitoringIfNeeded()

        if isAnyCloudSignInSheetPresented {
            isSyncingLatestSteps = false
            return
        }

        // If user was actively viewing a conversation (or arrived via Dynamic Island / notification),
        // show an immediate syncing indicator while keeping cached content interactive and reusing
        // healthy connections (no unconditional pool flush merely because `wasSuspended` or viewing chat).
        var foregroundChatCascadeId: String? = nil
        if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
            if isUnsentLocalNewConversation(cid) {
                isLoadingSteps = false
                isSyncingLatestSteps = false
            } else {
                foregroundChatCascadeId = cid
                if (stepsByCascadeId[cid] ?? []).isEmpty {
                    isLoadingSteps = true
                }
                if hasPairedBackend && isDeviceNetworkReachable {
                    isSyncingLatestSteps = true
                }
            }
        }

        if wasSuspended && hasPairedBackend && isDeviceNetworkReachable {
            markRecoveryPreloadQuietWindow()
        }

        // Re-check `activeRoute` and any chat open deferred during foreground transition so tapping a
        // conversation never strands the screen empty.
        let deferredResetCid = pendingStepSyncAfterForegroundResetCascadeId
        pendingStepSyncAfterForegroundResetCascadeId = nil
        let resolvedForegroundChatCascadeId: String? = {
            if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty, !isUnsentLocalNewConversation(cid) {
                return cid
            }
            if let deferredResetCid, !deferredResetCid.isEmpty, !isUnsentLocalNewConversation(deferredResetCid) {
                return deferredResetCid
            }
            return foregroundChatCascadeId
        }()

        // Only resume step sync here when a live client is already active. When a full session restore
        // is needed, wait for restore to finish (below) so we don't fire a doomed sync only to cancel and
        // restart it immediately.
        let needsSessionRestore = hasPairedBackend
            && !isConnectingToBackend
            && (rpcClient == nil || (kmpEngine?.hasActiveBackendClient == false))
        if !needsSessionRestore && (rpcClient != nil || kmpEngine?.hasActiveBackendClient == true) {
            launchResumeTimeline.recordClientReady(origin: "reused", connectGeneration: Int(hostSwitchGeneration))
        }
        if let cid = resolvedForegroundChatCascadeId, !needsSessionRestore {
            let isEmpty = (stepsByCascadeId[cid] ?? []).isEmpty
            syncStepsForCascade(
                cid,
                pollUntilIdle: true,
                forceRefresh: isEmpty,
                showLatestSyncIndicator: isSyncingLatestSteps
            )
        }

        // Reassert the iOS choice before KMP resumes probes. The coordinator ignores equal scopes.
        if hasPairedBackend && !isVerificationMode { kmpEngine?.syncSelectedHostScope(selectedHostScope) }
        await kmpEngine?.onForeground()
        await hydratePersistedDeliveryState()
        refreshTrackedPullRequestStatuses(forceRefresh: false)
        if kmpEngine != nil && (hasPairedBackend || isLiveBackendConnected) {
            startKmpConnectionStateSubscriptionIfNeeded()
            startKmpSummarySubscriptionIfNeeded()
        }

        guard hasPairedBackend else {
            isSyncingLatestSteps = false
            return
        }
        guard !isConnectingToBackend else { return }

        if rpcClient == nil || (kmpEngine?.hasActiveBackendClient == false) {
            if activeHost.channel == .cloudRelay && isCloudReauthRequired {
                isSyncingLatestSteps = false
                return
            }
            _ = await restoreSavedBackendSession()
            if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty, !isUnsentLocalNewConversation(cid) {
                let isEmpty = (stepsByCascadeId[cid] ?? []).isEmpty
                syncStepsForCascade(
                    cid,
                    pollUntilIdle: true,
                    forceRefresh: isEmpty,
                    showLatestSyncIndicator: isSyncingLatestSteps
                )
            } else {
                isSyncingLatestSteps = false
            }
            return
        }

        guard isDeviceNetworkReachable else {
            connectionLifecyclePhase = .noNetwork
            connectionStatusText = "No Internet Connection"
            isSyncingLatestSteps = false
            return
        }

        reconnectAttemptCount = 0
        nextReconnectAt = nil
        let isBriefOnlineResume = !requireStrongVerify
            && backgroundElapsed < briefBackgroundResumeWindowSeconds
            && isLiveBackendConnected
            && activeHost.isOnline
            && isDeviceNetworkReachable

        // Brief active return (never suspended, healthy stream): reuse existing client & stream
        // without re-handshaking or refreshing all auxiliary resources.
        if isBriefOnlineResume && !wasSuspended && isSummaryStreamHealthy {
            let ageMs = Int(max(0, Date().timeIntervalSince(lastBackendActivityAt) * 1000.0))
            launchResumeTimeline.recordTargetVerified(
                source: "fresh_evidence",
                targetHostId: activeHost.instanceId,
                evidenceAgeMs: ageMs,
                connectedLatencySource: "fresh_evidence",
                connectGeneration: Int(hostSwitchGeneration)
            )
            launchResumeTimeline.recordOnlinePublished(
                connectedLatencySource: "fresh_evidence",
                targetHostId: activeHost.instanceId,
                connectGeneration: Int(hostSwitchGeneration)
            )
            return
        }

        let canUseFastStreamResume = kmpEngine != nil
            && !requireStrongVerify
            && !summaries.isEmpty
            && isLiveBackendConnected
            && activeHost.isOnline
            && selectedTab != .automations

        if wasSuspended && !isBriefOnlineResume && !canUseFastStreamResume {
            connectionLifecyclePhase = .connecting
        }
        if activeHost.channel == .cloudRelay && !isCloudReauthRequired {
            Task { [weak self] in
                await self?.triggerProactiveCloudSessionRenewalIfStale()
            }
        }

        // Start/preserve the live summary push stream BEFORE any heavy full-catalog sync so Home
        // receives incremental status/approval deltas in ~500ms instead of waiting ~5s behind
        // `GetAllCascadeTrajectories`.
        startSummarySubscriptionStream(preserveKmpStream: true)
        scheduleBoundedRunningApprovalCatchUp(reason: .foregroundRecovery)

        let admitAuxMetadata = !shouldShedAuxiliaryMetadata(
            forTarget: activeHost.instanceId,
            isScreenVisible: selectedTab == .automations
        )
        let shouldBackgroundSyncAutomations: Bool = {
            if selectedTab == .automations { return true }
            guard admitAuxMetadata else { return false }
            guard let lastSync = lastAutomationsSyncAt else { return true }
            return Date().timeIntervalSince(lastSync) >= 120.0
        }()
        let shouldSkipBriefFullSync = isBriefOnlineResume
            && !hasIncompleteSummarySync
            && selectedTab != .automations
            && Date().timeIntervalSince(lastFullSyncAt) < briefResumeSkipFullSyncSeconds
        if !shouldSkipBriefFullSync {
            if canUseFastStreamResume {
                // Live summary stream + KMP `onForeground()` are already active; reconcile the
                // full workspace/summary catalog off the blocking foreground path without stalling
                // Home or flashing "Syncing" for 5s.
                let capturedGen = hostSwitchGeneration
                Task { [weak self] in
                    guard let self, !self.isNetworkingSuspended, self.hostSwitchGeneration == capturedGen else { return }
                    await self.refreshWorkspacesAndSummaries(
                        forceFullSync: !isBriefOnlineResume,
                        includeAutomations: shouldBackgroundSyncAutomations,
                        verifyRelayEndToEnd: false
                    )
                }
            } else {
                await refreshWorkspacesAndSummaries(
                    forceFullSync: !isBriefOnlineResume,
                    includeAutomations: shouldBackgroundSyncAutomations,
                    verifyRelayEndToEnd: requireStrongVerify || wasSuspended || !isBriefOnlineResume
                )
            }
        }
        if userDisplayName == nil &&
            (activeHost.channel != .cloudRelay || isLiveBackendConnected || hasAnyOnlineLocalHost) {
            Task { [weak self] in
                await self?.refreshUserProfile()
            }
        }
        if admitAuxMetadata && !localPermissionSyncedFromHost &&
            (activeHost.channel != .cloudRelay || isLiveBackendConnected || hasAnyOnlineLocalHost) {
            Task { [weak self] in
                await self?.refreshPermissionSettings()
            }
        }

        if case .cascadeChat(let cid) = activeRoute,
           !cid.isEmpty,
           inFlightStepSyncCascadeId != cid {
            syncStepsForCascade(
                cid,
                pollUntilIdle: true,
                forceRefresh: false,
                bypassIdleCache: true,
                cancelInFlight: false,
                showLatestSyncIndicator: isSyncingLatestSteps
            )
        }
    }

    /// Immediately resets exponential backoff and attempts a fresh connection + sync.
    /// Used by `Reconnect Now`, pull-to-refresh, `NWPathMonitor` recovery, and chat retry buttons.
    public func reconnectNow(userInitiated: Bool = true, includeAutomations: Bool? = nil) async {
        guard !isVerificationMode else { return }
        if isNetworkingSuspended {
            isNetworkingSuspended = false
            startNetworkPathMonitoringIfNeeded()
        }
        guard hasPairedBackend else { return }

        if !userInitiated && (isConnectingToBackend
            || isAnyCloudSignInSheetPresented
            || (activeHost.channel == .cloudRelay && isCloudReauthRequired)) {
            return
        }

        if !userInitiated && !isDeviceNetworkReachable {
            connectionLifecyclePhase = .noNetwork
            connectionStatusText = "No Internet Connection"
            return
        }

        reconnectAttemptCount = 0
        consecutiveSyncFailures = 0
        nextReconnectAt = nil
        lastStreamReopenAttemptAt = .distantPast
        summaryPollingTask?.cancel()
        summaryPollingTask = nil
        let isOnlineRelayHandoff = !userInitiated
            && activeHost.channel == .cloudRelay
            && isLiveBackendConnected
            && activeHost.isOnline
        if userInitiated {
            connectionLifecyclePhase = .connecting
        }

        if rpcClient == nil || isCloudReauthRequired || (kmpEngine?.hasActiveBackendClient == false) {
            let ok = await restoreSavedBackendSession(isBackgroundRecovery: !userInitiated)
            if !ok && userInitiated && isCloudReauthRequired && !isVerificationMode {
                isPresentingCloudReauthSheet = true
            }
            return
        }

        let resetReason = userInitiated ? "user_reconnect" : "auto_reconnect"
        if userInitiated {
            kmpEngine?.notifyExplicitUserReconnect(hostId: activeHost.instanceId)
            adaptiveNetworkTracker.setTargetTemporarilyUnreachable(targetId: activeHost.instanceId, unreachable: false)
        }
        if userInitiated || !isOnlineRelayHandoff {
            await rpcClient?.resetTransportConnectionPool(reason: resetReason, force: userInitiated)
            await kmpEngine?.resetTransportConnectionPool(reason: resetReason, force: userInitiated)
        }

        await refreshWorkspacesAndSummaries(
            forceFullSync: true,
            includeAutomations: includeAutomations ?? (selectedTab == .automations),
            verifyRelayEndToEnd: !isOnlineRelayHandoff
        )
        startSummarySubscriptionStream()

        if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
            syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
        }
    }

    /// Public for the pairing scanner: before the first computer nothing else asks whether there is a network.
    public func startNetworkPathMonitoringIfNeeded() {
        guard !isVerificationMode, !isNetworkingSuspended else { return }
        networkMonitor.start { [weak self] status in
            Task { @MainActor [weak self] in
                self?.handleNetworkPathChange(status)
            }
        }
    }

    private static let noNetworkErrorText = "iPhone is offline. Waiting for Wi-Fi or cellular network..."

    internal func handleNetworkPathChange(_ status: NetworkReachabilityStatus) {
        let previous = lastNetworkStatus
        lastNetworkStatus = status
        isDeviceNetworkReachable = status.isSatisfied
        isNetworkExpensiveOrConstrained = status.isExpensiveOrConstrained
        if case let .satisfied(_, isExpensive, isConstrained) = status {
            isNetworkExpensive = isExpensive
            isNetworkConstrained = isConstrained
        } else {
            isNetworkExpensive = false
            isNetworkConstrained = false
        }

        guard !isVerificationMode, !isNetworkingSuspended, hasPairedBackend else { return }

        if !status.isSatisfied {
            // Device lost IP connectivity (e.g. elevator / Airplane Mode): stop all timers & streams (0 packets)
            lastSettledNetworkFingerprint = nil
            recordConnectionDiagnostic(code: "network-lost", detail: "Device network path unsatisfied")
            cancelAllSummaryStreams()
            kmpEngine?.stopSummaryStream()
            summaryPollingTask?.cancel()
            summaryPollingTask = nil
            stepPollingTask?.cancel()
            stepPollingTask = nil
            isLiveBackendConnected = false
            isCloudOnline = false
            lastPingLatencyMs = nil
            nextReconnectAt = nil
            isRetryingAfterLostNetwork = false
            connectionLifecyclePhase = .noNetwork
            connectionStatusText = "No Internet Connection"
            connectionErrorText = Self.noNetworkErrorText
            return
        }

        // Network transitioned from unsatisfied -> satisfied, OR switched interfaces (Wi-Fi <-> 5G)
        let recoveredFromNoNetwork = (previous == .unsatisfied)
        if previous == nil, let initialFp = status.interfaceFingerprint {
            lastSettledNetworkFingerprint = initialFp
        }
        let interfaceSwitched: Bool = {
            guard let prevFp = previous?.interfaceFingerprint,
                  let nextFp = status.interfaceFingerprint else {
                return false
            }
            return prevFp != nextFp
        }()

        // The phone has a network again, whether the computer answers or not.
        if connectionErrorText == Self.noNetworkErrorText { connectionErrorText = nil }

        if recoveredFromNoNetwork || interfaceSwitched {
            recordConnectionDiagnostic(
                code: recoveredFromNoNetwork ? "network-recovered" : "network-handoff",
                detail: "Path \(status.interfaceFingerprint ?? "unknown") (expensive=\(status.isExpensiveOrConstrained))"
            )
            cancelPendingTargetRecheck()
            let settleSeconds = (interfaceSwitched && !recoveredFromNoNetwork) ? networkHandoffSettleSeconds : 0.0
            if recoveredFromNoNetwork || settleSeconds <= 0 {
                lastSettledNetworkFingerprint = status.interfaceFingerprint
                cancelAllSummaryStreams()
            }
            networkPathReconnectTask?.cancel()
            isRetryingAfterLostNetwork = isRetryingAfterLostNetwork || recoveredFromNoNetwork
            networkPathReconnectTask = Task { [weak self] in
                defer {
                    // Whoever cancelled this has already said what comes next.
                    if !Task.isCancelled {
                        self?.networkPathReconnectTask = nil
                        self?.isRetryingAfterLostNetwork = false
                    }
                }
                if settleSeconds > 0 {
                    do {
                        try await Task.sleep(nanoseconds: UInt64(settleSeconds * 1_000_000_000))
                    } catch {
                        return
                    }
                }
                guard let self, !Task.isCancelled, !self.isNetworkingSuspended, self.isDeviceNetworkReachable else { return }
                if settleSeconds > 0 {
                    let currentFp = self.lastNetworkStatus?.interfaceFingerprint
                    if let settledFp = self.lastSettledNetworkFingerprint, currentFp == settledFp {
                        self.recordConnectionDiagnostic(
                            code: "network-handoff-absorbed",
                            detail: "Transient interface bounce settled back to \(settledFp)"
                        )
                        return
                    }
                    self.lastSettledNetworkFingerprint = currentFp
                    self.cancelAllSummaryStreams()
                }
                await self.reconnectNow(userInitiated: false)
                self.retryProcessOnlyInitialBackfillAfterNetworkRecoveryIfNeeded()
            }
        }
    }

    internal func applyOfflinePairedSession(
        host: RemoteHostInstance,
        client: AntigravityRPCClient,
        errorText: String,
        statusText: String,
        isBackgroundRecovery: Bool = false
    ) async {
        if isBackgroundRecovery && hasPairedBackend && !isLiveBackendConnected && !isCloudReauthRequired {
            // Preserve the active offline backoff loop, attempt count, and calm offline UI state
            // without resetting backoff to 2s or flashing Settings/Plugins.
            if rpcClient == nil {
                rpcClient = client
            }
            startKmpConnectionStateSubscriptionIfNeeded()
            return
        }
        let wasRemoved = removedRelayHosts[host.instanceId] != nil
        // Removed while this connection was being made: keep the computer that took its place.
        var offlineHost = wasRemoved ? activeHost : host
        offlineHost.isOnline = false
        activeHost = offlineHost
        if let existingIdx = hosts.firstIndex(where: { $0.instanceId == offlineHost.instanceId }) {
            hosts[existingIdx] = offlineHost
        } else if !wasRemoved {
            hosts.insert(offlineHost, at: 0)
        }

        let wasInESDDDemoState = !hasPairedBackend
        isOptimisticInitialPairing = false
        isLoadingSteps = false
        isSyncingLatestSteps = false
        hasPairedBackend = true
        isLiveBackendConnected = false
        isCloudOnline = false
        lastPingLatencyMs = nil
        rpcClient = client
        reconnectAttemptCount = 0
        connectionErrorText = errorText
        connectionStatusText = statusText
        pendingOutboxCount = await projectionStore.loadPendingOutbox().count

        if isNetworkingSuspended {
            connectionLifecyclePhase = .suspended
        } else if !isDeviceNetworkReachable {
            connectionLifecyclePhase = .noNetwork
        } else {
            let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                attempt: 0,
                isLowPowerMode: isLowPowerModeEnabled
            )
            connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
        }

        if wasInESDDDemoState || (summaries.isEmpty && projects.isEmpty) {
            let shards = await projectionStore.loadAllHostProjections()
            let savedKnownHosts = await projectionStore.loadKnownHosts()
            for savedHost in savedKnownHosts where savedHost.instanceId != "unpaired" && !savedHost.instanceId.isEmpty {
                if !hosts.contains(where: { $0.instanceId == savedHost.instanceId }) {
                    var offlinePeer = savedHost
                    offlinePeer.isOnline = false
                    hosts.append(offlinePeer)
                }
            }
            if availableRelayInstances.isEmpty {
                let relayHosts = hosts.filter { $0.channel == .cloudRelay && $0.instanceId != "unpaired" }
                if !relayHosts.isEmpty {
                    availableRelayInstances = relayHosts.map { h in
                        RelayInstanceInfo(uuid: h.instanceId, name: h.hostname, version: h.version, status: .disconnected)
                    }
                }
            }

            var cachedProjects: [ProjectWorkspace] = []
            var cachedCloudProjects: [ProjectWorkspace] = []
            for shard in shards {
                for proj in shard.projects where !Self.esddFixtureProjectIds.contains(proj.id) {
                    var copy = proj
                    if copy.runtime != .cloud && copy.originInstanceUuid == nil {
                        copy.originInstanceUuid = shard.instanceId ?? offlineHost.instanceId
                        if copy.hostName.isEmpty || copy.hostName == "MacBook Pro" || copy.hostName == "Desktop" {
                            copy.hostName = shard.hostname.isEmpty ? offlineHost.hostname : shard.hostname
                        }
                    }
                    cachedProjects.append(copy)
                    if copy.runtime == .cloud && !copy.isNoProject {
                        cachedCloudProjects.append(copy)
                    }
                }
            }
            var knownCloudProjectIds = Set<String>()
            for cp in cachedCloudProjects {
                if !cp.id.isEmpty { knownCloudProjectIds.insert(cp.id.lowercased()) }
                if let cpid = cp.cloudProjectId, !cpid.isEmpty { knownCloudProjectIds.insert(cpid.lowercased()) }
            }
            var cachedSummariesById: [String: CascadeSummary] = [:]
            for shard in shards {
                for s in shard.summaries where !Self.esddFixtureCascadeIds.contains(s.cascadeId)
                    && !Self.isUnsentPersistedLocalDraft(s) {
                    var copy = shard.isCloud
                        ? s
                        : Self.healCachedLocalShardSummary(s, knownCloudProjectIds: knownCloudProjectIds)
                    if !copy.isCloud && copy.originInstanceUuid == nil {
                        copy.originInstanceUuid = shard.instanceId ?? offlineHost.instanceId
                        copy.originHostName = copy.originHostName ?? (shard.hostname.isEmpty ? offlineHost.hostname : shard.hostname)
                    }
                    if let existing = cachedSummariesById[copy.cascadeId] {
                        if copy.updatedAt > existing.updatedAt || copy.stepCount > existing.stepCount {
                            cachedSummariesById[copy.cascadeId] = copy
                        }
                    } else {
                        cachedSummariesById[copy.cascadeId] = copy
                    }
                }
            }

            var hydratedSummaries = cachedSummariesById.values.sorted { lhs, rhs in
                if lhs.updatedAt != rhs.updatedAt { return lhs.updatedAt > rhs.updatedAt }
                return lhs.cascadeId < rhs.cascadeId
            }
            if !cachedProjects.isEmpty || !hydratedSummaries.isEmpty {
                projects = Self.reconcileLiveProjects(
                    workspaces: [],
                    summaries: &hydratedSummaries,
                    existingProjects: cachedProjects,
                    hostName: offlineHost.hostname,
                    cloudProjects: cachedCloudProjects
                )
                summaries = hydratedSummaries
            } else {
                projects = []
                summaries = []
            }
            workspaces = []
            if wasInESDDDemoState {
                stepsByCascadeId = [:]
            }
            automations = (await projectionStore.loadAutomations()).filter {
                !Self.esddFixtureAutomationIds.contains($0.id)
            }
            if let savedScope = loadPersistedSelectedHostScope() {
                selectedHostScope = savedScope
                reconcileSelectedHostScopeWithHosts()
            }
            if wasInESDDDemoState || selectedProjectId.isEmpty {
                selectedProjectId = ""
                selectedWorkspaceUri = ""
                selectedProjectIsFallback = true
            }
            reconcileSelectedProjectForCurrentHostScope()
            activeCascadeId = summaries.first?.cascadeId ?? ""
        } else if let savedScope = loadPersistedSelectedHostScope() {
            selectedHostScope = savedScope
            reconcileSelectedHostScopeWithHosts()
            reconcileSelectedProjectForCurrentHostScope()
        }

        if offlineHost.channel == .cloudRelay {
            let offlineRelayInstances: [RelayInstanceInfo] = {
                if !availableRelayInstances.isEmpty {
                    return availableRelayInstances.map { $0.withStatus(.disconnected) }
                }
                return hosts
                    .filter { $0.channel == .cloudRelay && $0.instanceId != "unpaired" }
                    .map { RelayInstanceInfo(uuid: $0.instanceId, name: $0.hostname, version: $0.version, status: .disconnected) }
            }()
            let cachedCloudIds = summaries.filter(\.isCloud).map(\.cascadeId)
            await client.seedRelayState(
                resolvedInstanceUuid: offlineHost.instanceId,
                authUser: activeAuthUser,
                relayApiKey: nil,
                relayInstances: offlineRelayInstances,
                cloudConversationIds: cachedCloudIds
            )
        }

        startKmpConnectionStateSubscriptionIfNeeded()
        startSummarySubscriptionStream()
    }

    // Matches KMP HttpError.isDiscoveryFailure. List discovery has no target RPC evidence.
    internal static func isRelayDiscoveryFailure(_ error: Error) -> Bool {
        guard case let AntigravityRPCError.httpError(code, body) = error else { return false }
        return (code == -1 || code == 408 || (500...599).contains(code)) && body.hasPrefix("ListInstances ")
    }

    // Matches KMP HttpError.isPhonePathFailure and isLocalCircuitOpen: neither one heard from the Desktop host.
    internal static func isFailureWithoutHostEvidence(_ error: Error) -> Bool {
        guard case let AntigravityRPCError.httpError(code, body) = error else { return false }
        return (code == 504 && body.contains("no answer on the phone network path"))
            || (code == 503 && body.hasPrefix("CIRCUIT_OPEN:"))
    }

    internal static func isBackendOfflineError(_ error: Error) -> Bool {
        if isRelayDiscoveryFailure(error) || isFailureWithoutHostEvidence(error) { return false }
        if error is CancellationError {
            return false
        }
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            return true
        }
        if let rpcErr = error as? AntigravityRPCError {
            switch rpcErr {
            case .unauthorized, .invalidEndpoint:
                return true
            case .httpError(let statusCode, _):
                return statusCode == -1 || statusCode == 502 || statusCode == 503 || statusCode == 504
            case .decodingError, .interactionRejected, .interactionRejectedDetail:
                return false
            }
        }
        if error is URLError {
            return true
        }
        let nsErr = error as NSError
        if nsErr.domain == NSURLErrorDomain || nsErr.domain == NSPOSIXErrorDomain {
            return true
        }
        return false
    }

    /// Stricter outbox-queuing policy for non-idempotent `StartCascade` failures before the server
    /// returns a `cascadeId`. Ambiguous online transport/gateway drops (`502`, `504`,
    /// `URLError.networkConnectionLost`, timeouts) may already have created an empty
    /// `Untitled Conversation` on Desktop, so never silently auto-retry them 4x in the background;
    /// reserve auto-retry strictly for confirmed pre-execution rejections (device offline,
    /// `INSTANCE_NOT_REGISTERED`, or explicit HTTP `503`).
    private static func isAmbiguousMidFlightTunnelDrop(_ error: Error) -> Bool {
        if case let AntigravityRPCError.httpError(_, body) = error {
            return body.localizedCaseInsensitiveContains("tunnel session closed")
        }
        return false
    }

    internal static func shouldQueueOptimisticDraftStartFailureInOutbox(
        _ error: Error,
        isDeviceNetworkReachable: Bool
    ) -> Bool {
        if error is CancellationError {
            return false
        }
        if !isDeviceNetworkReachable {
            return true
        }
        if Self.isAmbiguousMidFlightTunnelDrop(error) {
            return false
        }
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            return true
        }
        if case let AntigravityRPCError.httpError(statusCode, _) = error {
            return statusCode == 503 || OutboxWaitPolicy.isNotSent(error)
        }
        return false
    }

    /// Distinguishes genuine offline / host-unregistered transport drops (which should queue in Durable Outbox)
    /// from online request timeouts (`URLError.timedOut` / `408` / `504 timed out`), `413` oversized payloads,
    /// mid-flight `"tunnel session closed"` drops, and `401/403` auth failures (which must surface an immediate
    /// error banner + one-tap Retry CTA instead of silently auto-retrying duplicates).
    internal static func shouldQueueSendFailureInOutbox(
        _ error: Error,
        isDeviceNetworkReachable: Bool
    ) -> Bool {
        if error is CancellationError {
            return false
        }
        if !isDeviceNetworkReachable {
            return true
        }
        if Self.isAmbiguousMidFlightTunnelDrop(error) {
            return false
        }
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            return true
        }
        if let rpcErr = error as? AntigravityRPCError {
            switch rpcErr {
            case .unauthorized, .invalidEndpoint, .decodingError, .interactionRejected, .interactionRejectedDetail:
                return false
            case .httpError(let statusCode, let body):
                if statusCode == 408 || statusCode == 413 {
                    return false
                }
                if statusCode == 504 && Self.isOnlineRequestTimeoutMessage(body) {
                    return false
                }
                return statusCode == -1 || statusCode == 502 || statusCode == 503 || statusCode == 504
            }
        }
        if let urlErr = error as? URLError {
            switch urlErr.code {
            case .timedOut, .cancelled, .badURL, .unsupportedURL:
                return false
            default:
                return true
            }
        }
        let nsErr = error as NSError
        if nsErr.domain == NSURLErrorDomain {
            return nsErr.code != NSURLErrorTimedOut && nsErr.code != NSURLErrorCancelled
        }
        if nsErr.domain == NSPOSIXErrorDomain {
            return true
        }
        return false
    }

    private static func isOnlineRequestTimeoutMessage(_ raw: String) -> Bool {
        let lower = raw.lowercased()
        if lower.contains("connect timed out") || lower.contains("connection timed out") {
            return false
        }
        return lower.contains("antigravity cloud timed out")
            || lower.contains("the request timed out")
            || lower.contains("request timeout")
            || lower.contains("deadline exceeded")
            || lower.contains("timed out")
            || lower.contains("timeout")
    }

    // MARK: - Stale-Sync Running Copy, Network Quality Bridge & Fallback Classification

    nonisolated public static let staleSyncRunningCopyEn = "Last synced while running"
    nonisolated public static let staleSyncRunningCopyZh = "上次同步时任务正在运行"

    /// Formats a conversation summary subtitle with stale-sync awareness:
    /// when the owning host is offline/disconnected and the cached summary was `.inProgress`/`.pending`,
    /// displays `"Last synced while running"` (or `"上次同步时任务正在运行"` when `preferChinese` is true)
    /// and never asserts that the task is still running right now.
    nonisolated public static func formatStaleRunningStatusSubtitle(
        for summary: CascadeSummary,
        isHostOnline: Bool,
        preferChinese: Bool = false
    ) -> String {
        let wasRunning = summary.status == .inProgress
            || summary.status == .pending
            || summary.statusSubtitle.localizedCaseInsensitiveContains("Running")
            || summary.statusSubtitle == staleSyncRunningCopyEn
            || summary.statusSubtitle == staleSyncRunningCopyZh
        if !isHostOnline && wasRunning {
            return preferChinese ? staleSyncRunningCopyZh : staleSyncRunningCopyEn
        }
        return summary.statusSubtitle
    }

    /// Demotes cached `.inProgress`/`.pending` summaries belonging to an offline/disconnected host
    /// to `.unspecified` with honest `"Last synced while running"` copy. Home keeps their rows.
    public func applyHostOfflineStaleRunningCopy(
        instanceUuid: String? = nil,
        hostname: String? = nil,
        preferChinese: Bool = false
    ) {
        let cleanId = instanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let cleanName = hostname?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let targetAllLocal = cleanId.isEmpty && cleanName.isEmpty
        var changed = false
        var updated = summaries
        for idx in updated.indices {
            let s = updated[idx]
            if s.isCloud && !targetAllLocal { continue }
            if !targetAllLocal {
                let idMatch = !cleanId.isEmpty && s.originInstanceUuid == cleanId
                let nameMatch = !cleanName.isEmpty && s.originHostName == cleanName
                let untaggedMatch = (s.originInstanceUuid?.isEmpty ?? true) && (cleanId == activeHost.instanceId || cleanName == activeHost.hostname)
                guard idMatch || nameMatch || untaggedMatch else { continue }
            }
            if s.status == .inProgress
                || s.isBackgroundWorking
                || s.hasRunningSubagents
                || s.notFullyIdle
                || s.backgroundTaskCount > 0 {
                if s.status == .inProgress {
                    updated[idx].status = .unspecified
                }
                updated[idx].notFullyIdle = false
                updated[idx].hasActivity = false
                updated[idx].hasRunningSubagents = false
                updated[idx].backgroundTaskCount = 0
                updated[idx].wasRunningWhenHostWasLost = s.isEffectivelyRunning && !updated[idx].isEffectivelyRunning
                if s.status != .pending {
                    updated[idx].statusSubtitle = Self.formatStaleRunningStatusSubtitle(
                        for: s,
                        isHostOnline: false,
                        preferChinese: preferChinese
                    )
                }
                changed = true
            }
        }
        if changed {
            summaries = updated
        }
    }

    /// Strict guard distinguishing `EMPTY_DATA` vs `TEMPORARY_FAILURE` vs `CAPABILITY_UNSUPPORTED`.
    /// ONLY `.capabilityUnsupported` permits falling back to a duplicate Swift RPC when KMP is attached.
    nonisolated public static func classifyKmpFallbackReason(
        hasKmpEngine: Bool,
        kmpSupportsCapability: Bool,
        kmpHasActiveClient: Bool,
        returnedEmptyOrNil: Bool,
        error: Error? = nil
    ) -> KmpRpcFallbackReason {
        guard hasKmpEngine && kmpSupportsCapability else {
            return .capabilityUnsupported
        }
        if let error {
            if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
                return .capabilityUnsupported
            }
            return .temporaryFailure
        }
        if returnedEmptyOrNil {
            return kmpHasActiveClient ? .emptyData : .temporaryFailure
        }
        return .emptyData
    }

    /// Evaluates per-target network quality budget on iOS using real KMP/Swift samples and per-host
    /// circuit state (`CIRCUIT_OPEN` -> `.temporarilyUnreachable` cache-only until half-open probe succeeds).
    public func currentNetworkBudget(
        forTarget targetHostId: String?,
        now: TimeInterval? = nil
    ) -> NetworkQualityBudget {
        let cleanTarget = targetHostId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedTarget = (cleanTarget?.isEmpty == false) ? cleanTarget : activeLocalOriginInstanceUuid
        let isCircuitOpen = kmpEngine?.hostCircuitStateLabel(hostId: resolvedTarget) == "circuit-open"
        let expensive = isNetworkExpensive || (isNetworkExpensiveOrConstrained && !isNetworkConstrained)
        return adaptiveNetworkTracker.classifyForTarget(
            targetId: resolvedTarget,
            isReachable: isDeviceNetworkReachable && !isNetworkingSuspended,
            isExpensiveOrCellular: expensive,
            isConstrainedLowData: isNetworkConstrained,
            isCircuitOpen: isCircuitOpen,
            now: now,
            isLowPowerMode: isLowPowerModeEnabled,
            isCloudRelay: activeHost.channel == .cloudRelay
        )
    }

    /// Bridges live KMP network quality telemetry (control RTT, TTFB, timeout rate, tunnel health,
    /// circuit state) into Swift's `adaptiveNetworkTracker` so iOS and Android make identical decisions.
    @discardableResult
    public func syncAdaptiveNetworkQualityFromKmp(
        targetHostId: String? = nil
    ) async -> KmpNetworkQualitySnapshot? {
        let cleanTarget = targetHostId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedTarget = (cleanTarget?.isEmpty == false) ? cleanTarget : activeLocalOriginInstanceUuid
        if let engine = kmpEngine,
           let snapshot = await engine.currentNetworkQualitySnapshot(targetHostId: resolvedTarget) {
            adaptiveNetworkTracker.applyLiveKmpTelemetry(
                targetId: resolvedTarget,
                controlEwmaRttMs: snapshot.controlEwmaRttMs,
                controlRttSampleCount: snapshot.controlRttSampleCount,
                ttfbEwmaMs: snapshot.ttfbEwmaMs,
                throughputBytesPerSec: snapshot.throughputBytesPerSec,
                timeoutRate: snapshot.timeoutRate,
                isTunnelDegraded: snapshot.isTunnelDegraded,
                isCircuitOpen: snapshot.isCircuitOpen
            )
            return snapshot
        }
        if let client = rpcClient {
            if let ewmaSec = await client.currentEwmaRttSeconds(), ewmaSec > 0 {
                adaptiveNetworkTracker.recordControlRttSample(
                    rttMs: ewmaSec * 1_000.0,
                    targetId: resolvedTarget
                )
            }
            if await client.isMetadataSheddingActive() {
                adaptiveNetworkTracker.recordTunnelDegraded(targetId: resolvedTarget)
            }
        }
        return nil
    }

    internal func recordSwiftTransportLatencySample(latencyMs: Int, targetHostId: String? = nil) {
        guard latencyMs > 0 else { return }
        let cleanTarget = targetHostId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedTarget = (cleanTarget?.isEmpty == false) ? cleanTarget : activeLocalOriginInstanceUuid
        adaptiveNetworkTracker.recordControlRttSample(
            rttMs: Double(latencyMs),
            targetId: resolvedTarget
        )
    }

    internal func recordSwiftTransportFailureSample(error: Error, targetHostId: String? = nil) {
        let cleanTarget = targetHostId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedTarget = (cleanTarget?.isEmpty == false) ? cleanTarget : activeLocalOriginInstanceUuid
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            adaptiveNetworkTracker.recordTunnelDegraded(targetId: resolvedTarget)
            adaptiveNetworkTracker.recordRequestOutcome(timedOut: true, targetId: resolvedTarget)
            return
        }
        if let rpcErr = error as? AntigravityRPCError,
           case .httpError(let code, _) = rpcErr,
           code == 502 || code == 503 || code == 504 || code == 408 {
            adaptiveNetworkTracker.recordRequestOutcome(timedOut: true, targetId: resolvedTarget)
            if code == 503 {
                adaptiveNetworkTracker.recordTunnelDegraded(targetId: resolvedTarget)
            }
            return
        }
        if let urlErr = error as? URLError, urlErr.code == .timedOut {
            adaptiveNetworkTracker.recordRequestOutcome(timedOut: true, targetId: resolvedTarget)
        }
    }

    /// Sheds non-essential auxiliary metadata RPCs (`GetRepoInfos`, `ReadProject`, `ListProjects`,
    /// models, quota, config, automations) when screen is hidden, host circuit is `SHEDDING`/`CIRCUIT_OPEN`/
    /// `HALF_OPEN`, or device/transport is under pressure.
    public func shouldShedAuxiliaryMetadata(
        forTarget targetHostId: String? = nil,
        isScreenVisible: Bool = true
    ) -> Bool {
        if !isScreenVisible { return true }
        if isNetworkingSuspended || !isDeviceNetworkReachable { return true }
        if isMemoryUnderPressure || isThermalThrottled || isLowPowerModeEnabled { return true }
        let cleanTarget = targetHostId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedTarget = (cleanTarget?.isEmpty == false) ? cleanTarget : activeLocalOriginInstanceUuid
        if let engine = kmpEngine,
           !engine.shouldAdmitRequest(hostId: resolvedTarget, isInteractiveOrEssential: false) {
            return true
        }
        let budget = currentNetworkBudget(forTarget: resolvedTarget)
        if budget.tier == .temporarilyUnreachable || budget.tier == .veryWeak {
            return true
        }
        return false
    }

    /// Marks a specific local Desktop host offline (without clobbering other healthy peer hosts) and
    /// transitions `activeHost` / `isLiveBackendConnected` offline when that host is currently active.
    internal func markLocalHostOffline(
        instanceUuid: String?,
        hostname: String? = nil,
        error: Error,
        operationStartedAt: Date? = nil,
        expectedGeneration: UInt64? = nil
    ) {
        guard hasPairedBackend || isLiveBackendConnected else { return }
        let isAuthError: Bool = {
            if case AntigravityRPCError.unauthorized = error { return true }
            return false
        }()
        if !isAuthError, let expectedGeneration, expectedGeneration != hostSwitchGeneration {
            recordConnectionDiagnostic(
                code: "stale-offline-rejected",
                detail: "Ignored stale markLocalHostOffline from superseded generation \(expectedGeneration)"
            )
            return
        }
        let trimmedUuid = instanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let trimmedName = hostname?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let effectiveHostId = trimmedUuid.isEmpty ? activeHost.instanceId : trimmedUuid
        let effectiveHostName = trimmedName.isEmpty ? activeHost.hostname : trimmedName
        if shouldRejectStaleOfflineTransition(
            hostId: effectiveHostId,
            hostname: effectiveHostName,
            operationStartedAt: operationStartedAt,
            isAuthError: isAuthError
        ) {
            recordConnectionDiagnostic(
                code: "stale-offline-rejected",
                detail: "Ignored stale markLocalHostOffline for \(effectiveHostName) started before newer online confirmation"
            )
            return
        }
        let targetMatchesActive = (trimmedUuid.isEmpty && trimmedName.isEmpty)
            || (!trimmedUuid.isEmpty && activeHost.instanceId == trimmedUuid)
            || (trimmedUuid.isEmpty && !trimmedName.isEmpty && activeHost.hostname == trimmedName)

        if !effectiveHostId.isEmpty && effectiveHostId != "unpaired" {
            adaptiveNetworkTracker.setTargetTemporarilyUnreachable(targetId: effectiveHostId, unreachable: true)
        }
        applyHostOfflineStaleRunningCopy(
            instanceUuid: effectiveHostId,
            hostname: effectiveHostName
        )

        if !trimmedUuid.isEmpty || !trimmedName.isEmpty {
            for idx in hosts.indices {
                if (!trimmedUuid.isEmpty && hosts[idx].instanceId == trimmedUuid)
                    || (trimmedUuid.isEmpty && !trimmedName.isEmpty && hosts[idx].hostname == trimmedName) {
                    hosts[idx].isOnline = false
                }
            }
            availableRelayInstances = availableRelayInstances.map { inst in
                let matched = (!trimmedUuid.isEmpty && inst.uuid == trimmedUuid)
                    || (trimmedUuid.isEmpty && !trimmedName.isEmpty && inst.name == trimmedName)
                return matched ? inst.withStatus(.disconnected) : inst
            }
        }

        if targetMatchesActive {
            let hasOtherOnlinePeers = hosts.contains(where: { $0.instanceId != activeHost.instanceId && $0.isOnline })
                || availableRelayInstances.contains(where: { $0.uuid != activeHost.instanceId && $0.status.isReachable })
            markBackendOffline(
                error: error,
                preservePeerOnlineStates: hasOtherOnlinePeers || activeHost.channel == .cloudRelay,
                preserveCloudOnline: activeHost.channel == .cloudRelay && isCloudOnline,
                operationStartedAt: operationStartedAt,
                expectedGeneration: expectedGeneration
            )
        }
    }

    internal func markBackendOffline(
        error: Error,
        preservePeerOnlineStates: Bool = false,
        preserveCloudOnline: Bool = false,
        operationStartedAt: Date? = nil,
        expectedGeneration: UInt64? = nil
    ) {
        guard hasPairedBackend || isLiveBackendConnected else { return }
        let isAuthError: Bool = {
            if case AntigravityRPCError.unauthorized = error { return true }
            return false
        }()
        if !isAuthError, let expectedGeneration, expectedGeneration != hostSwitchGeneration {
            recordConnectionDiagnostic(
                code: "stale-offline-rejected",
                detail: "Ignored stale markBackendOffline from superseded generation \(expectedGeneration)"
            )
            return
        }
        if shouldRejectStaleOfflineTransition(
            hostId: activeHost.instanceId,
            hostname: activeHost.hostname,
            operationStartedAt: operationStartedAt,
            isAuthError: isAuthError
        ) {
            recordConnectionDiagnostic(
                code: "stale-offline-rejected",
                detail: "Ignored stale markBackendOffline for \(activeHost.hostname) started before newer online confirmation"
            )
            return
        }
        // Single-host isolation: never let a single-host unregistered/timeout error wipe healthy peers.
        let isChannelWideOffline: Bool = {
            if isAuthError || !isDeviceNetworkReachable { return true }
            if case let AntigravityRPCError.httpError(code, body) = error,
               code == 503 && body.localizedCaseInsensitiveContains("no reachable") {
                return true
            }
            return false
        }()
        let hasOtherOnlinePeers = hosts.contains(where: { $0.instanceId != activeHost.instanceId && $0.isOnline })
            || availableRelayInstances.contains(where: { $0.uuid != activeHost.instanceId && $0.status.isReachable })
        let effectivePreservePeers = preservePeerOnlineStates
            || (!isChannelWideOffline && (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) || hasOtherOnlinePeers))

        cancelAllSummaryStreams()
        isLiveBackendConnected = false

        if isAuthError && activeHost.channel == .cloudRelay {
            isCloudReauthRequired = true
            shouldClearCookiesOnNextCloudReauth = false
        }
        signInRefusedHostId = isAuthError && activeHost.channel != .cloudRelay ? activeHost.instanceId : nil
        let nextCloudOnline = preserveCloudOnline
            && isDeviceNetworkReachable
            && !isAuthError
            && activeHost.channel == .cloudRelay
            && isCloudOnline
            && !isCloudReauthRequired
        isCloudOnline = nextCloudOnline
        if !nextCloudOnline {
            lastPingLatencyMs = nil
        }

        var updatedHost = activeHost
        updatedHost.isOnline = false
        activeHost = updatedHost
        if !updatedHost.instanceId.isEmpty && updatedHost.instanceId != "unpaired" {
            adaptiveNetworkTracker.setTargetTemporarilyUnreachable(targetId: updatedHost.instanceId, unreachable: true)
        }
        applyHostOfflineStaleRunningCopy(
            instanceUuid: effectivePreservePeers ? updatedHost.instanceId : nil,
            hostname: effectivePreservePeers ? updatedHost.hostname : nil
        )
        if let idx = hosts.firstIndex(where: { $0.instanceId == updatedHost.instanceId }) {
            hosts[idx] = updatedHost
        }
        if !effectivePreservePeers && (updatedHost.channel == .cloudRelay || !isDeviceNetworkReachable) {
            for idx in hosts.indices where hosts[idx].channel == updatedHost.channel || !isDeviceNetworkReachable {
                hosts[idx].isOnline = false
            }
            availableRelayInstances = availableRelayInstances.map { inst in
                RelayInstanceInfo(
                    uuid: inst.uuid,
                    name: inst.name,
                    version: inst.version,
                    supportsChunking: inst.supportsChunking,
                    status: .disconnected,
                    updatedAt: inst.updatedAt
                )
            }
        }

        let isLocalHostScope: Bool = {
            if case .localHost = selectedHostScope { return true }
            return false
        }()
        if nextCloudOnline && !isLocalHostScope {
            connectionErrorText = nil
            connectionStatusText = "Cloud Online · Local hosts offline"
        } else if isAuthError && updatedHost.channel == .cloudRelay {
            connectionErrorText = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            connectionStatusText = "Google Sign-In Expired"
        } else {
            connectionErrorText = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            connectionStatusText = "Offline · \(updatedHost.hostname)"
        }

        if isNetworkingSuspended {
            connectionLifecyclePhase = .suspended
        } else if !isDeviceNetworkReachable {
            connectionLifecyclePhase = .noNetwork
        } else {
            let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                attempt: reconnectAttemptCount,
                isLowPowerMode: isLowPowerModeEnabled
            )
            connectionLifecyclePhase = .offlineBackoff(attempt: reconnectAttemptCount, nextRetrySeconds: nextDelay)
            ensureOfflineRecoveryLoopRunning()
        }
    }

    internal func markBackendReconnected(forceReconnectedActions: Bool = false) {
        recheckPendingApprovals()
        let wasOffline = forceReconnectedActions || !isLiveBackendConnected || !activeHost.isOnline
        consecutiveSyncFailures = 0
        reconnectAttemptCount = 0
        nextReconnectAt = nil
        lastBackendActivityAt = Date()
        isDeviceNetworkReachable = true
        hasPairedBackend = true
        isLiveBackendConnected = true
        isCloudOnline = true
        isCloudReauthRequired = false
        signInRefusedHostId = nil
        isAutomationsAuthExpired = false
        shouldClearCookiesOnNextCloudReauth = false
        connectionErrorText = nil

        var updatedHost = activeHost
        updatedHost.isOnline = true
        activeHost = updatedHost
        recordConfirmedHostOnline(updatedHost.instanceId)
        recordConfirmedHostOnline(updatedHost.hostname)
        if !updatedHost.instanceId.isEmpty && updatedHost.instanceId != "unpaired" {
            adaptiveNetworkTracker.setTargetTemporarilyUnreachable(targetId: updatedHost.instanceId, unreachable: false)
        }
        automationsErrorText = nil
        if !repoBranchFailureByKey.isEmpty {
            repoBranchFailureByKey.removeAll()
        }
        setModelCatalogFailure(nil)
        if lastFailedSendByCascadeId[activeCascadeId] == nil {
            stepLoadErrorText = nil
        }
        if let idx = hosts.firstIndex(where: { $0.instanceId == updatedHost.instanceId }) {
            hosts[idx] = updatedHost
        }
        if updatedHost.channel == .cloudRelay && !availableRelayInstances.isEmpty {
            availableRelayInstances = availableRelayInstances.map { inst in
                if inst.uuid == updatedHost.instanceId && !inst.status.isReachable {
                    return inst.withStatus(.connected)
                }
                return inst
            }
        }
        connectionStatusText = "Connected · \(updatedHost.hostname)"
        connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle

        if wasOffline && !isNetworkingSuspended {
            lastStreamReopenAttemptAt = .distantPast
            settledEmptyTitleCascadeIds.removeAll()
            preloadAttemptedAtByCascadeId.removeAll()
        unreadablePreloadCascadeIds.removeAll()
            ensureActiveSummaryStreamRunning()
            if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
            }
            flushNextQueuedMessageIfIdle()
            scheduleConversationPreload()
            Task { [weak self] in
                await self?.replayPendingOutbox()
                _ = await self?.flushPendingMarkReadRecords()
                if self?.shouldRefreshModelCatalogOnReconnect() == true {
                    await self?.refreshModelCatalog()
                }
                if self?.userDisplayName == nil {
                    await self?.refreshUserProfile()
                }
            }
        }
    }

    internal static func isMisclassifiedLocalSummary(
        _ existing: CascadeSummary,
        comparedTo incoming: CascadeSummary
    ) -> Bool {
        guard !incoming.isCloud else { return false }
        let incomingLocalId = incoming.localProjectId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let existingCloudId = existing.cloudProjectId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !incomingLocalId.isEmpty && !existingCloudId.isEmpty
            && incomingLocalId.caseInsensitiveCompare(existingCloudId) == .orderedSame {
            return true
        }
        return !existing.cascadeId.contains("/")
            && existing.originInstanceUuid?.isEmpty == false
            && AntigravityCloudDetector.isSyntheticUuidCloudUri(
                existing.workspaceUri,
                matchingId: existingCloudId.isEmpty ? nil : existingCloudId
            )
    }

    internal static func healCachedLocalShardSummary(
        _ summary: CascadeSummary,
        knownCloudProjectIds: Set<String>
    ) -> CascadeSummary {
        guard !summary.cascadeId.contains("/"),
              let rawCpid = summary.cloudProjectId?.trimmingCharacters(in: .whitespacesAndNewlines),
              !rawCpid.isEmpty,
              AntigravityCloudDetector.isStandardHyphenatedUuid(rawCpid),
              !knownCloudProjectIds.contains(rawCpid.lowercased()) else {
            return summary
        }
        let hasSyntheticUri = summary.workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || AntigravityCloudDetector.isSyntheticUuidCloudUri(summary.workspaceUri, matchingId: rawCpid)
        guard hasSyntheticUri else { return summary }
        var healed = summary
        healed.isCloud = false
        healed.localProjectId = healed.localProjectId ?? rawCpid
        healed.cloudProjectId = nil
        healed.workspaceUri = ""
        healed.projectSlug = AntigravityCloudDetector.noProjectDisplayName
        healed.branchName = ""
        return healed
    }

    nonisolated internal static func normalizeNoProjectSummary(_ s: inout CascadeSummary) {
        guard !esddFixtureCascadeIds.contains(s.cascadeId) else { return }
        if let cpid = s.cloudProjectId, AntigravityCloudDetector.nonSentinelCloudProjectId(cpid) == nil {
            s.cloudProjectId = nil
        }
        let strippedSlug = AntigravityCloudDetector.stripProjectScopePrefix(s.projectSlug)
        let hasSyntheticUuidSlug = AntigravityCloudDetector.isStandardHyphenatedUuid(strippedSlug)
            && (s.workspaceUri.isEmpty || AntigravityCloudDetector.isSyntheticUuidCloudUri(s.workspaceUri))
        if hasSyntheticUuidSlug {
            let hasCloudPrefix = s.projectSlug.lowercased().hasPrefix("cloud:")
            s.projectSlug = hasCloudPrefix
                ? "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                : AntigravityCloudDetector.noProjectDisplayName
            s.workspaceUri = ""
            s.branchName = ""
            return
        }
        guard (s.cloudProjectId ?? "").isEmpty else { return }
        if AntigravityCloudDetector.isGenericContainerURI(s.workspaceUri) {
            s.workspaceUri = ""
        }
        let isScratch = AntigravityCloudDetector.isPlaygroundScratchURI(s.workspaceUri)
        if AntigravityCloudDetector.isNoProjectSlug(s.projectSlug) || isScratch {
            let hasCloudPrefix = s.projectSlug.lowercased().hasPrefix("cloud:")
            s.projectSlug = hasCloudPrefix
                ? "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                : AntigravityCloudDetector.noProjectDisplayName
            s.branchName = ""
            if !isScratch && s.workspaceUri.isEmpty == false && AntigravityCloudDetector.isGenericContainerURI(s.workspaceUri) {
                s.workspaceUri = ""
            }
        }
    }

    /// Guards incremental stream merges against stale pre-rename `workspaceUri` / `projectSlug`
    /// deltas when cached `projects` / `workspaces` have not yet indexed `localProjectId`.
    /// When `workspaces` already carries an authoritative entry for `localProjectId`,
    /// `reconcileLiveProjects` takes precedence and adopts the authoritative name and URI.
    internal func preserveStableLocalProjectIfUnindexed(
        merged: inout CascadeSummary,
        existing: CascadeSummary
    ) {
        guard !merged.isCloud,
              !existing.isCloud,
              let lpid = merged.localProjectId?.trimmingCharacters(in: .whitespacesAndNewlines),
              !lpid.isEmpty,
              existing.localProjectId?.caseInsensitiveCompare(lpid) == .orderedSame,
              !AntigravityCloudDetector.isNoProjectSlug(existing.projectSlug),
              existing.projectSlug.caseInsensitiveCompare(merged.projectSlug) != .orderedSame else {
            return
        }
        let sOrigin = merged.originInstanceUuid
        let hasAuthoritativeWorkspaceForId = workspaces.contains { ws in
            !ws.isCloud
                && ws.localProjectId?.caseInsensitiveCompare(lpid) == .orderedSame
                && (sOrigin == nil || ws.originInstanceUuid == nil || ws.originInstanceUuid == sOrigin)
        }
        guard !hasAuthoritativeWorkspaceForId else { return }

        let existingStripped = AntigravityCloudDetector.stripProjectScopePrefix(existing.projectSlug)
        let incomingStripped = AntigravityCloudDetector.stripProjectScopePrefix(merged.projectSlug)
        func matchesKnownLocalProject(rawSlug: String, strippedSlug: String) -> Bool {
            projects.contains { proj in
                !proj.isNoProject
                    && proj.runtime != .cloud
                    && (sOrigin == nil || proj.originInstanceUuid == nil || proj.originInstanceUuid == sOrigin)
                    && (proj.id.caseInsensitiveCompare(rawSlug) == .orderedSame
                        || proj.name.caseInsensitiveCompare(strippedSlug) == .orderedSame)
            }
        }
        if matchesKnownLocalProject(rawSlug: existing.projectSlug, strippedSlug: existingStripped)
            && !matchesKnownLocalProject(rawSlug: merged.projectSlug, strippedSlug: incomingStripped) {
            merged.projectSlug = existing.projectSlug
            if !existing.workspaceUri.isEmpty {
                merged.workspaceUri = existing.workspaceUri
            }
            if merged.branchName.isEmpty {
                merged.branchName = existing.branchName
            }
        }
    }

    nonisolated internal static func reconcileLiveProjects(
        workspaces: [WorkspaceInfo],
        summaries: inout [CascadeSummary],
        existingProjects: [ProjectWorkspace],
        hostName: String,
        cloudProjects: [ProjectWorkspace] = []
    ) -> [ProjectWorkspace] {
        let validCloudProjects = cloudProjects.filter { !$0.isNoProject }
        let nonDemoExisting = existingProjects.filter { existing in
            guard !esddFixtureProjectIds.contains(existing.id) else { return false }
            if existing.isNoProject {
                if AntigravityCloudDetector.nonSentinelCloudProjectId(existing.cloudProjectId) != nil {
                    return true
                }
                return existing.name == AntigravityCloudDetector.noProjectDisplayName
            }
            return true
        }
        var expandedById: [String: Bool] = [:]
        var existingById: [String: ProjectWorkspace] = [:]
        for p in nonDemoExisting {
            expandedById[p.id] = p.isExpandedInHome
            existingById[p.id] = p
        }

        let cloudProjByName = Dictionary(grouping: validCloudProjects, by: \.name)

        func baseSlug(for rawSlug: String) -> String {
            AntigravityCloudDetector.stripProjectScopePrefix(rawSlug)
        }

        struct HostWorkspace: Hashable {
            let host: String
            let uri: String
        }

        func partitionLocalIndicesByHost(_ indices: [Int], workspaces: [WorkspaceInfo]) -> [(hostKey: String, indices: [Int])] {
            // A hostname-only snapshot can coexist with UUID-tagged rows after refresh.
            // Resolve aliases only for grouping, never rewrite the conversation's RPC target.
            var instances: [HostWorkspace: Set<String>] = [:]
            func workspace(_ hostName: String?, _ uri: String) -> HostWorkspace? {
                guard let host = hostName?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !host.isEmpty, !uri.isEmpty else { return nil }
                return HostWorkspace(host: host.lowercased(), uri: uri)
            }
            func record(_ uuid: String?, _ host: String?, _ uri: String) {
                guard let uuid, !uuid.isEmpty, let key = workspace(host, uri) else { return }
                instances[key, default: []].insert(uuid)
            }
            for idx in indices {
                let row = summaries[idx]
                record(row.originInstanceUuid, row.originHostName, row.workspaceUri)
            }
            for ws in workspaces where !ws.isCloud {
                record(ws.originInstanceUuid, ws.originHostName, ws.workspaceUri)
            }
            func localHostKey(for row: CascadeSummary) -> String {
                if let uuid = row.originInstanceUuid, !uuid.isEmpty { return uuid }
                if let key = workspace(row.originHostName, row.workspaceUri),
                   let ids = instances[key], ids.count == 1,
                   let unique = ids.first { return unique }
                return row.originHostName ?? ""
            }

            var nonEmptyKeys = Set<String>()
            for idx in indices {
                let key = localHostKey(for: summaries[idx])
                if !key.isEmpty {
                    nonEmptyKeys.insert(key)
                }
            }
            // Keep single-host summaries unified even when mixed with legacy untagged entries
            // (`originInstanceUuid == nil`) so a single Mac never splits into two project sections.
            if nonEmptyKeys.count <= 1 {
                return [(nonEmptyKeys.first ?? "", indices)]
            }
            var order: [String] = []
            var grouped: [String: [Int]] = [:]
            for idx in indices {
                let key = localHostKey(for: summaries[idx])
                if grouped[key] == nil {
                    order.append(key)
                    grouped[key] = [idx]
                } else {
                    grouped[key]?.append(idx)
                }
            }
            return order.map { ($0, grouped[$0] ?? []) }
        }

        // Link Cloud summaries (by projectId, workspaceUri, or owner/repo label) to their canonical Cloud project,
        // resolve local summaries with `localProjectId` (even when carrying a pre-rename `workspaceUri`) to their authoritative local project,
        // and normalize unassigned / legacy `"workspace"` / `"outside-of-project"` / `"No Project"` / scratch playground summaries to `"Recents"`.
        for idx in summaries.indices {
            if let cp = AntigravityRPCClient.matchCloudProject(for: summaries[idx], cloudProjects: validCloudProjects) {
                summaries[idx].isCloud = true
                summaries[idx].cloudProjectId = cp.cloudProjectId ?? cp.id
                summaries[idx].projectSlug = cp.name
                summaries[idx].workspaceUri = cp.workspaceUri
                summaries[idx].originHostName = "Antigravity"
            } else if !summaries[idx].isCloud,
                      let lid = summaries[idx].localProjectId?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !lid.isEmpty {
                let sOrigin = summaries[idx].originInstanceUuid
                if let matchedWs = workspaces.first(where: { ws in
                    !ws.isCloud
                        && ws.localProjectId?.caseInsensitiveCompare(lid) == .orderedSame
                        && (sOrigin == nil || ws.originInstanceUuid == nil || ws.originInstanceUuid == sOrigin)
                }) {
                    summaries[idx].projectSlug = matchedWs.displayName
                    if !matchedWs.workspaceUri.isEmpty {
                        summaries[idx].workspaceUri = matchedWs.workspaceUri
                    }
                    if summaries[idx].branchName.isEmpty {
                        summaries[idx].branchName = matchedWs.activeBranch
                    }
                } else if let matchedProj = nonDemoExisting.first(where: { proj in
                    !proj.isNoProject
                        && proj.runtime != .cloud
                        && proj.localProjectId?.caseInsensitiveCompare(lid) == .orderedSame
                        && (sOrigin == nil || proj.originInstanceUuid == nil || proj.originInstanceUuid == sOrigin)
                }) {
                    summaries[idx].projectSlug = matchedProj.name
                    if !matchedProj.workspaceUri.isEmpty {
                        summaries[idx].workspaceUri = matchedProj.workspaceUri
                    }
                    if summaries[idx].branchName.isEmpty {
                        summaries[idx].branchName = matchedProj.activeBranch
                    }
                } else {
                    normalizeNoProjectSummary(&summaries[idx])
                }
            } else {
                normalizeNoProjectSummary(&summaries[idx])
            }
        }

        func preferredCloudUri(_ primary: String?, _ secondary: String) -> String {
            if let p = primary, !p.isEmpty {
                let pHasOwner = AntigravityCloudDetector.extractCloudLocationLabel(p)?.contains("/") == true
                let sHasOwner = AntigravityCloudDetector.extractCloudLocationLabel(secondary)?.contains("/") == true
                if !pHasOwner && sHasOwner {
                    return secondary
                }
                return p
            }
            return secondary
        }

        var orderedBaseSlugs: [String] = []
        var seenBaseSlugs = Set<String>()
        for s in summaries {
            let raw = baseSlug(for: s.projectSlug)
            let b = AntigravityCloudDetector.isNoProjectSlug(raw)
                ? AntigravityCloudDetector.noProjectDisplayName
                : raw
            if !b.isEmpty && seenBaseSlugs.insert(b).inserted {
                orderedBaseSlugs.append(b)
            }
        }

        let wsByName = Dictionary(grouping: workspaces, by: \.displayName)
        var reconciled: [ProjectWorkspace] = []
        var knownIds = Set<String>()

        func appendLocalHostGroups(
            canonicalName: String,
            isNoProj: Bool,
            localIndices: [Int],
            matchingWorkspaces: [WorkspaceInfo],
            cloudWs: WorkspaceInfo?,
            allowCloudOnlyFallback: Bool
        ) {
            let hostGroups = partitionLocalIndicesByHost(localIndices, workspaces: matchingWorkspaces)
            let isMultiHostLocal = hostGroups.count > 1
            let singleLocalWs = matchingWorkspaces.first(where: { !$0.isCloud })

            for (hostKey, groupIndices) in hostGroups {
                guard let firstIdx = groupIndices.first else { continue }
                let firstLocal = summaries[firstIdx]
                let groupOriginHost = groupIndices.compactMap { summaries[$0].originHostName }.first(where: { !$0.isEmpty })
                let groupOriginUuid = groupIndices.compactMap { summaries[$0].originInstanceUuid }.first(where: { !$0.isEmpty })
                let projectId = (isMultiHostLocal && !hostKey.isEmpty)
                    ? "host:\(hostKey):\(canonicalName)"
                    : canonicalName

                for idx in groupIndices {
                    summaries[idx].projectSlug = projectId
                }

                let matchedLocalWs = matchingWorkspaces.first(where: { ws in
                    guard !ws.isCloud else { return false }
                    if let wsUuid = ws.originInstanceUuid, !wsUuid.isEmpty,
                       let sUuid = groupOriginUuid, !sUuid.isEmpty {
                        return wsUuid == sUuid
                    }
                    if let wsHost = ws.originHostName, !wsHost.isEmpty,
                       let sHost = groupOriginHost, !sHost.isEmpty {
                        return wsHost == sHost
                    }
                    return !isMultiHostLocal
                }) ?? (isMultiHostLocal ? nil : singleLocalWs)

                let isWsCloudOnly = allowCloudOnlyFallback
                    && !isMultiHostLocal
                    && !isNoProj
                    && (cloudWs != nil && matchedLocalWs == nil && AntigravityCloudDetector.isCloudWorkspaceURI(firstLocal.workspaceUri))
                let effectiveUri = isNoProj
                    ? ""
                    : ((isWsCloudOnly ? cloudWs?.workspaceUri : matchedLocalWs?.workspaceUri) ?? firstLocal.workspaceUri)
                let effectiveBranch: String = {
                    if isNoProj { return "" }
                    for candidate in [
                        matchedLocalWs?.activeBranch,
                        existingById[projectId]?.activeBranch,
                        existingById[canonicalName]?.activeBranch,
                        firstLocal.branchName
                    ] {
                        if let trimmed = candidate?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
                            return trimmed
                        }
                    }
                    return ""
                }()
                let resolvedLocalHost = groupOriginHost ?? matchedLocalWs?.originHostName ?? hostName
                let resolvedOriginUuid = groupOriginUuid ?? matchedLocalWs?.originInstanceUuid
                let resolvedLocalProjId: String? = (isNoProj || isWsCloudOnly)
                    ? nil
                    : (groupIndices.compactMap { summaries[$0].localProjectId }.first(where: { !$0.isEmpty })
                        ?? matchedLocalWs?.localProjectId
                        ?? existingById[projectId]?.localProjectId
                        ?? existingById[canonicalName]?.localProjectId)
                let pathDisplay = isNoProj
                    ? "Unassigned · \(resolvedLocalHost)"
                    : effectiveUri.replacingOccurrences(of: "file://", with: "")

                if knownIds.insert(projectId).inserted {
                    reconciled.append(
                        ProjectWorkspace(
                            id: projectId,
                            name: canonicalName,
                            pathDisplay: pathDisplay,
                            workspaceUri: effectiveUri,
                            runtime: isWsCloudOnly ? .cloud : .macBookPro,
                            hostName: isWsCloudOnly ? "Cloud" : resolvedLocalHost,
                            activeBranch: effectiveBranch,
                            worktrees: isNoProj
                                ? []
                                : (matchedLocalWs?.worktrees.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) == true
                                    ? matchedLocalWs!.worktrees
                                    : (existingById[projectId]?.worktrees.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) == true
                                        ? existingById[projectId]!.worktrees
                                        : (effectiveBranch.isEmpty ? [] : [effectiveBranch]))),
                            isExpandedInHome: expandedById[projectId] ?? expandedById[canonicalName] ?? true,
                            localProjectId: resolvedLocalProjId,
                            originInstanceUuid: resolvedOriginUuid
                        )
                    )
                }
            }
        }

        for slug in orderedBaseSlugs {
            let isNoProj = AntigravityCloudDetector.isNoProjectSlug(slug)
            let canonicalName = isNoProj ? AntigravityCloudDetector.noProjectDisplayName : slug
            let matchingIndices = summaries.indices.filter {
                let raw = baseSlug(for: summaries[$0].projectSlug)
                return isNoProj ? AntigravityCloudDetector.isNoProjectSlug(raw) : (raw == slug)
            }
            let cloudIndices = matchingIndices.filter { summaries[$0].isCloud }
            let localIndices = matchingIndices.filter { !summaries[$0].isCloud }

            let matchingWorkspaces = isNoProj ? [] : (wsByName[slug] ?? [])
            let cloudWs = matchingWorkspaces.first(where: \.isCloud)
            let matchedCloudProj = isNoProj ? nil : cloudProjByName[slug]?.first

            if !cloudIndices.isEmpty && !localIndices.isEmpty {
                // Both active local Mac chats and active Cloud chats exist for the same group (`slug` or `Conversations`):
                // keep local chats under `canonicalName` (or `host:<uuid>:<canonicalName>` across multiple Macs)
                // and separate Cloud chats under `cloud:<canonicalName>`.
                appendLocalHostGroups(
                    canonicalName: canonicalName,
                    isNoProj: isNoProj,
                    localIndices: localIndices,
                    matchingWorkspaces: matchingWorkspaces,
                    cloudWs: cloudWs,
                    allowCloudOnlyFallback: false
                )

                let cloudId = "cloud:\(canonicalName)"
                for idx in cloudIndices {
                    summaries[idx].projectSlug = cloudId
                }
                let firstCloud = summaries[cloudIndices[0]]
                let cloudUri = isNoProj
                    ? ""
                    : preferredCloudUri(matchedCloudProj?.workspaceUri ?? cloudWs?.workspaceUri, firstCloud.workspaceUri)
                let cloudBranch: String = {
                    if isNoProj { return "" }
                    for candidate in [
                        matchedCloudProj?.activeBranch,
                        cloudWs?.activeBranch,
                        existingById[cloudId]?.activeBranch,
                        firstCloud.branchName
                    ] {
                        if let trimmed = candidate?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
                            return trimmed
                        }
                    }
                    return ""
                }()
                let cloudPathDisplay = isNoProj ? "Antigravity Cloud · Unassigned" : cloudUri
                if knownIds.insert(cloudId).inserted {
                    reconciled.append(
                        ProjectWorkspace(
                            id: cloudId,
                            name: canonicalName,
                            pathDisplay: cloudPathDisplay,
                            workspaceUri: cloudUri,
                            runtime: .cloud,
                            hostName: "Cloud",
                            activeBranch: cloudBranch,
                            worktrees: isNoProj ? [] : (cloudWs?.worktrees.isEmpty == false ? cloudWs!.worktrees : [cloudBranch]),
                            isExpandedInHome: expandedById[cloudId] ?? true,
                            cloudProjectId: isNoProj ? nil : (matchedCloudProj?.cloudProjectId ?? matchedCloudProj?.id ?? firstCloud.cloudProjectId ?? existingById[cloudId]?.cloudProjectId),
                            originInstanceUuid: matchedCloudProj?.originInstanceUuid ?? firstCloud.originInstanceUuid
                        )
                    )
                }
            } else if !cloudIndices.isEmpty {
                for idx in cloudIndices {
                    summaries[idx].projectSlug = canonicalName
                }
                let firstCloud = summaries[cloudIndices[0]]
                let cloudUri = isNoProj
                    ? ""
                    : preferredCloudUri(matchedCloudProj?.workspaceUri ?? cloudWs?.workspaceUri, firstCloud.workspaceUri)
                let cloudBranch: String = {
                    if isNoProj { return "" }
                    for candidate in [
                        matchedCloudProj?.activeBranch,
                        cloudWs?.activeBranch,
                        existingById[canonicalName]?.activeBranch,
                        firstCloud.branchName
                    ] {
                        if let trimmed = candidate?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
                            return trimmed
                        }
                    }
                    return ""
                }()
                let cloudPathDisplay = isNoProj ? "Antigravity Cloud · Unassigned" : cloudUri
                if knownIds.insert(canonicalName).inserted {
                    reconciled.append(
                        ProjectWorkspace(
                            id: canonicalName,
                            name: canonicalName,
                            pathDisplay: cloudPathDisplay,
                            workspaceUri: cloudUri,
                            runtime: .cloud,
                            hostName: "Cloud",
                            activeBranch: cloudBranch,
                            worktrees: isNoProj ? [] : (cloudWs?.worktrees.isEmpty == false ? cloudWs!.worktrees : [cloudBranch]),
                            isExpandedInHome: expandedById[canonicalName] ?? true,
                            cloudProjectId: isNoProj ? nil : (matchedCloudProj?.cloudProjectId ?? matchedCloudProj?.id ?? firstCloud.cloudProjectId ?? existingById[canonicalName]?.cloudProjectId),
                            originInstanceUuid: matchedCloudProj?.originInstanceUuid ?? firstCloud.originInstanceUuid
                        )
                    )
                }
            } else if !localIndices.isEmpty {
                appendLocalHostGroups(
                    canonicalName: canonicalName,
                    isNoProj: isNoProj,
                    localIndices: localIndices,
                    matchingWorkspaces: matchingWorkspaces,
                    cloudWs: cloudWs,
                    allowCloudOnlyFallback: true
                )
            }
        }

        // Append any open 0-conversation workspaces not yet represented above
        for ws in workspaces {
            let slug = ws.displayName
            guard !AntigravityCloudDetector.isNoProjectSlug(slug),
                  !AntigravityCloudDetector.isGenericContainerURI(ws.workspaceUri),
                  !AntigravityCloudDetector.isPlaygroundScratchURI(ws.workspaceUri) else {
                continue
            }
            let isCloud = ws.isCloud || AntigravityCloudDetector.isCloudWorkspaceURI(ws.workspaceUri)
            if !isCloud,
               let wsLocalId = ws.localProjectId?.trimmingCharacters(in: .whitespacesAndNewlines),
               !wsLocalId.isEmpty,
               let existingByLocalIdx = reconciled.firstIndex(where: { existing in
                   !existing.isNoProject
                       && existing.runtime != .cloud
                       && existing.localProjectId?.caseInsensitiveCompare(wsLocalId) == .orderedSame
                       && (ws.originInstanceUuid == nil || existing.originInstanceUuid == nil || existing.originInstanceUuid == ws.originInstanceUuid)
               }) {
                if reconciled[existingByLocalIdx].workspaceUri.isEmpty && !ws.workspaceUri.isEmpty {
                    reconciled[existingByLocalIdx].workspaceUri = ws.workspaceUri
                    reconciled[existingByLocalIdx].pathDisplay = ws.workspaceUri.replacingOccurrences(of: "file://", with: "")
                }
                continue
            }
            if let existingIdx = reconciled.firstIndex(where: { existing in
                guard !existing.workspaceUri.isEmpty,
                      existing.workspaceUri.caseInsensitiveCompare(ws.workspaceUri) == .orderedSame,
                      (existing.runtime == .cloud) == isCloud else {
                    return false
                }
                if isCloud { return true }
                if let eUuid = existing.originInstanceUuid, !eUuid.isEmpty,
                   let wsUuid = ws.originInstanceUuid, !wsUuid.isEmpty {
                    return eUuid == wsUuid
                }
                if !existing.hostName.isEmpty,
                   let wsHost = ws.originHostName, !wsHost.isEmpty {
                    return existing.hostName == wsHost
                }
                return true
            }) {
                if !isCloud && (reconciled[existingIdx].localProjectId ?? "").isEmpty,
                   let wsLocalId = ws.localProjectId, !wsLocalId.isEmpty {
                    reconciled[existingIdx].localProjectId = wsLocalId
                }
                continue
            }
            let targetId: String
            if knownIds.contains(slug) {
                if isCloud,
                   let idx = reconciled.firstIndex(where: { $0.id == slug }),
                   !summaries.contains(where: { $0.projectSlug == slug && !$0.isCloud }) {
                    let mergedUri = preferredCloudUri(reconciled[idx].workspaceUri, ws.workspaceUri)
                    reconciled[idx].runtime = .cloud
                    reconciled[idx].hostName = "Cloud"
                    reconciled[idx].workspaceUri = mergedUri
                    reconciled[idx].pathDisplay = mergedUri
                    continue
                }
                if !isCloud, let wsKey = (ws.originInstanceUuid?.isEmpty == false ? ws.originInstanceUuid : ws.originHostName), !wsKey.isEmpty {
                    targetId = "host:\(wsKey):\(slug)"
                    guard !knownIds.contains(targetId) else { continue }
                } else {
                    continue
                }
            } else {
                targetId = slug
            }
            knownIds.insert(targetId)
            let preservedBranch: String = {
                for candidate in [
                    ws.activeBranch,
                    existingById[targetId]?.activeBranch,
                    existingById[slug]?.activeBranch
                ] {
                    if let trimmed = candidate?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
                        return trimmed
                    }
                }
                return ""
            }()
            let preservedWorktrees: [String] = {
                if ws.worktrees.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
                    return ws.worktrees
                }
                if let existingWt = existingById[targetId]?.worktrees, existingWt.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
                    return existingWt
                }
                if let existingWt = existingById[slug]?.worktrees, existingWt.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
                    return existingWt
                }
                return preservedBranch.isEmpty ? [] : [preservedBranch]
            }()
            reconciled.append(
                ProjectWorkspace(
                    id: targetId,
                    name: slug,
                    pathDisplay: ws.workspaceUri.replacingOccurrences(of: "file://", with: ""),
                    workspaceUri: ws.workspaceUri,
                    runtime: isCloud ? .cloud : .macBookPro,
                    hostName: isCloud ? "Cloud" : (ws.originHostName ?? hostName),
                    activeBranch: preservedBranch,
                    worktrees: preservedWorktrees,
                    isExpandedInHome: expandedById[targetId] ?? expandedById[slug] ?? true,
                    localProjectId: isCloud ? nil : (ws.localProjectId ?? existingById[targetId]?.localProjectId ?? existingById[slug]?.localProjectId),
                    originInstanceUuid: ws.originInstanceUuid
                )
            )
        }

        // Append any 0-conversation Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) projects
        for cp in validCloudProjects {
            let cpid = cp.cloudProjectId ?? cp.id
            if let existingIdx = reconciled.firstIndex(where: {
                $0.cloudProjectId == cpid
                    || ($0.runtime == .cloud && $0.name.caseInsensitiveCompare(cp.name) == .orderedSame)
                    || ($0.runtime == .cloud && !cp.workspaceUri.isEmpty && $0.workspaceUri.caseInsensitiveCompare(cp.workspaceUri) == .orderedSame)
            }) {
                reconciled[existingIdx].cloudProjectId = reconciled[existingIdx].cloudProjectId ?? cpid
                reconciled[existingIdx].originInstanceUuid = reconciled[existingIdx].originInstanceUuid ?? cp.originInstanceUuid
                continue
            }
            let targetId = knownIds.contains(cp.name) ? "cloud:\(cp.name)" : cp.name
            guard knownIds.insert(targetId).inserted else { continue }
            reconciled.append(
                ProjectWorkspace(
                    id: targetId,
                    name: cp.name,
                    pathDisplay: cp.workspaceUri,
                    workspaceUri: cp.workspaceUri,
                    runtime: .cloud,
                    hostName: "Cloud",
                    activeBranch: cp.activeBranch,
                    worktrees: [cp.activeBranch],
                    isExpandedInHome: expandedById[targetId] ?? true,
                    cloudProjectId: cpid,
                    originInstanceUuid: cp.originInstanceUuid
                )
            )
        }

        // Preserve any user-created empty projects from `existingById` if workspaces didn't report them yet
        if reconciled.isEmpty {
            return nonDemoExisting.map { existing in
                var copy = existing
                if copy.runtime == .macBookPro {
                    copy.hostName = hostName
                }
                return copy
            }
        }

        // Keep all named projects first (preserving recency order) and `No Project` sections cleanly at the bottom
        let namedProjects = reconciled.filter { !$0.isNoProject }
        let unassignedProjects = reconciled.filter(\.isNoProject)
        return namedProjects + unassignedProjects
    }

    /// Queries the connected `language_server` / `agy` daemon for live models, disabled/tier-locked models,
    /// dual-pool usage quota, custom agents, and Cloud GitHub repos (KMP-first when attached).
    public static let modelCatalogSoftRefreshTTLSeconds: TimeInterval = 60.0

    internal func currentModelCatalogScopeKey(preferCloud: Bool? = nil) -> String {
        let isCloud = preferCloud ?? (selectedHostScope == .antigravityCloud || isCloudOnlyConnected)
        let hostPart: String = isCloud
            ? "cloud"
            : (activeHost.instanceId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                ? "default"
                : activeHost.instanceId.trimmingCharacters(in: .whitespacesAndNewlines))
        let accountPart = preferencesStore.string(forKey: Self.userDisplayNameDefaultsKey)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased() ?? ""
        return "\(accountPart.isEmpty ? "default" : accountPart)|\(hostPart)"
    }

    internal func shouldRefreshModelCatalogOnReconnect(now: Date = Date()) -> Bool {
        guard hasLiveModelCatalog, hasFreshModelCatalogForSession else { return true }
        if let modelCatalogScopeKey, modelCatalogScopeKey != currentModelCatalogScopeKey() {
            return true
        }
        guard let syncedAt = lastModelCatalogSyncedAt else { return true }
        let age = now.timeIntervalSince(syncedAt)
        return age < 0 || age >= Self.modelCatalogSoftRefreshTTLSeconds
    }

    public func refreshModelCatalog(
        forceRefresh: Bool = false,
        userInitiated: Bool = false
    ) async {
        guard kmpEngine != nil || rpcClient != nil else {
            if !isVerificationMode { setModelCatalogFailure(failureWithoutClient) }
            return
        }
        let isInteractive = forceRefresh || userInitiated
        if !isInteractive && shouldShedAuxiliaryMetadata(forTarget: activeLocalOriginInstanceUuid) {
            return
        }
        let canQueryLocalHost = activeHost.channel != .cloudRelay || isLiveBackendConnected || hasAnyOnlineLocalHost
        let canQueryCloudDirect = activeHost.channel == .cloudRelay
            && isDeviceNetworkReachable
            && isCloudOnline
            && !isCloudReauthRequired
        let preferCloud = (selectedHostScope == .antigravityCloud || isCloudOnlyConnected)
        let scopeKey = currentModelCatalogScopeKey(preferCloud: preferCloud)
        if canQueryLocalHost || canQueryCloudDirect || isInteractive {
            let shouldShowSpinner = isInteractive || !hasLiveModelCatalog
            if shouldShowSpinner && !isRefreshingModels {
                isRefreshingModels = true
            }
            defer {
                if isRefreshingModels {
                    isRefreshingModels = false
                }
            }

            var resolvedResult: AntigravityRPCClient.LiveModelCatalogResult? = nil
            if let engine = kmpEngine {
                resolvedResult = await engine.fetchModelCatalog(
                    forceRefresh: forceRefresh,
                    preferCloud: preferCloud,
                    userInitiated: userInitiated
                )
            }
            let needsFallback = resolvedResult == nil || resolvedResult?.isFromLiveServer == false
            let fallbackReason = Self.classifyKmpFallbackReason(
                hasKmpEngine: kmpEngine != nil,
                kmpSupportsCapability: kmpEngine?.supportsNativeModelCatalog ?? false,
                kmpHasActiveClient: kmpEngine?.hasActiveBackendClient ?? false,
                returnedEmptyOrNil: needsFallback
            )
            if needsFallback,
               fallbackReason.allowsSwiftRpcFallback,
               let client = rpcClient {
                let swiftResult = await client.fetchModelCatalog(
                    forceRefresh: forceRefresh,
                    preferCloud: preferCloud,
                    userInitiated: userInitiated
                )
                if swiftResult.isFromLiveServer || resolvedResult == nil {
                    resolvedResult = swiftResult
                }
            }

            if let result = resolvedResult {
                if let quota = result.usageQuota {
                    if usageQuota != quota {
                        usageQuota = quota
                    }
                    await projectionStore.saveUsageQuota(quota)
                }
                let syncedAt = Date()
                if result.isFromLiveServer {
                    modelCatalogScopeKey = scopeKey
                    lastModelCatalogSyncedAt = syncedAt
                }
                applyModelCatalogResult(result, markFreshForSession: result.isFromLiveServer)
                if !isVerificationMode, result.isFromLiveServer, !result.models.isEmpty {
                    await projectionStore.saveModelCatalog(result, scopeKey: scopeKey, syncedAt: syncedAt)
                }
            }
            // Who left before the answer didn't get one, and that is no failure.
            if resolvedResult?.isFromLiveServer == true || !Task.isCancelled {
                setModelCatalogFailure(resolvedResult.map(\.failure) ?? failureWithoutClient)
            }
        } else {
            setModelCatalogFailure(failureWithoutClient)
        }

        if let client = rpcClient {
            let cloudRepos = await client.fetchCloudGitHubRepos()
            if !cloudRepos.isEmpty && availableGitHubRepos != cloudRepos {
                availableGitHubRepos = cloudRepos
            }
        }
    }

    private func setModelCatalogFailure(_ failure: SheetListFailure?) {
        if modelCatalogFailure != failure { modelCatalogFailure = failure }
    }

    public func applyModelCatalogResult(
        _ result: AntigravityRPCClient.LiveModelCatalogResult,
        markFreshForSession: Bool = true
    ) {
        if let quota = result.usageQuota, usageQuota != quota {
            usageQuota = quota
        }
        if !result.isFromLiveServer && hasLiveModelCatalog {
            if !result.agents.isEmpty && availableAgents != result.agents {
                availableAgents = result.agents
            }
            return
        }
        guard !result.models.isEmpty else { return }
        if availableModels != result.models {
            availableModels = result.models
        }
        let nextAgents = result.agents.isEmpty ? ["Default"] : result.agents
        if availableAgents != nextAgents {
            availableAgents = nextAgents
        }
        if result.isFromLiveServer {
            if !hasLiveModelCatalog {
                hasLiveModelCatalog = true
            }
            if markFreshForSession && !hasFreshModelCatalogForSession {
                hasFreshModelCatalogForSession = true
            }
            if isStarterOrFreeTier != result.isStarterOrFreeTier {
                isStarterOrFreeTier = result.isStarterOrFreeTier
            }
        }
        if let planName = result.accountPlanDisplayName, !planName.isEmpty, accountPlanDisplayName != planName {
            accountPlanDisplayName = planName
        }
        if let upgradeUri = result.upgradeSubscriptionUri, !upgradeUri.isEmpty, upgradeSubscriptionUri != upgradeUri {
            upgradeSubscriptionUri = upgradeUri
        }

        let currentMode = selectedModelConfig.mode
        let currentPersona = nextAgents.contains(selectedModelConfig.agentPersona)
            ? selectedModelConfig.agentPersona
            : (nextAgents.first ?? "Default")

        let selectablePool = result.models.filter { !$0.isDisabled }
        let selectionCandidates = selectablePool.isEmpty ? result.models : selectablePool

        let matchedByPrevId = selectionCandidates.first(where: { $0.containsModelId(selectedModelConfig.modelId) })
        let matchedByDefault = result.defaultModelId.flatMap { defId in
            selectionCandidates.first(where: { $0.containsModelId(defId) })
        }
        let prevName = selectedModelConfig.canonicalDisplayName
        let matchedByName = selectionCandidates.first(where: {
            $0.canonicalDisplayName.caseInsensitiveCompare(prevName) == .orderedSame
        })
        let matchedModel = matchedByPrevId ?? matchedByDefault ?? matchedByName ?? selectionCandidates[0]

        let resolvedEffort: ThinkingEffortLevel = {
            if matchedModel.isOrchestrator || matchedModel.supportedEfforts.isEmpty {
                return matchedModel.isOrchestrator ? .high : matchedModel.effort
            }
            if matchedByPrevId != nil {
                if let variantEffort = matchedModel.effort(forVariantModelId: selectedModelConfig.modelId) {
                    return variantEffort
                }
                if matchedModel.supportedEfforts.contains(selectedModelConfig.effort) {
                    return selectedModelConfig.effort
                }
            } else if matchedByDefault != nil, let defId = result.defaultModelId,
                      let defVariantEffort = matchedModel.effort(forVariantModelId: defId) {
                return defVariantEffort
            } else if matchedByName != nil,
                      matchedModel.supportedEfforts.contains(selectedModelConfig.effort) {
                return selectedModelConfig.effort
            }
            return matchedModel.clampedEffort(matchedModel.effort)
        }()

        var nextConfig = matchedModel.selectingEffort(resolvedEffort)
        nextConfig.mode = matchedModel.isOrchestrator ? .planning : currentMode
        nextConfig.agentPersona = currentPersona
        if selectedModelConfig != nextConfig {
            selectedModelConfig = nextConfig
        }
    }

    /// Resolves the active model configuration for a specific conversation (`cascadeId`),
    /// falling back to the default `selectedModelConfig` when no per-conversation choice exists.
    public func effectiveModelConfig(for cascadeId: String?) -> CascadeModelConfig {
        let cid = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !cid.isEmpty, let override = conversationModelConfigs[cid] {
            return override
        }
        return selectedModelConfig
    }

    /// Selects a model family, resolving its initial effort within `option.supportedEfforts`
    /// and updating `modelId` to the exact upstream effort variant when applicable.
    /// When `cascadeId` is non-empty, applies only to that conversation from its next message.
    public func selectModel(_ option: CascadeModelConfig, for cascadeId: String? = nil) {
        guard !option.isDisabled else { return }
        let cid = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let current = effectiveModelConfig(for: cid.isEmpty ? nil : cid)
        let isSameFamily = option.containsModelId(current.modelId)
        let targetEffort: ThinkingEffortLevel = {
            if option.isOrchestrator || option.supportedEfforts.isEmpty {
                return option.isOrchestrator ? .high : option.effort
            }
            if isSameFamily, option.supportedEfforts.contains(current.effort) {
                return current.effort
            }
            return option.clampedEffort(option.effort)
        }()
        var nextConfig = option.selectingEffort(targetEffort)
        nextConfig.mode = option.isOrchestrator ? .planning : current.mode
        nextConfig.agentPersona = current.agentPersona
        if !cid.isEmpty {
            conversationModelConfigs[cid] = nextConfig
        } else {
            selectedModelConfig = nextConfig
        }
    }

    /// Selects a thinking effort for the currently selected model family, rejecting efforts
    /// unsupported by that model and updating `modelId` / `isModelAlias` to the matching variant.
    /// When `cascadeId` is non-empty, applies only to that conversation from its next message.
    public func selectThinkingEffort(_ effort: ThinkingEffortLevel, for cascadeId: String? = nil) {
        let cid = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let current = effectiveModelConfig(for: cid.isEmpty ? nil : cid)
        guard !current.isOrchestrator else { return }
        let family = availableModels.first(where: { $0.containsModelId(current.modelId) }) ?? current
        if !family.supportedEfforts.isEmpty && !family.supportedEfforts.contains(effort) {
            return
        }
        var nextConfig = family.selectingEffort(effort)
        nextConfig.mode = current.mode
        nextConfig.agentPersona = current.agentPersona
        if !cid.isEmpty {
            conversationModelConfigs[cid] = nextConfig
        } else {
            selectedModelConfig = nextConfig
        }
    }

    internal func applyRecordedConversationConfig(from step: CascadeStep) {
        guard step.recordedExecutionMode != nil || step.recordedModelId != nil else { return }
        let nextMode = step.recordedExecutionMode ?? selectedModelConfig.mode
        var matchedModel: CascadeModelConfig? = nil
        var matchedVariantEffort: ThinkingEffortLevel? = nil
        if let rawId = step.recordedModelId, !rawId.isEmpty {
            if let direct = availableModels.first(where: { $0.containsModelId(rawId) }) {
                matchedModel = direct
                matchedVariantEffort = direct.effort(forVariantModelId: rawId)
            } else {
                let normalized = AntigravityRPCClient.normalizeProtoModelEnum(rawId)
                matchedModel = availableModels.first(where: {
                    AntigravityRPCClient.normalizeProtoModelEnum($0.modelId) == normalized
                })
            }
        }
        if let m = matchedModel {
            var nextConfig = matchedVariantEffort.map { m.selectingEffort($0) } ?? m
            nextConfig.mode = m.isOrchestrator ? .planning : nextMode
            nextConfig.agentPersona = selectedModelConfig.agentPersona
            selectedModelConfig = nextConfig
        } else {
            selectedModelConfig.mode = nextMode
        }
    }

    internal func applyVerifiedLiveConnection(
        host: RemoteHostInstance,
        client: AntigravityRPCClient,
        handshake: BackendHandshakeResult
    ) {
        refreshJournal.record("handshake host=\(DrawerRefreshJournal.tag(host.instanceId)) online=\(handshake.isSelectedHostOnline) summaries=\(handshake.summaries.count)")
        let wasAlreadyPaired = hasPairedBackend
        let hostOnline = handshake.isSelectedHostOnline
        let cloudOnline = (host.channel == .cloudRelay)
            ? (handshake.isCloudReachable || hostOnline)
            : hostOnline
        let measuredTargetLatencyMs: Int? = {
            if let t = handshake.targetLatencyMs, t > 0 { return t }
            if host.channel != .cloudRelay, handshake.latencyMs > 0 { return handshake.latencyMs }
            return nil
        }()
        var updatedHost = host
        updatedHost.latencyMs = measuredTargetLatencyMs ?? 0
        updatedHost.isOnline = hostOnline
        signInRefusedHostId = nil
        if !handshake.serverVersion.isEmpty {
            updatedHost.version = handshake.serverVersion
        } else if let reported = handshake.hostCapabilities.reportedVersion, !reported.isEmpty {
            updatedHost.version = reported
        } else if updatedHost.version.isEmpty,
                  let known = hosts.first(where: { $0.instanceId == updatedHost.instanceId })?.version {
            // Until the computer tells its version again, the last known one stays.
            updatedHost.version = known
        }
        activeHost = updatedHost
        if let existingIdx = hosts.firstIndex(where: { $0.instanceId == updatedHost.instanceId }) {
            hosts[existingIdx] = updatedHost
        } else {
            hosts.insert(updatedHost, at: 0)
        }
        rpcClient = client
        hostCapabilitiesByKey[handshake.hostCapabilities.hostKey] = handshake.hostCapabilities
        if !updatedHost.instanceId.isEmpty {
            hostCapabilitiesByKey[updatedHost.instanceId] = handshake.hostCapabilities
        }
        compatibilityNoticeText = nil
        Task { [weak self] in
            await self?.refreshHostCapabilitiesFromClient()
        }
        consecutiveSyncFailures = 0
        reconnectAttemptCount = 0
        nextReconnectAt = nil
        lastBackendActivityAt = Date()
        lastStreamReopenAttemptAt = .distantPast
        if let engine = kmpEngine {
            let gen = engine.currentConnectGeneration
            if gen > minAcceptedKmpConnectGeneration {
                minAcceptedKmpConnectGeneration = gen
            }
        }
        isDeviceNetworkReachable = true
        isOptimisticInitialPairing = false
        hasPairedBackend = true
        isLiveBackendConnected = hostOnline
        isCloudOnline = cloudOnline
        lastPingLatencyMs = hostOnline ? measuredTargetLatencyMs : nil
        connectionErrorText = nil
        if launchResumeTimeline.currentSessionId == nil {
            _ = launchResumeTimeline.beginSession(
                trigger: .manualReconnect,
                connectGeneration: Int(hostSwitchGeneration),
                targetHostId: updatedHost.instanceId,
                cacheState: (!summaries.isEmpty || !hosts.isEmpty) ? "hit" : "miss"
            )
        }
        if let controlRttMs = handshake.controlPlaneRttMs, controlRttMs > 0 {
            recordSwiftTransportLatencySample(latencyMs: controlRttMs, targetHostId: updatedHost.instanceId)
            launchResumeTimeline.recordRelayListed(
                source: "wire",
                registrationStatus: hostOnline ? "connected" : (handshake.targetVerificationSource ?? "offline"),
                controlRttMs: controlRttMs,
                targetHostId: updatedHost.instanceId,
                connectGeneration: Int(hostSwitchGeneration)
            )
        }
        if hostOnline {
            let confirmedNow = Date()
            recordConfirmedHostOnline(updatedHost.instanceId, at: confirmedNow)
            recordConfirmedHostOnline(updatedHost.hostname, at: confirmedNow)
            adaptiveNetworkTracker.setTargetTemporarilyUnreachable(targetId: updatedHost.instanceId, unreachable: false)
            if handshake.controlPlaneRttMs == nil, let measuredTargetLatencyMs {
                recordSwiftTransportLatencySample(latencyMs: measuredTargetLatencyMs, targetHostId: updatedHost.instanceId)
            }
            let connectedLatencySource = measuredTargetLatencyMs != nil
                ? "target_rpc_rtt"
                : (handshake.targetVerificationSource == "fresh_evidence" ? "fresh_evidence" : "unknown")
            launchResumeTimeline.recordTargetVerified(
                source: handshake.targetVerificationSource ?? "target_rpc",
                targetHostId: updatedHost.instanceId,
                targetRpcLatencyMs: measuredTargetLatencyMs,
                evidenceAgeMs: handshake.targetEvidenceAgeMs,
                connectedLatencySource: connectedLatencySource,
                connectGeneration: Int(hostSwitchGeneration)
            )
            launchResumeTimeline.recordOnlinePublished(
                connectedLatencySource: connectedLatencySource,
                handshakeTrace: handshake.handshakeTraceSummary,
                targetHostId: updatedHost.instanceId,
                connectGeneration: Int(hostSwitchGeneration)
            )
            for inst in handshake.availableRelayInstances where inst.status.isReachable {
                if inst.uuid == updatedHost.instanceId || handshake.succeededInstanceUuids.contains(inst.uuid) {
                    recordConfirmedHostOnline(inst.uuid, at: confirmedNow)
                    recordConfirmedHostOnline(inst.name, at: confirmedNow)
                    adaptiveNetworkTracker.setTargetTemporarilyUnreachable(targetId: inst.uuid, unreachable: false)
                }
            }
            if !repoBranchFailureByKey.isEmpty {
                repoBranchFailureByKey.removeAll()
            }
            setModelCatalogFailure(nil)
        }
        let isUnverifiedResponsiveTimeout = !hostOnline && handshake.targetVerificationSource == "unverified"
        if hostOnline {
            if let measuredTargetLatencyMs {
                connectionStatusText = "Connected · \(updatedHost.hostname) · \(measuredTargetLatencyMs)ms"
            } else {
                connectionStatusText = "Connected · \(updatedHost.hostname)"
            }
            connectionLifecyclePhase = .onlineIdle
        } else if isUnverifiedResponsiveTimeout && cloudOnline && updatedHost.channel == .cloudRelay {
            connectionStatusText = "Cloud Online · \(updatedHost.hostname) not responding"
            let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                attempt: 0,
                isLowPowerMode: isLowPowerModeEnabled
            )
            connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
        } else if isUnverifiedResponsiveTimeout {
            connectionStatusText = "Waiting for \(updatedHost.hostname)..."
            let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                attempt: 0,
                isLowPowerMode: isLowPowerModeEnabled
            )
            connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
        } else if cloudOnline && updatedHost.channel == .cloudRelay {
            connectionStatusText = "Cloud Online · Local hosts offline"
            let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                attempt: 0,
                isLowPowerMode: isLowPowerModeEnabled
            )
            connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
        } else {
            connectionStatusText = "Offline · \(updatedHost.hostname)"
            let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                attempt: 0,
                isLowPowerMode: isLowPowerModeEnabled
            )
            connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
        }

        let existingSummariesBeforeConnect = wasAlreadyPaired
            ? summaries.filter { !Self.esddFixtureCascadeIds.contains($0.cascadeId) }
            : []
        let existingProjectsBeforeConnect = wasAlreadyPaired
            ? projects.filter { !Self.esddFixtureProjectIds.contains($0.id) }
            : []
        let existingWorkspacesBeforeConnect = wasAlreadyPaired ? workspaces : []

        let hasExplicitAuthoritative = handshake.authoritativeSummaryInstanceUuids != nil
        let authoritativeLocalUuids = Set(handshake.effectiveAuthoritativeSummaryInstanceUuids)
        recordVerifiedSummaries(authoritativeLocalUuids, cloud: handshake.effectiveCloudSummariesSucceeded)
        let hasExplicitAuthoritativeWorkspace = handshake.authoritativeWorkspaceInstanceUuids != nil
        let authoritativeWorkspaceLocalUuids = Set(handshake.effectiveAuthoritativeWorkspaceInstanceUuids)
        var refreshedSummaryHostKeys = Set<String>()
        var refreshedWorkspaceHostKeys = Set<String>()
        let hasLocalIncomingData = handshake.workspaces.contains(where: { !$0.isCloud })
            || handshake.summaries.contains(where: { !$0.isCloud })
        if handshake.initialSyncCompleted {
            if updatedHost.channel == .cloudRelay {
                if !authoritativeLocalUuids.isEmpty {
                    for uuid in authoritativeLocalUuids where !uuid.isEmpty && uuid != "unpaired" {
                        refreshedSummaryHostKeys.insert("host:\(uuid)")
                    }
                } else if !hasExplicitAuthoritative && hasLocalIncomingData {
                    for inst in handshake.availableRelayInstances where inst.status.isReachable {
                        refreshedSummaryHostKeys.insert("host:\(inst.uuid)")
                    }
                    if hostOnline && !updatedHost.instanceId.isEmpty && updatedHost.instanceId != "unpaired" {
                        refreshedSummaryHostKeys.insert("host:\(updatedHost.instanceId)")
                    }
                }
                if !authoritativeWorkspaceLocalUuids.isEmpty {
                    for uuid in authoritativeWorkspaceLocalUuids where !uuid.isEmpty && uuid != "unpaired" {
                        refreshedWorkspaceHostKeys.insert("host:\(uuid)")
                    }
                } else if !hasExplicitAuthoritativeWorkspace && hasLocalIncomingData {
                    for inst in handshake.availableRelayInstances where inst.status.isReachable {
                        refreshedWorkspaceHostKeys.insert("host:\(inst.uuid)")
                    }
                    if hostOnline && !updatedHost.instanceId.isEmpty && updatedHost.instanceId != "unpaired" {
                        refreshedWorkspaceHostKeys.insert("host:\(updatedHost.instanceId)")
                    }
                }
                if handshake.effectiveCloudSummariesSucceeded {
                    refreshedSummaryHostKeys.insert("cloud")
                    refreshedWorkspaceHostKeys.insert("cloud")
                } else if !handshake.cloudProjects.isEmpty {
                    refreshedWorkspaceHostKeys.insert("cloud")
                }
            } else {
                if hostOnline || !handshake.succeededInstanceUuids.isEmpty || hasLocalIncomingData {
                    let directKey = Self.projectionHostKey(
                        isCloud: false,
                        instanceId: updatedHost.instanceId,
                        hostname: updatedHost.hostname,
                        fallbackHostId: updatedHost.instanceId,
                        fallbackHostName: updatedHost.hostname
                    )
                    refreshedSummaryHostKeys.insert(directKey)
                    refreshedWorkspaceHostKeys.insert(directKey)
                }
                if handshake.effectiveCloudSummariesSucceeded {
                    refreshedSummaryHostKeys.insert("cloud")
                    refreshedWorkspaceHostKeys.insert("cloud")
                }
            }
        }
        let missingReachableSummaryHosts = updatedHost.channel == .cloudRelay && (
            !handshake.initialSyncCompleted
                || handshake.availableRelayInstances.contains(where: { $0.status.isReachable && !authoritativeLocalUuids.contains($0.uuid) })
        )
        let cloudExpected = (!hostOnline && cloudOnline)
            || !handshake.cloudProjects.isEmpty
            || existingSummariesBeforeConnect.contains(where: \.isCloud)
            || handshake.summaries.contains(where: \.isCloud)
        let missingCloudSummaries = updatedHost.channel == .cloudRelay
            && cloudExpected
            && !isCloudReauthRequired
            && !handshake.effectiveCloudSummariesSucceeded
        hasIncompleteSummarySync = missingReachableSummaryHosts || missingCloudSummaries
        if !hasIncompleteSummarySync {
            lastFullSyncAt = Date()
        }

        let existingBeforeConnectById = Dictionary(
            existingSummariesBeforeConnect.map { ($0.cascadeId, $0) },
            uniquingKeysWith: { first, _ in first }
        )
        var matchedExistingIds = Set<String>()
        let mergedIncomingSummaries: [CascadeSummary] = handshake.summaries.map { remote in
            var copy = remote
            let matchedExisting = existingBeforeConnectById[remote.cascadeId]
                ?? (remote.isCloud
                    ? existingSummariesBeforeConnect.first(where: {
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
                if existing.hasResolvedTitle && !copy.hasResolvedTitle {
                    copy.title = existing.title
                    copy.hasResolvedTitle = true
                }
                let existingWasMisclassifiedLocal = Self.isMisclassifiedLocalSummary(existing, comparedTo: remote)
                if existing.isCloud && !copy.isCloud && !existingWasMisclassifiedLocal {
                    copy.isCloud = true
                    copy.originHostName = "Antigravity"
                }
                copy.isPinned = resolveMergedPinState(
                    cascadeId: copy.cascadeId,
                    existingPinned: existing.isPinned,
                    incoming: remote
                )
                copy.isArchived = resolveMergedArchiveState(
                    cascadeId: copy.cascadeId,
                    existingArchived: existing.isArchived,
                    incoming: remote
                )
                copy.permissionPreset = resolveMergedPermissionPreset(
                    existingPreset: existing.permissionPreset,
                    incoming: remote
                )
                copy.hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || remote.hasAuthoritativeAnnotations
                copy.stepCount = max(existing.stepCount, remote.stepCount)
                copy.currentStepIndex = max(1, copy.stepCount)
                copy.totalSteps = max(existing.totalSteps, copy.stepCount)
                copy.cloudProjectId = existingWasMisclassifiedLocal
                    ? nil
                    : (AntigravityCloudDetector.nonSentinelCloudProjectId(remote.cloudProjectId)
                        ?? AntigravityCloudDetector.nonSentinelCloudProjectId(existing.cloudProjectId))
                copy.localProjectId = copy.isCloud ? nil : (remote.localProjectId ?? existing.localProjectId)
                if copy.branchName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                   !existing.branchName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                   !AntigravityCloudDetector.isNoProjectSlug(copy.projectSlug) {
                    copy.branchName = existing.branchName
                }
                let handshakeNow = Date()
                let activeGuard = resolveActiveConfirmedReadGuard(
                    cascadeId: copy.cascadeId,
                    incoming: remote,
                    now: handshakeNow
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
                if copy.status == .inProgress
                    || copy.status == .pending
                    || copy.notFullyIdle
                    || copy.hasRunningSubagents
                    || copy.backgroundTaskCount > 0 {
                    copy.isUnread = false
                }
                if kmpEngine == nil {
                    copy = approvalSyncCoordinator.projectSummaryWithTrackedApprovals(
                        copy,
                        hostId: copy.originInstanceUuid ?? (copy.isCloud ? "cloud" : updatedHost.instanceId)
                    )
                }
                let isForegroundViewingHandshake = activeRoute == .cascadeChat(copy.cascadeId)
                    || (activeRoute == .cascadeChat(activeCascadeId)
                        && AntigravityCloudDetector.matchesCascadeIdentifier(copy.cascadeId, activeCascadeId))
                let settledFromRunningOnReconnect = existing.isEffectivelyRunning
                    && !copy.isEffectivelyRunning
                    && copy.status != .cancelled
                if copy.isArchived {
                    copy.isUnread = false
                } else if copy.isEffectivelyRunning {
                    copy.isUnread = false
                } else if isForegroundViewingHandshake && copy.status != .waiting && copy.status != .blocked {
                    copy.isUnread = false
                } else if copy.status == .waiting || copy.status == .blocked {
                    copy.isUnread = true
                } else if remote.hasAuthoritativeAnnotations {
                    if remote.isUnread {
                        copy.isUnread = true
                        locallyViewedAtByCascadeId.removeValue(forKey: copy.cascadeId)
                        locallyViewedAtByCascadeId.removeValue(forKey: existing.cascadeId)
                    } else if settledFromRunningOnReconnect && remote.lastUserViewTime == nil {
                        copy.isUnread = true
                    } else {
                        copy.isUnread = false
                    }
                } else if let localViewed = locallyViewedAtByCascadeId[copy.cascadeId] ?? locallyViewedAtByCascadeId[existing.cascadeId],
                          copy.updatedAt <= localViewed {
                    copy.isUnread = false
                } else if let latestViewed = copy.lastUserViewTime,
                          copy.hasKnownTime,
                          copy.updatedAt.timeIntervalSince(latestViewed) <= 0.5,
                          !remote.isUnread {
                    copy.isUnread = false
                } else if settledFromRunningOnReconnect {
                    copy.isUnread = true
                }
                copy.isUnread = resolveMergedUnreadState(
                    cascadeId: copy.cascadeId,
                    fallbackUnread: copy.isUnread,
                    incoming: remote,
                    now: handshakeNow,
                    activeGuard: activeGuard
                )
                copy.isMarkedAsUnread = !copy.isUnread
                    ? false
                    : (remote.hasAuthoritativeAnnotations ? remote.isMarkedAsUnread : (existing.isMarkedAsUnread || remote.isMarkedAsUnread))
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
            } else {
                let handshakeNow = Date()
                let freshGuard = resolveActiveConfirmedReadGuard(
                    cascadeId: copy.cascadeId,
                    incoming: remote,
                    now: handshakeNow
                )
                if let freshGuard {
                    copy.lastUserViewTime = max(copy.lastUserViewTime ?? .distantPast, freshGuard.confirmedViewedAt)
                }
                if !remote.hasAuthoritativeAnnotations,
                   let localViewed = locallyViewedAtByCascadeId[copy.cascadeId],
                   copy.updatedAt <= localViewed {
                    copy.isUnread = false
                } else if remote.hasAuthoritativeAnnotations && remote.isUnread {
                    locallyViewedAtByCascadeId.removeValue(forKey: copy.cascadeId)
                }
                copy.isUnread = resolveMergedUnreadState(
                    cascadeId: copy.cascadeId,
                    fallbackUnread: copy.isUnread,
                    incoming: remote,
                    now: handshakeNow,
                    activeGuard: freshGuard
                )
                if !copy.isUnread {
                    copy.isMarkedAsUnread = false
                }
                if copy.isUnread != remote.isUnread {
                    copy.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                        status: copy.status,
                        stepCount: copy.stepCount,
                        isUnread: copy.isUnread,
                        isBackgroundWorking: copy.isBackgroundWorking,
                        backgroundTaskCount: copy.backgroundTaskCount,
                        hasRunningSubagents: copy.hasRunningSubagents
                    )
                }
            }
            return copy
        }
        let incomingSummaryIds = Set(mergedIncomingSummaries.map(\.cascadeId))
        let oldestIncomingCloudDate = handshake.hasMoreCloudPages
            ? Self.oldestCloudDate(in: mergedIncomingSummaries)
            : nil
        let now = Date()
        let preservedOfflineSummaries = existingSummariesBeforeConnect.compactMap { existing -> CascadeSummary? in
            if incomingSummaryIds.contains(existing.cascadeId) || matchedExistingIds.contains(existing.cascadeId) {
                recentlyCreatedCascadeExpiryById.removeValue(forKey: existing.cascadeId)
                return nil
            }
            if shouldPreserveLocalSummaryDuringRefresh(existing, now: now) {
                return existing
            }
            if existing.isCloud, let oldestIncomingCloudDate, existing.updatedAt <= oldestIncomingCloudDate {
                return existing.withoutLostRun()
            }
            let key = Self.projectionHostKey(
                isCloud: existing.isCloud,
                instanceId: existing.originInstanceUuid,
                hostname: existing.originHostName,
                fallbackHostId: updatedHost.instanceId,
                fallbackHostName: updatedHost.hostname
            )
            return refreshedSummaryHostKeys.contains(key) ? nil : existing
        }
        let preservedOfflineProjects = existingProjectsBeforeConnect.filter { existing in
            let key = Self.projectionHostKey(
                isCloud: existing.runtime == .cloud,
                instanceId: existing.originInstanceUuid,
                hostname: existing.hostName,
                fallbackHostId: updatedHost.instanceId,
                fallbackHostName: updatedHost.hostname
            )
            return !refreshedWorkspaceHostKeys.contains(key)
        }
        let preservedOfflineWorkspaces = existingWorkspacesBeforeConnect.filter { existing in
            let key = Self.projectionHostKey(
                isCloud: existing.isCloud,
                instanceId: existing.originInstanceUuid,
                hostname: existing.originHostName,
                fallbackHostId: updatedHost.instanceId,
                fallbackHostName: updatedHost.hostname
            )
            return !refreshedWorkspaceHostKeys.contains(key)
        }

        let enrichedHandshakeWorkspaces: [WorkspaceInfo] = handshake.workspaces.map { ws in
            guard ws.activeBranch.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
                return ws
            }
            let normalizedWsUri = AntigravityCloudDetector.normalizeWorkspaceURI(ws.workspaceUri, isCloud: ws.isCloud).lowercased()
            let priorWs = existingWorkspacesBeforeConnect.first { prior in
                prior.isCloud == ws.isCloud
                    && AntigravityCloudDetector.normalizeWorkspaceURI(prior.workspaceUri, isCloud: prior.isCloud).lowercased() == normalizedWsUri
                    && (ws.originInstanceUuid == nil || prior.originInstanceUuid == nil || ws.originInstanceUuid == prior.originInstanceUuid)
            }
            let priorProj = existingProjectsBeforeConnect.first { prior in
                !prior.isNoProject
                    && (prior.runtime == .cloud) == ws.isCloud
                    && AntigravityCloudDetector.normalizeWorkspaceURI(prior.workspaceUri, isCloud: ws.isCloud).lowercased() == normalizedWsUri
                    && (ws.originInstanceUuid == nil || prior.originInstanceUuid == nil || ws.originInstanceUuid == prior.originInstanceUuid)
            }
            let cachedBranch = ws.isCloud
                ? nil
                : cachedRepoBranches(forRepoUri: ws.workspaceUri, instanceUuid: ws.originInstanceUuid)?.currentBranchName
            let preservedBranch = [cachedBranch, priorWs?.activeBranch, priorProj?.activeBranch]
                .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .first(where: { !$0.isEmpty }) ?? ""
            var copy = ws
            copy.activeBranch = preservedBranch
            if !copy.worktrees.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
                if let priorWt = priorWs?.worktrees, priorWt.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
                    copy.worktrees = priorWt
                } else if let priorWt = priorProj?.worktrees, priorWt.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
                    copy.worktrees = priorWt
                } else if !preservedBranch.isEmpty {
                    copy.worktrees = [preservedBranch]
                }
            }
            return copy
        }
        let mergedWorkspaces = enrichedHandshakeWorkspaces + preservedOfflineWorkspaces
        if mergedWorkspaces != workspaces {
            workspaces = mergedWorkspaces
        }

        var sortedSummaries = (mergedIncomingSummaries + preservedOfflineSummaries).sorted { lhs, rhs in
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.cascadeId < rhs.cascadeId
        }
        let preservedCloudProjects = preservedOfflineProjects.filter { $0.runtime == .cloud && !$0.isNoProject }
        let nextProjects = Self.reconcileLiveProjects(
            workspaces: mergedWorkspaces,
            summaries: &sortedSummaries,
            existingProjects: preservedOfflineProjects,
            hostName: updatedHost.hostname,
            cloudProjects: handshake.cloudProjects.isEmpty ? preservedCloudProjects : handshake.cloudProjects
        )
        if sortedSummaries != summaries {
            summaries = sortedSummaries
        }
        if nextProjects != projects {
            projects = nextProjects
        }
        if !wasAlreadyPaired && Self.esddFixtureProjectIds.contains(selectedProjectId) {
            selectedProjectId = ""
            selectedWorkspaceUri = ""
            selectedProjectIsFallback = true
        } else if selectedProjectId.isEmpty {
            selectedProjectIsFallback = true
        }
        reconcileSelectedProjectForCurrentHostScope()
        let isEditingPendingDraft: Bool = {
            guard wasAlreadyPaired, pendingDraftConversation != nil, activeCascadeId.isEmpty else {
                return false
            }
            if case .cascadeChat(let routeCid) = activeRoute {
                return routeCid.isEmpty
            }
            return false
        }()
        var isViewingActiveChat: Bool = {
            if case .cascadeChat(let routeCid) = activeRoute, !routeCid.isEmpty {
                return routeCid == activeCascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(routeCid, activeCascadeId)
            }
            return false
        }()
        if !isEditingPendingDraft && (activeCascadeId.isEmpty || (!isViewingActiveChat && !sortedSummaries.contains(where: { $0.cascadeId == activeCascadeId }))) {
            activeCascadeId = sortedSummaries.first?.cascadeId ?? ""
            if case .cascadeChat(let routeCid) = activeRoute, !routeCid.isEmpty {
                isViewingActiveChat = routeCid == activeCascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(routeCid, activeCascadeId)
            } else {
                isViewingActiveChat = false
            }
        }

        // Clear offline ESDD demo state when transitioning out of demo mode, while keeping any cached steps read during cold-start
        if !wasAlreadyPaired {
            stepsByCascadeId = [:]
        } else {
            for fixtureId in Self.esddFixtureCascadeIds {
                stepsByCascadeId.removeValue(forKey: fixtureId)
            }
        }
        settledEmptyTitleCascadeIds.removeAll()
        preloadAttemptedAtByCascadeId.removeAll()
        unreadablePreloadCascadeIds.removeAll()
        syncedConfigCascadeIds.removeAll()
        activeArtifacts = []
        selectedArtifactPath = ""
        planComments = []
        conversationOverview = ConversationOverviewSnapshot()
        liveSwarmBoardByCascadeId = [:]
        isRefreshingSwarmBoard = false
        swarmBoardFailure = nil
        activeTurnDiffs = []
        turnDiffLoadFailure = nil
        artifactsLoadFailure = nil
        modelCatalogFailure = nil
        hasReadArtifacts = false
        let shouldPreserveActiveComposer = isEditingPendingDraft || (wasAlreadyPaired && isViewingActiveChat)
        if !shouldPreserveActiveComposer {
            pendingDraftConversation = nil
            // Pictures and files from the phone stay; mentions belong to the computer that was connected before.
            composerAttachments = composerAttachments.filter(\.isAboveTextAttachment)
            if !wasAlreadyPaired {
                hydratePersistedComposerDrafts()
            } else {
                withSuppressedDraftPersistence {
                    composerDraft = savedDraftObject(forCascadeId: activeCascadeId)
                }
            }
        }
        if !handshake.summaries.isEmpty {
            _ = launchResumeTimeline.markMilestone(
                LaunchResumeTimeline.stageSummaryFirstFrame,
                targetHostId: updatedHost.instanceId
            )
        }
        if !handshake.workspaces.isEmpty {
            launchResumeTimeline.recordHydrationDone(domain: "workspaces", succeeded: true)
        }
        if lastFailedSendByCascadeId[activeCascadeId] == nil {
            stepLoadErrorText = nil
        }
        automationsErrorText = nil
        isAutomationsAuthExpired = false
        resetCloudTriggerAuthState()
        resetAutomationReadStatus()
        if !wasAlreadyPaired {
            automations = []
        }

        let keysToPersist = refreshedSummaryHostKeys.union(refreshedWorkspaceHostKeys)
        let isCloudRelay = updatedHost.channel == .cloudRelay
        let shouldRefreshAutomations = (selectedTab == .automations) || (!isVerificationMode && !shouldShedAuxiliaryMetadata(forTarget: updatedHost.instanceId, isScreenVisible: selectedTab == .automations))
        let refreshAutomationsSilently = (selectedTab != .automations)
        let needsDeferredInitialSync = (hostOnline || (isCloudRelay && cloudOnline))
            && (!handshake.initialSyncCompleted || hasIncompleteSummarySync || (handshake.summaries.isEmpty && handshake.workspaces.isEmpty))
        let postConnectGeneration = hostSwitchGeneration
        Task { [weak self] in
            guard let self else { return }
            // When initial handshake deferred workspaces/summaries sync, finish that critical sync first
            // before saturating the single Cloud Relay Desktop WebChannel tunnel with non-critical
            // background metadata RPCs (profile, permissions, model catalog, automations).
            if needsDeferredInitialSync {
                await withTaskGroup(of: Void.self) { initGroup in
                    if !keysToPersist.isEmpty {
                        initGroup.addTask { [weak self] in
                            await self?.persistHostProjections(refreshedHostKeys: keysToPersist)
                        }
                    }
                    initGroup.addTask { [weak self] in
                        await self?.refreshWorkspacesAndSummaries(
                            forceFullSync: true,
                            includeAutomations: false,
                            skipRelayMetadataProbe: isCloudRelay,
                            targetScope: hostOnline ? nil : .antigravityCloud
                        )
                    }
                }
                guard !Task.isCancelled, self.hostSwitchGeneration == postConnectGeneration else { return }
            }
            let shouldLaunchDeferredAutomations = shouldRefreshAutomations
                && (!needsDeferredInitialSync || (self.lastAutomationsSyncAt == nil && !self.isLoadingAutomations))
            await withTaskGroup(of: Void.self) { group in
                if !needsDeferredInitialSync && !keysToPersist.isEmpty {
                    group.addTask { [weak self] in
                        await self?.persistHostProjections(refreshedHostKeys: keysToPersist)
                    }
                }
                if isCloudRelay {
                    group.addTask { [weak self] in
                        await self?.backfillNextCloudConversationsPageIfNeeded()
                    }
                }
                if hostOnline {
                    group.addTask { [weak self] in
                        await self?.refreshUserProfile()
                    }
                    group.addTask { [weak self] in
                        await self?.refreshPermissionSettings()
                    }
                    group.addTask { [weak self] in
                        await self?.refreshModelCatalog()
                    }
                    if shouldLaunchDeferredAutomations {
                        group.addTask { [weak self] in
                            await self?.refreshAutomations(silent: refreshAutomationsSilently)
                        }
                    }
                    group.addTask { [weak self] in
                        await self?.replayPendingOutbox()
                        _ = await self?.flushPendingMarkReadRecords()
                    }
                } else if isCloudRelay && cloudOnline {
                    group.addTask { [weak self] in
                        await self?.refreshModelCatalog()
                    }
                    if shouldLaunchDeferredAutomations {
                        group.addTask { [weak self] in
                            await self?.refreshAutomations(silent: refreshAutomationsSilently)
                        }
                    }
                    group.addTask { [weak self] in
                        await self?.replayPendingOutbox()
                        _ = await self?.flushPendingMarkReadRecords()
                    }
                } else if isCloudRelay && shouldLaunchDeferredAutomations {
                    group.addTask { [weak self] in
                        await self?.refreshAutomations(silent: refreshAutomationsSilently)
                    }
                }
            }
        }

        startKmpConnectionStateSubscriptionIfNeeded()
        startSummarySubscriptionStream(isFullSyncUnderway: needsDeferredInitialSync)
        let canSyncActiveChat = hostOnline
            || isSummaryHostOnline(activeSummary)
            || (isActiveSessionCloud && isCloudRelay && cloudOnline && isDeviceNetworkReachable)
        if canSyncActiveChat && !activeCascadeId.isEmpty && isViewingActiveChat {
            syncStepsForCascade(
                activeCascadeId,
                pollUntilIdle: true,
                forceRefresh: false,
                bypassIdleCache: true,
                showLatestSyncIndicator: isSyncingLatestSteps
            )
        } else {
            isLoadingSteps = false
            isSyncingLatestSteps = false
        }
        if hostOnline {
            scheduleConversationPreload()
        }
    }

    /// Queries the connected host via `GetUserStatus` (KMP-first when attached, falling back to
    /// `AntigravityRPCClient` ONLY when KMP does not support native user profile).
    public func refreshUserProfile() async {
        guard !isVerificationMode || hasPairedBackend || isLiveBackendConnected else { return }
        let target = activeLocalOriginInstanceUuid
        if userDisplayName == nil {
            // While the name is missing, this small read also goes out on a slow link and in Low Power
            // Mode. The first handshake counts as the link's response time, so after a slow one the
            // greeting would otherwise stay without a name.
            guard !isNetworkingSuspended, isDeviceNetworkReachable,
                  kmpEngine?.shouldAdmitRequest(hostId: target, isInteractiveOrEssential: true) ?? true else { return }
        } else if shouldShedAuxiliaryMetadata(forTarget: target) {
            return
        }
        let knownLocalCloudHostOffline = activeHost.channel == .cloudRelay
            && !isLiveBackendConnected
            && !hasAnyOnlineLocalHost
            && (!availableRelayInstances.isEmpty || activeHost.instanceId != "unpaired")
        if knownLocalCloudHostOffline {
            return
        }
        let generation = hostSwitchGeneration
        var resolvedName: String? = nil
        if let engine = kmpEngine {
            resolvedName = await engine.fetchUserDisplayName()
        }
        let fallbackReason = Self.classifyKmpFallbackReason(
            hasKmpEngine: kmpEngine != nil,
            kmpSupportsCapability: kmpEngine?.supportsNativeUserProfile ?? false,
            kmpHasActiveClient: kmpEngine?.hasActiveBackendClient ?? false,
            returnedEmptyOrNil: resolvedName == nil
        )
        if resolvedName == nil,
           fallbackReason.allowsSwiftRpcFallback,
           let client = rpcClient {
            resolvedName = await client.fetchUserProfile()?.displayName
        }
        // A late answer must not bring back the name after a disconnect.
        guard hostSwitchGeneration == generation else { return }
        // The same answer tells the computer's version, which a handshake without a relay does not have.
        await refreshHostCapabilitiesFromClient()
        guard hostSwitchGeneration == generation else { return }
        if let clean = UserGreetingFormatter.formatGreetingName(resolvedName) {
            userDisplayName = clean
            if !isVerificationMode {
                preferencesStore.set(clean, forKey: Self.userDisplayNameDefaultsKey)
            }
        }
    }
}
