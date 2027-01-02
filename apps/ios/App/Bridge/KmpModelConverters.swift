import Foundation
import AntigravityData
#if canImport(AntigravityShared)
@preconcurrency import AntigravityShared

/// Lossless bidirectional converters between SKIE-bridged `AntigravityShared` (KMP) models
/// and `AntigravityData` (Swift 6 UI/ViewModel) models.
enum KmpModelConverters {

    // MARK: - Native UTF-8 String Materialization (Eliminates Foreign NSString Bridging on Main Thread)

    @inline(__always)
    private static func native(_ raw: String) -> String {
        var copy = raw
        copy.makeContiguousUTF8()
        return copy
    }

    @inline(__always)
    private static func native(_ raw: String?) -> String? {
        guard var copy = raw else { return nil }
        copy.makeContiguousUTF8()
        return copy
    }

    @inline(__always)
    private static func nativeArray(_ raw: [String]) -> [String] {
        raw.map { element in
            var copy = element
            copy.makeContiguousUTF8()
            return copy
        }
    }

    // MARK: - Error Mapping (KMP -> Swift)

    static func mapKmpError(_ error: Error) -> Error {
        if error is CancellationError {
            return CancellationError()
        }
        let nsErr = error as NSError
        if let throwable = nsErr.userInfo["KotlinException"] as? KotlinThrowable {
            return toSwiftError(throwable) ?? error
        }
        if nsErr.domain == NSURLErrorDomain {
            return URLError(URLError.Code(rawValue: nsErr.code), userInfo: nsErr.userInfo)
        }
        return error
    }

    /// `nil` for an error only Kotlin knows.
    static func toSwiftError(_ throwable: KotlinThrowable) -> Error? {
        if let missing = throwable as? AntigravityShared.ProjectNotFoundException {
            return AntigravityData.ProjectNotOnComputerError(project: missing.project)
        }
        let tag = KmpBridgeHelpers.shared.errorKindTag(throwable: throwable)
        if tag == "cancelled" {
            return CancellationError()
        }
        let detail = KmpBridgeHelpers.shared.errorDetailMessage(throwable: throwable)
        let msg = detail.isEmpty ? (throwable.message ?? "") : detail
        if tag == "unauthorized" {
            return AntigravityData.AntigravityRPCError.unauthorized(msg)
        }
        if tag == "invalidEndpoint" {
            return AntigravityData.AntigravityRPCError.invalidEndpoint
        }
        if tag.hasPrefix("http:") {
            let code = Int(tag.dropFirst("http:".count)) ?? 500
            let cleanBody = ProtocolCompatibilityEngine.stripRedundantHttpPrefix(from: msg, statusCode: code)
            return AntigravityData.AntigravityRPCError.httpError(statusCode: code, body: cleanBody)
        }
        if tag == "decoding" {
            return AntigravityData.AntigravityRPCError.decodingError(msg)
        }
        if tag == "interactionRejected" {
            let trimmed = msg.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty
                ? AntigravityData.AntigravityRPCError.interactionRejected
                : AntigravityData.AntigravityRPCError.interactionRejectedDetail(trimmed)
        }
        if tag.hasPrefix("url:"), let code = Int(tag.dropFirst("url:".count)) {
            let userInfo: [String: Any] = msg.isEmpty ? [:] : [NSLocalizedDescriptionKey: msg]
            return URLError(URLError.Code(rawValue: code), userInfo: userInfo)
        }
        return nil
    }

    /// Why a list didn't come, as the shared store wrote it down.
    static func toSwiftListFailure(_ kmp: AntigravityShared.SheetListFailure) -> AntigravityData.SheetListFailure {
        let kind: AntigravityData.SheetListFailure.Kind
        switch kmp.kind {
        case .noAnswer: kind = .noAnswer
        case .signIn: kind = .signIn
        default: kind = .other
        }
        return AntigravityData.SheetListFailure(kind: kind, detail: kmp.detail, isHostRefusal: kmp.isHostRefusal)
    }

    // MARK: - Credentials

    static func toSwiftCredentials(
        _ creds: AntigravityShared.SavedBackendCredentials
    ) -> AntigravityData.SavedBackendCredentials {
        let isRelay = KmpBridgeHelpers.shared.isCloudRelayChannel(channel: creds.channel)
        return AntigravityData.SavedBackendCredentials(
            endpointURLString: creds.endpointUrlString,
            channel: isRelay ? .cloudRelay : .directHost,
            hostname: creds.hostname,
            csrfToken: creds.csrfToken,
            sessionCookie: creds.sessionCookie,
            authUser: creds.authUser,
            resolvedInstanceUuid: creds.resolvedInstanceUuid,
            relayApiKey: creds.relayApiKey,
            certFingerprintSHA256: creds.certFingerprintSha256,
            pairedAt: creds.pairedAtEpochMs > 0
                ? Date(timeIntervalSince1970: Double(creds.pairedAtEpochMs) / 1000.0)
                : Date()
        )
    }

    static func toKmpCredentials(
        _ creds: AntigravityData.SavedBackendCredentials
    ) -> AntigravityShared.SavedBackendCredentials {
        KmpBridgeHelpers.shared.makeSavedCredentials(
            endpointUrlString: creds.endpointURLString,
            isCloudRelay: creds.channel == .cloudRelay,
            hostname: creds.hostname,
            csrfToken: creds.csrfToken,
            sessionCookie: creds.sessionCookie,
            authUser: creds.authUser,
            resolvedInstanceUuid: creds.resolvedInstanceUuid,
            relayApiKey: creds.relayApiKey,
            certFingerprintSha256: creds.certFingerprintSHA256,
            pairedAtEpochMs: Int64(creds.pairedAt.timeIntervalSince1970 * 1000.0)
        )
    }

    // MARK: - Relay & Workspace & Project (KMP -> Swift)

    static func toSwiftRelayInstance(_ kmp: AntigravityShared.RelayInstanceInfo) -> AntigravityData.RelayInstanceInfo {
        AntigravityData.RelayInstanceInfo(
            uuid: native(kmp.uuid),
            name: native(kmp.name),
            version: native(kmp.version),
            supportsChunking: kmp.supportsChunking,
            status: AntigravityData.RelayInstanceStatus(rawStatusCode: Int(kmp.status.rawCode)),
            updatedAt: kmp.updatedAtEpochMs.map { Date(timeIntervalSince1970: Double($0.int64Value) / 1000.0) }
        )
    }

    static func toKmpRelayInstance(_ swift: AntigravityData.RelayInstanceInfo) -> AntigravityShared.RelayInstanceInfo {
        KmpBridgeHelpers.shared.makeRelayInstanceInfo(
            uuid: swift.uuid,
            name: swift.name,
            version: swift.version,
            supportsChunking: swift.supportsChunking,
            statusRawCode: Int32(swift.status.rawValue),
            updatedAtEpochMs: swift.updatedAt.map { KotlinLong(value: Int64($0.timeIntervalSince1970 * 1000.0)) }
        )
    }

    static func toSwiftWorkspace(_ kmp: AntigravityShared.WorkspaceInfo) -> AntigravityData.WorkspaceInfo {
        AntigravityData.WorkspaceInfo(
            workspaceUri: native(kmp.workspaceUri),
            displayName: native(kmp.displayName),
            activeBranch: native(kmp.activeBranch),
            worktrees: nativeArray(kmp.worktrees),
            activeCascadeCount: Int(kmp.activeCascadeCount),
            indexedFiles: nativeArray(kmp.indexedFiles),
            isCloud: kmp.isCloud,
            localProjectId: native(kmp.localProjectId),
            originInstanceUuid: native(kmp.originInstanceUuid),
            originHostName: native(kmp.originHostName)
        )
    }

    static func toSwiftProject(_ kmp: AntigravityShared.ProjectWorkspace) -> AntigravityData.ProjectWorkspace {
        let isCloud = KmpBridgeHelpers.shared.isCloudProjectRuntime(runtime: kmp.runtime)
        return AntigravityData.ProjectWorkspace(
            id: native(kmp.id),
            name: native(kmp.name),
            pathDisplay: native(kmp.pathDisplay),
            workspaceUri: native(kmp.workspaceUri),
            runtime: isCloud ? .cloud : .macBookPro,
            hostName: native(kmp.hostName),
            activeBranch: native(kmp.activeBranch),
            worktrees: nativeArray(kmp.worktrees),
            isExpandedInHome: kmp.isExpandedInHome,
            rulesAndSkillsCount: Int(kmp.rulesAndSkillsCount),
            cloudProjectId: native(kmp.cloudProjectId),
            localProjectId: native(kmp.localProjectId),
            originInstanceUuid: native(kmp.originInstanceUuid)
        )
    }

    static func toSwiftPermissionSettingsSnapshot(
        _ kmp: AntigravityShared.SyncedPermissionSettingsSnapshot
    ) -> AntigravityData.SyncedPermissionSettingsSnapshot {
        AntigravityData.SyncedPermissionSettingsSnapshot(
            localPreset: kmp.localPreset.flatMap { AntigravityData.AgentPermissionPreset(rawValue: $0.rawValue) },
            remotePreset: kmp.remotePreset.flatMap { AntigravityData.AgentPermissionPreset(rawValue: $0.rawValue) },
            localSyncedFromHost: kmp.localSyncedFromHost,
            remoteSyncedFromHost: kmp.remoteSyncedFromHost,
            hostInstanceId: kmp.hostInstanceId,
            hostName: kmp.hostName
        )
    }

    static func toSwiftSummary(_ kmp: AntigravityShared.CascadeSummary) -> AntigravityData.CascadeSummary {
        let status = AntigravityData.CortexStepStatus(rawValue: Int(kmp.status.rawValue)) ?? .unspecified
        let updatedDate = kmp.updatedAtEpochMs > 0
            ? Date(timeIntervalSince1970: Double(kmp.updatedAtEpochMs) / 1000.0)
            : Date(timeIntervalSince1970: 0)
        let lastViewed = kmp.lastUserViewTimeEpochMs.map {
            Date(timeIntervalSince1970: Double($0.int64Value) / 1000.0)
        }
        return AntigravityData.CascadeSummary(
            cascadeId: native(kmp.cascadeId),
            title: native(kmp.title),
            projectSlug: native(kmp.projectSlug),
            workspaceUri: native(kmp.workspaceUri),
            branchName: native(kmp.branchName),
            status: status,
            stepCount: Int(kmp.stepCount),
            currentStepIndex: Int(kmp.currentStepIndex),
            totalSteps: Int(kmp.totalSteps),
            updatedAt: updatedDate,
            statusSubtitle: native(kmp.statusSubtitle),
            isPinned: kmp.isPinned,
            isArchived: kmp.isArchived,
            isUnread: kmp.isUnread,
            modelLabel: native(kmp.modelLabel),
            pendingInteractionTitle: native(kmp.pendingInteractionTitle),
            lastMessagePreview: native(kmp.lastMessagePreview),
            totalAdditions: Int(kmp.totalAdditions),
            totalDeletions: Int(kmp.totalDeletions),
            isCloud: kmp.isCloud,
            cloudProjectId: native(kmp.cloudProjectId),
            localProjectId: native(kmp.localProjectId),
            originInstanceUuid: native(kmp.originInstanceUuid),
            originHostName: native(kmp.originHostName),
            lastUserViewTime: lastViewed,
            permissionPreset: kmp.permissionPreset.flatMap {
                AntigravityData.AgentPermissionPreset(rawValue: $0.rawValue)
            },
            hasResolvedTitle: kmp.hasResolvedTitle,
            trajectoryId: native(kmp.trajectoryId),
            pendingWaitingSteps: kmp.pendingWaitingSteps.map(toSwiftStep),
            blockedSubagentCount: Int(kmp.blockedSubagentCount),
            notFullyIdle: kmp.notFullyIdle,
            hasActivity: kmp.hasActivity,
            hasRunningSubagents: kmp.hasRunningSubagents,
            backgroundTaskCount: Int(kmp.backgroundTaskCount),
            hasAuthoritativeAnnotations: kmp.hasAuthoritativeAnnotations,
            hasExplicitStatus: kmp.hasExplicitStatus,
            hasAuthoritativeActivityState: kmp.hasAuthoritativeActivityState,
            isMarkedAsUnread: kmp.isMarkedAsUnread
        )
    }

    static func toSwiftHandshake(
        _ kmp: AntigravityShared.BackendHandshakeResult
    ) -> AntigravityData.BackendHandshakeResult {
        AntigravityData.BackendHandshakeResult(
            latencyMs: Int(kmp.latencyMs),
            workspaces: kmp.workspaces.map(toSwiftWorkspace),
            summaries: kmp.summaries.map(toSwiftSummary),
            cloudProjects: kmp.cloudProjects.map(toSwiftProject),
            serverVersion: kmp.serverVersion,
            resolvedHostname: kmp.resolvedHostname,
            resolvedInstanceUuid: kmp.resolvedInstanceUuid,
            resolvedAuthUser: kmp.resolvedAuthUser,
            resolvedRelayApiKey: kmp.resolvedRelayApiKey,
            availableRelayInstances: kmp.availableRelayInstances.map(toSwiftRelayInstance),
            isSelectedHostOnline: kmp.isSelectedHostOnline,
            isCloudReachable: kmp.isCloudReachable,
            succeededInstanceUuids: Array(kmp.succeededInstanceUuids).sorted(),
            initialSyncCompleted: kmp.initialSyncCompleted,
            hasMoreCloudPages: kmp.hasMoreCloudPages,
            authoritativeSummaryInstanceUuids: kmp.authoritativeSummaryInstanceUuids.map { Array($0).sorted() },
            cloudSummariesSucceeded: kmp.cloudSummariesSucceeded?.boolValue,
            authoritativeWorkspaceInstanceUuids: kmp.authoritativeWorkspaceInstanceUuids.map { Array($0).sorted() },
            controlPlaneRttMs: kmp.controlPlaneRttMs?.intValue,
            targetLatencyMs: kmp.targetLatencyMs?.intValue,
            handshakeTotalMs: Int(kmp.handshakeTotalMs),
            targetVerified: kmp.targetVerified,
            targetVerificationSource: kmp.targetVerificationSource,
            targetEvidenceAgeMs: kmp.targetEvidenceAgeMs.map { Int($0.int64Value) },
            handshakeTraceSummary: kmp.handshakeTraceSummary
        )
    }

    static func toSwiftProbeResult(
        _ kmp: AntigravityShared.HostReachabilityProbeResult
    ) -> AntigravityData.HostReachabilityProbeResult {
        AntigravityData.HostReachabilityProbeResult(
            latencyMs: Int(kmp.latencyMs),
            availableRelayInstances: kmp.availableRelayInstances.map(toSwiftRelayInstance),
            activeRelayInstance: kmp.activeRelayInstance.map(toSwiftRelayInstance),
            relayTopologyChanged: kmp.relayTopologyChanged,
            relayMetadataChanged: kmp.relayMetadataChanged,
            isSelectedHostOnline: kmp.isSelectedHostOnline,
            isCloudReachable: kmp.isCloudReachable,
            controlPlaneRttMs: kmp.controlPlaneRttMs?.intValue,
            targetLatencyMs: kmp.targetLatencyMs?.intValue,
            targetVerified: kmp.targetVerified,
            targetVerificationSource: kmp.targetVerificationSource,
            targetEvidenceAgeMs: kmp.targetEvidenceAgeMs.map { Int($0.int64Value) }
        )
    }

    static func toSwiftFederatedSync(
        _ kmp: AntigravityShared.FederatedWorkspaceSyncResult
    ) -> AntigravityData.KmpFederatedSyncResult {
        AntigravityData.KmpFederatedSyncResult(
            workspaces: kmp.workspaces.map(toSwiftWorkspace),
            summaries: kmp.summaries.map(toSwiftSummary),
            cloudProjects: kmp.cloudProjects.map(toSwiftProject),
            cloudWarmingUp: kmp.cloudWarmingUp,
            availableRelayInstances: kmp.availableRelayInstances.map(toSwiftRelayInstance),
            succeededInstanceUuids: kmp.succeededInstanceUuids,
            cloudSucceeded: kmp.cloudSucceeded,
            latencyMs: Int(kmp.latencyMs),
            hasMoreCloudPages: kmp.hasMoreCloudPages,
            authoritativeSummaryInstanceUuids: kmp.authoritativeSummaryInstanceUuids,
            authoritativeWorkspaceInstanceUuids: kmp.authoritativeWorkspaceInstanceUuids,
            backgroundSyncInstanceUuids: kmp.backgroundSyncInstanceUuids,
            cloudSyncsInBackground: kmp.cloudSyncsInBackground
        )
    }

    // MARK: - CascadeStep & RequestedInteraction (KMP -> Swift)

    static func toSwiftStep(_ kmp: AntigravityShared.CascadeStep) -> AntigravityData.CascadeStep {
        let stepType = AntigravityData.CortexStepType(rawValue: Int(kmp.type.rawValue)) ?? .unspecified
        let stepStatus = AntigravityData.CortexStepStatus(rawValue: Int(kmp.status.rawValue)) ?? .unspecified
        let createdDate = kmp.createdAtEpochMs > 0
            ? Date(timeIntervalSince1970: Double(kmp.createdAtEpochMs) / 1000.0)
            : Date(timeIntervalSince1970: 0)

        let planner = kmp.plannerResponse.map { pr in
            AntigravityData.PlannerResponsePayload(
                response: native(pr.response),
                thinking: native(pr.thinking),
                thinkingDurationSeconds: pr.thinkingDurationSeconds?.doubleValue,
                messageId: native(pr.messageId),
                referencedFiles: nativeArray(pr.referencedFiles)
            )
        }

        let taskBoundary = kmp.taskBoundary.map { tb in
            let items = tb.checklist.map { item -> AntigravityData.TaskChecklistItem in
                let raw = KmpBridgeHelpers.shared.taskChecklistStatusRaw(status: item.status)
                let st = AntigravityData.TaskChecklistStatus(rawValue: raw) ?? .pending
                return AntigravityData.TaskChecklistItem(
                    id: native(item.id),
                    title: native(item.title),
                    status: st,
                    trailingBadge: native(item.trailingBadge)
                )
            }
            return AntigravityData.TaskBoundaryPayload(
                taskName: native(tb.taskName),
                taskStatus: native(tb.taskStatus),
                taskSummary: native(tb.taskSummary),
                completedCount: Int(tb.completedCount),
                totalCount: Int(tb.totalCount),
                elapsedLabel: native(tb.elapsedLabel),
                checklist: items
            )
        }

        let runCommand = kmp.runCommand.map { rc in
            AntigravityData.RunCommandPayload(
                commandId: native(rc.commandId),
                commandLine: native(rc.commandLine),
                proposedCommandLine: native(rc.proposedCommandLine),
                cwd: native(rc.cwd),
                exitCode: rc.exitCode.map { Int($0.int32Value) },
                outputPreview: native(rc.outputPreview),
                durationMs: rc.durationMs.map { Int($0.int32Value) },
                summary: native(rc.summary)
            )
        }

        let codeAction = kmp.codeAction.map { ca in
            AntigravityData.CodeActionPayload(
                targetFileUri: native(ca.targetFileUri),
                description: native(ca.description_),
                additions: Int(ca.additions),
                deletions: Int(ca.deletions),
                isArtifactFile: ca.isArtifactFile,
                startLine: ca.startLine.map { Int($0.int32Value) },
                endLine: ca.endLine.map { Int($0.int32Value) },
                diffPreviewLines: nativeArray(ca.diffPreviewLines),
                fileContent: native(ca.fileContent),
                isUserFacingArtifact: ca.isUserFacingArtifact?.boolValue
            )
        }

        let viewFile = kmp.viewFile.map { vf in
            AntigravityData.ViewFilePayload(
                fileUri: native(vf.fileUri),
                startLine: Int(vf.startLine),
                endLine: Int(vf.endLine),
                totalLines: Int(vf.totalLines),
                fileContent: native(vf.fileContent)
            )
        }

        let search = kmp.search.map { sc in
            AntigravityData.SearchPayload(
                query: native(sc.query),
                scopeDirectory: native(sc.scopeDirectory),
                matchCount: Int(sc.matchCount)
            )
        }

        let errorMessage = kmp.errorMessage.map { err in
            AntigravityData.ErrorMessagePayload(
                message: native(err.message),
                detail: native(err.detail),
                errorCode: native(err.errorCode)
            )
        }

        let requestedInteraction = kmp.requestedInteraction.map(toSwiftRequestedInteraction)
        let recordedMode: AntigravityData.CascadeExecutionMode? = kmp.recordedExecutionMode.map {
            KmpBridgeHelpers.shared.isPlanningMode(mode: $0) ? .planning : .fast
        }

        let subagent = kmp.subagent.map { sub in
            AntigravityData.SubagentPayload(
                subagentId: sub.subagentId,
                role: sub.role,
                typeName: sub.typeName,
                modelLabel: sub.modelLabel,
                status: AntigravityData.CortexStepStatus(rawValue: Int(sub.status.rawValue)) ?? .inProgress,
                summary: sub.summary,
                waitingApprovalTitle: sub.waitingApprovalTitle
            )
        }

        let dynamicWorkflow = kmp.dynamicWorkflow.map { wf in
            AntigravityData.DynamicWorkflowPayload(
                workflowId: wf.workflowId,
                description: wf.description_,
                pythonScript: wf.pythonScript,
                currentPhase: wf.currentPhase,
                completedAgents: Int(wf.completedAgents),
                totalAgents: Int(wf.totalAgents),
                phases: wf.phases.map { p in
                    AntigravityData.WorkflowPhaseItem(id: p.id, name: p.name, isCompleted: p.isCompleted)
                }
            )
        }

        let swarmBoard = kmp.swarmBoard.map { sw in
            convertSwarmBoard(sw, fallbackStatus: stepStatus)
        }

        let mcpToolCall = kmp.mcpToolCall.map { mcp in
            AntigravityData.McpToolCallPayload(
                serverName: mcp.serverName,
                toolName: mcp.toolName,
                pluginName: mcp.pluginName,
                argumentsPreview: mcp.argumentsPreview,
                resultPreview: mcp.resultPreview,
                isError: mcp.isError
            )
        }

        let stepPlan = kmp.stepPlan.map { plan in
            AntigravityData.StepPlanPayload(
                steps: plan.steps.map { item in
                    let raw = KmpBridgeHelpers.shared.stepPlanStatusRaw(status: item.status)
                    return AntigravityData.StepPlanItem(
                        title: item.title,
                        status: AntigravityData.StepPlanStatus.fromWireValue(raw)
                    )
                }
            )
        }

        return AntigravityData.CascadeStep(
            cascadeId: native(kmp.cascadeId),
            stepIndex: Int(kmp.stepIndex),
            type: stepType,
            status: stepStatus,
            createdAt: createdDate,
            userInput: native(kmp.userInput),
            userInputItems: kmp.userInputItems.map { item in
                let kind = item.scopeKind.map {
                    AntigravityData.ContextScopeKind.fromWireName(
                        KmpBridgeHelpers.shared.contextScopeKindName(kind: $0)
                    )
                }
                return AntigravityData.UserInputItem(
                    text: native(item.text),
                    scopeKind: kind,
                    label: native(item.label),
                    targetUri: native(item.targetUri),
                    secondaryLabel: native(item.secondaryLabel)
                )
            },
            attachedMentions: nativeArray(kmp.attachedMentions),
            attachedMedia: kmp.attachedMedia.map { m in
                AntigravityData.StepMediaAttachment(
                    id: native(m.id),
                    label: native(m.label),
                    mimeType: native(m.mimeType),
                    inlineBase64Data: native(m.inlineBase64Data),
                    thumbnailBase64Data: native(m.thumbnailBase64Data),
                    uri: native(m.uri)
                )
            },
            isQueuedInOutbox: kmp.isQueuedInOutbox,
            deliveryStrategy: AntigravityData.MessageDeliveryStrategy.fromRawOrWire(native(kmp.deliveryStrategy.protoWireName)),
            plannerResponse: planner,
            taskBoundary: taskBoundary,
            runCommand: runCommand,
            codeAction: codeAction,
            viewFile: viewFile,
            search: search,
            errorMessage: errorMessage,
            errorIsBenign: kmp.errorIsBenign,
            executionId: native(kmp.executionId),
            completedAt: kmp.completedAtEpochMs > 0 ? Date(timeIntervalSince1970: Double(kmp.completedAtEpochMs) / 1000) : nil,
            movedToBackgroundAt: kmp.movedToBackgroundAtEpochMs > 0 ? Date(timeIntervalSince1970: Double(kmp.movedToBackgroundAtEpochMs) / 1000) : nil,
            toolSummary: native(kmp.toolSummary),
            toolAction: native(kmp.toolAction),
            requestedInteraction: requestedInteraction,
            recordedExecutionMode: recordedMode,
            recordedModelId: native(kmp.recordedModelId),
            subagent: subagent,
            dynamicWorkflow: dynamicWorkflow,
            swarmBoard: swarmBoard,
            mcpToolCall: mcpToolCall,
            rawTypeName: native(kmp.rawTypeName),
            fallbackSummary: native(kmp.fallbackSummary),
            sourceTrajectoryId: native(kmp.sourceTrajectoryId),
            sourceStepIndex: kmp.sourceStepIndex.map { Int($0.int32Value) },
            sourceCascadeId: native(kmp.sourceCascadeId),
            subagentRole: native(kmp.subagentRole),
            subagentTypeName: native(kmp.subagentTypeName),
            focusUpdate: native(kmp.focusUpdate),
            stepPlan: stepPlan,
            clientMessageId: native(kmp.clientMessageId),
            serverMessageId: native(kmp.serverMessageId),
            localDisplayId: native(kmp.localDisplayId),
            isOptimisticLocal: kmp.isOptimisticLocal
        )
    }

    static func toSwiftResolvedEmbedResource(
        _ kmp: AntigravityShared.ResolvedEmbedResource
    ) -> AntigravityData.ResolvedEmbedResource {
        let sourceName = KmpBridgeHelpers.shared.embedResourceSourceName(source: kmp.source)
        let source: AntigravityData.EmbedResourceSource = {
            switch sourceName {
            case "TRAJECTORY_STEP": return .trajectoryStep
            case "ARTIFACT_SNAPSHOT": return .artifactSnapshot
            case "DIRECT_NETWORK": return .directNetwork
            case "INLINE_DATA_URI": return .inlineDataURI
            default: return .remoteHost
            }
        }()
        // Avoid expensive Base64 round-trips for large text/code files that already carry decoded `textContent`.
        let binaryData: Data? = if kmp.textContent != nil, !kmp.isImage, !kmp.isVideo, !kmp.isAudio, !kmp.isPdf, !kmp.isDocument {
            nil
        } else {
            KmpBridgeHelpers.shared
                .encodeBytesToBase64(bytes: kmp.binaryData)
                .flatMap { Data(base64Encoded: $0) }
        }
        return AntigravityData.ResolvedEmbedResource(
            uri: kmp.uri,
            normalizedPath: kmp.normalizedPath,
            mimeType: kmp.mimeType,
            textContent: kmp.textContent,
            binaryData: binaryData,
            source: source,
            isTruncated: kmp.isTruncated,
            nextByteOffset: kmp.nextByteOffset?.int64Value
        )
    }

    static func toSwiftRequestedInteraction(
        _ kmp: AntigravityShared.RequestedInteraction
    ) -> AntigravityData.RequestedInteraction {
        let kind = AntigravityData.RequestedInteraction.MemberKind(rawValue: kmp.kind.wireKey) ?? .approvalInteraction
        return AntigravityData.RequestedInteraction(
            kind: kind,
            permission: kmp.permission.map { p in
                AntigravityData.PermissionInteractionSpec(
                    action: p.action,
                    target: p.target,
                    suggestedPersistPattern: p.suggestedPersistPattern,
                    persistSuggestionType: AntigravityData.PersistSuggestionType(rawValue: Int(p.persistSuggestionType.rawValue)) ?? .suggested,
                    reason: p.reason,
                    pluginName: p.pluginName,
                    toolIconName: p.toolIconName,
                    actionDescription: p.actionDescription,
                    shellName: p.shellName
                )
            },
            filePermission: kmp.filePermission.map { fp in
                AntigravityData.FilePermissionInteractionSpec(
                    absolutePathUri: fp.absolutePathUri,
                    isDirectory: fp.isDirectory,
                    blockReason: fp.blockReason
                )
            },
            runCommand: kmp.runCommand.map { rc in
                AntigravityData.RunCommandInteractionSpec(
                    proposedCommandLine: rc.proposedCommandLine,
                    cwd: rc.cwd,
                    isDaemon: rc.isDaemon
                )
            },
            askQuestion: kmp.askQuestion.map { qa in
                AntigravityData.AskQuestionInteractionSpec(
                    question: qa.question,
                    options: qa.options,
                    isMultiSelect: qa.isMultiSelect,
                    optionIdByLabel: qa.optionIdByLabel,
                    questionCount: Int(qa.questionCount)
                )
            },
            executeUrl: kmp.executeUrl.map { eu in
                AntigravityData.ExecuteUrlInteractionSpec(url: eu.url, domain: eu.domain, isRedirect: eu.isRedirect)
            },
            downloadUrl: kmp.downloadUrl.map { du in
                AntigravityData.DownloadUrlInteractionSpec(
                    url: du.url,
                    origin: du.origin,
                    fileName: du.fileName,
                    mimeType: du.mimeType,
                    destinationFolder: du.destinationFolder
                )
            },
            browserUpload: kmp.browserUpload.map { bu in
                AntigravityData.BrowserUploadInteractionSpec(origin: bu.origin, fileNames: bu.fileNames)
            },
            workflowScript: kmp.workflowScript.map { ws in
                AntigravityData.WorkflowScriptInteractionSpec(
                    title: ws.title,
                    pythonScript: ws.pythonScript,
                    phaseNames: ws.phaseNames
                )
            },
            mcpServerName: kmp.mcpServerName,
            mcpToolName: kmp.mcpToolName,
            pluginName: kmp.pluginName,
            rawMemberKey: kmp.rawMemberKey,
            rawSummary: kmp.rawSummary,
            isUnrecognizedWireMember: kmp.isUnrecognizedWireMember,
            rawWireFieldNumber: kmp.rawWireFieldNumber.map { Int($0.int32Value) }
        )
    }

    static func toSwiftInteractionPayload(
        _ kmp: AntigravityShared.CascadeUserInteractionPayload
    ) -> AntigravityData.CascadeUserInteractionPayload {
        let kind = AntigravityData.RequestedInteraction.MemberKind(rawValue: kmp.kind.wireKey) ?? .approvalInteraction
        return AntigravityData.CascadeUserInteractionPayload(
            cascadeId: kmp.cascadeId,
            stepIndex: Int(kmp.stepIndex),
            kind: kind,
            workspaceUri: kmp.workspaceUri,
            runCommand: kmp.runCommand.map { rc in
                AntigravityData.CascadeUserInteractionPayload.RunCommandAnswer(
                    confirm: rc.confirm,
                    proposedCommandLine: rc.proposedCommandLine,
                    submittedCommandLine: rc.submittedCommandLine,
                    faceIdVerified: rc.biometricVerified
                )
            },
            permission: kmp.permission.map { p in
                AntigravityData.CascadeUserInteractionPayload.PermissionAnswer(
                    allow: p.allow,
                    grantPatterns: p.grantPatterns,
                    scope: p.scope
                )
            },
            filePermission: kmp.filePermission.map { fp in
                AntigravityData.CascadeUserInteractionPayload.FilePermissionAnswer(
                    allow: fp.allow,
                    scope: fp.scope,
                    absolutePathUri: fp.absolutePathUri
                )
            },
            askQuestion: kmp.askQuestion.map { qa in
                AntigravityData.CascadeUserInteractionPayload.AskQuestionAnswer(
                    selectedOptions: qa.selectedOptions,
                    customResponse: qa.customResponse
                )
            },
            genericConfirm: kmp.genericConfirm?.boolValue,
            approvalScope: kmp.approvalScope,
            rawMemberKey: kmp.rawMemberKey,
            trajectoryId: kmp.trajectoryId
        )
    }

    // MARK: - Swift -> KMP Converters

    static func toKmpHostScope(_ scope: AntigravityData.AgentsHostFilterScope) -> AntigravityShared.AgentsHostFilterScope {
        switch scope {
        case .allHosts:
            return KmpBridgeHelpers.shared.scopeAllHosts()
        case .antigravityCloud:
            return KmpBridgeHelpers.shared.scopeAntigravityCloud()
        case .localHost(let id, let name):
            return KmpBridgeHelpers.shared.scopeLocalHost(id: id, name: name)
        }
    }

    static func toKmpAttachment(_ chip: AntigravityData.ComposerAttachmentChip) -> AntigravityShared.ComposerAttachmentChip {
        let kindName: String
        switch chip.kind {
        case .fileMention, .genericFile, .archiveZip: kindName = "FILE_MENTION"
        case .folder: kindName = "FOLDER"
        case .conversationMention: kindName = "CONVERSATION_MENTION"
        case .ruleMention: kindName = "RULE_MENTION"
        case .pluginMention: kindName = "PLUGIN_MENTION"
        case .imageScreenshot: kindName = "IMAGE_SCREENSHOT"
        case .terminalLog: kindName = "TERMINAL_LOG"
        case .skill: kindName = "SKILL"
        case .action: kindName = "WORKFLOW"
        case .audioRecording: kindName = "AUDIO_CLIP"
        case .pdfDocument: kindName = "PDF_DOCUMENT"
        case .videoClip: kindName = "VIDEO_CLIP"
        case .codeQuote: kindName = "DIFF_QUOTE"
        case .pastedText: kindName = "PASTED_TEXT"
        }
        return KmpBridgeHelpers.shared.makeAttachmentChip(
            id: chip.id,
            kindName: kindName,
            label: chip.label,
            targetUri: chip.targetUri,
            mimeType: chip.mimeType,
            inlinePayload: chip.inlineBase64Data
        )
    }

    static func toKmpDraftPart(_ part: AntigravityData.ComposerDraftPart) -> AntigravityShared.ComposerDraftPart {
        switch part {
        case .text(let value):
            return KmpBridgeHelpers.shared.makeDraftTextPart(value: value)
        case .name(let ref):
            let kindName: String
            switch ref.kind {
            case .slashCommand: kindName = "SLASH_COMMAND"
            case .skill: kindName = "SKILL"
            case .file: kindName = "FILE"
            case .folder: kindName = "FOLDER"
            case .rule: kindName = "RULE"
            case .conversation: kindName = "CONVERSATION"
            case .plugin: kindName = "PLUGIN"
            case .mcp: kindName = "MCP"
            case .repository: kindName = "REPOSITORY"
            case .googleDrive: kindName = "GOOGLE_DRIVE"
            case .browser: kindName = "BROWSER"
            case .terminal: kindName = "TERMINAL"
            case .console: kindName = "CONSOLE"
            case .link: kindName = "LINK"
            case .knowledge: kindName = "KNOWLEDGE"
            case .activity: kindName = "ACTIVITY"
            case .dynamicContext: kindName = "DYNAMIC_CONTEXT"
            case .code: kindName = "CODE"
            case .quote: kindName = "QUOTE"
            case .mention: kindName = "MENTION"
            }
            let scopeName: String? = ref.scopeKind.map { scope in
                switch scope {
                case .file: return "FILE"
                case .directory: return "DIRECTORY"
                case .repository: return "REPOSITORY"
                case .codeContext: return "CODE_CONTEXT"
                case .terminal: return "TERMINAL"
                case .conversation: return "CONVERSATION"
                case .browserPage: return "BROWSER_PAGE"
                case .consoleLog: return "CONSOLE_LOG"
                case .rule: return "RULE"
                case .quote: return "QUOTE"
                case .googleDrive: return "GOOGLE_DRIVE"
                case .link: return "LINK"
                case .knowledge: return "KNOWLEDGE"
                case .plugin: return "PLUGIN"
                case .mcpPrompt: return "MCP_PROMPT"
                case .mcpResource: return "MCP_RESOURCE"
                case .mcpApp: return "MCP_APP"
                case .userActivity: return "USER_ACTIVITY"
                case .slashCommand: return "SLASH_COMMAND"
                case .skill: return "SKILL"
                case .dynamicContext: return "DYNAMIC_CONTEXT"
                default: return "UNKNOWN"
                }
            }
            return KmpBridgeHelpers.shared.makeDraftNamePart(
                kindName: kindName,
                label: ref.label,
                address: ref.address,
                scopeKindName: scopeName
            )
        }
    }

    static func toSwiftAttachment(_ chip: AntigravityShared.ComposerAttachmentChip) -> AntigravityData.ComposerAttachmentChip {
        let kindName = KmpBridgeHelpers.shared.attachmentKindName(kind: chip.kind).uppercased()
        let kind: AntigravityData.ComposerAttachmentChip.Kind
        switch kindName {
        case "FILE_MENTION": kind = .fileMention
        case "FOLDER": kind = .folder
        case "CONVERSATION_MENTION": kind = .conversationMention
        case "RULE_MENTION": kind = .ruleMention
        case "PLUGIN_MENTION": kind = .pluginMention
        case "IMAGE_SCREENSHOT": kind = .imageScreenshot
        case "TERMINAL_LOG": kind = .terminalLog
        case "SKILL": kind = .skill
        case "WORKFLOW": kind = .action
        case "AUDIO_CLIP": kind = .audioRecording
        case "PDF_DOCUMENT": kind = .pdfDocument
        case "VIDEO_CLIP": kind = .videoClip
        case "DIFF_QUOTE": kind = .codeQuote
        case "PASTED_TEXT": kind = .pastedText
        default: kind = .fileMention
        }
        return AntigravityData.ComposerAttachmentChip(
            id: chip.id,
            kind: kind,
            label: chip.label,
            targetUri: chip.targetUri ?? chip.label,
            mimeType: chip.mimeType,
            inlineBase64Data: chip.inlinePayload
        )
    }

    static func toSwiftPendingAgentMessage(
        _ kmp: AntigravityShared.PendingAgentMessage
    ) -> AntigravityData.PendingAgentMessage {
        let createdDate = kmp.createdAtEpochMs > 0
            ? Date(timeIntervalSince1970: Double(kmp.createdAtEpochMs) / 1000.0)
            : Date(timeIntervalSince1970: 0)
        return AntigravityData.PendingAgentMessage(
            id: native(kmp.id),
            cascadeId: native(kmp.cascadeId),
            text: native(kmp.text),
            attachments: kmp.attachments.map(toSwiftAttachment),
            deliveryStrategy: AntigravityData.MessageDeliveryStrategy.fromRawOrWire(
                native(kmp.deliveryStrategy.protoWireName)
            ),
            clientMessageId: native(kmp.clientMessageId),
            createdAt: createdDate,
            step: kmp.step.map(toSwiftStep)
        )
    }

    static func toSwiftFailedSend(_ req: AntigravityShared.FailedSendRequest) -> AntigravityData.PersistedFailedSendRecord {
        AntigravityData.PersistedFailedSendRecord(
            cascadeId: req.cascadeId,
            stepIndex: Int(req.stepIndex),
            message: req.message,
            attachments: req.attachments.map(toSwiftAttachment),
            deliveryStrategy: AntigravityData.MessageDeliveryStrategy.fromRawOrWire(req.deliveryStrategy.protoWireName),
            errorMessage: req.errorMessage,
            attemptCount: Int(req.attemptCount),
            failedAt: req.failedAtEpochMs > 0
                ? Date(timeIntervalSince1970: Double(req.failedAtEpochMs) / 1000.0)
                : Date(),
            clientMessageId: req.clientMessageId,
            deliveryStateCode: req.deliveryStateCode,
            baselineMaxStepIndex: req.baselineMaxStepIndex?.intValue
        )
    }

    static func toSwiftOutboxRetry(_ status: AntigravityShared.OutboxRetryStatus) -> AntigravityData.KmpOutboxRetryInfo {
        AntigravityData.KmpOutboxRetryInfo(
            cascadeId: status.cascadeId,
            stepIndex: Int(status.stepIndex),
            attemptCount: Int(status.attemptCount),
            maxAttempts: Int(status.maxAttempts),
            nextRetryAt: status.nextRetryAtEpochMs > 0
                ? Date(timeIntervalSince1970: Double(status.nextRetryAtEpochMs) / 1000.0)
                : nil,
            isRetryingNow: status.isRetryingNow,
            lastErrorMessage: status.lastErrorMessage
        )
    }

    static func toKmpDecision(_ decision: AntigravityData.InteractionDecision) -> AntigravityShared.InteractionDecision {
        switch decision {
        case .allowOnce:
            return KmpBridgeHelpers.shared.decisionAllowOnce()
        case .allowWithFaceID:
            return KmpBridgeHelpers.shared.decisionAllowWithBiometric()
        case .alwaysAllowInTurn:
            return KmpBridgeHelpers.shared.decisionAlwaysAllowInTurn()
        case .allowInConversation:
            return KmpBridgeHelpers.shared.decisionAllowInConversation()
        case .alwaysAllow:
            return KmpBridgeHelpers.shared.decisionAlwaysAllow()
        case .allowWithModifiedCommand(let cmd):
            return KmpBridgeHelpers.shared.decisionAllowWithModifiedCommand(commandLine: cmd)
        case .answerQuestion(let options, let writeIn):
            return KmpBridgeHelpers.shared.decisionAnswerQuestion(
                selectedOptions: options,
                customWriteIn: writeIn
            )
        case .reject:
            return KmpBridgeHelpers.shared.decisionReject()
        }
    }

    static func toKmpStepForInteraction(_ step: AntigravityData.CascadeStep) -> AntigravityShared.CascadeStep {
        let req = step.effectiveRequestedInteraction
        return KmpBridgeHelpers.shared.makeCascadeStepForInteraction(
            cascadeId: step.cascadeId,
            stepIndex: Int32(step.stepIndex),
            stepTypeRaw: Int32(step.type.rawValue),
            stepStatusRaw: Int32(step.status.rawValue),
            runCommandId: step.runCommand?.commandId,
            runCommandLine: step.runCommand?.commandLine,
            runCommandProposed: req?.runCommand?.proposedCommandLine ?? step.runCommand?.proposedCommandLine,
            runCommandCwd: req?.runCommand?.cwd ?? step.runCommand?.cwd,
            interactionKindWireKey: req?.kind.rawValue,
            interactionRawMemberKey: req?.rawMemberKey,
            permAction: req?.permission?.action,
            permTarget: req?.permission?.target,
            permSuggestedPattern: req?.permission?.suggestedPersistPattern,
            permPersistTypeRaw: Int32(req?.permission?.persistSuggestionType.rawValue ?? 1),
            permReason: req?.permission?.reason,
            permPluginName: req?.permission?.pluginName ?? req?.pluginName,
            filePermUri: req?.filePermission?.absolutePathUri,
            filePermIsDirectory: req?.filePermission?.isDirectory ?? false,
            filePermBlockReason: req?.filePermission?.blockReason,
            askQuestionText: req?.askQuestion?.question,
            askQuestionOptions: req?.askQuestion?.options ?? [],
            askQuestionMultiSelect: req?.askQuestion?.isMultiSelect ?? false,
            executeUrl: req?.executeUrl?.url,
            executeUrlDomain: req?.executeUrl?.domain,
            executeUrlIsRedirect: req?.executeUrl?.isRedirect ?? false,
            downloadUrl: req?.downloadUrl?.url,
            downloadOrigin: req?.downloadUrl?.origin,
            downloadFileName: req?.downloadUrl?.fileName,
            downloadMimeType: req?.downloadUrl?.mimeType,
            downloadDestFolder: req?.downloadUrl?.destinationFolder,
            browserUploadOrigin: req?.browserUpload?.origin,
            browserUploadFiles: req?.browserUpload?.fileNames ?? [],
            workflowTitle: req?.workflowScript?.title,
            workflowScript: req?.workflowScript?.pythonScript,
            workflowPhases: req?.workflowScript?.phaseNames ?? [],
            mcpServerName: req?.mcpServerName,
            mcpToolName: req?.mcpToolName,
            sourceTrajectoryId: step.sourceTrajectoryId,
            sourceStepIndex: step.sourceStepIndex.map { KotlinInt(value: Int32($0)) },
            permActionDescription: req?.permission?.actionDescription,
            permShellName: req?.permission?.shellName,
            sourceCascadeId: step.sourceCascadeId,
            subagentRole: step.subagentRole,
            subagentTypeName: step.subagentTypeName,
            askQuestionOptionIdByLabel: req?.askQuestion?.optionIdByLabel ?? [:],
            mcpCallServerName: step.mcpToolCall?.serverName,
            mcpCallToolName: step.mcpToolCall?.toolName,
            mcpArgumentsPreview: step.mcpToolCall?.argumentsPreview,
            interactionRawSummary: step.requestedInteraction?.rawSummary
        )
    }

    // MARK: - GitHub Pull Request Info

    static func toKmpPullRequest(
        _ swift: AntigravityData.GitHubPullRequestInfo
    ) -> AntigravityShared.GitHubPullRequestInfo {
        KmpBridgeHelpers.shared.makeGitHubPullRequestInfo(
            ownerRepo: swift.ownerRepo,
            number: Int32(swift.number),
            title: swift.title,
            url: swift.url,
            state: swift.state.rawValue.uppercased(),
            checksStatus: swift.checksSummary,
            additions: Int32(swift.additions),
            deletions: Int32(swift.deletions)
        )
    }

    static func toSwiftPullRequest(
        _ kmp: AntigravityShared.GitHubPullRequestInfo
    ) -> AntigravityData.GitHubPullRequestInfo {
        AntigravityData.GitHubPullRequestInfo(
            ownerRepo: kmp.resolvedOwnerRepo,
            number: Int(kmp.number),
            title: kmp.title,
            state: AntigravityData.GitHubPullRequestInfo.PRState.normalized(rawState: kmp.normalizedState),
            checksSummary: kmp.checksStatus,
            url: kmp.url,
            additions: Int(kmp.additions),
            deletions: Int(kmp.deletions)
        )
    }

    static func toKmpDistributionChannel(
        _ swift: AntigravityData.AppDistributionChannel
    ) -> AntigravityShared.AppDistributionChannel {
        switch swift {
        case .iosAppStore: return .iosAppStore
        case .iosTestFlight: return .iosTestflight
        case .iosDevOrSideload: return .iosDevOrSideload
        case .androidGooglePlay: return .androidGooglePlay
        case .androidGitHubApk: return .androidGithubApk
        }
    }

    static func toSwiftAppUpdateCheckResult(
        _ kmp: AntigravityShared.AppUpdateCheckResult
    ) -> AntigravityData.AppUpdateCheckResult {
        let status: AntigravityData.AppUpdateStatus
        switch kmp.status {
        case .updateAvailable: status = .updateAvailable
        case .failed: status = .failed
        default: status = .upToDate
        }
        return AntigravityData.AppUpdateCheckResult(
            status: status,
            currentVersion: kmp.currentVersion,
            latestVersion: kmp.latestVersion,
            releaseName: kmp.releaseName,
            releaseDate: kmp.releaseDate,
            releaseNotes: kmp.releaseNotes,
            releaseHighlights: kmp.releaseHighlights,
            releasePageURL: kmp.releasePageUrl,
            downloadURL: kmp.downloadUrl,
            sourceLabel: kmp.sourceLabel,
            errorMessage: kmp.errorMessage
        )
    }

    // MARK: - Customizations Catalog

    static func toSwiftCustomizationsCatalog(
        _ kmp: AntigravityShared.CustomizationsCatalog
    ) -> AntigravityData.CustomizationsCatalog {
        let skills = kmp.skills.map { item in
            AntigravityData.SkillSummary(
                name: item.name,
                description: item.description_,
                scope: item.scope,
                isEnabled: item.isEnabled,
                path: item.path,
                disableSlashCommand: item.disableSlashCommand
            )
        }
        let rules = kmp.rules.map { item in
            AntigravityData.RuleSummary(
                name: item.name,
                scope: item.scope,
                preview: item.preview,
                isActive: item.isActive
            )
        }
        let mcpServers = kmp.mcpServers.map { item in
            let state: AntigravityData.McpServerStatusItem.ConnectionState
            if item.errorMessage != nil && !item.errorMessage!.isEmpty {
                state = .error
            } else if item.isConnected {
                state = .connected
            } else {
                state = .stopped
            }
            return AntigravityData.McpServerStatusItem(
                name: item.name,
                transport: item.transport,
                state: state,
                toolCount: Int(item.toolCount),
                errorMessage: item.errorMessage,
                missingCommandHint: item.missingCommandHint,
                oauthConnected: item.oauthConnected
            )
        }
        let plugins = kmp.plugins.map { item in
            AntigravityData.PluginCatalogItem(
                id: item.id,
                name: item.name,
                provider: item.provider,
                description: item.summary,
                scope: item.scope,
                isInstalled: item.isInstalled,
                isEnabled: item.isEnabled,
                isFeaturedPartner: item.isFeaturedPartner,
                accountSignedIn: item.accountSignedIn,
                mcpStartupError: item.mcpStartupError,
                suggestedPrompts: item.suggestedPrompts,
                directoryName: item.directoryName,
                isBuiltIn: item.isBuiltIn,
                skillCount: Int(item.skillCount),
                ruleCount: Int(item.ruleCount),
                agentCount: Int(item.agentCount),
                mcpServerCount: Int(item.mcpServerCount),
                hasHooks: item.hasHooks,
                authRequired: item.authRequired,
                isAuthExpired: item.isAuthExpired,
                connectedAccount: item.connectedAccount,
                authorizeUri: item.authorizeUri
            )
        }
        let hooks = kmp.hooks.map { item in
            AntigravityData.LifecycleHookItem(
                id: item.id,
                eventName: item.event,
                matcher: item.matcher,
                command: item.command,
                timeoutSeconds: Int(item.timeoutSeconds),
                isValid: item.isEnabled
            )
        }
        return AntigravityData.CustomizationsCatalog(
            skills: skills,
            rules: rules,
            customAgents: kmp.customAgents,
            mcpServers: mcpServers,
            plugins: plugins,
            hooks: hooks,
            loadedTokensLabel: kmp.loadedTokensLabel,
            supportsPluginToggle: kmp.supportsPluginToggle,
            isCloudCatalog: kmp.isCloudCatalog,
            skillFailure: kmp.skillFailure.map(toSwiftListFailure)
        )
    }

    // MARK: - Model Catalog & Usage Quota (KMP -> Swift)

    static func toSwiftThinkingEffort(
        _ kmp: AntigravityShared.ThinkingEffortLevel
    ) -> AntigravityData.ThinkingEffortLevel {
        AntigravityData.CascadeModelConfig.parseEffortToken(kmp.cliValue) ?? .high
    }

    static func toSwiftModelConfig(
        _ kmp: AntigravityShared.CascadeModelConfig
    ) -> AntigravityData.CascadeModelConfig {
        let mode: AntigravityData.CascadeExecutionMode = KmpBridgeHelpers.shared.isPlanningMode(mode: kmp.mode)
            ? .planning
            : .fast
        let efforts = kmp.supportedEfforts.map(toSwiftThinkingEffort)
        var variantAliases: [String: Bool] = [:]
        for (k, v) in kmp.effortVariantAliases {
            variantAliases[k] = v.boolValue
        }
        return AntigravityData.CascadeModelConfig(
            modelId: kmp.modelId,
            displayName: kmp.displayName,
            subtitle: kmp.subtitle,
            hasThinkingBadge: kmp.supportsThinking,
            requiresUpgradeNote: kmp.requiresUpgradeNote,
            mode: mode,
            agentPersona: kmp.agentPersona,
            effort: toSwiftThinkingEffort(kmp.thinkingEffort),
            isModelAlias: kmp.isModelAlias,
            badgeTitle: kmp.badgeTag,
            isOrchestrator: kmp.isOrchestrator,
            plannerModelName: kmp.plannerModelName,
            executorModelName: kmp.executorModelName,
            supportedEfforts: efforts,
            isNewBadge: kmp.isNewBadge,
            effortVariantModelIds: kmp.effortVariantModelIds,
            effortVariantAliases: variantAliases,
            isDisabled: kmp.isDisabled,
            disabledReason: kmp.disabledReason,
            requiresPaidPlan: kmp.requiresPaidPlan
        )
    }

    static func toSwiftUsageQuota(
        _ kmp: AntigravityShared.ModelUsageQuota
    ) -> AntigravityData.ModelUsageQuota {
        let updatedDate = kmp.updatedAtEpochMs > 0
            ? Date(timeIntervalSince1970: Double(kmp.updatedAtEpochMs) / 1000.0)
            : Date()
        return AntigravityData.ModelUsageQuota(
            geminiWeeklyRemaining: kmp.geminiWeeklyRemaining,
            geminiFiveHourRemaining: kmp.geminiFiveHourRemaining,
            partnerWeeklyRemaining: kmp.partnerWeeklyRemaining,
            partnerFiveHourRemaining: kmp.partnerFiveHourRemaining,
            aiCreditOveragesEnabled: kmp.aiCreditOveragesEnabled,
            planDisplayName: kmp.planTierLabel,
            updatedAt: updatedDate,
            geminiWeeklyResetLabel: kmp.geminiWeeklyResetLabel,
            geminiFiveHourResetLabel: kmp.geminiFiveHourResetLabel.isEmpty ? kmp.refreshCountdownLabel : kmp.geminiFiveHourResetLabel,
            partnerWeeklyResetLabel: kmp.partnerWeeklyResetLabel,
            partnerFiveHourResetLabel: kmp.partnerFiveHourResetLabel
        )
    }

    /// nil for 0, which is how the shared code says that it doesn't know the time.
    private static func date(fromEpochMs ms: Int64) -> Date? {
        ms > 0 ? Date(timeIntervalSince1970: Double(ms) / 1000.0) : nil
    }

    static func toSwiftAutomationRunRecord(_ run: AntigravityShared.AutomationRunRecord) -> AntigravityData.AutomationRunRecord {
        let status = AntigravityData.AutomationRunStatus(rawValue: run.status.displayTitle) ?? .succeeded
        return AntigravityData.AutomationRunRecord(
            id: run.id,
            status: status,
            at: Self.date(fromEpochMs: run.atEpochMs),
            summaryText: run.summary,
            cascadeId: run.cascadeId
        )
    }

    static func toSwiftAutomation(_ kmp: AntigravityShared.AutomationItem) -> AntigravityData.AutomationItem {
        let section = AntigravityData.AutomationSectionKind(rawValue: kmp.section.displayTitle) ?? .scheduled
        let runs = kmp.recentRuns.map(Self.toSwiftAutomationRunRecord)
        return AntigravityData.AutomationItem(
            id: kmp.id,
            title: kmp.title,
            projectSlug: kmp.projectSlug,
            scheduleSummary: kmp.scheduleSummary,
            section: section,
            nextRunText: kmp.nextRunText,
            lastRunText: kmp.lastRunText,
            lastRunAt: Self.date(fromEpochMs: kmp.lastRunAtEpochMs),
            needsReview: kmp.needsReview,
            isRunningNow: kmp.isRunningNow,
            descriptionText: kmp.descriptionText,
            prompt: kmp.prompt,
            cronExpression: kmp.cronExpression,
            projectId: kmp.projectId,
            allProjects: kmp.allProjects,
            modelLabel: kmp.modelLabel,
            lastRunCascadeId: kmp.lastRunCascadeId,
            lastError: kmp.lastError,
            isEnabled: kmp.isEnabled,
            isScheduleBuiltin: kmp.isScheduleBuiltin,
            originInstanceUuid: kmp.originInstanceUuid,
            repeatsLabel: kmp.repeatsLabel,
            timeLabel: kmp.timeLabel,
            timezoneLabel: kmp.timezoneLabel,
            recentRuns: runs,
            optionId: kmp.optionId,
            credentialExpirationTimeEpochMs: kmp.credentialExpirationTimeEpochMs?.int64Value,
            modelArg: kmp.modelArg,
            setupIssue: kmp.setupIssue.map { issue in
                AntigravityData.AutomationSetupIssue(
                    automationId: issue.automationId,
                    title: issue.title,
                    missingProject: issue.missingProject,
                    isNotEnabled: issue.isNotEnabled,
                    detail: issue.detail,
                    detailZh: issue.detailZh
                )
            }
        )
    }

    static func toSwiftCloudTriggerAuthState(
        _ kmp: AntigravityShared.CloudTriggerAuthState
    ) -> AntigravityData.CloudTriggerAuthState {
        AntigravityData.CloudTriggerAuthState(
            options: kmp.options.map { opt in
                AntigravityData.CloudTriggerOption(
                    id: opt.id,
                    displayName: opt.displayName,
                    description: opt.description_,
                    category: Int(opt.category),
                    oauthConsentRequired: opt.oauthConsentRequired,
                    oauthAuthorizeUri: opt.oauthAuthorizeUri
                )
            },
            oauthConsentRequired: kmp.oauthConsentRequired,
            oauthAuthorizeUri: kmp.oauthAuthorizeUri
        )
    }

    static func toSwiftCloudTriggerRenewResult(
        _ kmp: AntigravityShared.CloudTriggerRenewCredentialsResult
    ) -> AntigravityData.CloudTriggerRenewCredentialsResult {
        AntigravityData.CloudTriggerRenewCredentialsResult(
            renewedCount: Int(kmp.renewedCount),
            triggerCount: Int(kmp.triggerCount),
            agentCredentialExpireTimeEpochMs: kmp.agentCredentialExpireTimeEpochMs?.int64Value,
            agentCredentialRefreshRequired: kmp.agentCredentialRefreshRequired
        )
    }

    /// - Parameter isCloudRelay: how the computer is reached, for whose sign-in was rejected.
    static func toSwiftModelCatalog(
        _ kmp: AntigravityShared.LiveModelCatalogResult,
        isCloudRelay: Bool
    ) -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult {
        AntigravityData.AntigravityRPCClient.LiveModelCatalogResult(
            models: kmp.models.map(toSwiftModelConfig),
            defaultModelId: kmp.defaultModelId,
            agents: kmp.customAgents.isEmpty ? ["Default"] : kmp.customAgents,
            usageQuota: kmp.quota.map(toSwiftUsageQuota),
            isFromLiveServer: kmp.isFromLiveServer,
            accountPlanDisplayName: kmp.accountPlanDisplayName,
            isStarterOrFreeTier: kmp.isStarterOrFreeTier,
            upgradeSubscriptionUri: kmp.upgradeSubscriptionUri,
            failure: kmp.error.flatMap { throwable in
                guard let error = toSwiftError(throwable) else {
                    return AntigravityData.SheetListFailure(kind: .noAnswer, detail: native(throwable.message) ?? "")
                }
                return AntigravityData.SheetListFailure.from(error, channel: isCloudRelay ? .cloudRelay : .directHost)
            }
        )
    }

    static func toSwiftHostCapabilityProfile(
        _ kmp: AntigravityShared.HostCapabilityProfile
    ) -> AntigravityData.HostCapabilityProfile {
        let stripped: [String: Set<String>] = Dictionary(
            uniqueKeysWithValues: kmp.strippedFieldsByMethod.map { key, value in
                (native(key), Set(value.map { native($0) }))
            }
        )
        let downgraded: [String: [String: String]] = Dictionary(
            uniqueKeysWithValues: kmp.downgradedEnumsByMethod.map { key, value in
                (
                    native(key),
                    Dictionary(uniqueKeysWithValues: value.map { (native($0.key), native($0.value)) })
                )
            }
        )
        let pageSemantics = AntigravityData.AgentStatePageUpdateSemantics(
            rawValue: kmp.pageUpdateSemantics.name
        ) ?? .unknown
        return AntigravityData.HostCapabilityProfile(
            hostKey: native(kmp.hostKey),
            reportedVersion: native(kmp.reportedVersion),
            isCompanionBridge: kmp.isCompanionBridge,
            bridgeSupportedMethods: Set(kmp.bridgeSupportedMethods.map { native($0) }),
            supportedMethods: Set(kmp.supportedMethods.map { native($0) }),
            unsupportedMethods: Set(kmp.unsupportedMethods.map { native($0) }),
            strippedFieldsByMethod: stripped,
            downgradedEnumsByMethod: downgraded,
            passiveSignals: [:],
            learnedJsonStepCeiling: kmp.learnedJsonStepCeiling?.intValue,
            binaryProtobufStepsUnsupported: kmp.binaryProtobufStepsUnsupported,
            pageUpdateSemantics: pageSemantics,
            supportsNegativeStreamStartIndex: kmp.supportsNegativeStreamStartIndex?.boolValue,
            stepOffsetIgnored: kmp.stepOffsetIgnored,
            updatedAt: kmp.updatedAtEpochMs > 0
                ? Date(timeIntervalSince1970: Double(kmp.updatedAtEpochMs) / 1000.0)
                : Date()
        )
    }

    public static func convertSwarmBoard(
        _ sw: AntigravityShared.SwarmBoardPayload,
        fallbackStatus: AntigravityData.CortexStepStatus? = nil
    ) -> AntigravityData.SwarmBoardPayload {
        let mappedStatus = AntigravityData.CortexStepStatus(rawValue: Int(sw.status.rawValue))
            ?? fallbackStatus
            ?? .inProgress
        return AntigravityData.SwarmBoardPayload(
            swarmId: sw.swarmId,
            title: sw.title,
            status: mappedStatus,
            members: sw.members.map { m in
                AntigravityData.SwarmMemberItem(
                    name: m.name,
                    role: m.role,
                    modelLabel: m.modelLabel.isEmpty ? "Gemini 4 Neon" : m.modelLabel,
                    status: AntigravityData.CortexStepStatus(rawValue: Int(m.status.rawValue)) ?? .inProgress,
                    conversationId: m.conversationId,
                    currentTask: m.currentTask,
                    wakeMode: m.wakeMode
                )
            },
            posts: sw.posts.map { p in
                let mentions = p.mentions.isEmpty
                    ? AntigravityData.ConversationActivitySnapshot.extractMentions(from: p.body)
                    : p.mentions
                return AntigravityData.SwarmBoardPost(
                    id: p.id,
                    authorName: p.author,
                    mentions: mentions,
                    bodyMarkdown: p.body,
                    createdAt: Self.date(fromEpochMs: p.createdAtEpochMs),
                    channel: p.channel.isEmpty ? "general" : p.channel,
                    timestampLabel: p.timestampLabel.isEmpty ? nil : p.timestampLabel
                )
            },
            channels: sw.channels,
            coordinatorConversationId: sw.coordinatorConversationId
        )
    }

    // MARK: - Turn Diff, Turn Changes & Background Tasks

    public static func toKmpDiffCompareMode(
        _ swift: AntigravityData.DiffCompareMode
    ) -> AntigravityShared.DiffCompareMode {
        switch swift {
        case .turn: return .turn
        case .uncommitted: return .workingTree
        case .branch: return .branchBase
        case .agentEdits: return .staged
        }
    }

    public static func toSwiftDiffCompareMode(
        _ kmp: AntigravityShared.DiffCompareMode
    ) -> AntigravityData.DiffCompareMode {
        switch kmp {
        case .turn: return .turn
        case .workingTree: return .uncommitted
        case .branchBase: return .branch
        case .staged: return .agentEdits
        default: return .turn
        }
    }

    public static func toSwiftDiffLine(
        _ line: AntigravityShared.DiffLine
    ) -> AntigravityData.DiffLine {
        let kind: AntigravityData.DiffLine.Kind
        switch line.kind {
        case .context: kind = .context
        case .addition: kind = .addition
        case .deletion: kind = .deletion
        case .hunkHeader: kind = .hunkHeader
        default: kind = .context
        }
        let ranges: [Range<Int>] = line.emphasizedRanges.compactMap { span in
            let start = Int(span.start)
            let end = Int(span.endExclusive)
            guard end >= start else { return nil }
            return start..<end
        }
        return AntigravityData.DiffLine(
            id: Int(line.id),
            kind: kind,
            oldLineNumber: line.oldLineNumber.map { Int($0.int32Value) },
            newLineNumber: line.newLineNumber.map { Int($0.int32Value) },
            text: native(line.text),
            wordHighlightRange: native(line.wordHighlightRange),
            emphasizedRanges: ranges
        )
    }

    public static func toSwiftFilePatchDiff(
        _ kmp: AntigravityShared.FilePatchDiff
    ) -> AntigravityData.FilePatchDiff {
        AntigravityData.FilePatchDiff(
            turnNumber: Int(kmp.turnNumber),
            filePath: native(kmp.filePath),
            additions: Int(kmp.additions),
            deletions: Int(kmp.deletions),
            hunkHeader: native(kmp.hunkHeader),
            isReviewed: kmp.isReviewed,
            statusLetter: AntigravityData.GitFileStatusLetter(rawValue: native(kmp.statusLetter.code)) ?? .modified,
            isStaged: kmp.isStaged,
            compareScope: toSwiftDiffCompareMode(kmp.compareScope),
            lines: kmp.lines.map(toSwiftDiffLine)
        )
    }

    public static func toSwiftFilePatchDiffs(
        _ kmpDiffs: [AntigravityShared.FilePatchDiff]
    ) -> [AntigravityData.FilePatchDiff] {
        kmpDiffs.map(toSwiftFilePatchDiff)
    }

    public static func toSwiftTurnChangesSummary(
        _ kmp: AntigravityShared.TurnChangesSummary
    ) -> AntigravityData.TurnChangesSummary {
        let files = kmp.files.map { file in
            AntigravityData.TurnChangeFileSummary(
                uri: native(file.uri),
                additions: Int(file.additions),
                deletions: Int(file.deletions),
                hasLineCounts: file.hasLineCounts
            )
        }
        return AntigravityData.TurnChangesSummary(
            cascadeId: native(kmp.cascadeId),
            requestStepIndex: Int(kmp.requestStepIndex),
            turnStartIndex: Int(kmp.turnStartIndex),
            turnEndIndexExclusive: Int(kmp.turnEndIndexExclusive),
            files: files,
            totalAdditions: Int(kmp.totalAdditions),
            totalDeletions: Int(kmp.totalDeletions)
        )
    }

    public static func toSwiftBackgroundTask(
        _ kmp: AntigravityShared.BackgroundTaskItem,
        canCancel: Bool = false
    ) -> AntigravityData.BackgroundTaskItem {
        let elapsed = native(kmp.elapsedLabel)
        return AntigravityData.BackgroundTaskItem(
            id: native(kmp.id),
            title: native(kmp.title),
            commandSummary: native(kmp.commandOrKind),
            status: AntigravityData.CortexStepStatus(rawValue: Int(kmp.status.rawValue)) ?? .inProgress,
            elapsedLabel: elapsed.isEmpty ? "running" : elapsed,
            canCancel: canCancel
        )
    }
}
#endif
