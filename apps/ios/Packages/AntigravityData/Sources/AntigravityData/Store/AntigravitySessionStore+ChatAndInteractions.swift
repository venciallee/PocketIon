import Foundation

/// Composer actions, message queueing, step expansion, biometric approvals, structured questions, /btw, overview, and voice mode.
extension AntigravitySessionStore {
    // MARK: - Add Context & Composer Actions (`UE07`, `UE08`, `UE09`)

    public func toggleContextCandidate(_ candidateId: String) {
        guard let idx = contextCandidates.firstIndex(where: { $0.id == candidateId }) else { return }
        contextCandidates[idx].isSelected.toggle()
    }

    public func applySelectedContextToComposer() {
        for candidate in contextCandidates where candidate.isSelected {
            if candidate.isActionTrigger {
                if !composerDraftText.hasPrefix(candidate.chipLabel) {
                    composerDraftText = "\(candidate.chipLabel) \(composerDraftText)".trimmingCharacters(in: .whitespaces)
                }
            } else if !composerAttachments.contains(where: { $0.label == candidate.chipLabel }) {
                composerAttachments.append(
                    ComposerAttachmentChip(
                        id: "chip-\(candidate.id)",
                        kind: candidate.attachmentKind,
                        label: candidate.chipLabel,
                        targetUri: "antigravity://context/\(candidate.id)"
                    )
                )
            }
        }
        presentedSheet = nil
    }

    public func applySlashCommand(_ item: SlashCommandItem) {
        if !item.insertsDraftOnSelection {
            composerDraftText = ""
            isSlashPopupDismissedManually = false
            _ = executeImmediateSlashClientAction(item)
            return
        }
        let ref = ComposerNameRef.fromSlashCommand(item)
        let snap = composerDraft.toAttachmentSnapshot()
        let endCursor = (snap.text as NSString).length
        if case .slash(_, let start, let endExclusive) = composerDraft.activeTrigger(atAttachmentCursor: endCursor) {
            composerDraft = composerDraft.picking(ref, replacingAttachmentRange: start, endExclusive: endExclusive).draft
        } else {
            composerDraft = composerDraft.insertingFromSheet(ref, atAttachmentCursor: nil, wasTouched: false).draft
        }
        isSlashPopupDismissedManually = true
    }

    /// Executes client-side utility slash commands (`/new`, `/clear`, `/model`, `/mode`, `/permissions`, `/feedback`).
    /// Returns `true` if handled locally without sending a prompt message to the backend.
    @discardableResult
    public func executeImmediateSlashClientAction(_ item: SlashCommandItem, rawDraft: String? = nil) -> Bool {
        guard item.executionKind == .clientAction else { return false }
        switch item.command.lowercased() {
        case "/model":
            presentedSheet = .modelAndMode
            return true
        case "/permissions":
            presentedSheet = .permissionsPreset
            return true
        case "/feedback":
            let initialTitle = rawDraft.flatMap { SlashCommandItem.extractFeedbackInitialTitle(from: $0) }
            presentedSheet = .feedbackIssue(initialTitle: initialTitle)
            return true
        case "/new":
            composerAttachments.removeAll()
            let targetProj = selectedProjectId.isEmpty
                ? (projects.first(where: { projectMatchesHostScope($0) && !$0.isNoProject })?.id
                    ?? AntigravityCloudDetector.noProjectDisplayName)
                : selectedProjectId
            _ = createConversationInProject(targetProj)
            return true
        default:
            return false
        }
    }

    public func attachFileMention(_ filePath: String) {
        let fileName = (filePath as NSString).lastPathComponent
        let targetUri: String = {
            if selectedWorkspaceUri.hasPrefix("file://") {
                let prefix = selectedWorkspaceUri.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                return "\(prefix)/\(filePath)"
            }
            if isVerificationMode {
                return "file:///Users/dev/code/ledger-svc/\(filePath)"
            }
            let cleanPath = filePath.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            return "antigravity://file/\(cleanPath)"
        }()
        let chip = ComposerAttachmentChip(
            kind: .fileMention,
            label: "@\(fileName)",
            targetUri: targetUri
        )
        if !composerAttachments.contains(where: { $0.targetUri == chip.targetUri || $0.label == chip.label }) {
            composerAttachments.append(chip)
        }
        if let lastRange = composerDraftText.range(of: "@[^\\s]*$", options: .regularExpression) {
            composerDraftText.removeSubrange(lastRange)
        }
    }

    public func removeAttachment(_ chipId: String) {
        composerAttachments.removeAll { $0.id == chipId }
    }

    /// The error banner belongs to the open conversation. Another one shows its failure when opened.
    private func showSendFailure(_ message: String, in cascadeId: String) {
        guard isOpenConversation(cascadeId) else { return }
        stepLoadErrorText = Self.formatSendBannerMessage(message)
    }

    internal func isOpenConversation(_ cascadeId: String) -> Bool {
        let open = currentCascadeId(for: activeCascadeId)
        let id = currentCascadeId(for: cascadeId)
        return id == open || AntigravityCloudDetector.matchesCascadeIdentifier(id, open)
    }

    /// Follows a conversation after a message or an answer was sent to it. Only one can be followed,
    /// and the Watch can do this while another one is on screen here, so that one goes first.
    private func followAfterSending(
        _ cascadeId: String,
        pollUntilIdle: Bool,
        forceRefresh: Bool = false,
        bypassIdleCache: Bool = false,
        cancelInFlight: Bool = true
    ) {
        if !isOpenConversation(cascadeId) {
            if case .cascadeChat = activeRoute { return }
            if activeStepSyncCascadeId == activeCascadeId { return }
        }
        syncStepsForCascade(
            cascadeId,
            pollUntilIdle: pollUntilIdle,
            forceRefresh: forceRefresh,
            bypassIdleCache: bypassIdleCache,
            cancelInFlight: cancelInFlight
        )
    }

    /// - Parameter returnsToComposer: whether a refused message comes back in the composer. Left out, it does when it
    ///   was sent from there, and not when the composer was only lent for the send.
    @discardableResult
    public func sendCurrentDraft(
        bypassStreamingQueue: Bool = false,
        skipUpgradeWait: Bool = false,
        deliveryStrategyOverride: MessageDeliveryStrategy? = nil,
        clientMessageIdOverride: String? = nil,
        isRetryOfFailedSend: Bool = false,
        unconfirmedSinceStepIndex: Int? = nil,
        returnsToComposer: Bool? = nil
    ) -> Bool {
        let isSentFromComposer = !isApplyingPersistedDraftMutation
        let activeDraft = composerDraft
        let trimmed = activeDraft.plainText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !activeDraft.isBlank || !composerAttachments.isEmpty else { return false }

        let sendDraft = activeDraft.trimmedForSend()
        let combinedText = trimmed
        let draftPartsSnapshot = sendDraft.hasNames ? sendDraft.parts : []

        if !activeDraft.hasNames {
            if let clientCmd = SlashCommandItem.matchImmediateClientAction(for: trimmed) {
                if clientCmd.command.lowercased() != "/feedback" {
                    composerDraft = .empty
                }
                _ = executeImmediateSlashClientAction(clientCmd, rawDraft: trimmed)
                return true
            }
        }

        // Sent from the composer as it came back, it is the refused message again and not a second one.
        let refusedMessage: FailedSendSnapshot? = isSentFromComposer && clientMessageIdOverride == nil
            ? lastFailedSendByCascadeId[activeCascadeId].flatMap { isInComposer($0) ? $0 : nil }
            : nil

        let isActivelyStreamingMidTurn = !activeSteps.isEmpty
            && pendingDraftConversation == nil
            && isMidTurnStreamingForComposer

        var resolvedDeliveryStrategy: MessageDeliveryStrategy = deliveryStrategyOverride ?? .unspecified

        if !bypassStreamingQueue && isActivelyStreamingMidTurn && (hasPairedBackend || isLiveBackendConnected) && !isVerificationMode {
            let effectiveMidTurnStrategy = deliveryStrategyOverride ?? appearancePreferences.queuedMessageDeliveryStrategy
            if effectiveMidTurnStrategy == .whenIdle {
                if refusedMessage != nil { dismissFailedSend(for: activeCascadeId) }
                enqueueFollowUpMessage(
                    combinedText,
                    attachments: composerAttachments,
                    draftParts: draftPartsSnapshot,
                    clientMessageIdOverride: clientMessageIdOverride
                )
                composerDraft = .empty
                composerAttachments.removeAll()
                isAutoScrollPinnedToBottom = true
                userScrollToBottomNonce &+= 1
                return true
            }
            resolvedDeliveryStrategy = .nextInvocation
        } else if !bypassStreamingQueue && isActivelyStreamingMidTurn && deliveryStrategyOverride == .whenIdle {
            if refusedMessage != nil { dismissFailedSend(for: activeCascadeId) }
            enqueueFollowUpMessage(
                combinedText,
                attachments: composerAttachments,
                draftParts: draftPartsSnapshot,
                clientMessageIdOverride: clientMessageIdOverride
            )
            composerDraft = .empty
            composerAttachments.removeAll()
            isAutoScrollPinnedToBottom = true
            userScrollToBottomNonce &+= 1
            return true
        } else if resolvedDeliveryStrategy == .whenIdle && bypassStreamingQueue {
            resolvedDeliveryStrategy = .unspecified
        }

        if let refusedMessage {
            withdrawFailedSend(refusedMessage, for: activeCascadeId)
            return sendCurrentDraft(
                bypassStreamingQueue: true,
                skipUpgradeWait: skipUpgradeWait,
                deliveryStrategyOverride: resolvedDeliveryStrategy,
                clientMessageIdOverride: refusedMessage.clientMessageId,
                isRetryOfFailedSend: true
            )
        }

        let pastedTexts = composerAttachments.compactMap(\.decodedPromptTextItem)
        let assembledPrompt = LongText.assemblePrompt(typedText: combinedText, pastedTexts: pastedTexts)
        let messageBody: String = {
            if assembledPrompt.hasPastedTexts {
                return assembledPrompt.fullPromptText
            }
            if !combinedText.isEmpty {
                return combinedText
            }
            return FailedSendSnapshot.filesOnlyPrompt(composerAttachments)
        }()
        let wireMessageText = assembledPrompt.hasPastedTexts ? assembledPrompt.typedText : messageBody
        let optimisticUserInputItems: [UserInputItem] = {
            var items: [UserInputItem] = draftPartsSnapshot.isEmpty
                ? (assembledPrompt.hasPastedTexts ? [.text(assembledPrompt.typedText)] : [])
                : sendDraft.toUserInputItems()
            if assembledPrompt.hasPastedTexts {
                if !draftPartsSnapshot.isEmpty {
                    for pasted in pastedTexts {
                        items.append(.text("\n\(pasted)"))
                    }
                } else {
                    items = assembledPrompt.orderedTextItems
                }
            }
            return items
        }()
        let mentionLabels = composerAttachments.filter { !$0.isPastedText }.map(\.label)

        // Materialize an unsent pending draft conversation (e.g. Automations "Create with Prompt") only on Send.
        // If the target device is offline in paired live mode, block send cleanly without wiping user input or creating orphan sessions.
        var materializedDirectly = false
        if let draft = pendingDraftConversation, activeCascadeId.isEmpty {
            guard isPendingDraftTargetHostOnline else {
                let targetHostLabel = draft.isCloud
                    ? "Antigravity Cloud"
                    : resolvedHostName(forInstanceUuid: draft.originInstanceUuid, fallback: draft.originHostName)
                stepLoadErrorText = isDeviceNetworkReachable
                    ? "\(targetHostLabel) is offline. Switch to an online device or wait for it to reconnect."
                    : "No internet connection. Reconnect to send."
                return false
            }
            materializedDirectly = true
            pendingDraftConversation = nil
            let optimisticId = "cas-\(UUID().uuidString.prefix(8).lowercased())"
            let isExplicitCloudDraft = draft.isCloud || draft.projectSlug.lowercased().hasPrefix("cloud:")
            let draftTargetOriginUuid = isExplicitCloudDraft
                ? draft.originInstanceUuid
                : (draft.originInstanceUuid?.isEmpty == false ? draft.originInstanceUuid : activeLocalOriginInstanceUuid)
            let draftTargetOriginHostName = isExplicitCloudDraft
                ? "Antigravity"
                : ((draft.originHostName?.isEmpty == false && draft.originHostName != "Cloud")
                    ? draft.originHostName!
                    : activeHost.hostname)
            let project = resolveTargetProject(
                for: draft.projectSlug,
                isCloudOverride: isExplicitCloudDraft,
                preferredOriginUuid: draftTargetOriginUuid,
                preferredHostName: draftTargetOriginHostName,
                allowUnassignedMatch: true
            )
            let isUnassigned = (project?.isNoProject == true) || AntigravityCloudDetector.isNoProjectSlug(draft.projectSlug)
            let isCloudProj = isExplicitCloudDraft || (!isUnassigned && (project?.runtime == .cloud))
            let effectiveSlug: String = {
                if let project { return project.id }
                if isUnassigned {
                    let hasLocalNoProj = projects.contains(where: { $0.isNoProject && $0.runtime != .cloud })
                    if isCloudProj && hasLocalNoProj {
                        return "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                    }
                    return AntigravityCloudDetector.noProjectDisplayName
                }
                return draft.projectSlug
            }()
            let draftWorkspaceUri: String = {
                if isUnassigned { return "" }
                if let existingUri = project?.workspaceUri, !existingUri.isEmpty {
                    return existingUri
                }
                if hasPairedBackend || isLiveBackendConnected {
                    return ""
                }
                return isCloudProj ? "cloud://\(effectiveSlug)" : "file:///Users/dev/code/\(effectiveSlug)"
            }()
            let branch: String = {
                if isUnassigned { return "" }
                if let explicit = homeBranchSelectionByProjectId[effectiveSlug]?.branchName.trimmingCharacters(in: .whitespacesAndNewlines),
                   !explicit.isEmpty,
                   explicit != ProjectWorkspace.newWorktreeOptionKey {
                    return explicit
                }
                if !isCloudProj, !draftWorkspaceUri.isEmpty,
                   let live = cachedRepoBranches(forRepoUri: draftWorkspaceUri, instanceUuid: project?.originInstanceUuid)?.currentBranchName?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !live.isEmpty {
                    return live
                }
                return project?.activeBranch.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            }()
            let resolvedLocalProjId = (isUnassigned || isCloudProj) ? nil : project?.localProjectId
            let resolvedOriginUuid: String? = {
                if isCloudProj { return project?.originInstanceUuid }
                if !isUnassigned, let projUuid = project?.originInstanceUuid, !projUuid.isEmpty {
                    return projUuid
                }
                if let draftUuid = draftTargetOriginUuid, !draftUuid.isEmpty, draftUuid != "unpaired", draftUuid != "auto" {
                    return draftUuid
                }
                return activeLocalOriginInstanceUuid
            }()
            let resolvedOriginHostName: String = {
                if isCloudProj { return "Antigravity" }
                if !isUnassigned, let projHost = project?.hostName, !projHost.isEmpty, projHost != "Cloud" {
                    return projHost
                }
                if !draftTargetOriginHostName.isEmpty && draftTargetOriginHostName != "Cloud" {
                    return draftTargetOriginHostName
                }
                return resolvedHostName(forInstanceUuid: resolvedOriginUuid, fallback: activeHost.hostname)
            }()
            let effectiveTitle: String = {
                let bodyWithoutWorkflow: String = {
                    guard let wf = draft.workflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines),
                          !wf.isEmpty else { return trimmed }
                    if trimmed.lowercased() == wf.lowercased() { return "" }
                    if trimmed.lowercased().hasPrefix("\(wf.lowercased()) ") {
                        return String(trimmed.dropFirst(wf.count)).trimmingCharacters(in: .whitespacesAndNewlines)
                    }
                    return trimmed
                }()
                let isDefaultGuided = (bodyWithoutWorkflow == draft.defaultGuidedPrompt)
                if !bodyWithoutWorkflow.isEmpty && !isDefaultGuided && draft.title == "New Automation" {
                    return String(bodyWithoutWorkflow.prefix(48))
                }
                return draft.title
            }()
            let newSummary = CascadeSummary(
                cascadeId: optimisticId,
                title: effectiveTitle,
                projectSlug: effectiveSlug,
                workspaceUri: draftWorkspaceUri,
                branchName: branch,
                status: .inProgress,
                stepCount: 1,
                currentStepIndex: 1,
                totalSteps: 1,
                updatedAt: Date(),
                statusSubtitle: "Running · Step 1 of 1",
                isPinned: displayOptions.autoPinOnMessage,
                isArchived: false,
                isUnread: false,
                modelLabel: selectedModelConfig.displayName,
                lastMessagePreview: messageBody,
                isCloud: isCloudProj,
                cloudProjectId: isUnassigned ? nil : project?.cloudProjectId,
                localProjectId: resolvedLocalProjId,
                originInstanceUuid: resolvedOriginUuid,
                originHostName: resolvedOriginHostName
            )
            summaries.removeAll { $0.cascadeId == newSummary.cascadeId }
            summaries.insert(newSummary, at: 0)
            if hasPairedBackend || isLiveBackendConnected {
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
            stepsByCascadeId[optimisticId] = []
            if !isVerificationMode {
                resetConversationReviewAndOverviewState()
            }
            activeCascadeId = optimisticId
            selectedProjectId = summaries.first(where: { $0.cascadeId == optimisticId })?.projectSlug ?? effectiveSlug
            selectedWorkspaceUri = draftWorkspaceUri
        }
        _ = skipUpgradeWait
        notifyUserTaskDispatched()

        let isBrandNewOptimisticSession = materializedDirectly
            || locallyCreatedEmptyCascadeIds.contains(activeCascadeId)
            || (activeCascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(activeCascadeId))
        let existingSummaryBeforeSend = summaries.first(where: { $0.cascadeId == activeCascadeId })
        let knownStepCountBeforeSend = isBrandNewOptimisticSession ? 0 : (existingSummaryBeforeSend?.stepCount ?? 0)
        var currentSteps = stepsByCascadeId[activeCascadeId] ?? []
        let confirmedSteps = confirmedServerSteps(for: activeCascadeId)
        if !confirmedSteps.isEmpty && confirmedServerStepsByCascadeId[activeCascadeId] == nil {
            confirmedServerStepsByCascadeId[activeCascadeId] = confirmedSteps
        }
        let hasNoPriorServerTurns: Bool = {
            if confirmedSteps.isEmpty {
                return knownStepCountBeforeSend <= 0
            }
            return confirmedSteps.allSatisfy { $0.type == .userInput } && knownStepCountBeforeSend <= confirmedSteps.count
        }()
        let confirmedMaxIndex = confirmedSteps.map(\.stepIndex).max() ?? -1
        let preExistingUserStepIndices = Set(confirmedSteps.filter { $0.type == .userInput }.map(\.stepIndex))
        let baselineMaxStepIndex: Int = {
            // Strictly derive baseline from confirmed server steps when available so a stale or inflated
            // summary `stepCount` can never push `baselineMaxStepIndex` past the server's real user stepIndex.
            if !confirmedSteps.isEmpty {
                return confirmedMaxIndex
            }
            return max(-1, knownStepCountBeforeSend - 1)
        }()
        // An unconfirmed message has to be looked up from the position where it was first sent.
        let firstSentBaseline = unconfirmedSinceStepIndex.map { $0 - 1 } ?? baselineMaxStepIndex
        let nextIndex = max(
            baselineMaxStepIndex + 1,
            (currentSteps.map(\.stepIndex).max() ?? -1) + 1
        )
        let clientMessageId: String = {
            if let explicit = clientMessageIdOverride?.trimmingCharacters(in: .whitespacesAndNewlines),
               !explicit.isEmpty {
                return explicit
            }
            return "msg-\(UUID().uuidString.lowercased())"
        }()
        if (hasPairedBackend || isLiveBackendConnected) && !activeCascadeId.isEmpty {
            if inFlightClientMessageIds.contains(clientMessageId) {
                messageDeliveryDiagnostics.recordRetrySuppressed(
                    clientMessageId: clientMessageId,
                    cascadeId: activeCascadeId,
                    reason: "already_in_flight"
                )
                messageDeliveryDiagnostics.recordAnomaly(
                    kind: .concurrentSendSameId,
                    cascadeId: activeCascadeId,
                    clientMessageId: clientMessageId,
                    detail: "send_current_draft"
                )
                return false
            }
            if isClientMessageConfirmed(clientMessageId, for: activeCascadeId) {
                messageDeliveryDiagnostics.recordRetrySuppressed(
                    clientMessageId: clientMessageId,
                    cascadeId: activeCascadeId,
                    reason: "already_confirmed"
                )
                return true
            }
        }
        let normalizedPrompt = Self.normalizeOptimisticPrompt(messageBody)
        stepLoadErrorText = nil
        clearFailedSend(for: activeCascadeId, clientMessageId: clientMessageId)

        let now = Date()
        let nowMs = Int64(now.timeIntervalSince1970 * 1000.0)
        let optimisticMedia = composerAttachments.enumerated().compactMap { idx, chip in
            StepMediaAttachment.fromComposerChip(chip, index: idx)
        }
        let sendModelConfig = effectiveModelConfig(for: activeCascadeId)
        let isLiveOptimistic = hasComputerToAsk && !activeCascadeId.isEmpty
        let userStep = CascadeStep(
            cascadeId: activeCascadeId,
            stepIndex: nextIndex,
            type: .userInput,
            status: .done,
            createdAt: now,
            userInput: messageBody,
            userInputItems: optimisticUserInputItems,
            attachedMentions: mentionLabels,
            attachedMedia: optimisticMedia,
            isQueuedInOutbox: false,
            deliveryStrategy: resolvedDeliveryStrategy,
            recordedExecutionMode: sendModelConfig.mode,
            recordedModelId: sendModelConfig.modelId,
            clientMessageId: clientMessageId,
            localDisplayId: clientMessageId,
            isOptimisticLocal: isLiveOptimistic
        )
        if isLiveOptimistic {
            let expiryInterval: TimeInterval = resolvedDeliveryStrategy.isSteer ? 300 : 90
            let sendSeq = allocateSendSequence()
            let identity = MessageIdentity(
                clientMessageId: clientMessageId,
                hostId: activeMessageHostScope(for: activeCascadeId),
                cascadeId: activeCascadeId,
                createdAtMs: nowMs,
                sendSequence: sendSeq,
                localDisplayId: clientMessageId
            )
            let pendingTurn = PendingMessageRecord(
                identity: identity,
                baselineMaxStepIndex: baselineMaxStepIndex,
                preExistingUserStepIndices: preExistingUserStepIndices,
                normalizedPrompt: normalizedPrompt,
                attachmentSignature: AttachmentMatchSignature.fromStep(userStep),
                isBrandNewSession: isBrandNewOptimisticSession,
                deliveryState: .sending,
                step: userStep,
                expiresAt: now.addingTimeInterval(expiryInterval),
                baselineMinLoadedStepIndex: confirmedSteps.map(\.stepIndex).min(),
                baselineFromConfirmedSteps: !confirmedSteps.isEmpty
            )
            if pendingOptimisticTurnsByCascadeId[activeCascadeId]?.contains(where: { $0.clientMessageId == clientMessageId }) == true {
                messageDeliveryDiagnostics.recordAnomaly(
                    kind: .duplicateClientMessageId,
                    cascadeId: activeCascadeId,
                    clientMessageId: clientMessageId,
                    detail: "send_current_draft_pending"
                )
            } else {
                pendingOptimisticTurnsByCascadeId[activeCascadeId, default: []].append(pendingTurn)
            }
            messageDeliveryDiagnostics.recordCreate(
                clientMessageId: clientMessageId,
                cascadeId: activeCascadeId,
                attachmentsCount: composerAttachments.count,
                baselineStepIndex: baselineMaxStepIndex,
                nowMs: nowMs
            )
            messageDeliveryDiagnostics.recordOptimisticInsert(
                clientMessageId: clientMessageId,
                cascadeId: activeCascadeId,
                displayId: clientMessageId,
                nowMs: nowMs
            )
        }
        currentSteps.append(userStep)
        if !activeCascadeId.isEmpty {
            syncedConfigCascadeIds.insert(activeCascadeId)
        }

        // Only synthesize ESDD offline mock response when NO backend is paired (`!hasPairedBackend && !isLiveBackendConnected`)
        let demoReply = demoReply(to: userStep, after: Array(currentSteps.dropLast()))
        var optimisticAssistantStep: CascadeStep? = demoReply
        if let demoReply { currentSteps.append(demoReply) }
        if !hasPairedBackend && !isLiveBackendConnected {
            let assistantStep = CascadeStep(
                cascadeId: activeCascadeId,
                stepIndex: nextIndex + 1,
                type: .plannerResponse,
                status: .inProgress,
                createdAt: Date(),
                plannerResponse: PlannerResponsePayload(
                    response: "Running in `\(sendModelConfig.mode.rawValue)` mode with `\(sendModelConfig.displayName)` (`\(sendModelConfig.agentPersona)` agent)...",
                    thinking: "Evaluating prompt with \(mentionLabels.count) context chips on branch \(activeSummary?.branchName ?? "main").",
                    thinkingDurationSeconds: 2.0,
                    referencedFiles: composerAttachments.map(\.targetUri)
                )
            )
            optimisticAssistantStep = assistantStep
            currentSteps.append(assistantStep)
        }
        stepsByCascadeId[activeCascadeId] = currentSteps
        if var cachedItems = displayItemsCacheByCascadeId[activeCascadeId] {
            let previousItems = cachedItems
            let userDisplayItem = CascadeDisplayItem.single(userStep)
            if cachedItems.last?.id != userDisplayItem.id {
                cachedItems.append(userDisplayItem)
            }
            if let assistantStep = optimisticAssistantStep {
                let assistantDisplayItem = CascadeDisplayItem.single(assistantStep)
                if cachedItems.last?.id != assistantDisplayItem.id {
                    cachedItems.append(assistantDisplayItem)
                }
            }
            displayItemsCacheByCascadeId[activeCascadeId] = cachedItems
            appendToFoldedTimeline(for: activeCascadeId, from: previousItems, to: cachedItems)
            displayItemsRevisionByCascadeId[activeCascadeId] = (displayItemsRevisionByCascadeId[activeCascadeId] ?? 0) &+ 1
        }
        locallyCreatedEmptyCascadeIds.remove(activeCascadeId)
        // Another turn begins, and it can be stopped too.
        forgetManualStop(of: activeCascadeId)
        if let pendingCid = pendingPrioritizedRefreshCascadeId,
           !pendingCid.isEmpty,
           (pendingCid == activeCascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(pendingCid, activeCascadeId)) {
            pendingPrioritizedRefreshCascadeId = nil
        }
        let hasHydratedTailContent = CascadeStep.isHydratedTailSlice(in: currentSteps)
            || ((currentSteps.first?.stepIndex ?? 0) > 0
                && !currentSteps.allSatisfy { $0.type == .userInput }
                && currentSteps.contains(where: \.hasRenderableChatContent))
        let hasMissingHistoricalPrefix = !isBrandNewOptimisticSession
            && knownStepCountBeforeSend > 0
            && (currentSteps.first?.stepIndex ?? 0) > 0
            && !hasHydratedTailContent
        isSyncingLatestSteps = false
        if !hasMissingHistoricalPrefix {
            isLoadingSteps = false
        }
        if materializedDirectly {
            activeRoute = .cascadeChat(activeCascadeId)
        }

        if materializedDirectly && displayOptions.autoPinOnMessage {
            recordPendingPinOverride(cascadeId: activeCascadeId, isPinned: true)
        }
        let currentSummary = summaries.first(where: { $0.cascadeId == activeCascadeId })
        let currentSummaryIsCloud = currentSummary.map { isSummaryCloudRuntime($0) }
        let currentProj = resolveTargetProject(
            for: currentSummary?.projectSlug ?? selectedProjectId,
            isCloudOverride: currentSummaryIsCloud,
            preferredOriginUuid: currentSummary?.originInstanceUuid,
            preferredHostName: currentSummary?.originHostName
        )
        let summaryIsCloud = currentSummaryIsCloud ?? (currentProj?.runtime == .cloud)
        let summaryCloudProjId = currentSummary?.cloudProjectId ?? currentProj?.cloudProjectId
        let summaryLocalProjId = summaryIsCloud ? nil : (currentSummary?.localProjectId ?? currentProj?.localProjectId)
        let summaryOriginUuid = currentSummary?.originInstanceUuid ?? currentProj?.originInstanceUuid
        let shouldAutoPin = displayOptions.autoPinOnMessage
        let isOptimisticCid = activeCascadeId.isEmpty
            || (activeCascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(activeCascadeId))
        let previousPinned = (materializedDirectly || isOptimisticCid) ? false : (currentSummary?.isPinned ?? false)

        if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == activeCascadeId }) {
            // Never inflate `summaries[sumIdx].stepCount` with unconfirmed optimistic local indices
            // in live mode (prevents server paging bounds and next-send baselines from drifting).
            if !hasPairedBackend && !isLiveBackendConnected {
                summaries[sumIdx].stepCount = max(summaries[sumIdx].stepCount, max(currentSteps.count, nextIndex + 1))
            }
            summaries[sumIdx].status = demoReply == nil ? .inProgress : .done
            summaries[sumIdx].lastMessagePreview = demoReply?.plannerResponse?.response ?? messageBody
            summaries[sumIdx].updatedAt = now
            if summaries[sumIdx].needsTitleHydration {
                if let clean = CascadeSummaryTitleResolver.cleanSingleLine(messageBody) {
                    summaries[sumIdx].title = CascadeSummaryTitleResolver.truncateTitle(clean, maxLength: 64)
                    summaries[sumIdx].hasResolvedTitle = true
                    hydratingCascadeIds.remove(activeCascadeId)
                    settledEmptyTitleCascadeIds.remove(activeCascadeId)
                }
            }
            if shouldAutoPin {
                summaries[sumIdx].isPinned = true
                summaries[sumIdx].hasAuthoritativeAnnotations = true
                recordPendingPinOverride(cascadeId: activeCascadeId, isPinned: true)
            }
        }

        let attachmentsSnapshot = composerAttachments
        let returnsWhenRefused = returnsToComposer ?? isSentFromComposer
        composerDraft = .empty
        composerAttachments.removeAll()
        isSlashPopupDismissedManually = false
        isAutoScrollPinnedToBottom = true
        userScrollToBottomNonce &+= 1

        let cid = activeCascadeId
        let cfg = effectiveModelConfig(for: cid)
        let effectivePreset = effectivePermissionPreset(for: cid, isRemoteOverride: summaryIsCloud)
        let pendingDraftPermissionOverride: AgentPermissionPreset? = {
            guard isOptimisticCid || cid.isEmpty else { return nil }
            let globalPreset = permissionPreset(isRemote: summaryIsCloud)
            let candidate = (summaryIsCloud ? draftRemotePermissionOverride : draftLocalPermissionOverride)
                ?? conversationPermissionPresets[cid]
            let resolved = candidate?.resolvedForRuntime(isRemote: summaryIsCloud)
            return (resolved != nil && resolved != globalPreset) ? resolved : nil
        }()
        if pendingDraftPermissionOverride != nil {
            if summaryIsCloud {
                draftRemotePermissionOverride = nil
            } else {
                draftLocalPermissionOverride = nil
            }
        }
        let storeRef = projectionStore
        let clientRef = rpcClient
        let engineRef = kmpEngine
        let shouldSendLive = hasComputerToAsk
        let isUnassignedSession = (currentProj?.isNoProject == true)
            || (currentSummary.map {
                AntigravityCloudDetector.isNoProjectSlug($0.projectSlug) && ($0.cloudProjectId ?? "").isEmpty
            } ?? false)
        let workspaceUri: String = {
            if isUnassignedSession {
                if let scratch = currentSummary?.workspaceUri, AntigravityCloudDetector.isPlaygroundScratchURI(scratch) {
                    return scratch
                }
                return ""
            }
            if let sumUri = currentSummary?.workspaceUri, !sumUri.isEmpty {
                return sumUri
            }
            if let projUri = currentProj?.workspaceUri, !projUri.isEmpty {
                return projUri
            }
            if !selectedWorkspaceUri.isEmpty {
                return selectedWorkspaceUri
            }
            return isVerificationMode ? "file:///Users/dev/code/ledger-svc" : ""
        }()

        if shouldSendLive && !cid.isEmpty {
            let expiryWindow: TimeInterval = summaryIsCloud ? 180 : 120
            let optimisticWindow = Self.optimisticSendWindow(isCloud: summaryIsCloud)
            recentlyCreatedCascadeExpiryById[cid] = Date().addingTimeInterval(expiryWindow)
            optimisticActiveUntilByCascadeId[cid] = Date().addingTimeInterval(optimisticWindow)
            if summaryIsCloud {
                knownCloudCascadeIds.insert(cid)
            }
        }

        let attemptingOnlineNow = shouldSendLive && isDeviceNetworkReachable && (engineRef != nil || clientRef != nil)
        let outboxEntry = OutboxEntry(
            cascadeId: cid,
            kind: .userMessage,
            messageText: wireMessageText,
            attachments: attachmentsSnapshot,
            workspaceUri: workspaceUri,
            isCloud: summaryIsCloud,
            cloudProjectId: summaryCloudProjId,
            localProjectId: summaryLocalProjId,
            permissionPresetRaw: effectivePreset.rawValue,
            instanceUuidOverride: summaryOriginUuid,
            isOptimisticDraft: isOptimisticCid,
            deliveryStrategy: resolvedDeliveryStrategy,
            stepIndex: nextIndex,
            retryCount: 0,
            nextRetryAt: Date().addingTimeInterval(Self.defaultOutboxBackoffDelaysSeconds.first ?? 2.0),
            clientMessageId: clientMessageId,
            baselineMaxStepIndex: firstSentBaseline,
            wasDispatchedOnline: attemptingOnlineNow,
            draftParts: draftPartsSnapshot
        )
        let hasExistingQueuedOutbox = currentSteps.contains(where: \.isQueuedInOutbox)
        if !hasExistingQueuedOutbox {
            retryingOutboxByCascadeId.removeValue(forKey: cid)
        }

        // Synchronously enqueue onto this conversation's per-cascade FIFO send chain on @MainActor
        // so a fast text-only follow-up can never overtake an earlier multi-image upload.
        let sendChainKey = resolveSendChainKey(for: cid)
        let previousSendTask = sendChainKey.isEmpty ? nil : inFlightSendTailByChainKey[sendChainKey]?.task
        let sendTaskToken = UUID()
        if !sendChainKey.isEmpty {
            inFlightSendCountByChainKey[sendChainKey, default: 0] += 1
            syncObservedInFlightSendCascadeIds()
        }
        if shouldSendLive {
            inFlightClientMessageIds.insert(clientMessageId)
            messageDeliveryDiagnostics.recordSendStart(
                clientMessageId: clientMessageId,
                cascadeId: cid,
                attempt: 1
            )
        }
        let sendTask = Task { [weak self] in
            defer {
                if let self {
                    let wasUserStopped = self.userStoppedSendTokens.remove(sendTaskToken) != nil
                    if shouldSendLive {
                        self.inFlightClientMessageIds.remove(clientMessageId)
                    }
                    if !sendChainKey.isEmpty {
                        var stillTracked = false
                        if var entries = self.inFlightSendEntriesByChainKey[sendChainKey] {
                            let before = entries.count
                            entries.removeAll { $0.token == sendTaskToken }
                            stillTracked = entries.count != before
                            if entries.isEmpty {
                                self.inFlightSendEntriesByChainKey.removeValue(forKey: sendChainKey)
                            } else {
                                self.inFlightSendEntriesByChainKey[sendChainKey] = entries
                            }
                        }
                        if stillTracked || !wasUserStopped {
                            let remaining = self.inFlightSendEntriesByChainKey[sendChainKey]?.count
                                ?? max(0, (self.inFlightSendCountByChainKey[sendChainKey] ?? 1) - 1)
                            if remaining == 0 {
                                self.inFlightSendCountByChainKey.removeValue(forKey: sendChainKey)
                            } else {
                                self.inFlightSendCountByChainKey[sendChainKey] = remaining
                            }
                        }
                        if self.inFlightSendTailByChainKey[sendChainKey]?.token == sendTaskToken {
                            self.inFlightSendTailByChainKey.removeValue(forKey: sendChainKey)
                        }
                        self.syncObservedInFlightSendCascadeIds()
                    }
                }
            }

            // Wait strictly for any earlier in-flight send on this conversation (including across
            // optimistic draft -> real server UUID migration) before persisting outbox or hitting the wire.
            await previousSendTask?.value
            if Task.isCancelled || self?.userStoppedSendTokens.contains(sendTaskToken) == true {
                return
            }

            var targetCascadeId = cid
            if let self,
               targetCascadeId.hasPrefix("cas-"),
               let upgraded = self.migratedCascadeIdByDraftId[targetCascadeId],
               !upgraded.isEmpty, !upgraded.hasPrefix("cas-") {
                targetCascadeId = upgraded
            }
            let effectiveStepsForPersist = self?.stepsByCascadeId[targetCascadeId] ?? currentSteps
            var effectiveOutboxEntry = outboxEntry
            if targetCascadeId != cid {
                effectiveOutboxEntry.cascadeId = targetCascadeId
                effectiveOutboxEntry.isOptimisticDraft = targetCascadeId.isEmpty
                    || (targetCascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(targetCascadeId))
            }

            // Every branch below persists `effectiveStepsForPersist` for `targetCascadeId` (concurrently with
            // dispatch on the live path), so record the checkpoint up front without waiting on disk I/O.
            // When history is still loading (`hasMissingHistoricalPrefix`), the optimistic-only list is
            // deliberately not written so it cannot overwrite the disk-cached historical prefix.
            if let self {
                self.markStepsPersistedToDisk(effectiveStepsForPersist, for: targetCascadeId)
                if !effectiveOutboxEntry.isOptimisticDraft,
                   let sum = self.summaries.first(where: { $0.cascadeId == targetCascadeId }) {
                    self.scheduleDebouncedHostProjectionPersist(for: sum)
                }
            }

            guard shouldSendLive, (engineRef != nil || clientRef != nil) else {
                await storeRef.removeFailedSend(cascadeId: targetCascadeId, clientMessageId: clientMessageId)
                if !hasMissingHistoricalPrefix {
                    await storeRef.saveProjectedSteps(effectiveStepsForPersist, for: targetCascadeId)
                }
                return
            }

            if let self, !self.isDeviceNetworkReachable, engineRef?.supportsNativeDurableOutbox != true {
                await storeRef.removeFailedSend(cascadeId: targetCascadeId, clientMessageId: clientMessageId)
                if isRetryOfFailedSend {
                    await storeRef.enqueueOutboxFirst(effectiveOutboxEntry)
                } else {
                    await storeRef.enqueueOutbox(effectiveOutboxEntry)
                }
                self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                self.markStepQueuedInOutbox(cascadeId: targetCascadeId, stepIndex: nextIndex)
                let delays = self.outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
                let firstRetryAt = Date().addingTimeInterval(delays.first ?? 2.0)
                var offlineEntry = effectiveOutboxEntry
                offlineEntry.lastErrorMessage = "No internet connection"
                offlineEntry.nextRetryAt = firstRetryAt
                await storeRef.updateOutboxEntry(offlineEntry)
                self.retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                    cascadeId: targetCascadeId,
                    stepIndex: nextIndex,
                    attemptCount: 0,
                    maxAttempts: delays.count,
                    nextRetryAt: firstRetryAt,
                    isRetryingNow: false,
                    lastErrorMessage: "No internet connection"
                )
                let swiftOutboxCount = await storeRef.loadPendingOutbox().count
                self.pendingOutboxCount = max(swiftOutboxCount, self.kmpPendingOutboxCount)
                if let updated = self.stepsByCascadeId[targetCascadeId] {
                    await storeRef.saveProjectedSteps(updated, for: targetCascadeId)
                }
                if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                    self.summaries[sumIdx].status = .pending
                    self.summaries[sumIdx].statusSubtitle = "Queued · Waiting for network"
                    self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                }
                self.schedulePendingOutboxAutoReplay()
                return
            }

            // When KMP `engineRef` is active online, KMP's `CascadeChatDomainStore` is the single durable
            // outbox owner (with its own `inFlightOutboxIds` mutex). Avoid writing a duplicate shadow
            // entry into Swift `outbox_queue.json`, which would otherwise race with concurrent
            // `replayPendingOutbox()` triggers and double-dispatch the message.
            let usesSwiftOutboxForInFlightSend = (engineRef == nil)
            if usesSwiftOutboxForInFlightSend, let self {
                // Pure-Swift fallback: never let a newer message leapfrog an earlier unsent outbox entry
                // for the same conversation (e.g., an earlier multi-image upload awaiting outbox retry).
                let existingPendingSwift = await storeRef.loadPendingOutbox()
                // A retried message is the earlier one, so it does not wait for the ones that waited for it.
                let hasEarlierSwiftOutbox = !isRetryOfFailedSend && existingPendingSwift.contains(where: { entry in
                    entry.kind == .userMessage
                        && entry.id != effectiveOutboxEntry.id
                        && self.matchesSendChain(
                            entry.cascadeId,
                            initialCascadeId: cid,
                            targetCascadeId: targetCascadeId,
                            chainKey: sendChainKey
                        )
                })
                if hasEarlierSwiftOutbox {
                    let delays = self.outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
                    let firstRetryAt = Date().addingTimeInterval(delays.first ?? 2.0)
                    var queuedBehind = effectiveOutboxEntry
                    queuedBehind.lastErrorMessage = "Waiting for earlier message to send"
                    queuedBehind.nextRetryAt = firstRetryAt
                    queuedBehind.wasDispatchedOnline = false
                    await storeRef.enqueueOutbox(queuedBehind)
                    self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                    self.markStepQueuedInOutbox(cascadeId: targetCascadeId, stepIndex: nextIndex)
                    if self.retryingOutboxByCascadeId[targetCascadeId] == nil {
                        self.retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                            cascadeId: targetCascadeId,
                            stepIndex: nextIndex,
                            attemptCount: 0,
                            maxAttempts: delays.count,
                            nextRetryAt: firstRetryAt,
                            isRetryingNow: false,
                            lastErrorMessage: "Waiting for earlier message to send"
                        )
                    }
                    let swiftOutboxCount = await storeRef.loadPendingOutbox().count
                    self.pendingOutboxCount = max(swiftOutboxCount, self.kmpPendingOutboxCount)
                    if let updated = self.stepsByCascadeId[targetCascadeId] {
                        await storeRef.saveProjectedSteps(updated, for: targetCascadeId)
                    }
                    if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                        self.summaries[sumIdx].status = .pending
                        self.summaries[sumIdx].statusSubtitle = "Queued · Retrying…"
                        self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                    }
                    self.schedulePendingOutboxAutoReplay()
                    return
                }
            }
            if usesSwiftOutboxForInFlightSend {
                self?.inFlightSwiftOutboxIds.insert(effectiveOutboxEntry.id)
            }
            defer {
                if usesSwiftOutboxForInFlightSend {
                    self?.inFlightSwiftOutboxIds.remove(effectiveOutboxEntry.id)
                }
            }
            // Persist outbox (pure-Swift path only) + optimistic step concurrently so network dispatch starts with 0ms disk wait.
            let persistCascadeId = targetCascadeId
            let persistOutboxEntry = effectiveOutboxEntry
            let preSendPersistTask = Task {
                await storeRef.removeFailedSend(cascadeId: persistCascadeId, clientMessageId: clientMessageId)
                if usesSwiftOutboxForInFlightSend, isRetryOfFailedSend {
                    await storeRef.enqueueOutboxFirst(persistOutboxEntry)
                } else if usesSwiftOutboxForInFlightSend {
                    await storeRef.enqueueOutbox(persistOutboxEntry)
                }
                if !hasMissingHistoricalPrefix {
                    await storeRef.saveProjectedSteps(effectiveStepsForPersist, for: persistCascadeId)
                }
            }

            var didCallStartCascade = false
            var didAllocateServerCascade = false
            let requestedWorktreeBaseBranch: String? = self?.pendingWorktreeBaseBranchByCascadeId.removeValue(forKey: targetCascadeId)
            let requestedBranchName: String? = requestedWorktreeBaseBranch ?? currentSummary?.branchName.trimmingCharacters(in: .whitespacesAndNewlines)
            do {
                if let engineRef {
                    let isOptimistic = targetCascadeId.isEmpty
                        || (targetCascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(targetCascadeId))
                    let outcome = try await engineRef.sendMessage(
                        cascadeId: targetCascadeId,
                        message: wireMessageText,
                        workspaceUri: workspaceUri,
                        attachments: attachmentsSnapshot,
                        modelId: cfg.modelId,
                        effort: cfg.effort,
                        mode: cfg.mode,
                        agentPersona: cfg.agentPersona,
                        isCloud: summaryIsCloud,
                        cloudProjectId: summaryCloudProjId,
                        permissionPreset: effectivePreset,
                        instanceUuidOverride: summaryOriginUuid,
                        isOptimisticDraft: isOptimistic,
                        localProjectId: summaryLocalProjId,
                        deliveryStrategy: resolvedDeliveryStrategy,
                        clientMessageId: outboxEntry.clientMessageId,
                        selectedBranchName: requestedBranchName,
                        createNewWorktree: requestedWorktreeBaseBranch != nil,
                        draftParts: draftPartsSnapshot
                    )
                    let resolvedId = outcome.resolvedCascadeId
                    if let self, !resolvedId.isEmpty && resolvedId != targetCascadeId {
                        // Migration deletes the draft's step file; let the concurrent pre-send save land first
                        // so it cannot resurrect an orphan `steps_<draftId>.json` afterwards.
                        await preSendPersistTask.value
                        self.migrateCascadeSession(from: targetCascadeId, to: resolvedId, fallbackSteps: effectiveStepsForPersist)
                        targetCascadeId = resolvedId
                    }
                    if let self,
                       let draftOverride = pendingDraftPermissionOverride,
                       !targetCascadeId.isEmpty,
                       !targetCascadeId.hasPrefix("cas-"),
                       !targetCascadeId.hasPrefix("cascade-new-") {
                        self.conversationPermissionPresets[targetCascadeId] = draftOverride
                        if let idx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                            self.summaries[idx].permissionPreset = draftOverride
                            self.summaries[idx].hasAuthoritativeAnnotations = true
                        }
                    }
                    if !outcome.dispatchedLive {
                        await preSendPersistTask.value
                        let allowQueuedBehindEarlier = (self?.retryingOutboxByCascadeId[targetCascadeId] != nil)
                            || (outcome.errorMessage == "Waiting for earlier message to send")
                        if outcome.queuedInOutbox
                            && (!(summaryIsCloud && (self?.isDeviceNetworkReachable ?? true)) || allowQueuedBehindEarlier) {
                            // Only remove from Swift outbox when Swift actually persisted an entry;
                            // avoids spurious disk loads when KMP owns the durable outbox.
                            if usesSwiftOutboxForInFlightSend {
                                await storeRef.removeOutboxEntry(id: outboxEntry.id)
                            }
                            if let self {
                                self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                                self.markStepQueuedInOutbox(cascadeId: targetCascadeId, stepIndex: nextIndex)
                                if let updated = self.stepsByCascadeId[targetCascadeId] {
                                    await storeRef.saveProjectedSteps(updated, for: targetCascadeId)
                                }
                                let detail = outcome.errorMessage ?? "Host is offline"
                                let delays = self.outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
                                if self.retryingOutboxByCascadeId[targetCascadeId] == nil {
                                    self.retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                                        cascadeId: targetCascadeId,
                                        stepIndex: nextIndex,
                                        attemptCount: 0,
                                        maxAttempts: delays.count,
                                        nextRetryAt: Date().addingTimeInterval(delays.first ?? 2.0),
                                        isRetryingNow: false,
                                        lastErrorMessage: detail
                                    )
                                }
                                self.kmpPendingOutboxCount = max(1, self.kmpPendingOutboxCount)
                                self.pendingOutboxCount = max(self.kmpPendingOutboxCount, await storeRef.loadPendingOutbox().count)
                                if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                    self.summaries[sumIdx].status = .pending
                                    self.summaries[sumIdx].statusSubtitle = self.isDeviceNetworkReachable
                                        ? "Queued · Retrying…"
                                        : "Queued · Waiting for network"
                                    self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                                }
                                let shouldMarkOffline = outcome.hostOfflineDetected
                                    || ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: 400, body: detail)
                                if !summaryIsCloud && shouldMarkOffline {
                                    self.markLocalHostOffline(
                                        instanceUuid: summaryOriginUuid,
                                        hostname: currentSummary?.originHostName,
                                        error: AntigravityRPCError.httpError(statusCode: 503, body: detail)
                                    )
                                }
                            }
                            return
                        }
                        if usesSwiftOutboxForInFlightSend {
                            await storeRef.removeOutboxEntry(id: outboxEntry.id)
                        }
                        if let self {
                            self.retryingOutboxByCascadeId.removeValue(forKey: targetCascadeId)
                            let swiftCount = await storeRef.loadPendingOutbox().count
                            self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
                            self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                            let rawDetail = (outcome.errorMessage ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                            let formatted = rawDetail.isEmpty ? "Message dispatch failed" : rawDetail
                            let failedRecord = FailedSendSnapshot(
                                cascadeId: targetCascadeId,
                                stepIndex: nextIndex,
                                message: wireMessageText,
                                attachments: attachmentsSnapshot,
                                deliveryStrategy: resolvedDeliveryStrategy,
                                errorMessage: formatted,
                                attemptCount: 0,
                                failedAt: Date(),
                                clientMessageId: clientMessageId,
                                deliveryStateCode: outcome.deliveryOutcomeUnknown
                                    ? SendDeliveryState.unknownPendingReconciliation.rawValue
                                    : SendDeliveryState.failed.rawValue,
                                baselineMaxStepIndex: firstSentBaseline,
                                draftParts: draftPartsSnapshot
                            )
                            if self.isClientMessageConfirmed(clientMessageId, for: targetCascadeId)
                                || self.isFailedMessageOnHost(
                                    failedRecord,
                                    in: targetCascadeId,
                                    steps: self.allKnownConfirmedSteps(for: targetCascadeId)
                                ) {
                                self.inFlightClientMessageIds.remove(clientMessageId)
                                self.clearResolvedFailedSend(for: targetCascadeId, notifyKmp: true)
                                return
                            }
                            self.markUndelivered(
                                clientMessageId: clientMessageId,
                                in: targetCascadeId,
                                as: failedRecord.deliveryState
                            )
                            await storeRef.saveFailedSend(failedRecord)
                            self.inFlightClientMessageIds.remove(clientMessageId)
                            self.lastFailedSendByCascadeId[targetCascadeId] = failedRecord
                            self.kmpTrackedFailedSendCascadeIds.insert(targetCascadeId)
                            self.showSendFailure(formatted, in: targetCascadeId)
                            if returnsWhenRefused { self.putBackInComposer(failedRecord) }
                            if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                self.summaries[sumIdx].status = .error
                                self.summaries[sumIdx].statusSubtitle = Self.failedSendSubtitle(for: formatted)
                                self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                            }
                        }
                        return
                    }
                    if let self, !targetCascadeId.isEmpty {
                        if self.lastFailedSendByCascadeId[targetCascadeId]?.clientMessageId == clientMessageId {
                            self.clearResolvedFailedSend(for: targetCascadeId, notifyKmp: false)
                        }
                        if outcome.endedByDeliveryCheck {
                            await preSendPersistTask.value
                            self.settleMessageFoundOnHost(clientMessageId: clientMessageId, in: targetCascadeId)
                            return
                        }
                        self.syncedStepsMarkerByCascadeId.removeValue(forKey: targetCascadeId)
                        self.recentlyCreatedCascadeExpiryById[targetCascadeId] = Date().addingTimeInterval(summaryIsCloud ? 180 : 120)
                        self.optimisticActiveUntilByCascadeId[targetCascadeId] = Date().addingTimeInterval(
                            Self.optimisticSendWindow(isCloud: summaryIsCloud)
                        )
                        if summaryIsCloud {
                            self.knownCloudCascadeIds.insert(targetCascadeId)
                        }
                    }
                } else if let clientRef {
                    let knownSlashCommandsSnapshot = self?.activeSlashCommandsForEncoding ?? SlashCommandItem.allCommands
                    var directCloudAtomicSent = false
                    if targetCascadeId.isEmpty || targetCascadeId.hasPrefix("cas-") {
                        didCallStartCascade = true
                        let atomicCreatedId: String? = summaryIsCloud
                            ? try await clientRef.tryStartAndSendDirectCloudCascade(
                                workspaceUri: workspaceUri,
                                message: wireMessageText,
                                attachments: attachmentsSnapshot,
                                modelId: cfg.modelId,
                                permissionPreset: effectivePreset,
                                cloudProjectId: summaryCloudProjId,
                                isModelAlias: cfg.isModelAlias
                            )
                            : nil
                        let createdId: String
                        if let atomicCreatedId, !atomicCreatedId.isEmpty {
                            directCloudAtomicSent = true
                            createdId = atomicCreatedId
                        } else {
                            var startWorkspaceUri = workspaceUri
                            var startLocalProjectId = summaryLocalProjId
                            if !summaryIsCloud,
                               let baseBranch = requestedWorktreeBaseBranch?.trimmingCharacters(in: .whitespacesAndNewlines),
                               !baseBranch.isEmpty,
                               !workspaceUri.isEmpty {
                                let createdWorktree = try await clientRef.createWorktree(
                                    repoUri: workspaceUri,
                                    baseBranchName: baseBranch,
                                    promptText: messageBody,
                                    instanceUuidOverride: summaryOriginUuid
                                )
                                startWorkspaceUri = createdWorktree.worktreeDirUri
                                startLocalProjectId = nil
                                if let self {
                                    if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                        self.summaries[sumIdx].workspaceUri = createdWorktree.worktreeDirUri
                                    }
                                    self.invalidateRepoBranches(forRepoUri: workspaceUri, instanceUuid: summaryOriginUuid)
                                    Task { @MainActor [weak self] in
                                        _ = await self?.refreshRepoBranches(
                                            repoUri: workspaceUri,
                                            instanceUuidOverride: summaryOriginUuid,
                                            forceRefresh: true
                                        )
                                    }
                                }
                            }
                            createdId = try await clientRef.startCascade(
                                workspaceUri: startWorkspaceUri,
                                initialPrompt: "",
                                modelId: cfg.modelId,
                                cloudProjectId: summaryCloudProjId,
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: summaryOriginUuid,
                                localProjectId: startLocalProjectId
                            )
                        }
                        if !createdId.isEmpty {
                            didAllocateServerCascade = true
                        }
                        if let self, !createdId.isEmpty && createdId != targetCascadeId {
                            await preSendPersistTask.value
                            self.migrateCascadeSession(from: targetCascadeId, to: createdId, fallbackSteps: currentSteps)
                            targetCascadeId = createdId
                            if usesSwiftOutboxForInFlightSend {
                                var migratedOutbox = outboxEntry
                                migratedOutbox.cascadeId = createdId
                                migratedOutbox.isOptimisticDraft = false
                                await storeRef.updateOutboxEntry(migratedOutbox)
                            }
                        }
                        if let self,
                           let draftOverride = pendingDraftPermissionOverride,
                           !targetCascadeId.isEmpty,
                           !targetCascadeId.hasPrefix("cas-"),
                           !directCloudAtomicSent {
                            self.conversationPermissionPresets[targetCascadeId] = draftOverride
                            if let idx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                self.summaries[idx].permissionPreset = draftOverride
                                self.summaries[idx].hasAuthoritativeAnnotations = true
                            }
                            do {
                                try await clientRef.setConversationPermissionPresetAnnotation(
                                    cascadeId: targetCascadeId,
                                    preset: draftOverride,
                                    instanceUuidOverride: summaryOriginUuid
                                )
                            } catch is CancellationError {
                                throw CancellationError()
                            } catch {
                                self.conversationPermissionPresets.removeValue(forKey: targetCascadeId)
                                if let idx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                    self.summaries[idx].permissionPreset = nil
                                }
                                await self.handleLiveCapabilityWriteError(
                                    error,
                                    capability: .conversationAnnotations,
                                    what: ("update this conversation’s permissions", "更新当前对话的权限"),
                                    computer: self.conversationComputerName(of: targetCascadeId),
                                    retry: { [weak self] in self?.setConversationPermissionPreset(draftOverride, for: targetCascadeId) }
                                )
                            }
                        }
                    }

                    if let self, !targetCascadeId.isEmpty {
                        self.syncedStepsMarkerByCascadeId.removeValue(forKey: targetCascadeId)
                        self.optimisticActiveUntilByCascadeId[targetCascadeId] = Date().addingTimeInterval(
                            Self.optimisticSendWindow(isCloud: summaryIsCloud)
                        )
                    }

                    if !directCloudAtomicSent {
                        let readyCascadeId = targetCascadeId
                        let delayedInFlightSyncTask: Task<Void, Never>? = (!readyCascadeId.isEmpty && !readyCascadeId.hasPrefix("cas-"))
                            ? Task { @MainActor [weak self] in
                                try? await Task.sleep(nanoseconds: 1_200_000_000)
                                guard !Task.isCancelled, let self else { return }
                                self.syncStepsForCascade(
                                    readyCascadeId,
                                    pollUntilIdle: true,
                                    forceRefresh: false,
                                    bypassIdleCache: true,
                                    cancelInFlight: false
                                )
                            }
                            : nil
                        defer {
                            delayedInFlightSyncTask?.cancel()
                        }
                        do {
                            try await clientRef.sendUserCascadeMessage(
                                cascadeId: targetCascadeId,
                                message: wireMessageText,
                                attachments: attachmentsSnapshot,
                                modelId: cfg.modelId,
                                effort: cfg.effort,
                                mode: cfg.mode,
                                agentPersona: cfg.agentPersona,
                                isModelAlias: cfg.isModelAlias,
                                isCloud: summaryIsCloud,
                                permissionPreset: effectivePreset,
                                instanceUuidOverride: summaryOriginUuid,
                                deliveryStrategy: resolvedDeliveryStrategy,
                                clientMessageId: outboxEntry.clientMessageId,
                                knownSlashCommands: knownSlashCommandsSnapshot,
                                draftParts: draftPartsSnapshot
                            )
                        } catch {
                            guard ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) else {
                                throw error
                            }
                            if didCallStartCascade {
                                // Brief settle delay in case the newly allocated cascade executor is still registering
                                try await Task.sleep(nanoseconds: 350_000_000)
                                try await clientRef.sendUserCascadeMessage(
                                    cascadeId: targetCascadeId,
                                    message: wireMessageText,
                                    attachments: attachmentsSnapshot,
                                    modelId: cfg.modelId,
                                    effort: cfg.effort,
                                    mode: cfg.mode,
                                    agentPersona: cfg.agentPersona,
                                    isModelAlias: cfg.isModelAlias,
                                    isCloud: summaryIsCloud,
                                    permissionPreset: effectivePreset,
                                    instanceUuidOverride: summaryOriginUuid,
                                    deliveryStrategy: resolvedDeliveryStrategy,
                                    clientMessageId: outboxEntry.clientMessageId,
                                    knownSlashCommands: knownSlashCommandsSnapshot,
                                    draftParts: draftPartsSnapshot
                                )
                            } else if hasNoPriorServerTurns {
                                // Conversation had 0 prior server-persisted assistant/tool turns (evicted empty draft or prior
                                // first-send failure): transparently allocate a fresh server cascade and send the message.
                                didCallStartCascade = true
                                let atomicFreshId: String? = summaryIsCloud
                                    ? try await clientRef.tryStartAndSendDirectCloudCascade(
                                        workspaceUri: workspaceUri,
                                        message: wireMessageText,
                                        attachments: attachmentsSnapshot,
                                        modelId: cfg.modelId,
                                        permissionPreset: effectivePreset,
                                        cloudProjectId: summaryCloudProjId,
                                        isModelAlias: cfg.isModelAlias
                                    )
                                    : nil
                                let freshId: String
                                if let atomicFreshId, !atomicFreshId.isEmpty {
                                    directCloudAtomicSent = true
                                    freshId = atomicFreshId
                                } else {
                                    freshId = try await clientRef.startCascade(
                                        workspaceUri: workspaceUri,
                                        initialPrompt: "",
                                        modelId: cfg.modelId,
                                        cloudProjectId: summaryCloudProjId,
                                        isCloud: summaryIsCloud,
                                        instanceUuidOverride: summaryOriginUuid,
                                        localProjectId: summaryLocalProjId
                                    )
                                }
                                if !freshId.isEmpty {
                                    didAllocateServerCascade = true
                                }
                                if let self, !freshId.isEmpty && freshId != targetCascadeId {
                                    await preSendPersistTask.value
                                    self.migrateCascadeSession(from: targetCascadeId, to: freshId, fallbackSteps: currentSteps)
                                    targetCascadeId = freshId
                                    if usesSwiftOutboxForInFlightSend {
                                        var migratedOutbox = outboxEntry
                                        migratedOutbox.cascadeId = freshId
                                        migratedOutbox.isOptimisticDraft = false
                                        await storeRef.updateOutboxEntry(migratedOutbox)
                                    }
                                }
                                if !directCloudAtomicSent {
                                    try await clientRef.sendUserCascadeMessage(
                                        cascadeId: targetCascadeId,
                                        message: wireMessageText,
                                        attachments: attachmentsSnapshot,
                                        modelId: cfg.modelId,
                                        effort: cfg.effort,
                                        mode: cfg.mode,
                                        agentPersona: cfg.agentPersona,
                                        isModelAlias: cfg.isModelAlias,
                                        isCloud: summaryIsCloud,
                                        permissionPreset: effectivePreset,
                                        instanceUuidOverride: summaryOriginUuid,
                                        deliveryStrategy: resolvedDeliveryStrategy,
                                        clientMessageId: outboxEntry.clientMessageId,
                                        knownSlashCommands: knownSlashCommandsSnapshot,
                                        draftParts: draftPartsSnapshot
                                    )
                                }
                            } else {
                                throw error
                            }
                        }
                    }
                }
                let wasAlreadyServerPinned = !isOptimisticCid && previousPinned
                // Kick off step streaming / incremental delta immediately without blocking behind
                // disk outbox removal or auto-pin summary persistence.
                if let self {
                    self.messageDeliveryDiagnostics.recordSendAccepted(
                        clientMessageId: clientMessageId,
                        cascadeId: targetCascadeId
                    )
                    self.lastBackendActivityAt = Date()
                    self.clearFailedSend(for: targetCascadeId, clientMessageId: clientMessageId)
                    if self.activeCascadeId == targetCascadeId {
                        self.stepLoadErrorText = nil
                    }
                    if self.hasPairedBackend && (!self.isLiveBackendConnected || !self.activeHost.isOnline) {
                        self.markBackendReconnected()
                    }
                    if !targetCascadeId.isEmpty {
                        self.syncedStepsMarkerByCascadeId.removeValue(forKey: targetCascadeId)
                        // When KMP engine is active, prefer incremental binary delta + native live stream
                        // (`forceRefresh: false`) instead of discarding 0..N cached history. Never force a
                        // full refresh for a mid-turn Steer, which would drop the optimistic steered message.
                        // Never cancel an in-flight history load (sending while the conversation is loading).
                        self.followAfterSending(
                            targetCascadeId,
                            pollUntilIdle: true,
                            forceRefresh: engineRef == nil && !resolvedDeliveryStrategy.isSteer,
                            cancelInFlight: false
                        )
                    }
                    if shouldAutoPin && !wasAlreadyServerPinned && !targetCascadeId.isEmpty {
                        let pinCascadeId = targetCascadeId
                        let nativePinHandled = engineRef?.supportsNativePinSync == true
                        Task { [weak self] in
                            await self?.syncAutoPinToBackend(
                                cascadeId: pinCascadeId,
                                instanceUuidOverride: summaryOriginUuid,
                                previousPinned: previousPinned,
                                handledByNativeEngine: nativePinHandled
                            )
                        }
                    }
                }
                await preSendPersistTask.value
                if usesSwiftOutboxForInFlightSend {
                    await storeRef.removeOutboxEntry(id: outboxEntry.id)
                }
                if let self {
                    let swiftCount = await storeRef.loadPendingOutbox().count
                    self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
                }
            } catch {
                await preSendPersistTask.value
                let wasStoppedByUser = self?.userStoppedSendTokens.contains(sendTaskToken) == true
                if wasStoppedByUser || (error is CancellationError && Task.isCancelled) {
                    if usesSwiftOutboxForInFlightSend {
                        await storeRef.removeOutboxEntry(id: outboxEntry.id)
                    }
                    if let self {
                        let swiftCount = await storeRef.loadPendingOutbox().count
                        self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
                        if !hasMissingHistoricalPrefix, !targetCascadeId.isEmpty {
                            await storeRef.saveProjectedSteps(self.stepsByCascadeId[targetCascadeId] ?? [], for: targetCascadeId)
                        }
                    }
                    return
                }
                if let self {
                    let confirmedMatchingUser = (!didCallStartCascade || didAllocateServerCascade)
                        && !targetCascadeId.isEmpty
                        && !targetCascadeId.hasPrefix("cas-")
                        && self.hasConfirmedMatchingUserInput(
                            cascadeId: targetCascadeId,
                            baselineMaxStepIndex: baselineMaxStepIndex,
                            normalizedPrompt: normalizedPrompt,
                            clientMessageId: clientMessageId
                        )
                    let alreadyConfirmedByEcho = self.isClientMessageConfirmed(clientMessageId, for: targetCascadeId)
                    let shouldQueueThisFailure: Bool = (didCallStartCascade && !didAllocateServerCascade)
                        ? Self.shouldQueueOptimisticDraftStartFailureInOutbox(
                            error,
                            isDeviceNetworkReachable: self.isDeviceNetworkReachable
                        )
                        : Self.shouldQueueSendFailureInOutbox(
                            error,
                            isDeviceNetworkReachable: self.isDeviceNetworkReachable
                        )
                    if (alreadyConfirmedByEcho || confirmedMatchingUser) && !targetCascadeId.isEmpty {
                        self.messageDeliveryDiagnostics.recordSendAccepted(
                            clientMessageId: clientMessageId,
                            cascadeId: targetCascadeId
                        )
                        if usesSwiftOutboxForInFlightSend {
                            await storeRef.removeOutboxEntry(id: outboxEntry.id)
                        }
                        let swiftCount = await storeRef.loadPendingOutbox().count
                        self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
                        self.clearFailedSend(for: targetCascadeId, clientMessageId: clientMessageId)
                        // Turn already started streaming on backend despite unary HTTP timeout; keep polling steps
                        self.syncStepsForCascade(
                            targetCascadeId,
                            pollUntilIdle: true,
                            forceRefresh: !resolvedDeliveryStrategy.isSteer,
                            cancelInFlight: false
                        )
                    } else if !(summaryIsCloud && self.isDeviceNetworkReachable)
                        && shouldQueueThisFailure
                        && (usesSwiftOutboxForInFlightSend || engineRef?.supportsNativeDurableOutbox != true) {
                        if !usesSwiftOutboxForInFlightSend {
                            await storeRef.enqueueOutbox(effectiveOutboxEntry)
                        }
                        // Keep entry persisted in Durable Outbox so it automatically retries with exponential backoff
                        self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                        self.markStepQueuedInOutbox(cascadeId: targetCascadeId, stepIndex: nextIndex)
                        if let updated = self.stepsByCascadeId[targetCascadeId] {
                            await storeRef.saveProjectedSteps(updated, for: targetCascadeId)
                        }
                        let formattedReason = ProtocolCompatibilityEngine.formatUserFacingSendError(error)
                        let delays = self.outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
                        let nextRetryAt = Date().addingTimeInterval(delays.first ?? 2.0)
                        var updatedEntry = effectiveOutboxEntry
                        updatedEntry.cascadeId = targetCascadeId
                        updatedEntry.isOptimisticDraft = targetCascadeId.isEmpty || Self.isOptimisticLocalDraftId(targetCascadeId)
                        updatedEntry.lastErrorMessage = formattedReason
                        updatedEntry.nextRetryAt = nextRetryAt
                        if OutboxWaitPolicy.isNotSent(error) { updatedEntry.wasDispatchedOnline = false }
                        await storeRef.updateOutboxEntry(updatedEntry)
                        self.retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                            cascadeId: targetCascadeId,
                            stepIndex: nextIndex,
                            attemptCount: 0,
                            maxAttempts: delays.count,
                            nextRetryAt: nextRetryAt,
                            isRetryingNow: false,
                            lastErrorMessage: formattedReason
                        )
                        let swiftCount = await storeRef.loadPendingOutbox().count
                        self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
                        if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                            self.summaries[sumIdx].status = .pending
                            self.summaries[sumIdx].statusSubtitle = "Queued · Retrying…"
                            self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                        }
                        let isConfirmedImmediateOffline = Self.isLocalHostOfflineSyncError(error)
                            || ConnectionPowerPolicy.offlineFailureThreshold(channel: self.activeHost.channel, error: error) <= 1
                        if isConfirmedImmediateOffline {
                            if self.activeHost.channel != .cloudRelay {
                                self.markBackendOffline(error: error)
                            } else if !summaryIsCloud {
                                self.markLocalHostOffline(
                                    instanceUuid: summaryOriginUuid,
                                    hostname: currentSummary?.originHostName,
                                    error: error
                                )
                            }
                        }
                        self.schedulePendingOutboxAutoReplay()
                    } else {
                        if usesSwiftOutboxForInFlightSend {
                            var waiting = effectiveOutboxEntry
                            waiting.cascadeId = targetCascadeId
                            waiting.lastErrorMessage = ProtocolCompatibilityEngine.formatUserFacingSendError(error)
                            if await self.keepBehindOtherFailure(waiting, in: targetCascadeId) {
                                self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                                self.markStepQueuedInOutbox(cascadeId: targetCascadeId, stepIndex: nextIndex)
                                self.inFlightClientMessageIds.remove(clientMessageId)
                                return
                            }
                            await storeRef.removeOutboxEntry(id: outboxEntry.id)
                        }
                        self.retryingOutboxByCascadeId.removeValue(forKey: targetCascadeId)
                        let swiftCount = await storeRef.loadPendingOutbox().count
                        self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
                        self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                        let formatted = ProtocolCompatibilityEngine.formatUserFacingSendError(error)
                        let deliveryUnknown = (!didCallStartCascade || didAllocateServerCascade || summaryIsCloud)
                            && Self.isAmbiguousMidFlightSendFailure(
                                error,
                                isDeviceNetworkReachable: self.isDeviceNetworkReachable
                            )
                        self.messageDeliveryDiagnostics.recordSendOutcome(
                            clientMessageId: clientMessageId,
                            cascadeId: targetCascadeId,
                            outcome: deliveryUnknown ? "unknown" : "failed"
                        )
                        self.markUndelivered(
                            clientMessageId: clientMessageId,
                            in: targetCascadeId,
                            as: deliveryUnknown ? .unknownPendingReconciliation : .failed
                        )
                        let failedRecord = FailedSendSnapshot(
                            cascadeId: targetCascadeId,
                            stepIndex: nextIndex,
                            message: wireMessageText,
                            attachments: attachmentsSnapshot,
                            deliveryStrategy: resolvedDeliveryStrategy,
                            errorMessage: formatted,
                            attemptCount: 0,
                            failedAt: Date(),
                            clientMessageId: clientMessageId,
                            deliveryStateCode: deliveryUnknown
                                ? SendDeliveryState.unknownPendingReconciliation.rawValue
                                : SendDeliveryState.failed.rawValue,
                            baselineMaxStepIndex: firstSentBaseline,
                            draftParts: draftPartsSnapshot
                        )
                        await storeRef.saveFailedSend(failedRecord)
                        self.inFlightClientMessageIds.remove(clientMessageId)
                        self.lastFailedSendByCascadeId[targetCascadeId] = failedRecord
                        self.showSendFailure(formatted, in: targetCascadeId)
                        if returnsWhenRefused { self.putBackInComposer(failedRecord) }
                        if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                            self.summaries[sumIdx].status = .error
                            self.summaries[sumIdx].statusSubtitle = Self.failedSendSubtitle(for: formatted)
                            self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                        }
                    }
                }
            }
        }
        if !sendChainKey.isEmpty {
            inFlightSendTailByChainKey[sendChainKey] = (token: sendTaskToken, task: sendTask)
            inFlightSendEntriesByChainKey[sendChainKey, default: []].append(
                InFlightSendEntry(
                    token: sendTaskToken,
                    task: sendTask,
                    initialCascadeId: cid,
                    clientMessageId: clientMessageId,
                    message: wireMessageText,
                    attachments: attachmentsSnapshot,
                    draftParts: draftPartsSnapshot
                )
            )
        }
        return true
    }

    /// Unified optimistic running-status window after a user turn is dispatched (never shrunk on Cloud).
    internal static func optimisticSendWindow(isCloud: Bool) -> TimeInterval {
        isCloud ? 150 : 90
    }

    /// Retries the most recent failed live message send for `cascadeId` without duplicating its user bubble
    /// and without discarding any new draft text the user has typed into the composer.
    public func retryLastFailedSend(for cascadeId: String? = nil) {
        let cid = (cascadeId?.isEmpty == false ? cascadeId! : activeCascadeId)
        guard !cid.isEmpty, let failed = lastFailedSendByCascadeId.removeValue(forKey: cid) else {
            if !cid.isEmpty {
                stepLoadErrorText = nil
                syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
            }
            return
        }
        // Reconcile ambiguous UNKNOWN sends before re-dispatching in pure-Swift mode so we never
        // duplicate an instruction that Desktop/Cloud already executed before the response dropped.
        if failed.isDeliveryOutcomeUnknown,
           kmpEngine == nil,
           let clientRef = rpcClient,
           !isVerificationMode,
           isDeviceNetworkReachable,
           !Self.isOptimisticLocalDraftId(cid) {
            if isFailedMessageOnHost(failed, in: cid, steps: confirmedServerSteps(for: cid)) {
                kmpTrackedFailedSendCascadeIds.remove(cid)
                retryingOutboxByCascadeId.removeValue(forKey: cid)
                prunePendingOptimisticTurn(forCascadeId: cid, matching: failed)
                if activeCascadeId == cid { stepLoadErrorText = nil }
                let storeRef = projectionStore
                Task { [weak self] in
                    await storeRef.removeFailedSend(cascadeId: cid)
                    self?.schedulePendingOutboxAutoReplay()
                }
                return
            }
            // Hold the failed record until bounded tail reconciliation confirms whether the server got it.
            lastFailedSendByCascadeId[cid] = failed
            // A second tap while the first one is still checking could deliver the message twice.
            guard deliveryChecksInProgress.insert(cid).inserted else { return }
            let currentSum = summaries.first(where: { $0.cascadeId == cid })
            let isCloud = currentSum.map { isSummaryCloudRuntime($0) } ?? false
            let originUuid = currentSum?.originInstanceUuid
            let existingConfirmed = allKnownConfirmedSteps(for: cid)
            let knownCount = max(CascadeStep.coveredStepExtent(in: existingConfirmed), failed.earliestStepIndex + 1)
            let storeRef = projectionStore
            Task { @MainActor [weak self] in
                guard let self else { return }
                defer { self.deliveryChecksInProgress.remove(cid) }
                do {
                    let probeSteps = try await clientRef.fetchAllTrajectorySteps(
                        cascadeId: cid,
                        knownStepCount: knownCount,
                        isCloud: isCloud,
                        instanceUuidOverride: originUuid,
                        existingSteps: existingConfirmed,
                        preferTailOnly: true
                    )
                    // It may have been deleted, or have shown up in the conversation, in the meantime.
                    guard let current = self.lastFailedSendByCascadeId[cid],
                          current.clientMessageId == failed.clientMessageId,
                          current.stepIndex == failed.stepIndex,
                          current.message == failed.message else { return }
                    var inspected = existingConfirmed + probeSteps
                    var foundOnHost = self.isFailedMessage(failed, in: cid, amongHostSteps: inspected)
                    var remainingReads = 3
                    while !foundOnHost,
                          remainingReads > 0,
                          let gap = Self.firstUncoveredGap(
                              since: failed.earliestStepIndex,
                              in: inspected,
                              upTo: max(knownCount, CascadeStep.coveredStepExtent(in: inspected))
                          ) {
                        remainingReads -= 1
                        let page = try await clientRef.fetchBoundedHistoryPage(
                            cascadeId: cid,
                            startIndex: gap.startInclusive,
                            endIndexExclusive: gap.endExclusive,
                            knownStepCount: max(knownCount, CascadeStep.coveredStepExtent(in: inspected)),
                            isCloud: isCloud,
                            instanceUuidOverride: originUuid,
                            timeoutSeconds: 10.0
                        )
                        let confirmedPage = MessageEchoReconciler.extractConfirmedServerSteps(page)
                        guard !confirmedPage.isEmpty else { break }
                        var rangeCache = self.prefetchedHistoryStepsByCascadeId[cid] ?? [:]
                        for step in confirmedPage {
                            rangeCache[step.stepIndex] = step
                        }
                        self.prefetchedHistoryStepsByCascadeId[cid] = rangeCache
                        inspected.append(contentsOf: confirmedPage)
                        foundOnHost = self.isFailedMessage(failed, in: cid, amongHostSteps: inspected)
                    }
                    guard let currentAfter = self.lastFailedSendByCascadeId[cid],
                          currentAfter.clientMessageId == failed.clientMessageId,
                          currentAfter.stepIndex == failed.stepIndex,
                          currentAfter.message == failed.message else { return }
                    if foundOnHost {
                        self.lastFailedSendByCascadeId.removeValue(forKey: cid)
                        self.kmpTrackedFailedSendCascadeIds.remove(cid)
                        self.retryingOutboxByCascadeId.removeValue(forKey: cid)
                        self.removeFailedBubble(for: cid, currentAfter)
                        if self.activeCascadeId == cid { self.stepLoadErrorText = nil }
                        await storeRef.removeFailedSend(cascadeId: cid)
                        self.stepsByCascadeId[cid] = CacheValueTierPolicy.mergeTailAwareStepSlices(
                            existing: self.stepsByCascadeId[cid] ?? [],
                            incoming: probeSteps
                        )
                        self.confirmedServerStepsByCascadeId[cid] = probeSteps.filter { !$0.isQueuedInOutbox }
                        self.schedulePendingOutboxAutoReplay()
                        return
                    }
                    // The newest steps alone do not show the place where the message would be.
                    guard Self.coversEverything(since: failed.earliestStepIndex, in: inspected) else {
                        if self.activeCascadeId == cid {
                            self.stepLoadErrorText = Self.formatSendBannerMessage(PocketIonAppNotes.checkingArrival)
                        }
                        return
                    }
                    // Verified absent on server -> demote from UNKNOWN to definite FAILED and proceed with single retry.
                    let confirmedAbsent = FailedSendSnapshot(
                        cascadeId: failed.cascadeId,
                        stepIndex: failed.stepIndex,
                        message: failed.message,
                        attachments: failed.attachments,
                        deliveryStrategy: failed.deliveryStrategy,
                        errorMessage: failed.errorMessage,
                        attemptCount: failed.attemptCount,
                        failedAt: failed.failedAt,
                        clientMessageId: failed.clientMessageId,
                        deliveryStateCode: SendDeliveryState.failed.rawValue,
                        baselineMaxStepIndex: failed.baselineMaxStepIndex,
                        draftParts: failed.draftParts
                    )
                    self.lastFailedSendByCascadeId[cid] = confirmedAbsent
                    self.retryLastFailedSend(for: cid)
                } catch {
                    // Fail-safe: verification probe failed; keep UNKNOWN state and NEVER blindly duplicate.
                    if self.activeCascadeId == cid {
                        self.stepLoadErrorText = Self.formatSendBannerMessage(PocketIonAppNotes.checkingArrival)
                    }
                }
            }
            return
        }
        withdrawFailedSend(failed, for: cid)
        if activeCascadeId != cid { activeCascadeId = cid }
        stepLoadErrorText = nil
        let sendAgain = {
            _ = self.sendCurrentDraft(
                bypassStreamingQueue: true,
                skipUpgradeWait: true,
                deliveryStrategyOverride: failed.deliveryStrategy == .unspecified ? nil : failed.deliveryStrategy,
                clientMessageIdOverride: failed.clientMessageId,
                isRetryOfFailedSend: true,
                unconfirmedSinceStepIndex: failed.isDeliveryOutcomeUnknown ? failed.earliestStepIndex : nil
            )
        }
        if isInComposer(failed) {
            sendAgain()
            return
        }
        let preservedDraft = composerDraft
        let preservedAttachments = composerAttachments
        withSuppressedDraftPersistence {
            composerDraft = failed.draftParts.isEmpty ? ComposerDraft(parts: [.text(failed.message)]) : ComposerDraft(parts: failed.draftParts)
            composerAttachments = failed.attachments
            sendAgain()
            composerDraft = preservedDraft
            composerAttachments = preservedAttachments
        }
    }

    /// Removes the bubble of a failed message. Another message may have the same text, or the same position.
    internal func removeFailedBubble(for cid: String, _ failed: FailedSendSnapshot) {
        prunePendingOptimisticTurn(forCascadeId: cid, matching: failed)
        guard var existing = stepsByCascadeId[cid],
              let bubble = OutboxQueuePolicy.bubbleIndex(
                  in: existing,
                  clientMessageId: failed.clientMessageId,
                  stepIndex: failed.stepIndex,
                  message: failed.message
              ) else { return }
        existing.remove(at: bubble)
        stepsByCascadeId[cid] = existing
    }

    /// Permanently dismisses/deletes a failed unsent message for `cascadeId`, clearing the drawer
    /// red dot, persisted failure record, and unsent user bubble. Removes orphan empty local drafts.
    public func dismissFailedSend(for cascadeId: String? = nil) {
        let cid = (cascadeId?.isEmpty == false ? cascadeId! : activeCascadeId)
        guard !cid.isEmpty else { return }
        let failed = lastFailedSendByCascadeId.removeValue(forKey: cid)
        kmpTrackedFailedSendCascadeIds.remove(cid)
        retryingOutboxByCascadeId.removeValue(forKey: cid)
        if activeCascadeId == cid {
            stepLoadErrorText = nil
        }

        if let failed { removeFailedBubble(for: cid, failed) }

        let remainingSteps = stepsByCascadeId[cid] ?? []
        let shouldRemoveDraft = Self.isOptimisticLocalDraftId(cid) && remainingSteps.isEmpty
        if shouldRemoveDraft {
            let removedSummary = summaries.first(where: { $0.cascadeId == cid })
            summaries.removeAll { $0.cascadeId == cid }
            stepsByCascadeId.removeValue(forKey: cid)
            locallyCreatedEmptyCascadeIds.remove(cid)
            recentlyCreatedCascadeExpiryById.removeValue(forKey: cid)
            optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
            knownCloudCascadeIds.remove(cid)
            if activeCascadeId == cid {
                activeCascadeId = ""
                if case .cascadeChat = activeRoute {
                    activeRoute = .tabRoot
                }
            }
            if let removedSummary {
                scheduleDebouncedHostProjectionPersist(for: removedSummary)
            }
        } else if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }),
                  summaries[sumIdx].status == .error {
            summaries[sumIdx].status = .done
            summaries[sumIdx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                status: .unspecified,
                stepCount: summaries[sumIdx].stepCount,
                isUnread: summaries[sumIdx].isUnread
            )
            scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
        }

        let storeRef = projectionStore
        let engineRef = kmpEngine
        let updatedSteps = stepsByCascadeId[cid] ?? []
        Task { [weak self] in
            await storeRef.removeFailedSend(cascadeId: cid)
            let pending = await storeRef.loadPendingOutbox()
            // Other queued messages of this conversation stay, unless its unsent draft was removed as a whole.
            for entry in pending where entry.cascadeId == cid {
                if shouldRemoveDraft || failed.map({ OutboxQueuePolicy.isSameMessage(entry, as: $0) }) ?? false {
                    await storeRef.removeOutboxEntry(id: entry.id)
                }
            }
            await storeRef.saveProjectedSteps(updatedSteps, for: cid)
            _ = await engineRef?.dismissFailedSend(cascadeId: cid)
            if let self {
                let swiftCount = await storeRef.loadPendingOutbox().count
                self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
                self.schedulePendingOutboxAutoReplay()
            }
        }
    }

    /// Retries a turn that terminated with a Desktop `CORTEX_STEP_TYPE_ERROR_MESSAGE` step,
    /// preserving any draft text or attachments currently typed in the composer.
    public func retryErrorTurn(forErrorStepIndex errorStepIndex: Int? = nil) {
        let cid = activeCascadeId
        guard !cid.isEmpty, !isCascadeStreaming else { return }
        let steps = stepsByCascadeId[cid] ?? []
        let resolvedIndex: Int = errorStepIndex
            ?? steps.last(where: { $0.isErrorMessageStep || $0.status == .error })?.stepIndex
            ?? (steps.last?.stepIndex ?? 0)
        let retryPrompt = CascadeStep.resolveErrorTurnRetryPrompt(in: steps, errorStepIndex: resolvedIndex)

        let preservedDraft = composerDraft
        let preservedAttachments = composerAttachments
        withSuppressedDraftPersistence {
            stepLoadErrorText = nil
            composerAttachments = []
            composerDraft = ComposerDraft(parts: [.text(retryPrompt)])
            sendCurrentDraft(bypassStreamingQueue: true, skipUpgradeWait: true)
            composerDraft = preservedDraft
            composerAttachments = preservedAttachments
        }
    }

    internal static func formatSendBannerMessage(_ detail: String) -> String {
        let trimmed = detail.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "Failed to send message." }
        if trimmed.lowercased().hasPrefix("failed to send message:") {
            return trimmed
        }
        return "Failed to send message: \(trimmed)"
    }

    /// Returns `true` when an online send failure occurred mid-flight after dispatch where Desktop
    /// or Cloud may already have received and executed the instruction before the response dropped.
    nonisolated internal static func isAmbiguousMidFlightSendFailure(
        _ error: Error,
        isDeviceNetworkReachable: Bool
    ) -> Bool {
        guard isDeviceNetworkReachable, !OutboxWaitPolicy.isRefusedBeforeSending(error) else { return false }
        if let rpcError = error as? AntigravityRPCError {
            switch rpcError {
            case .httpError(let statusCode, let body):
                let lower = body.lowercased()
                if lower.contains("tunnel session closed") { return true }
                if statusCode == 503 && lower.contains("selected antigravity desktop host is offline") {
                    return false
                }
                if statusCode == 408 || statusCode == 500 || statusCode == 502 || statusCode == 503 || statusCode == 504 {
                    return true
                }
                return (lower.contains("timed out") || lower.contains("timeout") || lower.contains("deadline exceeded"))
                    && !lower.contains("connect timed out")
                    && !lower.contains("connection timed out")
            default:
                return false
            }
        }
        let nsError = error as NSError
        if nsError.domain == NSURLErrorDomain
            && (nsError.code == NSURLErrorTimedOut || nsError.code == NSURLErrorNetworkConnectionLost) {
            return true
        }
        let lower = error.localizedDescription.lowercased()
        if lower.contains("connect timed out") || lower.contains("connection timed out") {
            return false
        }
        return lower.contains("timed out")
            || lower.contains("timeout")
            || lower.contains("deadline exceeded")
            || lower.contains("connection reset")
            || lower.contains("connection lost")
    }

    /// Explicitly records a real user open/read on `projectionStore` (never called by background
    /// preloads, previews, or summary refreshes).
    public func recordRealUserConversationAccess(
        _ cascadeId: String,
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        guard !cascadeId.isEmpty else { return }
        let storeRef = projectionStore
        Task(priority: .utility) {
            await storeRef.recordRealUserVisit(cascadeId: cascadeId, nowEpochMs: nowEpochMs)
        }
    }

    internal func migrateCascadeSession(from oldId: String, to newId: String, fallbackSteps: [CascadeStep]? = nil) {
        guard !newId.isEmpty, oldId != newId else { return }
        aliasSendChain(from: oldId, to: newId)
        migratedSourceCascadeIdByNewId[newId] = oldId
        if oldId.hasPrefix("cas-") && !newId.hasPrefix("cas-") {
            migratedCascadeIdByDraftId[oldId] = newId
        }
        migratePendingPinOverride(from: oldId, to: newId)
        migratePendingArchiveOverride(from: oldId, to: newId)
        if let migratedPreset = conversationPermissionPresets.removeValue(forKey: oldId) {
            conversationPermissionPresets[newId] = migratedPreset
        }
        if let migratedModel = conversationModelConfigs.removeValue(forKey: oldId) {
            conversationModelConfigs[newId] = migratedModel
        }
        locallyCreatedEmptyCascadeIds.remove(oldId)
        locallyCreatedEmptyCascadeIds.remove(newId)
        syncedStepsMarkerByCascadeId.removeValue(forKey: oldId)
        syncedStepsMarkerByCascadeId.removeValue(forKey: newId)
        recentlyCreatedCascadeExpiryById.removeValue(forKey: oldId)
        recentlyCreatedCascadeExpiryById[newId] = Date().addingTimeInterval(120)
        if let activeUntil = optimisticActiveUntilByCascadeId.removeValue(forKey: oldId) {
            optimisticActiveUntilByCascadeId[newId] = activeUntil
        }
        if let migratedTurns = pendingOptimisticTurnsByCascadeId.removeValue(forKey: oldId), !migratedTurns.isEmpty {
            let updatedTurns = migratedTurns.map { turn in
                var copy = turn
                copy.isBrandNewSession = true
                copy.identity.cascadeId = newId
                copy.step.cascadeId = newId
                return copy
            }
            var existingNewTurns = pendingOptimisticTurnsByCascadeId[newId] ?? []
            for turn in updatedTurns where !existingNewTurns.contains(where: { $0.clientMessageId == turn.clientMessageId }) {
                existingNewTurns.append(turn)
            }
            pendingOptimisticTurnsByCascadeId[newId] = existingNewTurns
        }
        if let migratedMappings = confirmedMessageMappingsByCascadeId.removeValue(forKey: oldId), !migratedMappings.isEmpty {
            var targetMappings = confirmedMessageMappingsByCascadeId[newId] ?? [:]
            for (cmid, mapping) in migratedMappings {
                var moved = mapping
                moved.cascadeId = newId
                targetMappings[cmid] = moved
            }
            confirmedMessageMappingsByCascadeId[newId] = targetMappings
        }
        if knownCloudCascadeIds.remove(oldId) != nil {
            knownCloudCascadeIds.insert(newId)
        }
        liveStepPersistDebounceTasks.removeValue(forKey: oldId)?.cancel()
        liveStepPersistInFlightTasks.removeValue(forKey: oldId)?.cancel()
        liveStepPersistGenerationByCascadeId.removeValue(forKey: oldId)
        lastStepsPersistedAtByCascadeId.removeValue(forKey: oldId)
        lastPersistedStepCountByCascadeId.removeValue(forKey: oldId)

        if let migratedConfirmed = confirmedServerStepsByCascadeId.removeValue(forKey: oldId) {
            confirmedServerStepsByCascadeId[newId] = migratedConfirmed.map { step in
                var copy = step
                copy.cascadeId = newId
                return copy
            }
        }
        let oldMigratedSteps = (stepsByCascadeId.removeValue(forKey: oldId) ?? fallbackSteps)?.map { step in
            var copy = step
            copy.cascadeId = newId
            return copy
        }
        let finalMigratedSteps: [CascadeStep]?
        if let existingNew = stepsByCascadeId[newId], !existingNew.isEmpty {
            let merged = mergeRemoteStepsPreservingOptimisticTurn(
                cascadeId: newId,
                remoteSteps: existingNew
            )
            stepsByCascadeId[newId] = merged
            finalMigratedSteps = merged
        } else if let oldMigratedSteps {
            stepsByCascadeId[newId] = oldMigratedSteps
            finalMigratedSteps = oldMigratedSteps
        } else {
            finalMigratedSteps = nil
        }
        if let failed = lastFailedSendByCascadeId.removeValue(forKey: oldId) {
            let migratedFailed = FailedSendSnapshot(
                cascadeId: newId,
                stepIndex: failed.stepIndex,
                message: failed.message,
                attachments: failed.attachments,
                deliveryStrategy: failed.deliveryStrategy,
                errorMessage: failed.errorMessage,
                attemptCount: failed.attemptCount,
                failedAt: failed.failedAt,
                clientMessageId: failed.clientMessageId,
                deliveryStateCode: failed.deliveryStateCode,
                baselineMaxStepIndex: failed.baselineMaxStepIndex,
                draftParts: failed.draftParts
            )
            lastFailedSendByCascadeId[newId] = migratedFailed
            let storeRef = projectionStore
            Task {
                await storeRef.removeFailedSend(cascadeId: oldId)
                await storeRef.saveFailedSend(migratedFailed)
            }
        }
        if kmpTrackedFailedSendCascadeIds.remove(oldId) != nil {
            kmpTrackedFailedSendCascadeIds.insert(newId)
        }
        if let retry = retryingOutboxByCascadeId.removeValue(forKey: oldId) {
            retryingOutboxByCascadeId[newId] = KmpOutboxRetryInfo(
                cascadeId: newId,
                stepIndex: retry.stepIndex,
                attemptCount: retry.attemptCount,
                maxAttempts: retry.maxAttempts,
                nextRetryAt: retry.nextRetryAt,
                isRetryingNow: retry.isRetryingNow,
                lastErrorMessage: retry.lastErrorMessage
            )
        }
        for idx in queuedMessages.indices where queuedMessages[idx].cascadeId == oldId {
            queuedMessages[idx].cascadeId = newId
        }
        for idx in unsentQueuedMessages.indices where unsentQueuedMessages[idx].cascadeId == oldId {
            unsentQueuedMessages[idx].cascadeId = newId
        }
        syncedConfigCascadeIds.insert(newId)
        var summaryToPersist: CascadeSummary? = nil
        if let oldIdx = summaries.firstIndex(where: { $0.cascadeId == oldId }) {
            if let existingNewIdx = summaries.firstIndex(where: {
                $0.cascadeId == newId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, newId)
            }), existingNewIdx != oldIdx {
                let oldSummary = summaries[oldIdx]
                if summaries[existingNewIdx].lastMessagePreview == nil {
                    summaries[existingNewIdx].lastMessagePreview = oldSummary.lastMessagePreview
                }
                if summaries[existingNewIdx].branchName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                   !oldSummary.branchName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                   !AntigravityCloudDetector.isNoProjectSlug(summaries[existingNewIdx].projectSlug) {
                    summaries[existingNewIdx].branchName = oldSummary.branchName
                }
                if summaries[existingNewIdx].workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                   !oldSummary.workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                   !AntigravityCloudDetector.isNoProjectSlug(summaries[existingNewIdx].projectSlug) {
                    summaries[existingNewIdx].workspaceUri = oldSummary.workspaceUri
                }
                if oldSummary.isPinned && !summaries[existingNewIdx].hasAuthoritativeAnnotations {
                    summaries[existingNewIdx].isPinned = true
                }
                if summaries[existingNewIdx].isCloud || oldSummary.isCloud {
                    knownCloudCascadeIds.insert(summaries[existingNewIdx].cascadeId)
                }
                summaryToPersist = summaries[existingNewIdx]
                summaries.remove(at: oldIdx)
            } else {
                summaries[oldIdx].cascadeId = newId
                if summaries[oldIdx].isCloud {
                    knownCloudCascadeIds.insert(newId)
                }
                summaryToPersist = summaries[oldIdx]
            }
        } else if let existingNew = summaries.first(where: {
            $0.cascadeId == newId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, newId)
        }) {
            summaryToPersist = existingNew
        }
        migrateDraft(from: oldId, to: newId)
        if activeCascadeId == oldId || activeCascadeId.isEmpty {
            activeCascadeId = newId
            if case .cascadeChat = activeRoute {
                activeRoute = .cascadeChat(newId)
            }
        }
        if !isVerificationMode {
            let storeRef = projectionStore
            let stepsSnapshot = finalMigratedSteps
            if let stepsSnapshot, !stepsSnapshot.isEmpty {
                markStepsPersistedToDisk(stepsSnapshot, for: newId)
            }
            Task {
                if let stepsSnapshot, !stepsSnapshot.isEmpty {
                    await storeRef.saveProjectedSteps(stepsSnapshot, for: newId)
                }
                await storeRef.removeProjectedSteps(for: oldId)
            }
            if let summaryToPersist {
                scheduleDebouncedHostProjectionPersist(for: summaryToPersist)
            }
        }
    }

    internal func markStepQueuedInOutbox(cascadeId: String, stepIndex: Int) {
        if var pendingTurns = pendingOptimisticTurnsByCascadeId[cascadeId] {
            for idx in pendingTurns.indices where pendingTurns[idx].step.stepIndex == stepIndex {
                pendingTurns[idx].step.isQueuedInOutbox = true
            }
            pendingOptimisticTurnsByCascadeId[cascadeId] = pendingTurns
        }
        guard var steps = stepsByCascadeId[cascadeId],
              let idx = steps.lastIndex(where: { $0.stepIndex == stepIndex && $0.type == .userInput }) else {
            return
        }
        steps[idx].isQueuedInOutbox = true
        stepsByCascadeId[cascadeId] = steps
    }

    /// Replays queued messages whenever the next one is due. At most one loop runs; a call while it runs makes it
    /// look at the queue again. Matches KMP `OutboxReplayLoop`.
    internal func schedulePendingOutboxAutoReplay() {
        guard !isVerificationMode, !isNetworkingSuspended else { return }
        outboxAutoReplayRequests &+= 1
        outboxAutoReplaySleep?.cancel()
        guard outboxAutoReplayTask == nil else { return }
        outboxAutoReplayTask = Task { @MainActor [weak self] in
            await self?.runOutboxAutoReplayLoop()
            // A cancelled loop was already replaced or stopped by whoever cancelled it.
            if !Task.isCancelled { self?.outboxAutoReplayTask = nil }
        }
    }

    private func runOutboxAutoReplayLoop() async {
        let delays = outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
        var lastMovableIds: Set<UUID> = []
        var idleSeconds: TimeInterval = 0
        while !Task.isCancelled, !isNetworkingSuspended {
            let seenRequests = outboxAutoReplayRequests
            let queue = await projectionStore.loadPendingOutbox()
            guard !Task.isCancelled else { return }
            let movable = OutboxQueuePolicy.movable(
                in: queue,
                failedSends: lastFailedSendByCascadeId,
                migratedDraftIds: migratedCascadeIdByDraftId
            )
            let movableIds = Set(movable.map(\.id))
            if movableIds != lastMovableIds { idleSeconds = 0 }
            lastMovableIds = movableIds
            // Every message leaves the queue after its longest wait, so a queue that stands still for longer is stuck.
            if movable.isEmpty || idleSeconds > Self.staleOutboxTTLSeconds + OutboxWaitPolicy.stuckMarginSeconds {
                if seenRequests == outboxAutoReplayRequests { return }
                idleSeconds = 0
                continue
            }
            let untilDue = movable.map { $0.nextRetryAt?.timeIntervalSinceNow ?? 0 }.min() ?? 0
            let wait = max(0.01, untilDue > 0 ? untilDue : OutboxWaitPolicy.waitDelay(age: idleSeconds, delays: delays))
            await sleepUntilNextOutboxReplay(seconds: wait)
            guard !Task.isCancelled, !isNetworkingSuspended else { return }
            if seenRequests != outboxAutoReplayRequests { continue }
            idleSeconds += wait

            if isDeviceNetworkReachable && (!isLiveBackendConnected || !activeHost.isOnline) {
                _ = await performOfflineRecoveryProbe()
            }
            guard !Task.isCancelled, !isNetworkingSuspended else { return }
            await replayPendingOutboxInternal(
                promotePersistentFailureToRetry: false,
                incrementRetryOnSkippedUnreachable: true
            )
        }
    }

    private func sleepUntilNextOutboxReplay(seconds: TimeInterval) async {
        let sleep = Task<Void, Never> { try? await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000)) }
        outboxAutoReplaySleep = sleep
        await withTaskCancellationHandler { await sleep.value } onCancel: { sleep.cancel() }
    }

    /// Replays persisted offline Durable Outbox user messages in FIFO order once the paired host reconnects.
    public func replayPendingOutbox() async {
        await replayPendingOutboxInternal(
            promotePersistentFailureToRetry: false,
            incrementRetryOnSkippedUnreachable: false
        )
    }

    /// Immediately attempts to flush queued Outbox turns (invoked from the inline "Retry now" badge while connected),
    /// promoting any persistent online failure into `lastFailedSendByCascadeId` + error banner so it never stays stuck.
    public func replayPendingOutboxNow() async {
        outboxAutoReplayTask?.cancel()
        outboxAutoReplayTask = nil
        await replayPendingOutboxInternal(
            promotePersistentFailureToRetry: true,
            incrementRetryOnSkippedUnreachable: true
        )
        schedulePendingOutboxAutoReplay()
    }

    internal func replayPendingOutboxInternal(
        promotePersistentFailureToRetry: Bool,
        incrementRetryOnSkippedUnreachable: Bool = false
    ) async {
        let canReachAnyBackend = (isLiveBackendConnected && activeHost.isOnline)
            || (isCloudOnline && !isCloudReauthRequired)
            || hasAnyOnlineLocalHost
        guard !isVerificationMode,
              !isNetworkingSuspended,
              (kmpEngine != nil || rpcClient != nil || incrementRetryOnSkippedUnreachable || promotePersistentFailureToRetry) else {
            return
        }
        if (!isDeviceNetworkReachable || !canReachAnyBackend) && !incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry {
            return
        }

        if let running = activeOutboxReplayTask {
            // Serialize & coalesce concurrent replay triggers into one follow-up pass after the
            // active pass finishes so reconnect/manual retries never get silently dropped when
            // a background replay is already in flight.
            let mergedPromote = (queuedOutboxReplayFlags?.promote ?? false) || promotePersistentFailureToRetry
            let mergedIncrement = (queuedOutboxReplayFlags?.increment ?? false) || incrementRetryOnSkippedUnreachable
            queuedOutboxReplayFlags = (promote: mergedPromote, increment: mergedIncrement)
            if queuedOutboxReplayTask == nil {
                queuedOutboxReplayTask = Task { @MainActor [weak self] in
                    await running.value
                    guard let self else { return }
                    defer {
                        if self.activeOutboxReplayTask == nil && self.queuedOutboxReplayTask == nil {
                            self.isReplayingOutbox = false
                        }
                    }
                    guard let nextFlags = self.queuedOutboxReplayFlags else { return }
                    self.queuedOutboxReplayFlags = nil
                    self.queuedOutboxReplayTask = nil
                    await self.replayPendingOutboxInternal(
                        promotePersistentFailureToRetry: nextFlags.promote,
                        incrementRetryOnSkippedUnreachable: nextFlags.increment
                    )
                }
            }
            let followUpTask = queuedOutboxReplayTask
            await followUpTask?.value
            return
        }

        // Set `isReplayingOutbox = true` synchronously before spawning `passTask` so callers
        // waiting on `isReplayingOutbox` observe the active replay without a scheduler-hop gap.
        isReplayingOutbox = true
        let passTask = Task { @MainActor [weak self] in
            guard let self else { return }
            defer {
                self.activeOutboxReplayTask = nil
                if self.queuedOutboxReplayTask == nil {
                    self.isReplayingOutbox = false
                }
            }
            await self.executeOutboxReplayPass(
                promotePersistentFailureToRetry: promotePersistentFailureToRetry,
                incrementRetryOnSkippedUnreachable: incrementRetryOnSkippedUnreachable
            )
        }
        activeOutboxReplayTask = passTask
        await passTask.value
    }

    private func executeOutboxReplayPass(
        promotePersistentFailureToRetry: Bool,
        incrementRetryOnSkippedUnreachable: Bool
    ) async {
        let canReachAnyBackend = (isLiveBackendConnected && activeHost.isOnline)
            || (isCloudOnline && !isCloudReauthRequired)
            || hasAnyOnlineLocalHost
        guard !isVerificationMode,
              !isNetworkingSuspended,
              (kmpEngine != nil || rpcClient != nil || incrementRetryOnSkippedUnreachable || promotePersistentFailureToRetry) else {
            return
        }
        if (!isDeviceNetworkReachable || !canReachAnyBackend) && !incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry {
            return
        }

        let cfg = selectedModelConfig
        if let engine = kmpEngine, (isDeviceNetworkReachable && canReachAnyBackend) || promotePersistentFailureToRetry {
            let kmpReplay = promotePersistentFailureToRetry
                ? await engine.replayPendingOutboxNow(
                    modelId: cfg.modelId,
                    effort: cfg.effort,
                    mode: cfg.mode
                )
                : await engine.replayPendingOutboxWithMigrations(
                    modelId: cfg.modelId,
                    effort: cfg.effort,
                    mode: cfg.mode
                )
            for (oldId, newId) in kmpReplay.migratedCascadeIds where !oldId.isEmpty && !newId.isEmpty && oldId != newId {
                migrateCascadeSession(from: oldId, to: newId)
            }
            if kmpReplay.replayedCount > 0 {
                lastBackendActivityAt = Date()
                let refreshedExpiry = Date().addingTimeInterval(90)
                // Only clear `isQueuedInOutbox` on cascades that are NOT still retrying in KMP's
                // durable outbox (partial replay must never clear queued flags on unrelated sessions).
                // Messages behind a failed one are still queued as well.
                let stillRetryingInKmp = Set(retryingOutboxByCascadeId.keys).union(lastFailedSendByCascadeId.keys)
                for cid in Array(pendingOptimisticTurnsByCascadeId.keys) where !stillRetryingInKmp.contains(cid) {
                    if var pendingTurns = pendingOptimisticTurnsByCascadeId[cid] {
                        for idx in pendingTurns.indices where pendingTurns[idx].step.isQueuedInOutbox {
                            pendingTurns[idx].step.isQueuedInOutbox = false
                            pendingTurns[idx].expiresAt = refreshedExpiry
                        }
                        pendingOptimisticTurnsByCascadeId[cid] = pendingTurns
                    }
                }
                for cid in Array(stepsByCascadeId.keys) where !stillRetryingInKmp.contains(cid) {
                    if var steps = stepsByCascadeId[cid], steps.contains(where: \.isQueuedInOutbox) {
                        for idx in steps.indices where steps[idx].isQueuedInOutbox {
                            steps[idx].isQueuedInOutbox = false
                        }
                        stepsByCascadeId[cid] = steps
                        await projectionStore.saveProjectedSteps(steps, for: cid)
                    }
                }
                if !activeCascadeId.isEmpty && !activeCascadeId.hasPrefix("cas-") {
                    syncedStepsMarkerByCascadeId.removeValue(forKey: activeCascadeId)
                    let activeIsCloud = resolveEffectiveCloudRuntime(for: activeCascadeId)
                    optimisticActiveUntilByCascadeId[activeCascadeId] = Date().addingTimeInterval(
                        Self.optimisticSendWindow(isCloud: activeIsCloud)
                    )
                    syncStepsForCascade(activeCascadeId, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
                }
            }
        }

        let pending = await projectionStore.loadPendingOutbox()
        if pending.isEmpty {
            pendingOutboxCount = kmpPendingOutboxCount
            return
        }

        let delays = outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
        let maxRetries = max(1, delays.count)

        func promoteSwiftOutboxEntryToFailed(
            _ entry: OutboxEntry,
            targetCascadeId: String,
            messageBody: String,
            reason: String,
            attempts: Int,
            clientMessageId: String? = nil
        ) async {
            var waiting = entry
            waiting.cascadeId = targetCascadeId
            waiting.lastErrorMessage = reason
            waiting.retryCount = attempts
            waiting.clientMessageId = clientMessageId ?? entry.clientMessageId
            if await keepBehindOtherFailure(waiting, in: targetCascadeId) { return }
            await projectionStore.removeOutboxEntry(id: entry.id)
            let queuedStepIdx = OutboxQueuePolicy.bubbleIndex(
                in: stepsByCascadeId[targetCascadeId] ?? [],
                clientMessageId: entry.clientMessageId,
                stepIndex: entry.stepIndex,
                message: messageBody
            )
            if var steps = stepsByCascadeId[targetCascadeId], let idx = queuedStepIdx {
                steps[idx].isQueuedInOutbox = false
                stepsByCascadeId[targetCascadeId] = steps
                await projectionStore.saveProjectedSteps(steps, for: targetCascadeId)
            }
            let stepIndex = queuedStepIdx.flatMap { stepsByCascadeId[targetCascadeId]?[$0].stepIndex } ?? (entry.stepIndex ?? 0)
            let failedRecord = FailedSendSnapshot(
                cascadeId: targetCascadeId,
                stepIndex: stepIndex,
                message: messageBody,
                attachments: entry.attachments,
                deliveryStrategy: entry.deliveryStrategy,
                errorMessage: reason,
                attemptCount: attempts,
                failedAt: Date(),
                clientMessageId: clientMessageId ?? entry.clientMessageId,
                deliveryStateCode: entry.wasDispatchedOnline
                    ? SendDeliveryState.unknownPendingReconciliation.rawValue
                    : SendDeliveryState.failed.rawValue,
                baselineMaxStepIndex: entry.baselineMaxStepIndex,
                draftParts: entry.draftParts
            )
            await projectionStore.saveFailedSend(failedRecord)
            let remainingCount = await projectionStore.loadPendingOutbox().count
            retryingOutboxByCascadeId.removeValue(forKey: targetCascadeId)
            retryingOutboxByCascadeId.removeValue(forKey: entry.cascadeId)
            pendingOutboxCount = max(remainingCount, kmpPendingOutboxCount)
            lastFailedSendByCascadeId[targetCascadeId] = failedRecord
            markUndelivered(
                clientMessageId: failedRecord.clientMessageId ?? "",
                in: targetCascadeId,
                as: failedRecord.deliveryState
            )
            if activeCascadeId == targetCascadeId {
                stepLoadErrorText = Self.formatSendBannerMessage(reason)
            }
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                summaries[sumIdx].status = .error
                summaries[sumIdx].statusSubtitle = Self.failedSendSubtitle(for: reason)
                scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
            }
        }

        var blockedCascadeKeys: Set<String> = []
        for entry in pending {
            guard !isNetworkingSuspended else { break }
            let rawChainKey = resolveSendChainKey(for: entry.cascadeId)
            if inFlightSwiftOutboxIds.contains(entry.id) {
                if !rawChainKey.isEmpty { blockedCascadeKeys.insert(rawChainKey) }
                if !entry.cascadeId.isEmpty { blockedCascadeKeys.insert(entry.cascadeId) }
                continue
            }
            let messageBody = entry.messageText?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard OutboxQueuePolicy.hasContentToSend(entry) else {
                await projectionStore.removeOutboxEntry(id: entry.id)
                continue
            }

            var targetCascadeId = entry.cascadeId
            var persistedEntry = entry
            if targetCascadeId.hasPrefix("cas-"),
               let upgraded = migratedCascadeIdByDraftId[targetCascadeId],
               !upgraded.isEmpty, !upgraded.hasPrefix("cas-") {
                targetCascadeId = upgraded
                persistedEntry.cascadeId = upgraded
                persistedEntry.isOptimisticDraft = false
                await projectionStore.updateOutboxEntry(persistedEntry)
            }
            let replayChainKey = resolveSendChainKey(for: targetCascadeId.isEmpty ? entry.cascadeId : targetCascadeId)
            let failedBefore = lastFailedSendByCascadeId[targetCascadeId] ?? lastFailedSendByCascadeId[entry.cascadeId]
            let isWaitingForItsTurn = incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry
                && (entry.nextRetryAt?.timeIntervalSinceNow ?? 0) > OutboxWaitPolicy.dueToleranceSeconds
            if OutboxQueuePolicy.isHeld(entry, by: failedBefore)
                || isWaitingForItsTurn
                || (!replayChainKey.isEmpty && blockedCascadeKeys.contains(replayChainKey))
                || (!entry.cascadeId.isEmpty && blockedCascadeKeys.contains(entry.cascadeId))
                || (!targetCascadeId.isEmpty && blockedCascadeKeys.contains(targetCascadeId))
                || hasInFlightSend(for: targetCascadeId)
                || hasInFlightSend(for: entry.cascadeId) {
                if !replayChainKey.isEmpty { blockedCascadeKeys.insert(replayChainKey) }
                if !entry.cascadeId.isEmpty { blockedCascadeKeys.insert(entry.cascadeId) }
                if !targetCascadeId.isEmpty { blockedCascadeKeys.insert(targetCascadeId) }
                continue
            }

            inFlightSwiftOutboxIds.insert(entry.id)
            defer { inFlightSwiftOutboxIds.remove(entry.id) }
            let currentSummary = summaries.first(where: { $0.cascadeId == targetCascadeId })
            let currentSummaryIsCloud = entry.isCloud ?? currentSummary.map { isSummaryCloudRuntime($0) }
            let currentProj = resolveTargetProject(
                for: currentSummary?.projectSlug ?? selectedProjectId,
                isCloudOverride: currentSummaryIsCloud,
                preferredOriginUuid: entry.instanceUuidOverride ?? currentSummary?.originInstanceUuid,
                preferredHostName: currentSummary?.originHostName
            )
            let summaryIsCloud = currentSummaryIsCloud ?? (currentProj?.runtime == .cloud)
            let targetReachable: Bool = {
                guard isDeviceNetworkReachable, (kmpEngine != nil || rpcClient != nil) else { return false }
                if summaryIsCloud {
                    return (activeHost.channel == .cloudRelay)
                        ? (isCloudOnline && !isCloudReauthRequired)
                        : (isLiveBackendConnected && activeHost.isOnline)
                }
                if let uuid = entry.instanceUuidOverride, !uuid.isEmpty {
                    return isLocalHostOnline(instanceId: uuid, hostname: currentSummary?.originHostName)
                }
                return isLiveBackendConnected && activeHost.isOnline
            }()
            let hasWaitedTooLong = !promotePersistentFailureToRetry
                && OutboxWaitPolicy.hasWaitedTooLong(createdAt: entry.createdAt, now: Date())
            if !targetReachable || hasWaitedTooLong {
                if !replayChainKey.isEmpty { blockedCascadeKeys.insert(replayChainKey) }
                if !entry.cascadeId.isEmpty { blockedCascadeKeys.insert(entry.cascadeId) }
                if !targetCascadeId.isEmpty { blockedCascadeKeys.insert(targetCascadeId) }
                if !incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry && !hasWaitedTooLong {
                    continue
                }
                let reason: String = {
                    if targetReachable { return entry.lastErrorMessage ?? "Not sent in time" }
                    if !isDeviceNetworkReachable { return "No internet connection" }
                    if summaryIsCloud { return PocketIonAppNotes.cloudUnreachable }
                    let hostName = resolvedHostName(forInstanceUuid: entry.instanceUuidOverride, fallback: currentSummary?.originHostName)
                    return "\(hostName) is offline"
                }()
                if promotePersistentFailureToRetry || hasWaitedTooLong {
                    await promoteSwiftOutboxEntryToFailed(
                        entry,
                        targetCascadeId: targetCascadeId,
                        messageBody: messageBody,
                        reason: reason,
                        attempts: hasWaitedTooLong ? entry.retryCount : entry.retryCount + 1
                    )
                } else {
                    // Nothing was sent, so waiting must not use up the send attempts.
                    let now = Date()
                    let nextRetryAt = now.addingTimeInterval(
                        OutboxWaitPolicy.waitDelay(age: now.timeIntervalSince(entry.createdAt), delays: delays)
                    )
                    var updated = entry
                    updated.nextRetryAt = nextRetryAt
                    updated.lastErrorMessage = reason
                    await projectionStore.updateOutboxEntry(updated)
                    retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                        cascadeId: targetCascadeId,
                        stepIndex: entry.stepIndex ?? 0,
                        attemptCount: entry.retryCount,
                        maxAttempts: maxRetries,
                        nextRetryAt: nextRetryAt,
                        isRetryingNow: false,
                        lastErrorMessage: reason
                    )
                }
                continue
            }
            retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                cascadeId: targetCascadeId,
                stepIndex: entry.stepIndex ?? 0,
                attemptCount: entry.retryCount,
                maxAttempts: maxRetries,
                nextRetryAt: entry.nextRetryAt,
                isRetryingNow: true,
                lastErrorMessage: entry.lastErrorMessage
            )
            let summaryCloudProjId = entry.cloudProjectId ?? currentSummary?.cloudProjectId ?? currentProj?.cloudProjectId
            let summaryLocalProjId = summaryIsCloud
                ? nil
                : (entry.localProjectId ?? currentSummary?.localProjectId ?? currentProj?.localProjectId)
            let summaryOriginUuid = entry.instanceUuidOverride ?? currentSummary?.originInstanceUuid ?? currentProj?.originInstanceUuid
            let workspaceUri = entry.workspaceUri ?? currentSummary?.workspaceUri ?? currentProj?.workspaceUri ?? selectedWorkspaceUri
            let replayPreset: AgentPermissionPreset = {
                if let raw = entry.permissionPresetRaw, let parsed = AgentPermissionPreset(rawValue: raw) {
                    return parsed
                }
                return effectivePermissionPreset(for: targetCascadeId, isRemoteOverride: summaryIsCloud)
            }()
            let entryAttachments = entry.attachments

            let stableReplayClientMessageId: String = {
                if let explicit = entry.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !explicit.isEmpty {
                    return explicit
                }
                return "msg-\(entry.id.uuidString.lowercased())"
            }()
            if inFlightClientMessageIds.contains(stableReplayClientMessageId) {
                messageDeliveryDiagnostics.recordRetrySuppressed(
                    clientMessageId: stableReplayClientMessageId,
                    cascadeId: targetCascadeId,
                    reason: "replay_already_in_flight"
                )
                continue
            }
            if isClientMessageConfirmed(stableReplayClientMessageId, for: targetCascadeId) {
                messageDeliveryDiagnostics.recordRetrySuppressed(
                    clientMessageId: stableReplayClientMessageId,
                    cascadeId: targetCascadeId,
                    reason: "replay_already_confirmed"
                )
                await projectionStore.removeOutboxEntry(id: entry.id)
                continue
            }
            inFlightClientMessageIds.insert(stableReplayClientMessageId)
            defer { inFlightClientMessageIds.remove(stableReplayClientMessageId) }
            let isOptimistic = persistedEntry.isOptimisticDraft
                || targetCascadeId.isEmpty
                || (targetCascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(targetCascadeId))
            let entryBaseline = entry.baselineMaxStepIndex
            let replayPastedTexts = entry.attachments.compactMap(\.decodedPromptTextItem)
            let replayAssembled = LongText.assemblePrompt(typedText: messageBody, pastedTexts: replayPastedTexts)
            let entryPromptNorm = Self.normalizeOptimisticPrompt(
                replayAssembled.hasPastedTexts ? replayAssembled.fullPromptText : messageBody
            )
            var alreadyCommittedOnServer = !isOptimistic
                && entryBaseline != nil
                && !targetCascadeId.isEmpty
                && !targetCascadeId.hasPrefix("cas-")
                && hasConfirmedMatchingUserInput(
                    cascadeId: targetCascadeId,
                    baselineMaxStepIndex: entryBaseline!,
                    normalizedPrompt: entryPromptNorm
                )
            var verificationProbeFailed = false
            var expiredSessionError: AntigravityRPCError?
            if !alreadyCommittedOnServer,
               !isOptimistic,
               entry.wasDispatchedOnline,
               !targetCascadeId.isEmpty,
               !targetCascadeId.hasPrefix("cas-") {
                var serverProbeSucceeded = false
                var probeSteps: [CascadeStep] = []
                if let engine = kmpEngine {
                    let knownCount = max(
                        (entryBaseline ?? 0) + 1,
                        CascadeStep.coveredStepExtent(in: confirmedServerSteps(for: targetCascadeId))
                    )
                    do {
                        probeSteps = try await engine.syncSteps(
                            cascadeId: targetCascadeId,
                            knownStepCount: knownCount,
                            isCloud: summaryIsCloud,
                            instanceUuidOverride: summaryOriginUuid
                        )
                        serverProbeSucceeded = true
                    } catch is CancellationError {
                        return
                    } catch let error as AntigravityRPCError {
                        if case .unauthorized = error { expiredSessionError = error }
                    } catch {
                        serverProbeSucceeded = false
                    }
                } else if let clientRef = rpcClient {
                    if let baseline = entryBaseline, !summaryIsCloud {
                        do {
                            probeSteps = try await clientRef.fetchTrajectoryStepsProtobuf(
                                cascadeId: targetCascadeId,
                                startIndex: max(0, baseline + 1),
                                endIndex: baseline + 16,
                                instanceUuidOverride: summaryOriginUuid,
                                allowCrossHostFailover: false,
                                allowNonCriticalRepair: false,
                                repairUnknownSteps: false
                            )
                            serverProbeSucceeded = true
                        } catch is CancellationError {
                            return
                        } catch let error as AntigravityRPCError {
                            if case .unauthorized = error { expiredSessionError = error }
                        } catch {
                            serverProbeSucceeded = false
                        }
                    }
                    if !serverProbeSucceeded, expiredSessionError == nil {
                        let existingConfirmed = confirmedServerSteps(for: targetCascadeId)
                        do {
                            probeSteps = try await clientRef.fetchAllTrajectorySteps(
                                cascadeId: targetCascadeId,
                                knownStepCount: max(
                                    (entryBaseline ?? 0) + 1,
                                    CascadeStep.coveredStepExtent(in: existingConfirmed)
                                ),
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: summaryOriginUuid,
                                existingSteps: existingConfirmed,
                                preferTailOnly: true
                            )
                            serverProbeSucceeded = true
                        } catch is CancellationError {
                            return
                        } catch let error as AntigravityRPCError {
                            if case .unauthorized = error { expiredSessionError = error }
                        } catch {
                            serverProbeSucceeded = false
                        }
                    }
                }
                if serverProbeSucceeded {
                    let matchedServerTurn: Bool
                    if let baseline = entryBaseline {
                        matchedServerTurn = probeSteps.contains(where: { step in
                            step.stepIndex > baseline
                                && step.type == .userInput
                                && Self.optimisticPromptMatchesRemote(step.userInput, normalizedOptimistic: entryPromptNorm)
                        })
                    } else {
                        matchedServerTurn = probeSteps
                            .filter { $0.type == .userInput }
                            .suffix(6)
                            .contains(where: { step in
                                Self.optimisticPromptMatchesRemote(step.userInput, normalizedOptimistic: entryPromptNorm)
                            })
                    }
                    if matchedServerTurn {
                        alreadyCommittedOnServer = true
                    }
                } else if expiredSessionError == nil, kmpEngine != nil || rpcClient != nil {
                    // Fail-safe: this turn was already dispatched online once, and we could not
                    // read the server trajectory to verify whether Desktop already committed it.
                    // Never blindly re-send a duplicate copy while verification is failing.
                    verificationProbeFailed = true
                }
            }

            var didCallStartCascade = false
            var didAllocateServerCascade = false
            do {
                if let expiredSessionError {
                    // Waiting cannot fix an expired sign-in, so the user has to see it.
                    throw expiredSessionError
                } else if verificationProbeFailed {
                    throw AntigravityRPCError.httpError(
                        statusCode: 503,
                        body: PocketIonAppNotes.checkingArrival
                    )
                } else if alreadyCommittedOnServer {
                    // Server already committed this turn (e.g., original send succeeded before response dropped);
                    // drop the outbox entry without re-dispatching a duplicate turn.
                } else if let engine = kmpEngine {
                    let outcome = try await engine.sendMessage(
                        cascadeId: targetCascadeId,
                        message: messageBody,
                        workspaceUri: workspaceUri,
                        attachments: entryAttachments,
                        modelId: cfg.modelId,
                        effort: cfg.effort,
                        mode: cfg.mode,
                        agentPersona: cfg.agentPersona,
                        isCloud: summaryIsCloud,
                        cloudProjectId: summaryCloudProjId,
                        permissionPreset: replayPreset,
                        instanceUuidOverride: summaryOriginUuid,
                        isOptimisticDraft: isOptimistic,
                        localProjectId: summaryLocalProjId,
                        deliveryStrategy: entry.deliveryStrategy,
                        clientMessageId: stableReplayClientMessageId,
                        draftParts: entry.draftParts
                    )
                    let resolvedId = outcome.resolvedCascadeId
                    if !resolvedId.isEmpty && resolvedId != targetCascadeId {
                        migrateCascadeSession(from: targetCascadeId, to: resolvedId)
                        targetCascadeId = resolvedId
                        persistedEntry.cascadeId = resolvedId
                        persistedEntry.isOptimisticDraft = false
                    }
                    if !outcome.dispatchedLive {
                        if outcome.queuedInOutbox {
                            if engine.supportsNativeDurableOutbox {
                                // KMP CascadeChatDomainStore has adopted this entry into its single durable
                                // outbox and auto-replay loop; delete the Swift shadow entry so subsequent
                                // replay ticks cannot re-invoke engine.sendMessage and multiply StartCascade.
                                await projectionStore.removeOutboxEntry(id: entry.id)
                                let swiftCount = await projectionStore.loadPendingOutbox().count
                                kmpPendingOutboxCount = max(1, kmpPendingOutboxCount)
                                pendingOutboxCount = max(swiftCount, kmpPendingOutboxCount)
                                let detail = outcome.errorMessage ?? "Host is offline"
                                if retryingOutboxByCascadeId[targetCascadeId] == nil {
                                    retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                                        cascadeId: targetCascadeId,
                                        stepIndex: entry.stepIndex ?? 0,
                                        attemptCount: entry.retryCount,
                                        maxAttempts: maxRetries,
                                        nextRetryAt: Date().addingTimeInterval(delays.first ?? 2.0),
                                        isRetryingNow: false,
                                        lastErrorMessage: detail
                                    )
                                }
                                if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                    summaries[sumIdx].status = .pending
                                    summaries[sumIdx].statusSubtitle = isDeviceNetworkReachable
                                        ? "Queued · Retrying…"
                                        : "Queued · Waiting for network"
                                    scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
                                }
                                continue
                            }
                            throw AntigravityRPCError.httpError(
                                statusCode: 503,
                                body: outcome.errorMessage ?? "Host is offline"
                            )
                        }
                        let rawDetail = (outcome.errorMessage ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                        let formatted = rawDetail.isEmpty ? "Message dispatch failed" : rawDetail
                        await promoteSwiftOutboxEntryToFailed(
                            persistedEntry,
                            targetCascadeId: targetCascadeId,
                            messageBody: messageBody,
                            reason: formatted,
                            attempts: entry.retryCount + 1,
                            clientMessageId: stableReplayClientMessageId
                        )
                        continue
                    }
                } else if let clientRef = rpcClient {
                    let knownSlashCommandsSnapshot = activeSlashCommandsForEncoding
                    var directCloudAtomicSent = false
                    if persistedEntry.isOptimisticDraft || targetCascadeId.isEmpty || targetCascadeId.hasPrefix("cas-") {
                        didCallStartCascade = true
                        let atomicCreatedId: String? = summaryIsCloud
                            ? try await clientRef.tryStartAndSendDirectCloudCascade(
                                workspaceUri: workspaceUri,
                                message: messageBody,
                                attachments: entryAttachments,
                                modelId: cfg.modelId,
                                permissionPreset: replayPreset,
                                cloudProjectId: summaryCloudProjId,
                                isModelAlias: cfg.isModelAlias
                            )
                            : nil
                        let createdId: String
                        if let atomicCreatedId, !atomicCreatedId.isEmpty {
                            directCloudAtomicSent = true
                            createdId = atomicCreatedId
                        } else {
                            var startWorkspaceUri = workspaceUri
                            var startLocalProjectId = summaryLocalProjId
                            if !summaryIsCloud,
                               let baseBranch = self.pendingWorktreeBaseBranchByCascadeId.removeValue(forKey: targetCascadeId)?
                                .trimmingCharacters(in: .whitespacesAndNewlines),
                               !baseBranch.isEmpty,
                               !workspaceUri.isEmpty {
                                let createdWorktree = try await clientRef.createWorktree(
                                    repoUri: workspaceUri,
                                    baseBranchName: baseBranch,
                                    promptText: messageBody,
                                    instanceUuidOverride: summaryOriginUuid
                                )
                                startWorkspaceUri = createdWorktree.worktreeDirUri
                                startLocalProjectId = nil
                                if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                    self.summaries[sumIdx].workspaceUri = createdWorktree.worktreeDirUri
                                }
                                self.invalidateRepoBranches(forRepoUri: workspaceUri, instanceUuid: summaryOriginUuid)
                                Task { @MainActor [weak self] in
                                    _ = await self?.refreshRepoBranches(
                                        repoUri: workspaceUri,
                                        instanceUuidOverride: summaryOriginUuid,
                                        forceRefresh: true
                                    )
                                }
                            }
                            createdId = try await clientRef.startCascade(
                                workspaceUri: startWorkspaceUri,
                                initialPrompt: "",
                                modelId: cfg.modelId,
                                cloudProjectId: summaryCloudProjId,
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: summaryOriginUuid,
                                localProjectId: startLocalProjectId
                            )
                        }
                        if !createdId.isEmpty {
                            didAllocateServerCascade = true
                        }
                        if !createdId.isEmpty && createdId != targetCascadeId {
                            migrateCascadeSession(from: targetCascadeId, to: createdId)
                            targetCascadeId = createdId
                            // Persist the allocated server cascadeId immediately BEFORE SendUserCascadeMessage
                            // so cancellation or process kill never replays StartCascade and orphans this conversation.
                            persistedEntry.cascadeId = createdId
                            persistedEntry.isOptimisticDraft = false
                            await projectionStore.updateOutboxEntry(persistedEntry)
                        }
                    }

                    if !directCloudAtomicSent {
                        // Saved first: if the app is killed while sending, the next start must check the host.
                        persistedEntry.wasDispatchedOnline = true
                        await projectionStore.updateOutboxEntry(persistedEntry)
                        try await clientRef.sendUserCascadeMessage(
                            cascadeId: targetCascadeId,
                            message: messageBody,
                            attachments: entryAttachments,
                            modelId: cfg.modelId,
                            effort: cfg.effort,
                            mode: cfg.mode,
                            agentPersona: cfg.agentPersona,
                            isModelAlias: cfg.isModelAlias,
                            isCloud: summaryIsCloud,
                            permissionPreset: replayPreset,
                            instanceUuidOverride: summaryOriginUuid,
                            deliveryStrategy: entry.deliveryStrategy,
                            clientMessageId: stableReplayClientMessageId,
                            knownSlashCommands: knownSlashCommandsSnapshot,
                            draftParts: entry.draftParts
                        )
                    }
                }

                await projectionStore.removeOutboxEntry(id: entry.id)
                if let failed = lastFailedSendByCascadeId[targetCascadeId], OutboxQueuePolicy.isSameMessage(entry, as: failed) {
                    await projectionStore.removeFailedSend(cascadeId: targetCascadeId)
                    lastFailedSendByCascadeId.removeValue(forKey: targetCascadeId)
                }
                retryingOutboxByCascadeId.removeValue(forKey: targetCascadeId)
                retryingOutboxByCascadeId.removeValue(forKey: entry.cascadeId)
                lastBackendActivityAt = Date()

                if var steps = stepsByCascadeId[targetCascadeId] {
                    if let sent = OutboxQueuePolicy.bubbleIndex(
                        in: steps,
                        clientMessageId: entry.clientMessageId,
                        stepIndex: entry.stepIndex,
                        message: messageBody
                    ) {
                        steps[sent].isQueuedInOutbox = false
                    }
                    stepsByCascadeId[targetCascadeId] = steps
                    await projectionStore.saveProjectedSteps(steps, for: targetCascadeId)
                }
                if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                    summaries[sumIdx].status = .inProgress
                    summaries[sumIdx].statusSubtitle = "Running"
                }
                let shouldPinReplayed = displayOptions.autoPinOnMessage
                    || (entry.isOptimisticDraft && currentSummary?.isPinned == true)
                if shouldPinReplayed && !targetCascadeId.isEmpty {
                    await syncAutoPinToBackend(
                        cascadeId: targetCascadeId,
                        instanceUuidOverride: summaryOriginUuid,
                        previousPinned: currentSummary?.isPinned ?? false,
                        handledByNativeEngine: kmpEngine?.supportsNativePinSync == true
                    )
                }
                if !targetCascadeId.isEmpty {
                    syncedStepsMarkerByCascadeId.removeValue(forKey: targetCascadeId)
                    recentlyCreatedCascadeExpiryById[targetCascadeId] = Date().addingTimeInterval(summaryIsCloud ? 180 : 120)
                    optimisticActiveUntilByCascadeId[targetCascadeId] = Date().addingTimeInterval(
                        Self.optimisticSendWindow(isCloud: summaryIsCloud)
                    )
                    if summaryIsCloud {
                        knownCloudCascadeIds.insert(targetCascadeId)
                    }
                    syncStepsForCascade(targetCascadeId, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
                }
            } catch {
                // These failures happened before the message left the phone, so they are not send attempts.
                let isStillWaiting = verificationProbeFailed || OutboxWaitPolicy.isRefusedBeforeSending(error)
                let nextAttempt = isStillWaiting ? entry.retryCount : entry.retryCount + 1
                let formatted = ProtocolCompatibilityEngine.formatUserFacingSendError(error)
                let shouldQueueThisFailure: Bool = (didCallStartCascade && !didAllocateServerCascade)
                    ? Self.shouldQueueOptimisticDraftStartFailureInOutbox(
                        error,
                        isDeviceNetworkReachable: isDeviceNetworkReachable
                    )
                    : Self.shouldQueueSendFailureInOutbox(
                        error,
                        isDeviceNetworkReachable: isDeviceNetworkReachable
                    )
                let shouldKeepQueued = !promotePersistentFailureToRetry
                    && (isStillWaiting || (nextAttempt < maxRetries && shouldQueueThisFailure))
                if shouldKeepQueued {
                    if !replayChainKey.isEmpty { blockedCascadeKeys.insert(replayChainKey) }
                    if !entry.cascadeId.isEmpty { blockedCascadeKeys.insert(entry.cascadeId) }
                    if !targetCascadeId.isEmpty { blockedCascadeKeys.insert(targetCascadeId) }
                    let now = Date()
                    let nextDelay = isStillWaiting
                        ? OutboxWaitPolicy.waitDelay(age: now.timeIntervalSince(entry.createdAt), delays: delays)
                        : delays[min(nextAttempt, delays.count - 1)]
                    let nextRetryAt = now.addingTimeInterval(nextDelay)
                    var updated = persistedEntry
                    updated.cascadeId = targetCascadeId
                    updated.isOptimisticDraft = targetCascadeId.isEmpty || Self.isOptimisticLocalDraftId(targetCascadeId)
                    updated.retryCount = nextAttempt
                    updated.nextRetryAt = nextRetryAt
                    updated.lastErrorMessage = formatted
                    updated.clientMessageId = stableReplayClientMessageId
                    updated.wasDispatchedOnline = !isStillWaiting || entry.wasDispatchedOnline
                    await projectionStore.updateOutboxEntry(updated)
                    retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                        cascadeId: targetCascadeId,
                        stepIndex: entry.stepIndex ?? 0,
                        attemptCount: nextAttempt,
                        maxAttempts: maxRetries,
                        nextRetryAt: nextRetryAt,
                        isRetryingNow: false,
                        lastErrorMessage: formatted
                    )
                } else {
                    persistedEntry.wasDispatchedOnline = entry.wasDispatchedOnline
                        || (!isStillWaiting && Self.isAmbiguousMidFlightSendFailure(
                            error,
                            isDeviceNetworkReachable: isDeviceNetworkReachable
                        ))
                    await promoteSwiftOutboxEntryToFailed(
                        persistedEntry,
                        targetCascadeId: targetCascadeId,
                        messageBody: messageBody,
                        reason: formatted,
                        attempts: nextAttempt,
                        clientMessageId: stableReplayClientMessageId
                    )
                }
            }
        }

        let remainingSwiftCount = await projectionStore.loadPendingOutbox().count
        pendingOutboxCount = max(remainingSwiftCount, kmpPendingOutboxCount)
    }

    /// Hydrates persisted failed-send records and pending outbox entries from Swift `LocalProjectionStore`
    /// and KMP `FileBackedProjectionStorage` on cold start or foreground resume. Promotes stale (`>10m`)
    /// or exhausted (`>=4` retries) outbox entries into persisted failed sends so stale prompts never fire silently.
    internal func hydratePersistedDeliveryState(now: Date = Date()) async {
        guard !isVerificationMode else { return }

        let persistedQueued = await projectionStore.loadQueuedMessages()
        if !persistedQueued.isEmpty {
            restorePersistedQueuedMessages(persistedQueued)
        }

        let persistedFailed = await projectionStore.loadFailedSends()
        var failedMap: [String: FailedSendSnapshot] = [:]
        for record in persistedFailed where !record.cascadeId.isEmpty {
            failedMap[record.cascadeId] = record
        }

        let delays = outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
        let maxRetries = max(1, delays.count)
        let pending = await projectionStore.loadPendingOutbox()
        var freshRetrying: [String: KmpOutboxRetryInfo] = [:]
        var freshSwiftCount = 0

        for entry in pending {
            guard OutboxQueuePolicy.hasContentToSend(entry) else {
                await projectionStore.removeOutboxEntry(id: entry.id)
                continue
            }
            let messageBody = entry.messageText?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let isExhausted = entry.retryCount >= maxRetries
            let isStale = OutboxWaitPolicy.hasWaitedTooLong(createdAt: entry.createdAt, now: now)
            if let other = failedMap[entry.cascadeId], !OutboxQueuePolicy.isSameMessage(entry, as: other),
               isExhausted || isStale || OutboxQueuePolicy.isHeld(entry, by: other) {
                freshSwiftCount += 1
                continue
            }
            if isExhausted || isStale {
                await projectionStore.removeOutboxEntry(id: entry.id)
                let reason = entry.lastErrorMessage?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
                    ? entry.lastErrorMessage!
                    : (isStale ? "Send timed out while app was closed" : "Host offline (failed after \(maxRetries) retries)")
                let promoted = FailedSendSnapshot(
                    cascadeId: entry.cascadeId,
                    stepIndex: entry.stepIndex ?? 0,
                    message: messageBody,
                    attachments: entry.attachments,
                    deliveryStrategy: entry.deliveryStrategy,
                    errorMessage: reason,
                    attemptCount: entry.retryCount,
                    failedAt: now,
                    clientMessageId: entry.clientMessageId,
                    deliveryStateCode: entry.wasDispatchedOnline
                        ? SendDeliveryState.unknownPendingReconciliation.rawValue
                        : SendDeliveryState.failed.rawValue,
                    baselineMaxStepIndex: entry.baselineMaxStepIndex,
                    draftParts: entry.draftParts
                )
                await projectionStore.saveFailedSend(promoted)
                failedMap[entry.cascadeId] = promoted
                if var steps = stepsByCascadeId[entry.cascadeId],
                   let idx = OutboxQueuePolicy.bubbleIndex(
                       in: steps,
                       clientMessageId: entry.clientMessageId,
                       stepIndex: entry.stepIndex,
                       message: messageBody
                   ),
                   steps[idx].isQueuedInOutbox {
                    steps[idx].isQueuedInOutbox = false
                    stepsByCascadeId[entry.cascadeId] = steps
                    await projectionStore.saveProjectedSteps(steps, for: entry.cascadeId)
                }
            } else {
                freshSwiftCount += 1
                freshRetrying[entry.cascadeId] = KmpOutboxRetryInfo(
                    cascadeId: entry.cascadeId,
                    stepIndex: entry.stepIndex ?? 0,
                    attemptCount: entry.retryCount,
                    maxAttempts: maxRetries,
                    nextRetryAt: entry.nextRetryAt,
                    isRetryingNow: false,
                    lastErrorMessage: entry.lastErrorMessage
                )
            }
        }

        let cidsToWarm = Set(failedMap.keys).union(freshRetrying.keys)
        for cid in cidsToWarm {
            var steps = stepsByCascadeId[cid] ?? []
            if steps.isEmpty {
                let diskSteps = await projectionStore.loadProjectedSteps(cascadeId: cid)
                if !diskSteps.isEmpty {
                    steps = diskSteps
                    stepsByCascadeId[cid] = diskSteps
                    harvestEmbedResources(from: diskSteps)
                }
            }
            if let failed = failedMap[cid] {
                let failedBubble = OutboxQueuePolicy.bubbleIndex(
                    in: steps,
                    clientMessageId: failed.clientMessageId,
                    stepIndex: failed.stepIndex,
                    message: failed.message
                )
                // A bubble may have been saved without the local mark, so a step with the ID of the message is no proof.
                let stepsOfHost = steps.filter { step in
                    !step.isQueuedInOutbox && !step.isOptimisticLocal
                        && (step.clientMessageId == nil || step.clientMessageId != failed.clientMessageId)
                }
                if failed.stepIndex > 0 || failed.baselineMaxStepIndex != nil,
                   stepsOfHost.contains(where: { $0.stepIndex > failed.stepIndex }),
                   isFailedMessage(failed, in: cid, amongHostSteps: stepsOfHost) {
                    failedMap.removeValue(forKey: cid)
                    await projectionStore.removeFailedSend(cascadeId: cid)
                    continue
                }
                let hasUserBubble = failedBubble != nil
                let preservedStep: CascadeStep
                if let failedBubble {
                    preservedStep = steps[failedBubble]
                } else {
                    preservedStep = Self.failedMessageBubble(
                        for: failed,
                        in: cid,
                        stepIndex: max(failed.stepIndex, (steps.map(\.stepIndex).max() ?? -1) + 1)
                    )
                }
                if !hasUserBubble {
                    steps.append(preservedStep)
                    stepsByCascadeId[cid] = steps
                    await projectionStore.saveProjectedSteps(steps, for: cid)
                }
                let failedClientId: String = {
                    if let explicit = failed.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !explicit.isEmpty {
                        return explicit
                    }
                    return "hydrated-fail-\(cid)-\(preservedStep.stepIndex)"
                }()
                if !isClientMessageConfirmed(failedClientId, for: cid),
                   !(pendingOptimisticTurnsByCascadeId[cid]?.contains(where: {
                       $0.clientMessageId == failedClientId || $0.step.stepIndex == preservedStep.stepIndex
                   }) ?? false) {
                    var protectedStep = preservedStep
                    protectedStep.clientMessageId = failedClientId
                    protectedStep.localDisplayId = protectedStep.localDisplayId ?? failedClientId
                    protectedStep.isOptimisticLocal = true
                    let confirmed = allKnownConfirmedSteps(for: cid)
                    let failedBaseline = failed.baselineMaxStepIndex ?? max(-1, failed.stepIndex - 1)
                    let preExisting = Set(confirmed.filter { $0.type == .userInput && $0.stepIndex <= failedBaseline }.map(\.stepIndex))
                    let identity = MessageIdentity(
                        clientMessageId: failedClientId,
                        hostId: activeMessageHostScope(for: cid),
                        cascadeId: cid,
                        createdAtMs: Int64(failed.failedAt.timeIntervalSince1970 * 1000.0),
                        sendSequence: allocateSendSequence(),
                        localDisplayId: protectedStep.localDisplayId
                    )
                    let failedPasted = failed.attachments.compactMap(\.decodedPromptTextItem)
                    let failedAssembled = LongText.assemblePrompt(typedText: failed.message, pastedTexts: failedPasted)
                    let failedFull = failedAssembled.hasPastedTexts ? failedAssembled.fullPromptText : failed.message
                    pendingOptimisticTurnsByCascadeId[cid, default: []].append(
                        PendingMessageRecord(
                            identity: identity,
                            baselineMaxStepIndex: failedBaseline,
                            preExistingUserStepIndices: preExisting,
                            normalizedPrompt: Self.normalizeOptimisticPrompt(failedFull),
                            attachmentSignature: AttachmentMatchSignature.fromStep(protectedStep),
                            isBrandNewSession: Self.isOptimisticLocalDraftId(cid) || failedBaseline < 0,
                            deliveryState: failed.deliveryState,
                            step: protectedStep,
                            expiresAt: now.addingTimeInterval(60),
                            baselineMinLoadedStepIndex: confirmed.map(\.stepIndex).min(),
                            baselineFromConfirmedSteps: !confirmed.isEmpty
                        )
                    )
                }
                lastFailedSendByCascadeId[cid] = failed
                if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                    summaries[sumIdx].status = .error
                    summaries[sumIdx].statusSubtitle = Self.failedSendSubtitle(for: failed.errorMessage)
                }
                if activeCascadeId == cid && (stepLoadErrorText == nil || stepLoadErrorText?.isEmpty == true) {
                    stepLoadErrorText = Self.formatSendBannerMessage(failed.errorMessage)
                }
            }
        }

        for (cid, info) in freshRetrying {
            retryingOutboxByCascadeId[cid] = info
        }
        pendingOutboxCount = max(freshSwiftCount, kmpPendingOutboxCount)

        if freshSwiftCount > 0 {
            schedulePendingOutboxAutoReplay()
        }

        if let engine = kmpEngine {
            startKmpChatDeliveryStateSubscriptionIfNeeded()
            _ = await engine.hydratePersistedDeliveryState()
        }
    }

    public func stopActiveCascadeStreaming() {
        stopCascadeStreaming(activeCascadeId)
    }

    /// Stops any active/running/waiting conversation by ID (used by both the chat Stop button
    /// and the sidebar conversation context menu).
    public func stopCascadeStreaming(_ cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        let cancelledInFlightSend = cancelInFlightSends(for: cascadeId)
        optimisticActiveUntilByCascadeId.removeValue(forKey: cascadeId)
        syncedStepsMarkerByCascadeId.removeValue(forKey: cascadeId)
        rememberManualStop(of: cascadeId)
        clearStreamingIdleGrace(for: cascadeId)
        lastNotifiedAlertSignatureByCascadeId.removeValue(forKey: cascadeId)
        clearUnsentQueuedMessages(for: cascadeId)
        let stepsBefore = stepsByCascadeId[cascadeId]
        if var currentSteps = stepsByCascadeId[cascadeId] {
            for i in currentSteps.indices where currentSteps[i].status == .inProgress || currentSteps[i].status == .pending || currentSteps[i].status == .waiting {
                currentSteps[i].status = .cancelled
            }
            stepsByCascadeId[cascadeId] = currentSteps
        }
        let summaryBefore = summaries.first(where: { $0.cascadeId == cascadeId })
        let originUuid = summaryBefore?.originInstanceUuid
        if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) {
            summaries[sumIdx].status = .cancelled
            summaries[sumIdx].statusSubtitle = "Stopped"
        }
        let cid = cascadeId
        let stop = StopToUndo(
            cascadeId: cid,
            stepsBefore: stepsBefore,
            stepsShown: stepsByCascadeId[cid],
            summaryBefore: summaryBefore
        )
        let clientRef = rpcClient
        let engineRef = kmpEngine
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        Task { [weak self] in
            guard !isVerify else { return }
            if cancelledInFlightSend && Self.isOptimisticLocalDraftId(cid) && engineRef == nil {
                return
            }
            do {
                if let engineRef {
                    try await engineRef.cancelActiveTurn(cascadeId: cid, instanceUuidOverride: originUuid)
                } else if let clientRef {
                    try await clientRef.cancelCascadeInvocation(cascadeId: cid, instanceUuidOverride: originUuid)
                } else {
                    return
                }
                await self?.refreshHostCapabilitiesFromClient()
                if !cancelledInFlightSend, let self, self.activeCascadeId == cid {
                    self.flushNextQueuedMessageIfIdle()
                }
            } catch {
                guard let self, isLive else { return }
                if cancelledInFlightSend {
                    return
                }
                self.undo(stop)
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .backgroundTaskControl,
                    what: ("stop the conversation", "停止对话"),
                    retry: { [weak self] in self?.stopCascadeStreaming(cid) }
                )
            }
        }
    }

    /// Stops an active conversation from a background Live Activity intent and awaits the
    /// remote cancel RPC before returning so iOS does not suspend the process mid-request.
    @discardableResult
    public func cancelCascadeStreamingFromLiveActivity(_ cascadeId: String) async -> Bool {
        let cid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cid.isEmpty else { return false }
        let cancelledInFlightSend = cancelInFlightSends(for: cid)
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        if isLive && kmpEngine == nil && rpcClient == nil {
            return cancelledInFlightSend
        }
        beginInteractivePriorityRequest()
        defer { endInteractivePriorityRequest() }
        optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
        syncedStepsMarkerByCascadeId.removeValue(forKey: cid)
        rememberManualStop(of: cid)
        clearStreamingIdleGrace(for: cid)
        lastNotifiedAlertSignatureByCascadeId.removeValue(forKey: cid)
        let stepsBefore = stepsByCascadeId[cid]
        if var currentSteps = stepsBefore {
            for i in currentSteps.indices where currentSteps[i].status == .inProgress || currentSteps[i].status == .pending || currentSteps[i].status == .waiting {
                currentSteps[i].status = .cancelled
            }
            stepsByCascadeId[cid] = currentSteps
        }
        let summaryBefore = summaries.first(where: { $0.cascadeId == cid })
        let originUuid = summaryBefore?.originInstanceUuid
        if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
            summaries[sumIdx].status = .cancelled
            summaries[sumIdx].statusSubtitle = "Stopped"
            summaries[sumIdx].pendingInteractionTitle = nil
            summaries[sumIdx].pendingWaitingSteps = []
            summaries[sumIdx].blockedSubagentCount = 0
        }
        let stop = StopToUndo(
            cascadeId: cid,
            stepsBefore: stepsBefore,
            stepsShown: stepsByCascadeId[cid],
            summaryBefore: summaryBefore
        )
        guard !isVerificationMode else { return true }
        if cancelledInFlightSend && Self.isOptimisticLocalDraftId(cid) && kmpEngine == nil {
            return true
        }
        do {
            if let engineRef = kmpEngine {
                try await engineRef.cancelActiveTurn(cascadeId: cid, instanceUuidOverride: originUuid)
            } else if let clientRef = rpcClient {
                try await clientRef.cancelCascadeInvocation(cascadeId: cid, instanceUuidOverride: originUuid)
            } else {
                return cancelledInFlightSend
            }
            await refreshHostCapabilitiesFromClient()
            return true
        } catch {
            if cancelledInFlightSend {
                return true
            }
            undo(stop)
            return false
        }
    }

    /// What a Stop found, and which steps it left on the page.
    private struct StopToUndo {
        let cascadeId: String
        let stepsBefore: [CascadeStep]?
        let stepsShown: [CascadeStep]?
        let summaryBefore: CascadeSummary?
    }

    /// The computer didn't take the Stop and goes on, so the conversation does too, unless something newer has come since.
    private func undo(_ stop: StopToUndo) {
        forgetManualStop(of: stop.cascadeId)
        if let stepsBefore = stop.stepsBefore, stepsByCascadeId[stop.cascadeId] == stop.stepsShown {
            stepsByCascadeId[stop.cascadeId] = stepsBefore
        }
        // Only what the Stop changed: it may have been read or pinned meanwhile.
        if let before = stop.summaryBefore,
           let index = summaries.firstIndex(where: { $0.cascadeId == stop.cascadeId }),
           summaries[index].status == .cancelled, summaries[index].updatedAt == before.updatedAt {
            summaries[index].status = before.status
            summaries[index].statusSubtitle = before.statusSubtitle
            summaries[index].pendingInteractionTitle = before.pendingInteractionTitle
            summaries[index].pendingWaitingSteps = before.pendingWaitingSteps
            summaries[index].blockedSubagentCount = before.blockedSubagentCount
        }
    }

    private func rememberManualStop(of cascadeId: String) {
        manuallyCancelledCascadeIds.insert(cascadeId)
        // One the computer hasn't confirmed can still get another number: it would look like a newer message.
        let last = lastMessage(in: cascadeId)
        lastMessageAtManualStop[cascadeId] = last?.isOptimisticLocal == false ? last?.stepIndex : nil
    }

    /// The person stopped this turn. A message since then begins another one, also when it was written on the computer.
    public func isTurnManuallyCancelled(_ cascadeId: String) -> Bool {
        guard let stopped = manuallyCancelledCascadeIds.first(where: {
            $0 == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
        }) else { return false }
        guard let before = lastMessageAtManualStop[stopped], let now = lastMessage(in: cascadeId) else { return true }
        return now.stepIndex <= before
    }

    private func lastMessage(in cascadeId: String) -> CascadeStep? {
        stepsByCascadeId[cascadeId]?.last { $0.type == .userInput }
    }

    /// The conversation goes on after a Stop, or the Stop failed.
    internal func forgetManualStop(of cascadeId: String) {
        manuallyCancelledCascadeIds = manuallyCancelledCascadeIds.filter {
            $0 != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
        }
        lastMessageAtManualStop = lastMessageAtManualStop.filter { manuallyCancelledCascadeIds.contains($0.key) }
    }

    // MARK: - Step Expansion & Face ID Command Approval Actions (`UE07`, `UE13`)

    public func toggleThinkingExpanded(stepId: String) {
        if expandedThinkingStepIds.contains(stepId) {
            expandedThinkingStepIds.remove(stepId)
        } else {
            expandedThinkingStepIds.insert(stepId)
        }
        timelineInteractionRevision &+= 1
    }

    public func toggleEvidenceGroupExpanded(groupId: String, isAutoExpanded: Bool = false) {
        if isAutoExpanded {
            if collapsedLiveEvidenceGroupIds.contains(groupId) {
                collapsedLiveEvidenceGroupIds.remove(groupId)
            } else {
                collapsedLiveEvidenceGroupIds.insert(groupId)
                expandedEvidenceGroupIds.remove(groupId)
                additionalEvidenceStepsByGroup.removeValue(forKey: groupId)
            }
        } else if expandedEvidenceGroupIds.contains(groupId) {
            expandedEvidenceGroupIds.remove(groupId)
            additionalEvidenceStepsByGroup.removeValue(forKey: groupId)
        } else {
            expandedEvidenceGroupIds.insert(groupId)
        }
        timelineInteractionRevision &+= 1
    }

    public func revealEarlierEvidenceSteps(groupId: String) {
        additionalEvidenceStepsByGroup[groupId, default: 0] += 30
        timelineInteractionRevision &+= 1
    }

    public func isTerminalOutputExpanded(for step: CascadeStep) -> Bool {
        expandedTerminalStepIds.contains(step.id)
    }

    public func toggleTerminalOutputExpanded(for step: CascadeStep) {
        toggleTerminalOutputExpanded(stepId: step.id)
    }

    public func toggleTerminalOutputExpanded(stepId: String) {
        if expandedTerminalStepIds.contains(stepId) {
            expandedTerminalStepIds.remove(stepId)
        } else {
            expandedTerminalStepIds.insert(stepId)
        }
        timelineInteractionRevision &+= 1
    }

    public func approveWaitingCommandWithFaceID(stepIndex: Int? = nil) {
        let targetIdx = stepIndex ?? pendingWaitingStep?.stepIndex
        guard let resolvedStepIndex = targetIdx else { return }
        resolveWaitingStep(stepIndex: resolvedStepIndex, decision: .allowWithFaceID)
    }

    public func denyWaitingCommand(stepIndex: Int? = nil) {
        let targetIdx = stepIndex ?? pendingWaitingStep?.stepIndex
        guard let resolvedStepIndex = targetIdx else { return }
        resolveWaitingStep(stepIndex: resolvedStepIndex, decision: .reject)
    }

    /// UE v3 Simple composer redirect while an approval or agent question is waiting:
    /// - For a command / file / browser / MCP approval: denies the active pending approval and
    ///   dispatches the user's text as guidance.
    /// - For an agent question (`.askQuestion` / `.elicitation`): submits the user's text directly
    ///   as a freeform answer.
    /// When `text` is `nil`, consumes `composerDraftText` (and `composerAttachments`, clearing both).
    /// Returns `true` when an active waiting interaction was found and handled.
    @discardableResult
    public func denyPendingApprovalAndSendMessage(
        _ text: String? = nil,
        stepIndex: Int? = nil
    ) -> Bool {
        let isUsingComposerDraft = (text == nil)
        let rawText = text ?? composerDraftText
        let trimmed = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }

        let targetStep: CascadeStep? = {
            if let stepIndex {
                if let exact = pendingWaitingSteps(for: activeCascadeId).first(where: { $0.stepIndex == stepIndex }) {
                    return exact
                }
                return waitingStep(forCascadeId: activeCascadeId, preferredStepIndex: stepIndex)
            }
            return pendingWaitingStep ?? waitingStep(forCascadeId: activeCascadeId)
        }()
        guard let waiting = targetStep else { return false }

        let kind = waiting.effectiveRequestedInteraction?.kind
        let isQuestion = kind == .askQuestion || kind == .elicitation
        // An answer to a question is words only, so files stay in the composer.
        let consumedAttachments: [ComposerAttachmentChip] = isUsingComposerDraft && !isQuestion ? composerAttachments : []
        if isUsingComposerDraft {
            composerDraft = .empty
            if !isQuestion { composerAttachments.removeAll() }
        }

        if isQuestion {
            resolveWaitingStep(
                stepIndex: waiting.stepIndex,
                decision: .answerQuestion(selectedOptions: [], customWriteIn: trimmed),
                stepOverride: waiting,
                typedAnswer: trimmed
            )
            return true
        }

        resolveWaitingStep(
            stepIndex: waiting.stepIndex,
            decision: .reject,
            stepOverride: waiting,
            denialFeedback: trimmed,
            denialFeedbackAttachments: consumedAttachments
        )
        return true
    }

    /// Resolves a notification quick action (`Allow` / `Deny`) even when steps for `cascadeId`
    /// have not yet been loaded into memory.
    ///
    /// `requestId` names the request the notification described (see `ApprovalRequestReference`).
    /// When it is missing, or that request is no longer waiting, nothing is sent: the conversation is
    /// opened for review and `false` is returned so the caller can tell the user.
    @discardableResult
    public func resolveNotificationApprovalAction(
        cascadeId: String,
        requestId: String?,
        allow: Bool
    ) async -> Bool {
        let targetCid = cascadeId.isEmpty ? activeCascadeId : cascadeId
        guard !targetCid.isEmpty else { return false }
        var handled = false
        if requestId != nil {
            await ensureBackgroundActionTransportReady(reason: "notification-action")
            handled = await resolveShownApproval(
                targetCid,
                requestId: requestId,
                allow: allow,
                biometricVerified: allow
            )
        }
        if !handled {
            if activeCascadeId != targetCid {
                selectCascade(targetCid)
            }
            activeRoute = .cascadeChat(targetCid)
        }
        return handled
    }

    /// Returns the most relevant pending waiting step for `cascadeId` from in-memory caches or
    /// summary metadata without switching `activeCascadeId`.
    /// When `preferredStepIndex` is non-nil (and non-negative), prefers an exact waiting step match
    /// before falling back to the latest pending waiting step.
    public func waitingStep(
        forCascadeId cascadeId: String,
        preferredStepIndex: Int? = nil
    ) -> CascadeStep? {
        let (extraWaitings, activeLoadedWaitings, summaryWaitings) = waitingStepCandidates(forCascadeId: cascadeId)
        if let preferredStepIndex, preferredStepIndex >= 0 {
            if let exactExtra = extraWaitings.last(where: { $0.stepIndex == preferredStepIndex && $0.isWaitingForUser }) {
                return exactExtra
            }
            if let exactLoaded = activeLoadedWaitings.last(where: { $0.stepIndex == preferredStepIndex && $0.isWaitingForUser }) {
                return exactLoaded
            }
            if let exactSummary = summaryWaitings.last(where: { $0.stepIndex == preferredStepIndex && $0.isWaitingForUser }) {
                return exactSummary
            }
        }
        if let extra = extraWaitings.last(where: \.isWaitingForUser) {
            return extra
        }
        if let loaded = activeLoadedWaitings.last(where: {
            $0.isWaitingForUser && $0.effectiveRequestedInteraction != nil
        }) {
            return loaded
        }
        if let loadedFallback = activeLoadedWaitings.last(where: \.isWaitingForUser) {
            return loadedFallback
        }
        if let fromSummary = summaryWaitings.last(where: \.isWaitingForUser) {
            return fromSummary
        }
        return nil
    }

    /// The main agent and a subagent can both wait at the same number; then the number identifies neither.
    private func isWaitingStepAmbiguous(at stepIndex: Int, forCascadeId cascadeId: String) -> Bool {
        let (extra, loaded, summary) = waitingStepCandidates(forCascadeId: cascadeId)
        let keys = (extra + loaded + summary)
            .filter { $0.stepIndex == stepIndex && $0.isWaitingForUser }
            .map(\.waitingInteractionKey)
        return Set(keys).count > 1
    }

    private func waitingStepCandidates(
        forCascadeId cascadeId: String
    ) -> (extra: [CascadeStep], loaded: [CascadeStep], summary: [CascadeStep]) {
        let extraWaitings = pendingExtraWaitingSteps(for: cascadeId)
        let loadedSteps = stepsByCascadeId[cascadeId] ?? []
        let ignoredOptimistic = unconfirmedOptimisticStepIndices(for: cascadeId)
        let activeLoadedWaitings = CascadeStep.activeMainWaitingSteps(
            in: loadedSteps,
            ignoringStepIndices: ignoredOptimistic
        )
        let summaryWaitings = (summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })?.pendingWaitingSteps ?? []).filter { ws in
            ws.isWaitingForUser
                && !CascadeStep.isResolvedOrSupersededMainWaitingStep(
                    ws,
                    in: loadedSteps,
                    ignoringStepIndices: ignoredOptimistic
                )
        }
        return (extraWaitings, activeLoadedWaitings, summaryWaitings)
    }

    private func isQuestionWaitingStep(_ step: CascadeStep?) -> Bool {
        guard let kind = step?.effectiveRequestedInteraction?.kind else { return false }
        return kind == .askQuestion || kind == .elicitation
    }

    /// All distinct active waiting steps for `cascadeId` across main-trajectory loaded steps,
    /// subagent waiting overlays, and summary metadata, preferring richer loaded/extra copies.
    public func waitingSteps(forCascadeId cascadeId: String) -> [CascadeStep] {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }
        let (extraWaitings, activeLoadedWaitings, summaryWaitings) = waitingStepCandidates(forCascadeId: trimmed)
        var order: [String] = []
        var byKey: [String: CascadeStep] = [:]
        func upsert(_ step: CascadeStep) {
            guard step.isWaitingForUser else { return }
            let key = step.waitingInteractionKey
            if let existing = byKey[key] {
                if existing.requestedInteraction == nil && step.requestedInteraction != nil {
                    byKey[key] = step
                }
            } else {
                order.append(key)
                byKey[key] = step
            }
        }
        activeLoadedWaitings.forEach(upsert)
        summaryWaitings.forEach(upsert)
        extraWaitings.forEach(upsert)
        return order.compactMap { byKey[$0] }
    }

    /// Returns `true` when every pending waiting interaction for `summary` is a structured question
    /// (`askQuestion` / `elicitation`) that requires opening the conversation to reply rather than
    /// a binary Approve/Deny action.
    public func isWaitingConversationQuestionOnly(_ summary: CascadeSummary) -> Bool {
        let allWaitings = waitingSteps(forCascadeId: summary.cascadeId)
        guard !allWaitings.isEmpty else { return false }
        return allWaitings.allSatisfy(isQuestionWaitingStep)
    }

    /// Concise human-readable preview of the pending approval action for a summary card.
    public func waitingApprovalPreview(for summary: CascadeSummary) -> String? {
        if let step = waitingStep(forCascadeId: summary.cascadeId),
           let formatted = WaitingInteractionPreviewFormatter.formatPreview(step: step),
           !formatted.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return formatted
        }
        if let title = summary.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines),
           !title.isEmpty {
            return title
        }
        return nil
    }

    private func extractBatchApprovalCommandLine(
        step: CascadeStep?,
        summary: CascadeSummary,
        previewFallback: String
    ) -> (preview: String, isCommand: Bool) {
        if let cmd = step?.runCommand?.commandLine.trimmingCharacters(in: .whitespacesAndNewlines),
           !cmd.isEmpty {
            return (cmd, true)
        }
        if let proposed = step?.effectiveRequestedInteraction?.runCommand?.proposedCommandLine.trimmingCharacters(in: .whitespacesAndNewlines),
           !proposed.isEmpty {
            return (proposed, true)
        }
        let isRunCommandKind = step?.effectiveRequestedInteraction?.kind == .runCommand
        let trimmedFallback = previewFallback.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolved = trimmedFallback.isEmpty
            ? (summary.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
            : trimmedFallback
        return (resolved, isRunCommandKind)
    }

    private func riskClassification(
        for step: CascadeStep?,
        summary: CascadeSummary?
    ) -> (level: WatchApprovalRiskLevel, reason: String) {
        guard !isQuestionWaitingStep(step) else { return (.standard, "") }
        let stepPreview = step.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0)?.trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
        let preview: String
        if let summary {
            preview = extractBatchApprovalCommandLine(
                step: step,
                summary: summary,
                previewFallback: stepPreview.isEmpty ? (waitingApprovalPreview(for: summary) ?? "") : stepPreview
            ).preview
        } else if let cmd = step?.runCommand?.commandLine.trimmingCharacters(in: .whitespacesAndNewlines), !cmd.isEmpty {
            preview = cmd
        } else if let proposed = step?.effectiveRequestedInteraction?.runCommand?.proposedCommandLine.trimmingCharacters(in: .whitespacesAndNewlines), !proposed.isEmpty {
            preview = proposed
        } else {
            preview = stepPreview
        }
        guard !preview.isEmpty else { return (.standard, "") }
        return WatchApprovalRiskClassifier.classify(commandLine: preview)
    }

    /// Returns true when any pending approvable action for `summary` is classified as high-risk
    /// (excluding question-only interactions which cannot be batch-approved).
    public func isWaitingApprovalHighRisk(for summary: CascadeSummary) -> Bool {
        guard !isWaitingConversationQuestionOnly(summary) else { return false }
        let approvableSteps = waitingSteps(forCascadeId: summary.cascadeId).filter { !isQuestionWaitingStep($0) }
        if approvableSteps.isEmpty {
            let previewFallback = waitingApprovalPreview(for: summary) ?? ""
            let extracted = extractBatchApprovalCommandLine(
                step: nil,
                summary: summary,
                previewFallback: previewFallback
            )
            guard !extracted.preview.isEmpty else { return false }
            return WatchApprovalRiskClassifier.classify(commandLine: extracted.preview).level == .high
        }
        return approvableSteps.contains { riskClassification(for: $0, summary: summary).level == .high }
    }

    /// A newer Antigravity asks for something this app can't answer yet.
    private func sayRequestIsNotKnown() {
        let language = appearancePreferences.language
        presentCompatibilityNotice(PocketIonComputerWords.fill(
            PocketIonWords.onlyAnsweredOn(PocketIonComputerWords.place, language),
            openConversationComputerName(language),
            language
        ))
    }

    /// Formats a batch approval failure reason into a concise single-line detail for the Home row.
    /// `computer` is the name of the one that was asked. Empty when nobody knows why.
    public static func conciseBatchApprovalFailureReason(
        _ rawReason: String,
        computer: String?,
        _ language: AppLanguage,
        isCloudRelay: Bool = false
    ) -> String {
        let noAnswer = PocketIonComputerWords.didntAnswer(computer, language)
            .trimmingCharacters(in: CharacterSet(charactersIn: ".。"))
        let trimmed = rawReason.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            return noAnswer
        }
        let lower = trimmed.lowercased()
        if lower.contains("timed out")
            || lower.contains("timeout")
            || lower.contains("504")
            || lower.contains("didn't answer")
            || lower.contains("didn’t answer")
            || lower.contains("did not answer")
            || lower.contains("did not respond")
            || lower.contains("could not connect")
            || lower.contains("unable to reach")
            || lower.contains("unreachable")
            || lower.contains("connection refused")
            || lower.contains("network connection was lost")
        {
            return noAnswer
        }
        let firstLine = trimmed
            .components(separatedBy: .newlines)
            .first?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? trimmed
        let reason = PocketIonStoredErrorWords.why(firstLine, computer: computer, language, isCloudRelay: isCloudRelay) ?? ""
        return reason.hasSuffix(".") || reason.hasSuffix("。") ? String(reason.dropLast()) : reason
    }

    /// Builds the oldest-first snapshot of pending conversations for Home batch approval.
    /// High-risk commands are tagged with an explicit risk reason; question-only rows
    /// cannot be batch-approved and remain for manual reply.
    public func buildBatchApprovalItems(for summaries: [CascadeSummary]) -> [BatchApprovalItem] {
        summaries
            .sorted { $0.updatedAt < $1.updatedAt }
            .map { summary in
                let allWaitings = waitingSteps(forCascadeId: summary.cascadeId)
                let approvableSteps = allWaitings.filter { !isQuestionWaitingStep($0) }
                let isQuestionOnly = !allWaitings.isEmpty && approvableSteps.isEmpty
                let step = approvableSteps.last ?? waitingStep(forCascadeId: summary.cascadeId)
                let stepPreviewFallback = step.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0)?.trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
                let previewFallback = stepPreviewFallback.isEmpty ? (waitingApprovalPreview(for: summary) ?? "") : stepPreviewFallback
                let extracted = extractBatchApprovalCommandLine(
                    step: step,
                    summary: summary,
                    previewFallback: previewFallback
                )
                let classification: (level: WatchApprovalRiskLevel, reason: String)
                if !isQuestionOnly {
                    let perStep = approvableSteps.map { riskClassification(for: $0, summary: summary) }
                    if let high = perStep.first(where: { $0.level == .high }) {
                        classification = high
                    } else if !extracted.preview.isEmpty {
                        classification = WatchApprovalRiskClassifier.classify(commandLine: extracted.preview)
                    } else {
                        classification = perStep.last ?? (.standard, "")
                    }
                } else {
                    classification = (.standard, "")
                }
                let riskReason = (!isQuestionOnly && classification.level == .high) ? classification.reason : nil
                let stepSnapshots: [BatchApprovalStepSnapshot] = approvableSteps.map { ws in
                    let wsFallback = WaitingInteractionPreviewFormatter.formatPreview(step: ws)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let wsExtracted = extractBatchApprovalCommandLine(
                        step: ws,
                        summary: summary,
                        previewFallback: wsFallback
                    )
                    return BatchApprovalStepSnapshot(
                        waitingInteractionKey: ws.waitingInteractionKey,
                        stepIndex: ws.stepIndex,
                        expectedCommandPreview: wsExtracted.preview,
                        isSubagent: ws.isSubagentWaitingStep,
                        sourceCascadeId: ws.sourceCascadeId
                    )
                }
                return BatchApprovalItem(
                    cascadeId: summary.cascadeId,
                    title: displayTitle(for: summary),
                    stepIndex: step?.stepIndex,
                    commandPreview: extracted.preview,
                    isCommandPreview: extracted.isCommand,
                    isQuestionOnly: isQuestionOnly,
                    riskLevel: classification.level,
                    riskReason: riskReason,
                    isPreselected: !isQuestionOnly && classification.level != .high,
                    updatedAt: summary.updatedAt,
                    opensPage: step?.effectiveRequestedInteraction?.opensPage == true,
                    pendingSteps: stepSnapshots
                )
            }
    }

    /// The request a notification for `cascadeId` describes. Its text and its Allow must use the same one.
    public func newestWaitingStep(forCascadeId cascadeId: String) -> CascadeStep? {
        pendingWaitingSteps(for: cascadeId).last(where: \.isWaitingForUser)
            ?? waitingStepCandidates(forCascadeId: cascadeId).summary.last
    }

    /// Finds the request `requestId` names among the steps already in memory.
    public func waitingStep(forCascadeId cascadeId: String, requestId: String?) -> CascadeStep? {
        guard let reference = ApprovalRequestReference(encoded: requestId) else { return nil }
        let (extra, loaded, summary) = waitingStepCandidates(forCascadeId: cascadeId)
        return (extra + loaded + summary).first(where: reference.matches)
    }

    /// Applies a decision taken on a notification, Live Activity or the Watch. `requestId` names the
    /// request that was shown there (see `ApprovalRequestReference`). When that exact request is no
    /// longer waiting, nothing else is touched and `false` is returned, so the caller can tell the user.
    @discardableResult
    public func resolveShownApproval(
        _ cascadeId: String,
        requestId: String?,
        allow: Bool,
        biometricVerified: Bool = false,
        decisionOverride: InteractionDecision? = nil
    ) async -> Bool {
        let targetCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !targetCid.isEmpty, let reference = ApprovalRequestReference(encoded: requestId) else { return false }
        let summary = summaries.first(where: {
            $0.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, targetCid)
        })
        let resolvedCid = summary?.cascadeId ?? targetCid
        guard !approvalNeedsCheck(resolvedCid) else { return false }
        let isLive = isLiveApprovalTarget
        if isLive && kmpEngine == nil && rpcClient == nil { return false }
        beginInteractivePriorityRequest()
        defer { endInteractivePriorityRequest() }
        var shown = waitingStep(forCascadeId: resolvedCid, requestId: requestId)
        // One copy that says otherwise means that some copy is old, and only the host knows which. It compares
        // a command it is sent, but nothing else, so an Allow for anything else asks it first as well.
        let isCopyEnough = shown.map { !allow || $0.isComparedByHost } ?? false
        if isLive, !isCopyEnough || hasContradictingCopy(of: reference, cascadeId: resolvedCid) {
            shown = await readShownApproval(reference, cascadeId: resolvedCid, summary: summary)
        }
        guard let shown else { return false }
        return await submitApprovalDecision(
            for: shown,
            cascadeId: resolvedCid,
            summary: summary,
            isLive: isLive,
            allow: allow,
            biometricVerified: biometricVerified,
            decisionOverride: decisionOverride,
            reportsAlreadySettled: true
        )
    }

    private func hasContradictingCopy(of reference: ApprovalRequestReference, cascadeId: String) -> Bool {
        let (extra, loaded, summary) = waitingStepCandidates(forCascadeId: cascadeId)
        return (extra + loaded + summary).contains(where: reference.isContradicted)
    }

    internal var isLiveApprovalTarget: Bool {
        !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
    }

    private func readShownApproval(
        _ reference: ApprovalRequestReference,
        cascadeId: String,
        summary: CascadeSummary?
    ) async -> CascadeStep? {
        do {
            let live = try await readApprovalStep(
                cascadeId,
                source: reference.targetCascadeId,
                index: reference.stepIndex,
                owner: summary?.originInstanceUuid,
                cloud: resolveEffectiveCloudRuntime(for: cascadeId, summary: summary)
            )
            guard let live else { return nil }
            let step = reference.listed(by: cascadeId, live)
            if reference.matches(step) { return step }
            showCurrentRequest(step, cascadeId: cascadeId)
            return nil
        } catch {
            recordExpiredSignIn(error)
            recordConnectionDiagnostic(
                code: "approval-check",
                detail: "step=\(reference.stepIndex) error=\(DrawerRefreshJournal.failure(error))"
            )
            return nil
        }
    }

    /// Resolves a waiting approval for `cascadeId` directly from the Home screen without navigating
    /// into the conversation. Returns `true` if the approval/denial was dispatched, or `false` if
    /// the interaction requires manual reply (e.g. `askQuestion`) or could not be located.
    @discardableResult
    public func resolveWaitingApprovalForConversation(
        _ cascadeId: String,
        allow: Bool,
        preferredStepIndex: Int? = nil,
        biometricVerified: Bool = false,
        decisionOverride: InteractionDecision? = nil,
        stepOverride: CascadeStep? = nil
    ) async -> Bool {
        let targetCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !targetCid.isEmpty else { return false }

        let summary = summaries.first(where: {
            $0.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, targetCid)
        })
        let resolvedCid = summary?.cascadeId ?? targetCid

        guard !approvalNeedsCheck(resolvedCid) else { return false }
        var targetStep = stepOverride ?? waitingStep(forCascadeId: resolvedCid, preferredStepIndex: preferredStepIndex)
        let isLive = isLiveApprovalTarget
        if isLive && kmpEngine == nil && rpcClient == nil {
            return false
        }
        beginInteractivePriorityRequest()
        defer { endInteractivePriorityRequest() }
        if targetStep == nil && isLive {
            let isCloud = resolveEffectiveCloudRuntime(for: resolvedCid, summary: summary)
            if let engine = kmpEngine {
                if let preferredStepIndex, preferredStepIndex >= 0,
                   let single = try? await engine.checkApprovalStep(
                       cascadeId: resolvedCid,
                       sourceCascadeId: resolvedCid,
                       index: preferredStepIndex,
                       origin: summary?.originInstanceUuid,
                       isCloud: isCloud
                   ),
                   single.isWaitingForUser {
                    targetStep = single
                }
                if targetStep == nil,
                   let fetched = try? await engine.syncSteps(
                    cascadeId: resolvedCid,
                    knownStepCount: summary?.stepCount ?? 0,
                    isCloud: isCloud,
                    instanceUuidOverride: summary?.originInstanceUuid
                ), !fetched.isEmpty {
                    stepsByCascadeId[resolvedCid] = fetched
                    targetStep = waitingStep(forCascadeId: resolvedCid, preferredStepIndex: preferredStepIndex)
                }
            } else if let client = rpcClient {
                if let fetched = try? await client.fetchAllTrajectorySteps(
                    cascadeId: resolvedCid,
                    knownStepCount: summary?.stepCount ?? 0,
                    isCloud: isCloud,
                    instanceUuidOverride: summary?.originInstanceUuid,
                    preferTailOnly: true
                ), !fetched.isEmpty {
                    stepsByCascadeId[resolvedCid] = fetched
                    targetStep = waitingStep(forCascadeId: resolvedCid, preferredStepIndex: preferredStepIndex)
                }
            }
        }

        if stepOverride == nil, let preferredStepIndex {
            guard targetStep?.stepIndex == preferredStepIndex,
                  !isWaitingStepAmbiguous(at: preferredStepIndex, forCascadeId: resolvedCid) else {
                return false
            }
        }
        return await submitApprovalDecision(
            for: targetStep,
            cascadeId: resolvedCid,
            summary: summary,
            isLive: isLive,
            allow: allow,
            biometricVerified: biometricVerified,
            decisionOverride: decisionOverride,
            reportsAlreadySettled: false
        )
    }

    /// `reportsAlreadySettled` returns `false` when the host settled the request before this decision
    /// arrived: the decision was not applied, and a surface outside the app has to say so.
    private func submitApprovalDecision(
        for targetStep: CascadeStep?,
        cascadeId resolvedCid: String,
        summary: CascadeSummary?,
        isLive: Bool,
        allow: Bool,
        biometricVerified: Bool,
        decisionOverride: InteractionDecision?,
        reportsAlreadySettled: Bool
    ) async -> Bool {
        if let step = targetStep {
            let kind = step.effectiveRequestedInteraction?.kind
            // Allow is no answer to a question, and an answer allows nothing.
            let isQuestion = kind == .askQuestion || kind == .elicitation
            guard isQuestion == (decisionOverride?.isAnswer ?? false) else { return false }
            if step.effectiveRequestedInteraction?.isUnrecognizedWireMember == true,
               (step.effectiveRequestedInteraction?.rawMemberKey?.isEmpty != false),
               isLive {
                sayRequestIsNotKnown()
                return false
            }
        } else if isLive {
            return false
        }

        let decision: InteractionDecision = decisionOverride ?? {
            if !allow {
                return .reject
            } else if biometricVerified {
                return .allowWithFaceID
            } else {
                return .allowOnce
            }
        }()
        let effectiveAllow = (decision != .reject)
        if let step = targetStep, allowsUnreadRequest(decision, step: step, cascadeId: resolvedCid) { return false }
        lastNotifiedAlertSignatureByCascadeId.removeValue(forKey: resolvedCid)

        let isSubagentTarget = targetStep?.isSubagentWaitingStep == true

        if !isLive {
            if var steps = stepsByCascadeId[resolvedCid], let step = targetStep,
               !isSubagentTarget,
               let idx = steps.firstIndex(where: { $0.stepIndex == step.stepIndex }) {
                steps[idx].status = effectiveAllow ? .done : .cancelled
                stepsByCascadeId[resolvedCid] = steps
                confirmedServerStepsByCascadeId[resolvedCid] = MessageEchoReconciler.extractConfirmedServerSteps(steps)
            }
            if let step = targetStep, let existingExtra = pendingSubagentWaitingStepsByCascadeId[resolvedCid], !existingExtra.isEmpty {
                let remainingExtra = existingExtra.filter { ws in
                    ws.waitingInteractionKey != step.waitingInteractionKey
                        && (isSubagentTarget || ws.isSubagentWaitingStep || ws.stepIndex != step.stepIndex)
                }
                if remainingExtra.isEmpty {
                    pendingSubagentWaitingStepsByCascadeId.removeValue(forKey: resolvedCid)
                } else {
                    pendingSubagentWaitingStepsByCascadeId[resolvedCid] = remainingExtra
                }
            } else if targetStep == nil {
                pendingSubagentWaitingStepsByCascadeId.removeValue(forKey: resolvedCid)
            }
            let remaining = remainingWaitingSteps(afterResolving: targetStep, in: resolvedCid)
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == resolvedCid }) {
                summaries[sumIdx].pendingWaitingSteps = remaining
                summaries[sumIdx].blockedSubagentCount = remaining.filter(\.isSubagentWaitingStep).count
                if remaining.isEmpty {
                    summaries[sumIdx].status = effectiveAllow ? .inProgress : .cancelled
                    summaries[sumIdx].statusSubtitle = effectiveAllow ? "Running" : CascadeSummary.deniedSubtitle
                    summaries[sumIdx].pendingInteractionTitle = nil
                } else {
                    summaries[sumIdx].status = .waiting
                    summaries[sumIdx].statusSubtitle = "Waiting for approval"
                    summaries[sumIdx].pendingInteractionTitle = remaining.last.flatMap {
                        WaitingInteractionPreviewFormatter.formatPreview(step: $0)
                    }
                }
                summaries[sumIdx].updatedAt = Date()
            }
            onWatchCompanionStateDidChange?(true)
            return true
        }

        guard let step = targetStep else { return false }
        let workspaceUri = summary?.workspaceUri ?? selectedWorkspaceUri
        let payload = InteractionBuilder.buildPayload(
            step: step,
            decision: decision,
            workspaceUri: workspaceUri,
            summaryTrajectoryId: isSubagentTarget ? nil : summary?.trajectoryId
        )
        guard let payload else { return false }
        let approvalKey = Self.approvalStateKey(cascadeId: resolvedCid, step: step)
        guard !approvalNeedsCheck(resolvedCid), submittingApprovals[approvalKey] == nil else { return false }
        submittingApprovals[approvalKey] = decision
        approvalFailureByKey.removeValue(forKey: approvalKey)
        lastDispatchedInteraction = payload

        let originUuid = summary?.originInstanceUuid
        let approvalHostId = originUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
            ? originUuid!
            : (summary?.isCloud == true ? "cloud" : activeHost.instanceId)
        let approvalIdentity = ApprovalIdentity(
            accountId: activeAuthUser.isEmpty ? "default" : activeAuthUser,
            hostId: approvalHostId,
            cascadeId: resolvedCid,
            stepIndex: step.stepIndex,
            interactionKey: step.waitingInteractionKey,
            trajectoryRevision: summary?.trajectoryId ?? step.sourceTrajectoryId,
            isSubagent: isSubagentTarget,
            subagentCascadeId: step.sourceCascadeId
        )
        do {
            if let engineRef = kmpEngine {
                var bridgedStep = step
                if !isSubagentTarget,
                   (bridgedStep.sourceTrajectoryId?.isEmpty ?? true),
                   let sumTid = summary?.trajectoryId, !sumTid.isEmpty {
                    bridgedStep.sourceTrajectoryId = sumTid
                }
                _ = try await engineRef.resolveWaitingInteraction(
                    step: bridgedStep,
                    decision: decision,
                    workspaceUri: workspaceUri,
                    instanceUuidOverride: originUuid
                )
            } else if let clientRef = rpcClient {
                try await clientRef.handleCascadeUserInteraction(payload, instanceUuidOverride: originUuid)
            }
            submittingApprovals[approvalKey] = nil
            approvalFailureByKey.removeValue(forKey: approvalKey)
            approvalSyncCoordinator.markSubmissionConfirmed(identity: approvalIdentity)
            hostSyncHealthTracker.recordApprovalVerified(hostId: approvalHostId, fromCache: false)
            syncHealthRevision &+= 1
            if !isSubagentTarget {
                rememberAcknowledgedApproval(
                    cascadeId: resolvedCid,
                    gate: step,
                    resolvedStatus: effectiveAllow ? .done : .cancelled,
                    stepCountBaseline: summary?.stepCount
                )
            }
            applyResolvedWaitingStepLocally(
                cascadeId: resolvedCid,
                targetStep: step,
                decision: decision,
                isSubagentTarget: isSubagentTarget,
                isLive: true
            )
            let hasRemainingWaitings = !waitingSteps(forCascadeId: resolvedCid).isEmpty
            if !hasRemainingWaitings {
                stepConfirmedWaitingCascadeIds.remove(resolvedCid)
                if effectiveAllow {
                    optimisticActiveUntilByCascadeId[resolvedCid] = Date().addingTimeInterval(6.0)
                }
            }
            syncedStepsMarkerByCascadeId.removeValue(forKey: resolvedCid)
            if !isNetworkingSuspended {
                followAfterSending(resolvedCid, pollUntilIdle: effectiveAllow, bypassIdleCache: true)
            }
            onWatchCompanionStateDidChange?(true)
            return true
        } catch {
            submittingApprovals[approvalKey] = nil
            if ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(error) {
                approvalFailureByKey.removeValue(forKey: approvalKey)
                approvalSyncCoordinator.markSubmissionConfirmed(identity: approvalIdentity)
                hostSyncHealthTracker.recordApprovalVerified(hostId: approvalHostId, fromCache: false)
                syncHealthRevision &+= 1
                if !isSubagentTarget {
                    rememberAcknowledgedApproval(
                        cascadeId: resolvedCid,
                        gate: step,
                        resolvedStatus: .done,
                        stepCountBaseline: summary?.stepCount
                    )
                }
                applyResolvedWaitingStepLocally(
                    cascadeId: resolvedCid,
                    targetStep: step,
                    decision: decision,
                    isSubagentTarget: isSubagentTarget,
                    isLive: true
                )
                if waitingSteps(forCascadeId: resolvedCid).isEmpty {
                    stepConfirmedWaitingCascadeIds.remove(resolvedCid)
                }
                syncedStepsMarkerByCascadeId.removeValue(forKey: resolvedCid)
                if !isNetworkingSuspended {
                    followAfterSending(resolvedCid, pollUntilIdle: false, bypassIdleCache: true)
                }
                onWatchCompanionStateDidChange?(true)
                return !reportsAlreadySettled
            }
            if Self.isUncertainApproval(error) {
                approvalSyncCoordinator.markSubmissionResultUnknown(identity: approvalIdentity, reason: DrawerRefreshJournal.failure(error))
                beginApprovalCheck(resolvedCid, step: step, summary: summary)
                return false
            } else {
                approvalSyncCoordinator.markSubmissionFailedPreExecution(identity: approvalIdentity, reason: DrawerRefreshJournal.failure(error))
            }
            // No screen is open to show this, so the app has to know that it must ask for a new sign-in.
            if reportsAlreadySettled { recordExpiredSignIn(error) }
            // The write never changed the step. A late error must not restore a stale summary.
            approvalFailureByKey[approvalKey] = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            refreshRefusedRequest(step, cascadeId: resolvedCid, summary: summary, after: error)
            return false
        }
    }

    private func resolveSingleBatchStep(
        resolvedCid: String,
        step: CascadeStep?,
        expectedStepIndex: Int?,
        summary: CascadeSummary?,
        isLive: Bool,
        validatesAtDispatch: Bool
    ) async -> BatchApprovalItemOutcome {
        if isQuestionWaitingStep(step) {
            return .skippedQuestion
        }
        if isLive && !validatesAtDispatch {
            guard let step else { return .changed }
            do {
                let live = try await readApprovalStep(
                    resolvedCid,
                    step: step,
                    owner: summary?.originInstanceUuid,
                    cloud: resolveEffectiveCloudRuntime(for: resolvedCid, summary: summary)
                )
                if let live, !live.isWaitingForUser {
                    // Already resolved on Desktop: clear stale local approval state cleanly instead of surfacing an error.
                    let originUuid = summary?.originInstanceUuid
                    let approvalHostId = originUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
                        ? originUuid!
                        : (summary?.isCloud == true ? "cloud" : activeHost.instanceId)
                    approvalSyncCoordinator.onStepPageReceived(
                        hostId: approvalHostId,
                        cascadeId: resolvedCid,
                        steps: [live],
                        coveredStartIndex: live.stepIndex,
                        coveredEndExclusive: live.stepIndex + 1,
                        totalStepCount: max(summary?.stepCount ?? 0, live.stepIndex + 1),
                        source: .boundedCatchUp
                    )
                    hostSyncHealthTracker.recordApprovalVerified(hostId: approvalHostId, fromCache: false)
                    syncHealthRevision &+= 1
                    if !step.isSubagentWaitingStep {
                        rememberAcknowledgedApproval(
                            cascadeId: resolvedCid,
                            gate: step,
                            resolvedStatus: live.status == .cancelled ? .cancelled : .done,
                            stepCountBaseline: summary?.stepCount
                        )
                    }
                    applyResolvedWaitingStepLocally(
                        cascadeId: resolvedCid,
                        targetStep: step,
                        decision: live.status == .cancelled ? .reject : .allowOnce,
                        isSubagentTarget: step.isSubagentWaitingStep,
                        isLive: true
                    )
                    if waitingSteps(forCascadeId: resolvedCid).isEmpty {
                        stepConfirmedWaitingCascadeIds.remove(resolvedCid)
                    }
                    return .approved
                }
                let stillMatchesStep = waitingSteps(forCascadeId: resolvedCid).contains(where: {
                    $0.waitingInteractionKey == step.waitingInteractionKey
                })
                guard let live, live.isWaitingForUser,
                      live.effectiveRequestedInteraction == step.effectiveRequestedInteraction,
                      stillMatchesStep,
                      summaries.first(where: { $0.cascadeId == resolvedCid })?.originInstanceUuid == summary?.originInstanceUuid
                else { return .changed }
            } catch {
                return .failed(ProtocolCompatibilityEngine.formatUserFacingRpcError(error))
            }
        }

        let decision = homeBatchApprovalDecision(
            for: step,
            riskLevel: riskClassification(for: step, summary: summary).level
        )
        let approved = await resolveWaitingApprovalForConversation(
            resolvedCid,
            allow: true,
            preferredStepIndex: step?.stepIndex ?? expectedStepIndex,
            biometricVerified: false,
            decisionOverride: decision,
            stepOverride: step
        )
        if approved {
            return .approved
        }
        if approvalNeedsCheck(resolvedCid) { return .checking }
        if let step,
           let failure = approvalFailureMessage(for: step, cascadeId: resolvedCid),
           !failure.isEmpty {
            return .failed(failure)
        }
        if isLive && kmpEngine == nil && rpcClient == nil {
            return .failed("host didn’t answer")
        }
        return .failed("Could not approve pending action")
    }

    private func resolveBatchApprovalItemOnce(
        _ target: BatchApprovalTarget
    ) async -> BatchApprovalItemOutcome {
        if let testHandler = batchApprovalItemHandlerForTesting {
            return await testHandler(target)
        }
        let targetCid = target.cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !targetCid.isEmpty else {
            return .failed("Missing conversation identifier")
        }
        let summary = summaries.first(where: {
            $0.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, targetCid)
        })
        let resolvedCid = summary?.cascadeId ?? targetCid

        if approvalNeedsCheck(resolvedCid) { return .checking }
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let liveWaitings = waitingSteps(forCascadeId: resolvedCid)
        let liveApprovable = liveWaitings.filter { !isQuestionWaitingStep($0) }
        let currentStep = liveApprovable.last ?? waitingStep(forCascadeId: resolvedCid)
        let validatesAtDispatch = kmpEngine?.validatesRelayCommandBeforeWrite == true &&
            activeHost.channel == .cloudRelay
        if isLive && (currentStep == nil || target.expectedStepIndex == nil) { return .changed }
        if !liveWaitings.isEmpty && liveApprovable.isEmpty {
            return .skippedQuestion
        }
        if isQuestionWaitingStep(currentStep) {
            return .skippedQuestion
        }

        if target.expectedSteps.count > 1 {
            let liveByKey = Dictionary(liveApprovable.map { ($0.waitingInteractionKey, $0) }, uniquingKeysWith: { _, latest in latest })
            var matchedSteps: [CascadeStep] = []
            for snap in target.expectedSteps {
                let matched: CascadeStep? = liveByKey[snap.waitingInteractionKey] ?? {
                    let candidates = liveApprovable.filter {
                        $0.stepIndex == snap.stepIndex && $0.isSubagentWaitingStep == snap.isSubagent
                    }
                    return candidates.count == 1 ? candidates[0] : nil
                }()
                guard let live = matched else { continue }
                let expectedSnapPreview = snap.expectedCommandPreview.trimmingCharacters(in: .whitespacesAndNewlines)
                if !expectedSnapPreview.isEmpty, let summary {
                    let liveFallback = WaitingInteractionPreviewFormatter.formatPreview(step: live)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let liveSnapPreview = extractBatchApprovalCommandLine(
                        step: live,
                        summary: summary,
                        previewFallback: liveFallback
                    ).preview.trimmingCharacters(in: .whitespacesAndNewlines)
                    if liveSnapPreview != expectedSnapPreview {
                        return .changed
                    }
                }
                matchedSteps.append(live)
            }
            guard !matchedSteps.isEmpty else { return .changed }
            let limit = max(1, min(4, matchedSteps.count))
            var nextIdx = 0
            var outcomes: [BatchApprovalItemOutcome] = []
            await withTaskGroup(of: BatchApprovalItemOutcome.self) { group in
                while nextIdx < limit {
                    let step = matchedSteps[nextIdx]
                    nextIdx += 1
                    group.addTask {
                        await self.resolveSingleBatchStep(
                            resolvedCid: resolvedCid,
                            step: step,
                            expectedStepIndex: step.stepIndex,
                            summary: summary,
                            isLive: isLive,
                            validatesAtDispatch: validatesAtDispatch
                        )
                    }
                }
                for await outcome in group {
                    outcomes.append(outcome)
                    if nextIdx < matchedSteps.count {
                        let step = matchedSteps[nextIdx]
                        nextIdx += 1
                        group.addTask {
                            await self.resolveSingleBatchStep(
                                resolvedCid: resolvedCid,
                                step: step,
                                expectedStepIndex: step.stepIndex,
                                summary: summary,
                                isLive: isLive,
                                validatesAtDispatch: validatesAtDispatch
                            )
                        }
                    }
                }
            }
            if outcomes.contains(.checking) { return .checking }
            if let failed = outcomes.first(where: { if case .failed = $0 { return true }; return false }) {
                return failed
            }
            if outcomes.contains(.changed) { return .changed }
            let stillWaiting = waitingSteps(forCascadeId: resolvedCid)
            if !stillWaiting.isEmpty {
                return stillWaiting.allSatisfy(isQuestionWaitingStep) ? .skippedQuestion : .changed
            }
            return .approved
        }

        if let expectedIdx = target.expectedStepIndex {
            guard let step = currentStep, step.stepIndex == expectedIdx else {
                return .changed
            }
        }

        let expectedPreview = target.expectedCommandPreview.trimmingCharacters(in: .whitespacesAndNewlines)
        if !expectedPreview.isEmpty, let summary {
            let stepFallback = currentStep.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0)?.trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
            let latestPreview = extractBatchApprovalCommandLine(
                step: currentStep,
                summary: summary,
                previewFallback: stepFallback.isEmpty ? (waitingApprovalPreview(for: summary) ?? "") : stepFallback
            ).preview.trimmingCharacters(in: .whitespacesAndNewlines)
            if latestPreview != expectedPreview {
                return .changed
            }
        }

        let outcome = await resolveSingleBatchStep(
            resolvedCid: resolvedCid,
            step: currentStep,
            expectedStepIndex: currentStep?.stepIndex ?? target.expectedStepIndex,
            summary: summary,
            isLive: isLive,
            validatesAtDispatch: validatesAtDispatch
        )
        if outcome == .approved {
            let stillWaiting = waitingSteps(forCascadeId: resolvedCid)
            if !stillWaiting.isEmpty && stillWaiting.allSatisfy(isQuestionWaitingStep) {
                return .skippedQuestion
            }
        }
        return outcome
    }

    /// Verifies that the target conversation's pending step index and command preview have not
    /// changed since snapshot, then approves it through the same single-Allow path without mutating
    /// `activeCascadeId`. No automatic retry: failed rows expose an explicit per-row Retry action.
    public func resolveBatchApprovalItem(
        _ target: BatchApprovalTarget
    ) async -> BatchApprovalItemOutcome {
        return await resolveBatchApprovalItemOnce(target)
    }

    /// Approves each `BatchApprovalTarget` in parallel (up to `maxConcurrency`, default 4)
    /// without changing `activeCascadeId`, invoking `onItemResolved` as soon as each item lands.
    public func resolveBatchApprovals(
        _ targets: [BatchApprovalTarget],
        maxConcurrency: Int = 4,
        onItemResolved: ((String, BatchApprovalItemOutcome) -> Void)? = nil
    ) async -> [String: BatchApprovalItemOutcome] {
        guard !targets.isEmpty else { return [:] }
        let limit = max(1, min(maxConcurrency, targets.count))
        var results: [String: BatchApprovalItemOutcome] = [:]
        var nextIndex = 0

        await withTaskGroup(of: (String, BatchApprovalItemOutcome).self) { group in
            while nextIndex < limit {
                let target = targets[nextIndex]
                nextIndex += 1
                group.addTask {
                    let outcome = await self.resolveBatchApprovalItem(target)
                    return (target.cascadeId, outcome)
                }
            }
            for await (cascadeId, outcome) in group {
                results[cascadeId] = outcome
                onItemResolved?(cascadeId, outcome)
                if nextIndex < targets.count {
                    let nextTarget = targets[nextIndex]
                    nextIndex += 1
                    group.addTask {
                        let nextOutcome = await self.resolveBatchApprovalItem(nextTarget)
                        return (nextTarget.cascadeId, nextOutcome)
                    }
                }
            }
        }
        return results
    }

    public static func approvalStateKey(cascadeId: String, step: CascadeStep) -> String {
        "\(cascadeId)|\(step.waitingInteractionKey)"
    }

    /// The answer to this request that is on its way to the computer. Nil: none is.
    public func submittingApproval(for step: CascadeStep, cascadeId: String? = nil) -> InteractionDecision? {
        let cid = (cascadeId?.isEmpty == false ? cascadeId! : (step.cascadeId.isEmpty ? activeCascadeId : step.cascadeId))
        return submittingApprovals[Self.approvalStateKey(cascadeId: cid, step: step)]
    }

    public func isSubmittingApproval(for step: CascadeStep, cascadeId: String? = nil) -> Bool {
        submittingApproval(for: step, cascadeId: cascadeId) != nil
    }

    public func approvalFailureMessage(for step: CascadeStep, cascadeId: String? = nil) -> String? {
        let cid = (cascadeId?.isEmpty == false ? cascadeId! : (step.cascadeId.isEmpty ? activeCascadeId : step.cascadeId))
        return approvalFailureByKey[Self.approvalStateKey(cascadeId: cid, step: step)]
    }

    private func remainingWaitingSteps(
        afterResolving targetStep: CascadeStep?,
        in cid: String
    ) -> [CascadeStep] {
        waitingSteps(forCascadeId: cid).filter { ws in
            guard let targetStep else { return false }
            if ws.waitingInteractionKey == targetStep.waitingInteractionKey { return false }
            if !targetStep.isSubagentWaitingStep && !ws.isSubagentWaitingStep && ws.stepIndex == targetStep.stepIndex {
                return false
            }
            return true
        }
    }

    private func applyResolvedWaitingStepLocally(
        cascadeId cid: String,
        targetStep: CascadeStep,
        decision: InteractionDecision,
        isSubagentTarget: Bool,
        isLive: Bool
    ) {
        if isSubagentTarget {
            let currentSubagentWaitings = pendingSubagentWaitingSteps(for: cid)
            let remainingSubagent = currentSubagentWaitings.filter { $0.waitingInteractionKey != targetStep.waitingInteractionKey }
            if remainingSubagent.isEmpty {
                pendingSubagentWaitingStepsByCascadeId.removeValue(forKey: cid)
            } else {
                pendingSubagentWaitingStepsByCascadeId[cid] = remainingSubagent
            }
            if (decision == .alwaysAllowInTurn || decision == .allowInConversation || decision == .alwaysAllow),
               let pattern = targetStep.requestedInteraction?.permission?.suggestedPersistPattern {
                activeTurnGrants.insert(pattern)
                if decision == .alwaysAllow, let spec = targetStep.requestedInteraction?.permission {
                    let ruleAction = PermissionRuleAction(rawValue: spec.action.lowercased()) ?? .command
                    addPermissionRule(PermissionRuleEntry(list: .allow, action: ruleAction, target: pattern))
                }
            }
            let remaining = remainingWaitingSteps(afterResolving: targetStep, in: cid)
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                summaries[sumIdx].pendingWaitingSteps = remaining
                summaries[sumIdx].blockedSubagentCount = remaining.filter(\.isSubagentWaitingStep).count
                if remaining.isEmpty {
                    summaries[sumIdx].status = (decision == .reject) ? .done : .inProgress
                    summaries[sumIdx].statusSubtitle = (decision == .reject)
                        ? CascadeSummary.deniedSubtitle
                        : "Running"
                    summaries[sumIdx].pendingInteractionTitle = nil
                } else {
                    summaries[sumIdx].status = .waiting
                    summaries[sumIdx].statusSubtitle = "Waiting for approval"
                    summaries[sumIdx].pendingInteractionTitle = remaining.last.flatMap {
                        WaitingInteractionPreviewFormatter.formatPreview(step: $0)
                    }
                }
                summaries[sumIdx].updatedAt = Date()
            }
            return
        }

        if let existingExtra = pendingSubagentWaitingStepsByCascadeId[cid], !existingExtra.isEmpty {
            let remainingExtra = existingExtra.filter { ws in
                ws.waitingInteractionKey != targetStep.waitingInteractionKey
                    && (ws.isSubagentWaitingStep || ws.stepIndex != targetStep.stepIndex)
            }
            if remainingExtra.isEmpty {
                pendingSubagentWaitingStepsByCascadeId.removeValue(forKey: cid)
            } else if remainingExtra != existingExtra {
                pendingSubagentWaitingStepsByCascadeId[cid] = remainingExtra
            }
        }

        var steps = stepsByCascadeId[cid] ?? []
        let matchedIdx = steps.firstIndex(where: { $0.stepIndex == targetStep.stepIndex })
        switch decision {
        case .reject:
            if let idx = matchedIdx {
                steps[idx].status = .cancelled
                stepsByCascadeId[cid] = steps
            }
            let remaining = remainingWaitingSteps(afterResolving: targetStep, in: cid)
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                summaries[sumIdx].pendingWaitingSteps = remaining
                summaries[sumIdx].blockedSubagentCount = remaining.filter(\.isSubagentWaitingStep).count
                if remaining.isEmpty {
                    summaries[sumIdx].status = .cancelled
                    summaries[sumIdx].statusSubtitle = CascadeSummary.deniedSubtitle
                    summaries[sumIdx].pendingInteractionTitle = nil
                } else {
                    summaries[sumIdx].status = .waiting
                    summaries[sumIdx].statusSubtitle = "Waiting for approval"
                    summaries[sumIdx].pendingInteractionTitle = remaining.last.flatMap {
                        WaitingInteractionPreviewFormatter.formatPreview(step: $0)
                    }
                }
                summaries[sumIdx].updatedAt = Date()
            }
        case .allowOnce, .allowWithFaceID, .alwaysAllowInTurn, .allowInConversation, .alwaysAllow, .allowWithModifiedCommand, .answerQuestion:
            if (decision == .alwaysAllowInTurn || decision == .allowInConversation || decision == .alwaysAllow),
               let pattern = targetStep.requestedInteraction?.permission?.suggestedPersistPattern {
                activeTurnGrants.insert(pattern)
                if decision == .alwaysAllow, let spec = targetStep.requestedInteraction?.permission {
                    let ruleAction = PermissionRuleAction(rawValue: spec.action.lowercased()) ?? .command
                    addPermissionRule(PermissionRuleEntry(list: .allow, action: ruleAction, target: pattern))
                }
            }
            if let idx = matchedIdx {
                steps[idx].status = .done
            }

            // Advance 7-segment task checklist if present
            if let tbIdx = steps.lastIndex(where: { $0.type == .taskBoundary }),
               var boundary = steps[tbIdx].taskBoundary {
                boundary.completedCount = min(boundary.totalCount, boundary.completedCount + 1)
                boundary.taskName = "Task · \(boundary.completedCount) of \(boundary.totalCount) done"
                for cIdx in boundary.checklist.indices where boundary.checklist[cIdx].status == .waiting {
                    boundary.checklist[cIdx].status = .done
                    boundary.checklist[cIdx].trailingBadge = "p99 4.2ms"
                }
                steps[tbIdx].taskBoundary = boundary
            }

            if matchedIdx != nil {
                stepsByCascadeId[cid] = steps
            }
            let remaining = remainingWaitingSteps(afterResolving: targetStep, in: cid)
            if !remaining.isEmpty {
                if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                    summaries[sumIdx].status = .waiting
                    summaries[sumIdx].statusSubtitle = "Waiting for approval"
                    summaries[sumIdx].pendingWaitingSteps = remaining
                    summaries[sumIdx].blockedSubagentCount = remaining.filter(\.isSubagentWaitingStep).count
                    summaries[sumIdx].pendingInteractionTitle = remaining.last.flatMap {
                        WaitingInteractionPreviewFormatter.formatPreview(step: $0)
                    }
                    summaries[sumIdx].updatedAt = Date()
                }
            } else if !isLive {
                let nextStepIndex = (steps.map(\.stepIndex).max() ?? targetStep.stepIndex) + 1
                let followUp = CascadeStep(
                    cascadeId: cid,
                    stepIndex: nextStepIndex,
                    type: .plannerResponse,
                    status: .done,
                    plannerResponse: PlannerResponsePayload(
                        response: "Allowed — executed `\(targetStep.runCommand?.commandLine ?? "approved action")`. Load test sustained 2,000 req/s with 0 drops.",
                        thinking: "Received HandleCascadeUserInteraction approval on step \(targetStep.stepIndex).",
                        thinkingDurationSeconds: 1.4
                    )
                )
                steps.append(followUp)
                stepsByCascadeId[cid] = steps

                if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                    summaries[sumIdx].status = .done
                    summaries[sumIdx].stepCount = steps.count
                    summaries[sumIdx].currentStepIndex = min(summaries[sumIdx].totalSteps, summaries[sumIdx].currentStepIndex + 1)
                    summaries[sumIdx].statusSubtitle = "Done · Load test passed"
                    summaries[sumIdx].pendingInteractionTitle = nil
                    summaries[sumIdx].pendingWaitingSteps = []
                    summaries[sumIdx].blockedSubagentCount = 0
                    summaries[sumIdx].updatedAt = Date()
                }
            } else if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                summaries[sumIdx].status = .inProgress
                summaries[sumIdx].statusSubtitle = "Running"
                summaries[sumIdx].pendingInteractionTitle = nil
                summaries[sumIdx].pendingWaitingSteps = []
                summaries[sumIdx].blockedSubagentCount = 0
                summaries[sumIdx].updatedAt = Date()
            }
        }
    }

    public func resolveWaitingStep(
        stepIndex: Int,
        decision: InteractionDecision,
        stepOverride: CascadeStep? = nil,
        denialFeedback: String? = nil,
        denialFeedbackAttachments: [ComposerAttachmentChip] = [],
        typedAnswer: String? = nil
    ) {
        let trimmedFeedback = (decision == .reject)
            ? (denialFeedback?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
            : ""
        let cid = activeCascadeId
        // The composer is empty since the tap. What was typed there comes back whenever it wasn't taken.
        let putBack: @MainActor (AntigravitySessionStore) -> Void = {
            $0.putBackInComposer(typedAnswer ?? trimmedFeedback, attachments: denialFeedbackAttachments, cascadeId: cid)
        }
        guard !approvalNeedsCheck(cid) else { return putBack(self) }
        lastNotifiedAlertSignatureByCascadeId.removeValue(forKey: cid)
        let currentSubagentWaitings = pendingSubagentWaitingSteps(for: cid)
        let matchedSubagentStep: CascadeStep? = {
            if let override = stepOverride, override.isSubagentWaitingStep {
                return override
            }
            if let override = stepOverride,
               let byKey = currentSubagentWaitings.first(where: { $0.waitingInteractionKey == override.waitingInteractionKey }) {
                return byKey
            }
            if stepOverride == nil,
               !(stepsByCascadeId[cid]?.contains(where: { $0.stepIndex == stepIndex && $0.isWaitingForUser }) ?? false),
               let byIdx = currentSubagentWaitings.first(where: { $0.stepIndex == stepIndex }) ?? currentSubagentWaitings.last {
                return byIdx
            }
            return nil
        }()

        let isSubagentTarget = matchedSubagentStep != nil
        let steps = stepsByCascadeId[cid] ?? []
        let mainStepIdx = isSubagentTarget ? nil : steps.firstIndex(where: { $0.stepIndex == stepIndex })
        let targetStep: CascadeStep
        if let sub = matchedSubagentStep {
            targetStep = sub
        } else if let mainStepIdx {
            targetStep = stepOverride ?? steps[mainStepIdx]
        } else if let override = stepOverride {
            targetStep = override
        } else {
            return putBack(self)
        }

        let approvalKey = Self.approvalStateKey(cascadeId: cid, step: targetStep)
        guard submittingApprovals[approvalKey] == nil else { return putBack(self) }
        guard !allowsUnreadRequest(decision, step: targetStep, cascadeId: cid) else {
            approvalFailureByKey[approvalKey] = PocketIonAppNotes.requestChanged
            return putBack(self)
        }

        let previousSummary = summaries.first(where: { $0.cascadeId == cid })
        let effectiveWorkspaceUri = previousSummary?.workspaceUri ?? selectedWorkspaceUri
        let payload = InteractionBuilder.buildPayload(
            step: targetStep,
            decision: decision,
            workspaceUri: effectiveWorkspaceUri,
            summaryTrajectoryId: isSubagentTarget ? nil : previousSummary?.trajectoryId
        )
        if payload == nil,
           targetStep.effectiveRequestedInteraction?.isUnrecognizedWireMember == true,
           (hasPairedBackend || isLiveBackendConnected) {
            sayRequestIsNotKnown()
            return putBack(self)
        }
        lastDispatchedInteraction = payload
        approvalFailureByKey.removeValue(forKey: approvalKey)
        if stepLoadErrorText?.hasPrefix("Approval failed:") == true {
            stepLoadErrorText = nil
        }

        let shouldSyncLive = hasComputerToAsk
        let hasLiveTransport = (kmpEngine != nil || rpcClient != nil)

        if let payload, shouldSyncLive, hasLiveTransport {
            // Keep the step in `.waiting` while submitting so the docked approval card stays
            // in place with a loading indicator instead of dismissing prematurely or falling into
            // the conversation stream. If the user navigates away, the RPC completes quietly and
            // any failure stays scoped to this approval card for retry on return.
            submittingApprovals[approvalKey] = decision
            presentedSheet = nil

            let storeRef = projectionStore
            let clientRef = rpcClient
            let engineRef = kmpEngine
            let workspaceUriRef = effectiveWorkspaceUri
            let originUuid = previousSummary?.originInstanceUuid
            let approvalHostId = originUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
                ? originUuid!
                : (previousSummary?.isCloud == true ? "cloud" : activeHost.instanceId)
            let approvalIdentity = ApprovalIdentity(
                accountId: activeAuthUser.isEmpty ? "default" : activeAuthUser,
                hostId: approvalHostId,
                cascadeId: cid,
                stepIndex: targetStep.stepIndex,
                interactionKey: targetStep.waitingInteractionKey,
                trajectoryRevision: previousSummary?.trajectoryId ?? targetStep.sourceTrajectoryId,
                isSubagent: isSubagentTarget,
                subagentCascadeId: targetStep.sourceCascadeId
            )
            let isRejection = (decision == .reject)
            let usesSwiftApprovalOutbox = (engineRef?.supportsNativeDurableOutbox != true)
            let entry = OutboxEntry(cascadeId: cid, kind: .interactionApproval, messageText: "\(payload.stepIndex)")
            let askedAt = waitClock.now()
            // What is said in words was felt when it was sent.
            let isPlainAnswer = if case .answerQuestion = decision { false } else { trimmedFeedback.isEmpty }
            Task { [weak self] in
                if usesSwiftApprovalOutbox {
                    await storeRef.enqueueOutbox(entry)
                }
                var interactionError: String? = nil
                var interactionExpiredOnHost = false
                var uncertain = false
                do {
                    if let engineRef {
                        var bridgedStep = targetStep
                        if !isSubagentTarget,
                           (bridgedStep.sourceTrajectoryId?.isEmpty ?? true),
                           let sumTid = previousSummary?.trajectoryId, !sumTid.isEmpty {
                            bridgedStep.sourceTrajectoryId = sumTid
                        }
                        _ = try await engineRef.resolveWaitingInteraction(
                            step: bridgedStep,
                            decision: decision,
                            workspaceUri: workspaceUriRef,
                            instanceUuidOverride: originUuid
                        )
                    } else if let clientRef {
                        try await clientRef.handleCascadeUserInteraction(payload, instanceUuidOverride: originUuid)
                    }
                } catch {
                    if ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(error) {
                        interactionExpiredOnHost = true
                    } else if Self.isUncertainApproval(error), targetStep.effectiveRequestedInteraction?.kind != .askQuestion,
                              targetStep.effectiveRequestedInteraction?.kind != .elicitation {
                        uncertain = true
                    } else {
                        interactionError = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
                        self?.refreshRefusedRequest(targetStep, cascadeId: cid, summary: previousSummary, after: error)
                    }
                }
                if usesSwiftApprovalOutbox {
                    await storeRef.removeOutboxEntry(id: entry.id)
                }
                guard let self else { return }
                self.submittingApprovals[approvalKey] = nil

                if uncertain {
                    self.approvalSyncCoordinator.markSubmissionResultUnknown(identity: approvalIdentity, reason: "unconfirmed")
                    self.beginApprovalCheck(cid, step: targetStep, summary: previousSummary)
                    return putBack(self)
                }
                if let interactionError {
                    self.approvalSyncCoordinator.markSubmissionFailedPreExecution(identity: approvalIdentity, reason: "rejected")
                    self.optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
                    self.approvalFailureByKey[approvalKey] = interactionError
                    if self.activeCascadeId == cid {
                        self.stepLoadErrorText = "Approval failed: \(interactionError)"
                    }
                    putBack(self)
                    self.feelEnd(in: cid, worked: false, since: askedAt)
                } else {
                    if !interactionExpiredOnHost, isPlainAnswer {
                        self.feelEnd(in: cid, worked: true, since: askedAt)
                    }
                    self.stepConfirmedWaitingCascadeIds.remove(cid)
                    self.approvalSyncCoordinator.markSubmissionConfirmed(identity: approvalIdentity)
                    self.hostSyncHealthTracker.recordApprovalVerified(hostId: approvalHostId, fromCache: false)
                    self.syncHealthRevision &+= 1
                    self.approvalFailureByKey.removeValue(forKey: approvalKey)
                    if !isSubagentTarget {
                        self.rememberAcknowledgedApproval(
                            cascadeId: cid,
                            gate: targetStep,
                            resolvedStatus: isRejection ? .cancelled : .done,
                            stepCountBaseline: previousSummary?.stepCount
                        )
                    }
                    self.applyResolvedWaitingStepLocally(
                        cascadeId: cid,
                        targetStep: targetStep,
                        decision: decision,
                        isSubagentTarget: isSubagentTarget,
                        isLive: true
                    )
                    if interactionExpiredOnHost {
                        self.optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
                        if self.activeCascadeId == cid, self.stepLoadErrorText?.hasPrefix("Approval failed:") == true {
                            self.stepLoadErrorText = nil
                        }
                    } else if !isRejection {
                        self.optimisticActiveUntilByCascadeId[cid] = Date().addingTimeInterval(6.0)
                    }
                    if !cid.isEmpty {
                        self.syncedStepsMarkerByCascadeId.removeValue(forKey: cid)
                        self.syncStepsForCascade(
                            cid,
                            pollUntilIdle: !isRejection && !interactionExpiredOnHost,
                            forceRefresh: false,
                            bypassIdleCache: true
                        )
                    }
                    if isRejection && !trimmedFeedback.isEmpty && self.activeCascadeId == cid {
                        self.sendMessageKeepingDraft(trimmedFeedback, attachments: denialFeedbackAttachments, returnsToComposer: true)
                    } else if isRejection || interactionExpiredOnHost {
                        putBack(self)
                    }
                }
            }
            return
        }

        if shouldSyncLive && !isVerificationMode {
            approvalFailureByKey[approvalKey] = PocketIonAppNotes.reconnectToAnswer
            return putBack(self)
        }

        // Static verification / offline mock mode: apply transition immediately.
        applyResolvedWaitingStepLocally(
            cascadeId: cid,
            targetStep: targetStep,
            decision: decision,
            isSubagentTarget: isSubagentTarget,
            isLive: shouldSyncLive || isInteractiveDemoMode
        )
        presentedSheet = nil
        if decision == .reject && !trimmedFeedback.isEmpty {
            sendMessageKeepingDraft(trimmedFeedback, attachments: denialFeedbackAttachments, returnsToComposer: true)
        }
    }

    /// Under what was written there since, in the conversation it was meant for.
    private func putBackInComposer(_ text: String, attachments: [ComposerAttachmentChip], cascadeId: String) {
        guard !text.isEmpty || !attachments.isEmpty else { return }
        guard activeCascadeId == cascadeId else {
            let draft = UnsentQueuedMessageTombstone.merge(text, intoDraft: savedDraft(forCascadeId: cascadeId))
            return saveDraft(draft, forCascadeId: cascadeId)
        }
        composerDraftText = UnsentQueuedMessageTombstone.merge(text, intoDraft: composerDraftText)
        for file in attachments where !composerAttachments.contains(where: { $0.id == file.id }) {
            composerAttachments.append(file)
        }
    }

    /// Sends `text` without losing what the user is writing in the composer.
    internal func sendMessageKeepingDraft(
        _ text: String,
        attachments: [ComposerAttachmentChip] = [],
        returnsToComposer: Bool = false
    ) {
        let savedDraft = composerDraft
        let savedAttachments = composerAttachments
        withSuppressedDraftPersistence {
            composerDraft = ComposerDraft(parts: [.text(text)])
            composerAttachments = attachments
            _ = sendCurrentDraft(bypassStreamingQueue: true, returnsToComposer: returnsToComposer)
            if !savedDraft.isEmpty {
                composerDraft = savedDraft
            }
            if !savedAttachments.isEmpty {
                composerAttachments = savedAttachments
            }
        }
    }

    // MARK: - Structured Multi-Step Question Actions (`UE10`)

    public func toggleQuestionOption(_ option: String, stepIndex: Int? = nil) {
        let idx = stepIndex ?? activeQuestionStepIndex
        guard questionSteps.indices.contains(idx) else { return }
        if questionSteps[idx].selectedOptions.contains(option) {
            questionSteps[idx].selectedOptions.remove(option)
        } else {
            if !questionSteps[idx].isMultiSelect {
                questionSteps[idx].selectedOptions.removeAll()
            }
            questionSteps[idx].selectedOptions.insert(option)
        }
    }

    public func advanceQuestionStep() {
        guard questionSteps.indices.contains(activeQuestionStepIndex) else { return }
        questionSteps[activeQuestionStepIndex].isCompleted = true
        if activeQuestionStepIndex + 1 < questionSteps.count {
            activeQuestionStepIndex += 1
        } else if let waiting = pendingWaitingStep {
            let combinedOptions = questionSteps.flatMap { Array($0.selectedOptions).sorted() }
            let custom = questionSteps
                .map(\.customWriteIn)
                .filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
                .joined(separator: "; ")
            resolveWaitingStep(
                stepIndex: waiting.stepIndex,
                decision: .answerQuestion(
                    selectedOptions: combinedOptions,
                    customWriteIn: custom.isEmpty ? nil : custom
                )
            )
        }
    }

    public func previousQuestionStep() {
        guard activeQuestionStepIndex > 0 else { return }
        activeQuestionStepIndex -= 1
    }

    public func submitFreeformQuestionReply(_ text: String? = nil) {
        let body = (text ?? questionFreeformReplyDraft).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !body.isEmpty else { return }
        questionFreeformReplyDraft = ""
        if let waiting = pendingWaitingStep {
            resolveWaitingStep(
                stepIndex: waiting.stepIndex,
                decision: .answerQuestion(selectedOptions: [], customWriteIn: body)
            )
        } else {
            composerDraftText = body
            sendCurrentDraft()
        }
    }


    // MARK: - Conversation Overview, Live GitHub PR Status, Subagents & Background Tasks

    public func resolvedPullRequest(_ pr: GitHubPullRequestInfo) -> GitHubPullRequestInfo {
        if let live = resolvedPullRequestsByKey[pr.canonicalKey], live.state != .unknown {
            return live
        }
        if let fromOverview = conversationOverview.pullRequests.first(where: { $0.canonicalKey == pr.canonicalKey }),
           fromOverview.state != .unknown {
            return fromOverview
        }
        return pr
    }

    public func markPullRequestOpenedExternally(_ pr: GitHubPullRequestInfo) {
        externallyOpenedPullRequestKeys.insert(pr.canonicalKey)
        kmpEngine?.markPullRequestOpenedExternally(pr)
    }

    public func resolveGitHubPullRequests(
        _ pullRequests: [GitHubPullRequestInfo],
        forceRefresh: Bool = false
    ) {
        guard !isVerificationMode, !pullRequests.isEmpty else { return }
        let engine = kmpEngine
        Task { [weak self] in
            let resolved: [GitHubPullRequestInfo]
            if let engine {
                let kmpResolved = await engine.resolveGitHubPullRequests(pullRequests, forceRefresh: forceRefresh)
                if !kmpResolved.isEmpty {
                    resolved = kmpResolved
                } else {
                    resolved = await GitHubPullRequestStatusResolver.shared.resolve(pullRequests, forceRefresh: forceRefresh)
                }
            } else {
                resolved = await GitHubPullRequestStatusResolver.shared.resolve(pullRequests, forceRefresh: forceRefresh)
            }
            guard let self else { return }
            self.applyResolvedPullRequests(resolved)
        }
    }

    public func applyResolvedPullRequests(_ resolved: [GitHubPullRequestInfo]) {
        var didChange = false
        for pr in resolved where pr.state != .unknown {
            if resolvedPullRequestsByKey[pr.canonicalKey] != pr {
                resolvedPullRequestsByKey[pr.canonicalKey] = pr
                didChange = true
            }
        }
        guard didChange else { return }
        if !conversationOverview.pullRequests.isEmpty {
            conversationOverview.pullRequests = conversationOverview.pullRequests.map { existing in
                resolvedPullRequestsByKey[existing.canonicalKey] ?? existing
            }
        }
    }

    public func refreshTrackedPullRequestStatuses(forceRefresh: Bool = false) {
        guard !isVerificationMode else { return }
        let openedKeys = externallyOpenedPullRequestKeys
        externallyOpenedPullRequestKeys.removeAll()

        var seen: Set<String> = []
        var tracked: [GitHubPullRequestInfo] = []
        func appendUnique(_ pr: GitHubPullRequestInfo) {
            if seen.insert(pr.canonicalKey).inserted {
                tracked.append(pr)
            }
        }

        for pr in resolvedPullRequestsByKey.values {
            appendUnique(pr)
        }
        for pr in conversationOverview.pullRequests {
            appendUnique(pr)
        }
        for step in activeSteps {
            if let resp = step.plannerResponse?.response {
                for pr in AntigravityMarkdownParser.extractGitHubPRLinks(from: resp) {
                    appendUnique(resolvedPullRequest(pr))
                }
            }
            if let output = step.runCommand?.outputPreview, output.localizedCaseInsensitiveContains("github.com") {
                for pr in AntigravityMarkdownParser.extractGitHubPRLinks(from: output) {
                    appendUnique(resolvedPullRequest(pr))
                }
            }
            if let bookmark = step.codeAction?.parsedUrlArtifact {
                for pr in AntigravityMarkdownParser.extractGitHubPRLinks(from: bookmark.url) {
                    var seeded = pr
                    let title = bookmark.title.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !title.isEmpty && !UrlArtifactBookmark.isValidHttpUrl(title) {
                        seeded.title = title
                    }
                    appendUnique(resolvedPullRequest(seeded))
                }
            }
        }
        for artifact in activeArtifacts where artifact.kind == .urlBookmark && artifact.isUserVisibleArtifact {
            guard let bookmark = UrlArtifactBookmark.parse(
                content: artifact.content,
                artifactPath: artifact.artifactPath,
                fallbackTitleOverride: artifact.title
            ) else { continue }
            for pr in AntigravityMarkdownParser.extractGitHubPRLinks(from: bookmark.url) {
                var seeded = pr
                let title = bookmark.title.trimmingCharacters(in: .whitespacesAndNewlines)
                if !title.isEmpty && !UrlArtifactBookmark.isValidHttpUrl(title) {
                    seeded.title = title
                }
                appendUnique(resolvedPullRequest(seeded))
            }
        }

        let candidates: [GitHubPullRequestInfo]
        if forceRefresh {
            candidates = tracked
        } else {
            candidates = tracked.filter { pr in
                pr.state == .open || pr.state == .draft || pr.state == .unknown || openedKeys.contains(pr.canonicalKey)
            }
        }
        guard !candidates.isEmpty else { return }

        let shouldForce = forceRefresh || !openedKeys.isEmpty
        Task { [weak self] in
            await GitHubPullRequestStatusResolver.shared.invalidateMutableEntries(extraKeys: openedKeys)
            self?.resolveGitHubPullRequests(candidates, forceRefresh: shouldForce)
        }
    }

    public func refreshConversationOverview() async {
        guard !isVerificationMode else { return }
        let cid = activeCascadeId
        if cid.isEmpty || Self.isOptimisticLocalDraftId(cid) {
            resetConversationReviewAndOverviewState()
            hasReadArtifacts = true
            return
        }
        await loadLiveArtifactsAndDiffs(for: cid)
        // Another conversation was opened meanwhile: its artifacts must not mix with the steps of this one.
        guard activeCascadeId == cid else { return }
        let steps = cid.isEmpty ? activeSteps : (stepsByCascadeId[cid] ?? activeSteps)
        let diffs = effectiveLiveTurnDiffs
        let visibleArtifacts = ArtifactSnapshot.mergeUserVisible(remote: activeArtifacts, steps: steps)
        activeArtifacts = visibleArtifacts
        harvestEmbedResources(from: visibleArtifacts)

        var extractedPRs: [GitHubPullRequestInfo] = []
        var seenPrKeys: Set<String> = []
        func appendPr(_ pr: GitHubPullRequestInfo) {
            if seenPrKeys.insert(pr.canonicalKey).inserted {
                extractedPRs.append(resolvedPullRequest(pr))
            }
        }
        for step in steps {
            if let resp = step.plannerResponse?.response {
                for pr in AntigravityMarkdownParser.extractGitHubPRLinks(from: resp) {
                    appendPr(pr)
                }
            }
            if let output = step.runCommand?.outputPreview, output.localizedCaseInsensitiveContains("github.com") {
                for pr in AntigravityMarkdownParser.extractGitHubPRLinks(from: output) {
                    appendPr(pr)
                }
            }
            if let bookmark = step.codeAction?.parsedUrlArtifact {
                for pr in AntigravityMarkdownParser.extractGitHubPRLinks(from: bookmark.url) {
                    var seeded = pr
                    let title = bookmark.title.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !title.isEmpty && !UrlArtifactBookmark.isValidHttpUrl(title) {
                        seeded.title = title
                    }
                    appendPr(seeded)
                }
            }
        }
        for artifact in visibleArtifacts where artifact.kind == .urlBookmark && artifact.isUserVisibleArtifact {
            guard let bookmark = UrlArtifactBookmark.parse(
                content: artifact.content,
                artifactPath: artifact.artifactPath,
                fallbackTitleOverride: artifact.title
            ) else { continue }
            for pr in AntigravityMarkdownParser.extractGitHubPRLinks(from: bookmark.url) {
                var seeded = pr
                let title = bookmark.title.trimmingCharacters(in: .whitespacesAndNewlines)
                if !title.isEmpty && !UrlArtifactBookmark.isValidHttpUrl(title) {
                    seeded.title = title
                }
                appendPr(seeded)
            }
        }

        conversationOverview = ConversationOverviewSnapshot(
            reviewAdditions: diffs.reduce(0) { $0 + max(0, $1.additions) },
            reviewDeletions: diffs.reduce(0) { $0 + max(0, $1.deletions) },
            modifiedFiles: diffs.map(\.filePath),
            subagents: [],
            backgroundTasks: [],
            goals: [],
            artifacts: visibleArtifacts,
            documentLinks: [],
            pullRequests: extractedPRs
        )
        resolveGitHubPullRequests(extractedPRs, forceRefresh: true)
    }

    public var supportsActiveBackgroundTaskControl: Bool {
        if isVerificationMode { return true }
        return activeHostCapabilities.supportState(for: .backgroundTaskControl) == .supported
    }

    public func listRunningTasks() async throws -> [BackgroundTaskItem] {
        guard !isVerificationMode, let summary = activeSummary, !summary.isCloud,
              !activeCascadeId.isEmpty, summary.cascadeId == activeCascadeId else { return [] }
        let engineRef = kmpEngine
        let kmpCanListTasks = (engineRef?.supportsNativeBackgroundTaskList ?? false)
            && (engineRef?.hasActiveBackendClient ?? false)
        let clientRef = rpcClient
        guard kmpCanListTasks || clientRef != nil else { return [] }

        let tasks: [BackgroundTaskItem]
        if let engineRef, kmpCanListTasks {
            do {
                tasks = try await engineRef.listRunningTasks(
                    conversationId: summary.cascadeId,
                    instanceUuid: summary.originInstanceUuid
                )
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                let reason = Self.classifyKmpFallbackReason(
                    hasKmpEngine: true,
                    kmpSupportsCapability: true,
                    kmpHasActiveClient: engineRef.hasActiveBackendClient,
                    returnedEmptyOrNil: false,
                    error: error
                )
                guard reason.allowsSwiftRpcFallback, let clientRef else {
                    throw error
                }
                let result = try await clientRef.callUnaryJSON(
                    method: "ListBackgroundTasks", instanceUuidOverride: summary.originInstanceUuid,
                    allowCrossHostFailover: false, timeoutInterval: 5
                )
                tasks = Self.scopedRunningTasks(result, id: summary.cascadeId)
            }
        } else if let clientRef {
            let result = try await clientRef.callUnaryJSON(
                method: "ListBackgroundTasks", instanceUuidOverride: summary.originInstanceUuid,
                allowCrossHostFailover: false, timeoutInterval: 5
            )
            tasks = Self.scopedRunningTasks(result, id: summary.cascadeId)
        } else {
            return []
        }

        try Task.checkCancellation()
        guard activeCascadeId == summary.cascadeId, activeSummary?.originInstanceUuid == summary.originInstanceUuid else { return [] }
        return tasks
    }

    static func scopedRunningTasks(_ result: [String: JSONValue], id: String) -> [BackgroundTaskItem] {
        guard !id.isEmpty else { return [] }
        var seen = Set<String>()
        return (result["tasks"]?.arrayValue ?? []).compactMap { entry -> BackgroundTaskItem? in
            guard let row = entry.objectValue, row["conversationId"]?.stringValue == id,
                  let task = row["task"]?.objectValue, let key = task["taskId"]?.stringValue,
                  !key.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                  let title = ["toolSummary", "description", "toolName"].compactMap({
                      task[$0]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines)
                  }).first(where: { !$0.isEmpty }), seen.insert(key).inserted else { return nil }
            return BackgroundTaskItem(id: key, title: title, commandSummary: "", canCancel: false)
        }
    }

    public func currentConversationActivitySnapshot(
        preferredSwarmStepIndex: Int? = nil, runningTasks: [BackgroundTaskItem]? = nil
    ) -> ConversationActivitySnapshot {
        let canControl = supportsActiveBackgroundTaskControl
        var overview = conversationOverview
        if let runningTasks { overview.backgroundTasks = runningTasks }
        let liveBoard = activeCascadeId.isEmpty ? nil : liveSwarmBoardByCascadeId[activeCascadeId]
        return ConversationActivitySnapshot.build(
            steps: activeSteps,
            overview: overview,
            preferredSwarmStepIndex: preferredSwarmStepIndex,
            fallbackSwarmBoard: liveBoard,
            supportsStopSubagent: canControl,
            supportsCancelBackgroundTask: canControl
        )
    }

    /// Strictly lazy-loaded `/swarm` board refresh. Only invoked when the user opens
    /// the Swarm UI / Activity sheet Swarm tab or taps Refresh; never called on chat open.
    public func refreshSwarmBoard(forceRefresh: Bool = false) async {
        guard !isVerificationMode else { return }
        let cid = activeCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cid.isEmpty else { return }
        let hadCached = liveSwarmBoardByCascadeId[cid] != nil
        if (!hadCached || forceRefresh) && !isRefreshingSwarmBoard {
            isRefreshingSwarmBoard = true
        }
        defer {
            if isRefreshingSwarmBoard {
                isRefreshingSwarmBoard = false
            }
        }
        let fetched = await kmpEngine?.refreshSwarmBoard(cascadeId: cid, forceRefresh: forceRefresh)
        let failure = await kmpEngine?.swarmBoardFailure(cascadeId: cid)
        guard activeCascadeId.trimmingCharacters(in: .whitespacesAndNewlines) == cid else { return }
        swarmBoardFailure = failure
        if let fetched {
            if liveSwarmBoardByCascadeId[cid] != fetched {
                liveSwarmBoardByCascadeId[cid] = fetched
                if liveSwarmBoardByCascadeId.count > 12 {
                    let dropKey = liveSwarmBoardByCascadeId.keys.first { $0 != cid }
                    if let dropKey {
                        liveSwarmBoardByCascadeId.removeValue(forKey: dropKey)
                    }
                }
            }
        }
    }

    public func prefillSwarmMentionInComposer(_ memberName: String) {
        let trimmed = memberName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let mention = "@\(trimmed) "
        let existing = composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
        if existing.isEmpty {
            composerDraftText = mention
        } else if !composerDraftText.contains("@\(trimmed)") {
            composerDraftText = composerDraftText.hasSuffix(" ")
                ? composerDraftText + mention
                : composerDraftText + " " + mention
        }
    }

    public func cancelBackgroundTask(_ taskId: String) {
        let previousTask = conversationOverview.backgroundTasks.first(where: { $0.id == taskId })
        if let idx = conversationOverview.backgroundTasks.firstIndex(where: { $0.id == taskId }) {
            conversationOverview.backgroundTasks[idx].status = .cancelled
            conversationOverview.backgroundTasks[idx].canCancel = false
        }
        let cid = activeCascadeId
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard let clientRef = rpcClient else { return }
        Task { [weak self] in
            do {
                try await clientRef.cancelBackgroundTask(cascadeId: cid, taskId: taskId)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let prev = previousTask,
                   let idx = self.conversationOverview.backgroundTasks.firstIndex(where: { $0.id == taskId }) {
                    self.conversationOverview.backgroundTasks[idx] = prev
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .backgroundTaskControl,
                    what: ("stop the background task", "停止后台任务"),
                    retry: { [weak self] in self?.cancelBackgroundTask(taskId) }
                )
            }
        }
    }

    public func stopSubagent(_ subagentId: String) {
        let previousSubagent = conversationOverview.subagents.first(where: { $0.subagentId == subagentId })
        if let idx = conversationOverview.subagents.firstIndex(where: { $0.subagentId == subagentId }) {
            conversationOverview.subagents[idx].status = .cancelled
        }
        let cid = activeCascadeId
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard let clientRef = rpcClient else { return }
        Task { [weak self] in
            do {
                try await clientRef.stopSubagent(cascadeId: cid, subagentId: subagentId)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let prev = previousSubagent,
                   let idx = self.conversationOverview.subagents.firstIndex(where: { $0.subagentId == subagentId }) {
                    self.conversationOverview.subagents[idx] = prev
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .backgroundTaskControl,
                    what: ("stop the subagent", "停止子 Agent"),
                    retry: { [weak self] in self?.stopSubagent(subagentId) }
                )
            }
        }
    }

    // MARK: - Multi-Turn /btw Side Questions

    public func openSideQuestion(initialPrompt: String? = nil) {
        if sideQuestionThread.parentCascadeId != activeCascadeId {
            sideQuestionThread = SideQuestionThread(parentCascadeId: activeCascadeId)
        }
        presentedSheet = .sideQuestion
        if let initialPrompt, !initialPrompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            sendSideQuestion(initialPrompt)
        }
    }

    /// The thread shows it as the answer.
    private func sideQuestionFailure(_ error: Error, computer: String?) -> String {
        guard !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) else {
            return unsupportedSentence(for: .sideQuestion, computer: computer, instanceUuid: nil)
        }
        let reason = resolveActionFailureReason(error, namesTheAnswer: true, computer: computer)
        let language = appearancePreferences.language
        return PocketIonComputerFailureWords.couldnt(
            language.t("ask this", "提问"),
            error,
            why: language.t(reason.en, reason.zh),
            language: language
        )
    }

    public var isSideQuestionSupportedForActiveConversation: Bool {
        if isVerificationMode { return true }
        guard !activeCascadeId.isEmpty else { return false }
        if activeSummary?.isCloud == true {
            return true
        }
        return pendingDraftConversation?.isCloud == true
    }

    public func sendSideQuestion(_ text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        if sideQuestionThread.parentCascadeId != activeCascadeId {
            sideQuestionThread = SideQuestionThread(parentCascadeId: activeCascadeId)
        }
        sideQuestionThread.messages.append(SideQuestionMessage(isUser: true, text: trimmed))
        sideQuestionThread.isStreaming = true

        let cid = activeCascadeId
        let threadId = sideQuestionThread.threadId
        let clientRef = rpcClient
        let isCloud = activeSummary?.isCloud == true
        let modelId = selectedModelConfig.resolvedModelId().trimmingCharacters(in: .whitespacesAndNewlines)
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)

        Task { [weak self] in
            let reply: SideQuestionMessage
            if isLive, let clientRef, !cid.isEmpty {
                do {
                    reply = try await clientRef.sendSideQuestion(
                        cascadeId: cid,
                        question: trimmed,
                        threadId: threadId,
                        isCloud: isCloud,
                        modelId: modelId.isEmpty ? nil : modelId
                    )
                    await self?.refreshHostCapabilitiesFromClient()
                } catch {
                    guard let self else { return }
                    await self.noteFailedWrite(error)
                    let failure = self.sideQuestionFailure(error, computer: self.conversationComputerName(of: cid))
                    reply = SideQuestionMessage(isUser: false, text: "⚠️ \(failure)")
                }
            } else {
                reply = SideQuestionMessage(
                    isUser: false,
                    text: "Read-only side analysis (does not mutate main context): `\(trimmed)` — checked current branch `\(self?.activeSummary?.branchName ?? "main")` and \(self?.activeSteps.count ?? 0) conversation steps."
                )
            }
            self?.sideQuestionThread.messages.append(reply)
            self?.sideQuestionThread.isStreaming = false
        }
    }

    public func quoteReplyToComposer(_ passage: String) {
        let cleaned = passage.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return }
        let chip = ComposerAttachmentChip.replyQuote(text: cleaned)
        if !composerAttachments.contains(where: { $0.isReplyQuote && $0.decodedReplyQuote == cleaned }) {
            composerAttachments.append(chip)
        }
    }

    public func insertSideQuestionAnswerIntoMain() {
        guard let answer = sideQuestionThread.latestAssistantAnswer, !answer.isEmpty else { return }
        let prefix = composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "" : "\n\n"
        composerDraftText += "\(prefix)From /btw side note:\n> \(answer)"
        presentedSheet = nil
    }

    public func resetSideQuestionThread() {
        sideQuestionThread = SideQuestionThread(parentCascadeId: activeCascadeId)
    }

    // MARK: - Message Queueing, Mid-Turn Steer, Conversation Navigator & Revert to Step

    private func allocateQueuedMessageSlotOrder() -> Int {
        let maxQueued = queuedMessages.map(\.slotOrder).max() ?? 0
        let maxUnsent = unsentQueuedMessages.map(\.slotOrder).max() ?? 0
        nextQueuedMessageSlotOrder = max(nextQueuedMessageSlotOrder, max(maxQueued, maxUnsent)) + 1
        return nextQueuedMessageSlotOrder
    }

    private func normalizeQueuedSlotOrdersIfNeeded(for cascadeId: String) {
        let needsNormalization = queuedMessages.contains(where: { $0.cascadeId == cascadeId && $0.slotOrder == 0 })
            || unsentQueuedMessages.contains(where: { $0.cascadeId == cascadeId && $0.slotOrder == 0 })
        guard needsNormalization else { return }
        for idx in queuedMessages.indices where queuedMessages[idx].cascadeId == cascadeId && queuedMessages[idx].slotOrder == 0 {
            queuedMessages[idx].slotOrder = allocateQueuedMessageSlotOrder()
        }
        for idx in unsentQueuedMessages.indices where unsentQueuedMessages[idx].cascadeId == cascadeId && unsentQueuedMessages[idx].slotOrder == 0 {
            unsentQueuedMessages[idx].slotOrder = allocateQueuedMessageSlotOrder()
        }
    }

    private func finishEditingQueuedMessageState(restoreComposer: Bool = true) {
        editingQueuedMessageId = nil
        let savedDraft = preEditQueuedComposerDraft
        let savedAttachments = preEditQueuedComposerAttachments
        preEditQueuedComposerDraft = nil
        preEditQueuedComposerAttachments = nil
        if restoreComposer {
            withSuppressedDraftPersistence {
                composerDraft = savedDraft ?? .empty
                composerAttachments = savedAttachments ?? []
            }
        }
    }

    /// Currently edited queued follow-up item, if `editingQueuedMessageId` points to an active item.
    public var editingQueuedMessage: QueuedMessageItem? {
        guard let id = editingQueuedMessageId else { return nil }
        return queuedMessages.first(where: { $0.id == id })
    }

    /// `true` while the user is editing a queued follow-up in place in the composer.
    public var isEditingQueuedMessage: Bool {
        editingQueuedMessage != nil
    }

    /// Most recent ephemeral `"Unsent · Re-edit"` tombstone for the active conversation.
    public var lastUnsentQueuedMessage: UnsentQueuedMessageTombstone? {
        if activeCascadeId.isEmpty {
            return unsentQueuedMessages.last
        }
        return unsentQueuedMessages.last(where: { $0.cascadeId == activeCascadeId })
    }

    /// Ephemeral `"Unsent · Re-edit"` tombstones scoped to a specific conversation.
    public func unsentQueuedMessages(for cascadeId: String) -> [UnsentQueuedMessageTombstone] {
        unsentQueuedMessages.filter { $0.cascadeId == cascadeId }
    }

    /// Ordered end-of-chat slots combining active dimmed queued bubbles and in-place
    /// `"Unsent · Re-edit"` tombstones for `cascadeId` (defaults to `activeCascadeId`).
    public func queuedChatSlots(for cascadeId: String? = nil) -> [QueuedChatSlot] {
        let targetCid = (cascadeId?.isEmpty == false) ? cascadeId! : activeCascadeId
        let activeEntries: [(slot: QueuedChatSlot, order: Int, createdAt: Date, fallbackIdx: Int)] =
            queuedMessages.enumerated().compactMap { idx, item in
                guard item.cascadeId == targetCid else { return nil }
                return (.queued(item), item.slotOrder, item.createdAt, idx)
            }
        let unsentEntries: [(slot: QueuedChatSlot, order: Int, createdAt: Date, fallbackIdx: Int)] =
            unsentQueuedMessages.enumerated().compactMap { idx, tombstone in
                guard tombstone.cascadeId == targetCid else { return nil }
                return (.unsent(tombstone), tombstone.slotOrder, tombstone.createdAt, queuedMessages.count + idx)
            }
        let combined = activeEntries + unsentEntries
        return combined.sorted { lhs, rhs in
            if lhs.order != rhs.order {
                return lhs.order < rhs.order
            }
            if lhs.createdAt != rhs.createdAt {
                return lhs.createdAt < rhs.createdAt
            }
            return lhs.fallbackIdx < rhs.fallbackIdx
        }.map(\.slot)
    }

    public func enqueueFollowUpMessage(
        _ text: String,
        attachments: [ComposerAttachmentChip] = [],
        draftParts: [ComposerDraftPart] = [],
        clientMessageIdOverride: String? = nil
    ) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty || !attachments.isEmpty || !draftParts.isEmpty else { return }
        let slotOrder = allocateQueuedMessageSlotOrder()
        let itemId = UUID().uuidString
        let trimmedClientOverride = clientMessageIdOverride?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedClientMessageId = (trimmedClientOverride?.isEmpty == false)
            ? trimmedClientOverride!
            : "msg-queued-\(itemId)"
        let item = QueuedMessageItem(
            id: itemId,
            cascadeId: activeCascadeId,
            text: trimmed,
            attachments: attachments,
            slotOrder: slotOrder,
            clientMessageId: resolvedClientMessageId,
            draftParts: draftParts
        )
        if !item.cascadeId.isEmpty {
            disarmTextFallbackPendingDeletes(for: item.cascadeId, normalizedText: trimmed)
        }
        queuedMessages.append(item)
        notifyUserTaskDispatched()
        persistQueuedMessagesAsync()
        if shouldSyncQueuedMessageToServer(for: item.cascadeId) {
            dispatchServerQueuedMessageAsync(item)
        }
    }

    /// Immediately dispatches the current composer draft using step-boundary steering
    /// (`MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION`), bypassing the client-side streaming queue.
    public func steerCurrentDraft() {
        sendCurrentDraft(bypassStreamingQueue: true, deliveryStrategyOverride: .nextInvocation)
    }

    /// Explicitly queues the current composer draft to run after the active turn finishes,
    /// even when the user's default mid-turn preference is Steer.
    public func queueCurrentDraft() {
        sendCurrentDraft(bypassStreamingQueue: false, deliveryStrategyOverride: .whenIdle)
    }

    /// Enters in-place edit mode for a queued message: preserves its exact slot and order,
    /// pauses automatic queue draining (`editingQueuedMessageId != nil`), and loads its text
    /// into the composer while safely preserving any pre-existing composer draft.
    public func beginEditingQueuedMessage(id: String) {
        guard queuedMessages.contains(where: { $0.id == id }) else { return }
        if editingQueuedMessageId == id { return }
        if editingQueuedMessageId != nil {
            cancelEditingQueuedMessage()
        }
        guard let refreshed = queuedMessages.first(where: { $0.id == id }) else { return }
        if editingQueuedMessageId == nil {
            preEditQueuedComposerDraft = composerDraft
            preEditQueuedComposerAttachments = composerAttachments
        }
        editingQueuedMessageId = id
        withSuppressedDraftPersistence {
            composerDraft = refreshed.resolvedDraft(known: knownCommands)
            composerAttachments = refreshed.attachments.filter(\.isAboveTextAttachment)
        }
        let targetCid = refreshed.cascadeId.isEmpty ? activeCascadeId : refreshed.cascadeId
        if !targetCid.isEmpty && shouldSyncQueuedMessageToServer(for: targetCid) {
            withdrawServerQueueSuffixForEdit(cascadeId: targetCid, startingAtLocalId: id)
        }
    }

    /// Saves an active in-place edit back into the exact same slot and order in `queuedMessages`.
    /// An empty save (no text and no attachments) unsends the message in place (`"Unsent · Re-edit"`).
    /// Resumes queue draining if the active turn finished while editing.
    public func commitEditingQueuedMessage(
        newText: String? = nil,
        attachments: [ComposerAttachmentChip]? = nil
    ) {
        guard let id = editingQueuedMessageId else { return }
        let resolvedDraft: ComposerDraft = {
            if let newText {
                return ComposerDraft(parts: [.text(newText.trimmingCharacters(in: .whitespacesAndNewlines))])
            }
            return composerDraft
        }()
        let resolvedText = resolvedDraft.plainText.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedDraftParts = resolvedDraft.hasNames ? resolvedDraft.parts : []
        let resolvedAttachments = attachments ?? composerAttachments
        let existingItem = queuedMessages.first(where: { $0.id == id })
        let targetCid = existingItem.map { $0.cascadeId.isEmpty ? activeCascadeId : $0.cascadeId } ?? activeCascadeId
        let heldForCascade = heldForEditServerQueueIdsByCascadeId[targetCid] ?? []
        finishEditingQueuedMessageState(restoreComposer: true)

        if resolvedText.isEmpty && resolvedAttachments.isEmpty && resolvedDraftParts.isEmpty {
            unsendQueuedMessage(id: id)
        } else if let idx = queuedMessages.firstIndex(where: { $0.id == id }) {
            let previous = queuedMessages[idx]
            let wasInFlight = inFlightServerQueueIds.contains(id)
            heldForEditServerQueueIdsByCascadeId.removeValue(forKey: targetCid)
            queuedMessages[idx].text = resolvedText
            queuedMessages[idx].attachments = resolvedAttachments
            queuedMessages[idx].draftParts = resolvedDraftParts
            persistQueuedMessagesAsync()
            let shouldSync = (heldForCascade.contains(id)
                || !heldForCascade.isEmpty
                || previous.isServerBacked
                || wasInFlight)
                && shouldSyncQueuedMessageToServer(for: targetCid)
            if shouldSync {
                disarmTextFallbackPendingDeletes(for: targetCid, normalizedText: resolvedText)
                var include = heldForCascade
                include.insert(id)
                syncServerQueueSuffixAsync(
                    cascadeId: targetCid,
                    startingAtLocalId: id,
                    includeLocalIds: include
                )
            }
        } else if !heldForCascade.isEmpty {
            heldForEditServerQueueIdsByCascadeId.removeValue(forKey: targetCid)
            if shouldSyncQueuedMessageToServer(for: targetCid) {
                reEnqueueHeldQueueItemsAsync(cascadeId: targetCid, heldIds: heldForCascade)
            }
        }

        if hasDeferredQueueFlushWhileEditing {
            hasDeferredQueueFlushWhileEditing = false
            flushNextQueuedMessageIfIdle()
        }
    }

    /// Cancels an active in-place edit without changing `queuedMessages`, restores any pre-edit
    /// composer draft, re-enqueues any server-withheld items in their exact original order, and
    /// resumes queue draining if the active turn finished while editing.
    public func cancelEditingQueuedMessage() {
        guard let editingId = editingQueuedMessageId else { return }
        let editingItem = queuedMessages.first(where: { $0.id == editingId })
        let targetCid = editingItem.map { $0.cascadeId.isEmpty ? activeCascadeId : $0.cascadeId } ?? activeCascadeId
        finishEditingQueuedMessageState(restoreComposer: true)
        if !targetCid.isEmpty,
           let held = heldForEditServerQueueIdsByCascadeId.removeValue(forKey: targetCid),
           !held.isEmpty,
           shouldSyncQueuedMessageToServer(for: targetCid) {
            reEnqueueHeldQueueItemsAsync(cascadeId: targetCid, heldIds: held)
        }
        if hasDeferredQueueFlushWhileEditing {
            hasDeferredQueueFlushWhileEditing = false
            flushNextQueuedMessageIfIdle()
        }
    }

    public func updateQueuedMessage(id: String, newText: String) {
        guard let idx = queuedMessages.firstIndex(where: { $0.id == id }) else { return }
        let trimmed = newText.trimmingCharacters(in: .whitespacesAndNewlines)
        let targetCid = queuedMessages[idx].cascadeId.isEmpty ? activeCascadeId : queuedMessages[idx].cascadeId
        let heldForCascade = heldForEditServerQueueIdsByCascadeId[targetCid] ?? []
        if editingQueuedMessageId == id {
            finishEditingQueuedMessageState(restoreComposer: true)
        }
        if trimmed.isEmpty && queuedMessages[idx].attachments.isEmpty {
            unsendQueuedMessage(id: id)
            return
        }
        let previous = queuedMessages[idx]
        let wasInFlight = inFlightServerQueueIds.contains(id)
        heldForEditServerQueueIdsByCascadeId.removeValue(forKey: targetCid)
        queuedMessages[idx].text = newText
        persistQueuedMessagesAsync()
        let shouldSync = (heldForCascade.contains(id)
            || !heldForCascade.isEmpty
            || previous.isServerBacked
            || wasInFlight)
            && shouldSyncQueuedMessageToServer(for: targetCid)
        if shouldSync {
            disarmTextFallbackPendingDeletes(for: targetCid, normalizedText: trimmed)
            var include = heldForCascade
            include.insert(id)
            syncServerQueueSuffixAsync(
                cascadeId: targetCid,
                startingAtLocalId: id,
                includeLocalIds: include
            )
        }
        if hasDeferredQueueFlushWhileEditing && editingQueuedMessageId == nil {
            hasDeferredQueueFlushWhileEditing = false
            flushNextQueuedMessageIfIdle()
        }
    }

    /// Removes a queued follow-up from the dispatch queue and records an ephemeral
    /// `"Unsent · Re-edit"` tombstone in its exact slot for a short grace window (5s by default)
    /// or until the active turn ends.
    public func unsendQueuedMessage(id: String) {
        guard let initialIdx = queuedMessages.firstIndex(where: { $0.id == id }) else { return }
        let cascadeId = queuedMessages[initialIdx].cascadeId
        let targetCid = cascadeId.isEmpty ? activeCascadeId : cascadeId
        let wasEditing = editingQueuedMessageId == id
        let wasInFlight = inFlightServerQueueIds.contains(id)
        let heldForCascade = heldForEditServerQueueIdsByCascadeId[targetCid] ?? []
        let wasHeld = heldForCascade.contains(id)
        cancelInFlightServerQueueSend(localId: id)
        if wasEditing {
            finishEditingQueuedMessageState(restoreComposer: true)
        }
        normalizeQueuedSlotOrdersIfNeeded(for: cascadeId)
        guard let idx = queuedMessages.firstIndex(where: { $0.id == id }) else { return }
        let slotsBefore = queuedChatSlots(for: cascadeId)
        let slotIndex = slotsBefore.firstIndex(where: { $0.itemId == id }) ?? idx
        let item = queuedMessages.remove(at: idx)
        persistQueuedMessagesAsync()
        if !wasHeld && !targetCid.isEmpty && (item.isServerBacked || wasInFlight) {
            suppressAndDeleteServerQueuedItem(item, cascadeId: targetCid)
        }
        if wasEditing || wasHeld {
            var remainingHeld = heldForCascade
            remainingHeld.remove(id)
            heldForEditServerQueueIdsByCascadeId.removeValue(forKey: targetCid)
            if !remainingHeld.isEmpty && shouldSyncQueuedMessageToServer(for: targetCid) {
                reEnqueueHeldQueueItemsAsync(cascadeId: targetCid, heldIds: remainingHeld)
            }
        }
        unsentQueuedTombstoneDismissTasks.removeValue(forKey: item.id)?.cancel()
        unsentQueuedMessages.removeAll { $0.id == item.id }
        unsentQueuedMessages.append(
            UnsentQueuedMessageTombstone(
                id: item.id,
                cascadeId: item.cascadeId,
                text: item.text,
                attachments: item.attachments,
                slotIndex: slotIndex,
                slotOrder: item.slotOrder,
                createdAt: item.createdAt,
                unsentAt: Date(),
                draftParts: item.draftParts
            )
        )
        scheduleUnsentTombstoneAutoDismiss(id: item.id)
        if hasDeferredQueueFlushWhileEditing && editingQueuedMessageId == nil {
            hasDeferredQueueFlushWhileEditing = false
            flushNextQueuedMessageIfIdle()
        }
    }

    /// Dismisses a single ephemeral `"Unsent · Re-edit"` tombstone immediately and cancels its timer.
    public func dismissUnsentQueuedMessage(id: String) {
        unsentQueuedTombstoneDismissTasks.removeValue(forKey: id)?.cancel()
        unsentQueuedMessages.removeAll { $0.id == id }
    }

    private func scheduleUnsentTombstoneAutoDismiss(id: String) {
        unsentQueuedTombstoneDismissTasks.removeValue(forKey: id)?.cancel()
        let delaySeconds = unsentQueuedTombstoneAutoDismissInterval
        guard delaySeconds > 0 else { return }
        unsentQueuedTombstoneDismissTasks[id] = Task { @MainActor [weak self] in
            do {
                try await Task.sleep(nanoseconds: UInt64(delaySeconds * 1_000_000_000))
            } catch {
                return
            }
            guard let self, !Task.isCancelled else { return }
            self.unsentQueuedTombstoneDismissTasks.removeValue(forKey: id)
            self.unsentQueuedMessages.removeAll { $0.id == id }
        }
    }

    /// Removes an `"Unsent · Re-edit"` tombstone and restores its text into the composer
    /// (appended under any existing draft text, never overwriting it).
    public func reeditUnsentQueuedMessage(id: String? = nil) {
        let targetIdx: Int? = {
            if let id {
                return unsentQueuedMessages.firstIndex(where: { $0.id == id })
            }
            if activeCascadeId.isEmpty {
                return unsentQueuedMessages.indices.last
            }
            return unsentQueuedMessages.lastIndex(where: { $0.cascadeId == activeCascadeId })
        }()
        guard let targetIdx else { return }
        if editingQueuedMessageId != nil {
            cancelEditingQueuedMessage()
        }
        let tombstone = unsentQueuedMessages.remove(at: targetIdx)
        unsentQueuedTombstoneDismissTasks.removeValue(forKey: tombstone.id)?.cancel()
        if !tombstone.draftParts.isEmpty {
            var mergedParts = composerDraft.parts
            if !composerDraft.isBlank {
                mergedParts.append(.text("\n"))
            }
            mergedParts.append(contentsOf: tombstone.draftParts)
            composerDraft = ComposerDraft(parts: mergedParts)
        } else {
            let restored = composerDraft.restoring(
                message: tombstone.text,
                attachments: tombstone.attachments,
                known: knownCommands
            )
            composerDraft = restored.draft
        }
        for att in tombstone.attachments where att.isAboveTextAttachment && !composerAttachments.contains(where: { $0.id == att.id }) {
            composerAttachments.append(att)
        }
    }

    /// Clears ephemeral `"Unsent · Re-edit"` tombstones for `cascadeId` (defaults to `activeCascadeId`).
    public func clearUnsentQueuedMessages(for cascadeId: String? = nil) {
        if let cascadeId, !cascadeId.isEmpty {
            let removedIds = unsentQueuedMessages.filter { $0.cascadeId == cascadeId }.map(\.id)
            for id in removedIds {
                unsentQueuedTombstoneDismissTasks.removeValue(forKey: id)?.cancel()
            }
            unsentQueuedMessages.removeAll { $0.cascadeId == cascadeId }
        } else if !activeCascadeId.isEmpty {
            let removedIds = unsentQueuedMessages.filter { $0.cascadeId == activeCascadeId }.map(\.id)
            for id in removedIds {
                unsentQueuedTombstoneDismissTasks.removeValue(forKey: id)?.cancel()
            }
            unsentQueuedMessages.removeAll { $0.cascadeId == activeCascadeId }
        } else {
            for task in unsentQueuedTombstoneDismissTasks.values {
                task.cancel()
            }
            unsentQueuedTombstoneDismissTasks.removeAll()
            unsentQueuedMessages.removeAll()
        }
    }

    /// Dispatches all active queued follow-ups for `cascadeId` immediately in order
    /// (UE v3 Simple `"Send now"` caption action) and clears ephemeral unsent tombstones.
    public func sendAllQueuedMessagesNow(for cascadeId: String? = nil) {
        guard editingQueuedMessageId == nil else { return }
        let targetCid = (cascadeId?.isEmpty == false) ? cascadeId! : activeCascadeId
        guard !targetCid.isEmpty else { return }
        clearUnsentQueuedMessages(for: targetCid)
        let ids = queuedMessages.filter { $0.cascadeId == targetCid }.map(\.id)
        for id in ids {
            steerOrSendQueuedMessage(id: id)
        }
    }

    /// Reorders queued follow-up messages strictly within the given `cascadeId` subset,
    /// leaving other conversations' queued items and relative positions untouched.
    public func moveQueuedMessage(cascadeId: String, from sourceIndex: Int, to destinationIndex: Int) {
        guard !cascadeId.isEmpty, sourceIndex != destinationIndex else { return }
        let matchingSlots = queuedMessages.indices.filter { queuedMessages[$0].cascadeId == cascadeId }
        guard matchingSlots.indices.contains(sourceIndex),
              matchingSlots.indices.contains(destinationIndex) else {
            return
        }
        let before = matchingSlots.map { queuedMessages[$0] }
        var subset = before
        let moved = subset.remove(at: sourceIndex)
        subset.insert(moved, at: destinationIndex)
        for (slot, item) in zip(matchingSlots, subset) {
            queuedMessages[slot] = item
        }
        persistQueuedMessagesAsync()
        if before.filter({ $0.isServerBacked || inFlightServerQueueIds.contains($0.id) }).count >= 2,
           shouldSyncQueuedMessageToServer(for: cascadeId) {
            syncServerQueueSuffixAsync(cascadeId: cascadeId, startingAtIndex: min(sourceIndex, destinationIndex))
        }
    }

    /// SwiftUI `ForEach.onMove(perform:)` adapter delegating into `moveQueuedMessage(cascadeId:from:to:)`.
    public func moveQueuedMessages(cascadeId: String, fromOffsets source: IndexSet, toOffset destination: Int) {
        guard !cascadeId.isEmpty, !source.isEmpty else { return }
        let matchingSlots = queuedMessages.indices.filter { queuedMessages[$0].cascadeId == cascadeId }
        guard matchingSlots.count > 1 else { return }
        if source.count == 1, let from = source.first, matchingSlots.indices.contains(from) {
            let clampedDest = min(max(destination, 0), matchingSlots.count)
            let to = clampedDest > from ? clampedDest - 1 : clampedDest
            moveQueuedMessage(cascadeId: cascadeId, from: from, to: to)
            return
        }
        var subset = matchingSlots.map { queuedMessages[$0] }
        let validSource = source.filter { subset.indices.contains($0) }
        guard !validSource.isEmpty else { return }
        let clampedDest = min(max(destination, 0), subset.count)
        let movingItems = validSource.map { subset[$0] }
        let removedBeforeDest = validSource.filter { $0 < clampedDest }.count
        let insertAt = min(max(clampedDest - removedBeforeDest, 0), subset.count - validSource.count)
        for idx in validSource.reversed() {
            subset.remove(at: idx)
        }
        subset.insert(contentsOf: movingItems, at: insertAt)
        for (slot, item) in zip(matchingSlots, subset) {
            queuedMessages[slot] = item
        }
        persistQueuedMessagesAsync()
        if subset.filter({ $0.isServerBacked || inFlightServerQueueIds.contains($0.id) }).count >= 2,
           shouldSyncQueuedMessageToServer(for: cascadeId) {
            syncServerQueueSuffixAsync(cascadeId: cascadeId, startingAtIndex: 0)
        }
    }

    public func removeQueuedMessage(id: String) {
        let existing = queuedMessages.first(where: { $0.id == id })
        let targetCid = existing.map { $0.cascadeId.isEmpty ? activeCascadeId : $0.cascadeId } ?? activeCascadeId
        let wasEditing = editingQueuedMessageId == id
        let wasInFlight = inFlightServerQueueIds.contains(id)
        let heldForCascade = heldForEditServerQueueIdsByCascadeId[targetCid] ?? []
        let wasHeld = heldForCascade.contains(id)
        cancelInFlightServerQueueSend(localId: id)
        if wasEditing {
            finishEditingQueuedMessageState(restoreComposer: true)
        }
        queuedMessages.removeAll { $0.id == id }
        persistQueuedMessagesAsync()
        if let existing, !wasHeld && !targetCid.isEmpty && (existing.isServerBacked || wasInFlight) {
            suppressAndDeleteServerQueuedItem(existing, cascadeId: targetCid)
        }
        if wasEditing || wasHeld {
            var remainingHeld = heldForCascade
            remainingHeld.remove(id)
            heldForEditServerQueueIdsByCascadeId.removeValue(forKey: targetCid)
            if !remainingHeld.isEmpty && shouldSyncQueuedMessageToServer(for: targetCid) {
                reEnqueueHeldQueueItemsAsync(cascadeId: targetCid, heldIds: remainingHeld)
            }
        }
    }

    /// Moves a queued follow-up back into the composer for editing when the composer is empty
    /// (or appends on a new line if the user already has draft text, never silently discarding input).
    public func restoreQueuedMessageToComposer(id: String) {
        guard let idx = queuedMessages.firstIndex(where: { $0.id == id }) else { return }
        let targetCid = queuedMessages[idx].cascadeId.isEmpty ? activeCascadeId : queuedMessages[idx].cascadeId
        let wasEditing = editingQueuedMessageId == id
        let wasInFlight = inFlightServerQueueIds.contains(id)
        let heldForCascade = heldForEditServerQueueIdsByCascadeId[targetCid] ?? []
        let wasHeld = heldForCascade.contains(id)
        cancelInFlightServerQueueSend(localId: id)
        if wasEditing {
            finishEditingQueuedMessageState(restoreComposer: true)
        }
        let item = queuedMessages.remove(at: idx)
        persistQueuedMessagesAsync()
        if !wasHeld && !targetCid.isEmpty && (item.isServerBacked || wasInFlight) {
            suppressAndDeleteServerQueuedItem(item, cascadeId: targetCid)
        }
        if wasEditing || wasHeld {
            var remainingHeld = heldForCascade
            remainingHeld.remove(id)
            heldForEditServerQueueIdsByCascadeId.removeValue(forKey: targetCid)
            if !remainingHeld.isEmpty && shouldSyncQueuedMessageToServer(for: targetCid) {
                reEnqueueHeldQueueItemsAsync(cascadeId: targetCid, heldIds: remainingHeld)
            }
        }
        let existingTrimmed = composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
        if existingTrimmed.isEmpty {
            composerDraftText = item.text
        } else if !item.text.isEmpty {
            composerDraftText = "\(composerDraftText)\n\(item.text)"
        }
        for att in item.attachments where !composerAttachments.contains(where: { $0.id == att.id }) {
            composerAttachments.append(att)
        }
    }

    /// Promotes a specific queued follow-up out of the local queue and dispatches it right away:
    /// uses `MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION` (Steer) if the conversation is streaming,
    /// or standard immediate delivery if the conversation is already idle.
    /// Preserves any in-progress draft currently typed in the composer.
    public func steerOrSendQueuedMessage(id: String) {
        guard let idx = queuedMessages.firstIndex(where: { $0.id == id }) else { return }
        let wasInFlight = inFlightServerQueueIds.contains(id)
        cancelInFlightServerQueueSend(localId: id)
        if editingQueuedMessageId == id {
            finishEditingQueuedMessageState(restoreComposer: true)
        }
        let next = queuedMessages.remove(at: idx)
        persistQueuedMessagesAsync()
        let targetCid = next.cascadeId.isEmpty ? activeCascadeId : next.cascadeId
        let stepsCountBefore = (stepsByCascadeId[targetCid] ?? []).count
        let preservedDraft = composerDraft
        let preservedAttachments = composerAttachments
        let strategy: MessageDeliveryStrategy = isCascadeStreaming ? .nextInvocation : .unspecified
        let oldServerId = next.serverMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let oldClientId = next.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let hadServerRepresentation = !oldServerId.isEmpty || next.isServerBacked || wasInFlight
        let steerPendingKey = "steer-\(next.id)"
        if !targetCid.isEmpty && hadServerRepresentation {
            recordPendingDeletedQueuedEntry(
                cascadeId: targetCid,
                localId: steerPendingKey,
                serverMessageId: oldServerId.isEmpty ? nil : oldServerId,
                clientMessageId: oldClientId.isEmpty ? nil : oldClientId,
                normalizedText: next.text.trimmingCharacters(in: .whitespacesAndNewlines),
                attachmentCount: next.attachments.count,
                allowTextFallback: false,
                markDeleteInFlight: !oldServerId.isEmpty
            )
        }
        let steerClientId: String = hadServerRepresentation
            ? "msg-steer-\(next.id)-\(Int(Date().timeIntervalSince1970 * 1000))"
            : (next.clientMessageId ?? "msg-queued-\(next.id)")
        withSuppressedDraftPersistence {
            composerDraft = next.resolvedDraft(known: knownCommands)
            composerAttachments = next.attachments.filter(\.isAboveTextAttachment)
            sendCurrentDraft(
                bypassStreamingQueue: true,
                skipUpgradeWait: true,
                deliveryStrategyOverride: strategy,
                clientMessageIdOverride: steerClientId
            )
            composerDraft = preservedDraft
            composerAttachments = preservedAttachments
        }
        let stepsCountAfter = (stepsByCascadeId[targetCid] ?? []).count
        if stepsCountAfter <= stepsCountBefore && !queuedMessages.contains(where: { $0.id == next.id }) {
            if !targetCid.isEmpty && hadServerRepresentation {
                removePendingDeletedQueuedEntry(
                    cascadeId: targetCid,
                    localId: steerPendingKey,
                    serverMessageId: oldServerId.isEmpty ? nil : oldServerId,
                    clientMessageId: oldClientId.isEmpty ? nil : oldClientId
                )
            }
            queuedMessages.insert(next, at: min(idx, queuedMessages.count))
            persistQueuedMessagesAsync()
        } else if !oldServerId.isEmpty {
            deleteServerQueuedMessageWithRetryAsync(cascadeId: targetCid, serverMessageId: oldServerId)
        }
    }

    public func flushNextQueuedMessageIfIdle() {
        if editingQueuedMessageId != nil {
            if !activeCascadeId.isEmpty && !isCascadeStreaming {
                hasDeferredQueueFlushWhileEditing = true
            }
            return
        }
        if !activeCascadeId.isEmpty && !isCascadeStreaming && activeSummary?.status == .error {
            clearUnsentQueuedMessages(for: activeCascadeId)
            return
        }
        guard !activeCascadeId.isEmpty,
              !isCascadeStreaming,
              !hasInFlightSend(for: activeCascadeId),
              retryingOutboxByCascadeId[activeCascadeId] == nil,
              lastFailedSendByCascadeId[activeCascadeId] == nil,
              !activeSteps.contains(where: \.isQueuedInOutbox),
              pendingWaitingSteps(for: activeCascadeId).isEmpty,
              activeSummary?.status != .waiting,
              activeSummary?.status != .blocked,
              activeSummary?.status != .pending,
              activeSummary?.status != .error,
              !isNetworkingSuspended,
              isDeviceNetworkReachable,
              (!hasPairedBackend || isSummaryHostOnline(activeSummary)) else {
            return
        }
        clearUnsentQueuedMessages(for: activeCascadeId)
        // Server-backed WHEN_IDLE items are delivered automatically by PC/Cloud when idle.
        // Only flush purely local/offline queued items from the phone.
        let heldForActive = heldForEditServerQueueIdsByCascadeId[activeCascadeId] ?? []
        guard let idx = queuedMessages.firstIndex(where: {
            $0.cascadeId == activeCascadeId
                && !$0.isServerBacked
                && !inFlightServerQueueIds.contains($0.id)
                && !heldForActive.contains($0.id)
        }) else {
            return
        }
        let next = queuedMessages.remove(at: idx)
        persistQueuedMessagesAsync()
        let preservedDraft = composerDraft
        let preservedAttachments = composerAttachments
        withSuppressedDraftPersistence {
            composerDraft = next.resolvedDraft(known: knownCommands)
            composerAttachments = next.attachments.filter(\.isAboveTextAttachment)
            sendCurrentDraft(
                bypassStreamingQueue: true,
                skipUpgradeWait: true,
                clientMessageIdOverride: next.clientMessageId ?? "msg-queued-\(next.id)"
            )
            composerDraft = preservedDraft
            composerAttachments = preservedAttachments
        }
    }

    // MARK: - Server-Synced Queue Helpers & Persistence

    internal func restorePersistedQueuedMessages(_ persisted: [QueuedMessageItem]) {
        guard !persisted.isEmpty else { return }
        let existingIds = Set(queuedMessages.map(\.id))
        let existingServerIds = Set(queuedMessages.compactMap { $0.serverMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty })
        let existingClientIds = Set(queuedMessages.compactMap { $0.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty })
        let toAdd = persisted.filter { item in
            !existingIds.contains(item.id)
                && (item.serverMessageId.map { !existingServerIds.contains($0) } ?? true)
                && (item.clientMessageId.map { !existingClientIds.contains($0) } ?? true)
        }
        guard !toAdd.isEmpty else { return }
        queuedMessages = toAdd + queuedMessages
        if let maxOrder = queuedMessages.map(\.slotOrder).max() {
            nextQueuedMessageSlotOrder = max(nextQueuedMessageSlotOrder, maxOrder)
        }
    }

    private func persistQueuedMessagesAsync() {
        guard !isVerificationMode else { return }
        let snapshot = queuedMessages
        let storeRef = projectionStore
        Task.detached(priority: .utility) {
            await storeRef.saveQueuedMessages(snapshot)
        }
    }

    private func shouldSyncQueuedMessageToServer(for cascadeId: String) -> Bool {
        guard !isVerificationMode,
              !cascadeId.isEmpty,
              !cascadeId.hasPrefix("cas-"),
              !cascadeId.hasPrefix("cascade-new-"),
              !hasInFlightSend(for: cascadeId),
              kmpEngine != nil,
              isDeviceNetworkReachable,
              !isNetworkingSuspended else {
            return false
        }
        let summary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        if hasPairedBackend && !isSummaryHostOnline(summary) {
            return false
        }
        return true
    }

    private func cancelInFlightServerQueueSend(localId: String) {
        if let task = inFlightServerQueueTasks.removeValue(forKey: localId) {
            task.cancel()
        }
    }

    private func disarmTextFallbackPendingDeletes(for cascadeId: String, normalizedText: String) {
        guard !cascadeId.isEmpty, var list = pendingDeletedQueuedByCascadeId[cascadeId] else { return }
        var changed = false
        for idx in list.indices {
            if list[idx].allowTextFallback && (normalizedText.isEmpty || list[idx].normalizedText == normalizedText) {
                list[idx].allowTextFallback = false
                changed = true
            }
        }
        if changed {
            pendingDeletedQueuedByCascadeId[cascadeId] = list
        }
    }

    private func recordPendingDeletedQueuedEntry(
        cascadeId: String,
        localId: String,
        serverMessageId: String?,
        clientMessageId: String?,
        normalizedText: String,
        attachmentCount: Int,
        allowTextFallback: Bool,
        markDeleteInFlight: Bool = false
    ) {
        guard !cascadeId.isEmpty else { return }
        let srvId = serverMessageId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanSrvId = (srvId?.isEmpty == false) ? srvId : nil
        let cliId = clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanCliId = (cliId?.isEmpty == false) ? cliId : nil
        guard cleanSrvId != nil || cleanCliId != nil || allowTextFallback else { return }

        let now = Date()
        var list = pendingDeletedQueuedByCascadeId[cascadeId] ?? []
        let inFlightSet: Set<String> = (markDeleteInFlight && cleanSrvId != nil) ? [cleanSrvId!] : []
        if let matchIdx = list.firstIndex(where: { entry in
            (cleanSrvId != nil && entry.serverMessageId == cleanSrvId)
                || (cleanCliId != nil && entry.clientMessageId == cleanCliId)
                || (!localId.isEmpty && entry.localId == localId)
        }) {
            var cur = list[matchIdx]
            cur.serverMessageId = cleanSrvId ?? cur.serverMessageId
            cur.clientMessageId = cleanCliId ?? cur.clientMessageId
            if !normalizedText.isEmpty { cur.normalizedText = normalizedText }
            cur.attachmentCount = max(cur.attachmentCount, attachmentCount)
            cur.createdAt = now
            cur.seenOnServer = cur.seenOnServer || cleanSrvId != nil
            cur.deleteInFlightServerIds.formUnion(inFlightSet)
            cur.allowTextFallback = (cur.allowTextFallback || allowTextFallback) && cur.serverMessageId == nil
            list[matchIdx] = cur
        } else {
            list.append(
                PendingDeletedQueuedEntry(
                    localId: localId,
                    serverMessageId: cleanSrvId,
                    clientMessageId: cleanCliId,
                    normalizedText: normalizedText,
                    attachmentCount: attachmentCount,
                    createdAt: now,
                    seenOnServer: cleanSrvId != nil,
                    deleteInFlightServerIds: inFlightSet,
                    allowTextFallback: allowTextFallback && cleanSrvId == nil
                )
            )
        }
        pendingDeletedQueuedByCascadeId[cascadeId] = list
    }

    private func removePendingDeletedQueuedEntry(
        cascadeId: String,
        localId: String,
        serverMessageId: String?,
        clientMessageId: String?
    ) {
        guard !cascadeId.isEmpty, var list = pendingDeletedQueuedByCascadeId[cascadeId] else { return }
        let cleanSrvId = serverMessageId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanCliId = clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines)
        list.removeAll { entry in
            (!localId.isEmpty && entry.localId == localId)
                || (cleanSrvId?.isEmpty == false && entry.serverMessageId == cleanSrvId)
                || (cleanCliId?.isEmpty == false && entry.clientMessageId == cleanCliId)
        }
        if list.isEmpty {
            pendingDeletedQueuedByCascadeId.removeValue(forKey: cascadeId)
        } else {
            pendingDeletedQueuedByCascadeId[cascadeId] = list
        }
    }

    private func clearDeleteInFlightServerId(cascadeId: String, serverMessageId: String) {
        guard var list = pendingDeletedQueuedByCascadeId[cascadeId] else { return }
        var changed = false
        for idx in list.indices where list[idx].deleteInFlightServerIds.contains(serverMessageId) {
            list[idx].deleteInFlightServerIds.remove(serverMessageId)
            changed = true
        }
        if changed {
            pendingDeletedQueuedByCascadeId[cascadeId] = list
        }
    }

    private func dispatchServerQueuedMessageAsync(_ item: QueuedMessageItem) {
        guard let engine = kmpEngine else { return }
        inFlightServerQueueIds.insert(item.id)
        let cascadeId = item.cascadeId
        let summary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        let isCloud = resolveEffectiveCloudRuntime(for: cascadeId, summary: summary)
        let cfg = effectiveModelConfig(for: cascadeId)
        let modelId = cfg.modelId
        let effort = cfg.effort
        let mode = cfg.mode
        let persona = cfg.agentPersona
        let cloudProjectId = summary?.cloudProjectId
        let permissionPreset = effectivePermissionPreset(for: cascadeId, isRemoteOverride: isCloud)
        let instanceUuid = summary?.originInstanceUuid
        let task = Task { @MainActor [weak self] in
            guard let self else { return }
            defer {
                self.inFlightServerQueueIds.remove(item.id)
                self.inFlightServerQueueTasks.removeValue(forKey: item.id)
            }
            if Task.isCancelled { return }
            do {
                let ok = try await engine.sendQueuedFollowUpToServer(
                    cascadeId: cascadeId,
                    text: item.text,
                    attachments: item.attachments,
                    clientMessageId: item.clientMessageId,
                    modelId: modelId,
                    effort: effort,
                    mode: mode,
                    agentPersona: persona,
                    isCloud: isCloud,
                    cloudProjectId: cloudProjectId,
                    permissionPreset: permissionPreset,
                    instanceUuidOverride: instanceUuid,
                    draftParts: item.draftParts
                )
                if ok {
                    if let idx = self.queuedMessages.firstIndex(where: { $0.id == item.id }) {
                        self.queuedMessages[idx].dispatchedToServer = true
                        self.persistQueuedMessagesAsync()
                    } else {
                        self.recordPendingDeletedQueuedEntry(
                            cascadeId: cascadeId,
                            localId: item.id,
                            serverMessageId: item.serverMessageId,
                            clientMessageId: item.clientMessageId,
                            normalizedText: item.text.trimmingCharacters(in: .whitespacesAndNewlines),
                            attachmentCount: item.attachments.count,
                            allowTextFallback: true
                        )
                        if self.activeCascadeId != cascadeId || self.kmpLiveChatStreamTask == nil {
                            self.reapOrphanedServerQueuedMessagesAsync(
                                cascadeId: cascadeId,
                                clientMessageId: item.clientMessageId,
                                normalizedText: item.text.trimmingCharacters(in: .whitespacesAndNewlines),
                                attachmentCount: item.attachments.count,
                                isCloud: isCloud,
                                instanceUuidOverride: instanceUuid
                            )
                        }
                    }
                } else if let idx = self.queuedMessages.firstIndex(where: { $0.id == item.id }) {
                    self.queuedMessages[idx].dispatchedToServer = false
                    self.queuedMessages[idx].serverMessageId = nil
                    self.persistQueuedMessagesAsync()
                }
            } catch is CancellationError {
                return
            } catch {
                if !Task.isCancelled, let idx = self.queuedMessages.firstIndex(where: { $0.id == item.id }) {
                    self.queuedMessages[idx].dispatchedToServer = false
                    self.queuedMessages[idx].serverMessageId = nil
                    self.persistQueuedMessagesAsync()
                }
            }
        }
        inFlightServerQueueTasks[item.id] = task
    }

    private func suppressAndDeleteServerQueuedItem(_ item: QueuedMessageItem, cascadeId overrideCascadeId: String? = nil) {
        let targetCid = (overrideCascadeId?.isEmpty == false) ? overrideCascadeId! : item.cascadeId
        guard !targetCid.isEmpty else { return }
        let srvId = item.serverMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let cliId = item.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let canSyncNow = shouldSyncQueuedMessageToServer(for: targetCid)
        recordPendingDeletedQueuedEntry(
            cascadeId: targetCid,
            localId: item.id,
            serverMessageId: srvId.isEmpty ? nil : srvId,
            clientMessageId: cliId.isEmpty ? nil : cliId,
            normalizedText: item.text.trimmingCharacters(in: .whitespacesAndNewlines),
            attachmentCount: item.attachments.count,
            allowTextFallback: srvId.isEmpty,
            markDeleteInFlight: !srvId.isEmpty && canSyncNow
        )
        if !srvId.isEmpty && canSyncNow {
            deleteServerQueuedMessageWithRetryAsync(cascadeId: targetCid, serverMessageId: srvId)
        } else if srvId.isEmpty && item.dispatchedToServer && canSyncNow && (activeCascadeId != targetCid || kmpLiveChatStreamTask == nil) {
            let summary = summaries.first(where: {
                $0.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, targetCid)
            })
            reapOrphanedServerQueuedMessagesAsync(
                cascadeId: targetCid,
                clientMessageId: cliId.isEmpty ? nil : cliId,
                normalizedText: item.text.trimmingCharacters(in: .whitespacesAndNewlines),
                attachmentCount: item.attachments.count,
                isCloud: resolveEffectiveCloudRuntime(for: targetCid, summary: summary),
                instanceUuidOverride: summary?.originInstanceUuid
            )
        }
    }

    private func deleteServerQueuedMessageWithRetryAsync(cascadeId: String, serverMessageId: String) {
        guard let engine = kmpEngine, !cascadeId.isEmpty, !serverMessageId.isEmpty else { return }
        let summary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        let isCloud = resolveEffectiveCloudRuntime(for: cascadeId, summary: summary)
        let instanceUuid = summary?.originInstanceUuid
        Task { @MainActor [weak self] in
            let delaysNs: [UInt64] = [0, 400_000_000, 1_200_000_000]
            var succeeded = false
            for delayNs in delaysNs {
                if delayNs > 0 {
                    try? await Task.sleep(nanoseconds: delayNs)
                }
                if Task.isCancelled { break }
                do {
                    let ok = try await engine.deleteServerAgentMessage(
                        cascadeId: cascadeId,
                        messageId: serverMessageId,
                        isCloud: isCloud,
                        instanceUuidOverride: instanceUuid
                    )
                    if ok {
                        succeeded = true
                        break
                    }
                } catch is CancellationError {
                    break
                } catch let AntigravityRPCError.httpError(statusCode: code, body: _) where code == 404 || code == 501 {
                    if code == 404 { succeeded = true }
                    break
                } catch {
                    continue
                }
            }
            if !succeeded {
                self?.clearDeleteInFlightServerId(cascadeId: cascadeId, serverMessageId: serverMessageId)
            }
        }
    }

    private func reapOrphanedServerQueuedMessagesAsync(
        cascadeId: String,
        clientMessageId: String?,
        normalizedText: String,
        attachmentCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) {
        guard !isVerificationMode, let engine = kmpEngine, !cascadeId.isEmpty else { return }
        orphanQueueReapTasksByCascadeId.removeValue(forKey: cascadeId)?.cancel()
        let task = Task { @MainActor [weak self] in
            defer {
                self?.orphanQueueReapTasksByCascadeId.removeValue(forKey: cascadeId)
            }
            _ = try? await engine.reapOrphanedServerQueuedMessages(
                cascadeId: cascadeId,
                clientMessageId: clientMessageId,
                text: normalizedText,
                attachmentCount: attachmentCount,
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride
            )
        }
        orphanQueueReapTasksByCascadeId[cascadeId] = task
    }

    /// Immediately withdraws `startingAtLocalId` and any trailing server-backed queued items from
    /// PC / Cloud via `DeleteAgentMessage` while the user edits in place so the server cannot
    /// prematurely consume a stale version or let later queued items jump ahead.
    private func withdrawServerQueueSuffixForEdit(
        cascadeId: String,
        startingAtLocalId: String
    ) {
        guard let engine = kmpEngine, !cascadeId.isEmpty else { return }
        let itemsForCascade = queuedMessages.filter { $0.cascadeId == cascadeId }
        guard let startIdx = itemsForCascade.firstIndex(where: { $0.id == startingAtLocalId }) else { return }
        let serverBackedSuffix = itemsForCascade[startIdx...].filter {
            $0.isServerBacked || inFlightServerQueueIds.contains($0.id)
        }
        guard !serverBackedSuffix.isEmpty else { return }

        var held = heldForEditServerQueueIdsByCascadeId[cascadeId] ?? []
        var serverIdsToDelete: [String] = []
        for entry in serverBackedSuffix {
            cancelInFlightServerQueueSend(localId: entry.id)
            held.insert(entry.id)
            let srvId = entry.serverMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let cliId = entry.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !srvId.isEmpty {
                serverIdsToDelete.append(srvId)
            }
            recordPendingDeletedQueuedEntry(
                cascadeId: cascadeId,
                localId: entry.id,
                serverMessageId: srvId.isEmpty ? nil : srvId,
                clientMessageId: cliId.isEmpty ? nil : cliId,
                normalizedText: entry.text.trimmingCharacters(in: .whitespacesAndNewlines),
                attachmentCount: entry.attachments.count,
                allowTextFallback: srvId.isEmpty,
                markDeleteInFlight: !srvId.isEmpty
            )
            if let idx = queuedMessages.firstIndex(where: { $0.id == entry.id }) {
                queuedMessages[idx].serverMessageId = nil
                queuedMessages[idx].dispatchedToServer = false
            }
        }
        heldForEditServerQueueIdsByCascadeId[cascadeId] = held
        persistQueuedMessagesAsync()
        guard !serverIdsToDelete.isEmpty else { return }

        let summary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        let isCloud = resolveEffectiveCloudRuntime(for: cascadeId, summary: summary)
        let instanceUuid = summary?.originInstanceUuid
        let previousTask = queueServerMutationTaskByCascadeId[cascadeId]
        let task = Task { @MainActor [weak self] in
            if let previousTask {
                await previousTask.value
            }
            for srvId in serverIdsToDelete {
                let ok = (try? await engine.deleteServerAgentMessage(
                    cascadeId: cascadeId,
                    messageId: srvId,
                    isCloud: isCloud,
                    instanceUuidOverride: instanceUuid
                )) ?? false
                if !ok {
                    self?.clearDeleteInFlightServerId(cascadeId: cascadeId, serverMessageId: srvId)
                }
            }
        }
        queueServerMutationTaskByCascadeId[cascadeId] = task
    }

    private func reEnqueueHeldQueueItemsAsync(
        cascadeId: String,
        heldIds: Set<String>
    ) {
        guard !heldIds.isEmpty else { return }
        let itemsForCascade = queuedMessages.filter { $0.cascadeId == cascadeId }
        for item in itemsForCascade where heldIds.contains(item.id) {
            disarmTextFallbackPendingDeletes(
                for: cascadeId,
                normalizedText: item.text.trimmingCharacters(in: .whitespacesAndNewlines)
            )
        }
        guard let firstHeldIdx = itemsForCascade.firstIndex(where: { heldIds.contains($0.id) }) else { return }
        syncServerQueueSuffixAsync(
            cascadeId: cascadeId,
            startingAtIndex: firstHeldIdx,
            includeLocalIds: heldIds
        )
    }

    private func syncServerQueueSuffixAsync(
        cascadeId: String,
        startingAtLocalId: String? = nil,
        startingAtIndex: Int? = nil,
        includeLocalIds: Set<String> = []
    ) {
        guard let engine = kmpEngine, !cascadeId.isEmpty else { return }
        let previousTask = queueServerMutationTaskByCascadeId[cascadeId]
        let task = Task { @MainActor [weak self] in
            if let previousTask {
                await previousTask.value
            }
            guard let self else { return }
            let itemsForCascade = self.queuedMessages.filter { $0.cascadeId == cascadeId }
            let startIdx: Int? = {
                if let startingAtLocalId {
                    return itemsForCascade.firstIndex(where: { $0.id == startingAtLocalId })
                }
                return startingAtIndex
            }()
            guard let startIdx, startIdx >= 0, startIdx < itemsForCascade.count else { return }
            let suffix = itemsForCascade[startIdx...].filter {
                $0.isServerBacked || self.inFlightServerQueueIds.contains($0.id) || includeLocalIds.contains($0.id)
            }
            guard !suffix.isEmpty else { return }
            let summary = self.summaries.first(where: {
                $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
            })
            let isCloud = self.resolveEffectiveCloudRuntime(for: cascadeId, summary: summary)
            let cfg = self.effectiveModelConfig(for: cascadeId)
            let modelId = cfg.modelId
            let effort = cfg.effort
            let mode = cfg.mode
            let persona = cfg.agentPersona
            let cloudProjectId = summary?.cloudProjectId
            let permissionPreset = self.effectivePermissionPreset(for: cascadeId, isRemoteOverride: isCloud)
            let instanceUuid = summary?.originInstanceUuid

            var oldServerIdsToDelete: [String] = []
            for entry in suffix {
                self.cancelInFlightServerQueueSend(localId: entry.id)
                let oldServerId = entry.serverMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let oldClientId = entry.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let newClientId = "msg-queued-\(entry.id)-r\(Int(Date().timeIntervalSince1970 * 1000))"
                self.inFlightServerQueueIds.insert(entry.id)
                if !oldServerId.isEmpty || !oldClientId.isEmpty {
                    self.recordPendingDeletedQueuedEntry(
                        cascadeId: cascadeId,
                        localId: "replaced-\(entry.id)-\(oldServerId.isEmpty ? oldClientId : oldServerId)",
                        serverMessageId: oldServerId.isEmpty ? nil : oldServerId,
                        clientMessageId: oldClientId.isEmpty ? nil : oldClientId,
                        normalizedText: entry.text.trimmingCharacters(in: .whitespacesAndNewlines),
                        attachmentCount: entry.attachments.count,
                        allowTextFallback: false,
                        markDeleteInFlight: !oldServerId.isEmpty
                    )
                }
                // Update local clientMessageId BEFORE awaiting the RPC so any live stream echo
                // arriving before the unary response reconciles in place without duplicates.
                if let idx = self.queuedMessages.firstIndex(where: { $0.id == entry.id }) {
                    self.queuedMessages[idx].clientMessageId = newClientId
                    self.queuedMessages[idx].serverMessageId = nil
                    self.queuedMessages[idx].dispatchedToServer = true
                }
                defer { self.inFlightServerQueueIds.remove(entry.id) }
                let ok = (try? await engine.sendQueuedFollowUpToServer(
                    cascadeId: cascadeId,
                    text: entry.text,
                    attachments: entry.attachments,
                    clientMessageId: newClientId,
                    modelId: modelId,
                    effort: effort,
                    mode: mode,
                    agentPersona: persona,
                    isCloud: isCloud,
                    cloudProjectId: cloudProjectId,
                    permissionPreset: permissionPreset,
                    instanceUuidOverride: instanceUuid,
                    draftParts: entry.draftParts
                )) ?? false
                if ok {
                    if !oldServerId.isEmpty {
                        oldServerIdsToDelete.append(oldServerId)
                    }
                } else if let idx = self.queuedMessages.firstIndex(where: { $0.id == entry.id }) {
                    self.queuedMessages[idx].clientMessageId = oldClientId.isEmpty ? newClientId : oldClientId
                    self.queuedMessages[idx].serverMessageId = oldServerId.isEmpty ? nil : oldServerId
                    self.queuedMessages[idx].dispatchedToServer = !oldServerId.isEmpty
                }
            }
            self.persistQueuedMessagesAsync()
            for oldServerId in oldServerIdsToDelete {
                let ok = (try? await engine.deleteServerAgentMessage(
                    cascadeId: cascadeId,
                    messageId: oldServerId,
                    isCloud: isCloud,
                    instanceUuidOverride: instanceUuid
                )) ?? false
                if !ok {
                    self.clearDeleteInFlightServerId(cascadeId: cascadeId, serverMessageId: oldServerId)
                }
            }
        }
        queueServerMutationTaskByCascadeId[cascadeId] = task
    }

    internal func reconcilePendingAgentMessages(
        for cascadeId: String,
        serverMessages: [PendingAgentMessage]
    ) -> [PendingAgentMessage] {
        guard !cascadeId.isEmpty else { return serverMessages }
        let now = Date()
        var updatedEntries = pendingDeletedQueuedByCascadeId[cascadeId] ?? []
        let activeLocalClientIds = Set(
            queuedMessages
                .filter { $0.cascadeId == cascadeId }
                .compactMap { $0.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
        )
        var matchedEntryIndices: Set<Int> = []
        var visibleMessages: [PendingAgentMessage] = []
        visibleMessages.reserveCapacity(serverMessages.count)
        var serverIdsToDelete: [String] = []
        var seenDeleteIds: Set<String> = []

        for srv in serverMessages {
            let srvId = srv.id.trimmingCharacters(in: .whitespacesAndNewlines)
            let cliId = srv.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let normText = srv.text.trimmingCharacters(in: .whitespacesAndNewlines)

            var matchedIdx: Int? = nil
            if !srvId.isEmpty {
                matchedIdx = updatedEntries.firstIndex(where: { $0.serverMessageId == srvId })
            }
            if matchedIdx == nil && !cliId.isEmpty {
                matchedIdx = updatedEntries.firstIndex(where: { $0.clientMessageId == cliId })
            }
            if matchedIdx == nil && cliId.isEmpty && !activeLocalClientIds.contains(srvId) {
                matchedIdx = updatedEntries.firstIndex(where: { entry in
                    entry.allowTextFallback
                        && entry.serverMessageId == nil
                        && entry.normalizedText == normText
                        && (!entry.normalizedText.isEmpty || entry.attachmentCount == srv.attachments.count)
                })
            }

            if let idx = matchedIdx {
                var cur = updatedEntries[idx]
                matchedEntryIndices.insert(idx)
                let needsDelete = !srvId.isEmpty && !cur.deleteInFlightServerIds.contains(srvId)
                if needsDelete && seenDeleteIds.insert(srvId).inserted {
                    serverIdsToDelete.append(srvId)
                }
                if !srvId.isEmpty {
                    cur.serverMessageId = srvId
                    if needsDelete {
                        cur.deleteInFlightServerIds.insert(srvId)
                    }
                }
                cur.seenOnServer = true
                cur.allowTextFallback = false
                updatedEntries[idx] = cur
            } else {
                visibleMessages.append(srv)
            }
        }

        // Only prune a pending deletion once the server echoed it and subsequently removed it,
        // or once its TTL expires with no in-flight send still running.
        let retainedEntries = updatedEntries.enumerated().compactMap { idx, entry -> PendingDeletedQueuedEntry? in
            if matchedEntryIndices.contains(idx) {
                return entry
            }
            if entry.seenOnServer {
                return nil
            }
            if inFlightServerQueueIds.contains(entry.localId)
                || now.timeIntervalSince(entry.createdAt) < pendingDeletedQueuedTtlSeconds {
                return entry
            }
            return nil
        }
        if retainedEntries.isEmpty {
            pendingDeletedQueuedByCascadeId.removeValue(forKey: cascadeId)
        } else {
            pendingDeletedQueuedByCascadeId[cascadeId] = retainedEntries
        }

        for srvId in serverIdsToDelete {
            deleteServerQueuedMessageWithRetryAsync(cascadeId: cascadeId, serverMessageId: srvId)
        }

        let visibleQueued = visibleMessages.filter(\.isQueuedWhenIdle)
        reconcileServerPendingQueuedMessages(for: cascadeId, serverQueued: visibleQueued)
        return visibleMessages
    }

    internal func reconcileServerPendingQueuedMessages(
        for cascadeId: String,
        serverQueued: [PendingAgentMessage]
    ) {
        guard !cascadeId.isEmpty else { return }
        let otherCascadeItems = queuedMessages.filter { $0.cascadeId != cascadeId }
        var availableLocal = queuedMessages.filter { $0.cascadeId == cascadeId }
        let editingId = editingQueuedMessageId
        var reconciledServerItems: [QueuedMessageItem] = []

        func takeMatchingLocal(for srv: PendingAgentMessage) -> QueuedMessageItem? {
            let srvId = srv.id.trimmingCharacters(in: .whitespacesAndNewlines)
            let srvClientId = srv.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !srvId.isEmpty, let idx = availableLocal.firstIndex(where: { $0.serverMessageId == srvId }) {
                return availableLocal.remove(at: idx)
            }
            if !srvClientId.isEmpty, let idx = availableLocal.firstIndex(where: { $0.clientMessageId == srvClientId }) {
                return availableLocal.remove(at: idx)
            }
            let normText = srv.text.trimmingCharacters(in: .whitespacesAndNewlines)
            if let idx = availableLocal.firstIndex(where: { local in
                (local.dispatchedToServer || inFlightServerQueueIds.contains(local.id))
                    && (local.serverMessageId?.isEmpty ?? true)
                    && local.text.trimmingCharacters(in: .whitespacesAndNewlines) == normText
            }) {
                return availableLocal.remove(at: idx)
            }
            return nil
        }

        for srv in serverQueued {
            let srvId = srv.id.trimmingCharacters(in: .whitespacesAndNewlines)
            let srvClientId = srv.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines)
            if var matched = takeMatchingLocal(for: srv) {
                let preserveDraft = matched.id == editingId
                if !preserveDraft && !srv.text.isEmpty {
                    matched.text = srv.text
                }
                if !preserveDraft && matched.attachments.isEmpty && !srv.attachments.isEmpty {
                    matched.attachments = srv.attachments
                }
                matched.serverMessageId = srvId.isEmpty ? matched.serverMessageId : srvId
                matched.clientMessageId = (srvClientId?.isEmpty == false) ? srvClientId : matched.clientMessageId
                matched.dispatchedToServer = true
                reconciledServerItems.append(matched)
            } else {
                let slotOrder = allocateQueuedMessageSlotOrder()
                let stableId = !srvId.isEmpty ? "srv-queued-\(srvId)" : "srv-queued-\(srvClientId ?? UUID().uuidString)"
                reconciledServerItems.append(
                    QueuedMessageItem(
                        id: stableId,
                        cascadeId: cascadeId,
                        text: srv.text,
                        attachments: srv.attachments,
                        createdAt: srv.createdAt.timeIntervalSince1970 > 0 ? srv.createdAt : Date(),
                        slotOrder: slotOrder,
                        serverMessageId: srvId.isEmpty ? nil : srvId,
                        clientMessageId: srvClientId,
                        dispatchedToServer: true
                    )
                )
            }
        }

        let heldIds = heldForEditServerQueueIdsByCascadeId[cascadeId] ?? []
        let retainedLocal = availableLocal.filter { local in
            local.id == editingId
                || inFlightServerQueueIds.contains(local.id)
                || heldIds.contains(local.id)
                || !local.isServerBacked
        }

        let nextAll = otherCascadeItems + reconciledServerItems + retainedLocal
        if nextAll != queuedMessages {
            queuedMessages = nextAll
            if let editingId, !nextAll.contains(where: { $0.id == editingId }) {
                finishEditingQueuedMessageState(restoreComposer: true)
            }
            timelineInteractionRevision &+= 1
            persistQueuedMessagesAsync()
        }
    }

    public var conversationTurns: [ConversationTurnSummary] {
        var turnNumber = 0
        return activeSteps.compactMap { step in
            guard step.type == .userInput, let text = step.userInput, !text.isEmpty else { return nil }
            turnNumber += 1
            return ConversationTurnSummary(
                turnNumber: turnNumber,
                stepIndex: step.stepIndex,
                promptPreview: String(text.prefix(72)),
                timestamp: step.createdAt
            )
        }
    }

    /// Fetches the affected-file preview for undoing a user message at `userStepIndex`
    /// (rewinding the trajectory to `userStepIndex - 1`, matching Antigravity Browser).
    public func fetchRevertPreview(forUserStepIndex userStepIndex: Int) async -> RevertPreviewResult {
        let cid = activeCascadeId
        let cachedSteps = stepsByCascadeId[cid] ?? []
        let targetStepIndex = userStepIndex - 1
        let summary = summaries.first(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        })
        let isCloud = resolveEffectiveCloudRuntime(for: cid, summary: summary)
        let originUuid = summary?.originInstanceUuid
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard isLive, let clientRef = rpcClient else {
            return RevertPreviewResult(
                files: RevertPreviewResult.deriveLocally(from: cachedSteps, targetStepIndex: targetStepIndex),
                supportsConversationOnly: true,
                isDerivedLocally: true
            )
        }
        return await clientRef.getRevertPreview(
            cascadeId: cid,
            stepIndex: targetStepIndex,
            cachedSteps: cachedSteps,
            isCloud: isCloud,
            instanceUuidOverride: originUuid
        )
    }

    /// The same for a question that can't wait: what the phone knows, when the computer doesn't answer at once.
    public func quickRevertPreview(
        forUserStepIndex userStepIndex: Int,
        waitAtMost seconds: Double = PocketIonSpec.Wait.show
    ) async -> RevertPreviewResult {
        let onPhone = RevertPreviewResult(
            files: RevertPreviewResult.deriveLocally(from: activeSteps, targetStepIndex: userStepIndex - 1),
            isDerivedLocally: true
        )
        // Not a task group: that waits for the request to end, and with a busy relay it stands in a queue it can't leave.
        let (answers, answer) = AsyncStream.makeStream(of: RevertPreviewResult.self)
        let request = Task { answer.yield(await fetchRevertPreview(forUserStepIndex: userStepIndex)) }
        let wait = Task {
            try? await Task.sleep(for: .seconds(seconds))
            answer.yield(onPhone)
        }
        defer {
            request.cancel()
            wait.cancel()
        }
        for await first in answers { return first }
        return onPhone
    }

    /// Undoes a delivered user message (`stepIndex - 1`), restores its prompt text into the composer
    /// for edit-and-resend, and rolls back cleanly if the host rejects the revert RPC.
    public func revertUserMessage(
        _ step: CascadeStep,
        conversationOnly: Bool = false,
        longTextLimit: Int = LongText.defaultLimit
    ) {
        let targetStepIndex = step.stepIndex - 1
        revertConversationToStep(
            targetStepIndex,
            conversationOnly: conversationOnly,
            restoredDraftText: step.userInput,
            restoredUserInputItems: step.userInputItems,
            longTextLimit: longTextLimit
        )
    }

    /// Restores a message's long-text cards as `pastedText` composer cards and its remaining words
    /// into `composerDraftText`, appending to any existing draft without overwriting it.
    public func restorePromptIntoComposer(
        promptText: String?,
        userInputItems: [UserInputItem] = [],
        extraAttachments: [ComposerAttachmentChip] = [],
        limit: Int = LongText.defaultLimit
    ) {
        let split = LongText.split(
            promptText: promptText,
            userInputItems: userInputItems,
            columns: LongText.defaultColumns,
            limit: limit
        )
        for card in split.cards {
            composerAttachments.append(ComposerAttachmentChip.pastedText(text: card.text))
        }
        for att in extraAttachments where !composerAttachments.contains(where: { $0.id == att.id }) {
            composerAttachments.append(att)
        }
        let restoredWords = (split.hasCards ? (split.bubblePromptText ?? "") : (promptText ?? ""))
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if !restoredWords.isEmpty {
            let existingTrimmed = composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
            if existingTrimmed.isEmpty {
                composerDraftText = restoredWords
            } else {
                composerDraftText = "\(composerDraftText)\n\(restoredWords)"
            }
        }
    }

    public func revertConversationToStep(
        _ stepIndex: Int,
        conversationOnly: Bool = false,
        restoredDraftText: String? = nil,
        restoredUserInputItems: [UserInputItem] = [],
        longTextLimit: Int = LongText.defaultLimit
    ) {
        guard let previousSteps = stepsByCascadeId[activeCascadeId] else { return }
        let cid = activeCascadeId
        let previousPending = pendingOptimisticTurnsByCascadeId.removeValue(forKey: cid)
        let previousConfirmed = confirmedServerStepsByCascadeId[cid]
        let previousMappings = confirmedMessageMappingsByCascadeId[cid]
        if let existingMappings = previousMappings {
            let keptMappings = existingMappings.filter { $0.value.serverStepIndex <= stepIndex }
            if keptMappings.isEmpty {
                confirmedMessageMappingsByCascadeId.removeValue(forKey: cid)
            } else {
                confirmedMessageMappingsByCascadeId[cid] = keptMappings
            }
        }
        let previousFeedback = stepFeedbackByStepId
        let previousDraft = composerDraftText
        let previousAttachments = composerAttachments
        let summaryIdx = summaries.firstIndex(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        })
        let summary = summaryIdx.map { summaries[$0] }
        let isCloud = resolveEffectiveCloudRuntime(for: cid, summary: summary)
        let originUuid = summary?.originInstanceUuid
        let previousSummaryStatus = summary?.status
        let shouldMarkIdle = previousSummaryStatus == .inProgress || previousSummaryStatus == .pending

        syncedStepsMarkerByCascadeId.removeValue(forKey: cid)
        invalidateHistoryPagingDataVersion(for: cid, reason: "revert-conversation")
        let removedStepIds = Set(previousSteps.filter { $0.stepIndex > stepIndex }.map(\.id))
        for removedId in removedStepIds {
            stepFeedbackByStepId.removeValue(forKey: removedId)
        }
        var steps = previousSteps
        steps.removeAll { $0.stepIndex > stepIndex }
        stepsByCascadeId[cid] = steps
        if let previousConfirmed {
            confirmedServerStepsByCascadeId[cid] = previousConfirmed.filter { $0.stepIndex <= stepIndex }
        }
        if restoredDraftText != nil || !restoredUserInputItems.isEmpty {
            restorePromptIntoComposer(
                promptText: restoredDraftText,
                userInputItems: restoredUserInputItems,
                limit: longTextLimit
            )
        }
        let restoredDraftAfterMerge = composerDraftText
        let restoredAttachmentsAfterMerge = composerAttachments
        if shouldMarkIdle, let idx = summaryIdx, summaries.indices.contains(idx) {
            summaries[idx].status = .done
        }

        let revertRev = stepContentRevisionByCascadeId[cid]
        let clientRef = rpcClient
        let storeRef = projectionStore
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        Task { [weak self] in
            await storeRef.saveProjectedSteps(
                steps,
                for: cid,
                contentRevision: revertRev,
                allowAuthoritativeShrink: true
            )
            guard let clientRef else { return }
            do {
                try await clientRef.revertConversationToStep(
                    cascadeId: cid,
                    stepIndex: stepIndex,
                    conversationOnly: conversationOnly,
                    isCloud: isCloud,
                    instanceUuidOverride: originUuid
                )
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let previousPending, !previousPending.isEmpty {
                    self.pendingOptimisticTurnsByCascadeId[cid] = previousPending
                }
                if let previousConfirmed {
                    self.confirmedServerStepsByCascadeId[cid] = previousConfirmed
                }
                if let previousMappings {
                    self.confirmedMessageMappingsByCascadeId[cid] = previousMappings
                }
                self.stepFeedbackByStepId = previousFeedback
                self.stepsByCascadeId[cid] = previousSteps
                if (restoredDraftText != nil || !restoredUserInputItems.isEmpty) {
                    if self.composerDraftText == restoredDraftAfterMerge {
                        self.composerDraftText = previousDraft
                    }
                    if self.composerAttachments == restoredAttachmentsAfterMerge {
                        self.composerAttachments = previousAttachments
                    }
                }
                if shouldMarkIdle,
                   let prevStatus = previousSummaryStatus,
                   let idx = self.summaries.firstIndex(where: {
                       $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
                   }) {
                    self.summaries[idx].status = prevStatus
                }
                await storeRef.saveProjectedSteps(
                    previousSteps,
                    for: cid,
                    contentRevision: self.stepContentRevisionByCascadeId[cid]
                )
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .revertToStep,
                    what: ("revert the conversation", "回退对话"),
                    retry: { [weak self] in
                        guard let self else { return }
                        if self.activeCascadeId != cid { self.selectCascade(cid) }
                        self.revertConversationToStep(
                            stepIndex,
                            conversationOnly: conversationOnly,
                            restoredDraftText: restoredDraftText,
                            restoredUserInputItems: restoredUserInputItems,
                            longTextLimit: longTextLimit
                        )
                    }
                )
            }
        }
    }

    /// Forks the active conversation from `step` into a new independent conversation
    /// (`LanguageServerService/ForkConversation` on Desktop/Relay or
    /// `JetskiRemoteAgentProxyService/ForkConversation` on Cloud Direct), matching Antigravity
    /// Browser 2.38.0 (`Yhd`).
    ///
    /// On success, pre-seeds the forked prefix steps and summary stub immediately, switches
    /// the active conversation to `result.newCascadeId`, surfaces any non-empty `warnings`, and
    /// triggers a background summary refresh.
    public func forkConversation(
        fromStep step: CascadeStep,
        target: ForkConversationTarget = .currentWorkspace
    ) {
        let cid = step.cascadeId.isEmpty ? activeCascadeId : step.cascadeId
        let trimmedCid = cid.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedCid.isEmpty, !isForkingConversation else { return }

        let forkStepIndex = step.stepIndex
        let summary = summaries.first(where: {
            $0.cascadeId == trimmedCid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, trimmedCid)
        })
        let isCloud = resolveEffectiveCloudRuntime(for: trimmedCid, summary: summary)
        let originUuid = summary?.originInstanceUuid
        let sourceWorkspaceUris: [String] = {
            guard let uri = summary?.workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines), !uri.isEmpty else {
                return []
            }
            return [uri]
        }()

        isForkingConversation = true
        forkProgressTarget = target
        forkWarningBannerText = nil
        stepLoadErrorText = nil

        let engineRef = kmpEngine
        let clientRef = rpcClient
        let storeRef = projectionStore
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let sourceStepsSnapshot = stepsByCascadeId[trimmedCid] ?? []
        let askedAt = waitClock.now()

        Task { [weak self] in
            defer {
                if let self {
                    self.isForkingConversation = false
                    self.forkProgressTarget = nil
                }
            }
            do {
                let result: ForkConversationResult?
                if !isLive {
                    result = ForkConversationResult(
                        newCascadeId: "cas-fork-\(Int(Date().timeIntervalSince1970 * 1000))",
                        newWorkspaceUri: sourceWorkspaceUris.first ?? "",
                        newWorkspaceName: summary?.projectSlug ?? "",
                        forkedAtStepIndex: max(0, forkStepIndex)
                    )
                } else if let engineRef {
                    result = try await engineRef.forkConversation(
                        cascadeId: trimmedCid,
                        forkAtStepIndex: forkStepIndex,
                        target: target,
                        isCloud: isCloud,
                        instanceUuidOverride: originUuid
                    )
                } else if let clientRef {
                    result = try await clientRef.forkConversation(
                        sourceCascadeId: trimmedCid,
                        forkAtStepIndex: forkStepIndex,
                        target: target,
                        sourceWorkspaceUris: sourceWorkspaceUris,
                        isCloud: isCloud,
                        instanceUuidOverride: originUuid
                    )
                } else {
                    throw AntigravityRPCError.httpError(statusCode: 503, body: "No active backend connection.")
                }

                guard let self else { return }
                await self.refreshHostCapabilitiesFromClient()
                guard let forkResult = result else { return }
                let newId = forkResult.newCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !newId.isEmpty else {
                    throw AntigravityRPCError.httpError(
                        statusCode: 502,
                        body: "The server returned no conversation to fork into."
                    )
                }

                let effectiveStepIdx = forkResult.forkedAtStepIndex >= 0 ? forkResult.forkedAtStepIndex : forkStepIndex
                let seededSteps: [CascadeStep] = sourceStepsSnapshot
                    .filter { (effectiveStepIdx < 0 || $0.stepIndex <= effectiveStepIdx) && !$0.isQueuedInOutbox }
                    .map { s in
                        var copy = s
                        copy.cascadeId = newId
                        return copy
                    }
                if !seededSteps.isEmpty {
                    self.stepsByCascadeId[newId] = seededSteps
                    await storeRef.saveProjectedSteps(seededSteps, for: newId)
                }

                let resolvedWorkspaceUri = forkResult.newWorkspaceUri.isEmpty
                    ? (summary?.workspaceUri ?? "")
                    : forkResult.newWorkspaceUri
                let resolvedProjectSlug: String = {
                    if !forkResult.newWorkspaceName.isEmpty { return forkResult.newWorkspaceName }
                    if let slug = summary?.projectSlug, !slug.isEmpty { return slug }
                    let last = resolvedWorkspaceUri.split(separator: "/").last.map(String.init) ?? ""
                    return last.isEmpty ? "Workspace" : last
                }()
                let baseTitle = (summary?.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
                    ? (summary?.title ?? "Forked Conversation")
                    : "Forked Conversation"
                let now = Date()
                if !self.summaries.contains(where: {
                    $0.cascadeId == newId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, newId)
                }) {
                    let stub = CascadeSummary(
                        cascadeId: newId,
                        title: baseTitle,
                        projectSlug: resolvedProjectSlug,
                        workspaceUri: resolvedWorkspaceUri,
                        branchName: summary?.branchName ?? "main",
                        status: .done,
                        stepCount: max(1, (effectiveStepIdx >= 0 ? effectiveStepIdx + 1 : seededSteps.count)),
                        updatedAt: now,
                        statusSubtitle: "Forked conversation",
                        isUnread: false,
                        modelLabel: summary?.modelLabel ?? self.selectedModelConfig.displayName,
                        isCloud: isCloud,
                        cloudProjectId: isCloud
                            ? (forkResult.newProjectId.isEmpty ? summary?.cloudProjectId : forkResult.newProjectId)
                            : summary?.cloudProjectId,
                        localProjectId: !isCloud
                            ? (forkResult.newProjectId.isEmpty ? summary?.localProjectId : forkResult.newProjectId)
                            : summary?.localProjectId,
                        originInstanceUuid: originUuid,
                        originHostName: summary?.originHostName,
                        lastUserViewTime: now,
                        permissionPreset: summary?.permissionPreset
                    )
                    self.summaries.insert(stub, at: 0)
                }

                if !forkResult.warnings.isEmpty {
                    self.forkWarningBannerText = forkResult.warnings.joined(separator: "\n")
                }

                self.feelEnd(in: trimmedCid, worked: true, since: askedAt)
                self.selectCascade(newId, prioritizeLatestRefresh: true)

                if isLive {
                    Task { [weak self] in
                        await self?.refreshWorkspacesAndSummaries(forceFullSync: false)
                    }
                }
            } catch {
                guard let self else { return }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .forkConversation,
                    what: ("fork the conversation", "分叉对话"),
                    retry: { [weak self] in self?.forkConversation(fromStep: step, target: target) }
                )
            }
        }
    }

    /// Toggles thumbs-up / thumbs-down feedback on a completed assistant response step
    /// (`nil -> kind`, `kind -> nil`, or `other -> kind`), matching Antigravity Browser's
    /// `useTurnFeedback` hook. Dispatches best-effort `RecordAnalyticsEvent` on live Desktop hosts.
    @discardableResult
    public func toggleStepFeedback(
        for step: CascadeStep,
        kind: MessageFeedbackKind
    ) -> MessageFeedbackKind? {
        let stepId = step.id
        let resulting: MessageFeedbackKind?
        if stepFeedbackByStepId[stepId] == kind {
            stepFeedbackByStepId.removeValue(forKey: stepId)
            resulting = nil
        } else {
            stepFeedbackByStepId[stepId] = kind
            resulting = kind
        }
        timelineInteractionRevision &+= 1

        let cid = step.cascadeId.isEmpty ? activeCascadeId : step.cascadeId
        let stepIndex = step.stepIndex
        let summary = summaries.first(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        })
        let isCloud = resolveEffectiveCloudRuntime(for: cid, summary: summary)
        let originUuid = summary?.originInstanceUuid
        let modelName = step.recordedModelId?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
            ? (step.recordedModelId ?? "")
            : effectiveModelConfig(for: cid).modelId
        let shouldDispatchLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let engineRef = kmpEngine
        let clientRef = rpcClient

        guard shouldDispatchLive else {
            return resulting
        }

        Task { [weak self] in
            if let engineRef {
                do {
                    try await engineRef.submitStepFeedback(
                        cascadeId: cid,
                        stepIndex: stepIndex,
                        feedback: resulting,
                        modelName: modelName,
                        executionId: "",
                        isCloud: isCloud,
                        instanceUuidOverride: originUuid
                    )
                } catch {
                    // Best-effort telemetry; matches Antigravity Browser `fireEvent`.
                }
            } else if let rating = resulting, !isCloud, let clientRef {
                do {
                    try await clientRef.recordResponseFeedback(
                        cascadeId: cid,
                        stepIndex: stepIndex,
                        feedback: rating,
                        modelName: modelName,
                        executionId: "",
                        instanceUuidOverride: originUuid
                    )
                    await self?.refreshHostCapabilitiesFromClient()
                } catch {
                    // Non-fatal best-effort analytics telemetry; per-host 404/501 negative caching
                    // is automatically recorded inside `callUnaryJSON`.
                    await self?.refreshHostCapabilitiesFromClient()
                }
            }
        }
        return resulting
    }


    // MARK: - Live Structured Question Hydration (`UE10`)

    public func syncActiveLiveQuestionFromSteps(stepIndex: Int? = nil) {
        guard !isVerificationMode else { return }
        guard let waiting = waitingStep(at: stepIndex),
              let ask = waiting.effectiveRequestedInteraction?.askQuestion else {
            return
        }
        let stepId = "live-q-\(waiting.stepIndex)"
        if questionSteps.first?.id != stepId {
            questionSteps = [
                StructuredQuestionStepItem(
                    id: stepId,
                    stepNumber: 1,
                    shortTabTitle: "Question",
                    questionTitle: ask.question,
                    options: ask.options,
                    selectedOptions: [],
                    customWriteIn: "",
                    isCompleted: false,
                    isMultiSelect: ask.isMultiSelect
                )
            ]
            activeQuestionStepIndex = 0
        }
    }

}
