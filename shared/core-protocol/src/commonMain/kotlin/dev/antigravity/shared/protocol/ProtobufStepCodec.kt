package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.AskQuestionInteractionSpec
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.BrowserUploadInteractionSpec
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ContextScopeKind
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DiffCompareMode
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
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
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
import dev.antigravity.shared.model.WorkflowPhaseItem
import dev.antigravity.shared.model.WorkflowScriptInteractionSpec
import kotlin.math.max

/**
 * Encodes and decodes binary Protobuf payloads for `GetCascadeTrajectorySteps`.
 *
 * Why binary Protobuf is the default transport on local hosts:
 * Sending `Content-Type: application/proto` reduces payload size by ~65% over mobile connections
 * and dynamically bypasses any server-side JSON truncation ceiling without hardcoded step thresholds,
 * while targeted JSON `stepOffset` repair recovers rich metadata for unrecognized future wire
 * step types and waiting interactions.
 */
public object ProtobufStepCodec {

    private class Cursor(var offset: Int = 0)

    /**
     * Encodes a `GetCascadeTrajectoryStepsRequest` (`cascade_id=1`, `step_offset=2`).
     */
    public fun encodeGetStepsRequest(cascadeId: String, startIndex: Int, endIndex: Int = 0): ByteArray {
        @Suppress("UNUSED_VARIABLE")
        val unused = endIndex
        val idBytes = cascadeId.encodeToByteArray()
        val idLenVarint = encodeVarint(idBytes.size.toULong())
        val offsetVarint = encodeVarint(max(0, startIndex).toULong())

        val out = ByteArray(1 + idLenVarint.size + idBytes.size + 1 + offsetVarint.size)
        var pos = 0
        out[pos++] = 0x0A // field 1 (cascade_id), wire type 2
        idLenVarint.copyInto(out, pos); pos += idLenVarint.size
        idBytes.copyInto(out, pos); pos += idBytes.size
        out[pos++] = 0x10 // field 2 (step_offset), wire type 0
        offsetVarint.copyInto(out, pos)
        return out
    }

    public fun encodeVarint(value: ULong): ByteArray {
        if (value == 0UL) return byteArrayOf(0)
        var v = value
        val bytes = ArrayList<Byte>(10)
        while (v > 0x7FUL) {
            bytes.add(((v and 0x7FUL) or 0x80UL).toByte())
            v = v shr 7
        }
        bytes.add((v and 0x7FUL).toByte())
        return bytes.toByteArray()
    }

    public fun readVarint(data: ByteArray, offsetRef: IntArray): ULong? {
        var result = 0UL
        var shift = 0
        var offset = offsetRef[0]
        while (offset < data.size) {
            val byte = data[offset].toInt() and 0xFF
            offset += 1
            result = result or ((byte and 0x7F).toULong() shl shift)
            if ((byte and 0x80) == 0) {
                offsetRef[0] = offset
                return result
            }
            shift += 7
            if (shift >= 64) {
                offsetRef[0] = offset
                return null
            }
        }
        offsetRef[0] = offset
        return null
    }

    private fun readVarint(data: ByteArray, cursor: Cursor): ULong? {
        var result = 0UL
        var shift = 0
        while (cursor.offset < data.size) {
            val byte = data[cursor.offset].toInt() and 0xFF
            cursor.offset += 1
            result = result or ((byte and 0x7F).toULong() shl shift)
            if ((byte and 0x80) == 0) {
                return result
            }
            shift += 7
            if (shift >= 64) return null
        }
        return null
    }

    public fun decodeStepStatus(raw: Int): CortexStepStatus = when (raw) {
        0, 5 -> CortexStepStatus.UNSPECIFIED
        1, 11 -> CortexStepStatus.PENDING
        2, 8 -> CortexStepStatus.IN_PROGRESS
        3 -> CortexStepStatus.DONE
        4, 7 -> CortexStepStatus.ERROR
        6, 12 -> CortexStepStatus.CANCELLED
        9 -> CortexStepStatus.WAITING
        else -> CortexStepStatus.fromRaw(raw)
    }

    public fun decodeStepType(raw: Int): CortexStepType = when (raw) {
        5, 24, 86 -> CortexStepType.CODE_ACTION
        7, 25, 33, 73, 84 -> CortexStepType.SEARCH
        8, 13, 47 -> CortexStepType.VIEW_FILE
        9 -> CortexStepType.LIST_DIRECTORY
        14 -> CortexStepType.USER_INPUT
        15 -> CortexStepType.PLANNER_RESPONSE
        21, 112 -> CortexStepType.RUN_COMMAND
        23, 1, 2, 3, 27, 29, 34, 55, 98 -> CortexStepType.CHECKPOINT
        28 -> CortexStepType.COMMAND_STATUS
        31 -> CortexStepType.READ_URL_CONTENT
        32 -> CortexStepType.VIEW_CONTENT_CHUNK
        81 -> CortexStepType.TASK_BOUNDARY
        82 -> CortexStepType.NOTIFY_USER
        83 -> CortexStepType.CODE_ACKNOWLEDGEMENT
        85 -> CortexStepType.BROWSER_SUBAGENT
        90 -> CortexStepType.EPHEMERAL_MESSAGE
        91 -> CortexStepType.GENERATE_IMAGE
        99 -> CortexStepType.KNOWLEDGE_ARTIFACTS
        100 -> CortexStepType.SEND_COMMAND_INPUT
        122 -> CortexStepType.WORKSPACE_API
        130 -> CortexStepType.SUBAGENT_INVOCATION
        131 -> CortexStepType.DYNAMIC_WORKFLOW
        132 -> CortexStepType.GENERIC // Antigravity 2.0 unified generic tool step; synthetic SwarmBoard on field 132 upgrades explicitly
        133 -> CortexStepType.MCP_TOOL_CALL
        134 -> CortexStepType.BACKGROUND_TASK
        135 -> CortexStepType.SIDE_QUESTION
        137 -> CortexStepType.UNSPECIFIED // internal-only enum value; upstream GENERIC wire IDs are decoded via 132 or learned via JSON
        else -> CortexStepType.fromRaw(raw)
    }

    public fun modelEnumName(protoInt: Int): String? {
        if (protoInt <= 0) return null
        if (protoInt in 1000..3000) return "MODEL_PLACEHOLDER_M${protoInt - 1000}"
        return when (protoInt) {
            246 -> "MODEL_GOOGLE_GEMINI_2_5_PRO"
            281 -> "MODEL_CLAUDE_4_SONNET"
            282 -> "MODEL_CLAUDE_4_SONNET_THINKING"
            290 -> "MODEL_CLAUDE_4_OPUS"
            291 -> "MODEL_CLAUDE_4_OPUS_THINKING"
            312 -> "MODEL_GOOGLE_GEMINI_2_5_FLASH"
            313 -> "MODEL_GOOGLE_GEMINI_2_5_FLASH_THINKING"
            330 -> "MODEL_GOOGLE_GEMINI_2_5_FLASH_LITE"
            333 -> "MODEL_CLAUDE_4_5_SONNET"
            334 -> "MODEL_CLAUDE_4_5_SONNET_THINKING"
            340 -> "MODEL_CLAUDE_4_5_HAIKU"
            341 -> "MODEL_CLAUDE_4_5_HAIKU_THINKING"
            342 -> "MODEL_OPENAI_GPT_OSS_120B_MEDIUM"
            401 -> "MODEL_GOOGLE_GEMINI_4_NEON"
            402 -> "MODEL_GOOGLE_GEMINI_4_CARBON"
            403 -> "MODEL_GOOGLE_GEMINI_4_ARGON"
            404 -> "MODEL_GOOGLE_GEMINI_4_HYDROGEN"
            411 -> "MODEL_ORCHESTRATOR_NEON"
            412 -> "MODEL_ORCHESTRATOR_CARBON"
            413 -> "MODEL_ORCHESTRATOR_ARGON"
            else -> null
        }
    }

    public fun modelEnumInt(protoName: String): Int? {
        val upper = protoName.trim().uppercase()
        if (upper.isEmpty()) return null
        if (upper.startsWith("MODEL_PLACEHOLDER_M")) {
            val num = upper.removePrefix("MODEL_PLACEHOLDER_M").toIntOrNull()
            if (num != null && num in 0..2000) return 1000 + num
        }
        return when (upper) {
            "MODEL_GOOGLE_GEMINI_2_5_PRO" -> 246
            "MODEL_CLAUDE_4_SONNET" -> 281
            "MODEL_CLAUDE_4_SONNET_THINKING" -> 282
            "MODEL_CLAUDE_4_OPUS" -> 290
            "MODEL_CLAUDE_4_OPUS_THINKING" -> 291
            "MODEL_GOOGLE_GEMINI_2_5_FLASH" -> 312
            "MODEL_GOOGLE_GEMINI_2_5_FLASH_THINKING" -> 313
            "MODEL_GOOGLE_GEMINI_2_5_FLASH_LITE" -> 330
            "MODEL_CLAUDE_4_5_SONNET" -> 333
            "MODEL_CLAUDE_4_5_SONNET_THINKING" -> 334
            "MODEL_CLAUDE_4_5_HAIKU" -> 340
            "MODEL_CLAUDE_4_5_HAIKU_THINKING" -> 341
            "MODEL_OPENAI_GPT_OSS_120B_MEDIUM" -> 342
            "MODEL_GOOGLE_GEMINI_4_NEON" -> 401
            "MODEL_GOOGLE_GEMINI_4_CARBON" -> 402
            "MODEL_GOOGLE_GEMINI_4_ARGON" -> 403
            "MODEL_GOOGLE_GEMINI_4_HYDROGEN" -> 404
            "MODEL_ORCHESTRATOR_NEON" -> 411
            "MODEL_ORCHESTRATOR_CARBON" -> 412
            "MODEL_ORCHESTRATOR_ARGON" -> 413
            else -> null
        }
    }

    public fun modelEnumNumber(rawModelId: String): Int? = modelEnumInt(rawModelId)

    /**
     * Decodes a binary `GetCascadeTrajectoryStepsResponse` (`repeated Step steps = 1`).
     */
    public fun decodeStepsResponse(
        data: ByteArray,
        cascadeId: String,
        startingIndex: Int = 0,
    ): List<CascadeStep> {
        val cursor = Cursor()
        val steps = mutableListOf<CascadeStep>()
        var index = startingIndex

        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()

            if (fieldNumber == 1 && wireType == 2) {
                val sub = readLengthDelimited(data, cursor) ?: break
                decodeSingleStep(sub, cascadeId, index)?.let {
                    steps.add(it)
                    index += 1
                }
            } else {
                skipField(wireType, data, cursor)
            }
        }
        return steps
    }

    public data class DirectCloudConversationPage(
        public val conversationId: String,
        public val steps: List<CascadeStep>,
        public val totalLength: Int?,
        public val nextPageToken: String,
        public val resumeToken: String,
        public val sawMainTrajectory: Boolean,
        public val runStatus: CortexStepStatus? = null,
        public val fullyIdle: Boolean = false,
        public val mainWaitingSteps: List<CascadeStep> = emptyList(),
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

    public data class DecodedAgentStateUpdate(
        public val conversationId: String,
        public val steps: List<CascadeStep>,
        public val totalLength: Int?,
        public val sawMainTrajectory: Boolean,
        public val runStatus: CortexStepStatus?,
        public val fullyIdle: Boolean,
        public val mainWaitingSteps: List<CascadeStep> = emptyList(),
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
     * Encodes a binary `google.gca.aicode.v1alpha.GetConversationRequest`:
     * `conversation_id = 1`, `page_token = 2`, `page_size = 3`, `trajectory_verbosity = 5` (`2` = `PROD_UI`).
     */
    public fun encodeGetConversationRequest(
        conversationId: String,
        pageToken: String? = null,
        pageSize: Int? = null,
        trajectoryVerbosity: Int = 2,
    ): ByteArray {
        val parts = ArrayList<ByteArray>(8)
        val idBytes = conversationId.encodeToByteArray()
        parts.add(byteArrayOf(0x0A))
        parts.add(encodeVarint(idBytes.size.toULong()))
        parts.add(idBytes)

        if (!pageToken.isNullOrEmpty()) {
            val tokenBytes = pageToken.encodeToByteArray()
            parts.add(byteArrayOf(0x12))
            parts.add(encodeVarint(tokenBytes.size.toULong()))
            parts.add(tokenBytes)
        }

        if (pageSize != null && pageSize > 0) {
            parts.add(byteArrayOf(0x18))
            parts.add(encodeVarint(pageSize.toULong()))
        }

        if (trajectoryVerbosity > 0) {
            parts.add(byteArrayOf(0x28))
            parts.add(encodeVarint(trajectoryVerbosity.toULong()))
        }

        var totalLen = 0
        for (p in parts) totalLen += p.size
        val out = ByteArray(totalLen)
        var pos = 0
        for (p in parts) {
            p.copyInto(out, pos)
            pos += p.size
        }
        return out
    }

    /**
     * Decodes a binary `google.gca.aicode.v1alpha.GetConversationResponse`:
     * `conversation_id = 1`, `update (AgentStateUpdate) = 2`, `next_page_token = 3`, `resume_token = 4`.
     */
    public fun decodeGetConversationResponse(data: ByteArray, cascadeId: String): DirectCloudConversationPage {
        val cursor = Cursor(0)
        var responseConversationId = cascadeId
        var nextPageToken = ""
        var resumeToken = ""
        var steps: List<CascadeStep> = emptyList()
        var totalLength: Int? = null
        var sawMainTrajectory = false
        var runStatus: CortexStepStatus? = null
        var fullyIdle = false
        var mainWaitingSteps: List<CascadeStep> = emptyList()
        val subtrajWaitingByKey = linkedMapOf<String, List<CascadeStep>>()
        var hasSubtrajectoryUpdates = false
        var pendingAgentMessages: List<PendingAgentMessage> = emptyList()
        var pendingAgentMessagesIndices: List<Int> = emptyList()
        var pendingAgentMessagesTotalLength: Int? = null
        var hasPendingAgentMessagesUpdate = false
        var artifactSnapshots: List<ArtifactSnapshot> = emptyList()
        var artifactSnapshotsIndices: List<Int> = emptyList()
        var artifactSnapshotsTotalLength: Int? = null
        var hasArtifactSnapshotsUpdate = false
        var trajectoryFileDiffs: List<FilePatchDiff> = emptyList()
        var trajectoryFileDiffsIndices: List<Int> = emptyList()
        var trajectoryFileDiffsTotalLength: Int? = null
        var hasTrajectoryFileDiffsUpdate = false

        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()

            when {
                fieldNumber == 1 && wireType == 2 -> {
                    val sub = readLengthDelimited(data, cursor) ?: break
                    val s = sub.decodeToString()
                    if (s.isNotEmpty()) responseConversationId = s
                }
                fieldNumber == 2 && wireType == 2 -> {
                    val updateBytes = readLengthDelimited(data, cursor) ?: break
                    val parsed = decodeAgentStateUpdate(updateBytes, cascadeId)
                    if (parsed.sawMainTrajectory) sawMainTrajectory = true
                    if (parsed.totalLength != null) totalLength = parsed.totalLength
                    if (parsed.steps.isNotEmpty()) steps = parsed.steps
                    if (parsed.runStatus != null) runStatus = parsed.runStatus
                    if (parsed.fullyIdle) fullyIdle = true
                    if (parsed.mainWaitingSteps.isNotEmpty()) mainWaitingSteps = parsed.mainWaitingSteps
                    if (parsed.hasSubtrajectoryUpdates) {
                        hasSubtrajectoryUpdates = true
                        subtrajWaitingByKey.putAll(parsed.subtrajectoryWaitingStepsByKey)
                    }
                    if (parsed.hasPendingAgentMessagesUpdate) {
                        hasPendingAgentMessagesUpdate = true
                        pendingAgentMessages = parsed.pendingAgentMessages
                        pendingAgentMessagesIndices = parsed.pendingAgentMessagesIndices
                        pendingAgentMessagesTotalLength = parsed.pendingAgentMessagesTotalLength
                    }
                    if (parsed.hasArtifactSnapshotsUpdate) {
                        hasArtifactSnapshotsUpdate = true
                        artifactSnapshots = parsed.artifactSnapshots
                        artifactSnapshotsIndices = parsed.artifactSnapshotsIndices
                        artifactSnapshotsTotalLength = parsed.artifactSnapshotsTotalLength
                    }
                    if (parsed.hasTrajectoryFileDiffsUpdate) {
                        hasTrajectoryFileDiffsUpdate = true
                        trajectoryFileDiffs = parsed.trajectoryFileDiffs
                        trajectoryFileDiffsIndices = parsed.trajectoryFileDiffsIndices
                        trajectoryFileDiffsTotalLength = parsed.trajectoryFileDiffsTotalLength
                    }
                }
                fieldNumber == 3 && wireType == 2 -> {
                    val sub = readLengthDelimited(data, cursor) ?: break
                    nextPageToken = sub.decodeToString()
                }
                fieldNumber == 4 && wireType == 2 -> {
                    val sub = readLengthDelimited(data, cursor) ?: break
                    resumeToken = sub.decodeToString()
                }
                else -> skipField(wireType, data, cursor)
            }
        }

        return DirectCloudConversationPage(
            conversationId = responseConversationId,
            steps = steps,
            totalLength = totalLength,
            nextPageToken = nextPageToken,
            resumeToken = resumeToken,
            sawMainTrajectory = sawMainTrajectory,
            runStatus = runStatus,
            fullyIdle = fullyIdle,
            mainWaitingSteps = mainWaitingSteps,
            subtrajectoryWaitingStepsByKey = subtrajWaitingByKey,
            hasSubtrajectoryUpdates = hasSubtrajectoryUpdates,
            pendingAgentMessages = pendingAgentMessages,
            pendingAgentMessagesIndices = pendingAgentMessagesIndices,
            pendingAgentMessagesTotalLength = pendingAgentMessagesTotalLength,
            hasPendingAgentMessagesUpdate = hasPendingAgentMessagesUpdate,
            artifactSnapshots = artifactSnapshots,
            artifactSnapshotsIndices = artifactSnapshotsIndices,
            artifactSnapshotsTotalLength = artifactSnapshotsTotalLength,
            hasArtifactSnapshotsUpdate = hasArtifactSnapshotsUpdate,
            trajectoryFileDiffs = trajectoryFileDiffs,
            trajectoryFileDiffsIndices = trajectoryFileDiffsIndices,
            trajectoryFileDiffsTotalLength = trajectoryFileDiffsTotalLength,
            hasTrajectoryFileDiffsUpdate = hasTrajectoryFileDiffsUpdate,
        )
    }

    private data class DecodedTrajectoryUpdate(
        val steps: List<CascadeStep>,
        val totalLength: Int?,
        val sawMainTrajectory: Boolean,
        val waitingSteps: List<CascadeStep>,
        val parentConversationId: String?,
        val subagentRole: String?,
        val subagentTypeName: String?,
        val status: CortexStepStatus?,
        val fullyIdle: Boolean,
        val killed: Boolean,
    )

    public fun decodeAgentStateUpdate(
        data: ByteArray,
        cascadeId: String,
    ): DecodedAgentStateUpdate {
        val cursor = Cursor(0)
        var conversationId = cascadeId
        var mainTrajectoryId: String? = null
        var steps: List<CascadeStep> = emptyList()
        var totalLength: Int? = null
        var sawMainTrajectory = false
        var runStatus: CortexStepStatus? = null
        var fullyIdle = false
        var mainWaitingSteps: List<CascadeStep> = emptyList()
        val subtrajWaitingByKey = linkedMapOf<String, List<CascadeStep>>()
        var hasSubtrajectoryUpdates = false
        var pendingAgentMessages: List<PendingAgentMessage> = emptyList()
        var pendingAgentMessagesIndices: List<Int> = emptyList()
        var pendingAgentMessagesTotalLength: Int? = null
        var hasPendingAgentMessagesUpdate = false
        var artifactSnapshots: List<ArtifactSnapshot> = emptyList()
        var artifactSnapshotsIndices: List<Int> = emptyList()
        var artifactSnapshotsTotalLength: Int? = null
        var hasArtifactSnapshotsUpdate = false
        var trajectoryFileDiffs: List<FilePatchDiff> = emptyList()
        var trajectoryFileDiffsIndices: List<Int> = emptyList()
        var trajectoryFileDiffsTotalLength: Int? = null
        var hasTrajectoryFileDiffsUpdate = false
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 2 -> {
                    val sub = readLengthDelimited(data, cursor) ?: break
                    val s = sub.decodeToString()
                    if (s.isNotEmpty()) conversationId = s
                }
                fieldNumber == 2 && wireType == 2 -> {
                    val sub = readLengthDelimited(data, cursor) ?: break
                    nonEmpty(sub.decodeToString())?.let { mainTrajectoryId = it }
                }
                fieldNumber == 3 && wireType == 0 -> {
                    val raw = readVarint(data, cursor)?.toInt() ?: 0
                    runStatus = when (raw) {
                        1 -> CortexStepStatus.DONE
                        2, 4 -> CortexStepStatus.IN_PROGRESS
                        3 -> CortexStepStatus.CANCELLED
                        else -> runStatus
                    }
                }
                fieldNumber == 7 && wireType == 2 -> {
                    val mainTrajBytes = readLengthDelimited(data, cursor) ?: break
                    val parsed = decodeTrajectoryUpdate(
                        data = mainTrajBytes,
                        ownerCascadeId = cascadeId,
                        defaultTargetCascadeId = cascadeId,
                        defaultTrajectoryId = mainTrajectoryId,
                    )
                    if (parsed.sawMainTrajectory) sawMainTrajectory = true
                    if (parsed.totalLength != null) totalLength = parsed.totalLength
                    if (parsed.steps.isNotEmpty()) steps = parsed.steps
                    if (parsed.waitingSteps.isNotEmpty()) mainWaitingSteps = parsed.waitingSteps
                }
                fieldNumber == 8 && wireType == 2 -> {
                    val entryBytes = readLengthDelimited(data, cursor) ?: break
                    val subKey = nonEmpty(extractStringField(entryBytes, 1))
                    val subValBytes = extractMessageField(entryBytes, 2)
                    if (subKey != null && subValBytes != null) {
                        hasSubtrajectoryUpdates = true
                        val parsed = decodeTrajectoryUpdate(
                            data = subValBytes,
                            ownerCascadeId = cascadeId,
                            defaultTargetCascadeId = null,
                            defaultTrajectoryId = subKey,
                        )
                        val isTerminal = parsed.killed ||
                            parsed.fullyIdle ||
                            parsed.status == CortexStepStatus.DONE ||
                            parsed.status == CortexStepStatus.CANCELLED ||
                            parsed.status == CortexStepStatus.ERROR
                        if (isTerminal) {
                            subtrajWaitingByKey[subKey] = emptyList()
                        } else {
                            val subTargetCascadeId = if (!parsed.parentConversationId.isNullOrBlank()) subKey else null
                            val effectiveSubTypeName = parsed.subagentTypeName
                                ?: if (parsed.subagentRole == null && subTargetCascadeId == null) "subagent" else null
                            val rawWaiting = parsed.waitingSteps.ifEmpty {
                                parsed.steps.filter { it.isWaitingForUser }
                            }
                            subtrajWaitingByKey[subKey] = rawWaiting.map { ws ->
                                ws.copy(
                                    cascadeId = cascadeId,
                                    sourceCascadeId = ws.sourceCascadeId ?: subTargetCascadeId,
                                    sourceTrajectoryId = ws.sourceTrajectoryId ?: subKey,
                                    sourceStepIndex = ws.sourceStepIndex ?: ws.stepIndex,
                                    subagentRole = ws.subagentRole ?: parsed.subagentRole,
                                    subagentTypeName = ws.subagentTypeName ?: effectiveSubTypeName,
                                )
                            }
                        }
                    }
                }
                fieldNumber == 10 && wireType == 2 -> {
                    val artBytes = readLengthDelimited(data, cursor) ?: break
                    val parsedArtifacts = decodeArtifactSnapshotsUpdate(artBytes)
                    hasArtifactSnapshotsUpdate = true
                    artifactSnapshots = parsedArtifacts.snapshots
                    artifactSnapshotsIndices = parsedArtifacts.indices
                    artifactSnapshotsTotalLength = parsedArtifacts.totalLength
                }
                fieldNumber == 11 && wireType == 2 -> {
                    val diffsBytes = readLengthDelimited(data, cursor) ?: break
                    val parsedDiffs = decodeTrajectoryFileDiffsUpdate(diffsBytes)
                    hasTrajectoryFileDiffsUpdate = true
                    trajectoryFileDiffs = parsedDiffs.diffs
                    trajectoryFileDiffsIndices = parsedDiffs.indices
                    trajectoryFileDiffsTotalLength = parsedDiffs.totalLength
                }
                fieldNumber == 18 && wireType == 0 -> {
                    val v = readVarint(data, cursor) ?: break
                    if (v != 0UL) {
                        fullyIdle = true
                        if (runStatus == null) runStatus = CortexStepStatus.DONE
                    }
                }
                fieldNumber == 20 && wireType == 2 -> {
                    val pendingBytes = readLengthDelimited(data, cursor) ?: break
                    val parsedPending = decodePendingAgentMessagesUpdate(pendingBytes, cascadeId)
                    hasPendingAgentMessagesUpdate = true
                    pendingAgentMessages = parsedPending.messages
                    pendingAgentMessagesIndices = parsedPending.indices
                    pendingAgentMessagesTotalLength = parsedPending.totalLength
                }
                else -> skipField(wireType, data, cursor)
            }
        }
        return DecodedAgentStateUpdate(
            conversationId = conversationId,
            steps = steps,
            totalLength = totalLength,
            sawMainTrajectory = sawMainTrajectory,
            runStatus = runStatus,
            fullyIdle = fullyIdle,
            mainWaitingSteps = mainWaitingSteps,
            subtrajectoryWaitingStepsByKey = subtrajWaitingByKey,
            hasSubtrajectoryUpdates = hasSubtrajectoryUpdates,
            pendingAgentMessages = pendingAgentMessages,
            pendingAgentMessagesIndices = pendingAgentMessagesIndices,
            pendingAgentMessagesTotalLength = pendingAgentMessagesTotalLength,
            hasPendingAgentMessagesUpdate = hasPendingAgentMessagesUpdate,
            artifactSnapshots = artifactSnapshots,
            artifactSnapshotsIndices = artifactSnapshotsIndices,
            artifactSnapshotsTotalLength = artifactSnapshotsTotalLength,
            hasArtifactSnapshotsUpdate = hasArtifactSnapshotsUpdate,
            trajectoryFileDiffs = trajectoryFileDiffs,
            trajectoryFileDiffsIndices = trajectoryFileDiffsIndices,
            trajectoryFileDiffsTotalLength = trajectoryFileDiffsTotalLength,
            hasTrajectoryFileDiffsUpdate = hasTrajectoryFileDiffsUpdate,
        )
    }

    private data class DecodedArtifactSnapshotsUpdate(
        val indices: List<Int>,
        val snapshots: List<ArtifactSnapshot>,
        val totalLength: Int?,
    )

    /**
     * Decodes `exa.jetski_cortex_pb.ArtifactSnapshotsUpdate` (AgentStateUpdate field 10):
     * - `1`: `repeated uint32 indices`
     * - `2`: `repeated .exa.cortex_pb.ArtifactSnapshot artifact_snapshots`
     * - `3`: `optional uint32 total_length`
     */
    private fun decodeArtifactSnapshotsUpdate(data: ByteArray): DecodedArtifactSnapshotsUpdate {
        val cursor = Cursor(0)
        val rawIndices = mutableListOf<Int>()
        val rawPayloads = mutableListOf<ByteArray>()
        var totalLength: Int? = null
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 0 -> {
                    val v = readVarint(data, cursor) ?: break
                    rawIndices.add(v.toInt())
                }
                fieldNumber == 1 && wireType == 2 -> {
                    val packed = readLengthDelimited(data, cursor) ?: break
                    val pCursor = Cursor(0)
                    while (pCursor.offset < packed.size) {
                        val v = readVarint(packed, pCursor) ?: break
                        rawIndices.add(v.toInt())
                    }
                }
                fieldNumber == 2 && wireType == 2 -> {
                    val sub = readLengthDelimited(data, cursor) ?: break
                    rawPayloads.add(sub)
                }
                fieldNumber == 3 && wireType == 0 -> {
                    val v = readVarint(data, cursor) ?: break
                    totalLength = v.toInt()
                }
                else -> skipField(wireType, data, cursor)
            }
        }
        val useExplicitIndices = rawIndices.size == rawPayloads.size
        val decodedIndices = ArrayList<Int>(rawPayloads.size)
        val decodedSnapshots = ArrayList<ArtifactSnapshot>(rawPayloads.size)
        for (i in rawPayloads.indices) {
            val snap = decodeArtifactSnapshotProto(rawPayloads[i]) ?: continue
            decodedSnapshots.add(snap)
            if (useExplicitIndices) {
                decodedIndices.add(rawIndices[i])
            }
        }
        return DecodedArtifactSnapshotsUpdate(
            indices = if (useExplicitIndices) decodedIndices else emptyList(),
            snapshots = decodedSnapshots,
            totalLength = totalLength,
        )
    }

    /**
     * Decodes `exa.cortex_pb.ArtifactSnapshot`:
     * - `1`: `string artifact_name`
     * - `2`: `string content`
     * - `3`: `string artifact_absolute_uri`
     * - `4`: `google.protobuf.Timestamp last_edited`
     * - `6`: `exa.codeium_common_pb.ArtifactMetadata artifact_metadata`
     *   - `1`: `ArtifactType artifact_type` (`1`=IMPLEMENTATION_PLAN, `2`=WALKTHROUGH, `3`=TASK, `4`=OTHER)
     *   - `2`: `string summary`
     *   - `4`: `Timestamp updated_at`
     *   - `5`: `int64 version`
     *   - `6`: `bool request_feedback`
     *   - `7`: `bool user_facing`
     * - `7`: `exa.cortex_pb.UrlArtifactPayload url_artifact_payload` (`1`: `url`, `2`: `title`)
     */
    internal fun decodeArtifactSnapshotProto(data: ByteArray): ArtifactSnapshot? {
        val cursor = Cursor(0)
        var artifactName: String? = null
        var content: String? = null
        var absoluteUri: String? = null
        var lastEditedMs = 0L
        var hasMetadata = false
        var metadataType = 0
        var metadataSummary = ""
        var metadataUpdatedAtMs = 0L
        var metadataVersion = 1
        var metadataRequestFeedback = false
        var metadataUserFacing = false
        var urlPayloadUrl: String? = null
        var urlPayloadTitle: String? = null

        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 2 -> {
                    artifactName = nonEmpty(readLengthDelimited(data, cursor)?.decodeToString())
                }
                fieldNumber == 2 && wireType == 2 -> {
                    content = readLengthDelimited(data, cursor)?.decodeToString()
                }
                fieldNumber == 3 && wireType == 2 -> {
                    absoluteUri = nonEmpty(readLengthDelimited(data, cursor)?.decodeToString())
                }
                fieldNumber == 4 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { ts ->
                        val seconds = extractVarintField(ts, 1)?.toLong() ?: 0L
                        val nanos = extractVarintField(ts, 2)?.toLong() ?: 0L
                        val ms = seconds * 1000L + (nanos / 1_000_000L)
                        if (ms > 0L) lastEditedMs = ms
                    }
                }
                fieldNumber == 6 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { meta ->
                        hasMetadata = true
                        val mc = Cursor(0)
                        while (mc.offset < meta.size) {
                            val mTag = readVarint(meta, mc) ?: break
                            val mField = (mTag shr 3).toInt()
                            val mWire = (mTag and 0x07UL).toInt()
                            when {
                                mField == 1 && mWire == 0 -> metadataType = (readVarint(meta, mc) ?: 0UL).toInt()
                                mField == 2 && mWire == 2 -> metadataSummary = readLengthDelimited(meta, mc)?.decodeToString()?.trim().orEmpty()
                                mField == 4 && mWire == 2 -> {
                                    readLengthDelimited(meta, mc)?.let { ts ->
                                        val seconds = extractVarintField(ts, 1)?.toLong() ?: 0L
                                        val nanos = extractVarintField(ts, 2)?.toLong() ?: 0L
                                        val ms = seconds * 1000L + (nanos / 1_000_000L)
                                        if (ms > 0L) metadataUpdatedAtMs = ms
                                    }
                                }
                                mField == 5 && mWire == 0 -> {
                                    val v = (readVarint(meta, mc) ?: 1UL).toInt()
                                    if (v > 0) metadataVersion = v
                                }
                                mField == 6 && mWire == 0 -> metadataRequestFeedback = (readVarint(meta, mc) ?: 0UL) != 0UL
                                mField == 7 && mWire == 0 -> metadataUserFacing = (readVarint(meta, mc) ?: 0UL) != 0UL
                                else -> skipField(mWire, meta, mc)
                            }
                        }
                    }
                }
                fieldNumber == 7 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { up ->
                        urlPayloadUrl = nonEmpty(extractStringField(up, 1))
                        urlPayloadTitle = nonEmpty(extractStringField(up, 2))
                    }
                }
                else -> skipField(wireType, data, cursor)
            }
        }
        val path = absoluteUri ?: artifactName ?: return null
        val hasUrlPayload = urlPayloadUrl != null || urlPayloadTitle != null
        val (kind, rawKindName) = when {
            hasUrlPayload -> ArtifactKind.URL_BOOKMARK to null
            metadataType == 1 -> ArtifactKind.IMPLEMENTATION_PLAN to null
            metadataType == 2 -> ArtifactKind.WALKTHROUGH to null
            metadataType == 3 -> ArtifactKind.TASK_LIST to null
            else -> ArtifactSnapshot.inferKindFromPath(path)
        }
        val resolvedContent = content ?: urlPayloadUrl ?: ""
        val baseName = path.trim().trimEnd('/').substringAfterLast('/').ifBlank { path }
        val resolvedTitle = urlPayloadTitle ?: artifactName ?: baseName
        val rawUserFacing = when {
            hasUrlPayload -> true
            hasMetadata -> metadataUserFacing
            else -> true
        }
        val userFacing = rawUserFacing && !ArtifactSnapshot.isInternalOrUploadedPath(path)
        val updatedAtMs = if (lastEditedMs > 0L) lastEditedMs else metadataUpdatedAtMs
        return ArtifactSnapshot(
            artifactPath = path,
            title = resolvedTitle,
            summary = metadataSummary,
            kind = kind,
            content = resolvedContent,
            requestFeedback = metadataRequestFeedback,
            userFacing = userFacing,
            version = metadataVersion,
            updatedAtEpochMs = updatedAtMs,
            rawKindName = rawKindName,
        )
    }

    private data class DecodedTrajectoryFileDiffsUpdate(
        val indices: List<Int>,
        val diffs: List<FilePatchDiff>,
        val totalLength: Int?,
    )

    /**
     * Decodes `exa.jetski_cortex_pb.TrajectoryFileDiffsUpdate` (AgentStateUpdate field 11):
     * - `1`: `repeated uint32 indices`
     * - `2`: `repeated .exa.cortex_pb.TrajectoryFileDiff trajectory_file_diffs`
     * - `3`: `optional uint32 total_length`
     */
    private fun decodeTrajectoryFileDiffsUpdate(data: ByteArray): DecodedTrajectoryFileDiffsUpdate {
        val cursor = Cursor(0)
        val rawIndices = mutableListOf<Int>()
        val rawPayloads = mutableListOf<ByteArray>()
        var totalLength: Int? = null
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 0 -> {
                    val v = readVarint(data, cursor) ?: break
                    rawIndices.add(v.toInt())
                }
                fieldNumber == 1 && wireType == 2 -> {
                    val packed = readLengthDelimited(data, cursor) ?: break
                    val pCursor = Cursor(0)
                    while (pCursor.offset < packed.size) {
                        val v = readVarint(packed, pCursor) ?: break
                        rawIndices.add(v.toInt())
                    }
                }
                fieldNumber == 2 && wireType == 2 -> {
                    val sub = readLengthDelimited(data, cursor) ?: break
                    rawPayloads.add(sub)
                }
                fieldNumber == 3 && wireType == 0 -> {
                    val v = readVarint(data, cursor) ?: break
                    totalLength = v.toInt()
                }
                else -> skipField(wireType, data, cursor)
            }
        }
        val useExplicitIndices = rawIndices.size == rawPayloads.size
        val decodedIndices = ArrayList<Int>(rawPayloads.size)
        val decodedDiffs = ArrayList<FilePatchDiff>(rawPayloads.size)
        for (i in rawPayloads.indices) {
            val rawDiff = DirectOnePlatformCodec.decodeTrajectoryFileDiff(rawPayloads[i]) ?: continue
            if (rawDiff.isArtifactFile || rawDiff.isKnowledgeFile || rawDiff.isNoop) continue
            // Antigravity browser treats entries with empty original+modified as lazy metadata stubs
            // whose full contents are fetched on-demand via `GetTrajectoryFileDiffs`.
            if (rawDiff.originalContent.isEmpty() && rawDiff.modifiedContent.isEmpty()) continue
            val patch = V233RpcPayloadCodec.buildFilePatchDiffFromContents(
                path = rawDiff.uri,
                originalContents = rawDiff.originalContent,
                modifiedContents = rawDiff.modifiedContent,
                defaultTurn = 1,
                defaultScope = DiffCompareMode.TURN,
            ) ?: continue
            decodedDiffs.add(patch)
            if (useExplicitIndices) {
                decodedIndices.add(rawIndices[i])
            }
        }
        return DecodedTrajectoryFileDiffsUpdate(
            indices = if (useExplicitIndices) decodedIndices else emptyList(),
            diffs = decodedDiffs,
            totalLength = totalLength,
        )
    }

    private data class DecodedPendingAgentMessagesUpdate(
        val indices: List<Int>,
        val messages: List<PendingAgentMessage>,
        val totalLength: Int?,
    )

    /**
     * Decodes `exa.jetski_cortex_pb.PendingAgentMessagesUpdate` (AgentStateUpdate field 20):
     * - `1`: `repeated uint32 indices`
     * - `2`: `repeated .exa.cortex_pb.AgentMessage pending_agent_messages`
     * - `3`: `optional uint32 total_length`
     */
    private fun decodePendingAgentMessagesUpdate(
        data: ByteArray,
        cascadeId: String,
    ): DecodedPendingAgentMessagesUpdate {
        val cursor = Cursor(0)
        val rawIndices = mutableListOf<Int>()
        val rawPayloads = mutableListOf<ByteArray>()
        var totalLength: Int? = null
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 0 -> {
                    val v = readVarint(data, cursor) ?: break
                    rawIndices.add(v.toInt())
                }
                fieldNumber == 1 && wireType == 2 -> {
                    val packed = readLengthDelimited(data, cursor) ?: break
                    val pCursor = Cursor(0)
                    while (pCursor.offset < packed.size) {
                        val v = readVarint(packed, pCursor) ?: break
                        rawIndices.add(v.toInt())
                    }
                }
                fieldNumber == 2 && wireType == 2 -> {
                    val sub = readLengthDelimited(data, cursor) ?: break
                    rawPayloads.add(sub)
                }
                fieldNumber == 3 && wireType == 0 -> {
                    val v = readVarint(data, cursor) ?: break
                    totalLength = v.toInt()
                }
                else -> skipField(wireType, data, cursor)
            }
        }
        val useExplicitIndices = rawIndices.size == rawPayloads.size
        val decodedIndices = ArrayList<Int>(rawPayloads.size)
        val decodedMessages = ArrayList<PendingAgentMessage>(rawPayloads.size)
        for (i in rawPayloads.indices) {
            val msg = decodeAgentMessage(rawPayloads[i], cascadeId) ?: continue
            decodedMessages.add(msg)
            if (useExplicitIndices) {
                decodedIndices.add(rawIndices[i])
            }
        }
        return DecodedPendingAgentMessagesUpdate(
            indices = if (useExplicitIndices) decodedIndices else emptyList(),
            messages = decodedMessages,
            totalLength = totalLength,
        )
    }

    /**
     * Decodes `exa.cortex_pb.AgentMessage`:
     * - `1`: `string id`
     * - `2`: `string recipient`
     * - `4`: `string content` (oneof payload)
     * - `6`: `google.protobuf.Timestamp timestamp`
     * - `9`: `bytes step_payload` (oneof payload; serialized `gemini_coder.Step`)
     * - `11`: `bool hide_from_user`
     * - `13`: `MessageDeliveryStrategy delivery_strategy`
     */
    private fun decodeAgentMessage(
        data: ByteArray,
        cascadeId: String,
    ): PendingAgentMessage? {
        val cursor = Cursor(0)
        var id = ""
        var recipient = ""
        var contentText: String? = null
        var timestampMs = 0L
        var stepPayloadBytes: ByteArray? = null
        var hideFromUser = false
        var rawDeliveryStrategy = 0
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 2 -> {
                    id = readLengthDelimited(data, cursor)?.decodeToString()?.trim().orEmpty()
                }
                fieldNumber == 2 && wireType == 2 -> {
                    recipient = readLengthDelimited(data, cursor)?.decodeToString()?.trim().orEmpty()
                }
                fieldNumber == 4 && wireType == 2 -> {
                    contentText = readLengthDelimited(data, cursor)?.decodeToString()
                }
                fieldNumber == 6 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { ts ->
                        val seconds = extractVarintField(ts, 1)?.toLong() ?: 0L
                        val nanos = extractVarintField(ts, 2)?.toLong() ?: 0L
                        val ms = seconds * 1000L + (nanos / 1_000_000L)
                        if (ms > 0L) timestampMs = ms
                    }
                }
                fieldNumber == 9 && wireType == 2 -> {
                    stepPayloadBytes = readLengthDelimited(data, cursor)
                }
                fieldNumber == 11 && wireType == 0 -> {
                    hideFromUser = (readVarint(data, cursor) ?: 0UL) != 0UL
                }
                fieldNumber == 13 && wireType == 0 -> {
                    rawDeliveryStrategy = (readVarint(data, cursor) ?: 0UL).toInt()
                }
                else -> skipField(wireType, data, cursor)
            }
        }
        if (hideFromUser) return null
        val effectiveStrategy = when (MessageDeliveryStrategy.fromProtoInt(rawDeliveryStrategy)) {
            MessageDeliveryStrategy.WHEN_IDLE -> MessageDeliveryStrategy.WHEN_IDLE
            else -> MessageDeliveryStrategy.NEXT_INVOCATION
        }
        val effectiveCascadeId = cascadeId.ifBlank { recipient }
        val decodedStep = stepPayloadBytes?.takeIf { it.isNotEmpty() }?.let { bytes ->
            decodePendingAgentMessageStepPayload(bytes, effectiveCascadeId)
        }
        return buildPendingAgentMessageFromDecoded(
            id = id,
            cascadeId = effectiveCascadeId,
            deliveryStrategy = effectiveStrategy,
            timestampMs = timestampMs,
            step = decodedStep,
            fallbackContent = contentText,
        )
    }

    internal fun decodePendingAgentMessageStepPayload(
        stepBytes: ByteArray,
        cascadeId: String,
    ): CascadeStep? = decodeSingleStep(stepBytes, cascadeId, defaultIndex = -1)

    internal fun buildPendingAgentMessageFromDecoded(
        id: String,
        cascadeId: String,
        deliveryStrategy: MessageDeliveryStrategy,
        timestampMs: Long,
        step: CascadeStep?,
        fallbackContent: String?,
    ): PendingAgentMessage? {
        if (step != null && step.type != CortexStepType.USER_INPUT) {
            return null
        }
        val normalizedStrategy = if (deliveryStrategy == MessageDeliveryStrategy.WHEN_IDLE) {
            MessageDeliveryStrategy.WHEN_IDLE
        } else {
            MessageDeliveryStrategy.NEXT_INVOCATION
        }
        val text = step?.userInput?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackContent?.trim()?.takeIf { it.isNotEmpty() }
            ?: ""
        val chips = step?.let { extractComposerAttachmentChipsFromStep(it) }.orEmpty()
        if (text.isEmpty() && chips.isEmpty()) return null
        val createdAt = when {
            timestampMs > 0L -> timestampMs
            (step?.createdAtEpochMs ?: 0L) > 0L -> step!!.createdAtEpochMs
            else -> 0L
        }
        val enrichedStep = step?.copy(
            cascadeId = cascadeId,
            deliveryStrategy = normalizedStrategy,
            serverMessageId = id.takeIf { it.isNotBlank() } ?: step.serverMessageId,
            createdAtEpochMs = if (step.createdAtEpochMs > 0L) step.createdAtEpochMs else createdAt,
            isOptimisticLocal = true,
        )
        return PendingAgentMessage(
            id = id,
            cascadeId = cascadeId,
            text = text,
            attachments = chips,
            deliveryStrategy = normalizedStrategy,
            clientMessageId = step?.clientMessageId?.trim()?.takeIf { it.isNotEmpty() },
            createdAtEpochMs = createdAt,
            step = enrichedStep,
        )
    }

    private fun extractComposerAttachmentChipsFromStep(step: CascadeStep): List<ComposerAttachmentChip> {
        val out = mutableListOf<ComposerAttachmentChip>()
        val seenLabels = hashSetOf<String>()
        for ((idx, media) in step.attachedMedia.withIndex()) {
            val kind = when {
                media.mimeType.startsWith("image/", ignoreCase = true) -> ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT
                media.mimeType.equals("application/pdf", ignoreCase = true) -> ComposerAttachmentChip.Kind.PDF_DOCUMENT
                media.mimeType.startsWith("audio/", ignoreCase = true) -> ComposerAttachmentChip.Kind.AUDIO_CLIP
                media.mimeType.startsWith("video/", ignoreCase = true) -> ComposerAttachmentChip.Kind.VIDEO_CLIP
                else -> ComposerAttachmentChip.Kind.FILE_MENTION
            }
            val label = media.label.ifBlank { "attachment-$idx" }
            seenLabels.add(label.lowercase())
            out.add(
                ComposerAttachmentChip(
                    id = media.id.ifBlank { "pending-media-$idx" },
                    kind = kind,
                    label = label,
                    targetUri = media.uri,
                    mimeType = media.mimeType.takeIf { it.isNotBlank() },
                    inlinePayload = media.inlineBase64Data,
                )
            )
        }
        for ((idx, item) in step.userInputItems.withIndex()) {
            val scopeKind = item.scopeKind ?: continue
            val rawLabel = item.label?.trim().orEmpty()
            if (rawLabel.isEmpty() || rawLabel.lowercase() in seenLabels) continue
            val kind = when (scopeKind) {
                ContextScopeKind.DIRECTORY -> ComposerAttachmentChip.Kind.FOLDER
                ContextScopeKind.CONVERSATION -> ComposerAttachmentChip.Kind.CONVERSATION_MENTION
                ContextScopeKind.RULE -> ComposerAttachmentChip.Kind.RULE_MENTION
                ContextScopeKind.PLUGIN -> ComposerAttachmentChip.Kind.PLUGIN_MENTION
                ContextScopeKind.SKILL -> ComposerAttachmentChip.Kind.SKILL
                ContextScopeKind.SLASH_COMMAND -> ComposerAttachmentChip.Kind.WORKFLOW
                ContextScopeKind.FILE_LINE_RANGE, ContextScopeKind.QUOTE -> ComposerAttachmentChip.Kind.DIFF_QUOTE
                else -> ComposerAttachmentChip.Kind.FILE_MENTION
            }
            seenLabels.add(rawLabel.lowercase())
            out.add(
                ComposerAttachmentChip(
                    id = "pending-scope-$idx-${rawLabel.hashCode()}",
                    kind = kind,
                    label = rawLabel,
                    targetUri = item.targetUri,
                )
            )
        }
        return out
    }

    private fun decodeTrajectoryUpdate(
        data: ByteArray,
        ownerCascadeId: String,
        defaultTargetCascadeId: String?,
        defaultTrajectoryId: String?,
    ): DecodedTrajectoryUpdate {
        val cursor = Cursor(0)
        var steps: List<CascadeStep> = emptyList()
        var totalLength: Int? = null
        val waitingSteps = mutableListOf<CascadeStep>()
        var parentConversationId: String? = null
        var subagentRole: String? = null
        var subagentTypeName: String? = null
        var status: CortexStepStatus? = null
        var fullyIdle = false
        var killed = false

        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 2 -> {
                    val stepsUpdateBytes = readLengthDelimited(data, cursor) ?: break
                    val parsed = decodeStepsUpdate(stepsUpdateBytes, ownerCascadeId)
                    steps = parsed.first
                    totalLength = parsed.second
                }
                fieldNumber == 5 && wireType == 2 -> {
                    val metaBytes = readLengthDelimited(data, cursor) ?: break
                    nonEmpty(extractStringField(metaBytes, 5))?.let { parentConversationId = it }
                    if (parentConversationId == null) {
                        nonEmpty(extractStringField(metaBytes, 6))?.let { parentConversationId = it }
                    }
                    extractMessageField(metaBytes, 8)?.let { specBytes ->
                        nonEmpty(extractStringField(specBytes, 1))?.let { subagentTypeName = it }
                        nonEmpty(extractStringField(specBytes, 2))?.let { subagentRole = it }
                    }
                }
                fieldNumber == 6 && wireType == 0 -> {
                    val raw = readVarint(data, cursor)?.toInt() ?: 0
                    status = CortexStepStatus.fromCascadeRunStatusCode(raw)
                }
                fieldNumber == 9 && wireType == 2 -> {
                    val swiBytes = readLengthDelimited(data, cursor) ?: break
                    val stepBytes = extractMessageField(swiBytes, 1)
                    val idx = extractVarintField(swiBytes, 2)?.toInt() ?: waitingSteps.size
                    if (stepBytes != null) {
                        decodeSingleStep(stepBytes, ownerCascadeId, idx)?.let { decoded ->
                            waitingSteps.add(
                                decoded.copy(
                                    cascadeId = ownerCascadeId,
                                    stepIndex = idx,
                                    status = if (decoded.isWaitingForUser) decoded.status else CortexStepStatus.WAITING,
                                    sourceCascadeId = decoded.sourceCascadeId ?: defaultTargetCascadeId,
                                    sourceTrajectoryId = decoded.sourceTrajectoryId ?: defaultTrajectoryId,
                                    sourceStepIndex = decoded.sourceStepIndex ?: idx,
                                )
                            )
                        }
                    }
                }
                fieldNumber == 10 && wireType == 0 -> {
                    if ((readVarint(data, cursor) ?: 0UL) != 0UL) fullyIdle = true
                }
                fieldNumber == 11 && wireType == 0 -> {
                    if ((readVarint(data, cursor) ?: 0UL) != 0UL) killed = true
                }
                else -> skipField(wireType, data, cursor)
            }
        }
        return DecodedTrajectoryUpdate(
            steps = steps,
            totalLength = totalLength,
            sawMainTrajectory = true,
            waitingSteps = waitingSteps,
            parentConversationId = parentConversationId,
            subagentRole = subagentRole ?: subagentTypeName,
            subagentTypeName = subagentTypeName,
            status = status,
            fullyIdle = fullyIdle,
            killed = killed,
        )
    }

    private fun decodeStepsUpdate(
        data: ByteArray,
        cascadeId: String,
    ): Pair<List<CascadeStep>, Int?> {
        val cursor = Cursor(0)
        val indices = ArrayList<Int>()
        val rawPayloads = ArrayList<ByteArray>()
        var totalLength: Int? = null

        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 0 -> {
                    val v = readVarint(data, cursor) ?: break
                    indices.add(v.toInt())
                }
                fieldNumber == 1 && wireType == 2 -> {
                    val packed = readLengthDelimited(data, cursor) ?: break
                    val pCursor = Cursor(0)
                    while (pCursor.offset < packed.size) {
                        val v = readVarint(packed, pCursor) ?: break
                        indices.add(v.toInt())
                    }
                }
                fieldNumber == 2 && wireType == 2 -> {
                    val stepSub = readLengthDelimited(data, cursor) ?: break
                    rawPayloads.add(stepSub)
                }
                fieldNumber == 3 && wireType == 0 -> {
                    val v = readVarint(data, cursor) ?: break
                    totalLength = v.toInt()
                }
                else -> skipField(wireType, data, cursor)
            }
        }

        val decoded = ArrayList<CascadeStep>(rawPayloads.size)
        for (i in rawPayloads.indices) {
            val stepIndex = if (i < indices.size) indices[i] else i
            decodeSingleStep(rawPayloads[i], cascadeId, stepIndex)?.let { decoded.add(it) }
        }
        return decoded to totalLength
    }

    // MARK: - Direct Google OnePlatform Cloud RPC Codecs (`aicode.clients6.google.com`)

    public data class DirectCloudMediaItem(
        public val mimeType: String,
        public val inlineData: ByteArray,
        public val description: String = "",
    )

    private fun appendProtoString(parts: MutableList<ByteArray>, field: Int, value: String) {
        if (value.isEmpty()) return
        val bytes = value.encodeToByteArray()
        parts.add(encodeVarint(((field shl 3) or 2).toULong()))
        parts.add(encodeVarint(bytes.size.toULong()))
        parts.add(bytes)
    }

    private fun appendProtoBytes(parts: MutableList<ByteArray>, field: Int, value: ByteArray) {
        if (value.isEmpty()) return
        parts.add(encodeVarint(((field shl 3) or 2).toULong()))
        parts.add(encodeVarint(value.size.toULong()))
        parts.add(value)
    }

    private fun appendProtoVarint(parts: MutableList<ByteArray>, field: Int, value: ULong) {
        parts.add(encodeVarint(((field shl 3) or 0).toULong()))
        parts.add(encodeVarint(value))
    }

    private fun joinByteParts(parts: List<ByteArray>): ByteArray {
        var total = 0
        for (p in parts) total += p.size
        val out = ByteArray(total)
        var pos = 0
        for (p in parts) {
            p.copyInto(out, pos)
            pos += p.size
        }
        return out
    }

    private fun encodeDirectCloudMedia(item: DirectCloudMediaItem): ByteArray {
        val parts = ArrayList<ByteArray>(9)
        appendProtoString(parts, 1, item.mimeType)
        appendProtoBytes(parts, 2, item.inlineData)
        appendProtoString(parts, 4, item.description)
        return joinByteParts(parts)
    }

    /**
     * Extracts a human-readable error message from a binary `google.rpc.Status` (`message = 2`,
     * `details = 3` unpacking `google.rpc.ErrorInfo` / `PreconditionFailure` / `BadRequest`)
     * or JSPB/plain-text error response for safe, zero-secret diagnostics.
     */
    public fun extractGoogleRpcStatusMessage(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val first = data[0].toInt() and 0xFF
        if (first == '['.code || first == '{'.code) {
            return data.decodeToString(0, minOf(data.size, 512)).trim()
        }
        val cursor = Cursor(0)
        var statusMsg = ""
        val detailTags = mutableListOf<String>()
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 2 && wireType == 2 -> {
                    val msgBytes = readLengthDelimited(data, cursor) ?: break
                    val msg = msgBytes.decodeToString(0, minOf(msgBytes.size, 240)).trim()
                    if (msg.isNotEmpty() && statusMsg.isEmpty()) statusMsg = msg
                }
                fieldNumber == 3 && wireType == 2 -> {
                    val anyBytes = readLengthDelimited(data, cursor) ?: break
                    extractGoogleRpcStatusAnyDetail(anyBytes)?.let { tagText ->
                        if (tagText.isNotEmpty() && tagText !in detailTags) {
                            detailTags.add(tagText)
                        }
                    }
                }
                else -> skipField(wireType, data, cursor)
            }
        }
        val detailSummary = detailTags.take(2).joinToString("; ")
        if (statusMsg.isNotEmpty()) {
            return if (detailSummary.isNotEmpty() && !statusMsg.contains(detailSummary, ignoreCase = true)) {
                "$statusMsg [$detailSummary]".take(180)
            } else {
                statusMsg.take(180)
            }
        }
        if (detailSummary.isNotEmpty()) {
            return detailSummary.take(180)
        }
        val raw = data.decodeToString(0, minOf(data.size, 240))
        val sb = StringBuilder()
        for (ch in raw) {
            if (ch.code in 32..126) sb.append(ch)
        }
        return sb.toString().trim().take(160)
    }

    private fun extractGoogleRpcStatusAnyDetail(anyBytes: ByteArray): String? {
        val typeUrl = extractStringField(anyBytes, 1)?.trim().orEmpty()
        val valueBytes = extractMessageField(anyBytes, 2) ?: return null
        if (valueBytes.isEmpty()) return null
        return when {
            typeUrl.endsWith("/google.rpc.ErrorInfo") -> {
                val reason = extractStringField(valueBytes, 1)?.trim().orEmpty()
                if (reason.isNotEmpty() && isHumanReadableText(reason)) reason.take(80) else null
            }
            typeUrl.endsWith("/google.rpc.PreconditionFailure") -> {
                val violation = extractMessageField(valueBytes, 1) ?: return null
                val desc = extractStringField(violation, 3)?.trim().orEmpty()
                val type = extractStringField(violation, 1)?.trim().orEmpty()
                val chosen = desc.ifEmpty { type }
                if (chosen.isNotEmpty() && isHumanReadableText(chosen)) chosen.take(96) else null
            }
            typeUrl.endsWith("/google.rpc.BadRequest") -> {
                val fv = extractMessageField(valueBytes, 1) ?: return null
                val field = extractStringField(fv, 1)?.trim().orEmpty()
                val desc = extractStringField(fv, 2)?.trim().orEmpty()
                val chosen = when {
                    field.isNotEmpty() && desc.isNotEmpty() -> "$field: $desc"
                    desc.isNotEmpty() -> desc
                    else -> field
                }
                if (chosen.isNotEmpty() && isHumanReadableText(chosen)) chosen.take(96) else null
            }
            else -> null
        }
    }

    public fun encodeListConversationsRequest(pageSize: Int = 50, pageToken: String? = null): ByteArray =
        DirectOnePlatformCodec.encodeListConversationsRequest(pageSize = pageSize, pageToken = pageToken)

    public fun decodeListConversationsResponse(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace> = emptyMap(),
    ): Pair<List<CascadeSummary>, String> {
        val page = DirectOnePlatformCodec.decodeListConversationsResponse(
            data = data,
            cloudProjectsById = cloudProjectsById,
        )
        return page.summaries to page.nextPageToken
    }

    public fun decodeListProjectsResponse(data: ByteArray): List<ProjectWorkspace> =
        DirectOnePlatformCodec.decodeListProjectsResponse(data)

    public fun encodeListTriggersRequest(pageSize: Int = 50, pageToken: String? = null): ByteArray =
        DirectOnePlatformCodec.encodeListTriggersRequest(pageSize = pageSize, pageToken = pageToken)

    public fun decodeListTriggersResponse(
        data: ByteArray,
        projectNameById: Map<String, String> = emptyMap(),
        cloudProjectsById: Map<String, ProjectWorkspace> = emptyMap(),
    ): List<AutomationItem> =
        DirectOnePlatformCodec.decodeListTriggersResponse(
            data = data,
            cloudProjectsById = cloudProjectsById,
            projectNameById = projectNameById,
        ).automations

    public fun encodeRunTriggerRequest(triggerId: String): ByteArray =
        DirectOnePlatformCodec.encodeRunTriggerRequest(triggerId)

    public fun encodeDeleteTriggerRequest(triggerId: String): ByteArray =
        DirectOnePlatformCodec.encodeDeleteTriggerRequest(triggerId)

    /**
     * Synthetic fallback UI model enum tags (`401..413`, e.g. `MODEL_GOOGLE_GEMINI_4_NEON`) are local
     * display placeholders and NOT valid Google `exa.codeium_common_pb.Model` wire numbers on
     * `aicode.clients6.google.com` (which expects server `MODEL_PLACEHOLDER_M*` = `1000+N` or `246..342`).
     */
    public fun isValidDirectOnePlatformModelEnum(protoInt: Int): Boolean =
        protoInt > 0 && protoInt !in 400..499

    public fun sanitizeDirectCloudWorkspaceUri(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || AntigravityCloudDetector.isGenericContainerUri(trimmed)) return null
        val lower = trimmed.lowercase()
        if (lower.startsWith("cloud://") ||
            lower.startsWith("https://") ||
            lower.startsWith("http://") ||
            lower.startsWith("antigravity-cloud://") ||
            lower.startsWith("antigravity-remote://") ||
            lower.startsWith("jetski://") ||
            lower.startsWith("attachment://") ||
            lower.startsWith("antigravity://")
        ) {
            return null
        }
        val cleaned = trimmed.removePrefix("file://").trim()
        return cleaned.takeIf { it.isNotEmpty() }
    }

    public fun encodeStartCascadeRequest(
        initialPrompt: String? = null,
        workspaceUris: List<String> = emptyList(),
        projectId: String? = null,
        modelProtoName: String? = null,
        media: List<DirectCloudMediaItem> = emptyList(),
        includeConfigOverrides: Boolean = true,
    ): ByteArray {
        val parts = ArrayList<ByteArray>(16)
        if (!initialPrompt.isNullOrEmpty()) {
            appendProtoString(parts, 2, initialPrompt)
        }
        for (uri in workspaceUris) {
            val cleaned = sanitizeDirectCloudWorkspaceUri(uri)
            if (cleaned != null) appendProtoString(parts, 4, cleaned)
        }
        val modelInt = if (includeConfigOverrides) {
            modelProtoName?.let { modelEnumInt(it) }?.takeIf { isValidDirectOnePlatformModelEnum(it) }
        } else {
            null
        }
        if (modelInt != null) {
            val ov = ArrayList<ByteArray>(2)
            appendProtoVarint(ov, 1, modelInt.toULong())
            appendProtoBytes(parts, 6, joinByteParts(ov))
        }
        if (!projectId.isNullOrEmpty()) {
            appendProtoString(parts, 9, projectId)
        }
        for (m in media) {
            appendProtoBytes(parts, 11, encodeDirectCloudMedia(m))
        }
        return joinByteParts(parts)
    }

    public fun decodeStartCascadeResponse(data: ByteArray): String? {
        val cursor = Cursor(0)
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (fieldNumber == 1 && wireType == 2) {
                val sub = readLengthDelimited(data, cursor) ?: break
                val s = sub.decodeToString().trim()
                if (s.isNotEmpty()) return s
            } else {
                skipField(wireType, data, cursor)
            }
        }
        return null
    }

    public fun encodeSendUserCascadeMessageRequest(
        cascadeId: String,
        messageText: String,
        modelProtoName: String? = null,
        media: List<DirectCloudMediaItem> = emptyList(),
        includeConfigOverrides: Boolean = true,
    ): ByteArray {
        val parts = ArrayList<ByteArray>(16)
        appendProtoString(parts, 1, cascadeId)
        appendProtoString(parts, 2, messageText)
        val modelInt = if (includeConfigOverrides) {
            modelProtoName?.let { modelEnumInt(it) }?.takeIf { isValidDirectOnePlatformModelEnum(it) }
        } else {
            null
        }
        if (modelInt != null) {
            val ov = ArrayList<ByteArray>(2)
            appendProtoVarint(ov, 1, modelInt.toULong())
            appendProtoBytes(parts, 7, joinByteParts(ov))
        }
        for (m in media) {
            appendProtoBytes(parts, 8, encodeDirectCloudMedia(m))
        }
        return joinByteParts(parts)
    }

    public fun decodeSendUserCascadeMessageResponse(data: ByteArray): String? =
        decodeStartCascadeResponse(data)

    public fun encodeCancelCascadeRequest(
        cascadeId: String = "",
        reason: String? = null,
        aceVmId: String? = null,
    ): ByteArray {
        val parts = ArrayList<ByteArray>(9)
        if (cascadeId.isNotEmpty()) {
            appendProtoString(parts, 1, cascadeId)
        }
        if (!reason.isNullOrEmpty()) {
            appendProtoString(parts, 2, reason)
        }
        if (!aceVmId.isNullOrEmpty()) {
            appendProtoString(parts, 3, aceVmId)
        }
        return joinByteParts(parts)
    }

    private fun decodeSingleStep(
        data: ByteArray,
        cascadeId: String,
        defaultIndex: Int,
    ): CascadeStep? {
        val cursor = Cursor()
        var rawType = 0
        var rawTypeName: String? = null
        var fallbackSummary: String? = null
        var stepType = CortexStepType.UNSPECIFIED
        var stepStatus = CortexStepStatus.UNSPECIFIED
        var createdAtEpochMs = 0L

        var userInputText: String? = null
        var userInputItems: List<UserInputItem> = emptyList()
        var attachedMentions: List<String> = emptyList()
        var attachedMedia: List<StepMediaAttachment> = emptyList()
        var recordedMode: CascadeExecutionMode? = null
        var recordedModelId: String? = null
        var userInputClientMessageId: String? = null

        var plannerPayload: PlannerResponsePayload? = null
        var taskBoundaryPayload: TaskBoundaryPayload? = null
        var runCommandPayload: RunCommandPayload? = null
        var codeActionPayload: CodeActionPayload? = null
        var viewFilePayload: ViewFilePayload? = null
        var searchPayload: SearchPayload? = null
        var renderTitle: String? = null
        var renderMarkdown: String? = null
        var renderHidden = false
        var metadataToolName: String? = null
        var executionId: String? = null
        var completedAtMs = 0L
        var movedAtMs = 0L
        var toolSummary: String? = null
        var toolAction: String? = null
        var errorIsBenign = false
        var errorMessagePayload: ErrorMessagePayload? = null
        var requestedInteraction: RequestedInteraction? = null
        var subagentPayload: SubagentPayload? = null
        var dynamicWorkflowPayload: DynamicWorkflowPayload? = null
        var swarmBoardPayload: SwarmBoardPayload? = null
        var mcpToolCallPayload: McpToolCallPayload? = null
        var deferredCodeActionBytes: ByteArray? = null
        var sourceTrajectoryId: String? = null
        var sourceStepIndex: Int? = null
        var sourceCascadeId: String? = null
        var focusUpdateText: String? = null
        var stepPlanPayload: StepPlanPayload? = null

        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()

            when {
                fieldNumber == 1 && wireType == 0 -> {
                    readVarint(data, cursor)?.let { raw ->
                        rawType = raw.toInt()
                        stepType = decodeStepType(rawType)
                        if (rawType != 0 && stepType == CortexStepType.UNSPECIFIED) {
                            rawTypeName = "STEP_TYPE_$rawType"
                        }
                    }
                }
                fieldNumber == 4 && wireType == 0 -> {
                    readVarint(data, cursor)?.let { raw ->
                        stepStatus = decodeStepStatus(raw.toInt())
                    }
                }
                // Step.task_details (148) -> moved_to_background_at (8).
                fieldNumber == 148 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { movedAtMs = extractTimestampEpochMs(it, 8) ?: 0L }
                }
                fieldNumber == 31 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { errorIsBenign = extractVarintField(it, 4) == 1uL }
                }
                fieldNumber == 5 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        // Scan Step.metadata once. Skip tool arguments and unrelated payloads without copying.
                        val meta = Cursor()
                        while (meta.offset < nested.size) {
                            val key = readVarint(nested, meta)?.toInt() ?: break
                            val field = key ushr 3
                            val wire = key and 7
                            if (wire == 2 && (field == 1 || field == 4 || field == 8 || field == 12 || field == 20 || field == 30 || field == 31)) {
                                val value = readLengthDelimited(nested, meta) ?: break
                                when (field) {
                                    1 -> timestampMillis(value)?.let { createdAtEpochMs = it }
                                    4 -> nonEmpty(extractStringField(value, 2))
                                        ?.removePrefix("default_api:")
                                        ?.lowercase()
                                        ?.let { metadataToolName = it }
                                    8 -> completedAtMs = timestampMillis(value) ?: 0L
                                    20 -> {
                                        nonEmpty(extractStringField(value, 1))?.let { sourceTrajectoryId = it }
                                        extractVarintField(value, 2)?.toInt()?.let { sourceStepIndex = it }
                                        nonEmpty(extractStringField(value, 4))?.let { sourceCascadeId = it }
                                    }
                                    12 -> executionId = nonEmpty(value.decodeToString())
                                    30 -> toolSummary = nonEmpty(value.decodeToString())
                                    31 -> toolAction = nonEmpty(value.decodeToString())
                                }
                            } else skipField(wire, nested, meta)
                        }
                    }
                }
                (fieldNumber == 10 || fieldNumber == 23 || fieldNumber == 98) && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        val parsed = decodeCodeActionSubmessage(
                            nested = nested,
                            allowEmptyUri = (fieldNumber == 10 || stepType == CortexStepType.CODE_ACTION),
                        )
                        if (parsed != null) {
                            codeActionPayload = parsed
                            if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.CODE_ACTION
                        } else {
                            deferredCodeActionBytes = nested
                        }
                    }
                }
                (fieldNumber == 13 || fieldNumber == 34 || fieldNumber == 42 || fieldNumber == 85) && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        val q = nonEmpty(extractStringField(nested, 3))
                            ?: nonEmpty(extractStringField(nested, 1))
                            ?: nonEmpty(extractStringField(nested, 2))
                            ?: "search"
                        val scope = nonEmpty(extractStringField(nested, 1)) ?: "workspace"
                        searchPayload = SearchPayload(query = q, scopeDirectory = scope, matchCount = 0)
                        if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.SEARCH
                    }
                }
                (fieldNumber == 14 || fieldNumber == 22 || fieldNumber == 58) && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        nonEmpty(extractStringField(nested, 1))?.let { uri ->
                            var capturedViewContent: String? = null
                            if (fieldNumber == 14 && ResolvedEmbedResource.isEmbeddableTextArtifactPath(uri)) {
                                val rawContent = nonEmpty(extractStringField(nested, 9))
                                    ?: nonEmpty(extractStringField(nested, 4))
                                if (rawContent != null && rawContent.encodeToByteArray().size <= 524_288) {
                                    capturedViewContent = rawContent
                                }
                            }
                            val startLine = (extractVarintField(nested, 2) ?: 1UL).toInt().coerceAtLeast(1)
                            val endLine = (extractVarintField(nested, 3) ?: 120UL).toInt().coerceAtLeast(1)
                            viewFilePayload = ViewFilePayload(
                                fileUri = uri,
                                startLine = startLine,
                                endLine = endLine,
                                fileContent = capturedViewContent,
                            )
                            if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.VIEW_FILE
                        }
                    }
                }
                fieldNumber == 15 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        nonEmpty(extractStringField(nested, 1))?.let { uri ->
                            viewFilePayload = ViewFilePayload(fileUri = uri)
                            if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.LIST_DIRECTORY
                        }
                    }
                }
                fieldNumber == 19 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        val parsed = decodeUserInput(nested, defaultIndex)
                        userInputText = parsed.text
                        userInputItems = parsed.items
                        attachedMentions = parsed.mentions
                        attachedMedia = parsed.media
                        recordedMode = parsed.mode
                        recordedModelId = parsed.modelId
                        userInputClientMessageId = parsed.clientMessageId
                        if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.USER_INPUT
                    }
                }
                fieldNumber == 20 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        plannerPayload = decodePlannerResponse(nested)
                        if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.PLANNER_RESPONSE
                    }
                }
                fieldNumber == 24 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        errorMessagePayload = decodeErrorMessage(nested)
                        stepType = CortexStepType.ERROR_MESSAGE
                        stepStatus = CortexStepStatus.ERROR
                    }
                }
                fieldNumber == 28 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        runCommandPayload = decodeRunCommand(nested, defaultIndex)
                        if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.RUN_COMMAND
                    }
                }
                fieldNumber == 56 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        requestedInteraction = decodeRequestedInteraction(nested, stepType)
                    }
                }
                fieldNumber == 93 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        val tName = nonEmpty(extractStringField(nested, 1)) ?: "Task Progress"
                        val tStatus = nonEmpty(extractStringField(nested, 2)) ?: ""
                        val tSummary = nonEmpty(extractStringField(nested, 3)) ?: tStatus
                        taskBoundaryPayload = TaskBoundaryPayload(
                            taskName = tName,
                            taskStatus = tStatus,
                            taskSummary = tSummary,
                            completedCount = 0,
                            totalCount = 0,
                            elapsedLabel = "",
                        )
                        stepType = CortexStepType.TASK_BOUNDARY
                    }
                }
                fieldNumber == 94 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        val reviewUris = extractRepeatedStringField(nested, 1)
                        val content = nonEmpty(extractStringField(nested, 2)) ?: ""
                        if (content.isNotEmpty() || reviewUris.isNotEmpty()) {
                            plannerPayload = PlannerResponsePayload(
                                response = content.ifEmpty { "Ready for review." },
                                referencedFiles = reviewUris,
                            )
                            stepType = CortexStepType.NOTIFY_USER
                        }
                    }
                }
                fieldNumber == 130 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        val subId = extractSingleLineStringField(nested, 1)
                        val role = extractSingleLineStringField(nested, 2)
                        if ((rawType == 0 || rawType == 130) && subId != null && role != null) {
                            subagentPayload = SubagentPayload(
                                subagentId = subId,
                                role = role,
                                typeName = extractSingleLineStringField(nested, 3) ?: "self",
                                modelLabel = extractSingleLineStringField(nested, 5) ?: "Gemini 4 Hydrogen",
                                status = when (stepStatus) {
                                    CortexStepStatus.DONE -> CortexStepStatus.DONE
                                    CortexStepStatus.ERROR -> CortexStepStatus.ERROR
                                    else -> CortexStepStatus.IN_PROGRESS
                                },
                                summary = nonEmpty(extractStringField(nested, 4)) ?: "",
                                waitingApprovalTitle = nonEmpty(extractStringField(nested, 6)),
                            )
                            stepType = CortexStepType.SUBAGENT_INVOCATION
                        } else if (fallbackSummary == null) {
                            fallbackSummary = extractReadableSummaryFromUnknownSubmessage(nested)?.take(240)
                        }
                    }
                }
                fieldNumber == 131 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        val wfId = extractSingleLineStringField(nested, 1)
                        val desc = nonEmpty(extractStringField(nested, 2))
                        if ((rawType == 0 || rawType == 131) && wfId != null && desc != null) {
                            val phaseNames = extractRepeatedStringField(nested, 4)
                            dynamicWorkflowPayload = DynamicWorkflowPayload(
                                workflowId = wfId,
                                description = desc,
                                pythonScript = nonEmpty(extractStringField(nested, 3)) ?: "",
                                currentPhase = phaseNames.firstOrNull() ?: "Phase 1",
                                completedAgents = 0,
                                totalAgents = max(1, phaseNames.size),
                                phases = phaseNames.mapIndexed { idx, name -> WorkflowPhaseItem("phase-$idx", name) },
                            )
                            stepType = CortexStepType.DYNAMIC_WORKFLOW
                        } else if (fallbackSummary == null) {
                            fallbackSummary = extractReadableSummaryFromUnknownSubmessage(nested)?.take(240)
                        }
                    }
                }
                fieldNumber == 132 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        val swId = extractSingleLineStringField(nested, 1)
                        val title = extractSingleLineStringField(nested, 2)
                        val memberNames = extractRepeatedStringField(nested, 3)
                        val isGenuineSwarm = (rawType == 0 || rawType == 132) &&
                            swId != null &&
                            title != null &&
                            (swId.startsWith("swarm", ignoreCase = true) || memberNames.isNotEmpty())
                        if (isGenuineSwarm) {
                            swarmBoardPayload = SwarmBoardPayload(
                                swarmId = swId!!,
                                title = title!!,
                                members = memberNames.map { SwarmMemberItem(name = it, role = "Specialist") },
                            )
                            stepType = CortexStepType.SWARM_BOARD
                        } else {
                            when (
                                val decodedTool = decodeGenericToolSubmessage(
                                    nested = nested,
                                    defaultIndex = defaultIndex,
                                    strictForKnownToolKeys = rawType != 132 && stepType != CortexStepType.GENERIC,
                                )
                            ) {
                                is DecodedGenericTool.Housekeeping -> {
                                    stepType = CortexStepType.EPHEMERAL_MESSAGE
                                    fallbackSummary = null
                                    if (focusUpdateText == null && decodedTool.focus != null) {
                                        focusUpdateText = decodedTool.focus
                                    }
                                    if (stepPlanPayload == null && decodedTool.stepPlan != null) {
                                        stepPlanPayload = decodedTool.stepPlan
                                    }
                                }
                                is DecodedGenericTool.RunCommand -> {
                                    if (runCommandPayload == null) runCommandPayload = decodedTool.payload
                                    stepType = CortexStepType.RUN_COMMAND
                                }
                                is DecodedGenericTool.Search -> {
                                    if (searchPayload == null) searchPayload = decodedTool.payload
                                    stepType = CortexStepType.SEARCH
                                }
                                is DecodedGenericTool.Generic -> {
                                    if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.GENERIC
                                    if (fallbackSummary == null && !decodedTool.summary.isNullOrBlank()) {
                                        fallbackSummary = decodedTool.summary
                                    }
                                }
                                null -> {
                                    if (fallbackSummary == null) {
                                        fallbackSummary = extractReadableSummaryFromUnknownSubmessage(nested)?.take(240)
                                    }
                                }
                            }
                        }
                    }
                }
                fieldNumber == 133 && wireType == 2 -> {
                    readLengthDelimited(data, cursor)?.let { nested ->
                        val server = extractSingleLineStringField(nested, 1)
                        val tool = extractSingleLineStringField(nested, 2)
                        if ((rawType == 0 || rawType == 133) && server != null && tool != null) {
                            mcpToolCallPayload = McpToolCallPayload(
                                serverName = server,
                                toolName = tool,
                                pluginName = extractSingleLineStringField(nested, 5),
                                argumentsPreview = nonEmpty(extractStringField(nested, 3)) ?: "{}",
                                resultPreview = nonEmpty(extractStringField(nested, 4)),
                                isError = stepStatus == CortexStepStatus.ERROR,
                            )
                            stepType = CortexStepType.MCP_TOOL_CALL
                        } else {
                            val decodedAction = decodeUpstreamField133ActionStep(nested)
                            if (decodedAction != null && decodedAction.first) {
                                if (plannerPayload == null) {
                                    plannerPayload = PlannerResponsePayload(response = decodedAction.second)
                                }
                                if (stepType == CortexStepType.UNSPECIFIED ||
                                    stepType == CortexStepType.BROWSER_SUBAGENT ||
                                    rawType == 133
                                ) {
                                    stepType = CortexStepType.BROWSER_SUBAGENT
                                }
                            } else if (fallbackSummary == null) {
                                fallbackSummary = (decodedAction?.second ?: extractReadableSummaryFromUnknownSubmessage(nested))
                                    ?.take(240)
                            }
                        }
                    }
                }
                else -> {
                    if (wireType == 2 && fieldNumber >= 10) {
                        val nested = readLengthDelimited(data, cursor) ?: break
                        // Step.generic.result.step_render_info. Do not interpret a rendered title as a command.
                        if (fieldNumber == 140) {
                            val info = extractMessageField(nested, 2)?.let { extractMessageField(it, 3) }
                            if (info != null) {
                                val title = nonEmpty(extractStringField(info, 1))
                                    ?: extractMessageField(info, 9)?.let { nonEmpty(extractStringField(it, 1)) }
                                val prefix = nonEmpty(extractStringField(info, 5))
                                renderTitle = title?.let { if (prefix == null || it.startsWith(prefix)) it else "$prefix $it" }
                                renderMarkdown = nonEmpty(extractStringField(info, 2, allowNewlines = true))
                                renderHidden = (extractVarintField(info, 4) ?: 0UL) != 0UL
                            }
                        }
                        val isGenericCandidate = rawType == 132 ||
                            stepType == CortexStepType.GENERIC ||
                            stepType == CortexStepType.UNSPECIFIED
                        if (isGenericCandidate && stepType != CortexStepType.EPHEMERAL_MESSAGE) {
                            when (
                                val decodedTool = decodeGenericToolSubmessage(
                                    nested = nested,
                                    defaultIndex = defaultIndex,
                                    strictForKnownToolKeys = rawType != 132 && stepType != CortexStepType.GENERIC,
                                )
                            ) {
                                is DecodedGenericTool.Housekeeping -> {
                                    stepType = CortexStepType.EPHEMERAL_MESSAGE
                                    fallbackSummary = null
                                    if (focusUpdateText == null && decodedTool.focus != null) {
                                        focusUpdateText = decodedTool.focus
                                    }
                                    if (stepPlanPayload == null && decodedTool.stepPlan != null) {
                                        stepPlanPayload = decodedTool.stepPlan
                                    }
                                }
                                is DecodedGenericTool.RunCommand -> {
                                    if (runCommandPayload == null) runCommandPayload = decodedTool.payload
                                    stepType = CortexStepType.RUN_COMMAND
                                }
                                is DecodedGenericTool.Search -> {
                                    if (searchPayload == null) searchPayload = decodedTool.payload
                                    stepType = CortexStepType.SEARCH
                                }
                                is DecodedGenericTool.Generic -> {
                                    if (stepType == CortexStepType.UNSPECIFIED) stepType = CortexStepType.GENERIC
                                    if (fallbackSummary == null && !decodedTool.summary.isNullOrBlank()) {
                                        fallbackSummary = decodedTool.summary
                                    }
                                }
                                null -> {
                                    if (fallbackSummary == null) {
                                        val extracted = extractReadableSummaryFromUnknownSubmessage(nested)
                                        if (extracted != null) {
                                            fallbackSummary = extracted.take(240)
                                        }
                                    }
                                }
                            }
                        } else if (fallbackSummary == null) {
                            val extracted = extractReadableSummaryFromUnknownSubmessage(nested)
                            if (extracted != null) {
                                fallbackSummary = extracted.take(240)
                            }
                        }
                    } else {
                        skipField(wireType, data, cursor)
                    }
                }
            }
        }

        if (stepType == CortexStepType.CODE_ACTION && codeActionPayload == null) {
            deferredCodeActionBytes?.let { deferred ->
                codeActionPayload = decodeCodeActionSubmessage(nested = deferred, allowEmptyUri = true)
            }
        }
        if (rawType == 17 && errorMessagePayload == null && plannerPayload == null) {
            stepType = CortexStepType.GENERATE_IMAGE
        }
        if ((rawType == 130 && subagentPayload == null && stepType == CortexStepType.SUBAGENT_INVOCATION) ||
            (rawType == 131 && dynamicWorkflowPayload == null && stepType == CortexStepType.DYNAMIC_WORKFLOW) ||
            (rawType == 133 && mcpToolCallPayload == null && stepType == CortexStepType.MCP_TOOL_CALL)
        ) {
            stepType = CortexStepType.UNSPECIFIED
            rawTypeName = "STEP_TYPE_$rawType"
        }
        if ((stepType == CortexStepType.PLANNER_RESPONSE || stepType == CortexStepType.NOTIFY_USER) &&
            plannerPayload == null &&
            (stepStatus == CortexStepStatus.IN_PROGRESS || stepStatus == CortexStepStatus.PENDING)
        ) {
            plannerPayload = PlannerResponsePayload(response = "")
        }

        // Reconcile `PROD_UI` stripped `update_steps` / `update_focus` / `step_render_info.hidden` steps
        // AFTER all step fields are parsed so wire order (`metadata` f5 vs `generic` f140) never matters.
        if (requestedInteraction == null &&
            stepStatus != CortexStepStatus.WAITING &&
            stepStatus != CortexStepStatus.BLOCKED &&
            stepStatus != CortexStepStatus.ERROR &&
            errorMessagePayload == null
        ) {
            val isUpdateStepsMeta = metadataToolName == "update_steps" || metadataToolName == "updatesteps"
            val isUpdateFocusMeta = metadataToolName == "update_focus" || metadataToolName == "updatefocus"
            val hasNoVisibleToolPayload = runCommandPayload == null &&
                codeActionPayload == null &&
                viewFilePayload == null &&
                searchPayload == null &&
                subagentPayload == null &&
                dynamicWorkflowPayload == null &&
                swarmBoardPayload == null &&
                mcpToolCallPayload == null &&
                plannerPayload == null
            val isHiddenGeneric = renderHidden &&
                (stepType == CortexStepType.GENERIC || stepType == CortexStepType.UNSPECIFIED || stepType == CortexStepType.EPHEMERAL_MESSAGE) &&
                hasNoVisibleToolPayload
            if (isUpdateStepsMeta || isUpdateFocusMeta || isHiddenGeneric) {
                stepType = CortexStepType.EPHEMERAL_MESSAGE
                fallbackSummary = null
                if (stepPlanPayload == null && (isUpdateStepsMeta || renderHidden)) {
                    StepPlanPayload.parseFromMarkdown(renderMarkdown)?.let { stepPlanPayload = it }
                }
                if (focusUpdateText == null && isUpdateFocusMeta && renderTitle != null) {
                    focusUpdateText = renderTitle
                }
            }
        }

        val finalRawTypeName = if (stepType == CortexStepType.UNSPECIFIED) rawTypeName else null
        val finalFallbackSummary = if ((stepType == CortexStepType.UNSPECIFIED || stepType == CortexStepType.GENERIC) &&
            plannerPayload == null
        ) {
            fallbackSummary
        } else {
            null
        }
        val effectiveRenderTitle = if (renderHidden || stepType == CortexStepType.EPHEMERAL_MESSAGE) {
            null
        } else {
            renderTitle
        }

        // Reconcile `requestedInteraction` + `runCommandPayload` AFTER all step fields are parsed
        // (field 56 can appear before or after field 28, and upstream `CascadeRunCommandInteractionSpec`
        // is an empty message `{}` whose actual proposed command lives on `step.runCommand`).
        if (requestedInteraction?.kind == RequestedInteraction.MemberKind.RUN_COMMAND) {
            val spec = requestedInteraction?.runCommand
            val resolvedCmd = nonEmpty(runCommandPayload?.proposedCommandLine)
                ?: nonEmpty(runCommandPayload?.commandLine)
                ?: nonEmpty(spec?.proposedCommandLine)
                ?: ""
            val resolvedCwd = nonEmpty(runCommandPayload?.cwd)
                ?: nonEmpty(spec?.cwd)
                ?: ""
            requestedInteraction = requestedInteraction?.copy(
                runCommand = RunCommandInteractionSpec(
                    proposedCommandLine = resolvedCmd,
                    cwd = resolvedCwd,
                    isDaemon = spec?.isDaemon ?: false,
                ),
                rawMemberKey = requestedInteraction?.rawMemberKey ?: "runCommand",
            )
            if (runCommandPayload == null && resolvedCmd.isNotEmpty()) {
                runCommandPayload = RunCommandPayload(
                    commandId = "cmd-$defaultIndex",
                    commandLine = resolvedCmd,
                    proposedCommandLine = resolvedCmd,
                    cwd = resolvedCwd.ifEmpty { "~" },
                )
            }
        }

        return CascadeStep(
            cascadeId = cascadeId,
            stepIndex = defaultIndex,
            type = stepType,
            status = stepStatus,
            createdAtEpochMs = createdAtEpochMs,
            userInput = userInputText,
            userInputItems = userInputItems,
            attachedMentions = attachedMentions,
            attachedMedia = attachedMedia,
            plannerResponse = plannerPayload,
            taskBoundary = taskBoundaryPayload,
            runCommand = runCommandPayload,
            codeAction = codeActionPayload,
            viewFile = viewFilePayload,
            search = searchPayload,
            errorMessage = errorMessagePayload,
            errorIsBenign = errorIsBenign,
            executionId = executionId, completedAtEpochMs = completedAtMs,
            movedToBackgroundAtEpochMs = movedAtMs, toolSummary = toolSummary ?: effectiveRenderTitle, toolAction = toolAction,
            requestedInteraction = requestedInteraction,
            recordedExecutionMode = recordedMode,
            recordedModelId = recordedModelId,
            subagent = subagentPayload,
            dynamicWorkflow = dynamicWorkflowPayload,
            swarmBoard = swarmBoardPayload,
            mcpToolCall = mcpToolCallPayload,
            rawTypeName = finalRawTypeName,
            fallbackSummary = finalFallbackSummary,
            sourceTrajectoryId = sourceTrajectoryId,
            sourceStepIndex = sourceStepIndex,
            sourceCascadeId = sourceCascadeId,
            focusUpdate = focusUpdateText,
            stepPlan = stepPlanPayload,
            clientMessageId = userInputClientMessageId,
        )
    }

    private data class ParsedUserInput(
        val text: String?,
        val items: List<UserInputItem>,
        val mentions: List<String>,
        val media: List<StepMediaAttachment>,
        val mode: CascadeExecutionMode?,
        val modelId: String?,
        val clientMessageId: String? = null,
    )

    private fun decodeUserInput(data: ByteArray, stepIndex: Int = 0): ParsedUserInput {
        val cursor = Cursor()
        var queryText: String? = null
        var userResponseText: String? = null
        val itemTexts = mutableListOf<String>()
        val orderedItems = mutableListOf<UserInputItem>()
        val mentions = mutableListOf<String>()
        val mediaItems = mutableListOf<StepMediaAttachment>()
        var recordedMode: CascadeExecutionMode? = null
        var recordedModelId: String? = null
        var clientMessageId: String? = null

        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 2 ->
                    readLengthDelimited(data, cursor)?.let { nonEmpty(it.decodeToString())?.let { s -> queryText = s } }
                fieldNumber == 2 && wireType == 2 ->
                    readLengthDelimited(data, cursor)?.let { nonEmpty(it.decodeToString())?.let { s -> userResponseText = s } }
                fieldNumber == 3 && wireType == 2 ->
                    readLengthDelimited(data, cursor)?.let { itemData ->
                        val rawText = extractStringField(itemData, 1)
                        if (!rawText.isNullOrEmpty()) {
                            orderedItems.add(UserInputItem.text(rawText))
                            nonEmpty(rawText)?.let { itemTexts.add(it) }
                        }
                        val scopeData = extractMessageField(itemData, 2)
                        if (scopeData != null) {
                            val scopeItem = decodeContextScopeItem(scopeData)
                            if (scopeItem != null) {
                                orderedItems.add(scopeItem)
                                val chip = formatScopeMentionChip(scopeItem)
                                if (chip.isNotEmpty() && chip !in mentions) mentions.add(chip)
                            }
                        }
                    }
                fieldNumber == 5 && wireType == 2 -> {
                    val nested = readLengthDelimited(data, cursor)
                    if (nested != null) {
                        val decoded = tryDecodeProtoImageData(nested, stepIndex, mediaItems.size, strictSchema = false)
                            ?: tryDecodeProtoMedia(nested, stepIndex, mediaItems.size, strictSchema = false)
                        if (decoded != null) {
                            mediaItems.add(decoded)
                            if (decoded.label !in mentions) {
                                mentions.add(decoded.label)
                            }
                        }
                    }
                }
                (fieldNumber == 6 || fieldNumber == 9) && wireType == 2 -> {
                    val nested = readLengthDelimited(data, cursor)
                    if (nested != null) {
                        val decoded = tryDecodeProtoMedia(nested, stepIndex, mediaItems.size, strictSchema = false)
                            ?: tryDecodeProtoImageData(nested, stepIndex, mediaItems.size, strictSchema = false)
                        if (decoded != null) {
                            mediaItems.add(decoded)
                            if (decoded.label !in mentions) {
                                mentions.add(decoded.label)
                            }
                        }
                    }
                }
                (fieldNumber == 12 || fieldNumber == 13) && wireType == 2 ->
                    readLengthDelimited(data, cursor)?.let { cfgData ->
                        val (m, mid) = decodeCascadeConfig(cfgData)
                        if (m != null) recordedMode = m
                        if (mid != null) recordedModelId = mid
                    }
                fieldNumber == 19 && wireType == 2 ->
                    readLengthDelimited(data, cursor)?.let { rawId ->
                        nonEmpty(rawId.decodeToString())?.let { clientMessageId = it }
                    }
                wireType == 2 -> {
                    val nested = readLengthDelimited(data, cursor)
                    if (nested != null) {
                        val decodedMedia = tryDecodeProtoMedia(nested, stepIndex, mediaItems.size, strictSchema = true)
                        if (decodedMedia != null) {
                            mediaItems.add(decodedMedia)
                            if (decodedMedia.label !in mentions) {
                                mentions.add(decodedMedia.label)
                            }
                        }
                    }
                }
                else -> skipField(wireType, data, cursor)
            }
        }
        val joinedItems = nonEmpty(itemTexts.joinToString("\n"))
        return ParsedUserInput(userResponseText ?: joinedItems ?: queryText, orderedItems, mentions, mediaItems, recordedMode, recordedModelId, clientMessageId)
    }

    private fun formatScopeMentionChip(item: UserInputItem): String {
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

    private fun basenameFromUri(uri: String): String {
        val normalized = ResolvedEmbedResource.normalizePath(uri).trimEnd('/')
        return normalized.substringAfterLast('/').ifEmpty { normalized }
    }

    private fun formatLineRangeLabel(base: String, startLine: Int?, endLine: Int?): String = when {
        startLine != null && endLine != null && endLine > startLine -> "$base #L$startLine-$endLine"
        startLine != null && startLine > 0 -> "$base #L$startLine"
        else -> base
    }

    private fun classifyTextBlockScope(label: String?, content: String?, fileUri: String?, startLine: Int?, endLine: Int?): UserInputItem {
        val trimmedLabel = label?.trim().orEmpty()
        if (trimmedLabel.equals("Quote", ignoreCase = true) || trimmedLabel.startsWith("Quote", ignoreCase = true)) {
            val preview = content?.trim()?.lineSequence()?.firstOrNull()?.take(80)
            return UserInputItem.scope(ContextScopeKind.QUOTE, "Quote", secondaryLabel = preview)
        }
        val sideQuestionMatch = SIDE_QUESTION_REGEX.matchEntire(trimmedLabel)
        if (sideQuestionMatch != null) {
            val convId = sideQuestionMatch.groupValues[1].trim()
            val title = sideQuestionMatch.groupValues[2].trim().ifEmpty { "Side question" }
            return UserInputItem.scope(ContextScopeKind.SIDE_QUESTION, title, targetUri = "conversation://$convId")
        }
        if (trimmedLabel.equals("code_block", ignoreCase = true) || trimmedLabel.startsWith("code_block", ignoreCase = true)) {
            val display = if (!fileUri.isNullOrBlank()) basenameFromUri(fileUri) else "Code block"
            return UserInputItem.scope(ContextScopeKind.CODE_BLOCK, display, targetUri = fileUri)
        }
        if (trimmedLabel.startsWith("MCP App:", ignoreCase = true)) {
            val appName = trimmedLabel.substringAfter(":").trim().ifEmpty { "MCP App" }
            return UserInputItem.scope(ContextScopeKind.MCP_APP, appName)
        }
        if (!fileUri.isNullOrBlank()) {
            val base = basenameFromUri(fileUri)
            val rangeLabel = formatLineRangeLabel(base, startLine, endLine)
            val kind = if (startLine != null && startLine > 0) ContextScopeKind.FILE_LINE_RANGE else ContextScopeKind.TEXT_BLOCK
            return UserInputItem.scope(kind, rangeLabel, targetUri = fileUri)
        }
        if (trimmedLabel.startsWith("file://") || (trimmedLabel.startsWith("/") && trimmedLabel.indexOf('/', 1) > 0)) {
            val base = basenameFromUri(trimmedLabel.substringBefore("#").substringBefore(":"))
            val rangeLabel = formatLineRangeLabel(base, startLine, endLine)
            return UserInputItem.scope(ContextScopeKind.FILE_LINE_RANGE, rangeLabel, targetUri = trimmedLabel)
        }
        val fallback = trimmedLabel.ifEmpty { content?.trim()?.lineSequence()?.firstOrNull()?.take(40) ?: "Text block" }
        return UserInputItem.scope(ContextScopeKind.TEXT_BLOCK, fallback)
    }

    private fun decodeContextScopeItem(scopeData: ByteArray): UserInputItem? {
        val cursor = Cursor()
        while (cursor.offset < scopeData.size) {
            val tag = readVarint(scopeData, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (wireType != 2) {
                skipField(wireType, scopeData, cursor)
                continue
            }
            val nested = readLengthDelimited(scopeData, cursor) ?: continue
            val decoded: UserInputItem? = when (fieldNumber) {
                1 -> { // PathScopeItem (file): 1=absolute_path, 5=absolute_uri (field 6 is map entry, NOT label)
                    val uri = nonEmpty(extractStringField(nested, 5)) ?: nonEmpty(extractStringField(nested, 1))
                    uri?.let { UserInputItem.scope(ContextScopeKind.FILE, basenameFromUri(it), targetUri = it) }
                }
                2 -> { // PathScopeItem (directory): 1=absolute_path, 5=absolute_uri
                    val uri = nonEmpty(extractStringField(nested, 5)) ?: nonEmpty(extractStringField(nested, 1))
                    uri?.let { UserInputItem.scope(ContextScopeKind.DIRECTORY, basenameFromUri(it), targetUri = it) }
                }
                3 -> { // RepositoryScopeItem: 1=repo_info (GitRepoInfo: 1=name, 5=repo_name, 7=base_git_url)
                    val repoInfo = extractMessageField(nested, 1)
                    val repoName = repoInfo?.let { nonEmpty(extractStringField(it, 5)) ?: nonEmpty(extractStringField(it, 1)) }
                    val baseUrl = repoInfo?.let { nonEmpty(extractStringField(it, 7)) }
                    val uri = if (baseUrl != null && repoName != null) "${baseUrl.trimEnd('/')}/$repoName" else baseUrl
                    val label = repoName?.substringAfterLast('/')?.ifEmpty { repoName } ?: "Repository"
                    UserInputItem.scope(ContextScopeKind.REPOSITORY, label, targetUri = uri)
                }
                4 -> { // CodeContextItem: 1=absolute_path, 3=node_name, 5=start_line, 6=end_line, 16=absolute_uri
                    val uri = nonEmpty(extractStringField(nested, 16)) ?: nonEmpty(extractStringField(nested, 1))
                    val nodeName = nonEmpty(extractStringField(nested, 3))
                    val name = nodeName ?: uri?.let { basenameFromUri(it) } ?: "Code context"
                    UserInputItem.scope(ContextScopeKind.CODE_CONTEXT, name, targetUri = uri)
                }
                6 -> { // CciWithSubrange: 1=cci (CodeContextItem)
                    val cciMsg = extractMessageField(nested, 1)
                    val uri = cciMsg?.let { nonEmpty(extractStringField(it, 16)) ?: nonEmpty(extractStringField(it, 1)) }
                    val name = cciMsg?.let { nonEmpty(extractStringField(it, 3)) }
                        ?: uri?.let { basenameFromUri(it) }
                        ?: "code"
                    val startLine = cciMsg?.let { extractVarintField(it, 5)?.toInt() }
                    val endLine = cciMsg?.let { extractVarintField(it, 6)?.toInt() }
                    UserInputItem.scope(ContextScopeKind.CCI_WITH_SUBRANGE, formatLineRangeLabel(name, startLine, endLine), targetUri = uri)
                }
                7 -> { // RepositoryPathScopeItem: 1=repo_info, 2=relative_path, 3=is_dir
                    val relPath = nonEmpty(extractStringField(nested, 2))
                    val label = relPath ?: "Repository path"
                    UserInputItem.scope(ContextScopeKind.REPOSITORY_PATH, label, targetUri = relPath)
                }
                8 -> { // KnowledgeBaseScopeItem (slack): 1=document_id, 3=display_name, 6=url
                    val url = nonEmpty(extractStringField(nested, 6))
                    val label = nonEmpty(extractStringField(nested, 3)) ?: nonEmpty(extractStringField(nested, 1)) ?: "Slack"
                    UserInputItem.scope(ContextScopeKind.SLACK, label, targetUri = url)
                }
                9 -> { // KnowledgeBaseScopeItem (github): 1=document_id, 3=display_name, 6=url
                    val url = nonEmpty(extractStringField(nested, 6))
                    val label = nonEmpty(extractStringField(nested, 3)) ?: url?.let { UserPromptCapsuleParser.formatLinkDisplayLabel(it) } ?: nonEmpty(extractStringField(nested, 1)) ?: "GitHub"
                    UserInputItem.scope(ContextScopeKind.GITHUB, label, targetUri = url)
                }
                10 -> { // FileLineRange: 1=absolute_uri, 2=start_line, 3=end_line
                    val uri = nonEmpty(extractStringField(nested, 1))
                    val startLine = extractVarintField(nested, 2)?.toInt()
                    val endLine = extractVarintField(nested, 3)?.toInt()
                    val base = uri?.let { basenameFromUri(it) } ?: "File"
                    val label = formatLineRangeLabel(base, startLine, endLine)
                    val target = if (uri != null && startLine != null && startLine > 0 && !uri.contains("#L")) {
                        if (endLine != null && endLine > startLine) "$uri#L$startLine-$endLine" else "$uri#L$startLine"
                    } else uri
                    UserInputItem.scope(ContextScopeKind.FILE_LINE_RANGE, label, targetUri = target)
                }
                11 -> { // TextBlock: 1=content, 2=file_line_range (FileLineRange), 3=label, 4=display_label
                    val content = nonEmpty(extractStringField(nested, 1))
                    val rangeMsg = extractMessageField(nested, 2)
                    val fileUri = rangeMsg?.let { nonEmpty(extractStringField(it, 1)) }
                    val startLine = rangeMsg?.let { extractVarintField(it, 2)?.toInt() }
                    val endLine = rangeMsg?.let { extractVarintField(it, 3)?.toInt() }
                    val label = nonEmpty(extractStringField(nested, 3))
                    val displayLabel = nonEmpty(extractStringField(nested, 4))
                    val resolved = classifyTextBlockScope(label, content, fileUri, startLine, endLine)
                    if (displayLabel != null && resolved.scopeKind == ContextScopeKind.MCP_APP) {
                        resolved.copy(label = displayLabel)
                    } else {
                        resolved
                    }
                }
                12 -> { // KnowledgeBaseScopeItem (jira): 1=document_id, 3=display_name, 6=url
                    val url = nonEmpty(extractStringField(nested, 6))
                    val label = nonEmpty(extractStringField(nested, 3)) ?: nonEmpty(extractStringField(nested, 1)) ?: "Jira"
                    UserInputItem.scope(ContextScopeKind.JIRA, label, targetUri = url)
                }
                13 -> { // KnowledgeBaseScopeItem (google_drive): 1=document_id, 3=display_name, 6=url
                    val url = nonEmpty(extractStringField(nested, 6))
                    val label = nonEmpty(extractStringField(nested, 3)) ?: url?.let { UserPromptCapsuleParser.formatLinkDisplayLabel(it) } ?: nonEmpty(extractStringField(nested, 1)) ?: "Google Drive"
                    UserInputItem.scope(ContextScopeKind.GOOGLE_DRIVE, label, targetUri = url)
                }
                14 -> { // ConsoleLogScopeItem: 1=lines (repeated msg), 2=server_address
                    val addr = nonEmpty(extractStringField(nested, 2))
                    UserInputItem.scope(ContextScopeKind.CONSOLE_LOG, addr?.let { "console-logs ($it)" } ?: "console-logs")
                }
                15 -> { // DOMElementScopeItem: 1=tag_name, 2=outer_html, 3=id, 4=react_component_name
                    val parts = buildList {
                        nonEmpty(extractStringField(nested, 1))?.let { add(it) }
                        nonEmpty(extractStringField(nested, 3))?.let { add(it) }
                        nonEmpty(extractStringField(nested, 4))?.let { add(it) }
                    }
                    val label = if (parts.isNotEmpty()) parts.joinToString(":") else "dom-element"
                    UserInputItem.scope(ContextScopeKind.DOM_ELEMENT, label)
                }
                16 -> { // RecipeScopeItem: 1=recipe_id, 2=title, 3=description, 4=system_prompt, 5=uri
                    val uri = nonEmpty(extractStringField(nested, 5))
                    val label = nonEmpty(extractStringField(nested, 2)) ?: uri?.let { basenameFromUri(it) } ?: nonEmpty(extractStringField(nested, 1)) ?: "Workflow"
                    UserInputItem.scope(ContextScopeKind.RECIPE, label, targetUri = uri)
                }
                17 -> { // KnowledgeBaseScopeItem (knowledge): 1=document_id, 3=display_name, 6=url
                    val url = nonEmpty(extractStringField(nested, 6))
                    val label = nonEmpty(extractStringField(nested, 3)) ?: nonEmpty(extractStringField(nested, 1)) ?: "Knowledge"
                    UserInputItem.scope(ContextScopeKind.KNOWLEDGE, label, targetUri = url)
                }
                18 -> { // RuleScopeItem: 1=rule_path, 2=rule_name, 3=description
                    val path = nonEmpty(extractStringField(nested, 1))
                    val label = nonEmpty(extractStringField(nested, 2)) ?: path?.let { basenameFromUri(it) } ?: "Rule"
                    UserInputItem.scope(ContextScopeKind.RULE, label, targetUri = path)
                }
                19 -> { // McpResourceItem: 1=uri, 2=name, 3=description, 4=mime_type, 5=server_name, 6=title
                    val uri = nonEmpty(extractStringField(nested, 1))
                    val name = nonEmpty(extractStringField(nested, 2))
                    val server = nonEmpty(extractStringField(nested, 5))
                    val title = nonEmpty(extractStringField(nested, 6))
                    val fallbackName = if (server != null && name != null) "$server/$name" else name ?: uri ?: "MCP resource"
                    UserInputItem.scope(ContextScopeKind.MCP_RESOURCE, title ?: fallbackName, targetUri = uri)
                }
                20 -> { // BrowserPageScopeItem: 1=url, 2=title
                    val url = nonEmpty(extractStringField(nested, 1))
                    val label = nonEmpty(extractStringField(nested, 2)) ?: url?.let { UserPromptCapsuleParser.formatLinkDisplayLabel(it) } ?: "Browser page"
                    UserInputItem.scope(ContextScopeKind.BROWSER_PAGE, label, targetUri = url)
                }
                21 -> { // BrowserCodeBlockScopeItem: 1=url, 2=title
                    val url = nonEmpty(extractStringField(nested, 1))
                    val label = nonEmpty(extractStringField(nested, 2)) ?: "browser:code-block"
                    UserInputItem.scope(ContextScopeKind.BROWSER_CODE_BLOCK, label, targetUri = url)
                }
                22 -> { // BrowserTextScopeItem: 1=url, 2=visible_text
                    val url = nonEmpty(extractStringField(nested, 1))
                    val preview = nonEmpty(extractStringField(nested, 2))?.lineSequence()?.firstOrNull()?.take(40)
                    UserInputItem.scope(ContextScopeKind.BROWSER_TEXT, preview ?: "browser:text", targetUri = url)
                }
                23 -> { // ConversationScopeItem: 1=id, 2=title
                    val id = nonEmpty(extractStringField(nested, 1))
                    val title = nonEmpty(extractStringField(nested, 2))
                    val label = title ?: id ?: "Conversation"
                    UserInputItem.scope(ContextScopeKind.CONVERSATION, label, targetUri = id?.let { "conversation://$it" })
                }
                24 -> { // UserActivityScopeItem: 1=id, 2=branch, 3=current
                    val branch = nonEmpty(extractStringField(nested, 2))
                    val id = nonEmpty(extractStringField(nested, 1))
                    UserInputItem.scope(ContextScopeKind.USER_ACTIVITY, branch ?: "current", targetUri = id)
                }
                25 -> { // TerminalScopeItem: 1=process_id, 2=name, 3=last_command, 4=selectionContent
                    val name = nonEmpty(extractStringField(nested, 2)) ?: nonEmpty(extractStringField(nested, 1)) ?: "terminal"
                    val selection = nonEmpty(extractStringField(nested, 4))?.replace(Regex("\\s+"), " ")?.trim()?.take(25)
                    val label = if (!selection.isNullOrEmpty()) "$name: $selection" else name
                    UserInputItem.scope(ContextScopeKind.TERMINAL, label)
                }
                26 -> { // McpPromptScopeItem: 1=server_name, 2=name, 3=description
                    val server = nonEmpty(extractStringField(nested, 1))
                    val name = nonEmpty(extractStringField(nested, 2))
                    val label = when {
                        server != null && name != null -> "mcp:$server:$name"
                        name != null -> name
                        else -> "MCP prompt"
                    }
                    UserInputItem.scope(ContextScopeKind.MCP_PROMPT, label)
                }
                27 -> { // SlashCommandScopeItem: 1=info (SlashCommandInfo: 1=name, 2=model_facing_text, 3=type[2=SKILL], 5=definition_path, 6=display_name)
                    val infoMsg = extractMessageField(nested, 1)
                    val name = infoMsg?.let { nonEmpty(extractStringField(it, 1)) ?: nonEmpty(extractStringField(it, 6)) } ?: "command"
                    val cmdType = infoMsg?.let { extractVarintField(it, 3)?.toInt() } ?: 0
                    val isSkill = cmdType == 2
                    val kind = if (isSkill) ContextScopeKind.SKILL else ContextScopeKind.SLASH_COMMAND
                    val display = if (isSkill) name.removePrefix("/") else if (name.startsWith("/")) name else "/$name"
                    val uri = infoMsg?.let { nonEmpty(extractStringField(it, 5)) }
                    UserInputItem.scope(kind, display, targetUri = uri)
                }
                28 -> { // DynamicContextScopeItem: 1=provider_label, 2=item_value, 3=item_label, 4=uri, 5=icon_uri, 6=description
                    val label = nonEmpty(extractStringField(nested, 3))
                        ?: nonEmpty(extractStringField(nested, 2))
                        ?: nonEmpty(extractStringField(nested, 1))
                        ?: "Context"
                    val uri = nonEmpty(extractStringField(nested, 4))
                    UserInputItem.scope(ContextScopeKind.DYNAMIC_CONTEXT, label.lineSequence().firstOrNull()?.trim().orEmpty().ifEmpty { "Context" }, targetUri = uri)
                }
                29 -> { // LinkScopeItem: 1=url, 2=title, 3=description, 4=display_label, 5=provider
                    val url = nonEmpty(extractStringField(nested, 1))
                    val label = nonEmpty(extractStringField(nested, 4))
                        ?: nonEmpty(extractStringField(nested, 2))
                        ?: url?.let { UserPromptCapsuleParser.formatLinkDisplayLabel(it) }
                        ?: "Link"
                    UserInputItem.scope(ContextScopeKind.LINK, label, targetUri = url)
                }
                30 -> { // PluginScopeItem: 1=name, 2=display_name, 3=path, 4=logo
                    val name = nonEmpty(extractStringField(nested, 1))
                    val displayName = nonEmpty(extractStringField(nested, 2))
                    val path = nonEmpty(extractStringField(nested, 3))
                    val label = displayName ?: name ?: path?.let { basenameFromUri(it) } ?: "Plugin"
                    UserInputItem.scope(ContextScopeKind.PLUGIN, label, targetUri = name?.let { "customization://$it" } ?: path)
                }
                else -> null
            }
            if (decoded != null) return decoded
        }
        return null
    }

    private val SIDE_QUESTION_REGEX = Regex("^Side question\\s*\\(conversation\\s+([^)]+)\\)\\s*:\\s*(.*)$", RegexOption.IGNORE_CASE)

    private fun tryDecodeProtoImageData(
        data: ByteArray,
        stepIndex: Int,
        mediaIndex: Int,
        strictSchema: Boolean = true,
    ): StepMediaAttachment? {
        if (data.size < 4) return null
        val cursor = Cursor()
        var base64Data: String? = null
        var mimeType: String? = null
        var caption: String? = null
        var uri: String? = null

        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: return null
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 2 -> {
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    base64Data = nonEmpty(bytes.decodeToString())
                }
                fieldNumber == 2 && wireType == 2 -> {
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    val s = bytes.decodeToString().trim()
                    if (!isValidMediaMimeType(s)) return null
                    mimeType = s
                }
                fieldNumber == 3 && wireType == 2 -> {
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    caption = nonEmpty(bytes.decodeToString())
                }
                fieldNumber == 4 && wireType == 2 -> {
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    uri = nonEmpty(bytes.decodeToString())
                }
                else -> {
                    if (wireType > 5 || fieldNumber <= 0 || (strictSchema && fieldNumber > 32)) return null
                    skipField(wireType, data, cursor)
                }
            }
        }
        val resolvedMime = mimeType
            ?: StepMediaAttachment.inferMimeTypeFromPath(uri)
            ?: StepMediaAttachment.inferMimeTypeFromPath(caption)
            ?: if (!strictSchema && base64Data != null) "image/jpeg" else null
            ?: return null
        if (base64Data == null && uri == null && caption == null) return null
        val label = caption
            ?: uri?.substringBefore('?')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "image-${mediaIndex + 1}"
        return StepMediaAttachment(
            id = "image-$stepIndex-$mediaIndex-$label",
            label = label,
            mimeType = resolvedMime,
            inlineBase64Data = base64Data,
            thumbnailBase64Data = null,
            uri = uri,
        )
    }

    private fun tryDecodeProtoMedia(
        data: ByteArray,
        stepIndex: Int,
        mediaIndex: Int,
        strictSchema: Boolean = true,
    ): StepMediaAttachment? {
        if (data.size < 4) return null
        val cursor = Cursor()
        var mimeType: String? = null
        var inlineBytes: ByteArray? = null
        var uri: String? = null
        var legacyField3Uri: String? = null
        var sourceUri: String? = null
        var description: String? = null
        var displayName: String? = null
        var thumbnailBytes: ByteArray? = null

        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: return null
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 2 -> { // mime_type
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    val s = bytes.decodeToString().trim()
                    if (!isValidMediaMimeType(s)) return null
                    mimeType = s
                }
                fieldNumber == 2 && wireType == 2 -> { // inline_data
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    if (bytes.isNotEmpty()) inlineBytes = bytes
                }
                fieldNumber == 3 && wireType == 2 -> { // upstream Blobref message, or legacy plain URI
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    val candidate = nonEmpty(bytes.decodeToString())
                    if (candidate != null && looksLikeMediaUriString(candidate)) {
                        legacyField3Uri = candidate
                    }
                }
                fieldNumber == 4 && wireType == 2 -> { // description
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    description = nonEmpty(bytes.decodeToString())
                }
                fieldNumber == 5 && wireType == 2 -> { // upstream Media.uri (string), or legacy image thumbnail bytes
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    if (bytes.isNotEmpty()) {
                        if (detectBinaryImageMime(bytes) != null) {
                            if (thumbnailBytes == null) thumbnailBytes = bytes
                        } else {
                            val candidate = nonEmpty(bytes.decodeToString())
                            if (candidate != null && looksLikeMediaUriString(candidate)) {
                                uri = candidate
                            }
                        }
                    }
                }
                fieldNumber == 6 && wireType == 2 -> { // upstream Media.thumbnail (bytes)
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    if (bytes.isNotEmpty()) thumbnailBytes = bytes
                }
                fieldNumber == 9 && wireType == 2 -> { // upstream Media.display_name
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    displayName = nonEmpty(bytes.decodeToString())
                }
                fieldNumber == 25 && wireType == 2 -> { // upstream Media.source_uri
                    val bytes = readLengthDelimited(data, cursor) ?: return null
                    val candidate = nonEmpty(bytes.decodeToString())
                    if (candidate != null && looksLikeMediaUriString(candidate)) {
                        sourceUri = candidate
                    }
                }
                else -> {
                    if (wireType > 5 || fieldNumber <= 0 || (strictSchema && fieldNumber > 40)) return null
                    skipField(wireType, data, cursor)
                }
            }
        }
        val resolvedUri = uri ?: sourceUri ?: legacyField3Uri
        val resolvedMime = mimeType
            ?: if (!strictSchema) {
                inlineBytes?.let(::detectBinaryImageMime)
                    ?: thumbnailBytes?.let(::detectBinaryImageMime)
                    ?: StepMediaAttachment.inferMimeTypeFromPath(resolvedUri)
                    ?: StepMediaAttachment.inferMimeTypeFromPath(displayName)
                    ?: StepMediaAttachment.inferMimeTypeFromPath(description)
            } else {
                null
            }
            ?: return null
        if (inlineBytes == null && thumbnailBytes == null && resolvedUri == null && description == null && displayName == null) return null
        val label = displayName
            ?: description
            ?: resolvedUri?.substringBefore('?')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: if (resolvedMime.startsWith("image/", ignoreCase = true)) "image-${mediaIndex + 1}" else "media-${mediaIndex + 1}"
        return StepMediaAttachment(
            id = "media-$stepIndex-$mediaIndex-$label",
            label = label,
            mimeType = resolvedMime,
            inlineBase64Data = inlineBytes?.let { encodeStandardBase64(it) },
            thumbnailBase64Data = thumbnailBytes?.let { encodeStandardBase64(it) },
            uri = resolvedUri,
        )
    }

    private fun detectBinaryImageMime(bytes: ByteArray): String? {
        if (bytes.size < 4) return null
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return "image/png"
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return "image/jpeg"
        if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38) return "image/gif"
        if (bytes.size >= 12 && b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
            (bytes[8].toInt() and 0xFF) == 0x57 &&
            (bytes[9].toInt() and 0xFF) == 0x45 &&
            (bytes[10].toInt() and 0xFF) == 0x42 &&
            (bytes[11].toInt() and 0xFF) == 0x50
        ) return "image/webp"
        if (b0 == 0x42 && b1 == 0x4D) return "image/bmp"
        return null
    }

    private fun looksLikeMediaUriString(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 2048) return false
        if (trimmed.any { it.code < 32 }) return false
        val lower = trimmed.lowercase()
        return lower.startsWith("file://") ||
            lower.startsWith("https://") ||
            lower.startsWith("http://") ||
            lower.startsWith("data:") ||
            trimmed.startsWith("/") ||
            trimmed.contains("/")
    }

    private fun isValidMediaMimeType(raw: String): Boolean {
        val lower = raw.lowercase()
        val slash = lower.indexOf('/')
        if (slash <= 0 || slash >= lower.length - 1 || lower.length > 64) return false
        val prefix = lower.substring(0, slash)
        if (prefix != "image" && prefix != "audio" && prefix != "video" && prefix != "application") return false
        for (ch in lower) {
            val ok = (ch in 'a'..'z') || (ch in '0'..'9') || ch == '/' || ch == '-' || ch == '.' || ch == '+'
            if (!ok) return false
        }
        return true
    }

    private fun encodeStandardBase64(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0
            sb.append(table[(b0 ushr 2) and 0x3F])
            sb.append(table[((b0 and 0x03) shl 4) or ((b1 ushr 4) and 0x0F)])
            sb.append(if (hasB1) table[((b1 and 0x0F) shl 2) or ((b2 ushr 6) and 0x03)] else '=')
            sb.append(if (hasB2) table[b2 and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun decodeCascadeConfig(data: ByteArray): Pair<CascadeExecutionMode?, String?> {
        val plannerData = extractMessageField(data, 1) ?: return null to null
        var mode: CascadeExecutionMode? = null
        var modelId: String? = null

        extractMessageField(plannerData, 2)?.let { convData ->
            val agenticVal = extractVarintField(convData, 14)
            mode = if (agenticVal != null && agenticVal != 0UL) CascadeExecutionMode.PLANNING else CascadeExecutionMode.FAST
        }
        extractMessageField(plannerData, 15)?.let { reqModelData ->
            val modelInt = extractVarintField(reqModelData, 1)?.toInt()
            modelId = modelInt?.let { modelEnumName(it) } ?: nonEmpty(extractStringField(reqModelData, 2))
        }
        if (modelId == null) {
            extractVarintField(plannerData, 1)?.toInt()?.let { modelId = modelEnumName(it) }
        }
        return mode to modelId
    }

    private fun decodePlannerResponse(data: ByteArray): PlannerResponsePayload? {
        val cursor = Cursor()
        var responseText: String? = null
        var modifiedResponseText: String? = null
        var thinkingText: String? = null
        var durationSeconds: Double? = null

        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 2 ->
                    readLengthDelimited(data, cursor)?.let { nonEmpty(it.decodeToString())?.let { s -> responseText = s } }
                fieldNumber == 3 && wireType == 2 ->
                    readLengthDelimited(data, cursor)?.let { nonEmpty(it.decodeToString())?.let { s -> thinkingText = s } }
                fieldNumber == 8 && wireType == 2 ->
                    readLengthDelimited(data, cursor)?.let { nonEmpty(it.decodeToString())?.let { s -> modifiedResponseText = s } }
                fieldNumber == 11 && wireType == 2 ->
                    readLengthDelimited(data, cursor)?.let { durData ->
                        val secs = (extractVarintField(durData, 1) ?: 0UL).toDouble()
                        val nanos = (extractVarintField(durData, 2) ?: 0UL).toDouble() / 1_000_000_000.0
                        val total = secs + nanos
                        if (total > 0.0) durationSeconds = total
                    }
                else -> skipField(wireType, data, cursor)
            }
        }
        val finalResponse = modifiedResponseText ?: responseText ?: ""
        if (finalResponse.isEmpty() && thinkingText == null) return null
        return PlannerResponsePayload(response = finalResponse, thinking = thinkingText, thinkingDurationSeconds = durationSeconds)
    }

    private fun decodeRunCommand(data: ByteArray, fallbackStepIndex: Int): RunCommandPayload {
        val cmdLine = nonEmpty(extractStringField(data, 23))
            ?: nonEmpty(extractStringField(data, 25))
            ?: nonEmpty(extractStringField(data, 1))
            ?: ""
        val proposed = nonEmpty(extractStringField(data, 25)) ?: cmdLine
        val cwd = nonEmpty(extractStringField(data, 2)) ?: ""
        val cmdId = nonEmpty(extractStringField(data, 13)) ?: "cmd-$fallbackStepIndex"
        val exitCode = extractVarintField(data, 6)?.toInt()
        val stdout = nonEmpty(extractStringField(data, 4, allowAnsiEscape = true))
            ?: nonEmpty(extractStringField(data, 7, allowAnsiEscape = true))
            ?: nonEmpty(extractNestedStringField(data, 21, 1, allowAnsiEscape = true))
            ?: ""
        val stderr = nonEmpty(extractStringField(data, 5, allowAnsiEscape = true))
            ?: nonEmpty(extractStringField(data, 8, allowAnsiEscape = true))
            ?: ""
        val combined = listOf(stdout, stderr).filter { it.isNotEmpty() }.joinToString("\n")
        return RunCommandPayload(
            commandId = cmdId,
            commandLine = cmdLine,
            proposedCommandLine = proposed,
            cwd = cwd,
            exitCode = exitCode,
            outputPreview = combined.take(2000),
        )
    }

    private fun decodeRequestedInteraction(
        data: ByteArray,
        hintStepType: CortexStepType,
    ): RequestedInteraction? {
        val cursor = Cursor()
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (wireType != 2) {
                skipField(wireType, data, cursor)
                continue
            }
            val nested = readLengthDelimited(data, cursor) ?: break
            return when (fieldNumber) {
                2 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.DEPLOY,
                    rawMemberKey = "deploy",
                )
                3 -> {
                    // Upstream `CascadeRunCommandInteractionSpec` is empty `{}`; companion bridge
                    // synthetic fixtures may populate `{1: cwd, 2: proposedCommandLine}`.
                    // NEVER fabricate `"/workspace"` as `proposedCommandLine`.
                    val cmd = nonEmpty(extractStringField(nested, 2)) ?: ""
                    val cwd = nonEmpty(extractStringField(nested, 1)) ?: ""
                    RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(proposedCommandLine = cmd, cwd = cwd),
                        rawMemberKey = "runCommand",
                    )
                }
                4 -> {
                    val url = nonEmpty(extractStringField(nested, 1)) ?: ""
                    val domain = nonEmpty(extractStringField(nested, 2)) ?: url.substringAfter("://", url).substringBefore('/')
                    val isRedirect = (extractVarintField(nested, 3) ?: 0UL) != 0UL
                    RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.OPEN_BROWSER_URL,
                        executeUrl = ExecuteUrlInteractionSpec(url = url, domain = domain, isRedirect = isRedirect),
                        rawMemberKey = "openBrowserUrl",
                        rawSummary = nonEmpty(url),
                    )
                }
                5 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.RUN_EXTENSION_CODE,
                    rawMemberKey = "runExtensionCode",
                    rawSummary = nonEmpty(extractStringField(nested, 1)) ?: nonEmpty(extractStringField(nested, 2)),
                )
                7 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.EXECUTE_BROWSER_JAVASCRIPT,
                    rawMemberKey = "executeBrowserJavascript",
                    rawSummary = nonEmpty(extractStringField(nested, 1)),
                )
                8 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.CAPTURE_BROWSER_SCREENSHOT,
                    rawMemberKey = "captureBrowserScreenshot",
                    rawSummary = nonEmpty(extractStringField(nested, 1)),
                )
                9 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.CLICK_BROWSER_PIXEL,
                    rawMemberKey = "clickBrowserPixel",
                    rawSummary = nonEmpty(extractStringField(nested, 1)),
                )
                10 -> {
                    val url = nonEmpty(extractStringField(nested, 1)) ?: ""
                    val domain = nonEmpty(extractStringField(nested, 2)) ?: url.substringAfter("://", url).substringBefore('/')
                    val isRedirect = (extractVarintField(nested, 3) ?: 0UL) != 0UL
                    RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.EXECUTE_URL,
                        executeUrl = ExecuteUrlInteractionSpec(url = url, domain = domain, isRedirect = isRedirect),
                        rawMemberKey = "executeUrl",
                    )
                }
                13 -> {
                    val url = nonEmpty(extractStringField(nested, 1)) ?: ""
                    RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.BROWSER_ACTION,
                        executeUrl = url.takeIf { it.isNotEmpty() }?.let {
                            ExecuteUrlInteractionSpec(url = it, domain = it.substringAfter("://", it).substringBefore('/'))
                        },
                        rawMemberKey = "browserAction",
                        rawSummary = nonEmpty(url) ?: nonEmpty(extractStringField(nested, 2)),
                    )
                }
                14 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.OPEN_BROWSER_SETUP,
                    rawMemberKey = "openBrowserSetup",
                    rawSummary = nonEmpty(extractStringField(nested, 1)),
                )
                15 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.CONFIRM_BROWSER_SETUP,
                    rawMemberKey = "confirmBrowserSetup",
                    rawSummary = nonEmpty(extractStringField(nested, 1)),
                )
                16 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.SEND_COMMAND_INPUT,
                    rawMemberKey = "sendCommandInput",
                    rawSummary = nonEmpty(extractStringField(nested, 1)) ?: nonEmpty(extractStringField(nested, 2)),
                )
                17 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.READ_URL_CONTENT,
                    rawMemberKey = "readUrlContent",
                    rawSummary = nonEmpty(extractStringField(nested, 1)),
                )
                18 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.MCP,
                    mcpServerName = nonEmpty(extractStringField(nested, 1)) ?: "mcp-server",
                    mcpToolName = nonEmpty(extractStringField(nested, 2)) ?: "invoke_tool",
                    pluginName = nonEmpty(extractStringField(nested, 3)),
                    rawMemberKey = "mcp",
                )
                19 -> {
                    val blockReason = nonEmpty(extractStringField(nested, 3)) ?: when (extractVarintField(nested, 3)?.toInt()) {
                        1 -> "Outside workspace"
                        2 -> "Gitignored path"
                        else -> null
                    }
                    RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.FILE_PERMISSION,
                        filePermission = FilePermissionInteractionSpec(
                            absolutePathUri = extractStringField(nested, 1) ?: "",
                            isDirectory = (extractVarintField(nested, 2) ?: 0UL) != 0UL,
                            blockReason = blockReason,
                        ),
                        rawMemberKey = "filePermission",
                    )
                }
                20 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.ELICITATION,
                    askQuestion = AskQuestionInteractionSpec(
                        question = nonEmpty(extractStringField(nested, 3)) ?: "Input requested",
                        options = emptyList(),
                        isMultiSelect = false,
                    ),
                    mcpServerName = nonEmpty(extractStringField(nested, 1)),
                    rawMemberKey = "elicitation",
                    rawSummary = nonEmpty(extractStringField(nested, 3)),
                )
                21 -> {
                    // Upstream `exa.cortex_pb.PermissionInteractionSpec`:
                    //   1: PermissionResource { 1: action, 2: target }
                    //   2: suggested_persist_pattern
                    //   3: persist_suggestion_type (enum varint: 0/1/2)
                    //   4: reason
                    //   5: action_description
                    //   7: shell_name
                    // Legacy synthetic fixture layout (retained for backward-compat tests):
                    //   1: action (string), 2: pattern (string), 3: reason (string), 4: pluginName (string), 5: persistType (varint)
                    val resourceBytes = extractMessageField(nested, 1)
                    val resAction = resourceBytes?.let { nonEmpty(extractStringField(it, 1)) }
                    val resTarget = resourceBytes?.let { nonEmpty(extractStringField(it, 2)) }
                    val upstreamPersistVarint = extractVarintField(nested, 3)?.toInt()
                    val isUpstreamLayout = (resAction != null || resTarget != null) || upstreamPersistVarint != null
                    val pattern = nonEmpty(extractStringField(nested, 2))
                    val action: String
                    val target: String
                    val persistRaw: Int
                    val reason: String?
                    val plugin: String?
                    val actionDesc: String?
                    val shellName: String?
                    if (isUpstreamLayout) {
                        action = resAction ?: nonEmpty(extractStringField(nested, 1)) ?: "tool"
                        target = resTarget ?: pattern ?: "*"
                        persistRaw = upstreamPersistVarint ?: 1
                        reason = nonEmpty(extractStringField(nested, 4))
                        plugin = null
                        actionDesc = nonEmpty(extractStringField(nested, 5))
                        shellName = nonEmpty(extractStringField(nested, 7))
                    } else {
                        action = nonEmpty(extractStringField(nested, 1)) ?: "read"
                        target = pattern ?: "*"
                        persistRaw = extractVarintField(nested, 5)?.toInt() ?: 1
                        reason = nonEmpty(extractStringField(nested, 3))
                        plugin = nonEmpty(extractStringField(nested, 4))
                        actionDesc = null
                        shellName = null
                    }
                    RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.PERMISSION,
                        permission = PermissionInteractionSpec(
                            action = action,
                            target = target,
                            suggestedPersistPattern = pattern,
                            persistSuggestionType = PersistSuggestionType.fromRaw(persistRaw),
                            reason = reason,
                            pluginName = plugin,
                            actionDescription = actionDesc,
                            shellName = shellName,
                        ),
                        pluginName = plugin,
                        rawMemberKey = "permission",
                        rawSummary = actionDesc ?: reason ?: target,
                    )
                }
                22, 24 -> {
                    // Upstream `AskQuestionInteractionSpec`: field 1 = repeated AskQuestionEntry { 1: question, 2: repeated Option{1:id, 2:text}, 3: is_multi_select }
                    val entryBytes = extractMessageField(nested, 1)
                    val entryQuestion = entryBytes?.let { nonEmpty(extractStringField(it, 1)) }
                    val spec = if (entryBytes != null && entryQuestion != null) {
                        val opts = mutableListOf<String>()
                        val optIdByLabel = linkedMapOf<String, String>()
                        for (optBytes in extractRepeatedMessageField(entryBytes, 2)) {
                            val optId = nonEmpty(extractStringField(optBytes, 1))
                            val optText = nonEmpty(extractStringField(optBytes, 2))
                            val label = optText ?: optId ?: continue
                            opts.add(label)
                            if (optId != null) {
                                optIdByLabel[label] = optId
                            }
                        }
                        AskQuestionInteractionSpec(
                            question = entryQuestion,
                            options = opts,
                            isMultiSelect = (extractVarintField(entryBytes, 3) ?: 0UL) != 0UL,
                            optionIdByLabel = optIdByLabel,
                            questionCount = maxOf(1, extractRepeatedMessageField(nested, 1).size),
                        )
                    } else {
                        AskQuestionInteractionSpec(
                            question = extractStringField(nested, 1) ?: "Clarification needed",
                            options = extractRepeatedStringField(nested, 2),
                            isMultiSelect = (extractVarintField(nested, 3) ?: 0UL) != 0UL,
                        )
                    }
                    RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.ASK_QUESTION,
                        askQuestion = spec,
                        rawMemberKey = "askQuestion",
                    )
                }
                23 -> {
                    val cmd = if (hintStepType == CortexStepType.RUN_COMMAND) nonEmpty(extractStringField(nested, 1)) else null
                    if (cmd != null) {
                        RequestedInteraction(
                            kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                            runCommand = RunCommandInteractionSpec(proposedCommandLine = cmd, cwd = ""),
                            rawMemberKey = "runCommand",
                        )
                    } else {
                        RequestedInteraction(
                            kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
                            rawMemberKey = "approvalInteraction",
                        )
                    }
                }
                25 -> {
                    val url = nonEmpty(extractStringField(nested, 1)) ?: ""
                    val host = url.substringAfter("://", "unknown").substringBefore('/')
                    val lastSeg = url.substringAfterLast('/').ifEmpty { "download.bin" }
                    RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.DOWNLOAD_URL,
                        downloadUrl = DownloadUrlInteractionSpec(
                            url = url,
                            origin = nonEmpty(extractStringField(nested, 2)) ?: host,
                            fileName = nonEmpty(extractStringField(nested, 3)) ?: lastSeg,
                            mimeType = nonEmpty(extractStringField(nested, 4)) ?: "application/octet-stream",
                            destinationFolder = nonEmpty(extractStringField(nested, 5)) ?: "~/Downloads",
                        ),
                        rawMemberKey = "downloadUrl",
                    )
                }
                26 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.BROWSER_UPLOAD,
                    browserUpload = BrowserUploadInteractionSpec(
                        origin = nonEmpty(extractStringField(nested, 1)) ?: "https://app.example.com",
                        fileNames = extractRepeatedStringField(nested, 2),
                    ),
                    rawMemberKey = "browserUpload",
                )
                27 -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.WORKFLOW_SCRIPT,
                    workflowScript = WorkflowScriptInteractionSpec(
                        title = nonEmpty(extractStringField(nested, 1)) ?: "Dynamic Workflow",
                        pythonScript = nonEmpty(extractStringField(nested, 2)) ?: "",
                        phaseNames = extractRepeatedStringField(nested, 3),
                    ),
                    rawMemberKey = "workflowScript",
                )
                else -> RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
                    rawSummary = nonEmpty(extractStringField(nested, 1)) ?: nonEmpty(extractStringField(nested, 2)),
                    rawWireFieldNumber = fieldNumber,
                )
            }
        }
        return null
    }

    private fun nonEmpty(value: String?): String? =
        value?.takeIf { it.trim().isNotEmpty() }

    private fun decodeErrorMessage(data: ByteArray): ErrorMessagePayload {
        val field1 = extractMessageField(data, 1)
        if (field1 != null && field1.isNotEmpty()) {
            val deepField1 = extractOrderedReadableStringsDeep(field1, maxDepth = 3)
            if (deepField1.isNotEmpty()) {
                val primary = deepField1.first()
                val detail = deepField1.drop(1)
                    .filter { it != primary }
                    .joinToString("\n\n")
                    .takeIf { it.isNotBlank() }
                return ErrorMessagePayload(message = primary, detail = detail)
            }
            val direct = nonEmpty(decodeValidatedUtf8String(field1, allowNewlines = true)?.trim())
            if (direct != null && isHumanReadableText(direct)) {
                return ErrorMessagePayload(message = direct)
            }
        }
        val deepTop = extractOrderedReadableStringsDeep(data, maxDepth = 3)
        if (deepTop.isNotEmpty()) {
            val primary = deepTop.first()
            val detail = deepTop.drop(1)
                .filter { it != primary }
                .joinToString("\n\n")
                .takeIf { it.isNotBlank() }
            return ErrorMessagePayload(message = primary, detail = detail)
        }
        val fallback = extractReadableSummaryFromUnknownSubmessage(data).orEmpty()
        return ErrorMessagePayload(message = fallback)
    }

    /**
     * Parses [data] strictly as a protobuf submessage and returns ordered human-readable strings
     * from length-delimited fields (1..12). Returns an empty list if [data] is not valid protobuf wire data.
     */
    private fun extractOrderedReadableStrings(data: ByteArray): List<String> {
        if (data.isEmpty() || data.size > 65_536) return emptyList()
        val cursor = Cursor()
        val found = mutableListOf<Pair<Int, String>>()
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: return emptyList()
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (fieldNumber <= 0 || fieldNumber > 536_870_911) return emptyList()
            when (wireType) {
                0 -> readVarint(data, cursor) ?: return emptyList()
                1 -> {
                    if (cursor.offset + 8 > data.size) return emptyList()
                    cursor.offset += 8
                }
                2 -> {
                    val bytes = readLengthDelimited(data, cursor) ?: return emptyList()
                    if (fieldNumber in 1..12 && bytes.isNotEmpty()) {
                        val candidate = nonEmpty(bytes.decodeToString())
                        if (candidate != null && isHumanReadableText(candidate)) {
                            found.add(fieldNumber to candidate)
                        }
                    }
                }
                5 -> {
                    if (cursor.offset + 4 > data.size) return emptyList()
                    cursor.offset += 4
                }
                else -> return emptyList()
            }
        }
        return found.sortedBy { it.first }.map { it.second }.distinct()
    }

    private fun extractOrderedReadableStringsDeep(data: ByteArray, maxDepth: Int = 3): List<String> {
        if (data.isEmpty() || data.size > 65_536) return emptyList()
        val cursor = Cursor()
        val found = mutableListOf<Pair<Int, String>>()
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: return emptyList()
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (fieldNumber <= 0 || fieldNumber > 536_870_911) return emptyList()
            when (wireType) {
                0 -> readVarint(data, cursor) ?: return emptyList()
                1 -> {
                    if (cursor.offset + 8 > data.size) return emptyList()
                    cursor.offset += 8
                }
                2 -> {
                    val bytes = readLengthDelimited(data, cursor) ?: return emptyList()
                    if (fieldNumber in 1..32 && bytes.isNotEmpty()) {
                        val direct = decodeValidatedUtf8String(bytes, allowNewlines = true)?.trim()
                        if (direct != null && isHumanReadableText(direct)) {
                            found.add(fieldNumber to direct)
                        } else if (maxDepth > 0) {
                            for (nestedStr in extractOrderedReadableStringsDeep(bytes, maxDepth - 1)) {
                                found.add(fieldNumber to nestedStr)
                            }
                        }
                    }
                }
                5 -> {
                    if (cursor.offset + 4 > data.size) return emptyList()
                    cursor.offset += 4
                }
                else -> return emptyList()
            }
        }
        return found.sortedBy { it.first }.map { it.second }.distinct()
    }

    private fun isBrowserOrUrlActionToken(token: String): Boolean {
        val lower = token.trim().lowercase()
        if (lower.isEmpty()) return false
        return lower == "execute_url" ||
            lower == "open_browser_url" ||
            lower == "browser_action" ||
            lower == "execute_browser_javascript" ||
            lower == "capture_browser_screenshot" ||
            lower == "click_browser_pixel" ||
            lower == "open_browser_setup" ||
            lower == "confirm_browser_setup" ||
            lower == "download_url" ||
            lower == "browser_upload" ||
            lower == "read_url_content" ||
            lower == "fetch_url" ||
            lower == "navigate" ||
            lower.startsWith("browser_")
    }

    private fun decodeUpstreamField133ActionStep(nested: ByteArray): Pair<Boolean, String>? {
        val tokens = extractOrderedReadableStringsDeep(nested, maxDepth = 3)
        if (tokens.isEmpty()) return null
        val browserIdx = tokens.indexOfFirst { isBrowserOrUrlActionToken(it) }
        if (browserIdx >= 0) {
            val action = tokens[browserIdx]
            val target = tokens.drop(browserIdx + 1).firstOrNull { !isBrowserOrUrlActionToken(it) }
            val summary = listOfNotNull(action, target).joinToString(" · ").take(240)
            return if (summary.isNotEmpty()) true to summary else null
        }
        val summary = tokens.take(3).joinToString(" · ").take(240)
        return if (summary.isNotEmpty()) false to summary else null
    }

    private sealed interface DecodedGenericTool {
        data class Housekeeping(
            val focus: String? = null,
            val stepPlan: StepPlanPayload? = null,
        ) : DecodedGenericTool
        data class RunCommand(val payload: RunCommandPayload) : DecodedGenericTool
        data class Search(val payload: SearchPayload) : DecodedGenericTool
        data class Generic(val summary: String?) : DecodedGenericTool
    }

    private val KNOWN_GENERIC_TOOL_ARG_KEYS: Set<String> = setOf(
        "steps", "focus", "commandline", "proposedcommandline", "command", "cwd",
        "toolsummary", "tool_summary", "waitmsbeforeasync", "bypasssandbox", "isdaemon",
        "notificationtimeoutseconds", "path", "filepath", "fileuri", "targetfile",
        "startline", "endline", "byteoffset", "overwrite", "append", "target", "replacement",
        "edits", "query", "pattern", "domain", "prompt", "role", "typename", "description",
    )

    private val IGNORED_GENERIC_ARG_KEYS: Set<String> = setOf(
        "waitmsbeforeasync", "bypasssandbox", "isdaemon", "notificationtimeoutseconds",
        "startline", "endline", "byteoffset", "overwrite", "append", "exacttiming",
        "maxiterations", "timercondition", "durationseconds", "model", "workspace",
        "typename", "taskid", "recipient", "conversationids", "action", "toolcallid",
        "callid", "id", "status", "type",
    )

    private fun isProtoArgKey(raw: String): Boolean {
        if (raw.isEmpty() || raw.length > 64) return false
        val first = raw[0]
        if (!first.isLetter() && first != '_') return false
        return raw.all { it.isLetterOrDigit() || it == '_' || it == '.' || it == '-' }
    }

    private fun isTimestampStatusOutput(text: String): Boolean {
        val lower = text.trim().lowercase()
        if (lower.isEmpty()) return false
        return lower.startsWith("created at:") &&
            (lower.contains("completed at:") || lower.endsWith("ok"))
    }

    private data class ParsedProtoMapEntry(
        val key: String,
        val value: String,
        val rawValueBytes: ByteArray?,
    )

    /**
     * Parses a Protobuf map entry (`map<string, string>` or `map<string, google.protobuf.Value>`):
     * strictly contains field 1 (identifier key) and optional field 2 (string / Value / varint / double).
     */
    private fun tryParseProtobufMapEntry(bytes: ByteArray): ParsedProtoMapEntry? {
        if (bytes.size < 3 || bytes.size > 65_536) return null
        val cursor = Cursor()
        var key: String? = null
        var value = ""
        var rawValBytes: ByteArray? = null
        var sawField2 = false
        while (cursor.offset < bytes.size) {
            val tag = readVarint(bytes, cursor) ?: return null
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when {
                fieldNumber == 1 && wireType == 2 -> {
                    val keyBytes = readLengthDelimited(bytes, cursor) ?: return null
                    val k = decodeValidatedUtf8String(keyBytes, allowNewlines = false)?.trim() ?: return null
                    if (!isProtoArgKey(k)) return null
                    key = k
                }
                fieldNumber == 2 && wireType == 2 -> {
                    sawField2 = true
                    val valBytes = readLengthDelimited(bytes, cursor) ?: return null
                    rawValBytes = valBytes
                    val direct = decodeValidatedUtf8String(valBytes, allowNewlines = true)?.trim()
                    value = when {
                        direct != null -> direct
                        else -> {
                            extractStringField(valBytes, 3, allowNewlines = true)?.trim()
                                ?: extractVarintField(valBytes, 4)?.let { if (it != 0UL) "true" else "false" }
                                ?: extractOrderedReadableStringsDeep(valBytes, maxDepth = 2)
                                    .joinToString(" · ")
                                    .take(240)
                        }
                    }
                }
                fieldNumber == 2 && wireType == 0 -> {
                    sawField2 = true
                    val num = readVarint(bytes, cursor) ?: return null
                    value = num.toString()
                }
                fieldNumber == 2 && wireType == 1 -> {
                    sawField2 = true
                    if (cursor.offset + 8 > bytes.size) return null
                    cursor.offset += 8
                }
                else -> return null
            }
        }
        val finalKey = key ?: return null
        if (!sawField2) return null
        return ParsedProtoMapEntry(finalKey, value, rawValBytes)
    }

    private fun decodeStepPlanFromProtobufValue(rawValueBytes: ByteArray?): StepPlanPayload? {
        if (rawValueBytes == null || rawValueBytes.isEmpty()) return null
        // Support `google.protobuf.Value` -> field 6 (`list_value`) -> repeated field 1 (`Value`)
        // -> field 5 (`struct_value`) -> repeated map entries (`title`, `status`), or direct repeated struct items.
        val listBytes = extractMessageField(rawValueBytes, 6) ?: rawValueBytes
        val items = mutableListOf<StepPlanItem>()
        val cursor = Cursor()
        while (cursor.offset < listBytes.size) {
            val tag = readVarint(listBytes, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (wireType == 2 && (fieldNumber == 1 || fieldNumber == 5)) {
                val elemBytes = readLengthDelimited(listBytes, cursor) ?: break
                val structBytes = extractMessageField(elemBytes, 5) ?: elemBytes
                val itemKv = linkedMapOf<String, String>()
                val itemStandalone = mutableListOf<String>()
                collectGenericToolWireData(structBytes, itemKv, linkedMapOf(), itemStandalone, maxDepth = 2)
                val title = nonEmpty(itemKv["title"]) ?: nonEmpty(itemKv["text"]) ?: nonEmpty(itemKv["label"])
                if (title != null) {
                    val status = StepPlanStatus.fromWireValue(itemKv["status"])
                    items.add(StepPlanItem(title = title, status = status))
                }
            } else {
                skipField(wireType, listBytes, cursor)
            }
        }
        return if (items.isEmpty()) null else StepPlanPayload(steps = items)
    }

    private fun collectGenericToolWireData(
        data: ByteArray,
        kvLower: MutableMap<String, String>,
        rawMapValues: MutableMap<String, ByteArray>,
        standalone: MutableList<String>,
        maxDepth: Int = 4,
    ) {
        if (data.isEmpty() || data.size > 65_536) return
        val cursor = Cursor()
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: return
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (fieldNumber <= 0 || fieldNumber > 536_870_911) return
            when (wireType) {
                0 -> readVarint(data, cursor) ?: return
                1 -> {
                    if (cursor.offset + 8 > data.size) return
                    cursor.offset += 8
                }
                2 -> {
                    val bytes = readLengthDelimited(data, cursor) ?: return
                    if (bytes.isEmpty()) continue
                    val entry = tryParseProtobufMapEntry(bytes)
                    if (entry != null) {
                        val lk = entry.key.lowercase()
                        if (lk !in kvLower || kvLower[lk].isNullOrEmpty()) {
                            kvLower[lk] = entry.value
                        }
                        if (lk == "steps" && entry.rawValueBytes != null && lk !in rawMapValues) {
                            rawMapValues[lk] = entry.rawValueBytes
                        }
                        continue
                    }
                    val direct = decodeValidatedUtf8String(bytes, allowNewlines = true)?.trim()
                    if (direct != null && isHumanReadableText(direct)) {
                        if (!isTimestampStatusOutput(direct)) {
                            standalone.add(direct)
                        }
                    } else if (maxDepth > 0) {
                        collectGenericToolWireData(bytes, kvLower, rawMapValues, standalone, maxDepth - 1)
                    }
                }
                5 -> {
                    if (cursor.offset + 4 > data.size) return
                    cursor.offset += 4
                }
                else -> return
            }
        }
    }

    private fun decodeGenericToolSubmessage(
        nested: ByteArray,
        defaultIndex: Int,
        strictForKnownToolKeys: Boolean,
    ): DecodedGenericTool? {
        val kvLower = linkedMapOf<String, String>()
        val rawMapValues = linkedMapOf<String, ByteArray>()
        val standalone = mutableListOf<String>()
        collectGenericToolWireData(nested, kvLower, rawMapValues, standalone, maxDepth = 4)
        val hasKnownToolKey = kvLower.keys.any { it in KNOWN_GENERIC_TOOL_ARG_KEYS }
        val normalizedStandalone = standalone.map { it.removePrefix("default_api:").trim() }.filter { it.isNotEmpty() }
        val explicitToolName = normalizedStandalone.firstOrNull { token ->
            val lt = token.lowercase()
            lt == "update_steps" || lt == "update_focus" ||
                lt == "run_command" || lt == "search_web" || lt == "web_search" ||
                lt == "grep_search" || lt == "find_by_name" ||
                lt == "read_file" || lt == "edit_file" || lt == "write_file"
        }?.lowercase()

        if (strictForKnownToolKeys && !hasKnownToolKey && explicitToolName == null) {
            return null
        }

        val cmdLine = nonEmpty(kvLower["commandline"])
            ?: nonEmpty(kvLower["proposedcommandline"])
            ?: nonEmpty(kvLower["command"])
        val pathVal = nonEmpty(kvLower["path"])
            ?: nonEmpty(kvLower["filepath"])
            ?: nonEmpty(kvLower["fileuri"])
            ?: nonEmpty(kvLower["targetfile"])
        val queryVal = nonEmpty(kvLower["query"]) ?: nonEmpty(kvLower["pattern"])

        // 1. UI-control tools (`update_steps`, `update_focus`) — parsed as structured turn metadata
        // while keeping `EPHEMERAL_MESSAGE` so raw payloads never render as standalone tool cards.
        val stepsVal = kvLower["steps"]?.trim().orEmpty()
        val parsedStepPlan = if (cmdLine == null && pathVal == null && queryVal == null && kvLower.containsKey("steps")) {
            JsonStepAndSummaryDecoder.decodeStepPlanFromJsonString(stepsVal)
                ?: decodeStepPlanFromProtobufValue(rawMapValues["steps"])
        } else {
            null
        }
        val parsedFocus = if (cmdLine == null && pathVal == null && queryVal == null) {
            nonEmpty(kvLower["focus"])
        } else {
            null
        }
        val looksLikeStepsChecklist = kvLower.containsKey("steps") && (
            parsedStepPlan != null ||
                (stepsVal.startsWith("[") && (stepsVal.contains("\"status\"") || stepsVal.contains("\"title\""))) ||
                (stepsVal.contains("in_progress") || stepsVal.contains("pending") || stepsVal.contains("done"))
            )
        val isUiControlTool = explicitToolName == "update_steps" ||
            explicitToolName == "update_focus" ||
            parsedFocus != null ||
            (looksLikeStepsChecklist && cmdLine == null && pathVal == null && queryVal == null)
        if (isUiControlTool) {
            return DecodedGenericTool.Housekeeping(
                focus = parsedFocus,
                stepPlan = parsedStepPlan,
            )
        }

        // 2. Terminal command (`run_command`)
        if (cmdLine != null) {
            val cwd = nonEmpty(kvLower["cwd"]) ?: "~"
            val cmdSummary = nonEmpty(kvLower["toolsummary"]) ?: nonEmpty(kvLower["tool_summary"])
            return DecodedGenericTool.RunCommand(
                RunCommandPayload(
                    commandId = "cmd-$defaultIndex",
                    commandLine = cmdLine,
                    proposedCommandLine = cmdLine,
                    cwd = cwd,
                    summary = cmdSummary,
                )
            )
        }

        // 3. Search (`search_web`, `grep_search`, `find_by_name`)
        if (queryVal != null) {
            val scope = nonEmpty(kvLower["domain"])
                ?: nonEmpty(kvLower["searchpath"])
                ?: nonEmpty(kvLower["searchdirectory"])
                ?: if (explicitToolName == "search_web" || explicitToolName == "web_search" || kvLower.containsKey("domain")) {
                    "web"
                } else {
                    "."
                }
            return DecodedGenericTool.Search(
                SearchPayload(query = queryVal, scopeDirectory = scope, matchCount = 0)
            )
        }

        // 4. Other generic tools: pick the cleanest human-readable summary, skipping technical arg keys
        val preferredSummary = nonEmpty(kvLower["toolsummary"])
            ?: nonEmpty(kvLower["tool_summary"])
            ?: nonEmpty(kvLower["description"])
            ?: nonEmpty(kvLower["summary"])
            ?: nonEmpty(kvLower["title"])
            ?: pathVal?.let { rawPath ->
                val clean = ResolvedEmbedResource.normalizePath(rawPath).trimEnd('/')
                clean.substringAfterLast('/').ifEmpty { clean }
            }
            ?: nonEmpty(kvLower["role"])
            ?: nonEmpty(kvLower["prompt"])
            ?: nonEmpty(kvLower["url"])
            ?: nonEmpty(kvLower["question"])
            ?: nonEmpty(kvLower["message"])
            ?: nonEmpty(kvLower["reason"])
            ?: kvLower.entries.firstNotNullOfOrNull { (k, v) ->
                if (k in IGNORED_GENERIC_ARG_KEYS) return@firstNotNullOfOrNull null
                val cleanV = nonEmpty(v) ?: return@firstNotNullOfOrNull null
                val lv = cleanV.lowercase()
                if (lv == "true" || lv == "false" || cleanV.all { it.isDigit() } || isTimestampStatusOutput(cleanV)) {
                    null
                } else {
                    cleanV
                }
            }
            ?: normalizedStandalone.firstOrNull { token ->
                val lt = token.lowercase()
                lt !in IGNORED_GENERIC_ARG_KEYS &&
                    lt != "true" && lt != "false" &&
                    !token.all { it.isDigit() } &&
                    !isTimestampStatusOutput(token)
            }
            ?: if (kvLower.containsKey("waitmsbeforeasync") || kvLower.containsKey("bypasssandbox") || kvLower.containsKey("isdaemon")) {
                "Ran command"
            } else {
                null
            }

        return DecodedGenericTool.Generic(preferredSummary?.take(240))
    }

    private fun extractReadableSummaryFromUnknownSubmessage(data: ByteArray, depth: Int = 3): String? {
        if (data.isEmpty() || data.size > 65_536) return null
        val deepTokens = extractOrderedReadableStringsDeep(data, maxDepth = depth)
        if (deepTokens.isNotEmpty()) {
            val summary = deepTokens.take(3).joinToString(" · ").take(240)
            if (summary.isNotEmpty()) return summary
        }
        for (field in 1..8) {
            val bytes = extractMessageField(data, field) ?: continue
            val candidate = nonEmpty(decodeValidatedUtf8String(bytes, allowNewlines = true))
            if (candidate != null && isHumanReadableText(candidate)) {
                return candidate.take(240)
            }
            if (depth > 0) {
                extractReadableSummaryFromUnknownSubmessage(bytes, depth - 1)?.let { return it }
            }
        }
        val direct = nonEmpty(decodeValidatedUtf8String(data, allowNewlines = true))
        if (direct != null && isHumanReadableText(direct)) {
            return direct.take(240)
        }
        return null
    }

    private fun looksLikeEmbeddedProtobufSubmessage(bytes: ByteArray): Boolean {
        if (bytes.size < 3 || bytes[0] != 0x0A.toByte()) return false
        val cursor = Cursor()
        var wireType2Count = 0
        while (cursor.offset < bytes.size) {
            val tag = readVarint(bytes, cursor) ?: return false
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (fieldNumber !in 1..32) return false
            when (wireType) {
                0 -> readVarint(bytes, cursor) ?: return false
                2 -> {
                    val len = readVarint(bytes, cursor)?.toInt() ?: return false
                    if (len < 1 || cursor.offset + len > bytes.size) return false
                    cursor.offset += len
                    wireType2Count += 1
                }
                else -> return false
            }
        }
        return cursor.offset == bytes.size && wireType2Count >= 1
    }

    private fun decodeValidatedUtf8String(
        bytes: ByteArray,
        allowNewlines: Boolean = true,
        allowAnsiEscape: Boolean = false,
    ): String? {
        if (bytes.isEmpty()) return null
        val decoded = try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: Throwable) {
            return null
        }
        for (ch in decoded) {
            val code = ch.code
            if (code == 0x7F || code == 0xFFFD) return null
            if (code < 0x20) {
                val allowed = code == 0x09 ||
                    (allowNewlines && (code == 0x0A || code == 0x0D)) ||
                    (allowAnsiEscape && code == 0x1B)
                if (!allowed) return null
            }
        }
        if (allowNewlines && !allowAnsiEscape && looksLikeEmbeddedProtobufSubmessage(bytes)) {
            return null
        }
        return decoded
    }

    private fun isHumanReadableText(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 2) return false
        for (ch in trimmed) {
            val code = ch.code
            if (code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t') return false
            if (code == 0x7F || code == 0xFFFD) return false
        }
        return true
    }

    private fun decodeCodeActionSubmessage(
        nested: ByteArray,
        allowEmptyUri: Boolean,
    ): CodeActionPayload? {
        val directUri = nonEmpty(extractStringField(nested, 1, allowNewlines = false))
            ?.takeIf(::looksLikeCodeActionFilePath)
            ?: nonEmpty(extractNestedStringField(nested, 1, 1, allowNewlines = false))
                ?.takeIf(::looksLikeCodeActionFilePath)
        val uri = directUri ?: extractDeepFileUriFromSubmessage(nested, maxDepth = 5)
        if (uri == null && !allowEmptyUri) return null

        val desc = listOf(
            extractStringField(nested, 4, allowNewlines = false),
            extractStringField(nested, 2, allowNewlines = false),
        ).firstNotNullOfOrNull { cand ->
            nonEmpty(cand)?.trim()?.takeIf {
                isHumanReadableText(it) &&
                    !looksLikeCodeActionFilePath(it) &&
                    !it.contains("@@ -")
            }
        } ?: ""

        val resolvedUri = uri?.trim().orEmpty()
        val lowerUri = resolvedUri.lowercase()
        val isArtifact = resolvedUri.isNotEmpty() &&
            (lowerUri.endsWith(".url.json") || lowerUri.contains("/.gemini/") || lowerUri.contains("/brain/"))

        val diffLines = extractUnifiedDiffLinesFromSubmessage(nested, maxDepth = 4)
        val additions = diffLines.count { it.startsWith("+") && !it.startsWith("+++") }
        val deletions = diffLines.count { it.startsWith("-") && !it.startsWith("---") }

        var capturedContent: String? = null
        if (resolvedUri.isNotEmpty() && (ResolvedEmbedResource.isEmbeddableTextArtifactPath(resolvedUri) || isArtifact)) {
            val candidates = listOf(
                extractStringField(nested, 2),
                extractStringField(nested, 3),
                extractNestedStringField(nested, 1, 2),
                extractNestedStringField(nested, 1, 3),
                extractNestedStringField(nested, 2, 2),
            )
            for (cand in candidates) {
                if (cand != null && cand.encodeToByteArray().size <= 524_288 && looksLikeArtifactDocument(cand, resolvedUri)) {
                    capturedContent = cand
                    break
                }
            }
            if (capturedContent == null && diffLines.isNotEmpty()) {
                val hasRemoved = diffLines.any { it.startsWith("-") && !it.startsWith("---") }
                if (!hasRemoved) {
                    val addedOnly = diffLines
                        .filter { it.startsWith("+") && !it.startsWith("+++") }
                        .map { it.drop(1) }
                    if (addedOnly.isNotEmpty()) {
                        val joined = addedOnly.joinToString("\n")
                        if (joined.encodeToByteArray().size <= 524_288 && looksLikeArtifactDocument(joined, resolvedUri)) {
                            capturedContent = joined
                        }
                    }
                }
            }
            if (capturedContent == null && lowerUri.endsWith(".url.json")) {
                capturedContent = extractDeepUrlArtifactJson(nested, resolvedUri, maxDepth = 4)
            }
        }

        return CodeActionPayload(
            targetFileUri = resolvedUri,
            description = desc,
            additions = additions,
            deletions = deletions,
            isArtifactFile = isArtifact,
            diffPreviewLines = diffLines,
            fileContent = capturedContent,
        )
    }

    private fun extractDeepUrlArtifactJson(
        data: ByteArray,
        artifactPath: String,
        maxDepth: Int,
    ): String? {
        fun walk(bytes: ByteArray, depth: Int): String? {
            if (bytes.isEmpty() || bytes.size > 262_144 || depth < 0) return null
            val cursor = Cursor()
            var visited = 0
            while (cursor.offset < bytes.size && visited < 64) {
                visited += 1
                val tag = readVarint(bytes, cursor) ?: break
                val fieldNumber = (tag shr 3).toInt()
                val wireType = (tag and 0x07UL).toInt()
                if (fieldNumber <= 0 || fieldNumber > 536_870_911) break
                if (wireType == 2) {
                    val slice = readLengthDelimited(bytes, cursor) ?: break
                    if (slice.size in 16..65_536) {
                        val str = decodeValidatedUtf8String(slice, allowNewlines = true)
                        val trimmed = str?.trim().orEmpty()
                        if (trimmed.startsWith("{") &&
                            dev.antigravity.shared.model.UrlArtifactBookmark.parse(trimmed, artifactPath) != null
                        ) {
                            return trimmed
                        }
                    }
                    if (depth > 0 && slice.size >= 4) {
                        val nestedHit = walk(slice, depth - 1)
                        if (nestedHit != null) return nestedHit
                    }
                } else {
                    skipField(wireType, bytes, cursor)
                }
            }
            return null
        }
        return walk(data, maxDepth)
    }

    private fun looksLikeCodeActionFilePath(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > 1024) return false
        if (CodeActionPayload.isPlaceholderUri(trimmed)) return false
        if (trimmed.contains('\n') || trimmed.contains('\r')) return false
        val lower = trimmed.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("data:")) return false
        if (lower.startsWith("file://")) return trimmed.length > 8
        if (trimmed.startsWith("@@") || trimmed.startsWith("{") || trimmed.startsWith("<")) return false
        if (!trimmed.contains('/')) return false
        val lastSeg = trimmed.substringAfterLast('/')
        if (lastSeg.isEmpty() || lastSeg.startsWith("-") || (lastSeg.contains(' ') && !lastSeg.contains('.'))) return false
        if (trimmed.startsWith("/")) {
            return !trimmed.contains("  ") && (lastSeg.contains('.') || trimmed.count { it == '/' } >= 2)
        }
        return lastSeg.contains('.') && !trimmed.contains(": ") && !trimmed.contains("  ")
    }

    private fun extractDeepFileUriFromSubmessage(data: ByteArray, maxDepth: Int = 5): String? {
        var fallbackPath: String? = null

        fun walk(bytes: ByteArray, depth: Int): String? {
            if (bytes.isEmpty() || bytes.size > 262_144 || depth < 0) return null
            val cursor = Cursor()
            var visited = 0
            while (cursor.offset < bytes.size && visited < 64) {
                visited += 1
                val tag = readVarint(bytes, cursor) ?: break
                val fieldNumber = (tag shr 3).toInt()
                val wireType = (tag and 0x07UL).toInt()
                if (fieldNumber <= 0 || fieldNumber > 536_870_911) break
                if (wireType == 2) {
                    val slice = readLengthDelimited(bytes, cursor) ?: break
                    if (slice.isEmpty()) continue
                    if (slice.size <= 1024) {
                        val candidate = decodeValidatedUtf8String(slice, allowNewlines = false)
                        if (candidate != null && looksLikeCodeActionFilePath(candidate)) {
                            val trimmed = candidate.trim()
                            if (trimmed.startsWith("file://", ignoreCase = true)) {
                                return trimmed
                            }
                            if (fallbackPath == null) {
                                fallbackPath = trimmed
                            }
                            continue
                        }
                    }
                    if (depth > 0 && slice.size <= 262_144) {
                        val nestedHit = walk(slice, depth - 1)
                        if (nestedHit != null) return nestedHit
                    }
                } else {
                    skipField(wireType, bytes, cursor)
                }
            }
            return null
        }

        return walk(data, maxDepth) ?: fallbackPath
    }

    private fun extractUnifiedDiffLinesFromSubmessage(data: ByteArray, maxDepth: Int = 4): List<String> {
        fun walk(bytes: ByteArray, depth: Int): List<String>? {
            if (bytes.isEmpty() || bytes.size > 262_144 || depth < 0) return null
            val cursor = Cursor()
            var visited = 0
            while (cursor.offset < bytes.size && visited < 64) {
                visited += 1
                val tag = readVarint(bytes, cursor) ?: break
                val fieldNumber = (tag shr 3).toInt()
                val wireType = (tag and 0x07UL).toInt()
                if (fieldNumber <= 0 || fieldNumber > 536_870_911) break
                if (wireType == 2) {
                    val slice = readLengthDelimited(bytes, cursor) ?: break
                    if (slice.isEmpty() || slice.size > 262_144) continue
                    val text = decodeValidatedUtf8String(slice, allowNewlines = true)
                    if (text != null && text.contains('\n') &&
                        (text.contains("@@ -") || (text.startsWith("--- ") && text.contains("\n+++ ")))
                    ) {
                        val lines = text.replace("\r\n", "\n").split('\n').take(1200)
                        if (lines.any { it.startsWith("+") && !it.startsWith("+++") } ||
                            lines.any { it.startsWith("-") && !it.startsWith("---") }
                        ) {
                            return lines
                        }
                    }
                    if (depth > 0) {
                        val nested = walk(slice, depth - 1)
                        if (nested != null) return nested
                    }
                } else {
                    skipField(wireType, bytes, cursor)
                }
            }
            return null
        }
        return walk(data, maxDepth) ?: emptyList()
    }

    private fun looksLikeArtifactDocument(content: String, uri: String): Boolean {
        val trimmed = content.trim()
        if (trimmed.length < 16) return false
        val lowerUri = ResolvedEmbedResource.normalizePath(uri).lowercase()
        val lowerBody = trimmed.lowercase()
        if (lowerUri.endsWith(".html") || lowerUri.endsWith(".htm")) {
            return lowerBody.contains("<html") || lowerBody.contains("<!doctype") ||
                lowerBody.contains("<div") || lowerBody.contains("<svg") ||
                lowerBody.contains("<style") || lowerBody.contains("<script")
        }
        if (lowerUri.endsWith(".svg")) return lowerBody.contains("<svg")
        if (lowerUri.endsWith(".json")) return trimmed.startsWith("{") || trimmed.startsWith("[")
        return trimmed.contains("\n") || trimmed.length >= 48
    }

    private fun readLengthDelimited(data: ByteArray, cursor: Cursor): ByteArray? {
        val length = readVarint(data, cursor)?.toInt() ?: return null
        if (length < 0 || cursor.offset + length > data.size) return null
        val slice = data.copyOfRange(cursor.offset, cursor.offset + length)
        cursor.offset += length
        return slice
    }

    private fun extractMessageField(data: ByteArray, targetField: Int): ByteArray? {
        val cursor = Cursor()
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (fieldNumber == targetField && wireType == 2) {
                return readLengthDelimited(data, cursor)
            }
            skipField(wireType, data, cursor)
        }
        return null
    }

    private fun extractRepeatedMessageField(data: ByteArray, targetField: Int): List<ByteArray> {
        val cursor = Cursor()
        val out = mutableListOf<ByteArray>()
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (fieldNumber == targetField && wireType == 2) {
                readLengthDelimited(data, cursor)?.let { out.add(it) }
            } else {
                skipField(wireType, data, cursor)
            }
        }
        return out
    }

    private fun extractVarintField(data: ByteArray, targetField: Int): ULong? {
        val cursor = Cursor()
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (fieldNumber == targetField && wireType == 0) {
                return readVarint(data, cursor)
            }
            skipField(wireType, data, cursor)
        }
        return null
    }

    private fun extractTimestampEpochMs(data: ByteArray, targetField: Int): Long? {
        val tsData = extractMessageField(data, targetField) ?: return null
        return timestampMillis(tsData)
    }

    private fun timestampMillis(tsData: ByteArray): Long? {
        val secs = extractVarintField(tsData, 1)?.toLong() ?: return null
        if (secs <= 946_684_800L) return null
        val nanos = extractVarintField(tsData, 2)?.toLong() ?: 0L
        return secs * 1000L + nanos / 1_000_000L
    }

    private fun extractNestedStringField(
        data: ByteArray,
        outerField: Int,
        innerField: Int,
        allowNewlines: Boolean = true,
        allowAnsiEscape: Boolean = false,
    ): String? =
        extractMessageField(data, outerField)?.let {
            extractStringField(it, innerField, allowNewlines = allowNewlines, allowAnsiEscape = allowAnsiEscape)
        }

    private fun extractSingleLineStringField(data: ByteArray, targetField: Int): String? =
        nonEmpty(extractStringField(data, targetField, allowNewlines = false))

    private fun extractStringField(
        data: ByteArray,
        targetField: Int,
        allowNewlines: Boolean = true,
        allowAnsiEscape: Boolean = false,
    ): String? {
        val cursor = Cursor()
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (fieldNumber == targetField && wireType == 2) {
                val bytes = readLengthDelimited(data, cursor) ?: return null
                return decodeValidatedUtf8String(bytes, allowNewlines = allowNewlines, allowAnsiEscape = allowAnsiEscape)
            }
            skipField(wireType, data, cursor)
        }
        return null
    }

    private fun extractRepeatedStringField(
        data: ByteArray,
        targetField: Int,
        allowNewlines: Boolean = true,
    ): List<String> {
        val cursor = Cursor()
        val results = mutableListOf<String>()
        while (cursor.offset < data.size) {
            val tag = readVarint(data, cursor) ?: break
            val fieldNumber = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            if (fieldNumber == targetField && wireType == 2) {
                val bytes = readLengthDelimited(data, cursor)
                val str = bytes?.let { decodeValidatedUtf8String(it, allowNewlines = allowNewlines) }
                if (!str.isNullOrEmpty()) results.add(str)
            } else {
                skipField(wireType, data, cursor)
            }
        }
        return results
    }

    private fun skipField(wireType: Int, data: ByteArray, cursor: Cursor) {
        when (wireType) {
            0 -> readVarint(data, cursor)
            1 -> cursor.offset = minOf(data.size, cursor.offset + 8)
            2 -> {
                val len = readVarint(data, cursor)?.toInt() ?: (data.size - cursor.offset)
                cursor.offset = minOf(data.size, cursor.offset + max(0, len))
            }
            5 -> cursor.offset = minOf(data.size, cursor.offset + 4)
            else -> cursor.offset = data.size
        }
    }
}
