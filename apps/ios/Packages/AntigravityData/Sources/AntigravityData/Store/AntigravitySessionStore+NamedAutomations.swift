import Foundation

/// An automation that the agent has just made is known only to its computer, and nobody has opened the Automations page
/// since. So when a finished reply speaks of one, that computer is asked for its list, once for each reply.
extension AntigravitySessionStore {
    /// Changes when there may be a reply to look at: another conversation, the end of a turn, a computer that is back.
    public struct NamedAutomationsLook: Hashable, Sendable {
        let cascadeId: String
        /// `nil` while nobody can be asked or the turn goes on.
        let lastStepIndex: Int?
        /// How often the list has lost the automations of a computer.
        let losses: Int
    }

    public var namedAutomationsLook: NamedAutomationsLook {
        NamedAutomationsLook(
            cascadeId: activeCascadeId,
            lastStepIndex: canReadNamedAutomations ? activeSteps.last?.stepIndex : nil,
            losses: namedAutomationLosses
        )
    }

    /// Asks when a finished reply of the open conversation names an automation that isn't known, or known only from a list
    /// that is older than the reply. Nothing is asked twice for the same reply.
    public func readAutomationsNamedInReplies() async {
        guard canReadNamedAutomations else { return }
        let cascadeId = activeCascadeId
        let selection = chatSelectionGeneration
        let computer = openConversationComputerId
        let lookedAt = lookedAtForAutomations[computer] ?? []
        let replies = activeSteps.filter {
            $0.status == .done && $0.finalReplyText != nil && !lookedAt.contains(Self.replyKey($0, in: cascadeId))
        }
        guard !replies.isEmpty else { return }
        let keys = Set(replies.map { Self.replyKey($0, in: cascadeId) })
        lookedAtForAutomations[computer] = lookedAt.union(keys)

        let readAt = automationsReadAt(of: computer)
        let known = automations
        let namesOne = await Task.detached(priority: .utility) {
            replies.contains { reply in
                guard let text = reply.finalReplyText, !Self.isList(readAt, newerThan: reply) else { return false }
                // One that is known on another computer counts, too: this computer may have its own.
                return AutomationMentions.speaksOfOne(text) || !AutomationMentions.allNamed(in: text, from: known).isEmpty
            }
        }.value
        guard namesOne else { return }
        // The cache belongs to the computer, but an error and its Retry belong only to this visit.
        let stillViewing: @MainActor () -> Bool = { [weak self] in
            guard let self else { return false }
            return !Task.isCancelled && self.chatSelectionGeneration == selection &&
                self.activeCascadeId == cascadeId && self.openConversationComputerId == computer
        }
        guard stillViewing(), await readAutomations(of: computer, stillViewing: stillViewing) else {
            lookedAtForAutomations[computer]?.subtract(keys)
            return
        }
    }

    /// The list has lost the automations of `computers`, so a reply that names one has to ask again. The open one does so
    /// at once.
    func forgetNamedAutomationReads(of computers: Set<String>) {
        guard !computers.isEmpty else { return }
        for computer in computers {
            lookedAtForAutomations[computer] = nil
            namedAutomationsReadAt[computer] = nil
        }
        namedAutomationLosses += 1
    }

    // MARK: - Private

    /// The clocks of phone and computer differ. A list has to be this much newer to count as newer.
    private nonisolated static let clockTolerance: TimeInterval = 300

    private var canReadNamedAutomations: Bool {
        (hasPairedBackend || isLiveBackendConnected) && !(isVerificationMode && !isLiveBackendConnected)
            && !isNetworkingSuspended && isDeviceNetworkReachable && isOpenConversationHostOnline
            && !isCascadeStreaming && pendingWaitingStep == nil
    }

    /// The computer whose automations a reply in the open conversation speaks of.
    public var openConversationComputerId: String {
        if isOpenConversationInCloud { return DirectOnePlatformCodec.cloudTriggerOriginUuid }
        let id = activeSummary?.originInstanceUuid ?? openConversationProject?.originInstanceUuid ?? ""
        return id.isEmpty ? activeHost.instanceId : id
    }

    /// When the list of `computer` was last asked for, here or by the Automations page.
    private func automationsReadAt(of computer: String) -> Date? {
        var isOnPage = !unavailableAutomationHosts.contains { $0.instanceUuid == computer }
        if case .localHost(let id, _) = selectedHostScope { isOnPage = isOnPage && id == computer }
        return [namedAutomationsReadAt[computer], isOnPage ? lastAutomationsSyncAt : nil].compactMap { $0 }.max()
    }

    private nonisolated static func isList(_ readAt: Date?, newerThan reply: CascadeStep) -> Bool {
        guard let readAt else { return false }
        let saidAt = reply.completedAt ?? reply.createdAt
        return saidAt.timeIntervalSince1970 > 1 && readAt.timeIntervalSince(saidAt) > clockTolerance
    }

    /// With what was said: after an undo another reply takes the same number.
    private nonisolated static func replyKey(_ reply: CascadeStep, in cascadeId: String) -> String {
        "\(cascadeId)#\(reply.stepIndex)#\(reply.finalReplyText?.hashValue ?? 0)"
    }

    /// After Pause or Resume. Home can show another computer, whose list would take this automation away.
    func readAutomationsAfterChange(of originInstanceUuid: String?) async {
        await readAutomations(of: automationComputerId(originInstanceUuid))
    }

    /// `false` when nobody could be asked. An answer that fails says so once, with Retry.
    @discardableResult
    private func readAutomations(
        of computer: String, isUserWaiting: Bool = false,
        stillViewing: @escaping @MainActor () -> Bool = { true }
    ) async -> Bool {
        guard !isNetworkingSuspended, isDeviceNetworkReachable else { return false }
        let askedAt = Date()
        let generation = automationsReadGeneration
        do {
            let answer = try await Self.requestAutomations(
                engine: kmpEngine,
                client: rpcClient,
                includeAllOnlineLocalHosts: false,
                targetInstanceUuid: computer,
                isUserWaiting: isUserWaiting
            )
            // Another set of computers since then: what was asked is no longer the question.
            guard let list = answer?.list, generation == automationsReadGeneration else { return false }
            if let missing = list.unavailableHosts.first(where: { $0.instanceUuid == computer }) {
                if missing.isOffline { return false }
                guard stillViewing() else { return false }
                postFailedAutomations(of: computer, stillViewing: stillViewing)
                return true
            }
            namedAutomationsReadAt[computer] = askedAt
            let shown = Self.reconcileAutomations(
                list.items(of: isActiveHost(computer) ? [computer, ""] : [computer], replacingIn: automations),
                with: summaries
            )
            automations = shown
            let storeRef = projectionStore
            Task { await storeRef.saveAutomations(shown) }
        } catch where Self.isAutomationCancellationError(error) {
            return false
        } catch {
            guard generation == automationsReadGeneration else { return false }
            // It has no automations at all, and their page says so.
            if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { return true }
            // An expired sign-in has a notice of its own.
            if !recordExpiredSignIn(error) {
                guard stillViewing() else { return false }
                postFailedAutomations(of: computer, stillViewing: stillViewing)
            }
        }
        return true
    }

    private func isActiveHost(_ computer: String) -> Bool { computer == activeHost.instanceId }

    private func postFailedAutomations(of computer: String, stillViewing: @escaping @MainActor () -> Bool) {
        postActionFeedback(.failedAutomations(), onAction: { [weak self] in
            Task { @MainActor [weak self] in
                guard let self, stillViewing() else { return }
                let generation = automationsReadGeneration
                // The phone or the computer is away: whoever taps Retry hears it again.
                if await !readAutomations(of: computer, isUserWaiting: true, stillViewing: stillViewing),
                   generation == automationsReadGeneration, stillViewing() {
                    postFailedAutomations(of: computer, stillViewing: stillViewing)
                }
            }
        })
    }
}

extension AutomationListResult {
    /// The answer of one computer in place of what `previous` had for it. `origins`: how its automations name it.
    func items(of origins: Set<String>, replacingIn previous: [AutomationItem]) -> [AutomationItem] {
        let answered = Set(items.map { [$0.originInstanceUuid ?? "", $0.id] })
        let others = previous.filter { item in
            let origin = item.originInstanceUuid ?? ""
            return !origins.contains(origin) && !answered.contains([origin, item.id])
        }
        return others + items
    }
}
