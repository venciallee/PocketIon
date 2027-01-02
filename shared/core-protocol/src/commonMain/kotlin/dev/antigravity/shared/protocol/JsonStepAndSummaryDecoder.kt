package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.AskQuestionInteractionSpec
import dev.antigravity.shared.model.BrowserUploadInteractionSpec
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeSummaryTitleResolver
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.ContextScopeKind
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DownloadUrlInteractionSpec
import dev.antigravity.shared.model.DynamicWorkflowPayload
import dev.antigravity.shared.model.ErrorMessagePayload
import dev.antigravity.shared.model.ExecuteUrlInteractionSpec
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.FilePermissionInteractionSpec
import dev.antigravity.shared.model.McpToolCallPayload
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.PendingAgentMessage
import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.PersistSuggestionType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.SearchPayload
import dev.antigravity.shared.model.StepMediaAttachment
import dev.antigravity.shared.model.StepPlanItem
import dev.antigravity.shared.model.StepPlanPayload
import dev.antigravity.shared.model.StepPlanStatus
import dev.antigravity.shared.model.SubagentPayload
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.SwarmMemberItem
import dev.antigravity.shared.model.TaskBoundaryPayload
import dev.antigravity.shared.model.UserInputItem
import dev.antigravity.shared.model.UserPromptCapsuleParser
import dev.antigravity.shared.model.ViewFilePayload
import dev.antigravity.shared.model.WaitingInteractionPreviewFormatter
import dev.antigravity.shared.model.WorkflowPhaseItem
import dev.antigravity.shared.model.WorkflowScriptInteractionSpec
import dev.antigravity.shared.model.WorkspaceInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.max

/**
 * Zero-exception integer parse for [JsonPrimitive].
 *
 * `kotlinx.serialization.json.JsonPrimitive.intOrNull` parses via `StringJsonLexer`, which throws
 * and catches a `JsonDecodingException` (capturing a full native stack trace on Kotlin/Native iOS)
 * on every ProtoJSON string enum such as `"CASCADE_RUN_STATUS_IDLE"` or
 * `"CORTEX_STEP_TYPE_PLANNER_RESPONSE"`.
 */
internal fun JsonPrimitive.fastIntOrNull(): Int? {
    if (this is JsonNull) return null
    val raw = content
    if (raw.isEmpty()) return null
    val first = raw[0]
    if (first != '-' && first != '+' && first !in '0'..'9') return null
    return raw.toIntOrNull()
}

internal fun JsonPrimitive.fastLongOrNull(): Long? {
    if (this is JsonNull) return null
    val raw = content
    if (raw.isEmpty()) return null
    val first = raw[0]
    if (first != '-' && first != '+' && first !in '0'..'9') return null
    return raw.toLongOrNull()
}

/**
 * Pure Kotlin Multiplatform JSON decoders for Antigravity Desktop / Companion / Cloud Relay
 * responses (`GetWorkspaceInfos`, `GetAllCascadeTrajectories`, `GetCascadeTrajectorySteps`,
 * and `JetboxSubscribeToSummaries`).
 */
public object JsonStepAndSummaryDecoder {

    public data class ChildWaitingSummaryUpdate(
        public val childCascadeId: String,
        public val parentCascadeId: String,
        public val rootCascadeId: String? = null,
        public val subagentRole: String? = null,
        public val subagentTypeName: String? = null,
        public val waitingSteps: List<CascadeStep> = emptyList(),
        public val isTerminalOrCleared: Boolean = false,
        public val isChildActivelyRunning: Boolean = false,
    )

    public data class JetboxDecodedEvent(
        public val summaries: List<CascadeSummary>,
        public val removedCascadeIds: List<String> = emptyList(),
        public val childWaitingUpdates: List<ChildWaitingSummaryUpdate> = emptyList(),
        public val rawEntryCount: Int = summaries.size,
    )

    public data class DecodedTrajectorySummariesResult(
        public val summaries: List<CascadeSummary>,
        public val childWaitingUpdates: List<ChildWaitingSummaryUpdate> = emptyList(),
        public val hiddenCascadeIds: Set<String> = emptySet(),
    )

    public fun normalizeProtoModelEnum(modelId: String): String {
        val trimmed = modelId.trim()
        if (trimmed.startsWith("MODEL_")) return trimmed
        val lower = trimmed.lowercase()
        if (lower.contains("orchestrator")) {
            return when {
                lower.contains("carbon") -> "MODEL_ORCHESTRATOR_CARBON"
                lower.contains("argon") -> "MODEL_ORCHESTRATOR_ARGON"
                else -> "MODEL_ORCHESTRATOR_NEON"
            }
        }
        return when {
            lower.contains("neon") -> "MODEL_GOOGLE_GEMINI_4_NEON"
            lower.contains("carbon") -> "MODEL_GOOGLE_GEMINI_4_CARBON"
            lower.contains("argon") -> "MODEL_GOOGLE_GEMINI_4_ARGON"
            lower.contains("hydrogen") -> "MODEL_GOOGLE_GEMINI_4_HYDROGEN"
            lower.contains("helium") -> "MODEL_GOOGLE_GEMINI_HELIUM"
            lower.contains("flash") -> "MODEL_PLACEHOLDER_M18"
            lower.contains("sonnet") -> "MODEL_PLACEHOLDER_M35"
            lower.contains("opus") -> "MODEL_PLACEHOLDER_M26"
            lower.contains("low") -> "MODEL_PLACEHOLDER_M36"
            lower.contains("gemini") || lower.contains("pro") -> "MODEL_PLACEHOLDER_M37"
            else -> "MODEL_PLACEHOLDER_M37"
        }
    }

    public fun decodeWorkspaceInfo(
        element: JsonElement,
        originInstanceUuid: String? = null,
        originHostName: String? = null,
    ): WorkspaceInfo? {
        val obj = element as? JsonObject ?: return null
        val rawUri = obj.str("workspaceUri") ?: obj.str("workspaceFolderAbsoluteUri") ?: return null
        if (AntigravityCloudDetector.isGenericContainerUri(rawUri) ||
            AntigravityCloudDetector.isPlaygroundScratchUri(rawUri)
        ) {
            return null
        }
        val sourceHint = listOfNotNull(obj.str("runtime"), obj.str("source")).joinToString(" ")
        val isCloud = (obj.bool("isCloud") == true) ||
            AntigravityCloudDetector.isCloudWorkspaceUri(rawUri, sourceHint = sourceHint)
        val uri = AntigravityCloudDetector.normalizeWorkspaceUri(rawUri, isCloud = isCloud)
        if (uri.isEmpty()) return null
        val fallbackName = extractWorkspaceDisplayName(uri)
        val name = obj.str("displayName") ?: fallbackName
        if (AntigravityCloudDetector.isNoProjectSlug(name)) return null
        val branch = obj.str("activeBranch") ?: obj.str("gitBranch") ?: ""
        val files = obj.arr("indexedFiles")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
        val rawLocalProjectId = listOf(
            obj.str("localProjectId"),
            obj.str("projectId"),
            obj.str("project_id"),
        ).firstNotNullOfOrNull { nonEmpty(it) }
            ?.takeUnless { it.equals(DirectOnePlatformCodec.STANDALONE_PROJECT_ID, ignoreCase = true) }
        return WorkspaceInfo(
            workspaceUri = uri,
            displayName = name,
            activeBranch = branch,
            indexedFiles = files,
            isCloud = isCloud,
            localProjectId = if (!isCloud) rawLocalProjectId else null,
            originInstanceUuid = originInstanceUuid,
            originHostName = if (isCloud) "Antigravity" else originHostName,
        )
    }

    private fun isHiddenInternalConversationSummary(
        obj: JsonObject,
        annotations: JsonObject?,
        trajMeta: JsonObject?,
        sourceMetadata: JsonObject?,
    ): Boolean {
        val nestedSourceMetadata = trajMeta?.obj("sourceMetadata") ?: trajMeta?.obj("source_metadata")
        val containers = listOfNotNull(obj, sourceMetadata, nestedSourceMetadata, annotations, trajMeta)
        val hasParentConversation = containers.any { container ->
            nonEmpty(container.str("parentConversationId")) != null ||
                nonEmpty(container.str("parent_conversation_id")) != null ||
                nonEmpty(container.str("parentCascadeId")) != null ||
                nonEmpty(container.str("parent_cascade_id")) != null
        }
        if (hasParentConversation) return true

        val hasSubagentSpec = trajMeta?.obj("subagentSpec") != null ||
            trajMeta?.obj("subagent_spec") != null ||
            obj.obj("subagentSpec") != null ||
            obj.obj("subagent_spec") != null
        if (hasSubagentSpec) return true

        val isBattleModeFork = containers.any { container ->
            container.bool("isBattleModeFork") == true ||
                container.bool("is_battle_mode_fork") == true
        }
        if (isBattleModeFork) return true

        val hideFromList = containers.any { container ->
            container.bool("hideFromConversationList") == true ||
                container.bool("hide_from_conversation_list") == true
        }
        if (hideFromList) return true

        val isSoftDeleted = containers.any { container ->
            container.bool("deleted") == true ||
                container.bool("isDeleted") == true ||
                container.bool("is_deleted") == true
        }
        if (isSoftDeleted) return true

        val isNonInteractive = containers.any { container ->
            val intMode = container.int("interactionMode") ?: container.int("interaction_mode")
            if (intMode == 2) {
                true
            } else {
                val rawMode = (container.str("interactionMode") ?: container.str("interaction_mode"))
                    ?.trim()
                    ?.uppercase()
                rawMode == "INTERACTION_MODE_NON_INTERACTIVE" || rawMode == "NON_INTERACTIVE"
            }
        }
        if (isNonInteractive) return true

        val numericSource = obj.int("source") ?: trajMeta?.int("source")
        if (numericSource == 16) return true // CORTEX_TRAJECTORY_SOURCE_SUBAGENT

        val numericTrajectoryType = obj.int("trajectoryType") ?: obj.int("trajectory_type")
        if (numericTrajectoryType == 22 || numericTrajectoryType == 23) return true // SIDE_QUESTION / COMMIT_MESSAGE_GENERATION

        val sourceTokens = containers.flatMap { container ->
            listOfNotNull(
                container.str("source"),
                container.str("conversationSource"),
                container.str("conversation_source"),
                container.str("trajectoryType"),
                container.str("trajectory_type"),
                container.str("kind"),
                container.str("type"),
            )
        }
        return sourceTokens.any { token ->
            val upper = token.trim().uppercase()
            upper == "SUBAGENT" ||
                upper == "CORTEX_TRAJECTORY_SOURCE_SUBAGENT" ||
                upper.contains("SIDE_QUESTION") ||
                upper.contains("COMMIT_MESSAGE_GENERATION")
        }
    }

    private fun isHiddenInternalSummaryElement(value: JsonElement): Boolean {
        val obj = value as? JsonObject ?: return false
        val annotations = obj.obj("annotations") ?: obj.obj("conversationAnnotations")
        val trajMeta = obj.obj("trajectoryMetadata") ?: obj.obj("trajectory_metadata")
        val sourceMetadata = obj.obj("sourceMetadata") ?: obj.obj("source_metadata")
        return isHiddenInternalConversationSummary(obj, annotations, trajMeta, sourceMetadata)
    }

    public fun decodeTrajectorySummaryEntry(
        cascadeId: String,
        value: JsonElement,
        nowEpochMs: Long = currentTimeMillis(),
        forceCloud: Boolean = false,
        originInstanceUuid: String? = null,
        originHostName: String? = null,
        authoritativeAnnotations: Boolean = false,
        authoritativeActivityState: Boolean = false,
    ): CascadeSummary? {
        val obj = value as? JsonObject ?: return null
        val annotations = obj.obj("annotations") ?: obj.obj("conversationAnnotations")
        val trajMeta = obj.obj("trajectoryMetadata") ?: obj.obj("trajectory_metadata")
        val sourceMetadata = obj.obj("sourceMetadata") ?: obj.obj("source_metadata")

        // Align 1:1 with Antigravity Web Remote Control (`Fo`): exclude subagent/child
        // trajectories, battle-mode forks, hidden system entries, side questions, and
        // commit-message generation cascades from user-facing conversation lists.
        if (isHiddenInternalConversationSummary(obj, annotations, trajMeta, sourceMetadata)) {
            return null
        }

        val nestedUserTitle = extractSummaryStepUserPrompt(obj.obj("firstUserInputStep"))
            ?: extractSummaryStepUserPrompt(obj.obj("latestUserInputStep"))
        val nestedTaskName = obj.obj("latestTaskBoundaryStep")
            ?.obj("step")
            ?.obj("taskBoundary")
            ?.str("taskName")

        val isCoordinator = annotations?.bool("coordinator") == true || obj.bool("coordinator") == true
        val resolvedTitle = listOf(
            annotations?.str("title"),
            annotations?.str("customTitle"),
            annotations?.str("name"),
            annotations?.str("summary"),
            obj.str("summary"),
            obj.str("title"),
            obj.str("displayName"),
            obj.str("name"),
            obj.str("conversationTitle"),
            obj.str("sessionTitle"),
            trajMeta?.str("title"),
            trajMeta?.str("summary"),
            trajMeta?.str("name"),
            obj.str("firstUserInput"),
            obj.str("query"),
            obj.str("prompt"),
            nestedUserTitle,
            nestedTaskName,
        ).firstNotNullOfOrNull { candidate ->
            CascadeSummaryTitleResolver.cleanSingleLine(candidate)
                ?.takeIf { !CascadeSummaryTitleResolver.isPlaceholderTitle(it) }
        } ?: if (isCoordinator) "Coordinator" else null

        val stepCount = obj.int("stepCount") ?: obj.int("stepTotal") ?: 0
        val rawProjectId = listOf(
            trajMeta?.str("projectId"),
            trajMeta?.str("project_id"),
            obj.str("projectId"),
            obj.str("project_id"),
            annotations?.str("projectId"),
            obj.obj("projectEnvConfig")?.str("projectId"),
            obj.obj("metadata")?.str("projectId"),
        ).firstNotNullOfOrNull { AntigravityCloudDetector.nonSentinelCloudProjectId(nonEmpty(it)) }

        val explicitCloudBool = (obj.bool("cloud") == true) ||
            (obj.bool("isCloud") == true) ||
            (trajMeta?.bool("isCloud") == true)

        val statusEl = obj["status"] ?: obj["runStatus"] ?: obj["cascadeRunStatus"]
        val terminationReason = (
            obj.str("latestExecutorTerminationReason")
                ?: obj.str("latest_executor_termination_reason")
            )?.trim()?.uppercase().orEmpty()
        val isUserCanceledTermination = terminationReason.contains("USER_CANCELED") ||
            terminationReason.contains("USER_CANCELLED")
        val hasRawStatusField = (statusEl != null && statusEl !is JsonNull) || isUserCanceledTermination
        val statusRaw = (statusEl as? JsonPrimitive)?.contentOrNull ?: "CASCADE_RUN_STATUS_IDLE"
        var status = when (val code = (statusEl as? JsonPrimitive)?.fastIntOrNull()) {
            null -> CortexStepStatus.fromJsonName(statusRaw)
            else -> CortexStepStatus.fromCascadeRunStatusCode(code)
        }
        val waitingStepsArr = obj.arr("waitingSteps") ?: obj.arr("waiting_steps")
        val requestedInteractionsArr = obj.arr("requestedInteractions") ?: obj.arr("requested_interactions")
        val waitingStepEntry = waitingStepsArr?.firstNotNullOfOrNull { it as? JsonObject }
            ?: obj.obj("waitingStep")
            ?: obj.obj("waiting_step")
            ?: obj.obj("latestWaitingStep")
            ?: obj.obj("latest_waiting_step")
        val hasWaitingStepCollection = (waitingStepsArr?.isNotEmpty() == true) ||
            (requestedInteractionsArr?.isNotEmpty() == true) ||
            waitingStepEntry != null ||
            ((obj.int("waitingStepCount") ?: obj.int("waiting_step_count") ?: 0) > 0)
        val rawRequestedInteractionObj = obj.obj("requestedInteraction")
            ?: obj.obj("requested_interaction")
            ?: requestedInteractionsArr?.firstNotNullOfOrNull { it as? JsonObject }
            ?: waitingStepEntry?.obj("requestedInteraction")
            ?: waitingStepEntry?.obj("requested_interaction")
            ?: waitingStepEntry?.obj("step")?.obj("requestedInteraction")
            ?: waitingStepEntry?.obj("step")?.obj("requested_interaction")
        val summaryRequestedInteraction = rawRequestedInteractionObj?.let { reqInt ->
            decodeJsonRequestedInteraction(reqInt)
        }
        val resolvedTrajectoryId = nonEmpty(obj.str("trajectoryId"))
            ?: nonEmpty(obj.str("trajectory_id"))
        val summaryWaitingSteps = decodeWaitingStepsArray(
            arr = obj.arr("waitingSteps") ?: obj.arr("waiting_steps"),
            ownerCascadeId = cascadeId,
            targetCascadeId = cascadeId,
            defaultTrajectoryId = resolvedTrajectoryId,
            subagentRole = null,
            subagentTypeName = null,
            nowEpochMs = nowEpochMs,
        )
        val hasExplicitWaitingFlag = obj.bool("waitingForUser") == true ||
            obj.bool("waiting_for_user") == true ||
            obj.bool("hasPendingInteraction") == true ||
            obj.bool("has_pending_interaction") == true ||
            obj.bool("needsUserAction") == true ||
            obj.bool("needs_user_action") == true ||
            obj.bool("needsInput") == true ||
            obj.bool("needs_input") == true ||
            obj.bool("waitingForUserInput") == true ||
            obj.bool("waiting_for_user_input") == true ||
            hasWaitingStepCollection ||
            summaryRequestedInteraction != null ||
            summaryWaitingSteps.isNotEmpty()
        if (hasExplicitWaitingFlag &&
            status != CortexStepStatus.ERROR &&
            status != CortexStepStatus.CANCELLED &&
            status != CortexStepStatus.BLOCKED
        ) {
            status = CortexStepStatus.WAITING
        } else if (status == CortexStepStatus.UNSPECIFIED &&
            (obj.bool("isRunning") == true || obj.bool("running") == true)
        ) {
            status = CortexStepStatus.IN_PROGRESS
        }
        val isKilled = obj.bool("killed") == true
        val notFullyIdle = !isKilled && (
            obj.bool("notFullyIdle") == true || obj.bool("not_fully_idle") == true
            )
        val hasActivity = !isKilled && (
            obj.bool("hasActivity") == true || obj.bool("has_activity") == true
            )
        val hasRunningSubagents = !isKilled && (
            obj.bool("hasRunningSubagents") == true || obj.bool("has_running_subagents") == true
            )
        val backgroundTaskCount = if (isKilled) {
            0
        } else {
            (obj.int("backgroundTaskCount") ?: obj.int("background_task_count") ?: 0).coerceAtLeast(0)
        }
        val isBackgroundWorking = (status == CortexStepStatus.DONE || status == CortexStepStatus.UNSPECIFIED) &&
            !hasRunningSubagents &&
            (notFullyIdle || backgroundTaskCount > 0)
        if (isUserCanceledTermination &&
            (status == CortexStepStatus.UNSPECIFIED || status == CortexStepStatus.DONE) &&
            !hasExplicitWaitingFlag &&
            !hasRunningSubagents &&
            !isBackgroundWorking
        ) {
            status = CortexStepStatus.CANCELLED
        }
        val isActiveRun = status == CortexStepStatus.IN_PROGRESS ||
            status == CortexStepStatus.PENDING ||
            status == CortexStepStatus.WAITING ||
            notFullyIdle ||
            hasRunningSubagents ||
            backgroundTaskCount > 0

        if (resolvedTitle == null && stepCount == 0 && !explicitCloudBool && !forceCloud && !isActiveRun) {
            return null
        }
        val hasResolvedTitle = resolvedTitle != null
        val title = resolvedTitle?.let { CascadeSummaryTitleResolver.truncateTitle(it, maxLength = 96) }
            ?: CascadeSummaryTitleResolver.PLACEHOLDER_TITLE
        val lowerTitle = title.lowercase()
        if (lowerTitle.contains("ios connect-rpc handshake") ||
            lowerTitle.contains("reply in one short sentence confirming ios connect-rpc handshake")
        ) {
            return null
        }

        val workspaceObjects = obj.arr("workspaces")?.mapNotNull { it as? JsonObject } ?: emptyList()
        val allMetaUris = trajMeta?.arr("workspaceUris")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
        val directWsUri = obj.str("workspaceUri")
        val allCandidateUris = workspaceObjects.mapNotNull {
            it.str("workspaceFolderAbsoluteUri") ?: it.str("workspaceUri")
        } + allMetaUris + listOfNotNull(directWsUri)

        val hasCloudWsEntry = allCandidateUris.any { AntigravityCloudDetector.isCloudWorkspaceUri(it) }
        val selectedWorkspace = selectPrimaryWorkspaceObject(workspaceObjects)
        val metaWsUri = allMetaUris.firstOrNull { !AntigravityCloudDetector.isGenericContainerUri(it) }
        val primaryWsUri = selectedWorkspace?.str("workspaceFolderAbsoluteUri") ?: selectedWorkspace?.str("workspaceUri")
        val rawUri = listOfNotNull(primaryWsUri, metaWsUri, directWsUri)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(it) }
            ?: ""

        val sourceHint = listOfNotNull(
            obj.str("source"),
            obj.str("runtime"),
            obj.str("backend"),
            trajMeta?.str("runtime"),
            trajMeta?.str("environment"),
            trajMeta?.str("executionEnvironment"),
            trajMeta?.str("source"),
        ).joinToString(" ")

        val isForceCloudContainer = forceCloud && run {
            val lowerRaw = rawUri.lowercase()
            lowerRaw.startsWith("file:///workspace/") ||
                lowerRaw.startsWith("file:///workspaces/") ||
                lowerRaw.startsWith("file:///root/")
        }

        val isCloud = explicitCloudBool ||
            hasCloudWsEntry ||
            isForceCloudContainer ||
            AntigravityCloudDetector.isCloudWorkspaceUri(rawUri, cascadeId = cascadeId, sourceHint = sourceHint)

        val isScratch = AntigravityCloudDetector.isPlaygroundScratchUri(rawUri)
        val isCloudProjectContext = isCloud || (forceCloud && (rawUri.isEmpty() || isScratch))
        val cloudProjectId = if (isCloudProjectContext) rawProjectId else null
        val localProjectId = if (!isCloudProjectContext && !isCloud) rawProjectId else null
        val isUnassigned = cloudProjectId.isNullOrEmpty() && localProjectId.isNullOrEmpty() && (rawUri.isEmpty() || isScratch)

        val uri = when {
            isUnassigned -> if (isScratch) rawUri else ""
            rawUri.isEmpty() && !cloudProjectId.isNullOrEmpty() ->
                if (AntigravityCloudDetector.isStandardHyphenatedUuid(cloudProjectId)) "" else "cloud://$cloudProjectId"
            rawUri.isEmpty() -> ""
            else -> {
                val normalized = AntigravityCloudDetector.normalizeWorkspaceUri(rawUri, isCloud = isCloud)
                if (isCloud && AntigravityCloudDetector.isSyntheticUuidCloudUri(normalized)) "" else normalized
            }
        }

        val explicitSlug = (obj.str("projectSlug") ?: obj.str("project"))?.trim()
        val slug = when {
            !explicitSlug.isNullOrEmpty() &&
                !AntigravityCloudDetector.isNoProjectSlug(explicitSlug) &&
                !AntigravityCloudDetector.isStandardHyphenatedUuid(explicitSlug) -> explicitSlug
            isUnassigned -> AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
            rawUri.isEmpty() && !cloudProjectId.isNullOrEmpty() ->
                if (AntigravityCloudDetector.isStandardHyphenatedUuid(cloudProjectId)) {
                    AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
                } else {
                    cloudProjectId
                }
            rawUri.isEmpty() -> AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
            else -> {
                val derived = extractWorkspaceDisplayName(uri.ifEmpty { rawUri })
                if (derived.isNotEmpty() &&
                    !AntigravityCloudDetector.isNoProjectSlug(derived) &&
                    !(isCloud && AntigravityCloudDetector.isStandardHyphenatedUuid(derived))
                ) {
                    derived
                } else {
                    cloudProjectId?.takeUnless { AntigravityCloudDetector.isStandardHyphenatedUuid(it) }
                        ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
                }
            }
        }

        val branch = if (isUnassigned || (rawUri.isEmpty() && cloudProjectId.isNullOrEmpty())) {
            ""
        } else {
            selectedWorkspace?.str("gitBranch")
                ?: selectedWorkspace?.str("branchName")
                ?: obj.str("branchName")
                ?: ""
        }

        val candidateUpdated = listOfNotNull(
            parseProtoTimestampEpochMs(obj["lastModifiedTime"]),
            parseProtoTimestampEpochMs(obj["updatedAt"]),
            parseProtoTimestampEpochMs(obj["lastStepTime"]),
            parseProtoTimestampEpochMs(obj["lastAgentReplyTime"]),
            parseProtoTimestampEpochMs(obj.obj("latestNotifyUserStep")?.obj("step")?.obj("metadata")?.get("createdAt")),
            parseProtoTimestampEpochMs(obj.obj("latestTaskBoundaryStep")?.obj("step")?.obj("metadata")?.get("createdAt")),
        )
        val updatedEpochMs = candidateUpdated.maxOrNull() ?: parseProtoTimestampEpochMs(obj["createdTime"])
        val lastViewedEpochMs = listOf(
            annotations?.get("lastUserViewTime"),
            annotations?.get("last_user_view_time"),
            annotations?.get("lastViewedTime"),
            annotations?.get("lastReadTime"),
            obj["lastUserViewTime"],
            obj["last_user_view_time"],
            obj["lastViewedTime"],
            trajMeta?.get("lastUserViewTime"),
        ).firstNotNullOfOrNull { parseProtoTimestampEpochMs(it) }

        val offlineRemoteControlCache = obj.bool("offlineRemoteControlCache") == true ||
            obj.bool("offline_remote_control_cache") == true
        val annotTags = annotations?.arr("tags")
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        val isProactiveExcluded = "proactive_chat" in annotTags ||
            ("proactive" in annotTags && "proactive_acted" !in annotTags)

        // Matching live Antigravity (`ko(a)` / `_.rBc(a)`): only `markedAsUnread == true` forces
        // unread; `markedAsUnread == false` (written whenever a chat was previously marked read)
        // MUST fall through to `lastModifiedTime > lastUserViewTime` so subsequent replies surface.
        val explicitMarkedAsUnread = obj.bool("markedAsUnread") == true ||
            obj.bool("marked_as_unread") == true ||
            annotations?.bool("markedAsUnread") == true ||
            annotations?.bool("marked_as_unread") == true ||
            trajMeta?.bool("markedAsUnread") == true
        val explicitUnread = listOf(
            obj.bool("isUnread"),
            obj.bool("unread"),
            obj.bool("hasUnread"),
            obj.bool("hasUnreadMessages"),
            obj.bool("hasUnseenUpdates"),
            obj.bool("unseen"),
            annotations?.bool("isUnread"),
            annotations?.bool("unread"),
            annotations?.bool("hasUnread"),
            trajMeta?.bool("unread"),
            trajMeta?.bool("isUnread"),
        ).firstOrNull { it != null }

        val isPinned = obj.bool("isPinned")
            ?: annotations?.bool("pinned")
            ?: annotations?.bool("isPinned")
            ?: false
        val isArchived = obj.bool("isArchived")
            ?: annotations?.bool("archived")
            ?: annotations?.bool("isArchived")
            ?: false

        val lastModifiedEpochMs = parseProtoTimestampEpochMs(obj["lastModifiedTime"])
        val isUnread = when {
            isArchived || offlineRemoteControlCache || isProactiveExcluded -> false
            status == CortexStepStatus.IN_PROGRESS ||
                status == CortexStepStatus.PENDING ||
                notFullyIdle ||
                hasRunningSubagents ||
                backgroundTaskCount > 0 -> false
            explicitMarkedAsUnread -> true
            explicitUnread != null -> explicitUnread
            isCloud && lastModifiedEpochMs != null && lastModifiedEpochMs > 0L ->
                ((lastModifiedEpochMs / 1000L) * 1000L) > (lastViewedEpochMs ?: 0L) ||
                    status == CortexStepStatus.WAITING
            updatedEpochMs != null && lastViewedEpochMs != null ->
                (updatedEpochMs - lastViewedEpochMs) > 500L ||
                    status == CortexStepStatus.WAITING
            else -> statusRaw.equals("CASCADE_RUN_STATUS_DONE", ignoreCase = true) ||
                status == CortexStepStatus.WAITING
        }
        val permissionPreset = parseAgentPermissionPreset(
            annotations?.get("permissionPreset")
                ?: annotations?.get("permission_preset")
                ?: obj["permissionPreset"]
                ?: obj["permission_preset"],
        )

        val explicitSubtitle = obj.str("statusSubtitle") ?: obj.str("subtitle")
        val subtitle = buildLiveStatusSubtitle(
            status = status,
            stepCount = stepCount,
            isUnread = isUnread,
            explicitSubtitle = explicitSubtitle,
            isBackgroundWorking = isBackgroundWorking,
            backgroundTaskCount = backgroundTaskCount,
            hasRunningSubagents = hasRunningSubagents,
        )

        val hasAuthoritativeAnnotations = authoritativeAnnotations ||
            annotations != null ||
            obj.containsKey("isPinned") ||
            obj.containsKey("isArchived")

        val summaryPreview = run {
            val notifyObj = obj.obj("latestNotifyUserStep")?.obj("step")?.obj("notifyUser")
                ?: obj.obj("latestNotifyUserStep")?.obj("step")?.obj("notify_user")
            val rawPreview = nonEmpty(obj.str("lastMessagePreview"))
                ?: nonEmpty(obj.str("last_message_preview"))
                ?: nonEmpty(notifyObj?.str("notificationContent"))
                ?: nonEmpty(notifyObj?.str("notification_content"))
                ?: nonEmpty(notifyObj?.str("message"))
                ?: nonEmpty(notifyObj?.str("reviewContent"))
                ?: nonEmpty(notifyObj?.str("review_content"))
            rawPreview?.lineSequence()
                ?.map { it.trim().trimStart('#', '*', '-', '>', '`', ' ').replace("**", "").replace("`", "").trim() }
                ?.firstOrNull { it.isNotEmpty() }
                ?.let { CascadeSummaryTitleResolver.cleanSingleLine(it) }
                ?.let { CascadeSummaryTitleResolver.truncateTitle(it, maxLength = 140) }
        }

        val decoded = CascadeSummary(
            cascadeId = cascadeId,
            title = title,
            projectSlug = slug.ifEmpty { AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME },
            workspaceUri = uri,
            branchName = branch,
            status = status,
            stepCount = stepCount,
            currentStepIndex = obj.int("stepIndex") ?: max(1, stepCount),
            totalSteps = obj.int("stepTotal") ?: max(1, stepCount),
            // Not sent: 0, so the lists show no time. Now would be a time that is not true.
            updatedAtEpochMs = updatedEpochMs ?: 0L,
            statusSubtitle = subtitle,
            isPinned = isPinned,
            isArchived = isArchived,
            isUnread = isUnread,
            pendingInteractionTitle = nonEmpty(obj.str("pendingInteractionTitle"))
                ?: nonEmpty(obj.str("pendingCommand"))
                ?: summaryWaitingSteps.lastOrNull()?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
                ?: summaryRequestedInteraction?.let { req ->
                    nonEmpty(req.runCommand?.proposedCommandLine)
                        ?: nonEmpty(req.askQuestion?.question)
                        ?: req.permission?.let { "${it.action}(${it.target})" }
                        ?: nonEmpty(req.filePermission?.absolutePathUri)
                        ?: nonEmpty(req.mcpToolName)
                        ?: nonEmpty(req.rawSummary)
                },
            lastMessagePreview = summaryPreview,
            totalAdditions = obj.int("diffAdditions") ?: obj.int("totalAdditions") ?: 0,
            totalDeletions = obj.int("diffDeletions") ?: obj.int("totalDeletions") ?: 0,
            isCloud = isCloud,
            cloudProjectId = cloudProjectId,
            localProjectId = localProjectId,
            originInstanceUuid = originInstanceUuid,
            originHostName = if (isCloud) "Antigravity" else originHostName,
            lastUserViewTimeEpochMs = lastViewedEpochMs,
            permissionPreset = permissionPreset,
            hasResolvedTitle = hasResolvedTitle,
            trajectoryId = resolvedTrajectoryId,
            pendingWaitingSteps = summaryWaitingSteps,
            blockedSubagentCount = summaryWaitingSteps.count { it.isSubagentWaitingStep },
            notFullyIdle = notFullyIdle,
            hasActivity = hasActivity,
            hasRunningSubagents = hasRunningSubagents,
            backgroundTaskCount = backgroundTaskCount,
            hasAuthoritativeAnnotations = hasAuthoritativeAnnotations,
            hasExplicitStatus = hasRawStatusField || status != CortexStepStatus.UNSPECIFIED,
            // Only Jetbox (authoritativeActivityState=true) is authoritative for proto3 omitted
            // default activity fields (notFullyIdle=false, backgroundTaskCount=0). Setting this
            // from `hasExplicitActivityField` on GetAllCascadeTrajectories creates a one-way ratchet:
            // true/positive values lock hasAuthoritativeActivityState=true, while subsequent
            // GetAllCascadeTrajectories responses omit false/0 and can never clear them.
            hasAuthoritativeActivityState = authoritativeActivityState,
            isMarkedAsUnread = explicitMarkedAsUnread,
        )
        if (!forceCloud) return decoded
        // Ignore echoed local `file://` workspaces from servers that do not filter by `backend`,
        // while keeping Cloud `No Project` / UUID sessions (`workspaceUri.isEmpty()`) and forcing `isCloud = true`.
        if (decoded.workspaceUri.isNotEmpty() &&
            !AntigravityCloudDetector.isPlaygroundScratchUri(decoded.workspaceUri) &&
            !decoded.isCloud &&
            decoded.cloudProjectId.isNullOrEmpty()
        ) {
            return null
        }
        return decoded.copy(
            isCloud = true,
            originHostName = "Antigravity",
        )
    }

    private fun extractSummaryStepUserPrompt(wrapper: JsonObject?): String? {
        if (wrapper == null) return null
        val stepObj = wrapper.obj("step") ?: wrapper
        val userInput = stepObj.obj("userInput") ?: return null
        val direct = userInput.str("userResponse")
            ?: userInput.str("query")
            ?: userInput.str("text")
        if (!direct.isNullOrBlank()) return direct
        val items = userInput.arr("items") ?: return null
        return items.firstNotNullOfOrNull { el ->
            val itemObj = el as? JsonObject ?: return@firstNotNullOfOrNull null
            itemObj.str("text")?.takeIf { it.isNotBlank() }
        }
    }

    public fun decodeWaitingStepsArray(
        arr: JsonArray?,
        ownerCascadeId: String,
        targetCascadeId: String?,
        defaultTrajectoryId: String?,
        subagentRole: String? = null,
        subagentTypeName: String? = null,
        nowEpochMs: Long = currentTimeMillis(),
    ): List<CascadeStep> {
        if (arr == null || arr.isEmpty()) return emptyList()
        val out = ArrayList<CascadeStep>(arr.size)
        for ((idx, el) in arr.withIndex()) {
            val wrapper = el as? JsonObject ?: continue
            val stepObj = wrapper.obj("step") ?: wrapper
            val explicitIdx = wrapper.int("stepIndex")
                ?: wrapper.int("step_index")
                ?: stepObj.int("stepIndex")
                ?: stepObj.int("step_index")
                ?: idx
            val decoded = decodeJsonStep(
                element = stepObj,
                cascadeId = ownerCascadeId,
                fallbackIndex = explicitIdx,
                nowEpochMs = nowEpochMs,
            ) ?: continue
            val effectiveTargetCascadeId = decoded.sourceCascadeId?.takeIf { it.isNotBlank() }
                ?: targetCascadeId?.takeIf { it.isNotBlank() }
            val effectiveTrajectoryId = decoded.sourceTrajectoryId?.takeIf { it.isNotBlank() }
                ?: defaultTrajectoryId?.takeIf { it.isNotBlank() }
            val effectiveStepIndex = decoded.sourceStepIndex ?: explicitIdx
            val normalizedStatus = if (decoded.isWaitingForUser) decoded.status else CortexStepStatus.WAITING
            out.add(
                decoded.copy(
                    cascadeId = ownerCascadeId,
                    stepIndex = explicitIdx,
                    status = normalizedStatus,
                    sourceCascadeId = effectiveTargetCascadeId,
                    sourceTrajectoryId = effectiveTrajectoryId,
                    sourceStepIndex = effectiveStepIndex,
                    subagentRole = decoded.subagentRole ?: subagentRole,
                    subagentTypeName = decoded.subagentTypeName ?: subagentTypeName,
                )
            )
        }
        return out
    }

    public fun decodeChildWaitingSummary(
        childCascadeId: String,
        value: JsonElement,
        nowEpochMs: Long = currentTimeMillis(),
    ): ChildWaitingSummaryUpdate? {
        val obj = value as? JsonObject ?: return null
        val annotations = obj.obj("annotations") ?: obj.obj("conversationAnnotations")
        val trajMeta = obj.obj("trajectoryMetadata") ?: obj.obj("trajectory_metadata")
        val sourceMetadata = obj.obj("sourceMetadata") ?: obj.obj("source_metadata")
        val containers = listOfNotNull(obj, trajMeta, sourceMetadata, annotations)
        val parentCascadeId = containers.firstNotNullOfOrNull { container ->
            nonEmpty(container.str("parentConversationId"))
                ?: nonEmpty(container.str("parent_conversation_id"))
                ?: nonEmpty(container.str("parentCascadeId"))
                ?: nonEmpty(container.str("parent_cascade_id"))
        } ?: return null
        val rootCascadeId = containers.firstNotNullOfOrNull { container ->
            nonEmpty(container.str("rootConversationId"))
                ?: nonEmpty(container.str("root_conversation_id"))
                ?: nonEmpty(container.str("rootCascadeId"))
                ?: nonEmpty(container.str("root_cascade_id"))
        }
        val subagentSpec = trajMeta?.obj("subagentSpec")
            ?: trajMeta?.obj("subagent_spec")
            ?: obj.obj("subagentSpec")
            ?: obj.obj("subagent_spec")
        val subagentTypeName = nonEmpty(subagentSpec?.str("typeName"))
            ?: nonEmpty(subagentSpec?.str("type_name"))
        val subagentRole = nonEmpty(subagentSpec?.str("role"))
            ?: nonEmpty(obj.str("summary"))
            ?: subagentTypeName
        val childTrajectoryId = nonEmpty(obj.str("trajectoryId"))
            ?: nonEmpty(obj.str("trajectory_id"))
            ?: childCascadeId
        val isKilled = obj.bool("killed") == true ||
            obj.bool("deleted") == true ||
            obj.bool("isDeleted") == true
        val statusEl = obj["status"] ?: obj["runStatus"] ?: obj["cascadeRunStatus"]
        val statusRaw = (statusEl as? JsonPrimitive)?.contentOrNull ?: ""
        val status = when (val code = (statusEl as? JsonPrimitive)?.fastIntOrNull()) {
            null -> if (statusRaw.isNotEmpty()) CortexStepStatus.fromJsonName(statusRaw) else CortexStepStatus.UNSPECIFIED
            else -> CortexStepStatus.fromCascadeRunStatusCode(code)
        }
        val waitingSteps = if (isKilled || status == CortexStepStatus.CANCELLED || status == CortexStepStatus.ERROR) {
            emptyList()
        } else {
            decodeWaitingStepsArray(
                arr = obj.arr("waitingSteps") ?: obj.arr("waiting_steps"),
                ownerCascadeId = rootCascadeId ?: parentCascadeId,
                targetCascadeId = childCascadeId,
                defaultTrajectoryId = childTrajectoryId,
                subagentRole = subagentRole,
                subagentTypeName = subagentTypeName,
                nowEpochMs = nowEpochMs,
            )
        }
        val childNotFullyIdle = !isKilled && (
            obj.bool("notFullyIdle") == true || obj.bool("not_fully_idle") == true
            )
        val childActivelyRunning = !isKilled &&
            status != CortexStepStatus.CANCELLED &&
            status != CortexStepStatus.ERROR &&
            (childNotFullyIdle ||
                status == CortexStepStatus.IN_PROGRESS ||
                status == CortexStepStatus.PENDING ||
                obj.bool("hasRunningSubagents") == true ||
                obj.bool("has_running_subagents") == true)
        val isTerminal = isKilled ||
            (waitingSteps.isEmpty() && !childActivelyRunning) ||
            status == CortexStepStatus.DONE ||
            status == CortexStepStatus.CANCELLED ||
            status == CortexStepStatus.ERROR
        return ChildWaitingSummaryUpdate(
            childCascadeId = childCascadeId,
            parentCascadeId = parentCascadeId,
            rootCascadeId = rootCascadeId,
            subagentRole = subagentRole,
            subagentTypeName = subagentTypeName,
            waitingSteps = waitingSteps,
            isTerminalOrCleared = isTerminal,
            isChildActivelyRunning = childActivelyRunning,
        )
    }

    public fun rollUpChildWaitingStepsOntoSummaries(
        summaries: List<CascadeSummary>,
        childUpdates: List<ChildWaitingSummaryUpdate>,
    ): List<CascadeSummary> {
        if (summaries.isEmpty() || childUpdates.isEmpty()) return summaries
        val waitingChildrenByParent = linkedMapOf<String, MutableList<ChildWaitingSummaryUpdate>>()
        val runningChildrenByParent = linkedMapOf<String, MutableSet<String>>()
        for (child in childUpdates) {
            if (child.isTerminalOrCleared) continue
            val parentKeys = buildList {
                add(child.parentCascadeId)
                child.rootCascadeId?.takeIf { it.isNotBlank() && it != child.parentCascadeId }?.let { add(it) }
            }
            if (child.waitingSteps.isNotEmpty()) {
                for (key in parentKeys) {
                    waitingChildrenByParent.getOrPut(key) { mutableListOf() }.add(child)
                }
            }
            if (child.isChildActivelyRunning) {
                for (key in parentKeys) {
                    runningChildrenByParent.getOrPut(key) { linkedSetOf() }.add(child.childCascadeId)
                }
            }
        }
        if (waitingChildrenByParent.isEmpty() && runningChildrenByParent.isEmpty()) return summaries

        return summaries.map { summary ->
            val matchingWaiting = waitingChildrenByParent.entries
                .filter { (parentKey, _) ->
                    parentKey == summary.cascadeId ||
                        AntigravityCloudDetector.matchesCascadeIdentifier(parentKey, summary.cascadeId)
                }
                .flatMap { it.value }
                .distinctBy { it.childCascadeId }
            val hasActiveChildSubagent = runningChildrenByParent.entries.any { (parentKey, childIds) ->
                childIds.isNotEmpty() && (
                    parentKey == summary.cascadeId ||
                        AntigravityCloudDetector.matchesCascadeIdentifier(parentKey, summary.cascadeId)
                    )
            }
            val nextHasRunningSubagents = summary.hasRunningSubagents || hasActiveChildSubagent
            if (matchingWaiting.isEmpty()) {
                if (!hasActiveChildSubagent || summary.hasRunningSubagents) return@map summary
                val nextUnread = if (summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED) {
                    summary.isUnread
                } else {
                    false
                }
                return@map summary.copy(
                    hasRunningSubagents = true,
                    isUnread = nextUnread,
                    statusSubtitle = buildLiveStatusSubtitle(
                        status = summary.status,
                        stepCount = summary.stepCount,
                        isUnread = nextUnread,
                        isBackgroundWorking = false,
                        backgroundTaskCount = summary.backgroundTaskCount,
                        hasRunningSubagents = true,
                    ),
                )
            }

            val mergedByKey = linkedMapOf<String, CascadeStep>()
            for (existing in summary.pendingWaitingSteps) {
                mergedByKey[existing.waitingInteractionKey] = existing
            }
            for (child in matchingWaiting) {
                for (ws in child.waitingSteps) {
                    val normalized = if (ws.cascadeId != summary.cascadeId) ws.copy(cascadeId = summary.cascadeId) else ws
                    mergedByKey[normalized.waitingInteractionKey] = normalized
                }
            }
            val mergedWaiting = mergedByKey.values.toList()
            val blockedSubagentCount = matchingWaiting.size
            val nextStatus = if (summary.status != CortexStepStatus.ERROR &&
                summary.status != CortexStepStatus.CANCELLED &&
                summary.status != CortexStepStatus.BLOCKED
            ) {
                CortexStepStatus.WAITING
            } else {
                summary.status
            }
            val preview = summary.pendingInteractionTitle?.takeIf { it.isNotBlank() }
                ?: mergedWaiting.lastOrNull()?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
            summary.copy(
                status = nextStatus,
                isUnread = true,
                pendingInteractionTitle = preview,
                statusSubtitle = buildLiveStatusSubtitle(
                    status = nextStatus,
                    stepCount = summary.stepCount,
                    isUnread = true,
                    explicitSubtitle = null,
                ),
                pendingWaitingSteps = mergedWaiting,
                blockedSubagentCount = maxOf(summary.blockedSubagentCount, blockedSubagentCount),
                hasRunningSubagents = nextHasRunningSubagents,
            )
        }
    }

    public fun decodeTrajectorySummariesResponseDetailed(
        responseObj: JsonObject,
        nowEpochMs: Long = currentTimeMillis(),
        forceCloud: Boolean = false,
        originInstanceUuid: String? = null,
        originHostName: String? = null,
        authoritativeAnnotations: Boolean = true,
    ): DecodedTrajectorySummariesResult {
        val summaries = mutableListOf<CascadeSummary>()
        val childUpdates = mutableListOf<ChildWaitingSummaryUpdate>()
        val hiddenIds = linkedSetOf<String>()

        val summaryMap = responseObj["trajectorySummaries"] as? JsonObject
        if (summaryMap != null) {
            for ((cid, value) in summaryMap.entries) {
                decodeChildWaitingSummary(cid, value, nowEpochMs)?.let { childUpdates.add(it) }
                if (isHiddenInternalSummaryElement(value)) {
                    hiddenIds.add(cid)
                    continue
                }
                decodeTrajectorySummaryEntry(
                    cascadeId = cid,
                    value = value,
                    nowEpochMs = nowEpochMs,
                    forceCloud = forceCloud,
                    originInstanceUuid = originInstanceUuid,
                    originHostName = originHostName,
                    authoritativeAnnotations = authoritativeAnnotations,
                )?.let { summaries.add(it) }
            }
        } else {
            val list = responseObj["trajectories"] as? JsonArray
            list?.forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val cid = (obj["cascadeId"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
                decodeChildWaitingSummary(cid, obj, nowEpochMs)?.let { childUpdates.add(it) }
                if (isHiddenInternalSummaryElement(obj)) {
                    hiddenIds.add(cid)
                    return@forEach
                }
                decodeTrajectorySummaryEntry(
                    cascadeId = cid,
                    value = obj,
                    nowEpochMs = nowEpochMs,
                    forceCloud = forceCloud,
                    originInstanceUuid = originInstanceUuid,
                    originHostName = originHostName,
                    authoritativeAnnotations = authoritativeAnnotations,
                )?.let { summaries.add(it) }
            }
        }

        val rolledUp = rollUpChildWaitingStepsOntoSummaries(summaries, childUpdates)
            .sortedWith(compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId })
        return DecodedTrajectorySummariesResult(
            summaries = rolledUp,
            childWaitingUpdates = childUpdates,
            hiddenCascadeIds = hiddenIds,
        )
    }

    public fun decodeTrajectorySummariesResponse(
        responseObj: JsonObject,
        nowEpochMs: Long = currentTimeMillis(),
        forceCloud: Boolean = false,
        originInstanceUuid: String? = null,
        originHostName: String? = null,
        authoritativeAnnotations: Boolean = true,
    ): Pair<List<CascadeSummary>, List<ChildWaitingSummaryUpdate>> {
        val detailed = decodeTrajectorySummariesResponseDetailed(
            responseObj = responseObj,
            nowEpochMs = nowEpochMs,
            forceCloud = forceCloud,
            originInstanceUuid = originInstanceUuid,
            originHostName = originHostName,
            authoritativeAnnotations = authoritativeAnnotations,
        )
        return detailed.summaries to detailed.childWaitingUpdates
    }

    // Desktop Jetbox also publishes CLI summaries whose steps live in the separate CLI store.
    // Use the source enum (CortexTrajectorySource.CLI = 17), never the title or project name.
    private fun isCliSummary(entry: JsonObject): Boolean =
        entry.int("source") == 17 || entry.str("source") == "CORTEX_TRAJECTORY_SOURCE_CLI"

    public fun decodeJetboxSummariesEvent(
        obj: JsonObject,
        nowEpochMs: Long = currentTimeMillis(),
        forceCloud: Boolean = false,
        originInstanceUuid: String? = null,
        originHostName: String? = null,
    ): JetboxDecodedEvent {
        val summaries = mutableListOf<CascadeSummary>()
        val removedIds = linkedSetOf<String>()
        val childUpdates = mutableListOf<ChildWaitingSummaryUpdate>()
        var rawEntryCount = 0

        fun skipCli(cid: String, entry: JsonObject): Boolean {
            if (forceCloud || !isCliSummary(entry)) return false
            removedIds.add(cid) // Evict previously cached rows even on a partial snapshot.
            return true
        }

        // Format 1: Native Jetbox `{"updates": {"<id>": {...}}, "removedCascadeIds": [...]}` or `trajectorySummaries`
        val updatesMap = obj.obj("updates") ?: obj.obj("trajectorySummaries")
        if (updatesMap != null) {
            rawEntryCount += updatesMap.size
            for ((cid, entry) in updatesMap) {
                val entryObj = entry as? JsonObject ?: continue
                if (skipCli(cid, entryObj)) continue
                decodeChildWaitingSummary(cid, entry, nowEpochMs)?.let { childUpdates.add(it) }
                if (entryObj.bool("killed") == true &&
                    (entryObj.str("status") ?: "").contains("UNSPECIFIED")
                ) {
                    removedIds.add(cid)
                    continue
                }
                if (isHiddenInternalSummaryElement(entry)) {
                    removedIds.add(cid)
                    continue
                }
                decodeTrajectorySummaryEntry(
                    cascadeId = cid,
                    value = entry,
                    nowEpochMs = nowEpochMs,
                    forceCloud = forceCloud,
                    originInstanceUuid = originInstanceUuid,
                    originHostName = originHostName,
                    authoritativeActivityState = true,
                )?.let { summaries.add(it) }
            }
        }

        // Format 2: Companion / mock `{"summaries": [...]}` or `{"trajectories": [...]}`
        val arrayEntries = obj.arr("summaries") ?: obj.arr("trajectories")
        if (arrayEntries != null) {
            rawEntryCount += arrayEntries.size
            arrayEntries.forEach { item ->
                val itemObj = item as? JsonObject ?: return@forEach
                val cid = itemObj.str("cascadeId") ?: return@forEach
                if (skipCli(cid, itemObj)) return@forEach
                decodeChildWaitingSummary(cid, itemObj, nowEpochMs)?.let { childUpdates.add(it) }
                if (isHiddenInternalSummaryElement(itemObj)) {
                    removedIds.add(cid)
                    return@forEach
                }
                decodeTrajectorySummaryEntry(
                    cascadeId = cid,
                    value = itemObj,
                    nowEpochMs = nowEpochMs,
                    forceCloud = forceCloud,
                    originInstanceUuid = originInstanceUuid,
                    originHostName = originHostName,
                    authoritativeActivityState = true,
                )?.let { summaries.add(it) }
            }
        }

        // Format 3: Companion / mock single delta `{"delta": {"cascadeId": ..., "status": ...}}`
        obj.obj("delta")?.let { deltaObj ->
            val cid = deltaObj.str("cascadeId")
            if (!cid.isNullOrEmpty()) {
                rawEntryCount += 1
                if (skipCli(cid, deltaObj)) return@let
                decodeChildWaitingSummary(cid, deltaObj, nowEpochMs)?.let { childUpdates.add(it) }
                if (isHiddenInternalSummaryElement(deltaObj)) {
                    removedIds.add(cid)
                } else {
                    decodeTrajectorySummaryEntry(
                        cascadeId = cid,
                        value = deltaObj,
                        nowEpochMs = nowEpochMs,
                        forceCloud = forceCloud,
                        originInstanceUuid = originInstanceUuid,
                        originHostName = originHostName,
                        authoritativeActivityState = true,
                    )?.let { summaries.add(it) }
                }
            }
        }

        (obj.arr("removedCascadeIds") ?: obj.arr("deletes"))?.forEach { el ->
            (el as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { removedIds.add(it) }
        }
        val rolledUp = rollUpChildWaitingStepsOntoSummaries(summaries, childUpdates)
        return JetboxDecodedEvent(
            summaries = rolledUp,
            removedCascadeIds = removedIds.toList(),
            childWaitingUpdates = childUpdates,
            rawEntryCount = rawEntryCount,
        )
    }

    public data class AgentStateStepsUpdate(
        public val steps: List<CascadeStep> = emptyList(),
        public val totalLength: Int? = null,
        public val hasMainTrajectoryUpdate: Boolean = false,
        public val runStatus: String? = null,
        public val mainWaitingSteps: List<CascadeStep> = emptyList(),
        public val hasMainWaitingStepsField: Boolean = false,
        public val subtrajectoryWaitingStepsByKey: Map<String, List<CascadeStep>> = emptyMap(),
        public val hasSubtrajectoryUpdates: Boolean = false,
        public val pendingAgentMessages: List<PendingAgentMessage> = emptyList(),
        public val pendingAgentMessagesIndices: List<Int> = emptyList(),
        public val pendingAgentMessagesTotalLength: Int? = null,
        public val hasPendingAgentMessagesUpdate: Boolean = false,
        public val artifactSnapshots: List<ArtifactSnapshot> = emptyList(),
        public val artifactSnapshotsIndices: List<Int> = emptyList(),
        public val artifactSnapshotsTotalLength: Int? = null,
        public val hasArtifactSnapshotsUpdate: Boolean = false,
        public val trajectoryFileDiffs: List<FilePatchDiff> = emptyList(),
        public val trajectoryFileDiffsIndices: List<Int> = emptyList(),
        public val trajectoryFileDiffsTotalLength: Int? = null,
        public val hasTrajectoryFileDiffsUpdate: Boolean = false,
    )

    /**
     * Decodes a `StreamAgentStateUpdatesResponse` frame (`update.mainTrajectoryUpdate.stepsUpdate`
     * with sparse `indices`, `steps`, and `totalLength`, plus `mainTrajectoryUpdate.waitingSteps`
     * and `subtrajectoryUpdates` for subagent approvals).
     */
    public fun decodeAgentStateStepsUpdate(
        obj: JsonObject,
        cascadeId: String,
        nowEpochMs: Long = currentTimeMillis(),
        requestedStartIndex: Int? = null,
    ): AgentStateStepsUpdate {
        val updateObj = obj.obj("update")
            ?: obj.obj("agentStateUpdate")
            ?: obj.obj("agent_state_update")
            ?: obj.obj("stateUpdate")
            ?: obj.obj("state_update")
            ?: obj
        val runStatus = nonEmpty(updateObj.str("status"))
            ?: nonEmpty(updateObj.str("executableStatus"))
            ?: nonEmpty(updateObj.str("executable_status"))
        val mainTrajectoryId = nonEmpty(updateObj.str("trajectoryId"))
            ?: nonEmpty(updateObj.str("trajectory_id"))

        val mainTraj = updateObj.obj("mainTrajectoryUpdate")
            ?: updateObj.obj("main_trajectory_update")
            ?: updateObj.obj("mainTrajectory")
            ?: updateObj.obj("main_trajectory")
        val stepsUpdate = mainTraj?.obj("stepsUpdate")
            ?: mainTraj?.obj("steps_update")
            ?: updateObj.obj("stepsUpdate")
            ?: updateObj.obj("steps_update")
        val nestedTraj = mainTraj?.obj("trajectory") ?: updateObj.obj("trajectory")

        val hasMainTrajectoryUpdate = mainTraj != null || stepsUpdate != null ||
            nestedTraj != null || updateObj.arr("steps") != null

        val rawSteps = stepsUpdate?.arr("steps")
            ?: stepsUpdate?.arr("stepUpdates")
            ?: stepsUpdate?.arr("step_updates")
            ?: nestedTraj?.arr("steps")
            ?: mainTraj?.arr("steps")
            ?: updateObj.arr("steps")
            ?: JsonArray(emptyList())

        val indices = stepsUpdate?.arr("indices")
            ?.mapNotNull { el ->
                val prim = el as? JsonPrimitive ?: return@mapNotNull null
                prim.fastIntOrNull()
            }
            .orEmpty()

        val pageBounds = stepsUpdate?.obj("pageBounds") ?: stepsUpdate?.obj("page_bounds")
        val explicitBaseOffset = stepsUpdate?.int("offset")
            ?: stepsUpdate?.int("startIndex")
            ?: stepsUpdate?.int("start_index")
            ?: stepsUpdate?.int("stepOffset")
            ?: stepsUpdate?.int("step_offset")
            ?: pageBounds?.int("startIndex")
            ?: pageBounds?.int("start_index")

        val totalLength = stepsUpdate?.int("totalLength")
            ?: stepsUpdate?.int("total_length")
            ?: mainTraj?.int("totalLength")
            ?: mainTraj?.int("total_length")
            ?: nestedTraj?.int("totalLength")
            ?: nestedTraj?.int("total_length")
            ?: updateObj.int("totalLength")
            ?: updateObj.int("total_length")

        val useExplicitIndices = indices.isNotEmpty() && indices.size == rawSteps.size
        val resolvedBaseOffset: Int? = when {
            useExplicitIndices -> 0
            explicitBaseOffset != null -> explicitBaseOffset
            requestedStartIndex != null && requestedStartIndex > 0 -> {
                when {
                    totalLength != null && rawSteps.size == totalLength -> 0
                    totalLength == null || requestedStartIndex + rawSteps.size <= totalLength -> requestedStartIndex
                    else -> null
                }
            }
            requestedStartIndex != null && requestedStartIndex < 0 -> {
                when {
                    totalLength != null && rawSteps.size == totalLength -> 0
                    totalLength != null -> maxOf(0, totalLength - rawSteps.size)
                    else -> null
                }
            }
            else -> 0
        }

        val decoded = ArrayList<CascadeStep>(rawSteps.size)
        if (resolvedBaseOffset != null) {
            rawSteps.forEachIndexed { idx, stepEl ->
                val targetIdx = if (useExplicitIndices) indices[idx] else (resolvedBaseOffset + idx)
                decodeJsonStep(
                    element = stepEl,
                    cascadeId = cascadeId,
                    fallbackIndex = targetIdx,
                    nowEpochMs = nowEpochMs,
                )?.let { step ->
                    val normalized = if (useExplicitIndices && step.stepIndex != targetIdx) {
                        step.copy(stepIndex = targetIdx)
                    } else {
                        step
                    }
                    decoded.add(normalized)
                }
            }
        }

        val mainWaitingArr = mainTraj?.arr("waitingSteps")
            ?: mainTraj?.arr("waiting_steps")
            ?: updateObj.arr("waitingSteps")
            ?: updateObj.arr("waiting_steps")
        val hasMainWaitingStepsField = mainWaitingArr != null ||
            (mainTraj?.containsKey("waitingSteps") == true) ||
            (mainTraj?.containsKey("waiting_steps") == true)
        val mainWaitingSteps = decodeWaitingStepsArray(
            arr = mainWaitingArr,
            ownerCascadeId = cascadeId,
            targetCascadeId = cascadeId,
            defaultTrajectoryId = mainTrajectoryId,
            subagentRole = null,
            subagentTypeName = null,
            nowEpochMs = nowEpochMs,
        )

        val subtrajMap = updateObj.obj("subtrajectoryUpdates")
            ?: updateObj.obj("subtrajectory_updates")
        val subtrajWaitingByKey = linkedMapOf<String, List<CascadeStep>>()
        if (subtrajMap != null) {
            for ((subKey, subEl) in subtrajMap.entries) {
                val subObj = subEl as? JsonObject ?: continue
                val subMeta = subObj.obj("metadata")
                val subSpec = subMeta?.obj("subagentSpec") ?: subMeta?.obj("subagent_spec")
                val subTypeName = nonEmpty(subSpec?.str("typeName")) ?: nonEmpty(subSpec?.str("type_name"))
                val subRole = nonEmpty(subSpec?.str("role")) ?: subTypeName
                val subParentId = nonEmpty(subMeta?.str("parentConversationId"))
                    ?: nonEmpty(subMeta?.str("parent_conversation_id"))
                    ?: nonEmpty(subMeta?.str("rootConversationId"))
                    ?: nonEmpty(subMeta?.str("root_conversation_id"))
                val subTargetCascadeId = if (subParentId != null) subKey else null
                val effectiveSubTypeName = subTypeName
                    ?: if (subRole == null && subTargetCascadeId == null) "subagent" else null
                val subStatusRaw = nonEmpty(subObj.str("status"))
                val subStatus = subStatusRaw?.let { CortexStepStatus.fromJsonName(it) }
                val subKilledOrIdle = subObj.bool("killed") == true ||
                    subObj.bool("fullyIdle") == true ||
                    subObj.bool("fully_idle") == true ||
                    subStatus == CortexStepStatus.DONE ||
                    subStatus == CortexStepStatus.CANCELLED ||
                    subStatus == CortexStepStatus.ERROR
                if (subKilledOrIdle) {
                    subtrajWaitingByKey[subKey] = emptyList()
                    continue
                }
                val explicitSubWaiting = decodeWaitingStepsArray(
                    arr = subObj.arr("waitingSteps") ?: subObj.arr("waiting_steps"),
                    ownerCascadeId = cascadeId,
                    targetCascadeId = subTargetCascadeId,
                    defaultTrajectoryId = subKey,
                    subagentRole = subRole,
                    subagentTypeName = effectiveSubTypeName,
                    nowEpochMs = nowEpochMs,
                )
                if (explicitSubWaiting.isNotEmpty()) {
                    subtrajWaitingByKey[subKey] = explicitSubWaiting
                    continue
                }
                // Fallback: scan subtrajectory stepsUpdate when host omits explicit waitingSteps
                val subStepsUpdate = subObj.obj("stepsUpdate") ?: subObj.obj("steps_update")
                val subRawSteps = subStepsUpdate?.arr("steps") ?: subObj.arr("steps")
                val subIndices = subStepsUpdate?.arr("indices")?.mapNotNull { el ->
                    val prim = el as? JsonPrimitive ?: return@mapNotNull null
                    prim.fastIntOrNull()
                }.orEmpty()
                val scannedWaiting = mutableListOf<CascadeStep>()
                if (subRawSteps != null) {
                    val useSubIdx = subIndices.isNotEmpty() && subIndices.size == subRawSteps.size
                    subRawSteps.forEachIndexed { idx, sEl ->
                        val targetIdx = if (useSubIdx) subIndices[idx] else idx
                        val s = decodeJsonStep(sEl, cascadeId, targetIdx, nowEpochMs) ?: return@forEachIndexed
                        if (s.isWaitingForUser) {
                            scannedWaiting.add(
                                s.copy(
                                    cascadeId = cascadeId,
                                    stepIndex = targetIdx,
                                    sourceCascadeId = s.sourceCascadeId ?: subTargetCascadeId,
                                    sourceTrajectoryId = s.sourceTrajectoryId ?: subKey,
                                    sourceStepIndex = s.sourceStepIndex ?: targetIdx,
                                    subagentRole = s.subagentRole ?: subRole,
                                    subagentTypeName = s.subagentTypeName ?: effectiveSubTypeName,
                                )
                            )
                        }
                    }
                }
                val hasSubWaitingField = subObj.containsKey("waitingSteps") ||
                    subObj.containsKey("waiting_steps") ||
                    subRawSteps != null
                if (scannedWaiting.isNotEmpty() || hasSubWaitingField) {
                    subtrajWaitingByKey[subKey] = scannedWaiting
                }
            }
        }

        val pendingUpdateObj = updateObj.obj("pendingAgentMessagesUpdate")
            ?: updateObj.obj("pending_agent_messages_update")
        val hasPendingAgentMessagesUpdate = pendingUpdateObj != null
        val pendingIndices = mutableListOf<Int>()
        val pendingMessages = mutableListOf<PendingAgentMessage>()
        val pendingTotalLength = pendingUpdateObj?.int("totalLength")
            ?: pendingUpdateObj?.int("total_length")
        if (pendingUpdateObj != null) {
            val rawPendingArr = pendingUpdateObj.arr("pendingAgentMessages")
                ?: pendingUpdateObj.arr("pending_agent_messages")
                ?: JsonArray(emptyList())
            val rawPendingIndices = pendingUpdateObj.arr("indices")
                ?.mapNotNull { el -> (el as? JsonPrimitive)?.fastIntOrNull() }
                .orEmpty()
            val usePendingExplicitIndices = rawPendingIndices.size == rawPendingArr.size
            rawPendingArr.forEachIndexed { idx, msgEl ->
                val msgObj = msgEl as? JsonObject ?: return@forEachIndexed
                if (msgObj.bool("hideFromUser") == true || msgObj.bool("hide_from_user") == true) {
                    return@forEachIndexed
                }
                val msgId = nonEmpty(msgObj.str("id")).orEmpty()
                val recipient = nonEmpty(msgObj.str("recipient")).orEmpty()
                val effectiveCid = cascadeId.ifBlank { recipient }
                val strategyRaw = msgObj["deliveryStrategy"] ?: msgObj["delivery_strategy"]
                val parsedStrategy = when (val prim = strategyRaw as? JsonPrimitive) {
                    null -> MessageDeliveryStrategy.NEXT_INVOCATION
                    else -> prim.fastIntOrNull()?.let { MessageDeliveryStrategy.fromProtoInt(it) }
                        ?: MessageDeliveryStrategy.fromRawOrWire(prim.content)
                }
                val tsMs = parseProtoTimestampEpochMs(msgObj["timestamp"]) ?: 0L
                val stepPayloadEl = msgObj["stepPayload"] ?: msgObj["step_payload"]
                val decodedStep: CascadeStep? = when (stepPayloadEl) {
                    is JsonPrimitive -> {
                        val b64 = stepPayloadEl.content.trim()
                        val rawBytes = if (b64.isNotEmpty()) CloudRelayJspbCodec.decodeBase64Flexible(b64) else null
                        if (rawBytes != null && rawBytes.isNotEmpty()) {
                            ProtobufStepCodec.decodePendingAgentMessageStepPayload(rawBytes, effectiveCid)
                        } else {
                            null
                        }
                    }
                    is JsonObject -> decodeJsonStep(stepPayloadEl, effectiveCid, fallbackIndex = -1, nowEpochMs = nowEpochMs)
                    else -> null
                }
                val fallbackContent = nonEmpty(msgObj.str("content"))
                val built = ProtobufStepCodec.buildPendingAgentMessageFromDecoded(
                    id = msgId,
                    cascadeId = effectiveCid,
                    deliveryStrategy = parsedStrategy,
                    timestampMs = tsMs,
                    step = decodedStep,
                    fallbackContent = fallbackContent,
                ) ?: return@forEachIndexed
                pendingMessages.add(built)
                if (usePendingExplicitIndices) {
                    pendingIndices.add(rawPendingIndices[idx])
                }
            }
        }

        val artifactsUpdateObj = updateObj.obj("artifactSnapshotsUpdate")
            ?: updateObj.obj("artifact_snapshots_update")
        val hasArtifactSnapshotsUpdate = artifactsUpdateObj != null
        val artifactIndices = mutableListOf<Int>()
        val artifactSnapshots = mutableListOf<ArtifactSnapshot>()
        val artifactsTotalLength = artifactsUpdateObj?.int("totalLength")
            ?: artifactsUpdateObj?.int("total_length")
        if (artifactsUpdateObj != null) {
            val rawArtifactsArr = artifactsUpdateObj.arr("artifactSnapshots")
                ?: artifactsUpdateObj.arr("artifact_snapshots")
                ?: artifactsUpdateObj.arr("artifacts")
                ?: JsonArray(emptyList())
            val rawArtifactIndices = artifactsUpdateObj.arr("indices")
                ?.mapNotNull { el -> (el as? JsonPrimitive)?.fastIntOrNull() }
                .orEmpty()
            val useArtifactExplicitIndices = rawArtifactIndices.size == rawArtifactsArr.size
            rawArtifactsArr.forEachIndexed { idx, artEl ->
                val artObj = artEl as? JsonObject ?: return@forEachIndexed
                val parsed = V233RpcPayloadCodec.parseArtifactSnapshotObject(artObj) ?: return@forEachIndexed
                artifactSnapshots.add(parsed)
                if (useArtifactExplicitIndices) {
                    artifactIndices.add(rawArtifactIndices[idx])
                }
            }
        }

        val diffsUpdateObj = updateObj.obj("trajectoryFileDiffsUpdate")
            ?: updateObj.obj("trajectory_file_diffs_update")
        val hasTrajectoryFileDiffsUpdate = diffsUpdateObj != null
        val diffIndices = mutableListOf<Int>()
        val trajectoryFileDiffs = mutableListOf<FilePatchDiff>()
        val diffsTotalLength = diffsUpdateObj?.int("totalLength")
            ?: diffsUpdateObj?.int("total_length")
        if (diffsUpdateObj != null) {
            val rawDiffsArr = diffsUpdateObj.arr("trajectoryFileDiffs")
                ?: diffsUpdateObj.arr("trajectory_file_diffs")
                ?: diffsUpdateObj.arr("diffs")
                ?: JsonArray(emptyList())
            val rawDiffIndices = diffsUpdateObj.arr("indices")
                ?.mapNotNull { el -> (el as? JsonPrimitive)?.fastIntOrNull() }
                .orEmpty()
            val useDiffExplicitIndices = rawDiffIndices.size == rawDiffsArr.size
            rawDiffsArr.forEachIndexed { idx, diffEl ->
                val diffObj = diffEl as? JsonObject ?: return@forEachIndexed
                val parsed = V233RpcPayloadCodec.parseTrajectoryFileDiffObject(diffObj) ?: return@forEachIndexed
                trajectoryFileDiffs.add(parsed)
                if (useDiffExplicitIndices) {
                    diffIndices.add(rawDiffIndices[idx])
                }
            }
        }

        return AgentStateStepsUpdate(
            steps = decoded,
            totalLength = totalLength,
            hasMainTrajectoryUpdate = hasMainTrajectoryUpdate,
            runStatus = runStatus,
            mainWaitingSteps = mainWaitingSteps,
            hasMainWaitingStepsField = hasMainWaitingStepsField,
            subtrajectoryWaitingStepsByKey = subtrajWaitingByKey,
            hasSubtrajectoryUpdates = subtrajMap != null && subtrajWaitingByKey.isNotEmpty(),
            pendingAgentMessages = pendingMessages,
            pendingAgentMessagesIndices = pendingIndices,
            pendingAgentMessagesTotalLength = pendingTotalLength,
            hasPendingAgentMessagesUpdate = hasPendingAgentMessagesUpdate,
            artifactSnapshots = artifactSnapshots,
            artifactSnapshotsIndices = artifactIndices,
            artifactSnapshotsTotalLength = artifactsTotalLength,
            hasArtifactSnapshotsUpdate = hasArtifactSnapshotsUpdate,
            trajectoryFileDiffs = trajectoryFileDiffs,
            trajectoryFileDiffsIndices = diffIndices,
            trajectoryFileDiffsTotalLength = diffsTotalLength,
            hasTrajectoryFileDiffsUpdate = hasTrajectoryFileDiffsUpdate,
        )
    }

    public fun decodeSingleStepJson(
        raw: JsonObject,
        cascadeId: String,
        stepIndex: Int,
        nowEpochMs: Long = currentTimeMillis(),
    ): CascadeStep? = decodeJsonStep(
        element = raw,
        cascadeId = cascadeId,
        fallbackIndex = stepIndex,
        nowEpochMs = nowEpochMs,
    )

    public fun decodeJsonStep(
        element: JsonElement,
        cascadeId: String,
        fallbackIndex: Int,
        nowEpochMs: Long = currentTimeMillis(),
    ): CascadeStep? {
        val obj = element as? JsonObject ?: return null
        val stepIndex = obj.int("stepIndex") ?: obj.int("step_index") ?: fallbackIndex
        val rawTypePrim = obj["type"] as? JsonPrimitive
        var stepType = resolveStepType(rawTypePrim)
        var stepStatus = resolveStepStatus(obj["status"])

        var userText: String? = nonEmpty(obj.str("userInput")) ?: nonEmpty(obj.str("user_input"))
        val mentions = (obj.arr("attachedMentions") ?: obj.arr("attached_mentions"))
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.toMutableList()
            ?: mutableListOf()
        val attachedMedia = mutableListOf<StepMediaAttachment>()
        fun appendDecodedMediaObject(mediaObj: JsonObject, idx: Int, defaultPrefix: String = "media") {
            val inlineData = nonEmpty(mediaObj.str("inlineData"))
                ?: nonEmpty(mediaObj.str("inline_data"))
                ?: nonEmpty(mediaObj.str("inlineBase64Data"))
                ?: nonEmpty(mediaObj.str("inline_base64_data"))
                ?: nonEmpty(mediaObj.str("base64Data"))
                ?: nonEmpty(mediaObj.str("base64_data"))
            val thumbnailData = nonEmpty(mediaObj.str("thumbnail"))
                ?: nonEmpty(mediaObj.str("thumbnailBase64Data"))
                ?: nonEmpty(mediaObj.str("thumbnail_base64_data"))
            val uri = nonEmpty(mediaObj.str("uri"))
                ?: nonEmpty(mediaObj.str("sourceUri"))
                ?: nonEmpty(mediaObj.str("source_uri"))
                ?: nonEmpty(mediaObj.str("fileUri"))
                ?: nonEmpty(mediaObj.str("file_uri"))
                ?: nonEmpty(mediaObj.str("url"))
            val rawLabel = nonEmpty(mediaObj.str("displayName"))
                ?: nonEmpty(mediaObj.str("display_name"))
                ?: nonEmpty(mediaObj.str("description"))
                ?: nonEmpty(mediaObj.str("caption"))
                ?: nonEmpty(mediaObj.str("label"))
                ?: uri?.substringBefore('?')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            val mime = nonEmpty(mediaObj.str("mimeType"))
                ?: nonEmpty(mediaObj.str("mime_type"))
                ?: StepMediaAttachment.inferMimeTypeFromPath(uri)
                ?: StepMediaAttachment.inferMimeTypeFromPath(rawLabel)
                ?: "image/jpeg"
            val desc = rawLabel
                ?: if (mime.startsWith("image/", ignoreCase = true) || defaultPrefix == "image") {
                    "image-${idx + 1}"
                } else {
                    "media-${idx + 1}"
                }
            if (desc !in mentions) mentions.add(desc)
            val id = nonEmpty(mediaObj.str("id")) ?: "$defaultPrefix-$stepIndex-$idx-$desc"
            if (attachedMedia.none { it.id == id || (it.label == desc && it.uri == uri && it.inlineBase64Data == inlineData) }) {
                attachedMedia.add(
                    StepMediaAttachment(
                        id = id,
                        label = desc,
                        mimeType = mime,
                        inlineBase64Data = inlineData,
                        thumbnailBase64Data = thumbnailData,
                        uri = uri,
                    )
                )
            }
        }
        (obj.arr("attachedMedia") ?: obj.arr("attached_media"))?.forEachIndexed { idx, mediaEl ->
            val mediaObj = mediaEl as? JsonObject ?: return@forEachIndexed
            appendDecodedMediaObject(mediaObj, idx)
        }
        val userInputItems = mutableListOf<UserInputItem>()
        var recordedMode: CascadeExecutionMode? = null
        var recordedModelId: String? = null
        var decodedClientMessageId: String? = nonEmpty(obj.str("clientMessageId")) ?: nonEmpty(obj.str("client_message_id"))
        var decodedServerMessageId: String? = nonEmpty(obj.str("serverMessageId"))
            ?: nonEmpty(obj.str("server_message_id"))
            ?: nonEmpty(obj.str("messageId"))
            ?: nonEmpty(obj.str("message_id"))

        (obj.obj("userInput") ?: obj.obj("user_input"))?.let { uiObj ->
            if (decodedClientMessageId == null) {
                decodedClientMessageId = nonEmpty(uiObj.str("clientMessageId")) ?: nonEmpty(uiObj.str("client_message_id"))
            }
            if (decodedServerMessageId == null) {
                decodedServerMessageId = nonEmpty(uiObj.str("serverMessageId"))
                    ?: nonEmpty(uiObj.str("server_message_id"))
                    ?: nonEmpty(uiObj.str("messageId"))
                    ?: nonEmpty(uiObj.str("message_id"))
            }
            val itemsJoined = uiObj.arr("items")
                ?.mapNotNull { el ->
                    val itemObj = el as? JsonObject ?: return@mapNotNull null
                    nonEmpty(itemObj.str("text"))
                        ?: nonEmpty(itemObj.obj("item")?.str("text"))
                        ?: nonEmpty(itemObj.obj("chunk")?.str("text"))
                }
                ?.joinToString("\n")
            userText = nonEmpty(uiObj.str("userResponse"))
                ?: nonEmpty(uiObj.str("user_response"))
                ?: nonEmpty(uiObj.str("query"))
                ?: nonEmpty(uiObj.str("text"))
                ?: nonEmpty(uiObj.str("prompt"))
                ?: nonEmpty(uiObj.str("message"))
                ?: nonEmpty(itemsJoined)

            uiObj.arr("items")?.forEach { itemEl ->
                val itemObj = itemEl as? JsonObject ?: return@forEach
                val rawText = itemObj.str("text") ?: itemObj.obj("chunk")?.str("text")
                if (!rawText.isNullOrEmpty()) {
                    userInputItems.add(UserInputItem.text(rawText))
                }
                val innerItem = itemObj.obj("item") ?: return@forEach
                val scopeItem = decodeJsonContextScopeItem(innerItem)
                if (scopeItem != null) {
                    userInputItems.add(scopeItem)
                    val chip = formatJsonScopeMentionChip(scopeItem)
                    if (chip.isNotEmpty() && chip !in mentions) mentions.add(chip)
                }
            }
            uiObj.arr("media")?.forEachIndexed { idx, mediaEl ->
                val mediaObj = mediaEl as? JsonObject ?: return@forEachIndexed
                appendDecodedMediaObject(mediaObj, idx, defaultPrefix = "media")
            }
            uiObj.arr("images")?.forEachIndexed { idx, imageEl ->
                val imageObj = imageEl as? JsonObject ?: return@forEachIndexed
                appendDecodedMediaObject(imageObj, idx, defaultPrefix = "image")
            }

            val userCfg = uiObj.obj("userConfig") ?: uiObj.obj("user_config") ?: uiObj.obj("lastUserConfig") ?: uiObj.obj("last_user_config")
            (userCfg?.obj("plannerConfig") ?: userCfg?.obj("planner_config"))?.let { plannerCfg ->
                (plannerCfg.obj("conversational")?.bool("agenticMode")
                    ?: plannerCfg.obj("conversational")?.bool("agentic_mode"))?.let { agentic ->
                    recordedMode = if (agentic) CascadeExecutionMode.PLANNING else CascadeExecutionMode.FAST
                }
                val reqModelObj = plannerCfg.obj("requestedModel") ?: plannerCfg.obj("requested_model")
                val candModel = nonEmpty(reqModelObj?.str("model"))
                    ?: nonEmpty(reqModelObj?.str("alias"))
                    ?: nonEmpty(plannerCfg.str("planModel"))
                    ?: nonEmpty(plannerCfg.str("plan_model"))
                if (candModel != null && candModel != "MODEL_UNSPECIFIED") {
                    recordedModelId = candModel
                }
            }
            if (stepType == CortexStepType.UNSPECIFIED && (userText != null || userInputItems.isNotEmpty() || mentions.isNotEmpty() || attachedMedia.isNotEmpty())) {
                stepType = CortexStepType.USER_INPUT
            }
        }

        var plannerPayload: PlannerResponsePayload? = null
        val pr = obj.obj("plannerResponse") ?: obj.obj("planner_response")
        val nu = obj.obj("notifyUser") ?: obj.obj("notify_user")
        if (pr != null) {
            val text = nonEmpty(pr.str("modifiedResponse"))
                ?: nonEmpty(pr.str("modified_response"))
                ?: nonEmpty(pr.str("response"))
                ?: nonEmpty(pr.str("text"))
                ?: nonEmpty(pr.str("content"))
                ?: nonEmpty(pr.str("message"))
                ?: ""
            val thinking = nonEmpty(pr.str("thinking"))
                ?: nonEmpty(pr.str("thought"))
            val duration = parseDurationSeconds(
                pr["thinkingDurationSeconds"]
                    ?: pr["thinking_duration_seconds"]
                    ?: pr["thinkingDuration"]
                    ?: pr["thinking_duration"],
            )
            if (text.isNotEmpty() || thinking != null ||
                stepStatus == CortexStepStatus.IN_PROGRESS || stepStatus == CortexStepStatus.PENDING
            ) {
                plannerPayload = PlannerResponsePayload(
                    response = text,
                    thinking = thinking,
                    thinkingDurationSeconds = duration,
                )
                if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.PLANNER_RESPONSE
            }
        } else if (nu != null) {
            val notifyText = nonEmpty(nu.str("notificationContent"))
                ?: nonEmpty(nu.str("notification_content"))
                ?: nonEmpty(nu.str("message"))
                ?: nonEmpty(nu.str("reviewContent"))
                ?: nonEmpty(nu.str("review_content"))
            val paths = (nu.arr("pathsToReview")
                ?: nu.arr("paths_to_review")
                ?: nu.arr("reviewAbsoluteUris")
                ?: nu.arr("review_absolute_uris"))
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?: emptyList()
            if (notifyText != null || paths.isNotEmpty()) {
                plannerPayload = PlannerResponsePayload(
                    response = notifyText ?: "Ready for your review.",
                    referencedFiles = paths,
                )
                stepType = CortexStepType.NOTIFY_USER
            }
        }

        val metadataToolSummary = run {
            val meta = obj.obj("metadata") ?: return@run null
            (nonEmpty(meta.str("toolSummary")) ?: nonEmpty(meta.str("tool_summary")))?.let { return@run it }
            val toolCall = meta.obj("toolCall") ?: meta.obj("tool_call") ?: return@run null
            val directArgs = toolCall.obj("arguments") ?: toolCall.obj("args")
            val fromDirect = directArgs?.let { nonEmpty(it.str("toolSummary")) ?: nonEmpty(it.str("tool_summary")) }
            if (fromDirect != null) return@run fromDirect
            val argsJsonStr = nonEmpty(toolCall.str("argumentsJson")) ?: nonEmpty(toolCall.str("arguments_json"))
                ?: return@run null
            val parsedObj = runCatching { Json.parseToJsonElement(argsJsonStr) as? JsonObject }.getOrNull()
                ?: return@run null
            nonEmpty(parsedObj.str("toolSummary")) ?: nonEmpty(parsedObj.str("tool_summary"))
        }

        var runCmdPayload: RunCommandPayload? = null
        val rc = obj.obj("runCommand") ?: obj.obj("shellExec")
        val sci = obj.obj("sendCommandInput")
        if (rc != null) {
            val cmdLine = nonEmpty(rc.str("commandLine"))
                ?: nonEmpty(rc.str("proposedCommandLine"))
                ?: nonEmpty(rc.str("command"))
                ?: nonEmpty(rc.str("CommandLine"))
                ?: ""
            val cwd = nonEmpty(rc.str("cwd")) ?: nonEmpty(rc.str("Cwd")) ?: "~"
            val rcSummary = nonEmpty(rc.str("toolSummary"))
                ?: nonEmpty(rc.str("tool_summary"))
                ?: metadataToolSummary
            if (cmdLine.isNotEmpty()) {
                runCmdPayload = RunCommandPayload(
                    commandId = rc.str("commandId") ?: "cmd-$stepIndex",
                    commandLine = cmdLine,
                    proposedCommandLine = nonEmpty(rc.str("proposedCommandLine")) ?: cmdLine,
                    cwd = cwd,
                    exitCode = rc.int("exitCode"),
                    outputPreview = nonEmpty(rc.obj("combinedOutput")?.str("full"))
                        ?: nonEmpty(rc.str("outputPreview"))
                        ?: nonEmpty(rc.str("output")),
                    summary = rcSummary,
                )
                if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.RUN_COMMAND
            }
        } else if (sci != null) {
            val inputText = nonEmpty(sci.str("input")) ?: nonEmpty(sci.str("commandLine")) ?: ""
            if (inputText.isNotEmpty()) {
                runCmdPayload = RunCommandPayload(
                    commandId = sci.str("commandId") ?: "stdin-$stepIndex",
                    commandLine = inputText,
                    proposedCommandLine = inputText,
                    cwd = "~",
                )
            }
            if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.SEND_COMMAND_INPUT
        }

        var interaction: RequestedInteraction? = null
        obj.obj("requestedInteraction")?.let { reqInt ->
            interaction = decodeJsonRequestedInteraction(
                reqInt,
                fallbackCommandLine = runCmdPayload?.proposedCommandLine ?: runCmdPayload?.commandLine,
                fallbackCwd = runCmdPayload?.cwd,
            )
            if (interaction?.kind == RequestedInteraction.MemberKind.RUN_COMMAND) {
                val spec = interaction?.runCommand
                if (spec != null) {
                    if (runCmdPayload == null) {
                        runCmdPayload = RunCommandPayload(
                            commandId = "cmd-$stepIndex",
                            commandLine = spec.proposedCommandLine,
                            proposedCommandLine = spec.proposedCommandLine,
                            cwd = spec.cwd,
                        )
                    } else if (runCmdPayload!!.commandLine.isBlank() && spec.proposedCommandLine.isNotEmpty()) {
                        runCmdPayload = runCmdPayload!!.copy(
                            commandLine = spec.proposedCommandLine,
                            proposedCommandLine = spec.proposedCommandLine,
                        )
                    }
                }
            }
        }

        if (interaction == null &&
            (stepStatus == CortexStepStatus.WAITING || stepStatus == CortexStepStatus.BLOCKED) &&
            runCmdPayload != null &&
            stepType == CortexStepType.RUN_COMMAND
        ) {
            interaction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                runCommand = RunCommandInteractionSpec(
                    proposedCommandLine = runCmdPayload!!.proposedCommandLine ?: runCmdPayload!!.commandLine,
                    cwd = runCmdPayload!!.cwd,
                ),
                rawMemberKey = "runCommand",
            )
        }

        var viewFilePayload: ViewFilePayload? = null
        val vfCandidate = obj.obj("viewFile") ?: obj.obj("viewFileOutline") ?: obj.obj("viewCodeItem")
        val ldCandidate = obj.obj("listDirectory")
        if (vfCandidate != null) {
            val uri = nonEmpty(vfCandidate.str("fileUri"))
                ?: nonEmpty(vfCandidate.str("absolutePathUri"))
                ?: nonEmpty(vfCandidate.str("absolutePath"))
                ?: nonEmpty(vfCandidate.str("path"))
            if (uri != null) {
                val rawContent = nonEmpty(vfCandidate.str("content"))
                val captured = if (ResolvedEmbedResource.isEmbeddableTextArtifactPath(uri) &&
                    rawContent != null && rawContent.encodeToByteArray().size <= 524_288
                ) {
                    rawContent
                } else {
                    null
                }
                viewFilePayload = ViewFilePayload(
                    fileUri = uri,
                    startLine = vfCandidate.int("startLine") ?: 1,
                    endLine = vfCandidate.int("endLine") ?: 120,
                    fileContent = captured,
                )
                if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.VIEW_FILE
            }
        } else if (ldCandidate != null) {
            val uri = nonEmpty(ldCandidate.str("directoryPathUri"))
                ?: nonEmpty(ldCandidate.str("directoryPath"))
                ?: nonEmpty(ldCandidate.str("absolutePathUri"))
                ?: nonEmpty(ldCandidate.str("path"))
            if (uri != null) {
                viewFilePayload = ViewFilePayload(fileUri = uri, startLine = 1, endLine = 1)
                if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.LIST_DIRECTORY
            }
        }

        var searchPayload: SearchPayload? = null
        val webSearchCandidate = obj.obj("searchWeb")
            ?: obj.obj("search_web")
            ?: obj.obj("webSearch")
            ?: obj.obj("web_search")
        val searchCandidate = obj.obj("grepSearch")
            ?: obj.obj("findByName")
            ?: webSearchCandidate
            ?: obj.obj("search")
        if (searchCandidate != null) {
            val query = nonEmpty(searchCandidate.str("query")) ?: nonEmpty(searchCandidate.str("pattern")) ?: "workspace"
            val scope = nonEmpty(searchCandidate.str("domain"))
                ?: nonEmpty(searchCandidate.str("searchPath"))
                ?: nonEmpty(searchCandidate.str("searchDirectory"))
                ?: nonEmpty(searchCandidate.str("searchPathUri"))
                ?: if (webSearchCandidate != null) "web" else "."
            val count = searchCandidate.arr("results")?.size ?: searchCandidate.int("matchCount") ?: 0
            searchPayload = SearchPayload(query = query, scopeDirectory = scope, matchCount = count)
            if (stepType == CortexStepType.UNSPECIFIED || stepType == CortexStepType.GENERIC) {
                stepType = CortexStepType.SEARCH
            }
        }

        var codeActionPayload: CodeActionPayload? = null
        val ca = obj.obj("codeAction")
            ?: obj.obj("replaceFileContent")
            ?: obj.obj("multiReplaceFileContent")
            ?: obj.obj("writeToFile")
            ?: obj.obj("fileChange")
        if (ca != null) {
            val actionSpec = ca.obj("actionSpec")
            val createFileSpec = actionSpec?.obj("createFile")
            val uri = listOf(
                "targetFileUri", "fileUri", "targetFile", "TargetFile",
                "absoluteUri", "absolutePathUri", "absolutePath", "filePath", "path",
            ).firstNotNullOfOrNull { nonEmpty(ca.str(it)) }
                ?: listOf(
                    createFileSpec,
                    actionSpec?.obj("insertBlock"),
                    actionSpec?.obj("editFile"),
                    actionSpec?.obj("replaceFileContent"),
                ).firstNotNullOfOrNull { nonEmpty(it?.obj("path")?.str("absoluteUri")) }

            if (uri != null) {
                val lowerUri = uri.lowercase()
                val artifactMetaObj = ca.obj("artifactMetadata") ?: ca.obj("ArtifactMetadata")
                val isUserFacingArtifact: Boolean? = ca.bool("userFacing")
                    ?: ca.bool("UserFacing")
                    ?: artifactMetaObj?.bool("userFacing")
                    ?: artifactMetaObj?.bool("UserFacing")
                val isArtifact = (artifactMetaObj != null) ||
                    (ca.bool("isArtifactFile") == true) ||
                    lowerUri.endsWith(".url.json") ||
                    lowerUri.contains("/.gemini/") ||
                    lowerUri.contains("/brain/")
                val maxContentBytes = if (isArtifact || ResolvedEmbedResource.isEmbeddableTextArtifactPath(uri)) 524_288 else 262_144
                var capturedContent = listOf(
                    ca.str("codeContent"),
                    ca.str("CodeContent"),
                    ca.str("content"),
                    ca.str("fileContent"),
                    createFileSpec?.str("codeContent"),
                    createFileSpec?.str("content"),
                    createFileSpec?.str("fileContent"),
                    createFileSpec?.str("instruction"),
                ).firstNotNullOfOrNull { c ->
                    nonEmpty(c)?.takeIf { it.encodeToByteArray().size <= maxContentBytes }
                }

                val diffPreviewLines = extractCodeActionDiffLines(ca, actionSpec)

                // Reconstruct newly created artifact content from unified diff lines if direct content was absent
                if (capturedContent == null && (isArtifact || ResolvedEmbedResource.isEmbeddableTextArtifactPath(uri)) && diffPreviewLines.isNotEmpty()) {
                    val hasRemoved = diffPreviewLines.any { it.startsWith("-") && !it.startsWith("---") }
                    if (!hasRemoved) {
                        val addedOnly = diffPreviewLines
                            .filter { it.startsWith("+") && !it.startsWith("+++") }
                            .map { it.drop(1) }
                        if (addedOnly.isNotEmpty()) {
                            val joined = addedOnly.joinToString("\n")
                            if (joined.encodeToByteArray().size <= 524_288) {
                                capturedContent = joined
                            }
                        }
                    }
                }

                val explicitAdds = ca.int("additions") ?: 0
                val explicitDels = ca.int("deletions") ?: 0
                val computedAdds = if (explicitAdds > 0 || explicitDels > 0) {
                    explicitAdds
                } else if (diffPreviewLines.isNotEmpty()) {
                    diffPreviewLines.count { it.startsWith("+") && !it.startsWith("+++") }
                } else if (!capturedContent.isNullOrEmpty() && createFileSpec != null) {
                    capturedContent.replace("\r\n", "\n").split('\n').size
                } else {
                    0
                }
                val computedDels = if (explicitAdds > 0 || explicitDels > 0) {
                    explicitDels
                } else if (diffPreviewLines.isNotEmpty()) {
                    diffPreviewLines.count { it.startsWith("-") && !it.startsWith("---") }
                } else {
                    0
                }
                val startLine = ca.int("startLine")
                    ?: actionSpec?.obj("replaceFileContent")?.int("startLine")
                    ?: actionSpec?.obj("editFile")?.int("startLine")
                val endLine = ca.int("endLine")
                    ?: actionSpec?.obj("replaceFileContent")?.int("endLine")
                    ?: actionSpec?.obj("editFile")?.int("endLine")

                codeActionPayload = CodeActionPayload(
                    targetFileUri = uri,
                    description = nonEmpty(ca.str("description")) ?: nonEmpty(ca.str("instruction")) ?: "Updated file",
                    additions = computedAdds,
                    deletions = computedDels,
                    isArtifactFile = isArtifact,
                    startLine = startLine,
                    endLine = endLine,
                    diffPreviewLines = diffPreviewLines,
                    fileContent = capturedContent,
                    isUserFacingArtifact = isUserFacingArtifact,
                )
                if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.CODE_ACTION
            }
        }

        if (plannerPayload == null) {
            val genImg = obj.obj("generateImage")
            val readUrl = obj.obj("readUrlContent")
            val browser = obj.obj("browserSubagent")
            val executeUrl = obj.obj("executeUrl") ?: obj.obj("browserAction")
            when {
                genImg != null -> {
                    val imgPath = nonEmpty(genImg.str("imagePath"))
                        ?: nonEmpty(genImg.str("outputPath"))
                        ?: nonEmpty(genImg.str("savedPath"))
                        ?: nonEmpty(genImg.str("artifactUri"))
                    val prompt = nonEmpty(genImg.str("prompt")) ?: "Generated image"
                    if (imgPath != null) {
                        val fileUri = if (imgPath.contains("://")) imgPath else "file://$imgPath"
                        plannerPayload = PlannerResponsePayload(
                            response = "![$prompt]($fileUri)",
                            referencedFiles = listOf(fileUri),
                        )
                        stepType = CortexStepType.GENERATE_IMAGE
                    }
                }
                readUrl != null -> {
                    val targetUrl = nonEmpty(readUrl.str("url")) ?: nonEmpty(readUrl.str("uri"))
                    if (targetUrl != null) {
                        plannerPayload = PlannerResponsePayload(response = targetUrl)
                        stepType = CortexStepType.READ_URL_CONTENT
                    }
                }
                browser != null -> {
                    val taskSummary = nonEmpty(browser.str("taskName"))
                        ?: nonEmpty(browser.str("task"))
                        ?: "Browser automation task"
                    plannerPayload = PlannerResponsePayload(response = taskSummary)
                    stepType = CortexStepType.BROWSER_SUBAGENT
                }
                executeUrl != null -> {
                    val target = nonEmpty(executeUrl.str("domain"))
                        ?: nonEmpty(executeUrl.str("url"))
                        ?: nonEmpty(executeUrl.str("target"))
                    val action = nonEmpty(executeUrl.str("action")) ?: "execute_url"
                    val summary = listOfNotNull(action, target).distinct().joinToString(" · ")
                    if (summary.isNotEmpty()) {
                        plannerPayload = PlannerResponsePayload(response = summary)
                        stepType = CortexStepType.BROWSER_SUBAGENT
                    }
                }
            }
        }

        var taskBoundaryPayload: TaskBoundaryPayload? = null
        obj.obj("taskBoundary")?.let { tb ->
            taskBoundaryPayload = TaskBoundaryPayload(
                taskName = nonEmpty(tb.str("taskName")) ?: "Task",
                taskStatus = nonEmpty(tb.str("taskStatus")) ?: "",
                taskSummary = nonEmpty(tb.str("taskSummary")) ?: "",
                completedCount = tb.int("completedCount") ?: 0,
                totalCount = tb.int("totalCount") ?: 0,
                elapsedLabel = nonEmpty(tb.str("elapsedLabel")) ?: "",
            )
            if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.TASK_BOUNDARY
        }

        var subagentPayload: SubagentPayload? = null
        (obj.obj("subagentInvocation")
            ?: obj.obj("subagent")
            ?: obj.obj("invokeSubagent")
            ?: obj.obj("invoke_subagent"))?.let { sub ->
            val subSpec = sub.obj("subagentSpec") ?: sub.obj("subagent_spec")
            val subTypeName = nonEmpty(sub.str("typeName"))
                ?: nonEmpty(sub.str("type_name"))
                ?: nonEmpty(subSpec?.str("typeName"))
                ?: nonEmpty(subSpec?.str("type_name"))
                ?: "self"
            val subRole = nonEmpty(sub.str("role"))
                ?: nonEmpty(subSpec?.str("role"))
                ?: nonEmpty(sub.str("typeName"))
                ?: nonEmpty(sub.str("type_name"))
                ?: "Subagent"
            val subId = nonEmpty(sub.str("subagentId"))
                ?: nonEmpty(sub.str("subagent_id"))
                ?: nonEmpty(sub.str("conversationId"))
                ?: nonEmpty(sub.str("conversation_id"))
                ?: nonEmpty(sub.str("trajectoryId"))
                ?: nonEmpty(sub.str("trajectory_id"))
                ?: nonEmpty(sub.str("cascadeId"))
                ?: nonEmpty(sub.str("cascade_id"))
                ?: "sub-$stepIndex"
            val subSummary = nonEmpty(sub.str("summary"))
                ?: nonEmpty(sub.str("prompt"))?.take(240)
                ?: nonEmpty(sub.str("task"))?.take(240)
                ?: nonEmpty(sub.str("description"))?.take(240)
                ?: ""
            subagentPayload = SubagentPayload(
                subagentId = subId,
                role = subRole,
                typeName = subTypeName,
                modelLabel = nonEmpty(sub.str("modelLabel"))
                    ?: nonEmpty(sub.str("model_label"))
                    ?: nonEmpty(sub.str("model"))
                    ?: "Gemini 4 Hydrogen",
                status = stepStatus,
                summary = subSummary,
                waitingApprovalTitle = nonEmpty(sub.str("waitingApprovalTitle"))
                    ?: nonEmpty(sub.str("waiting_approval_title")),
            )
            if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.SUBAGENT_INVOCATION
        }

        var dynamicWorkflowPayload: DynamicWorkflowPayload? = null
        obj.obj("dynamicWorkflow")?.let { wf ->
            val phaseNames = wf.arr("phaseNames")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
            val phases = phaseNames.mapIndexed { idx, name -> WorkflowPhaseItem("phase-$idx", name) }
            dynamicWorkflowPayload = DynamicWorkflowPayload(
                workflowId = nonEmpty(wf.str("workflowId")) ?: "wf-$stepIndex",
                description = nonEmpty(wf.str("description")) ?: "Dynamic Workflow",
                pythonScript = nonEmpty(wf.str("pythonScript")) ?: "",
                currentPhase = nonEmpty(wf.str("currentPhase")) ?: phaseNames.firstOrNull() ?: "Phase 1",
                completedAgents = wf.int("completedAgents") ?: 0,
                totalAgents = wf.int("totalAgents") ?: max(1, phases.size),
                phases = phases,
            )
            if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.DYNAMIC_WORKFLOW
        }

        var swarmBoardPayload: SwarmBoardPayload? = null
        obj.obj("swarmBoard")?.let { sw ->
            val memberNames = sw.arr("memberNames")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
            swarmBoardPayload = SwarmBoardPayload(
                swarmId = nonEmpty(sw.str("swarmId")) ?: "swarm-$stepIndex",
                title = nonEmpty(sw.str("title")) ?: "Swarm Team",
                members = memberNames.map { SwarmMemberItem(name = it, role = "Specialist", status = stepStatus) },
            )
            if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.SWARM_BOARD
        }

        var mcpToolCallPayload: McpToolCallPayload? = null
        (obj.obj("mcpToolCall") ?: obj.obj("mcp"))?.let { mcp ->
            val rawServer = nonEmpty(mcp.str("serverName"))
            val rawTool = nonEmpty(mcp.str("toolName"))
            val rawPlugin = nonEmpty(mcp.str("pluginName"))
            val rawArgs = nonEmpty(mcp.str("argumentsPreview"))
            val rawResult = nonEmpty(mcp.str("resultPreview"))
            val hasMeaningfulArgs = rawArgs != null && rawArgs.trim() != "{}"
            val hasRealMetadata = rawServer != null || rawTool != null || rawPlugin != null || hasMeaningfulArgs || rawResult != null
            if (hasRealMetadata) {
                mcpToolCallPayload = McpToolCallPayload(
                    serverName = rawServer ?: "mcp",
                    toolName = rawTool ?: "tool",
                    pluginName = rawPlugin,
                    argumentsPreview = rawArgs ?: "{}",
                    resultPreview = rawResult,
                    isError = stepStatus == CortexStepStatus.ERROR,
                )
                if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.MCP_TOOL_CALL
            }
        }

        var errorMessagePayload: ErrorMessagePayload? = null
        val errElem = obj["errorMessage"] ?: obj["error_message"]
        if (errElem != null || stepType == CortexStepType.ERROR_MESSAGE) {
            errorMessagePayload = extractErrorMessagePayload(errElem)
            if (stepType == CortexStepType.UNSPECIFIED && errElem != null) {
                stepType = CortexStepType.ERROR_MESSAGE
            }
        }
        if (stepType == CortexStepType.ERROR_MESSAGE) {
            if (errorMessagePayload == null) {
                errorMessagePayload = ErrorMessagePayload()
            }
            if (stepStatus == CortexStepStatus.DONE || stepStatus == CortexStepStatus.UNSPECIFIED) {
                stepStatus = CortexStepStatus.ERROR
            }
        }

        val genericObj = obj.obj("generic")
            ?: obj.obj("genericStep")
            ?: obj.obj("generic_step")
            ?: obj.obj("genericTool")
            ?: obj.obj("generic_tool")
        if (genericObj != null && stepType == CortexStepType.UNSPECIFIED) {
            stepType = CortexStepType.GENERIC
        }
        val topLevelFocusObj = obj.obj("updateFocus") ?: obj.obj("update_focus")
        val topLevelStepsObj = obj.obj("updateSteps") ?: obj.obj("update_steps")
        val topLevelUiControl = topLevelFocusObj ?: topLevelStepsObj
        var focusUpdateText: String? = topLevelFocusObj?.let { nonEmpty(it.str("focus")) }
        var stepPlanPayload: StepPlanPayload? = topLevelStepsObj?.let { decodeStepPlanFromJsonElement(it["steps"]) }
        if (topLevelUiControl != null && interaction == null && stepStatus != CortexStepStatus.WAITING && stepStatus != CortexStepStatus.BLOCKED) {
            stepType = CortexStepType.EPHEMERAL_MESSAGE
        }
        val stepMeta = obj.obj("metadata")
        val metadataToolCallObj = stepMeta?.obj("toolCall") ?: stepMeta?.obj("tool_call")
        val metadataToolName = nonEmpty(metadataToolCallObj?.str("name"))
            ?.removePrefix("default_api:")
            ?.lowercase()
        val renderInfoObj = genericObj?.obj("result")?.let { result ->
            result.obj("stepRenderInfo") ?: result.obj("step_render_info")
        }
        val renderHidden = renderInfoObj?.bool("hidden") == true
        val renderMarkdown = nonEmpty(renderInfoObj?.str("markdown"))
        val renderTitle = renderInfoObj?.let { info ->
            val title = nonEmpty(info.str("title")) ?: (info.arr("titleParts") ?: info.arr("title_parts"))
                ?.mapNotNull { (it as? JsonObject)?.str("text") }?.joinToString("")?.trim()?.takeIf { it.isNotEmpty() }
            val prefix = nonEmpty(info.str("titlePrefix")) ?: nonEmpty(info.str("title_prefix"))
            title?.let { if (prefix == null || it.startsWith(prefix)) it else "$prefix $it" }
        }
        if (genericObj != null && stepType != CortexStepType.EPHEMERAL_MESSAGE) {
            val genericToolName = (
                nonEmpty(genericObj.str("toolName"))
                    ?: nonEmpty(genericObj.str("tool_name"))
                    ?: nonEmpty(genericObj.str("name"))
                    ?: nonEmpty(genericObj.str("tool"))
                    ?: metadataToolName
                )?.removePrefix("default_api:")?.lowercase()
            val genericArgs = genericObj.obj("args")
                ?: genericObj.obj("arguments")
                ?: genericObj.obj("input")
                ?: genericObj.obj("parameters")
                ?: genericObj.obj("params")
            val argSrc = genericArgs ?: genericObj
            val genericCmdLine = nonEmpty(argSrc.str("CommandLine"))
                ?: nonEmpty(argSrc.str("commandLine"))
                ?: nonEmpty(argSrc.str("proposedCommandLine"))
                ?: nonEmpty(argSrc.str("command"))
            val genericPath = nonEmpty(argSrc.str("Path"))
                ?: nonEmpty(argSrc.str("path"))
                ?: nonEmpty(argSrc.str("filePath"))
                ?: nonEmpty(argSrc.str("fileUri"))
            val genericQuery = nonEmpty(argSrc.str("query"))
                ?: nonEmpty(argSrc.str("Query"))
                ?: nonEmpty(argSrc.str("pattern"))

            val parsedFocusArg = nonEmpty(argSrc.str("focus"))
            val hasFocusOnly = parsedFocusArg != null &&
                genericCmdLine == null && genericPath == null && genericQuery == null
            val isUpdateStepsTool = genericToolName == "update_steps" || genericToolName == "updatesteps"
            val isUpdateFocusTool = genericToolName == "update_focus" || genericToolName == "updatefocus"
            val parsedStepsPlan = if (genericCmdLine == null && genericPath == null && genericQuery == null) {
                decodeStepPlanFromJsonElement(argSrc["steps"])
                    ?: if (isUpdateStepsTool || renderHidden) StepPlanPayload.parseFromMarkdown(renderMarkdown) else null
            } else {
                null
            }
            val hasStepsChecklist = argSrc["steps"]?.let { stepsEl ->
                when (stepsEl) {
                    is JsonArray -> stepsEl.isEmpty() || stepsEl.any { item ->
                        val itemObj = item as? JsonObject
                        itemObj != null && (itemObj.containsKey("title") || itemObj.containsKey("status"))
                    }
                    is JsonPrimitive -> {
                        val s = stepsEl.contentOrNull?.trim().orEmpty()
                        s.startsWith("[") && (s.contains("\"status\"") || s.contains("\"title\""))
                    }
                    else -> false
                }
            } == true && genericCmdLine == null && genericPath == null && genericQuery == null
            val isHiddenHousekeepingGeneric = renderHidden &&
                genericCmdLine == null && genericPath == null && genericQuery == null &&
                runCmdPayload == null && searchPayload == null && codeActionPayload == null && viewFilePayload == null &&
                subagentPayload == null && dynamicWorkflowPayload == null && swarmBoardPayload == null && mcpToolCallPayload == null

            if (interaction == null &&
                stepStatus != CortexStepStatus.WAITING &&
                stepStatus != CortexStepStatus.BLOCKED &&
                stepStatus != CortexStepStatus.ERROR &&
                errorMessagePayload == null &&
                (isUpdateStepsTool ||
                    isUpdateFocusTool ||
                    hasFocusOnly ||
                    hasStepsChecklist ||
                    isHiddenHousekeepingGeneric)
            ) {
                stepType = CortexStepType.EPHEMERAL_MESSAGE
                val resolvedFocus = parsedFocusArg ?: if (isUpdateFocusTool) renderTitle else null
                if (focusUpdateText == null && resolvedFocus != null) {
                    focusUpdateText = resolvedFocus
                }
                if (stepPlanPayload == null && parsedStepsPlan != null) {
                    stepPlanPayload = parsedStepsPlan
                }
            } else if (runCmdPayload == null &&
                genericCmdLine != null &&
                (genericToolName == null || genericToolName == "run_command" || genericToolName == "shell_exec")
            ) {
                val cwd = nonEmpty(argSrc.str("Cwd")) ?: nonEmpty(argSrc.str("cwd")) ?: "~"
                val cmdSummary = nonEmpty(argSrc.str("toolSummary"))
                    ?: nonEmpty(argSrc.str("tool_summary"))
                    ?: nonEmpty(genericObj.str("toolSummary"))
                    ?: nonEmpty(genericObj.str("tool_summary"))
                    ?: metadataToolSummary
                runCmdPayload = RunCommandPayload(
                    commandId = genericObj.str("commandId") ?: "cmd-$stepIndex",
                    commandLine = genericCmdLine,
                    proposedCommandLine = genericCmdLine,
                    cwd = cwd,
                    exitCode = genericObj.int("exitCode"),
                    summary = cmdSummary,
                )
                if (stepType == CortexStepType.UNSPECIFIED || stepType == CortexStepType.GENERIC) {
                    stepType = CortexStepType.RUN_COMMAND
                }
            } else if (searchPayload == null) {
                val nestedWebSearch = genericObj.obj("searchWeb")
                    ?: genericObj.obj("search_web")
                    ?: genericObj.obj("webSearch")
                    ?: genericObj.obj("web_search")
                val nestedSearch = nestedWebSearch
                    ?: genericObj.obj("grepSearch")
                    ?: genericObj.obj("findByName")
                val isSearchTool = nestedSearch != null || (
                    genericToolName != null && (
                        genericToolName == "search_web" ||
                            genericToolName == "web_search" ||
                            genericToolName == "grep_search" ||
                            genericToolName == "find_by_name" ||
                            genericToolName == "code_search"
                        )
                    )
                if (isSearchTool) {
                    val src = nestedSearch ?: genericArgs ?: genericObj
                    val query = nonEmpty(src.str("query"))
                        ?: nonEmpty(src.str("pattern"))
                        ?: nonEmpty(genericObj.str("query"))
                        ?: nonEmpty(genericObj.str("summary"))
                    if (query != null) {
                        val isWeb = nestedWebSearch != null ||
                            genericToolName == "search_web" ||
                            genericToolName == "web_search"
                        val scope = nonEmpty(src.str("domain"))
                            ?: nonEmpty(src.str("searchPath"))
                            ?: nonEmpty(src.str("searchDirectory"))
                            ?: nonEmpty(src.str("searchPathUri"))
                            ?: if (isWeb) "web" else "."
                        val count = src.arr("results")?.size ?: src.int("matchCount") ?: 0
                        searchPayload = SearchPayload(query = query, scopeDirectory = scope, matchCount = count)
                        if (stepType == CortexStepType.UNSPECIFIED || stepType == CortexStepType.GENERIC) {
                            stepType = CortexStepType.SEARCH
                        }
                    }
                }
            }
        }

        if ((stepType == CortexStepType.PLANNER_RESPONSE || stepType == CortexStepType.NOTIFY_USER) &&
            plannerPayload == null &&
            (stepStatus == CortexStepStatus.IN_PROGRESS || stepStatus == CortexStepStatus.PENDING)
        ) {
            plannerPayload = PlannerResponsePayload(response = "")
        }

        val createdAtMs = parseProtoTimestampEpochMs(obj.obj("metadata")?.get("createdAt") ?: obj.obj("metadata")?.get("created_at") ?: obj["createdAt"])
            ?: 0L

        val resolvedRawTypeName: String? = if (stepType == CortexStepType.UNSPECIFIED) {
            val rawInt = rawTypePrim?.fastIntOrNull()
            val rawStr = nonEmpty(rawTypePrim?.contentOrNull)
            when {
                rawInt != null && rawInt != 0 -> "STEP_TYPE_$rawInt"
                rawStr != null &&
                    !rawStr.equals("CORTEX_STEP_TYPE_UNSPECIFIED", ignoreCase = true) &&
                    !rawStr.equals("UNSPECIFIED", ignoreCase = true) &&
                    !CascadeStep.isInternalHousekeepingRawTypeName(rawStr) -> rawStr
                else -> null
            }
        } else {
            null
        }

        val resolvedFallbackSummary: String? = when {
            stepType == CortexStepType.GENERIC ->
                genericObj?.let { extractSummaryFromUnknownObject(it, maxDepth = 3) }
                    ?: extractFallbackSummaryFromUnknownStep(obj)
            stepType == CortexStepType.UNSPECIFIED &&
                !CascadeStep.isInternalHousekeepingRawTypeName(nonEmpty(rawTypePrim?.contentOrNull)) ->
                extractFallbackSummaryFromUnknownStep(obj)
            else -> null
        }

        val effectiveRenderTitle = if (renderHidden || stepType == CortexStepType.EPHEMERAL_MESSAGE) {
            null
        } else {
            renderTitle
        }
        val taskMeta = obj.obj("taskDetails") ?: obj.obj("task_details")
        val srcStepInfo = stepMeta?.obj("sourceTrajectoryStepInfo")
            ?: stepMeta?.obj("source_trajectory_step_info")
        val sourceTrajectoryId = nonEmpty(srcStepInfo?.str("trajectoryId"))
            ?: nonEmpty(srcStepInfo?.str("trajectory_id"))
        val sourceStepIndex = srcStepInfo?.int("stepIndex")
            ?: srcStepInfo?.int("step_index")
        val sourceCascadeId = nonEmpty(srcStepInfo?.str("cascadeId"))
            ?: nonEmpty(srcStepInfo?.str("cascade_id"))

        return CascadeStep(
            cascadeId = cascadeId,
            stepIndex = stepIndex,
            type = stepType,
            status = stepStatus,
            createdAtEpochMs = createdAtMs,
            userInput = userText,
            userInputItems = userInputItems,
            attachedMentions = mentions,
            attachedMedia = attachedMedia,
            plannerResponse = plannerPayload,
            taskBoundary = taskBoundaryPayload,
            runCommand = runCmdPayload,
            codeAction = codeActionPayload,
            viewFile = viewFilePayload,
            search = searchPayload,
            errorMessage = errorMessagePayload,
            executionId = nonEmpty(stepMeta?.str("executionId")) ?: nonEmpty(stepMeta?.str("execution_id")),
            completedAtEpochMs = parseProtoTimestampEpochMs(stepMeta?.get("completedAt") ?: stepMeta?.get("completed_at")) ?: 0L,
            movedToBackgroundAtEpochMs = parseProtoTimestampEpochMs(taskMeta?.get("movedToBackgroundAt") ?: taskMeta?.get("moved_to_background_at")) ?: 0L,
            toolSummary = nonEmpty(stepMeta?.str("toolSummary")) ?: nonEmpty(stepMeta?.str("tool_summary")) ?: effectiveRenderTitle,
            toolAction = nonEmpty(stepMeta?.str("toolAction")) ?: nonEmpty(stepMeta?.str("tool_action")),
            errorIsBenign = obj.obj("error")?.let { it.bool("isBenign") ?: it.bool("is_benign") } ?: false,
            requestedInteraction = interaction,
            recordedExecutionMode = recordedMode,
            recordedModelId = recordedModelId,
            subagent = subagentPayload,
            dynamicWorkflow = dynamicWorkflowPayload,
            swarmBoard = swarmBoardPayload,
            mcpToolCall = mcpToolCallPayload,
            rawTypeName = resolvedRawTypeName,
            fallbackSummary = resolvedFallbackSummary,
            sourceTrajectoryId = sourceTrajectoryId,
            sourceStepIndex = sourceStepIndex,
            sourceCascadeId = sourceCascadeId,
            focusUpdate = focusUpdateText,
            stepPlan = stepPlanPayload,
            clientMessageId = decodedClientMessageId,
            serverMessageId = decodedServerMessageId,
        )
    }

    internal fun decodeStepPlanFromJsonString(raw: String?): StepPlanPayload? {
        val trimmed = raw?.trim().orEmpty()
        if (!trimmed.startsWith("[")) return null
        val element = try {
            Json.parseToJsonElement(trimmed)
        } catch (_: Throwable) {
            return null
        }
        return decodeStepPlanFromJsonElement(element)
    }

    internal fun decodeStepPlanFromJsonElement(element: JsonElement?): StepPlanPayload? {
        if (element == null) return null
        val arr = when (element) {
            is JsonArray -> element
            is JsonPrimitive -> {
                val raw = element.contentOrNull?.trim().orEmpty()
                if (!raw.startsWith("[")) return null
                try {
                    Json.parseToJsonElement(raw) as? JsonArray
                } catch (_: Throwable) {
                    null
                }
            }
            else -> null
        } ?: return null

        val parsed = arr.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val title = nonEmpty(obj.str("title"))
                ?: nonEmpty(obj.str("text"))
                ?: nonEmpty(obj.str("label"))
                ?: return@mapNotNull null
            val status = StepPlanStatus.fromWireValue(obj.str("status"))
            StepPlanItem(title = title, status = status)
        }
        return if (parsed.isEmpty()) null else StepPlanPayload(steps = parsed)
    }

    public fun decodeJsonRequestedInteraction(
        obj: JsonObject,
        fallbackCommandLine: String? = null,
        fallbackCwd: String? = null,
    ): RequestedInteraction? {
        obj.obj("runCommand")?.let { rc ->
            val proposed = nonEmpty(rc.str("proposedCommandLine"))
                ?: nonEmpty(rc.str("commandLine"))
                ?: nonEmpty(fallbackCommandLine)
                ?: ""
            val cwd = nonEmpty(rc.str("cwd")) ?: nonEmpty(fallbackCwd) ?: "/workspace"
            return RequestedInteraction(
                kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                runCommand = RunCommandInteractionSpec(
                    proposedCommandLine = proposed,
                    cwd = cwd,
                    isDaemon = rc.bool("isDaemon") ?: false,
                ),
                rawMemberKey = "runCommand",
            )
        }
        obj.obj("permission")?.let { perm ->
            val resourceObj = perm.obj("resource")
            val action = nonEmpty(resourceObj?.str("action"))
                ?: nonEmpty(perm.str("action"))
                ?: "tool"
            val target = nonEmpty(resourceObj?.str("target"))
                ?: nonEmpty(perm.str("target"))
                ?: nonEmpty(perm.str("suggestedPersistPattern"))
                ?: nonEmpty(perm.str("suggested_persist_pattern"))
                ?: "*"
            val persistEl = perm["persistSuggestionType"] ?: perm["persist_suggestion_type"]
            val persistType = when (val prim = persistEl as? JsonPrimitive) {
                null -> PersistSuggestionType.SUGGESTED
                else -> prim.fastIntOrNull()?.let { PersistSuggestionType.fromRaw(it) } ?: when (prim.contentOrNull?.uppercase()) {
                    "PERSIST_SUGGESTION_TYPE_BLOCKED", "BLOCKED" -> PersistSuggestionType.BLOCKED
                    "PERSIST_SUGGESTION_TYPE_UNSPECIFIED", "UNSPECIFIED" -> PersistSuggestionType.UNSPECIFIED
                    else -> PersistSuggestionType.SUGGESTED
                }
            }
            val actionDesc = nonEmpty(perm.str("actionDescription")) ?: nonEmpty(perm.str("action_description"))
            val reason = nonEmpty(perm.str("reason"))
            val shellName = nonEmpty(perm.str("shellName")) ?: nonEmpty(perm.str("shell_name"))
            val suggestedPattern = nonEmpty(perm.str("suggestedPersistPattern"))
                ?: nonEmpty(perm.str("suggested_persist_pattern"))
            return RequestedInteraction(
                kind = RequestedInteraction.MemberKind.PERMISSION,
                permission = PermissionInteractionSpec(
                    action = action,
                    target = target,
                    suggestedPersistPattern = suggestedPattern,
                    persistSuggestionType = persistType,
                    reason = reason,
                    pluginName = nonEmpty(perm.str("pluginName")),
                    actionDescription = actionDesc,
                    shellName = shellName,
                ),
                pluginName = nonEmpty(perm.str("pluginName")),
                rawMemberKey = "permission",
                rawSummary = actionDesc ?: reason ?: target,
            )
        }
        obj.obj("filePermission")?.let { fp ->
            val blockRaw = nonEmpty(fp.str("blockReason")) ?: nonEmpty(fp.str("block_reason"))
            val blockLabel = when (blockRaw?.uppercase()) {
                "BLOCK_REASON_OUTSIDE_WORKSPACE" -> "Outside workspace"
                "BLOCK_REASON_GITIGNORED" -> "Gitignored path"
                "BLOCK_REASON_UNSPECIFIED" -> null
                else -> blockRaw
            }
            return RequestedInteraction(
                kind = RequestedInteraction.MemberKind.FILE_PERMISSION,
                filePermission = FilePermissionInteractionSpec(
                    absolutePathUri = nonEmpty(fp.str("absolutePathUri")) ?: nonEmpty(fp.str("absolute_path_uri")) ?: "",
                    isDirectory = fp.bool("isDirectory") ?: fp.bool("is_directory") ?: false,
                    blockReason = blockLabel,
                ),
                rawMemberKey = "filePermission",
            )
        }
        (obj.obj("askQuestion") ?: obj.obj("elicitation"))?.let { qa ->
            val key = if (obj.containsKey("askQuestion")) "askQuestion" else "elicitation"
            val kind = if (key == "askQuestion") RequestedInteraction.MemberKind.ASK_QUESTION else RequestedInteraction.MemberKind.ELICITATION
            val firstEntry = qa.arr("questions")?.firstOrNull() as? JsonObject
            val qText = nonEmpty(firstEntry?.str("question"))
                ?: nonEmpty(qa.str("question"))
                ?: nonEmpty(qa.str("message"))
                ?: "Clarification needed"
            val opts = mutableListOf<String>()
            val optIdByLabel = linkedMapOf<String, String>()
            (firstEntry?.arr("options") ?: qa.arr("options"))?.forEach { el ->
                when (el) {
                    is JsonPrimitive -> nonEmpty(el.contentOrNull)?.let { opts.add(it) }
                    is JsonObject -> {
                        val optId = nonEmpty(el.str("id")) ?: nonEmpty(el.str("value"))
                        val optText = nonEmpty(el.str("text"))
                            ?: nonEmpty(el.str("label"))
                            ?: nonEmpty(el.str("title"))
                        val label = optText ?: optId ?: return@forEach
                        opts.add(label)
                        if (optId != null) {
                            optIdByLabel[label] = optId
                        }
                    }
                    else -> Unit
                }
            }
            val multi = firstEntry?.bool("isMultiSelect")
                ?: firstEntry?.bool("is_multi_select")
                ?: qa.bool("isMultiSelect")
                ?: false
            return RequestedInteraction(
                kind = kind,
                askQuestion = AskQuestionInteractionSpec(
                    question = qText,
                    options = opts,
                    isMultiSelect = multi,
                    optionIdByLabel = optIdByLabel,
                    questionCount = maxOf(1, qa.arr("questions")?.size ?: 1),
                ),
                rawMemberKey = key,
            )
        }
        obj.obj("executeUrl")?.let { eu ->
            val url = nonEmpty(eu.str("url")) ?: ""
            val domain = nonEmpty(eu.str("domain")) ?: url.substringAfter("://", url).substringBefore('/')
            return RequestedInteraction(
                kind = RequestedInteraction.MemberKind.EXECUTE_URL,
                executeUrl = ExecuteUrlInteractionSpec(url = url, domain = domain, isRedirect = eu.bool("isRedirect") ?: false),
                rawMemberKey = "executeUrl",
            )
        }
        obj.obj("downloadUrl")?.let { du ->
            val url = nonEmpty(du.str("url")) ?: ""
            return RequestedInteraction(
                kind = RequestedInteraction.MemberKind.DOWNLOAD_URL,
                downloadUrl = DownloadUrlInteractionSpec(
                    url = url,
                    origin = nonEmpty(du.str("origin")) ?: url.substringAfter("://", "unknown").substringBefore('/'),
                    fileName = nonEmpty(du.str("fileName")) ?: url.substringAfterLast('/').ifEmpty { "download.bin" },
                    mimeType = nonEmpty(du.str("mimeType")) ?: "application/octet-stream",
                    destinationFolder = nonEmpty(du.str("destinationFolder")) ?: "~/Downloads",
                ),
                rawMemberKey = "downloadUrl",
            )
        }
        obj.obj("browserUpload")?.let { bu ->
            return RequestedInteraction(
                kind = RequestedInteraction.MemberKind.BROWSER_UPLOAD,
                browserUpload = BrowserUploadInteractionSpec(
                    origin = nonEmpty(bu.str("origin")) ?: "https://app.example.com",
                    fileNames = bu.arr("fileNames")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
                ),
                rawMemberKey = "browserUpload",
            )
        }
        obj.obj("workflowScript")?.let { ws ->
            return RequestedInteraction(
                kind = RequestedInteraction.MemberKind.WORKFLOW_SCRIPT,
                workflowScript = WorkflowScriptInteractionSpec(
                    title = nonEmpty(ws.str("title")) ?: "Dynamic Workflow",
                    pythonScript = nonEmpty(ws.str("pythonScript")) ?: "",
                    phaseNames = ws.arr("phaseNames")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
                ),
                rawMemberKey = "workflowScript",
            )
        }
        obj.obj("mcp")?.let { mcp ->
            return RequestedInteraction(
                kind = RequestedInteraction.MemberKind.MCP,
                mcpServerName = nonEmpty(mcp.str("serverName")) ?: "mcp-server",
                mcpToolName = nonEmpty(mcp.str("toolName")) ?: "invoke_tool",
                pluginName = nonEmpty(mcp.str("pluginName")),
                rawMemberKey = "mcp",
            )
        }
        // Fallback: preserve exact wire key for any other upstream oneof member (`deploy`, `browserAction`, etc.)
        val firstMemberKey = obj.keys.firstOrNull { key -> key != "metadata" && obj[key] is JsonObject }
            ?: obj.keys.firstOrNull { key -> obj[key] is JsonObject }
        if (firstMemberKey != null) {
            val mapped = RequestedInteraction.MemberKind.fromWireKey(firstMemberKey)
                ?: RequestedInteraction.MemberKind.APPROVAL_INTERACTION
            val summary = obj.obj(firstMemberKey)?.let { extractSummaryFromUnknownObject(it) }
            return RequestedInteraction(
                kind = mapped,
                rawMemberKey = firstMemberKey,
                rawSummary = summary,
                rawWireFieldNumber = null,
            )
        }
        return null
    }

    private fun extractErrorMessagePayload(element: JsonElement?): ErrorMessagePayload {
        if (element == null) return ErrorMessagePayload()
        if (element is JsonPrimitive) {
            return ErrorMessagePayload(message = nonEmpty(element.contentOrNull).orEmpty())
        }
        val errObj = element as? JsonObject ?: return ErrorMessagePayload()
        val nestedErr = errObj.obj("error")
            ?: errObj.obj("errorDetails")
            ?: errObj.obj("error_details")
            ?: errObj.obj("details")
            ?: errObj.obj("cortexError")
            ?: errObj.obj("cortex_error")
        val scopes = listOfNotNull(nestedErr, errObj)

        fun firstString(vararg keys: String): String? {
            for (scope in scopes) {
                for (key in keys) {
                    val prim = scope[key] as? JsonPrimitive ?: continue
                    if (prim.isString) {
                        nonEmpty(prim.contentOrNull)?.let { return it }
                    }
                }
            }
            return null
        }

        fun firstErrorCode(): String? {
            val codeKeys = listOf(
                "httpStatusCode", "http_status_code",
                "errorCode", "error_code",
                "statusCode", "status_code",
                "grpcCode", "grpc_code",
                "code",
            )
            for (scope in scopes) {
                for (key in codeKeys) {
                    val prim = scope[key] as? JsonPrimitive ?: continue
                    val raw = nonEmpty(prim.contentOrNull) ?: continue
                    val upper = raw.uppercase()
                    if (raw == "0" || upper == "OK" || upper.endsWith("_UNSPECIFIED")) continue
                    return if (key.contains("http", ignoreCase = true) && raw.all { it.isDigit() }) {
                        "HTTP $raw"
                    } else {
                        raw
                    }
                }
            }
            return null
        }

        val userMsg = firstString("userErrorMessage", "user_error_message")
        val shortErr = firstString("shortError", "short_error")
        val plainMsg = firstString(
            "message", "errorMessage", "error_message",
            "text", "reason", "description", "summary", "error",
        )
        val fullErr = firstString(
            "fullError", "full_error", "details", "rawError", "raw_error", "stackTrace", "stack_trace",
        )
        val code = firstErrorCode()

        val primary = userMsg
            ?: shortErr
            ?: plainMsg
            ?: fullErr
            ?: extractSummaryFromUnknownObject(errObj, maxDepth = 3)
            ?: ""

        val detail = when {
            fullErr != null && fullErr != primary -> {
                if (shortErr != null &&
                    shortErr != primary &&
                    userMsg != null &&
                    shortErr.contains(' ') &&
                    !fullErr.contains(shortErr, ignoreCase = true)
                ) {
                    "$shortErr\n\n$fullErr"
                } else {
                    fullErr
                }
            }
            shortErr != null && shortErr != primary && userMsg != null -> shortErr
            else -> null
        }

        return ErrorMessagePayload(
            message = primary,
            detail = detail,
            errorCode = code,
        )
    }

    private fun extractFallbackSummaryFromUnknownStep(obj: JsonObject): String? {
        for ((key, value) in obj) {
            if (key == "metadata" || key == "requestedInteraction") continue
            val nested = value as? JsonObject ?: continue
            extractSummaryFromUnknownObject(nested, maxDepth = 3)?.let { return it }
        }
        return extractSummaryFromUnknownObject(obj, maxDepth = 2)
    }

    private val IGNORED_UNKNOWN_SUMMARY_KEYS: Set<String> = setOf(
        "type", "status", "cascadeId", "stepIndex", "id", "callId", "toolCallId", "tool_call_id",
        "WaitMsBeforeAsync", "BypassSandbox", "IsDaemon", "NotificationTimeoutSeconds",
        "StartLine", "EndLine", "ByteOffset", "Overwrite", "Append",
    )

    private fun extractSummaryFromUnknownObject(obj: JsonObject, maxDepth: Int = 2): String? {
        val preferredKeys = listOf(
            "userErrorMessage", "user_error_message",
            "shortError", "short_error",
            "toolSummary", "tool_summary",
            "displayText", "display_text",
            "displayName", "display_name",
            "summary", "title", "description", "Description", "query", "Query",
            "CommandLine", "commandLine", "proposedCommandLine", "command",
            "fileUri", "filePath", "Path", "path", "url", "Url",
            "message", "text", "label", "reason", "Prompt", "prompt", "Role", "role",
            "content", "focus", "name",
            "fullError", "full_error",
        )
        for (k in preferredKeys) {
            val prim = obj[k] as? JsonPrimitive ?: continue
            if (prim.isString) {
                nonEmpty(prim.contentOrNull)?.let { return it.take(240) }
            }
        }
        if (maxDepth > 0) {
            val priorityNestedKeys = listOf("args", "arguments", "input", "parameters", "params")
            for (nk in priorityNestedKeys) {
                val nested = obj[nk] as? JsonObject ?: continue
                extractSummaryFromUnknownObject(nested, maxDepth = maxDepth - 1)?.let { return it }
            }
        }
        for ((key, value) in obj) {
            if (key in IGNORED_UNKNOWN_SUMMARY_KEYS) continue
            val prim = value as? JsonPrimitive ?: continue
            if (prim.isString) {
                nonEmpty(prim.contentOrNull)?.let { return it.take(240) }
            }
        }
        if (maxDepth > 0) {
            for ((key, value) in obj) {
                if (key == "metadata" || key == "requestedInteraction") continue
                val nested = value as? JsonObject ?: continue
                extractSummaryFromUnknownObject(nested, maxDepth = maxDepth - 1)?.let { return it }
            }
        }
        return null
    }

    public fun parseProtoTimestampEpochMs(element: JsonElement?): Long? {
        if (element == null) return null
        if (element is JsonObject) {
            val secs = (element["seconds"] as? JsonPrimitive)?.fastLongOrNull()
                ?: return null
            val nanos = (element["nanos"] as? JsonPrimitive)?.fastLongOrNull()
                ?: 0L
            return secs * 1000L + (nanos / 1_000_000L)
        }
        val raw = (element as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        raw.toLongOrNull()?.let { numeric ->
            return if (numeric > 10_000_000_000L) numeric else numeric * 1000L
        }
        return parseRfc3339EpochMs(raw)
    }

    /**
     * Pure Kotlin Multiplatform RFC-3339 parser (`YYYY-MM-DDTHH:MM:SS(.frac)?(Z|±HH:MM)` -> epoch millis).
     */
    public fun parseRfc3339EpochMs(raw: String): Long? {
        val m = RFC3339_REGEX.matchEntire(raw.trim()) ?: return null
        val year = m.groupValues[1].toIntOrNull() ?: return null
        val month = m.groupValues[2].toIntOrNull() ?: return null
        val day = m.groupValues[3].toIntOrNull() ?: return null
        val hour = m.groupValues[4].toIntOrNull() ?: return null
        val minute = m.groupValues[5].toIntOrNull() ?: return null
        val second = m.groupValues[6].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..60) return null

        val fracDigits = m.groupValues[7]
        val millis = if (fracDigits.isEmpty()) {
            0L
        } else {
            fracDigits.take(3).padEnd(3, '0').toLongOrNull() ?: 0L
        }

        val tz = m.groupValues[8]
        val tzOffsetSeconds = if (tz.equals("Z", ignoreCase = true)) {
            0L
        } else {
            val sign = if (tz.startsWith("-")) -1L else 1L
            val tzH = tz.substring(1, 3).toLongOrNull() ?: return null
            val tzM = tz.substring(4, 6).toLongOrNull() ?: return null
            sign * (tzH * 3600L + tzM * 60L)
        }

        val days = daysFromCivil(year.toLong(), month.toLong(), day.toLong())
        val totalSeconds = days * 86_400L + hour * 3600L + minute * 60L + second - tzOffsetSeconds
        return totalSeconds * 1000L + millis
    }

    // Howard Hinnant's civil-to-days algorithm (days since 1970-01-01)
    private fun daysFromCivil(year: Long, month: Long, day: Long): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val m = month + if (month > 2) -3 else 9
        val doy = (153 * m + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    public fun buildLiveStatusSubtitle(
        status: CortexStepStatus,
        stepCount: Int,
        isUnread: Boolean,
        explicitSubtitle: String? = null,
        isBackgroundWorking: Boolean = false,
        backgroundTaskCount: Int = 0,
        hasRunningSubagents: Boolean = false,
    ): String {
        if (!explicitSubtitle.isNullOrBlank()) return explicitSubtitle.trim()
        return when (status) {
            CortexStepStatus.IN_PROGRESS -> if (stepCount > 0) "Running · Step $stepCount" else "Running..."
            CortexStepStatus.PENDING -> "Queued · Waiting to start"
            CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> "Needs review · Waiting on you"
            CortexStepStatus.ERROR -> if (stepCount > 0) "Error · Step $stepCount" else "Error"
            CortexStepStatus.CANCELLED -> if (stepCount > 0) "Stopped · $stepCount steps" else "Stopped"
            CortexStepStatus.DONE -> when {
                hasRunningSubagents -> if (stepCount > 0) "Running · Step $stepCount" else "Running..."
                isBackgroundWorking -> {
                    val count = maxOf(backgroundTaskCount, 1)
                    if (count == 1) "1 task running" else "$count tasks running"
                }
                isUnread -> if (stepCount > 0) "Done · New reply · $stepCount steps" else "Done · New reply"
                else -> if (stepCount > 0) "Done · $stepCount steps" else "Done"
            }
            CortexStepStatus.UNSPECIFIED -> when {
                hasRunningSubagents -> if (stepCount > 0) "Running · Step $stepCount" else "Running..."
                isBackgroundWorking -> {
                    val count = maxOf(backgroundTaskCount, 1)
                    if (count == 1) "1 task running" else "$count tasks running"
                }
                isUnread -> if (stepCount > 0) "New reply · $stepCount steps" else "New reply"
                else -> if (stepCount > 0) "Idle · $stepCount steps" else "Idle"
            }
        }
    }

    private fun resolveStepType(el: JsonElement?): CortexStepType {
        val prim = el as? JsonPrimitive ?: return CortexStepType.UNSPECIFIED
        prim.fastIntOrNull()?.let { return ProtobufStepCodec.decodeStepType(it) }
        val raw = prim.contentOrNull?.trim()?.uppercase() ?: return CortexStepType.UNSPECIFIED
        if (raw.isEmpty()) return CortexStepType.UNSPECIFIED
        CortexStepType.entries.firstOrNull { it.jsonName == raw || it.name == raw }?.let { return it }
        return when {
            raw.contains("USER_INPUT") -> CortexStepType.USER_INPUT
            raw.contains("PLANNER_RESPONSE") -> CortexStepType.PLANNER_RESPONSE
            raw.contains("NOTIFY_USER") -> CortexStepType.NOTIFY_USER
            raw.contains("RUN_COMMAND") || raw.contains("SHELL") -> CortexStepType.RUN_COMMAND
            raw.contains("CODE_ACTION") || raw.contains("REPLACE_FILE") || raw.contains("WRITE_TO_FILE") -> CortexStepType.CODE_ACTION
            raw.contains("VIEW_FILE") -> CortexStepType.VIEW_FILE
            raw.contains("LIST_DIR") -> CortexStepType.LIST_DIRECTORY
            raw.contains("SEARCH") || raw.contains("GREP") || raw.contains("FIND") -> CortexStepType.SEARCH
            raw.contains("TASK_BOUNDARY") -> CortexStepType.TASK_BOUNDARY
            raw.contains("READ_URL_CONTENT") -> CortexStepType.READ_URL_CONTENT
            raw.contains("BROWSER_SUBAGENT") || raw.contains("BROWSER_") || raw.contains("EXECUTE_URL") ->
                CortexStepType.BROWSER_SUBAGENT
            raw.contains("SUBAGENT") -> CortexStepType.SUBAGENT_INVOCATION
            raw.contains("DYNAMIC_WORKFLOW") -> CortexStepType.DYNAMIC_WORKFLOW
            raw.contains("SWARM") -> CortexStepType.SWARM_BOARD
            raw.contains("MCP") -> CortexStepType.MCP_TOOL_CALL
            raw.contains("ERROR_MESSAGE") -> CortexStepType.ERROR_MESSAGE
            raw.contains("CHECKPOINT") -> CortexStepType.CHECKPOINT
            raw.contains("EPHEMERAL_MESSAGE") ||
                raw.contains("SYSTEM_MESSAGE") ||
                raw.contains("SYSTEM_PROMPT") ||
                raw.contains("INTERNAL_MESSAGE") ||
                raw.contains("UPDATE_FOCUS") ||
                raw.contains("UPDATE_STEPS") -> CortexStepType.EPHEMERAL_MESSAGE
            raw.contains("CONVERSATION_HISTORY") -> CortexStepType.CONVERSATION_HISTORY
            raw.contains("CODE_ACKNOWLEDGEMENT") -> CortexStepType.CODE_ACKNOWLEDGEMENT
            raw.contains("KNOWLEDGE_ARTIFACTS") -> CortexStepType.KNOWLEDGE_ARTIFACTS
            raw.contains("ASK_QUESTION") || raw.contains("COMMAND_STATUS") -> CortexStepType.COMMAND_STATUS
            CascadeStep.isGenericRawTypeName(raw) -> CortexStepType.GENERIC
            else -> CortexStepType.UNSPECIFIED
        }
    }

    private fun resolveStepStatus(el: JsonElement?): CortexStepStatus {
        val prim = el as? JsonPrimitive ?: return CortexStepStatus.DONE
        prim.fastIntOrNull()?.let { return ProtobufStepCodec.decodeStepStatus(it) }
        val raw = prim.contentOrNull?.trim()
        return if (!raw.isNullOrEmpty()) CortexStepStatus.fromJsonName(raw) else CortexStepStatus.DONE
    }

    private fun selectPrimaryWorkspaceObject(workspaces: List<JsonObject>): JsonObject? {
        if (workspaces.isEmpty()) return null
        for (entry in workspaces) {
            val raw = (entry.str("workspaceFolderAbsoluteUri") ?: entry.str("workspaceUri") ?: "").trim()
            if (AntigravityCloudDetector.isGenericContainerUri(raw)) continue
            val lower = raw.lowercase()
            if (lower.startsWith("cloud://") ||
                lower.startsWith("vscode-remote://") ||
                lower.startsWith("vscode-vfs://") ||
                lower.startsWith("https://github.com/")
            ) {
                return entry
            }
        }
        return workspaces.firstOrNull { entry ->
            val raw = (entry.str("workspaceFolderAbsoluteUri") ?: entry.str("workspaceUri") ?: "").trim()
            raw.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(raw)
        }
    }

    private fun extractWorkspaceDisplayName(uri: String): String {
        val trimmed = uri.trim()
        if (trimmed.startsWith("cloud://", ignoreCase = true)) {
            val tail = trimmed.drop("cloud://".length).trim('/')
            return tail.substringAfterLast('/').ifEmpty { tail }
        }
        val clean = ResolvedEmbedResource.normalizePath(trimmed).trimEnd('/')
        return clean.substringAfterLast('/').ifEmpty { clean }
    }

    private fun parseDurationSeconds(el: JsonElement?): Double? {
        val prim = el as? JsonPrimitive ?: return null
        prim.doubleOrNull?.let { return it }
        val raw = prim.contentOrNull?.trim()?.removeSuffix("s") ?: return null
        return raw.toDoubleOrNull()
    }

    private fun extractCodeActionDiffLines(
        ca: JsonObject,
        actionSpec: JsonObject?,
    ): List<String> {
        val maxLines = 1200
        val maxBytes = 262_144
        val result = mutableListOf<String>()
        var totalBytes = 0

        fun appendLine(line: String): Boolean {
            if (result.size >= maxLines) return false
            val lineBytes = line.encodeToByteArray().size + 1
            if (totalBytes + lineBytes > maxBytes) return false
            result.add(line)
            totalBytes += lineBytes
            return true
        }

        // 1. Structured unified diff lines arrays (`actionResult.edit.diff.unifiedDiff.lines`, etc.)
        val lineArrays = listOfNotNull(
            ca.obj("actionResult")?.obj("edit")?.obj("diff")?.obj("unifiedDiff")?.arr("lines"),
            ca.obj("diff")?.obj("unifiedDiff")?.arr("lines"),
            ca.obj("unifiedDiff")?.arr("lines"),
            ca.arr("diffPreviewLines"),
        )
        for (arr in lineArrays) {
            if (arr.isEmpty()) continue
            for (item in arr) {
                val formatted = when (item) {
                    is JsonObject -> {
                        val lineText = item.str("text") ?: ""
                        val kind = (item.str("type") ?: "").uppercase()
                        when {
                            kind.contains("DELETE") || kind.contains("REMOVE") -> "-$lineText"
                            kind.contains("INSERT") || kind.contains("ADD") -> "+$lineText"
                            kind.contains("HUNK") || kind.contains("HEADER") -> lineText
                            else -> " $lineText"
                        }
                    }
                    is JsonPrimitive -> item.contentOrNull
                    else -> null
                } ?: continue
                if (!appendLine(formatted)) break
            }
            if (result.isNotEmpty()) return result
        }

        // 2. Raw unified diff text strings (`unifiedDiff`, `patch`, `diff`)
        val rawPatches = listOfNotNull(
            nonEmpty(ca.obj("actionResult")?.obj("edit")?.obj("diff")?.str("unifiedDiff")),
            nonEmpty(ca.str("unifiedDiff")),
            nonEmpty(ca.str("patch")),
            nonEmpty(ca.str("diff")),
        )
        for (rawPatch in rawPatches) {
            for (line in rawPatch.replace("\r\n", "\n").split('\n')) {
                if (!appendLine(line)) break
            }
            if (result.isNotEmpty()) return result
        }

        // 3. `replacementChunks` or direct `targetContent` -> `replacementContent` edits
        val chunks = ca.arr("replacementChunks")
            ?: ca.arr("ReplacementChunks")
            ?: actionSpec?.obj("replaceFileContent")?.arr("replacementChunks")
            ?: actionSpec?.obj("editFile")?.arr("replacementChunks")
        if (chunks != null && chunks.isNotEmpty()) {
            for (chunkEl in chunks) {
                val chunk = chunkEl as? JsonObject ?: continue
                val startLine = chunk.int("startLine") ?: chunk.int("StartLine")
                if (startLine != null && startLine > 0) {
                    if (!appendLine("@@ -$startLine +$startLine @@")) break
                }
                val targetContent = chunk.str("targetContent") ?: chunk.str("TargetContent")
                val replacementContent = chunk.str("replacementContent") ?: chunk.str("ReplacementContent")
                if (!targetContent.isNullOrEmpty()) {
                    for (line in targetContent.replace("\r\n", "\n").split('\n')) {
                        if (!appendLine("-$line")) break
                    }
                }
                if (!replacementContent.isNullOrEmpty()) {
                    for (line in replacementContent.replace("\r\n", "\n").split('\n')) {
                        if (!appendLine("+$line")) break
                    }
                }
            }
            if (result.isNotEmpty()) return result
        }

        val directTarget = ca.str("targetContent")
            ?: ca.str("TargetContent")
            ?: actionSpec?.obj("replaceFileContent")?.str("targetContent")
        val directReplacement = ca.str("replacementContent")
            ?: ca.str("ReplacementContent")
            ?: actionSpec?.obj("replaceFileContent")?.str("replacementContent")
        if (!directTarget.isNullOrEmpty() || !directReplacement.isNullOrEmpty()) {
            val startLine = ca.int("startLine")
                ?: ca.int("StartLine")
                ?: actionSpec?.obj("replaceFileContent")?.int("startLine")
            if (startLine != null && startLine > 0) {
                appendLine("@@ -$startLine +$startLine @@")
            }
            if (!directTarget.isNullOrEmpty()) {
                for (line in directTarget.replace("\r\n", "\n").split('\n')) {
                    if (!appendLine("-$line")) break
                }
            }
            if (!directReplacement.isNullOrEmpty()) {
                for (line in directReplacement.replace("\r\n", "\n").split('\n')) {
                    if (!appendLine("+$line")) break
                }
            }
        }

        return result
    }

    /**
     * Parses `.exa.codeium_common_pb.AgentPermissionPreset` from a protojson element (int or string).
     * Returns `null` for `UNSPECIFIED (0)`, `NONE (5)`, `INHERIT_GLOBAL`, or absent values.
     */
    public fun parseAgentPermissionPreset(element: JsonElement?): AgentPermissionPreset? {
        val prim = element as? JsonPrimitive ?: return null
        if (prim is JsonNull) return null
        val intVal = prim.fastIntOrNull()
        if (intVal != null) {
            return AgentPermissionPreset.fromProtoValue(rawInt = intVal)
        }
        return AgentPermissionPreset.fromProtoValue(rawString = prim.contentOrNull)
    }

    /**
     * Resolves the paired Desktop (`This Computer`) global permission preset from a
     * `JetboxReadUserConfig` or `JetboxSubscribeToState` payload (`userConfig.userSettings`).
     * Mirrors Antigravity Web's exact `permissionPreset` -> `autoExecutionPolicy` fallback order.
     */
    public fun decodeLocalPermissionPresetFromUserConfig(root: JsonObject): AgentPermissionPreset? {
        val stateObj = root.obj("state")
        val userConfig = root.obj("userConfig")
            ?: root.obj("user_config")
            ?: stateObj?.obj("userConfig")
            ?: stateObj?.obj("user_config")
        val userSettings = userConfig?.obj("userSettings")
            ?: userConfig?.obj("user_settings")
            ?: root.obj("userSettings")
            ?: root.obj("user_settings")
            ?: return null

        val explicitPreset = parseAgentPermissionPreset(
            userSettings["permissionPreset"] ?: userSettings["permission_preset"],
        )
        if (explicitPreset != null) {
            return explicitPreset.resolveForRuntime(isRemote = false)
        }

        val autoExecEl = userSettings["autoExecutionPolicy"] ?: userSettings["auto_execution_policy"]
        val autoExecPrim = autoExecEl as? JsonPrimitive
        val autoExecInt = autoExecPrim?.fastIntOrNull()
        val autoExecStr = autoExecPrim?.contentOrNull?.trim()?.uppercase().orEmpty()

        return when {
            autoExecInt == 3 || autoExecStr == "EAGER" || autoExecStr.endsWith("_EAGER") ->
                AgentPermissionPreset.TURBO
            autoExecInt == 2 || autoExecStr == "AUTO" || autoExecStr.endsWith("_AUTO") ->
                AgentPermissionPreset.AUTO
            autoExecInt == 4 || autoExecStr == "PROCEED_IN_SANDBOX" || autoExecStr.endsWith("_PROCEED_IN_SANDBOX") ->
                AgentPermissionPreset.REQUEST_REVIEW
            autoExecInt == 1 || autoExecStr == "OFF" || autoExecStr.endsWith("_OFF") ->
                AgentPermissionPreset.REQUEST_REVIEW
            else -> AgentPermissionPreset.REQUEST_REVIEW
        }
    }

    /**
     * Resolves the `Remote` global permission preset from a `GetPermissionSettings` response.
     * Mirrors Antigravity v2.39+: `REQUEST_REVIEW`/`DEFAULT`/`VETTED`/`AUTO` -> Request Review;
     * `TURBO`/`UNSPECIFIED`/`NONE`/omitted -> Turbo.
     */
    public fun decodeRemotePermissionPresetFromSettings(root: JsonObject): AgentPermissionPreset {
        val rawEl = root["globalPreset"]
            ?: root["global_preset"]
            ?: root["preset"]
        val parsed = parseAgentPermissionPreset(rawEl)
        return when (parsed) {
            AgentPermissionPreset.REQUEST_REVIEW,
            AgentPermissionPreset.DEFAULT_POLICY,
            AgentPermissionPreset.AUTO,
            -> AgentPermissionPreset.REQUEST_REVIEW
            AgentPermissionPreset.TURBO,
            AgentPermissionPreset.INHERIT_GLOBAL,
            null,
            -> AgentPermissionPreset.TURBO
        }
    }

    private fun nonEmpty(value: String?): String? =
        value?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.fastIntOrNull()
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

    private val RFC3339_REGEX = Regex(
        """^(\d{4})-(\d{2})-(\d{2})[Tt ](\d{2}):(\d{2}):(\d{2})(?:\.(\d+))?([Zz]|[+-]\d{2}:\d{2})$"""
    )

    /**
     * Formats an epoch timestamp in milliseconds as an RFC 3339 / ISO-8601 UTC string
     * (`YYYY-MM-DDTHH:MM:SS.mmmZ`) in pure Kotlin without platform date formatter dependencies.
     */
    public fun formatIso8601Utc(epochMs: Long): String {
        val clampedMs = epochMs.coerceAtLeast(0L)
        val totalSeconds = clampedMs / 1000L
        val millis = (clampedMs % 1000L).toInt()
        val daysSinceEpoch = totalSeconds / 86_400L
        val secondsOfDay = (totalSeconds % 86_400L).toInt()

        val hour = secondsOfDay / 3600
        val minute = (secondsOfDay % 3600) / 60
        val second = secondsOfDay % 60

        // Howard Hinnant's civil-from-days algorithm (Gregorian calendar).
        val z = daysSinceEpoch + 719_468L
        val era = (if (z >= 0) z else z - 146_096L) / 146_097L
        val doe = (z - era * 146_097L).toInt() // [0, 146096]
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365 // [0, 399]
        val y = yoe.toLong() + era * 400L
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100) // [0, 365]
        val mp = (5 * doy + 2) / 153 // [0, 11]
        val day = doy - (153 * mp + 2) / 5 + 1 // [1, 31]
        val month = mp + (if (mp < 10) 3 else -9) // [1, 12]
        val year = y + (if (month <= 2) 1L else 0L)

        fun pad(value: Long, width: Int): String = value.toString().padStart(width, '0')
        return "${pad(year, 4)}-${pad(month.toLong(), 2)}-${pad(day.toLong(), 2)}" +
            "T${pad(hour.toLong(), 2)}:${pad(minute.toLong(), 2)}:${pad(second.toLong(), 2)}" +
            ".${pad(millis.toLong(), 3)}Z"
    }

    private fun formatJsonScopeMentionChip(item: UserInputItem): String {
        val label = item.label?.trim().orEmpty()
        if (label.isEmpty()) return ""
        return when (item.scopeKind) {
            ContextScopeKind.SLASH_COMMAND -> if (label.startsWith("/")) label else "/$label"
            ContextScopeKind.DIRECTORY -> {
                val base = label.trimEnd('/')
                if (base.isEmpty()) "" else if (base.startsWith("@")) "$base/" else "@$base/"
            }
            ContextScopeKind.FILE_LINE_RANGE, ContextScopeKind.QUOTE, ContextScopeKind.TEXT_BLOCK -> label
            else -> if (label.startsWith("@") || label.startsWith("/")) label else "@$label"
        }
    }

    private fun jsonBasenameFromUri(uri: String): String {
        val normalized = ResolvedEmbedResource.normalizePath(uri).trimEnd('/')
        return normalized.substringAfterLast('/').ifEmpty { normalized }
    }

    private fun jsonFormatLineRangeLabel(base: String, startLine: Int?, endLine: Int?): String = when {
        startLine != null && endLine != null && endLine > startLine -> "$base #L$startLine-$endLine"
        startLine != null && startLine > 0 -> "$base #L$startLine"
        else -> base
    }

    private fun classifyJsonTextBlockScope(
        label: String?,
        content: String?,
        fileUri: String?,
        startLine: Int?,
        endLine: Int?,
    ): UserInputItem {
        val trimmedLabel = label?.trim().orEmpty()
        if (trimmedLabel.equals("Quote", ignoreCase = true) || trimmedLabel.startsWith("Quote", ignoreCase = true)) {
            val preview = content?.trim()?.lineSequence()?.firstOrNull()?.take(80)
            return UserInputItem.scope(ContextScopeKind.QUOTE, "Quote", secondaryLabel = preview)
        }
        val sideQuestionMatch = JSON_SIDE_QUESTION_REGEX.matchEntire(trimmedLabel)
        if (sideQuestionMatch != null) {
            val convId = sideQuestionMatch.groupValues[1].trim()
            val title = sideQuestionMatch.groupValues[2].trim().ifEmpty { "Side question" }
            return UserInputItem.scope(ContextScopeKind.SIDE_QUESTION, title, targetUri = "conversation://$convId")
        }
        if (trimmedLabel.equals("code_block", ignoreCase = true) || trimmedLabel.startsWith("code_block", ignoreCase = true)) {
            val display = if (!fileUri.isNullOrBlank()) jsonBasenameFromUri(fileUri) else "Code block"
            return UserInputItem.scope(ContextScopeKind.CODE_BLOCK, display, targetUri = fileUri)
        }
        if (trimmedLabel.startsWith("MCP App:", ignoreCase = true)) {
            val appName = trimmedLabel.substringAfter(":").trim().ifEmpty { "MCP App" }
            return UserInputItem.scope(ContextScopeKind.MCP_APP, appName)
        }
        if (!fileUri.isNullOrBlank()) {
            val base = jsonBasenameFromUri(fileUri)
            val rangeLabel = jsonFormatLineRangeLabel(base, startLine, endLine)
            val kind = if (startLine != null && startLine > 0) ContextScopeKind.FILE_LINE_RANGE else ContextScopeKind.TEXT_BLOCK
            return UserInputItem.scope(kind, rangeLabel, targetUri = fileUri)
        }
        if (trimmedLabel.startsWith("file://") || (trimmedLabel.startsWith("/") && trimmedLabel.indexOf('/', 1) > 0)) {
            val base = jsonBasenameFromUri(trimmedLabel.substringBefore("#").substringBefore(":"))
            val rangeLabel = jsonFormatLineRangeLabel(base, startLine, endLine)
            return UserInputItem.scope(ContextScopeKind.FILE_LINE_RANGE, rangeLabel, targetUri = trimmedLabel)
        }
        val fallback = trimmedLabel.ifEmpty { content?.trim()?.lineSequence()?.firstOrNull()?.take(40) ?: "Text block" }
        return UserInputItem.scope(ContextScopeKind.TEXT_BLOCK, fallback)
    }

    private fun decodeJsonContextScopeItem(innerItem: JsonObject): UserInputItem? {
        innerItem.obj("file")?.let { o ->
            val uri = nonEmpty(o.str("absoluteUri")) ?: nonEmpty(o.str("absolute_uri")) ?: nonEmpty(o.str("relativePath")) ?: nonEmpty(o.str("relative_path"))
            val label = nonEmpty(o.str("label")) ?: uri?.let { jsonBasenameFromUri(it) } ?: "File"
            return UserInputItem.scope(ContextScopeKind.FILE, label, targetUri = uri)
        }
        innerItem.obj("directory")?.let { o ->
            val uri = nonEmpty(o.str("absoluteUri")) ?: nonEmpty(o.str("absolute_uri")) ?: nonEmpty(o.str("relativePath")) ?: nonEmpty(o.str("relative_path"))
            val label = nonEmpty(o.str("label")) ?: uri?.let { jsonBasenameFromUri(it) } ?: "Folder"
            return UserInputItem.scope(ContextScopeKind.DIRECTORY, label, targetUri = uri)
        }
        innerItem.obj("repository")?.let { o ->
            val repoInfo = o.obj("repoInfo") ?: o.obj("repo_info")
            val repoName = nonEmpty(repoInfo?.str("repoName")) ?: nonEmpty(repoInfo?.str("repo_name")) ?: nonEmpty(repoInfo?.str("name"))
                ?: nonEmpty(o.str("repoName")) ?: nonEmpty(o.str("repo_name")) ?: nonEmpty(o.str("name"))
            val baseUrl = nonEmpty(repoInfo?.str("baseGitUrl")) ?: nonEmpty(repoInfo?.str("base_git_url"))
            val uri = (if (baseUrl != null && repoName != null) "${baseUrl.trimEnd('/')}/$repoName" else baseUrl)
                ?: nonEmpty(o.str("absoluteUri")) ?: nonEmpty(o.str("absolute_uri")) ?: nonEmpty(o.str("path"))
            val label = repoName?.substringAfterLast('/')?.ifEmpty { repoName } ?: uri?.let { jsonBasenameFromUri(it) } ?: "Repository"
            return UserInputItem.scope(ContextScopeKind.REPOSITORY, label, targetUri = uri)
        }
        (innerItem.obj("codeContext") ?: innerItem.obj("code_context"))?.let { o ->
            val uri = nonEmpty(o.str("fileUri")) ?: nonEmpty(o.str("file_uri")) ?: nonEmpty(o.str("absoluteUri")) ?: nonEmpty(o.str("absolute_uri"))
            val label = nonEmpty(o.str("nodeName")) ?: nonEmpty(o.str("node_name")) ?: nonEmpty(o.str("name")) ?: uri?.let { jsonBasenameFromUri(it) } ?: "Code context"
            return UserInputItem.scope(ContextScopeKind.CODE_CONTEXT, label, targetUri = uri)
        }
        (innerItem.obj("cciWithSubrange") ?: innerItem.obj("cci_with_subrange"))?.let { o ->
            val cci = o.obj("cci")
            val name = nonEmpty(cci?.str("nodeName")) ?: nonEmpty(cci?.str("node_name")) ?: nonEmpty(cci?.str("name"))
                ?: nonEmpty(o.str("nodeName")) ?: nonEmpty(o.str("node_name")) ?: nonEmpty(o.str("name")) ?: "Code range"
            val startLine = o.int("startLine") ?: o.int("start_line")
            val endLine = o.int("endLine") ?: o.int("end_line")
            return UserInputItem.scope(ContextScopeKind.CCI_WITH_SUBRANGE, jsonFormatLineRangeLabel(name, startLine, endLine))
        }
        (innerItem.obj("repositoryPath") ?: innerItem.obj("repository_path"))?.let { o ->
            val path = nonEmpty(o.str("relativePath")) ?: nonEmpty(o.str("relative_path")) ?: nonEmpty(o.str("path")) ?: nonEmpty(o.str("absoluteUri")) ?: nonEmpty(o.str("absolute_uri"))
            val label = path?.let { jsonBasenameFromUri(it) } ?: "Repository path"
            return UserInputItem.scope(ContextScopeKind.REPOSITORY_PATH, label, targetUri = path)
        }
        innerItem.obj("slack")?.let { o ->
            val url = nonEmpty(o.str("url")) ?: nonEmpty(o.str("permalink"))
            val label = nonEmpty(o.str("displayName")) ?: nonEmpty(o.str("display_name")) ?: nonEmpty(o.str("channelName")) ?: nonEmpty(o.str("channel_name")) ?: nonEmpty(o.str("title")) ?: nonEmpty(o.str("name")) ?: "Slack"
            return UserInputItem.scope(ContextScopeKind.SLACK, label, targetUri = url)
        }
        innerItem.obj("github")?.let { o ->
            val url = nonEmpty(o.str("url"))
            val label = nonEmpty(o.str("displayName")) ?: nonEmpty(o.str("display_name")) ?: nonEmpty(o.str("title")) ?: nonEmpty(o.str("name")) ?: url?.let { UserPromptCapsuleParser.formatLinkDisplayLabel(it) } ?: "GitHub"
            return UserInputItem.scope(ContextScopeKind.GITHUB, label, targetUri = url)
        }
        (innerItem.obj("fileLineRange") ?: innerItem.obj("file_line_range"))?.let { o ->
            val uri = nonEmpty(o.str("absoluteUri")) ?: nonEmpty(o.str("absolute_uri"))
            val startLine = o.int("startLine") ?: o.int("start_line")
            val endLine = o.int("endLine") ?: o.int("end_line")
            val base = uri?.let { jsonBasenameFromUri(it) } ?: nonEmpty(o.str("label")) ?: "File"
            val label = jsonFormatLineRangeLabel(base, startLine, endLine)
            val target = if (uri != null && startLine != null && startLine > 0 && !uri.contains("#L")) {
                if (endLine != null && endLine > startLine) "$uri#L$startLine-$endLine" else "$uri#L$startLine"
            } else uri
            return UserInputItem.scope(ContextScopeKind.FILE_LINE_RANGE, label, targetUri = target)
        }
        (innerItem.obj("textBlock") ?: innerItem.obj("text_block"))?.let { o ->
            val label = nonEmpty(o.str("label"))
            val displayLabel = nonEmpty(o.str("displayLabel")) ?: nonEmpty(o.str("display_label"))
            val content = nonEmpty(o.str("content")) ?: nonEmpty(o.str("text"))
            val rangeObj = o.obj("fileLineRange") ?: o.obj("file_line_range")
            val fileUri = nonEmpty(rangeObj?.str("absoluteUri")) ?: nonEmpty(rangeObj?.str("absolute_uri"))
                ?: nonEmpty(o.str("fileUri")) ?: nonEmpty(o.str("file_uri")) ?: nonEmpty(o.str("absoluteUri")) ?: nonEmpty(o.str("absolute_uri"))
            val startLine = rangeObj?.int("startLine") ?: rangeObj?.int("start_line") ?: o.int("startLine") ?: o.int("start_line")
            val endLine = rangeObj?.int("endLine") ?: rangeObj?.int("end_line") ?: o.int("endLine") ?: o.int("end_line")
            val resolved = classifyJsonTextBlockScope(label, content, fileUri, startLine, endLine)
            return if (displayLabel != null && resolved.scopeKind == ContextScopeKind.MCP_APP) resolved.copy(label = displayLabel) else resolved
        }
        innerItem.obj("jira")?.let { o ->
            val key = nonEmpty(o.str("displayName")) ?: nonEmpty(o.str("display_name")) ?: nonEmpty(o.str("key")) ?: nonEmpty(o.str("issueKey")) ?: nonEmpty(o.str("issue_key"))
            val title = nonEmpty(o.str("title")) ?: nonEmpty(o.str("summary"))
            val url = nonEmpty(o.str("url"))
            return UserInputItem.scope(ContextScopeKind.JIRA, key ?: title ?: "Jira", targetUri = url, secondaryLabel = if (key != null && title != key) title else null)
        }
        (innerItem.obj("googleDrive") ?: innerItem.obj("google_drive"))?.let { o ->
            val url = nonEmpty(o.str("url"))
            val label = nonEmpty(o.str("displayName")) ?: nonEmpty(o.str("display_name")) ?: nonEmpty(o.str("title")) ?: nonEmpty(o.str("name")) ?: url?.let { UserPromptCapsuleParser.formatLinkDisplayLabel(it) } ?: "Google Drive"
            return UserInputItem.scope(ContextScopeKind.GOOGLE_DRIVE, label, targetUri = url)
        }
        (innerItem.obj("consoleLog") ?: innerItem.obj("console_log"))?.let { o ->
            val label = nonEmpty(o.str("label")) ?: nonEmpty(o.str("title")) ?: "Console log"
            return UserInputItem.scope(ContextScopeKind.CONSOLE_LOG, label)
        }
        (innerItem.obj("domElement") ?: innerItem.obj("dom_element"))?.let { o ->
            val label = nonEmpty(o.str("label")) ?: nonEmpty(o.str("selector")) ?: nonEmpty(o.str("tagName")) ?: nonEmpty(o.str("tag_name")) ?: "DOM element"
            return UserInputItem.scope(ContextScopeKind.DOM_ELEMENT, label)
        }
        innerItem.obj("recipe")?.let { o ->
            val label = nonEmpty(o.str("title")) ?: nonEmpty(o.str("name")) ?: nonEmpty(o.str("id")) ?: "Workflow"
            val uri = nonEmpty(o.str("uri"))
            return UserInputItem.scope(ContextScopeKind.RECIPE, label, targetUri = uri)
        }
        innerItem.obj("knowledge")?.let { o ->
            val label = nonEmpty(o.str("displayName")) ?: nonEmpty(o.str("display_name")) ?: nonEmpty(o.str("title")) ?: nonEmpty(o.str("name")) ?: nonEmpty(o.str("documentId")) ?: nonEmpty(o.str("id")) ?: "Knowledge"
            val uri = nonEmpty(o.str("url")) ?: nonEmpty(o.str("uri"))
            return UserInputItem.scope(ContextScopeKind.KNOWLEDGE, label, targetUri = uri)
        }
        innerItem.obj("rule")?.let { o ->
            val path = nonEmpty(o.str("rulePath")) ?: nonEmpty(o.str("rule_path")) ?: nonEmpty(o.str("path"))
            val label = nonEmpty(o.str("ruleName")) ?: nonEmpty(o.str("rule_name")) ?: nonEmpty(o.str("name")) ?: path?.let { jsonBasenameFromUri(it) } ?: "Rule"
            val uri = nonEmpty(o.str("uri")) ?: path
            return UserInputItem.scope(ContextScopeKind.RULE, label, targetUri = uri)
        }
        (innerItem.obj("mcpResource") ?: innerItem.obj("mcp_resource"))?.let { o ->
            val uri = nonEmpty(o.str("uri"))
            val label = nonEmpty(o.str("title")) ?: nonEmpty(o.str("name")) ?: uri ?: "MCP resource"
            return UserInputItem.scope(ContextScopeKind.MCP_RESOURCE, label, targetUri = uri)
        }
        (innerItem.obj("browserPage") ?: innerItem.obj("browser_page"))?.let { o ->
            val url = nonEmpty(o.str("url"))
            val label = nonEmpty(o.str("title")) ?: url?.let { UserPromptCapsuleParser.formatLinkDisplayLabel(it) } ?: "Browser page"
            return UserInputItem.scope(ContextScopeKind.BROWSER_PAGE, label, targetUri = url)
        }
        (innerItem.obj("browserCodeBlock") ?: innerItem.obj("browser_code_block"))?.let { o ->
            val url = nonEmpty(o.str("url"))
            val label = nonEmpty(o.str("label")) ?: nonEmpty(o.str("title")) ?: "Browser code"
            return UserInputItem.scope(ContextScopeKind.BROWSER_CODE_BLOCK, label, targetUri = url)
        }
        (innerItem.obj("browserText") ?: innerItem.obj("browser_text"))?.let { o ->
            val url = nonEmpty(o.str("url"))
            val label = nonEmpty(o.str("label")) ?: nonEmpty(o.str("title")) ?: "Browser text"
            return UserInputItem.scope(ContextScopeKind.BROWSER_TEXT, label, targetUri = url)
        }
        innerItem.obj("conversation")?.let { o ->
            val id = nonEmpty(o.str("id")) ?: nonEmpty(o.str("cascadeId")) ?: nonEmpty(o.str("cascade_id"))
            val title = nonEmpty(o.str("title"))
            return UserInputItem.scope(ContextScopeKind.CONVERSATION, title ?: id ?: "Conversation", targetUri = id?.let { "conversation://$it" })
        }
        (innerItem.obj("userActivity") ?: innerItem.obj("user_activity"))?.let { o ->
            val label = nonEmpty(o.str("branch")) ?: nonEmpty(o.str("title")) ?: nonEmpty(o.str("label")) ?: nonEmpty(o.str("commitHash"))?.take(7) ?: nonEmpty(o.str("commit_hash"))?.take(7) ?: "current"
            return UserInputItem.scope(ContextScopeKind.USER_ACTIVITY, label, targetUri = nonEmpty(o.str("id")))
        }
        innerItem.obj("terminal")?.let { o ->
            val label = nonEmpty(o.str("name")) ?: nonEmpty(o.str("title")) ?: nonEmpty(o.str("processId")) ?: nonEmpty(o.str("process_id")) ?: "terminal"
            return UserInputItem.scope(ContextScopeKind.TERMINAL, label)
        }
        (innerItem.obj("mcpPrompt") ?: innerItem.obj("mcp_prompt"))?.let { o ->
            val server = nonEmpty(o.str("serverName")) ?: nonEmpty(o.str("server_name"))
            val name = nonEmpty(o.str("name"))
            val label = nonEmpty(o.str("title")) ?: (if (server != null && name != null) "mcp:$server:$name" else name) ?: "MCP prompt"
            return UserInputItem.scope(ContextScopeKind.MCP_PROMPT, label)
        }
        (innerItem.obj("slashCommand") ?: innerItem.obj("slash_command"))?.let { o ->
            val info = o.obj("info")
            // The name comes first: it is what was picked and sent. The title may be other words.
            val name = nonEmpty(info?.str("name")) ?: nonEmpty(info?.str("displayName")) ?: nonEmpty(info?.str("display_name"))
                ?: nonEmpty(o.str("name")) ?: nonEmpty(o.str("displayName")) ?: nonEmpty(o.str("display_name")) ?: "command"
            val sourceStr = nonEmpty(info?.str("source")) ?: nonEmpty(info?.str("type")) ?: nonEmpty(info?.str("kind"))
                ?: nonEmpty(o.str("source")) ?: nonEmpty(o.str("type"))
            val isSkill = sourceStr?.contains("SKILL", ignoreCase = true) == true ||
                info?.int("type") == 2 ||
                info?.bool("isSkill") == true || info?.bool("is_skill") == true
            val kind = if (isSkill) ContextScopeKind.SKILL else ContextScopeKind.SLASH_COMMAND
            val display = if (isSkill) name.removePrefix("/") else if (name.startsWith("/")) name else "/$name"
            val uri = nonEmpty(info?.str("definitionPath")) ?: nonEmpty(info?.str("definition_path")) ?: nonEmpty(info?.str("uri")) ?: nonEmpty(o.str("uri"))
            return UserInputItem.scope(kind, display, targetUri = uri)
        }
        (innerItem.obj("dynamicContext") ?: innerItem.obj("dynamic_context"))?.let { o ->
            val label = nonEmpty(o.str("itemLabel")) ?: nonEmpty(o.str("item_label")) ?: nonEmpty(o.str("itemValue")) ?: nonEmpty(o.str("item_value")) ?: nonEmpty(o.str("providerLabel")) ?: nonEmpty(o.str("provider_label"))
                ?: nonEmpty(o.str("label")) ?: nonEmpty(o.str("title")) ?: nonEmpty(o.str("name")) ?: "Context"
            return UserInputItem.scope(ContextScopeKind.DYNAMIC_CONTEXT, label.lineSequence().firstOrNull()?.trim().orEmpty().ifEmpty { "Context" }, targetUri = nonEmpty(o.str("uri")))
        }
        innerItem.obj("link")?.let { o ->
            val url = nonEmpty(o.str("url"))
            val label = nonEmpty(o.str("displayLabel")) ?: nonEmpty(o.str("display_label")) ?: nonEmpty(o.str("label")) ?: nonEmpty(o.str("title")) ?: url?.let { UserPromptCapsuleParser.formatLinkDisplayLabel(it) } ?: "Link"
            return UserInputItem.scope(ContextScopeKind.LINK, label, targetUri = url)
        }
        innerItem.obj("plugin")?.let { o ->
            val id = nonEmpty(o.str("id"))
            val path = nonEmpty(o.str("path"))
            val label = nonEmpty(o.str("displayName")) ?: nonEmpty(o.str("display_name")) ?: nonEmpty(o.str("name")) ?: path?.let { jsonBasenameFromUri(it) } ?: id ?: "Plugin"
            return UserInputItem.scope(ContextScopeKind.PLUGIN, label, targetUri = id?.let { "customization://$it" } ?: path)
        }
        innerItem.obj("mention")?.let { o ->
            val uri = nonEmpty(o.str("targetUri")) ?: nonEmpty(o.str("target_uri"))
            val label = nonEmpty(o.str("label")) ?: uri?.let { jsonBasenameFromUri(it) } ?: return null
            return UserInputItem.scope(ContextScopeKind.UNKNOWN, label, targetUri = uri)
        }
        (innerItem.obj("codeQuote") ?: innerItem.obj("code_quote"))?.let { o ->
            val uri = nonEmpty(o.str("uri"))
            val label = nonEmpty(o.str("label")) ?: uri?.let { jsonBasenameFromUri(it) } ?: "Quote"
            return UserInputItem.scope(ContextScopeKind.QUOTE, label, targetUri = uri)
        }
        return null
    }

    private val JSON_SIDE_QUESTION_REGEX = Regex("^Side question\\s*\\(conversation\\s+([^)]+)\\)\\s*:\\s*(.*)$", RegexOption.IGNORE_CASE)
}
