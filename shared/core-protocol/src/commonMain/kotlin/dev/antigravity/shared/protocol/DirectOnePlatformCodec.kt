package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationRunRecord
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeUserInteractionPayload
import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.CloudTriggerOption
import dev.antigravity.shared.model.CloudTriggerRenewCredentialsResult
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CustomizationsCatalog
import dev.antigravity.shared.model.ForkConversationResult
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.PluginCatalogItem
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.SkillSummary
import dev.antigravity.shared.model.SwarmBoardPost
import dev.antigravity.shared.model.SwarmMemberItem
import dev.antigravity.shared.model.ThinkingEffortLevel
import kotlin.math.max

/**
 * Binary Protobuf encoder/decoder & streaming frame parser for direct 1-hop Google OnePlatform
 * `https://aicode.clients6.google.com/$rpc/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/<Method>`
 * RPCs, matching Chrome Remote Control's `RemoteAgents` (`Mc2QKe`) wire format.
 *
 * Covers:
 * - Cloud conversations & projects: `ListConversations`, `ListProjects`, `CreateProject`,
 *   `ListAvailableResources`, `UpsertConversationConfig`, `DeleteConversation`
 * - Cloud automations (Remote Triggers): `ListTriggers`, `CreateTrigger`, `UpdateTrigger`,
 *   `RunTrigger`, `DeleteTrigger`
 * - Cloud messaging, interactions & streaming: `EnsureEnvironment`, `StartCascade`,
 *   `SendUserCascadeMessage`, `HandleCascadeUserInteraction`, `CancelCascade`,
 *   `StreamAgentStateUpdates` + incremental `PbStreamParser`
 */
public object DirectOnePlatformCodec {

    public const val CLOUD_TRIGGER_ID_PREFIX: String = "cloud:"
    public const val CLOUD_TRIGGER_ORIGIN_UUID: String = "cloud:aicode"
    public const val STANDALONE_PROJECT_ID: String = "outside-of-project"

    public fun isCloudTriggerAutomationId(automationId: String, originInstanceUuid: String? = null): Boolean =
        originInstanceUuid == CLOUD_TRIGGER_ORIGIN_UUID || automationId.startsWith(CLOUD_TRIGGER_ID_PREFIX)

    public fun stripCloudTriggerPrefix(automationId: String): String =
        if (automationId.startsWith(CLOUD_TRIGGER_ID_PREFIX)) {
            automationId.removePrefix(CLOUD_TRIGGER_ID_PREFIX)
        } else {
            automationId
        }

    // MARK: - Protobuf Wire Builder Primitives

    internal class ProtoWriter {
        private val chunks = ArrayList<ByteArray>(16)
        private var totalSize = 0

        fun writeTag(fieldNumber: Int, wireType: Int) {
            val raw = ((fieldNumber.toULong() shl 3) or (wireType.toULong() and 0x07UL))
            append(ProtobufStepCodec.encodeVarint(raw))
        }

        fun writeVarintField(fieldNumber: Int, value: ULong, writeIfZero: Boolean = false) {
            if (value == 0UL && !writeIfZero) return
            writeTag(fieldNumber, 0)
            append(ProtobufStepCodec.encodeVarint(value))
        }

        fun writeInt32Field(fieldNumber: Int, value: Int, writeIfZero: Boolean = false) {
            if (value == 0 && !writeIfZero) return
            writeTag(fieldNumber, 0)
            append(ProtobufStepCodec.encodeVarint(value.toLong().toULong()))
        }

        fun writeInt64Field(fieldNumber: Int, value: Long, writeIfZero: Boolean = false) {
            if (value == 0L && !writeIfZero) return
            writeTag(fieldNumber, 0)
            append(ProtobufStepCodec.encodeVarint(value.toULong()))
        }

        fun writeBoolField(fieldNumber: Int, value: Boolean, writeIfFalse: Boolean = false) {
            if (!value && !writeIfFalse) return
            writeTag(fieldNumber, 0)
            append(byteArrayOf(if (value) 1 else 0))
        }

        fun writeStringField(fieldNumber: Int, value: String?, writeIfEmpty: Boolean = false) {
            val s = value ?: return
            if (s.isEmpty() && !writeIfEmpty) return
            val bytes = s.encodeToByteArray()
            writeTag(fieldNumber, 2)
            append(ProtobufStepCodec.encodeVarint(bytes.size.toULong()))
            append(bytes)
        }

        fun writeBytesField(fieldNumber: Int, value: ByteArray?, writeIfEmpty: Boolean = false) {
            val bytes = value ?: return
            if (bytes.isEmpty() && !writeIfEmpty) return
            writeTag(fieldNumber, 2)
            append(ProtobufStepCodec.encodeVarint(bytes.size.toULong()))
            append(bytes)
        }

        fun writeMessageField(fieldNumber: Int, payload: ByteArray, writeIfEmpty: Boolean = false) {
            if (payload.isEmpty() && !writeIfEmpty) return
            writeTag(fieldNumber, 2)
            append(ProtobufStepCodec.encodeVarint(payload.size.toULong()))
            append(payload)
        }

        fun writeTimestampField(fieldNumber: Int, epochMs: Long) {
            if (epochMs <= 0L) return
            val secs = epochMs / 1000L
            val nanos = ((epochMs % 1000L) * 1_000_000L).toInt()
            val sub = ProtoWriter().apply {
                writeInt64Field(1, secs)
                writeInt32Field(2, nanos)
            }.toByteArray()
            writeMessageField(fieldNumber, sub)
        }

        private fun append(bytes: ByteArray) {
            if (bytes.isEmpty()) return
            chunks.add(bytes)
            totalSize += bytes.size
        }

        fun toByteArray(): ByteArray {
            if (totalSize == 0) return ByteArray(0)
            val out = ByteArray(totalSize)
            var pos = 0
            for (c in chunks) {
                c.copyInto(out, pos)
                pos += c.size
            }
            return out
        }
    }

    private class Reader(private val data: ByteArray) {
        private val offsetRef = IntArray(1)

        val hasRemaining: Boolean get() = offsetRef[0] < data.size

        fun readTag(): Pair<Int, Int>? {
            val raw = ProtobufStepCodec.readVarint(data, offsetRef) ?: return null
            return (raw shr 3).toInt() to (raw and 0x07UL).toInt()
        }

        fun readVarint(): ULong? = ProtobufStepCodec.readVarint(data, offsetRef)

        fun readLengthDelimited(): ByteArray? {
            val len = readVarint()?.toInt() ?: return null
            if (len < 0 || offsetRef[0] + len > data.size) {
                offsetRef[0] = data.size
                return null
            }
            val slice = data.copyOfRange(offsetRef[0], offsetRef[0] + len)
            offsetRef[0] += len
            return slice
        }

        fun readString(): String? = readLengthDelimited()?.decodeToString()

        fun readFloat(): Float? {
            if (offsetRef[0] + 4 > data.size) {
                offsetRef[0] = data.size
                return null
            }
            val i = offsetRef[0]
            val bits = (data[i].toInt() and 0xFF) or
                ((data[i + 1].toInt() and 0xFF) shl 8) or
                ((data[i + 2].toInt() and 0xFF) shl 16) or
                ((data[i + 3].toInt() and 0xFF) shl 24)
            offsetRef[0] += 4
            return Float.fromBits(bits)
        }

        fun skipField(wireType: Int) {
            when (wireType) {
                0 -> readVarint()
                1 -> offsetRef[0] = minOf(data.size, offsetRef[0] + 8)
                2 -> {
                    val len = readVarint()?.toInt() ?: (data.size - offsetRef[0])
                    offsetRef[0] = minOf(data.size, offsetRef[0] + max(0, len))
                }
                5 -> offsetRef[0] = minOf(data.size, offsetRef[0] + 4)
                else -> offsetRef[0] = data.size
            }
        }
    }

    private fun decodeTimestampEpochMs(data: ByteArray): Long? {
        val r = Reader(data)
        var secs: Long? = null
        var nanos = 0L
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 0 -> secs = r.readVarint()?.toLong()
                field == 2 && wire == 0 -> nanos = r.readVarint()?.toLong() ?: 0L
                else -> r.skipField(wire)
            }
        }
        val s = secs ?: return null
        if (s <= 946_684_800L) return null
        return s * 1000L + nanos / 1_000_000L
    }

    // MARK: - Enum Wire Mappers

    public fun permissionPresetEnumNumber(preset: AgentPermissionPreset?): Int = when (preset) {
        AgentPermissionPreset.DEFAULT_POLICY -> 1
        AgentPermissionPreset.REQUEST_REVIEW -> 2
        AgentPermissionPreset.TURBO -> 3
        AgentPermissionPreset.AUTO -> 6
        AgentPermissionPreset.INHERIT_GLOBAL, null -> 0
    }

    public fun permissionScopeEnumNumber(scope: String): Int {
        val upper = scope.uppercase()
        return when {
            upper.contains("UNSPECIFIED") -> 0
            upper.contains("ONCE") -> 1
            upper.contains("CONVERSATION") || upper.contains("TURN") -> 2
            upper.contains("WORKSPACE") -> 3
            upper.contains("GLOBAL") || upper.contains("ALWAYS") -> 4
            upper.contains("PROJECT") -> 5
            else -> 1
        }
    }

    // MARK: - 1. Cloud Conversations (`ListConversations`)

    private const val CORTEX_TRAJECTORY_SOURCE_SUBAGENT: Int = 16
    private const val CORTEX_TRAJECTORY_TYPE_SIDE_QUESTION: Int = 22
    private const val CORTEX_TRAJECTORY_TYPE_COMMIT_MESSAGE_GENERATION: Int = 23

    public data class DirectCloudConversationsPage(
        public val summaries: List<CascadeSummary>,
        public val nextPageToken: String,
    )

    private sealed class DecodedCloudConversationEntry {
        data class Visible(val summary: CascadeSummary) : DecodedCloudConversationEntry()
        data class ActiveHiddenChild(val parentIds: List<String>) : DecodedCloudConversationEntry()
    }

    public fun encodeListConversationsRequest(
        pageSize: Int = 100,
        pageToken: String? = null,
        projectId: String? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, pageToken)
        writeInt32Field(2, pageSize)
        writeStringField(4, projectId)
    }.toByteArray()

    public fun decodeListConversationsResponse(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace> = emptyMap(),
    ): DirectCloudConversationsPage {
        val r = Reader(data)
        val summaries = mutableListOf<CascadeSummary>()
        val activeSubagentParentIds = linkedSetOf<String>()
        var nextPageToken = ""
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    when (val decoded = decodeConversationSummaryEntry(sub, cloudProjectsById)) {
                        is DecodedCloudConversationEntry.Visible -> summaries.add(decoded.summary)
                        is DecodedCloudConversationEntry.ActiveHiddenChild -> activeSubagentParentIds.addAll(decoded.parentIds)
                        null -> Unit
                    }
                }
                field == 2 && wire == 2 -> {
                    nextPageToken = r.readString().orEmpty()
                }
                else -> r.skipField(wire)
            }
        }
        val finalSummaries = if (activeSubagentParentIds.isEmpty()) {
            summaries
        } else {
            summaries.map { summary ->
                val hasActiveChild = activeSubagentParentIds.any { parentKey ->
                    parentKey == summary.cascadeId ||
                        AntigravityCloudDetector.matchesCascadeIdentifier(parentKey, summary.cascadeId)
                }
                if (!hasActiveChild || summary.hasRunningSubagents) {
                    summary
                } else {
                    val nextUnread = if (summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED) {
                        summary.isUnread
                    } else {
                        false
                    }
                    summary.copy(
                        hasRunningSubagents = true,
                        isUnread = nextUnread,
                        hasAuthoritativeActivityState = true,
                        statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                            status = summary.status,
                            stepCount = summary.stepCount,
                            isUnread = nextUnread,
                            isBackgroundWorking = false,
                            backgroundTaskCount = summary.backgroundTaskCount,
                            hasRunningSubagents = true,
                        ),
                    )
                }
            }
        }
        return DirectCloudConversationsPage(
            summaries = finalSummaries,
            nextPageToken = nextPageToken,
        )
    }

    private fun decodeConversationSummaryEntry(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace>,
    ): DecodedCloudConversationEntry? {
        val r = Reader(data)
        var summaryText = ""
        var stepCount = 0
        var lastModifiedMs: Long? = null
        var createdMs: Long? = null
        var trajectoryId = ""
        var rawRunStatus = 0
        var hasWaitingSteps = false
        var primaryWorkspaceUri = ""
        var branchName: String? = null
        var annotTitle: String? = null
        var isArchived = false
        var isPinned = false
        var markedAsUnread = false
        var lastUserViewTimeMs: Long? = null
        val annotTags = mutableListOf<String>()
        var annotProjectId: String? = null
        var metaProjectId: String? = null
        var parentConversationId: String? = null
        var rootConversationId: String? = null
        var toolSourceConversationId: String? = null
        var hasSubagentSpec = false
        var hideFromConversationList = false
        var isBattleModeFork = false
        var isNonInteractive = false
        var rawHasActiveChildren = false
        var trajectorySource = 0
        var rawNotFullyIdle = false
        var trajectoryType = 0
        var killed = false
        var rawHasActivity = false
        var rawBackgroundTaskCount = 0
        var rawHasRunningSubagents = false
        var offlineRemoteControlCache = false
        var lastUserInputStepIndex = 0

        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> summaryText = r.readString().orEmpty().trim()
                field == 2 && wire == 0 -> stepCount = r.readVarint()?.toInt() ?: 0
                field == 3 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    lastModifiedMs = decodeTimestampEpochMs(sub)
                }
                field == 4 && wire == 2 -> trajectoryId = r.readString().orEmpty().trim()
                field == 5 && wire == 0 -> rawRunStatus = r.readVarint()?.toInt() ?: 0
                field == 7 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    createdMs = decodeTimestampEpochMs(sub)
                }
                field == 8 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    if (sub.isNotEmpty()) hasWaitingSteps = true
                }
                field == 9 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    val (wsUri, wsBranch) = decodeWorkspaceProto(sub)
                    if (primaryWorkspaceUri.isEmpty() && wsUri.isNotEmpty()) {
                        primaryWorkspaceUri = wsUri
                    }
                    if (branchName == null && !wsBranch.isNullOrEmpty()) {
                        branchName = wsBranch
                    }
                }
                field == 15 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    val ar = Reader(sub)
                    while (ar.hasRemaining) {
                        val (af, aw) = ar.readTag() ?: break
                        when {
                            af == 1 && aw == 2 -> {
                                val t = ar.readString()?.trim()
                                if (!t.isNullOrEmpty()) annotTitle = t
                            }
                            af == 3 && aw == 2 -> {
                                val tag = ar.readString()?.trim()
                                if (!tag.isNullOrEmpty()) annotTags.add(tag)
                            }
                            af == 4 && aw == 0 -> isArchived = (ar.readVarint() ?: 0UL) != 0UL
                            af == 7 && aw == 2 -> {
                                val ts = ar.readLengthDelimited() ?: break
                                lastUserViewTimeMs = decodeTimestampEpochMs(ts)
                            }
                            af == 8 && aw == 0 -> markedAsUnread = (ar.readVarint() ?: 0UL) != 0UL
                            af == 12 && aw == 0 -> isPinned = (ar.readVarint() ?: 0UL) != 0UL
                            af == 23 && aw == 2 -> {
                                val p = ar.readString()?.trim()
                                if (!p.isNullOrEmpty()) annotProjectId = p
                            }
                            else -> ar.skipField(aw)
                        }
                    }
                }
                field == 16 && wire == 0 -> lastUserInputStepIndex = r.readVarint()?.toInt() ?: 0
                field == 17 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    val mr = Reader(sub)
                    while (mr.hasRemaining) {
                        val (mf, mw) = mr.readTag() ?: break
                        when {
                            mf == 1 && mw == 2 -> {
                                val wsBytes = mr.readLengthDelimited() ?: break
                                val (wsUri, wsBranch) = decodeWorkspaceProto(wsBytes)
                                if (primaryWorkspaceUri.isEmpty() && wsUri.isNotEmpty()) {
                                    primaryWorkspaceUri = wsUri
                                }
                                if (branchName == null && !wsBranch.isNullOrEmpty()) {
                                    branchName = wsBranch
                                }
                            }
                            mf == 2 && mw == 2 -> {
                                val ts = mr.readLengthDelimited() ?: break
                                if (createdMs == null) createdMs = decodeTimestampEpochMs(ts)
                            }
                            mf == 5 && mw == 2 -> {
                                val p = mr.readString()?.trim()
                                if (!p.isNullOrEmpty()) parentConversationId = p
                            }
                            mf == 6 && mw == 2 -> {
                                val root = mr.readString()?.trim()
                                if (!root.isNullOrEmpty()) rootConversationId = root
                            }
                            mf == 7 && mw == 2 -> {
                                val uri = mr.readString()?.trim().orEmpty()
                                if (primaryWorkspaceUri.isEmpty() && uri.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(uri)) {
                                    primaryWorkspaceUri = uri
                                }
                            }
                            mf == 8 && mw == 2 -> {
                                mr.readLengthDelimited() ?: break
                                hasSubagentSpec = true
                            }
                            mf == 12 && mw == 2 -> {
                                val srcBytes = mr.readLengthDelimited() ?: break
                                val sr = Reader(srcBytes)
                                while (sr.hasRemaining) {
                                    val (sf, sw) = sr.readTag() ?: break
                                    when {
                                        sf == 1 && sw == 2 -> {
                                            val toolBytes = sr.readLengthDelimited() ?: break
                                            val tr = Reader(toolBytes)
                                            while (tr.hasRemaining) {
                                                val (tf, tw) = tr.readTag() ?: break
                                                if (tf == 1 && tw == 2) {
                                                    val cid = tr.readString()?.trim()
                                                    if (!cid.isNullOrEmpty()) toolSourceConversationId = cid
                                                } else {
                                                    tr.skipField(tw)
                                                }
                                            }
                                        }
                                        sf == 3 && sw == 0 -> {
                                            if ((sr.readVarint() ?: 0UL) != 0UL) hideFromConversationList = true
                                        }
                                        else -> sr.skipField(sw)
                                    }
                                }
                            }
                            mf == 16 && mw == 0 -> {
                                if ((mr.readVarint() ?: 0UL) != 0UL) isBattleModeFork = true
                            }
                            mf == 18 && mw == 2 -> {
                                val p = mr.readString()?.trim()
                                if (!p.isNullOrEmpty()) metaProjectId = p
                            }
                            mf == 25 && mw == 0 -> {
                                if ((mr.readVarint()?.toInt() ?: 0) == 2) isNonInteractive = true
                            }
                            else -> mr.skipField(mw)
                        }
                    }
                }
                field == 18 && wire == 0 -> rawHasActiveChildren = (r.readVarint() ?: 0UL) != 0UL
                field == 20 && wire == 0 -> trajectorySource = r.readVarint()?.toInt() ?: 0
                field == 21 && wire == 0 -> rawNotFullyIdle = (r.readVarint() ?: 0UL) != 0UL
                field == 22 && wire == 0 -> trajectoryType = r.readVarint()?.toInt() ?: 0
                field == 23 && wire == 0 -> killed = (r.readVarint() ?: 0UL) != 0UL
                field == 26 && wire == 0 -> rawHasActivity = (r.readVarint() ?: 0UL) != 0UL
                field == 29 && wire == 0 -> rawBackgroundTaskCount = (r.readVarint()?.toInt() ?: 0).coerceAtLeast(0)
                field == 30 && wire == 0 -> rawHasRunningSubagents = (r.readVarint() ?: 0UL) != 0UL
                field == 33 && wire == 0 -> offlineRemoteControlCache = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }

        if (trajectoryId.isEmpty()) return null
        if (killed && rawRunStatus == 0) return null

        val effectiveStepCount = max(stepCount, if (lastUserInputStepIndex > 0) lastUserInputStepIndex + 1 else 0)
        val status = when {
            hasWaitingSteps -> CortexStepStatus.WAITING
            rawRunStatus == 2 || rawRunStatus == 4 -> CortexStepStatus.IN_PROGRESS
            rawRunStatus == 3 -> CortexStepStatus.CANCELLED
            rawRunStatus == 1 -> CortexStepStatus.DONE
            else -> if (effectiveStepCount > 0) CortexStepStatus.DONE else CortexStepStatus.UNSPECIFIED
        }
        val notFullyIdle = !killed && rawNotFullyIdle
        val hasActivity = !killed && rawHasActivity
        val hasRunningSubagents = !killed && (rawHasRunningSubagents || rawHasActiveChildren)
        val backgroundTaskCount = if (killed) 0 else rawBackgroundTaskCount

        // Align 1:1 with Antigravity Web Remote Control (`Un`): exclude subagent/child
        // trajectories, battle-mode forks, hidden internal cascades, side questions, and
        // commit-message generation cascades from user-facing Cloud conversation lists.
        val isHiddenInternal = !parentConversationId.isNullOrEmpty() ||
            hasSubagentSpec ||
            isBattleModeFork ||
            hideFromConversationList ||
            isNonInteractive ||
            trajectorySource == CORTEX_TRAJECTORY_SOURCE_SUBAGENT ||
            trajectoryType == CORTEX_TRAJECTORY_TYPE_SIDE_QUESTION ||
            trajectoryType == CORTEX_TRAJECTORY_TYPE_COMMIT_MESSAGE_GENERATION
        if (isHiddenInternal) {
            val childActivelyRunning = !killed &&
                status != CortexStepStatus.CANCELLED &&
                status != CortexStepStatus.ERROR &&
                (status == CortexStepStatus.IN_PROGRESS ||
                    status == CortexStepStatus.PENDING ||
                    notFullyIdle ||
                    hasRunningSubagents)
            if (!childActivelyRunning) return null
            val parentIds = buildList {
                parentConversationId?.let { add(it) }
                rootConversationId?.takeIf { it != parentConversationId }?.let { add(it) }
                if (hideFromConversationList) {
                    toolSourceConversationId?.takeIf { it !in this }?.let { add(it) }
                }
            }
            return if (parentIds.isNotEmpty()) {
                DecodedCloudConversationEntry.ActiveHiddenChild(parentIds)
            } else {
                null
            }
        }

        val rawProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(annotProjectId)
            ?: AntigravityCloudDetector.nonSentinelCloudProjectId(metaProjectId)
        val matchedProject = resolveCloudProject(
            cloudProjectId = rawProjectId,
            workspaceUri = primaryWorkspaceUri,
            cloudProjectsById = cloudProjectsById,
        )

        val effectiveWorkspaceUri = matchedProject?.workspaceUri
            ?: primaryWorkspaceUri
                .takeIf { it.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(it) && !AntigravityCloudDetector.isPlaygroundScratchUri(it) }
                ?.let { AntigravityCloudDetector.normalizeWorkspaceUri(it, isCloud = true) }
                ?.takeUnless { AntigravityCloudDetector.isSyntheticUuidCloudUri(it) }
            ?: ""

        val effectiveProjectSlug = matchedProject?.name
            ?: effectiveWorkspaceUri.takeIf { it.isNotEmpty() }?.let { uri ->
                AntigravityCloudDetector.extractCloudLocationLabel(uri)
                    ?.takeUnless { AntigravityCloudDetector.isStandardHyphenatedUuid(it) }
                    ?: uri.substringAfterLast('/').takeIf {
                        it.isNotEmpty() &&
                            !AntigravityCloudDetector.isNoProjectSlug(it) &&
                            !AntigravityCloudDetector.isStandardHyphenatedUuid(it)
                    }
            }
            ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        val isUnassigned = matchedProject == null &&
            rawProjectId == null &&
            AntigravityCloudDetector.isNoProjectSlug(effectiveProjectSlug)

        val chosenTitle = annotTitle?.takeIf { it.isNotEmpty() }
            ?: summaryText.takeIf { it.isNotEmpty() }
        val hasResolvedTitle = !chosenTitle.isNullOrEmpty()
        val displayTitle = chosenTitle ?: "Cloud Task ${trajectoryId.substringAfterLast('/').take(8)}"

        val updatedMs = lastModifiedMs ?: createdMs ?: 0L
        val isBackgroundWorking = (status == CortexStepStatus.DONE || status == CortexStepStatus.UNSPECIFIED) &&
            !hasRunningSubagents &&
            (notFullyIdle || backgroundTaskCount > 0)
        val isProactiveExcluded = "proactive_chat" in annotTags ||
            ("proactive" in annotTags && "proactive_acted" !in annotTags)
        // Exact 1:1 parity with live `boq-jetski` `_.rBc` + `serverUnread` index:
        // - archived, offline cache, proactive, and actively running conversations are never unread
        // - `marked_as_unread == true` (or waiting) is always unread
        // - otherwise compare `lastModifiedTime.seconds > (lastUserViewTime ? OC(lastUserViewTime)/1000 : 0)`
        //   so never-viewed Cloud conversations (`lastUserViewTime == null`) with `lastModifiedTime > 0`
        //   immediately decode as unread, matching Antigravity Desktop and official iOS.
        val lastModifiedWholeSecMs = lastModifiedMs?.takeIf { it > 0L }?.let { (it / 1000L) * 1000L }
        val isUnread = when {
            isArchived || offlineRemoteControlCache || isProactiveExcluded -> false
            status == CortexStepStatus.IN_PROGRESS ||
                status == CortexStepStatus.PENDING ||
                notFullyIdle ||
                hasRunningSubagents ||
                backgroundTaskCount > 0 -> false
            markedAsUnread || status == CortexStepStatus.WAITING -> true
            lastModifiedWholeSecMs != null -> lastModifiedWholeSecMs > (lastUserViewTimeMs ?: 0L)
            else -> false
        }

        val statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
            status = status,
            stepCount = effectiveStepCount,
            isUnread = isUnread,
            isBackgroundWorking = isBackgroundWorking,
            backgroundTaskCount = backgroundTaskCount,
            hasRunningSubagents = hasRunningSubagents,
        )

        return DecodedCloudConversationEntry.Visible(
            CascadeSummary(
                cascadeId = trajectoryId,
                title = displayTitle,
                workspaceUri = if (isUnassigned) "" else effectiveWorkspaceUri,
                projectSlug = effectiveProjectSlug,
                branchName = if (isUnassigned) "" else (branchName ?: matchedProject?.activeBranch.orEmpty()),
                stepCount = effectiveStepCount,
                status = status,
                updatedAtEpochMs = updatedMs,
                statusSubtitle = statusSubtitle,
                isPinned = isPinned,
                isArchived = isArchived,
                isUnread = isUnread,
                currentStepIndex = max(1, effectiveStepCount),
                totalSteps = max(1, effectiveStepCount),
                isCloud = true,
                cloudProjectId = if (isUnassigned) null else (matchedProject?.cloudProjectId ?: matchedProject?.id ?: rawProjectId),
                originInstanceUuid = null,
                originHostName = "Antigravity",
                hasResolvedTitle = hasResolvedTitle,
                lastUserViewTimeEpochMs = lastUserViewTimeMs,
                notFullyIdle = notFullyIdle,
                hasActivity = hasActivity,
                hasRunningSubagents = hasRunningSubagents,
                backgroundTaskCount = backgroundTaskCount,
                hasAuthoritativeAnnotations = true,
                hasAuthoritativeActivityState = true,
                isMarkedAsUnread = markedAsUnread,
            ),
        )
    }

    private fun decodeWorkspaceProto(data: ByteArray): Pair<String, String?> {
        val r = Reader(data)
        var folderUri = ""
        var gitRootUri = ""
        var branch: String? = null
        while (r.hasRemaining) {
            val (f, w) = r.readTag() ?: break
            when {
                f == 1 && w == 2 -> folderUri = r.readString().orEmpty().trim()
                f == 2 && w == 2 -> gitRootUri = r.readString().orEmpty().trim()
                f == 4 && w == 2 -> branch = r.readString()?.trim()?.takeIf { it.isNotEmpty() }
                else -> r.skipField(w)
            }
        }
        val bestUri = folderUri.ifEmpty { gitRootUri }
        return bestUri to branch
    }

    private fun resolveCloudProject(
        cloudProjectId: String?,
        workspaceUri: String,
        cloudProjectsById: Map<String, ProjectWorkspace>,
    ): ProjectWorkspace? {
        if (cloudProjectsById.isEmpty()) return null
        val namedProjects = cloudProjectsById.values.filter { !it.isNoProject }
        if (namedProjects.isEmpty()) return null
        val sanitizedProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(cloudProjectId)
        if (!sanitizedProjectId.isNullOrEmpty()) {
            cloudProjectsById[sanitizedProjectId]?.takeIf { !it.isNoProject }?.let { return it }
            val norm = sanitizedProjectId.removePrefix("projects/").lowercase()
            namedProjects.firstOrNull { cp ->
                val cid = (cp.cloudProjectId ?: cp.id).removePrefix("projects/").lowercase()
                cid == norm || cp.id.removePrefix("projects/").lowercase() == norm
            }?.let { return it }
        }
        if (workspaceUri.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(workspaceUri)) {
            namedProjects.firstOrNull {
                it.workspaceUri.equals(workspaceUri, ignoreCase = true)
            }?.let { return it }
            val label = AntigravityCloudDetector.extractCloudLocationLabel(workspaceUri)
            if (!label.isNullOrEmpty()) {
                namedProjects.firstOrNull { cp ->
                    cp.name.equals(label, ignoreCase = true) ||
                        AntigravityCloudDetector.extractCloudLocationLabel(cp.workspaceUri).equals(label, ignoreCase = true)
                }?.let { return it }
            }
        }
        return null
    }

    // MARK: - 2. Cloud Projects & Resources (`ListProjects`, `CreateProject`, `ListAvailableResources`)

    public fun encodeListProjectsRequest(): ByteArray = ByteArray(0)

    public fun decodeListProjectsResponse(data: ByteArray): List<ProjectWorkspace> {
        val r = Reader(data)
        val projects = mutableListOf<ProjectWorkspace>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: break
                decodeProjectProto(sub)?.let { projects.add(it) }
            } else {
                r.skipField(wire)
            }
        }
        return projects
    }

    public fun decodeCreateProjectResponse(data: ByteArray): ProjectWorkspace? {
        val r = Reader(data)
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: break
                return decodeProjectProto(sub)
            } else {
                r.skipField(wire)
            }
        }
        return null
    }

    public fun encodeCreateProjectRequest(
        projectId: String,
        title: String,
        setupScript: String = "",
        githubRepoFullName: String? = null,
        driveLinks: List<String> = emptyList(),
    ): ByteArray {
        val projectBytes = ProtoWriter().apply {
            writeStringField(1, projectId)
            writeStringField(2, title)
            if (!githubRepoFullName.isNullOrBlank()) {
                val res = ProtoWriter().apply {
                    writeStringField(1, "github")
                    writeStringField(2, githubRepoFullName.trim())
                    writeStringField(3, githubRepoFullName.trim())
                }.toByteArray()
                writeMessageField(5, res)
            }
            for (link in driveLinks) {
                val trimmed = link.trim()
                if (trimmed.isEmpty()) continue
                val res = ProtoWriter().apply {
                    writeStringField(1, "google_drive")
                    writeStringField(2, trimmed)
                    writeStringField(3, trimmed)
                    writeStringField(4, trimmed)
                }.toByteArray()
                writeMessageField(5, res)
            }
            writeStringField(7, setupScript.trim().takeIf { it.isNotEmpty() })
        }.toByteArray()
        return ProtoWriter().apply {
            writeMessageField(1, projectBytes)
            writeStringField(2, projectId)
        }.toByteArray()
    }

    public fun encodeListAvailableResourcesRequest(resourceType: String = "github"): ByteArray =
        ProtoWriter().apply {
            writeStringField(1, resourceType)
        }.toByteArray()

    public fun decodeListAvailableResourcesResponse(data: ByteArray): List<GitHubRepoItem> {
        val r = Reader(data)
        val repos = mutableListOf<GitHubRepoItem>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: break
                decodeProjectResourceAsRepo(sub)?.let { repos.add(it) }
            } else {
                r.skipField(wire)
            }
        }
        return repos
    }

    private fun decodeProjectProto(data: ByteArray): ProjectWorkspace? {
        val r = Reader(data)
        var projectId = ""
        var title = ""
        var archived = false
        var repoDisplay: String? = null
        var defaultBranch = "main"

        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> projectId = r.readString().orEmpty().trim()
                field == 2 && wire == 2 -> title = r.readString().orEmpty().trim()
                field == 4 && wire == 0 -> archived = (r.readVarint() ?: 0UL) != 0UL
                field == 5 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    val (resName, resBranch) = decodeProjectResourceLabel(sub)
                    if (repoDisplay == null && !resName.isNullOrEmpty()) {
                        repoDisplay = resName
                    }
                    if (!resBranch.isNullOrEmpty()) {
                        defaultBranch = resBranch
                    }
                }
                else -> r.skipField(wire)
            }
        }
        if (projectId.isEmpty() || archived || AntigravityCloudDetector.isNoProjectSlug(projectId)) return null
        if (repoDisplay.isNullOrEmpty() && title.isNotEmpty() && AntigravityCloudDetector.isNoProjectSlug(title)) {
            return null
        }
        val displayName = title.ifEmpty { repoDisplay?.substringAfterLast('/') ?: projectId }
        if (AntigravityCloudDetector.isNoProjectSlug(displayName)) return null
        val slug = repoDisplay ?: projectId
        val workspaceUri = "cloud://$slug"
        return ProjectWorkspace(
            id = projectId,
            name = displayName,
            pathDisplay = workspaceUri,
            workspaceUri = workspaceUri,
            runtime = ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity",
            activeBranch = defaultBranch,
            cloudProjectId = projectId,
            originInstanceUuid = null,
        )
    }

    private fun decodeProjectResourceLabel(data: ByteArray): Pair<String?, String?> {
        val r = Reader(data)
        var resourceId = ""
        var displayName = ""
        var url = ""
        var defaultBranch: String? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 2 && wire == 2 -> resourceId = r.readString().orEmpty().trim()
                field == 3 && wire == 2 -> displayName = r.readString().orEmpty().trim()
                field == 4 && wire == 2 -> url = r.readString().orEmpty().trim()
                field == 13 && wire == 2 -> defaultBranch = r.readString()?.trim()?.takeIf { it.isNotEmpty() }
                else -> r.skipField(wire)
            }
        }
        val raw = displayName.ifEmpty { resourceId }.ifEmpty { url }
        if (raw.isEmpty()) return null to defaultBranch
        val cleaned = raw
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("cloud://")
            .trim('/')
            .removeSuffix(".git")
        return cleaned.takeIf { it.isNotEmpty() } to defaultBranch
    }

    private fun decodeProjectResourceAsRepo(data: ByteArray): GitHubRepoItem? {
        val r = Reader(data)
        var resourceId = ""
        var displayName = ""
        var visibility = 0
        var defaultBranch = "main"
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 2 && wire == 2 -> resourceId = r.readString().orEmpty().trim()
                field == 3 && wire == 2 -> displayName = r.readString().orEmpty().trim()
                field == 12 && wire == 0 -> visibility = r.readVarint()?.toInt() ?: 0
                field == 13 && wire == 2 -> {
                    val b = r.readString()?.trim()
                    if (!b.isNullOrEmpty()) defaultBranch = b
                }
                else -> r.skipField(wire)
            }
        }
        val fullName = displayName.ifEmpty { resourceId }
        if (fullName.isEmpty()) return null
        return GitHubRepoItem(
            id = "repo-$fullName",
            fullName = fullName,
            visibilityLabel = if (visibility == 2) "Private" else "GitHub",
            defaultBranch = defaultBranch,
        )
    }

    // MARK: - 3. Cloud Automations / Remote Triggers (`ListTriggers`, `CreateTrigger`, `UpdateTrigger`, `RunTrigger`, `DeleteTrigger`)

    public data class DirectCloudTriggersPage(
        public val automations: List<AutomationItem>,
        public val nextPageToken: String,
    )

    public fun encodeListTriggersRequest(
        pageSize: Int = 50,
        pageToken: String? = null,
    ): ByteArray = ProtoWriter().apply {
        writeInt32Field(1, pageSize)
        writeStringField(2, pageToken)
    }.toByteArray()

    public fun decodeListTriggersResponse(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace> = emptyMap(),
        projectNameById: Map<String, String> = emptyMap(),
    ): DirectCloudTriggersPage {
        val r = Reader(data)
        val items = mutableListOf<AutomationItem>()
        var nextPageToken = ""
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    decodeTriggerProto(sub, cloudProjectsById, projectNameById)?.let { items.add(it) }
                }
                field == 2 && wire == 2 -> nextPageToken = r.readString().orEmpty()
                else -> r.skipField(wire)
            }
        }
        return DirectCloudTriggersPage(automations = items, nextPageToken = nextPageToken)
    }

    public fun decodeSingleTriggerResponse(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace> = emptyMap(),
        projectNameById: Map<String, String> = emptyMap(),
    ): AutomationItem? {
        val r = Reader(data)
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: break
                return decodeTriggerProto(sub, cloudProjectsById, projectNameById)
            } else {
                r.skipField(wire)
            }
        }
        return null
    }

    public fun encodeCreateTriggerRequest(
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectId: String? = null,
        timeZone: String? = null,
        enabled: Boolean = true,
    ): ByteArray {
        val triggerBytes = encodeTriggerMessage(
            triggerId = null,
            state = if (enabled) 1 else 2,
            displayName = displayName,
            prompt = prompt,
            optionId = "cron",
            cronExpression = cronExpression,
            timeZone = timeZone,
            projectId = projectId,
        )
        return ProtoWriter().apply {
            writeMessageField(1, triggerBytes)
        }.toByteArray()
    }

    public fun encodeUpdateTriggerStateRequest(
        triggerId: String,
        paused: Boolean,
    ): ByteArray {
        val cleanId = stripCloudTriggerPrefix(triggerId)
        val triggerBytes = ProtoWriter().apply {
            writeStringField(1, cleanId)
            writeInt32Field(3, if (paused) 2 else 1) // 1=ACTIVE, 2=PAUSED
        }.toByteArray()
        return ProtoWriter().apply {
            writeMessageField(1, triggerBytes)
            writeStringField(2, "state")
        }.toByteArray()
    }

    public fun encodeUpdateTriggerRequest(
        triggerId: String,
        displayName: String? = null,
        prompt: String? = null,
        cronExpression: String? = null,
        timeZone: String? = null,
        projectId: String? = null,
        paused: Boolean? = null,
    ): ByteArray {
        val cleanId = stripCloudTriggerPrefix(triggerId)
        val mask = mutableListOf<String>()
        if (paused != null) mask.add("state")
        if (!displayName.isNullOrBlank()) mask.add("display_name")
        if (!prompt.isNullOrBlank()) mask.add("prompt")
        if (!cronExpression.isNullOrBlank()) mask.add("fields")
        if (projectId != null) mask.add("project_id")

        val triggerBytes = encodeTriggerMessage(
            triggerId = cleanId,
            state = paused?.let { if (it) 2 else 1 },
            displayName = displayName,
            prompt = prompt,
            optionId = if (!cronExpression.isNullOrBlank()) "cron" else null,
            cronExpression = cronExpression,
            timeZone = timeZone,
            projectId = projectId,
        )
        return ProtoWriter().apply {
            writeMessageField(1, triggerBytes)
            for (path in mask) {
                writeStringField(2, path)
            }
        }.toByteArray()
    }

    public fun encodeRunTriggerRequest(triggerId: String): ByteArray =
        ProtoWriter().apply {
            writeStringField(1, stripCloudTriggerPrefix(triggerId))
        }.toByteArray()

    public fun encodeDeleteTriggerRequest(
        triggerId: String,
        abortActiveRuns: Boolean = true,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, stripCloudTriggerPrefix(triggerId))
        writeBoolField(2, abortActiveRuns)
    }.toByteArray()

    /**
     * `google.gca.aicode.v1alpha.ListTriggerOptionsRequest`:
     * field 1 (`string`): `agent_id` (optional; omitted for user-level automations).
     */
    public fun encodeListTriggerOptionsRequest(agentId: String? = null): ByteArray =
        ProtoWriter().apply {
            writeStringField(1, agentId?.trim()?.takeIf { it.isNotEmpty() })
        }.toByteArray()

    /**
     * `google.gca.aicode.v1alpha.ListTriggerOptionsResponse`:
     * - field 1 (`repeated TriggerOption`): `trigger_options`
     * - field 2 (`bool`): `oauth_consent_required`
     * - field 3 (`string`): `oauth_authorize_uri`
     */
    public fun decodeListTriggerOptionsResponse(data: ByteArray): CloudTriggerAuthState {
        val r = Reader(data)
        val options = mutableListOf<CloudTriggerOption>()
        var oauthConsentRequired = false
        var oauthAuthorizeUri: String? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    decodeTriggerOptionProto(sub)?.let { options.add(it) }
                }
                field == 2 && wire == 0 -> oauthConsentRequired = (r.readVarint() ?: 0UL) != 0UL
                field == 3 && wire == 2 -> {
                    val uri = r.readString()?.trim()
                    if (!uri.isNullOrEmpty()) oauthAuthorizeUri = uri
                }
                else -> r.skipField(wire)
            }
        }
        return CloudTriggerAuthState(
            options = options,
            oauthConsentRequired = oauthConsentRequired,
            oauthAuthorizeUri = if (oauthConsentRequired) oauthAuthorizeUri else null,
        )
    }

    private fun decodeTriggerOptionProto(data: ByteArray): CloudTriggerOption? {
        val r = Reader(data)
        var id = ""
        var displayName = ""
        var description = ""
        var category = 1
        var oauthConsentRequired = false
        var oauthAuthorizeUri: String? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> id = r.readString().orEmpty().trim()
                field == 2 && wire == 2 -> displayName = r.readString().orEmpty().trim()
                field == 3 && wire == 2 -> description = r.readString().orEmpty().trim()
                field == 4 && wire == 0 -> category = r.readVarint()?.toInt() ?: 1
                field == 6 && wire == 0 -> oauthConsentRequired = (r.readVarint() ?: 0UL) != 0UL
                field == 7 && wire == 2 -> {
                    val uri = r.readString()?.trim()
                    if (!uri.isNullOrEmpty()) oauthAuthorizeUri = uri
                }
                else -> r.skipField(wire)
            }
        }
        if (id.isEmpty()) return null
        return CloudTriggerOption(
            id = id,
            displayName = displayName.ifEmpty { id },
            description = description,
            category = category,
            oauthConsentRequired = oauthConsentRequired,
            oauthAuthorizeUri = if (oauthConsentRequired) oauthAuthorizeUri else null,
        )
    }

    /**
     * `google.gca.aicode.v1alpha.RenewTriggerCredentialsRequest`:
     * - field 1 (`repeated string`): `trigger_ids` (empty renews all user triggers)
     * - field 2 (`string`): `agent_id` (optional)
     */
    public fun encodeRenewTriggerCredentialsRequest(
        triggerIds: List<String> = emptyList(),
        agentId: String? = null,
    ): ByteArray = ProtoWriter().apply {
        for (id in triggerIds) {
            val clean = stripCloudTriggerPrefix(id).trim()
            if (clean.isNotEmpty()) {
                writeStringField(1, clean)
            }
        }
        writeStringField(2, agentId?.trim()?.takeIf { it.isNotEmpty() })
    }.toByteArray()

    /**
     * `google.gca.aicode.v1alpha.RenewTriggerCredentialsResponse`:
     * - field 1 (`int32`): `renewed_count`
     * - field 2 (`int32`): `trigger_count`
     * - field 3 (`google.protobuf.Timestamp`): `agent_credential_expire_time`
     * - field 4 (`bool`): `agent_credential_refresh_required`
     */
    public fun decodeRenewTriggerCredentialsResponse(data: ByteArray): CloudTriggerRenewCredentialsResult {
        val r = Reader(data)
        var renewedCount = 0
        var triggerCount = 0
        var expireMs: Long? = null
        var refreshRequired = false
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 0 -> renewedCount = r.readVarint()?.toInt() ?: 0
                field == 2 && wire == 0 -> triggerCount = r.readVarint()?.toInt() ?: 0
                field == 3 && wire == 2 -> {
                    val ts = r.readLengthDelimited() ?: break
                    expireMs = decodeTimestampEpochMs(ts)
                }
                field == 4 && wire == 0 -> refreshRequired = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }
        return CloudTriggerRenewCredentialsResult(
            renewedCount = renewedCount,
            triggerCount = triggerCount,
            agentCredentialExpireTimeEpochMs = expireMs,
            agentCredentialRefreshRequired = refreshRequired,
        )
    }

    private fun encodeTriggerMessage(
        triggerId: String?,
        state: Int?,
        displayName: String?,
        prompt: String?,
        optionId: String?,
        cronExpression: String?,
        timeZone: String?,
        projectId: String?,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, triggerId)
        if (state != null && state > 0) writeInt32Field(3, state)
        writeStringField(4, displayName)
        writeStringField(5, prompt)
        writeStringField(11, optionId)
        if (!cronExpression.isNullOrBlank()) {
            writeTriggerFieldEntry(this, "expression", cronExpression.trim())
        }
        if (!timeZone.isNullOrBlank()) {
            writeTriggerFieldEntry(this, "time_zone", timeZone.trim())
        }
        if (!projectId.isNullOrBlank()) {
            writeStringField(15, projectId.trim())
        }
    }.toByteArray()

    private fun writeTriggerFieldEntry(writer: ProtoWriter, key: String, value: String) {
        val valuesMsg = ProtoWriter().apply {
            writeStringField(1, value)
        }.toByteArray()
        val entryMsg = ProtoWriter().apply {
            writeStringField(1, key)
            writeMessageField(2, valuesMsg)
        }.toByteArray()
        writer.writeMessageField(12, entryMsg)
    }

    private fun decodeTriggerProto(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace>,
        projectNameById: Map<String, String>,
    ): AutomationItem? {
        val r = Reader(data)
        var triggerId = ""
        var state = 0
        var displayName = ""
        var prompt = ""
        var workspaceUri = ""
        var optionId = ""
        var summary = ""
        var projectId: String? = null
        var interactionId: String? = null
        var lastErrorCid: String? = null
        var credentialExpirationMs: Long? = null
        var lastFiredMs: Long? = null
        var lastErrorCode = 0
        var modelLabel: String? = null
        val fieldsMap = linkedMapOf<String, String>()
        val rawRecentRuns = mutableListOf<DecodedTriggerRunSummary>()

        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> triggerId = r.readString().orEmpty().trim()
                field == 3 && wire == 0 -> state = r.readVarint()?.toInt() ?: 0
                field == 4 && wire == 2 -> displayName = r.readString().orEmpty().trim()
                field == 5 && wire == 2 -> prompt = r.readString().orEmpty().trim()
                field == 6 && wire == 2 -> {
                    val uri = r.readString().orEmpty().trim()
                    if (workspaceUri.isEmpty()) workspaceUri = uri
                }
                field == 8 && wire == 2 -> {
                    val cfg = r.readLengthDelimited() ?: break
                    val cr = Reader(cfg)
                    while (cr.hasRemaining) {
                        val (cf, cw) = cr.readTag() ?: break
                        when {
                            cf == 1 && cw == 0 -> {
                                val mInt = cr.readVarint()?.toInt() ?: 0
                                val name = ProtobufStepCodec.modelEnumName(mInt)
                                if (name != null) modelLabel = shortModelBadge(name)
                            }
                            cf == 2 && cw == 0 -> {
                                val tier = cr.readVarint()?.toInt() ?: 0
                                if (modelLabel == null) {
                                    modelLabel = when (tier) {
                                        1 -> "Flash Lite"
                                        2 -> "Flash"
                                        3 -> "Pro"
                                        else -> null
                                    }
                                }
                            }
                            else -> cr.skipField(cw)
                        }
                    }
                }
                field == 11 && wire == 2 -> optionId = r.readString().orEmpty().trim()
                field == 12 && wire == 2 -> {
                    val entryBytes = r.readLengthDelimited() ?: break
                    val (k, v) = decodeTriggerFieldMapEntry(entryBytes)
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        fieldsMap[k] = v
                    }
                }
                field == 13 && wire == 2 -> summary = r.readString().orEmpty().trim()
                field == 14 && wire == 2 -> {
                    val ts = r.readLengthDelimited() ?: break
                    credentialExpirationMs = decodeTimestampEpochMs(ts)
                }
                field == 15 && wire == 2 -> {
                    AntigravityCloudDetector.nonSentinelCloudProjectId(r.readString())?.let {
                        projectId = it
                    }
                }
                field == 16 && wire == 2 -> {
                    val cid = r.readString()?.trim()
                    if (!cid.isNullOrEmpty()) interactionId = cid
                }
                field == 19 && wire == 2 -> {
                    val ts = r.readLengthDelimited() ?: break
                    lastFiredMs = decodeTimestampEpochMs(ts)
                }
                field == 23 && wire == 0 -> lastErrorCode = r.readVarint()?.toInt() ?: 0
                field == 25 && wire == 2 -> {
                    val cid = r.readString()?.trim()
                    if (!cid.isNullOrEmpty()) lastErrorCid = cid
                }
                field == 30 && wire == 2 -> {
                    val runBytes = r.readLengthDelimited() ?: break
                    decodeRemoteTriggerRunSummaryProto(runBytes)?.let { rawRecentRuns.add(it) }
                }
                else -> r.skipField(wire)
            }
        }

        return buildRemoteTriggerAutomationItem(
            triggerId = triggerId,
            state = state,
            displayName = displayName,
            prompt = prompt,
            workspaceUri = workspaceUri,
            optionId = optionId,
            summary = summary,
            projectId = projectId,
            interactionId = interactionId,
            lastErrorCid = lastErrorCid,
            credentialExpirationMs = credentialExpirationMs,
            lastFiredMs = lastFiredMs,
            lastErrorCode = lastErrorCode,
            modelLabel = modelLabel,
            fieldsMap = fieldsMap,
            rawRecentRuns = rawRecentRuns,
            cloudProjectsById = cloudProjectsById,
            projectNameById = projectNameById,
        )
    }

    internal data class DecodedTriggerRunSummary(
        val runId: String,
        val status: Int, // 1=PENDING, 2=DELIVERED, 3=IGNORED, 4=FAILED
        val startTimeMs: Long?,
        val finishTimeMs: Long?,
        val conversationId: String?,
    )

    private fun decodeRemoteTriggerRunSummaryProto(data: ByteArray): DecodedTriggerRunSummary? {
        val r = Reader(data)
        var runId = ""
        var status = 0
        var startMs: Long? = null
        var finishMs: Long? = null
        var cid: String? = null
        while (r.hasRemaining) {
            val (f, w) = r.readTag() ?: break
            when {
                f == 1 && w == 2 -> runId = r.readString().orEmpty().trim()
                f == 2 && w == 0 -> status = r.readVarint()?.toInt() ?: 0
                f == 3 && w == 2 -> startMs = r.readLengthDelimited()?.let { decodeTimestampEpochMs(it) }
                f == 4 && w == 2 -> finishMs = r.readLengthDelimited()?.let { decodeTimestampEpochMs(it) }
                f == 5 && w == 2 -> cid = r.readString()?.trim()?.takeIf { it.isNotEmpty() }
                else -> r.skipField(w)
            }
        }
        if (runId.isEmpty() && cid == null && startMs == null && finishMs == null) return null
        return DecodedTriggerRunSummary(
            runId = runId,
            status = status,
            startTimeMs = startMs,
            finishTimeMs = finishMs,
            conversationId = cid,
        )
    }

    internal fun buildRemoteTriggerAutomationItem(
        triggerId: String,
        state: Int,
        displayName: String,
        prompt: String,
        workspaceUri: String,
        optionId: String,
        summary: String,
        projectId: String?,
        interactionId: String?,
        lastErrorCid: String?,
        credentialExpirationMs: Long?,
        lastFiredMs: Long?,
        lastErrorCode: Int,
        modelLabel: String?,
        fieldsMap: Map<String, String>,
        rawRecentRuns: List<DecodedTriggerRunSummary> = emptyList(),
        cloudProjectsById: Map<String, ProjectWorkspace> = emptyMap(),
        projectNameById: Map<String, String> = emptyMap(),
    ): AutomationItem? {
        if (triggerId.isEmpty()) return null
        val isActive = state == 1 || state == 5 || state == 0
        val isCron = optionId.equals("cron", ignoreCase = true) || optionId.isEmpty() || fieldsMap.containsKey("expression")
        val section = when {
            !isActive -> AutomationSectionKind.PAUSED
            isCron -> AutomationSectionKind.SCHEDULED
            else -> AutomationSectionKind.ALWAYS_ON
        }

        val cronExpr = fieldsMap["expression"].orEmpty()
        val timeZone = fieldsMap["time_zone"].orEmpty().ifEmpty { "UTC" }
        val resolvedProject = resolveCloudProject(projectId, workspaceUri, cloudProjectsById)
        val projectSlug = when {
            resolvedProject != null -> resolvedProject.name
            projectId != null && !projectNameById[projectId].isNullOrEmpty() -> projectNameById[projectId]!!
            workspaceUri.isNotEmpty() -> AntigravityCloudDetector.extractCloudLocationLabel(workspaceUri)
                ?: AntigravityCloudDetector.extractCloudLocationLabel(
                    AntigravityCloudDetector.normalizeWorkspaceUri(workspaceUri, isCloud = true)
                )
                ?: "Antigravity Cloud"
            else -> "Antigravity Cloud"
        }
        val resolvedTitle = displayName.ifEmpty { summary.ifEmpty { prompt.take(64).ifEmpty { triggerId } } }
        val resolvedModel = modelLabel ?: "Flash"
        val scheduleLabel = if (isCron) {
            when {
                cronExpr.isNotEmpty() -> humanCronSummary(cronExpr)
                summary.isNotEmpty() -> summary
                else -> "Scheduled"
            }
        } else {
            optionId.ifEmpty { "Event trigger" }
        }
        val scheduleSummaryText = if (summary.isNotEmpty() && cronExpr.isEmpty() && modelLabel == null) {
            summary
        } else {
            "$projectSlug · $scheduleLabel · $resolvedModel"
        }
        val hasError = state == 5 || lastErrorCode != 0
        val sortedRuns = rawRecentRuns.sortedByDescending { it.startTimeMs ?: it.finishTimeMs ?: 0L }
        val effectiveLastFiredMs = lastFiredMs
            ?: sortedRuns.firstNotNullOfOrNull { it.finishTimeMs ?: it.startTimeMs }
        val lastRunText = when {
            hasError -> "Needs review"
            !isActive -> if (state == 3) "Expired" else "Paused"
            effectiveLastFiredMs != null -> "Ran"
            else -> "Cloud · Ready"
        }
        val lastRunAtEpochMs = if (!hasError && isActive) effectiveLastFiredMs ?: 0L else 0L
        val nextRunText = when {
            !isActive -> if (state == 3) "Expired" else "Paused"
            isCron -> if (cronExpr.isNotEmpty()) humanCronSummary(cronExpr) else "Active (Cloud)"
            else -> "Listening"
        }
        val recentRuns = if (sortedRuns.isNotEmpty()) {
            sortedRuns
                .take(10)
                .mapIndexed { idx, run ->
                    val runStatus = when (run.status) {
                        1 -> AutomationRunStatus.RUNNING
                        4 -> AutomationRunStatus.FAILED
                        else -> AutomationRunStatus.SUCCEEDED
                    }
                    AutomationRunRecord(
                        id = run.runId.ifEmpty { "$triggerId-run-$idx" },
                        status = runStatus,
                        summary = when (runStatus) {
                            AutomationRunStatus.FAILED -> "Cloud trigger run failed"
                            AutomationRunStatus.RUNNING -> "Run in progress"
                            else -> if (isCron) "Scheduled run completed" else "Event run completed"
                        },
                        canRetry = runStatus == AutomationRunStatus.FAILED,
                        cascadeId = run.conversationId ?: interactionId,
                        atEpochMs = run.finishTimeMs ?: run.startTimeMs ?: 0L,
                    )
                }
        } else {
            buildList {
                if (hasError) {
                    add(
                        AutomationRunRecord(
                            id = "$triggerId-last-error",
                            status = AutomationRunStatus.FAILED,
                            summary = "Cloud trigger error ($lastErrorCode)",
                            canRetry = true,
                            cascadeId = lastErrorCid ?: interactionId,
                            atEpochMs = lastFiredMs ?: 0L,
                        )
                    )
                } else if (lastFiredMs != null) {
                    add(
                        AutomationRunRecord(
                            id = "$triggerId-last-run",
                            status = AutomationRunStatus.SUCCEEDED,
                            summary = if (isCron) "Scheduled run completed" else "Event run completed",
                            canRetry = false,
                            cascadeId = interactionId,
                            atEpochMs = lastFiredMs,
                        )
                    )
                }
            }
        }
        val latestRunCid = sortedRuns
            .firstOrNull { !it.conversationId.isNullOrBlank() }
            ?.conversationId

        return AutomationItem(
            id = triggerId,
            title = resolvedTitle,
            projectSlug = projectSlug,
            scheduleSummary = scheduleSummaryText,
            section = section,
            nextRunText = nextRunText,
            lastRunText = lastRunText,
            lastRunAtEpochMs = lastRunAtEpochMs,
            needsReview = hasError,
            isRunningNow = sortedRuns.firstOrNull()?.status == 1,
            descriptionText = summary.ifEmpty { prompt },
            prompt = prompt.ifEmpty { resolvedTitle },
            cronExpression = cronExpr,
            projectId = projectId,
            allProjects = projectId == null && workspaceUri.isEmpty(),
            modelLabel = resolvedModel,
            lastRunCascadeId = lastErrorCid ?: latestRunCid ?: interactionId,
            lastError = if (hasError) "Cloud trigger error ($lastErrorCode)" else null,
            isEnabled = isActive,
            isScheduleBuiltin = isCron,
            originInstanceUuid = CLOUD_TRIGGER_ORIGIN_UUID,
            repeatsLabel = scheduleLabel,
            timeLabel = extractCronTimeLabel(cronExpr),
            timezoneLabel = timeZone,
            recentRuns = recentRuns,
            optionId = optionId.takeIf { it.isNotEmpty() },
            credentialExpirationTimeEpochMs = credentialExpirationMs,
        )
    }

    private fun decodeTriggerFieldMapEntry(data: ByteArray): Pair<String, String> {
        val r = Reader(data)
        var key = ""
        var firstVal = ""
        while (r.hasRemaining) {
            val (f, w) = r.readTag() ?: break
            when {
                f == 1 && w == 2 -> key = r.readString().orEmpty()
                f == 2 && w == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    val vr = Reader(sub)
                    while (vr.hasRemaining) {
                        val (vf, vw) = vr.readTag() ?: break
                        if (vf == 1 && vw == 2 && firstVal.isEmpty()) {
                            firstVal = vr.readString().orEmpty()
                        } else {
                            vr.skipField(vw)
                        }
                    }
                }
                else -> r.skipField(w)
            }
        }
        return key to firstVal
    }

    // MARK: - 4. Cloud Environment, Messaging, Interactions, Cancel & Config

    public data class EnsureEnvironmentOutcome(
        public val vmId: String,
        public val connectionState: Int, // 0=UNSPECIFIED, 1=STARTING, 2=CONNECTED, 3=DISCONNECTED
        public val setupStep: Int,
    ) {
        public val isConnected: Boolean get() = connectionState == 2

        public val setupStepLabel: String
            get() = when (setupStep) {
                1 -> "SETTING_UP_VM"
                2 -> "SETTING_UP_ENVIRONMENT"
                3 -> "CLONING_REPOSITORIES"
                4 -> "COPYING_FILES"
                else -> if (isConnected) "CONNECTED" else "STARTING"
            }
    }

    public fun encodeEnsureEnvironmentAceRequest(
        projectId: String? = null,
        vmId: String? = null,
        cascadeId: String? = null,
        prepareSpare: Boolean = false,
    ): ByteArray {
        val aceBytes = ProtoWriter().apply {
            AntigravityCloudDetector.nonSentinelCloudProjectId(projectId)?.let {
                writeStringField(1, it)
            }
            writeStringField(2, vmId?.trim())
            writeStringField(3, cascadeId?.trim())
            if (prepareSpare) {
                writeBoolField(4, true)
            }
        }.toByteArray()
        return ProtoWriter().apply {
            // oneof provider: ace = 2 (always emit even when empty AceOptions)
            writeMessageField(2, aceBytes, writeIfEmpty = true)
        }.toByteArray()
    }

    public fun decodeEnsureEnvironmentResponse(data: ByteArray): EnsureEnvironmentOutcome {
        val r = Reader(data)
        var vmId = ""
        var connState = 0
        var setupStep = 0
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val envBytes = r.readLengthDelimited() ?: break
                val er = Reader(envBytes)
                while (er.hasRemaining) {
                    val (ef, ew) = er.readTag() ?: break
                    when {
                        ef == 3 && ew == 2 -> {
                            val aceBytes = er.readLengthDelimited() ?: break
                            val ar = Reader(aceBytes)
                            while (ar.hasRemaining) {
                                val (af, aw) = ar.readTag() ?: break
                                when {
                                    af == 1 && aw == 2 -> vmId = ar.readString().orEmpty()
                                    af == 2 && aw == 0 -> setupStep = ar.readVarint()?.toInt() ?: 0
                                    else -> ar.skipField(aw)
                                }
                            }
                        }
                        ef == 4 && ew == 0 -> connState = er.readVarint()?.toInt() ?: 0
                        else -> er.skipField(ew)
                    }
                }
            } else {
                r.skipField(wire)
            }
        }
        return EnsureEnvironmentOutcome(vmId = vmId, connectionState = connState, setupStep = setupStep)
    }

    public fun encodeStartCascadeRequest(
        initialPrompt: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String? = null,
        isModelAlias: Boolean = false,
        permissionPreset: AgentPermissionPreset? = null,
        projectId: String? = null,
        aceVmId: String? = null,
        workspaceUris: List<String> = emptyList(),
        title: String? = null,
        clientMessageId: String? = null,
        includeConfigOverrides: Boolean = true,
    ): ByteArray {
        val configOverrides = if (includeConfigOverrides) {
            encodeConfigOverrides(
                modelId = modelId,
                isModelAlias = isModelAlias,
                permissionPreset = permissionPreset,
            )
        } else {
            ByteArray(0)
        }
        val pastedTexts = attachments.mapNotNull { it.decodedPromptTextItem() }
        val assembled = LongText.assemblePrompt(typedText = initialPrompt, pastedTexts = pastedTexts)
        val effectiveInitialPrompt = if (assembled.hasPastedTexts) assembled.fullPromptText else initialPrompt
        return ProtoWriter().apply {
            writeStringField(2, effectiveInitialPrompt)
            for (uri in workspaceUris) {
                val cleaned = ProtobufStepCodec.sanitizeDirectCloudWorkspaceUri(uri)
                if (cleaned != null) {
                    writeStringField(4, cleaned)
                }
            }
            writeMessageField(6, configOverrides)
            val encodedItems = encodeTextAndScopeItems(initialPrompt, attachments)
            for (item in encodedItems) {
                writeMessageField(7, item)
            }
            val effectiveProj = AntigravityCloudDetector.nonSentinelCloudProjectId(projectId) ?: STANDALONE_PROJECT_ID
            writeStringField(9, effectiveProj)
            writeStringField(10, aceVmId?.trim())
            for (media in encodeInlineMedia(attachments)) {
                writeMessageField(11, media)
            }
            writeStringField(12, title?.trim())
            writeStringField(14, clientMessageId?.trim())
        }.toByteArray()
    }

    public fun decodeStartCascadeResponse(data: ByteArray): String? = decodeCascadeIdField1(data)

    public fun encodeSendUserCascadeMessageRequest(
        cascadeId: String,
        messageText: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String? = null,
        isModelAlias: Boolean = false,
        deliveryStrategy: Int = 0,
        clientMessageId: String? = null,
        includeConfigOverrides: Boolean = true,
    ): ByteArray {
        val configOverrides = if (includeConfigOverrides) {
            encodeConfigOverrides(
                modelId = modelId,
                isModelAlias = isModelAlias,
                permissionPreset = null,
            )
        } else {
            ByteArray(0)
        }
        val pastedTexts = attachments.mapNotNull { it.decodedPromptTextItem() }
        val assembled = LongText.assemblePrompt(typedText = messageText, pastedTexts = pastedTexts)
        val effectiveMessageText = if (assembled.hasPastedTexts) assembled.fullPromptText else messageText
        return ProtoWriter().apply {
            writeStringField(1, cascadeId)
            writeStringField(2, effectiveMessageText)
            val encodedItems = encodeTextAndScopeItems(messageText, attachments)
            for (item in encodedItems) {
                writeMessageField(4, item)
            }
            if (deliveryStrategy > 0) writeInt32Field(5, deliveryStrategy)
            writeMessageField(7, configOverrides)
            for (media in encodeInlineMedia(attachments)) {
                writeMessageField(8, media)
            }
            writeStringField(13, clientMessageId?.trim())
        }.toByteArray()
    }

    public fun decodeSendUserCascadeMessageResponse(data: ByteArray): String? = decodeCascadeIdField1(data)

    private fun decodeCascadeIdField1(data: ByteArray): String? {
        val r = Reader(data)
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                return r.readString()?.trim()?.takeIf { it.isNotEmpty() }
            }
            r.skipField(wire)
        }
        return null
    }

    private fun encodeConfigOverrides(
        modelId: String?,
        isModelAlias: Boolean,
        permissionPreset: AgentPermissionPreset?,
    ): ByteArray {
        val modelEnum = if (!isModelAlias && !modelId.isNullOrBlank()) {
            ProtobufStepCodec.modelEnumNumber(JsonStepAndSummaryDecoder.normalizeProtoModelEnum(modelId))
                ?.takeIf { ProtobufStepCodec.isValidDirectOnePlatformModelEnum(it) }
        } else {
            null
        }
        val presetEnum = permissionPresetEnumNumber(permissionPreset)
        return ProtoWriter().apply {
            if (modelEnum != null) writeInt32Field(1, modelEnum)
            if (presetEnum > 0) writeInt32Field(4, presetEnum)
        }.toByteArray()
    }

    private fun encodeTextAndScopeItems(
        messageText: String,
        attachments: List<ComposerAttachmentChip>,
    ): List<ByteArray> {
        val pastedTexts = attachments.mapNotNull { it.decodedPromptTextItem() }
        val nonMediaAttachments = attachments.filter { !it.isInlineTextCard && it.inlinePayload.isNullOrEmpty() }
        if (pastedTexts.isEmpty() && nonMediaAttachments.isEmpty()) return emptyList()
        val assembled = LongText.assemblePrompt(typedText = messageText, pastedTexts = pastedTexts)
        val out = ArrayList<ByteArray>(assembled.pastedTextItems.size + nonMediaAttachments.size + 1)
        for (pastedItem in assembled.pastedTextItems) {
            out.add(ProtoWriter().apply { writeStringField(1, pastedItem) }.toByteArray())
        }
        val typedItemText = if (assembled.hasPastedTexts) assembled.typedText else messageText
        if (typedItemText.isNotEmpty()) {
            out.add(ProtoWriter().apply { writeStringField(1, typedItemText) }.toByteArray())
        }
        for (chip in nonMediaAttachments) {
            val uri = chip.targetUri ?: chip.label
            val scopeItem = when (chip.kind) {
                ComposerAttachmentChip.Kind.FOLDER -> {
                    val dirMsg = ProtoWriter().apply { writeStringField(5, uri) }.toByteArray()
                    ProtoWriter().apply { writeMessageField(2, dirMsg) }.toByteArray()
                }
                ComposerAttachmentChip.Kind.DIFF_QUOTE -> {
                    val flr = ProtoWriter().apply { writeStringField(1, uri) }.toByteArray()
                    ProtoWriter().apply { writeMessageField(10, flr) }.toByteArray()
                }
                ComposerAttachmentChip.Kind.CONVERSATION_MENTION -> {
                    val conv = ProtoWriter().apply {
                        writeStringField(1, uri)
                        writeStringField(2, chip.label)
                    }.toByteArray()
                    ProtoWriter().apply { writeMessageField(23, conv) }.toByteArray()
                }
                ComposerAttachmentChip.Kind.RULE_MENTION,
                ComposerAttachmentChip.Kind.PLUGIN_MENTION,
                ComposerAttachmentChip.Kind.SKILL,
                ComposerAttachmentChip.Kind.WORKFLOW -> {
                    // Direct Cloud OnePlatform proto has no dedicated rule/plugin scope message;
                    // preserve the typed mention cleanly as an explicit text context item instead of misclassifying it as a file.
                    val tag = when (chip.kind) {
                        ComposerAttachmentChip.Kind.RULE_MENTION -> "rule"
                        ComposerAttachmentChip.Kind.PLUGIN_MENTION -> "plugin"
                        ComposerAttachmentChip.Kind.SKILL -> "skill"
                        else -> "workflow"
                    }
                    out.add(ProtoWriter().apply { writeStringField(1, "[Attached $tag: ${chip.label}]") }.toByteArray())
                    ByteArray(0)
                }
                else -> {
                    val fileMsg = ProtoWriter().apply { writeStringField(5, uri) }.toByteArray()
                    ProtoWriter().apply { writeMessageField(1, fileMsg) }.toByteArray()
                }
            }
            if (scopeItem.isNotEmpty()) {
                out.add(ProtoWriter().apply { writeMessageField(2, scopeItem) }.toByteArray())
            }
        }
        return out
    }

    private fun encodeInlineMedia(attachments: List<ComposerAttachmentChip>): List<ByteArray> {
        val out = mutableListOf<ByteArray>()
        for (chip in attachments) {
            if (chip.isInlineTextCard) continue
            val b64 = chip.inlinePayload?.takeIf { it.isNotEmpty() } ?: continue
            val rawBytes = CloudRelayJspbCodec.decodeBase64Flexible(b64) ?: continue
            if (rawBytes.isEmpty()) continue
            val mime = chip.mimeType ?: when (chip.kind) {
                ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT -> "image/jpeg"
                ComposerAttachmentChip.Kind.PDF_DOCUMENT -> "application/pdf"
                ComposerAttachmentChip.Kind.AUDIO_CLIP -> "audio/m4a"
                ComposerAttachmentChip.Kind.VIDEO_CLIP -> "video/mp4"
                else -> "application/octet-stream"
            }
            val mediaMsg = ProtoWriter().apply {
                writeStringField(1, mime)
                writeBytesField(2, rawBytes)
                writeStringField(4, chip.label.takeIf { it.isNotBlank() })
            }.toByteArray()
            out.add(mediaMsg)
        }
        return out
    }

    public fun encodeHandleCascadeUserInteractionRequest(
        conversationId: String,
        payload: CascadeUserInteractionPayload,
    ): ByteArray {
        val interactionTrajectoryId = payload.trajectoryId?.trim()?.takeIf { it.isNotEmpty() } ?: conversationId
        val interactionBytes = ProtoWriter().apply {
            writeStringField(1, interactionTrajectoryId)
            writeInt32Field(2, payload.stepIndex, writeIfZero = true)
            val rc = payload.runCommand
            val perm = payload.permission
            val fp = payload.filePermission
            val qa = payload.askQuestion
            val confirm = payload.genericConfirm
            when {
                rc != null -> {
                    val sub = ProtoWriter().apply {
                        writeBoolField(1, rc.confirm)
                        writeStringField(2, rc.proposedCommandLine)
                        writeStringField(3, rc.submittedCommandLine)
                    }.toByteArray()
                    writeMessageField(5, sub, writeIfEmpty = true)
                }
                perm != null -> {
                    val grants = if (perm.grantPatterns.isNotEmpty() && perm.scope != "PERMISSION_SCOPE_ONCE") {
                        ProtoWriter().apply {
                            for (g in perm.grantPatterns) writeStringField(1, g)
                        }.toByteArray()
                    } else {
                        ByteArray(0)
                    }
                    val sub = ProtoWriter().apply {
                        writeBoolField(1, perm.allow)
                        writeInt32Field(2, permissionScopeEnumNumber(perm.scope))
                        writeMessageField(4, grants)
                    }.toByteArray()
                    writeMessageField(21, sub, writeIfEmpty = true)
                }
                fp != null -> {
                    val sub = ProtoWriter().apply {
                        writeBoolField(1, fp.allow)
                        writeInt32Field(2, permissionScopeEnumNumber(fp.scope))
                        writeStringField(3, fp.absolutePathUri)
                    }.toByteArray()
                    writeMessageField(19, sub, writeIfEmpty = true)
                }
                qa != null -> {
                    val respEntry = ProtoWriter().apply {
                        for (opt in qa.selectedOptions) writeStringField(4, opt)
                        writeStringField(5, qa.customResponse)
                    }.toByteArray()
                    val sub = ProtoWriter().apply {
                        writeMessageField(1, respEntry, writeIfEmpty = true)
                    }.toByteArray()
                    writeMessageField(22, sub, writeIfEmpty = true)
                }
                confirm != null -> {
                    val fieldNum = when (payload.kind) {
                        RequestedInteraction.MemberKind.DEPLOY -> 4
                        RequestedInteraction.MemberKind.OPEN_BROWSER_URL -> 6
                        RequestedInteraction.MemberKind.RUN_EXTENSION_CODE -> 7
                        RequestedInteraction.MemberKind.EXECUTE_BROWSER_JAVASCRIPT -> 8
                        RequestedInteraction.MemberKind.CAPTURE_BROWSER_SCREENSHOT -> 9
                        RequestedInteraction.MemberKind.CLICK_BROWSER_PIXEL -> 10
                        RequestedInteraction.MemberKind.BROWSER_ACTION -> 13
                        RequestedInteraction.MemberKind.OPEN_BROWSER_SETUP -> 14
                        RequestedInteraction.MemberKind.CONFIRM_BROWSER_SETUP -> 15
                        RequestedInteraction.MemberKind.SEND_COMMAND_INPUT -> 16
                        RequestedInteraction.MemberKind.READ_URL_CONTENT -> 17
                        RequestedInteraction.MemberKind.MCP -> 18
                        else -> 23 // approvalInteraction
                    }
                    val sub = if (payload.kind == RequestedInteraction.MemberKind.DEPLOY) {
                        ProtoWriter().apply { writeBoolField(1, !confirm) }.toByteArray()
                    } else {
                        ProtoWriter().apply { writeBoolField(1, confirm) }.toByteArray()
                    }
                    writeMessageField(fieldNum, sub, writeIfEmpty = true)
                }
            }
        }.toByteArray()

        return ProtoWriter().apply {
            writeStringField(1, conversationId)
            writeMessageField(2, interactionBytes)
        }.toByteArray()
    }

    public fun encodeCancelCascadeRequest(
        cascadeId: String,
        reason: String? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, cascadeId)
        writeStringField(2, reason)
    }.toByteArray()

    public fun encodeUpsertConversationConfigRequest(
        interactionId: String,
        pinned: Boolean? = null,
        archived: Boolean? = null,
        title: String? = null,
        markedAsUnread: Boolean? = null,
        lastUserViewTimeEpochMs: Long? = null,
        updateLastUserViewTime: Boolean = false,
    ): ByteArray {
        val paths = mutableListOf<String>()
        val cfgBytes = ProtoWriter().apply {
            writeStringField(1, interactionId)
            if (pinned != null) {
                writeBoolField(2, pinned)
                paths.add("pinned")
            }
            if (archived != null) {
                writeBoolField(3, archived)
                paths.add("archived")
            }
            if (title != null) {
                writeStringField(4, title)
                paths.add("title")
            }
            if (markedAsUnread != null) {
                // Verified against live `boq-jetski` `_.Hy.prototype.setMarkedAsUnread` (field 5).
                writeBoolField(5, markedAsUnread)
                paths.add("marked_as_unread")
            }
            if (updateLastUserViewTime || (lastUserViewTimeEpochMs != null && lastUserViewTimeEpochMs > 0L)) {
                // Verified against live `boq-jetski` `Bch`: OnePlatform server stamps
                // `last_user_view_time` from server time whenever `"last_user_view_time"` is in `update_mask`.
                paths.add("last_user_view_time")
            }
        }.toByteArray()
        val maskBytes = ProtoWriter().apply {
            for (p in paths) writeStringField(1, p)
        }.toByteArray()
        return ProtoWriter().apply {
            writeMessageField(1, cfgBytes)
            writeMessageField(2, maskBytes)
        }.toByteArray()
    }

    /**
     * Decodes server-stamped `config.last_user_view_time` (field 1 `_.Hy` -> field 6 `Timestamp`)
     * from `UpsertConversationConfigResponse` (`_.Olb`), matching live `boq-jetski` `Bch`.
     */
    public fun decodeUpsertConversationConfigResponse(data: ByteArray): Long? {
        val r = Reader(data)
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val cfgBytes = r.readLengthDelimited() ?: break
                val cr = Reader(cfgBytes)
                while (cr.hasRemaining) {
                    val (cf, cw) = cr.readTag() ?: break
                    if (cf == 6 && cw == 2) {
                        val tsBytes = cr.readLengthDelimited() ?: break
                        return decodeTimestampEpochMs(tsBytes)
                    } else {
                        cr.skipField(cw)
                    }
                }
            } else {
                r.skipField(wire)
            }
        }
        return null
    }

    public fun encodeDeleteConversationRequest(conversationId: String): ByteArray =
        ProtoWriter().apply {
            writeStringField(1, conversationId)
        }.toByteArray()

    /**
     * Encodes `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/DeleteAgentMessage` request
     * (verified from live `boq-jetski` descriptor `_.wv` / `_.ua(984)` & `_.ua(462)`):
     * - field 1 (`string`): `conversation_id`
     * - field 2 (`string`): `message_id`
     *
     * Note: Desktop `exa.language_server_pb.DeleteAgentMessageRequest` uses swapped fields
     * (`1: message_id`, `2: recipient`) over JSON Connect-RPC.
     */
    public fun encodeDeleteAgentMessageRequest(
        conversationId: String,
        messageId: String,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, conversationId)
        writeStringField(2, messageId)
    }.toByteArray()

    /**
     * Encodes `google.gca.aicode.v1alpha.RevertCascadeToStepRequest`:
     * - field 1 (`string`): `conversation_id`
     * - field 2 (`int32`): `step_index` (signed two's-complement varint; `-1` reverts step 0)
     * - field 3 (`bool`): `conversation_only`
     * - field 4 (`string`): `request_id`
     */
    public fun encodeRevertCascadeToStepRequest(
        conversationId: String,
        stepIndex: Int,
        conversationOnly: Boolean = false,
        requestId: String = "",
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, conversationId)
        writeInt32Field(2, stepIndex, writeIfZero = true)
        writeBoolField(3, conversationOnly)
        writeStringField(4, requestId)
    }.toByteArray()

    /**
     * Encodes `google.gca.aicode.v1alpha.ForkConversationRequest`:
     * - field 1 (`string`): `source_conversation_id`
     * - field 2 (`enum .exa.language_server_pb.ForkTarget`): `target`
     * - field 3 (`optional int32`): `fork_step_index`
     */
    public fun encodeForkConversationRequest(
        sourceConversationId: String,
        target: ForkConversationTarget = ForkConversationTarget.CURRENT_WORKSPACE,
        forkStepIndex: Int? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, sourceConversationId)
        if (target.protoValue != 0) {
            writeInt32Field(2, target.protoValue)
        }
        if (forkStepIndex != null && forkStepIndex >= 0) {
            writeInt32Field(3, forkStepIndex, writeIfZero = true)
        }
    }.toByteArray()

    /**
     * Decodes `google.gca.aicode.v1alpha.ForkConversationResponse`:
     * - field 1 (`string`): `new_conversation_id`
     * - field 2 (`string`): `new_workspace_uri`
     * - field 3 (`string`): `new_workspace_display_name`
     * - field 4 (`int32`): `forked_step_index`
     * - field 5 (`string`): `new_project_id`
     * - field 6 (`string`): `new_environment_id`
     * - field 7 (`repeated string`): `warnings`
     */
    public fun decodeForkConversationResponse(data: ByteArray): ForkConversationResult {
        val r = Reader(data)
        var newConversationId = ""
        var newWorkspaceUri = ""
        var newWorkspaceDisplayName = ""
        var forkedStepIndex = -1
        var newProjectId = ""
        var newEnvironmentId = ""
        val warnings = mutableListOf<String>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> newConversationId = r.readString().orEmpty()
                field == 2 && wire == 2 -> newWorkspaceUri = r.readString().orEmpty()
                field == 3 && wire == 2 -> newWorkspaceDisplayName = r.readString().orEmpty()
                field == 4 && wire == 0 -> forkedStepIndex = (r.readVarint() ?: 0UL).toInt()
                field == 5 && wire == 2 -> newProjectId = r.readString().orEmpty()
                field == 6 && wire == 2 -> newEnvironmentId = r.readString().orEmpty()
                field == 7 && wire == 2 -> r.readString()?.trim()?.takeIf { it.isNotEmpty() }?.let { warnings.add(it) }
                else -> r.skipField(wire)
            }
        }
        return ForkConversationResult(
            newCascadeId = newConversationId,
            newWorkspaceUri = newWorkspaceUri,
            newWorkspaceName = newWorkspaceDisplayName,
            forkedAtStepIndex = forkedStepIndex,
            newProjectId = newProjectId,
            newEnvironmentId = newEnvironmentId,
            warnings = warnings,
        )
    }

    /**
     * Encodes `google.gca.aicode.v1alpha.AskSideQuestionRequest`:
     * - field 1 (`string`): `conversation_id`
     * - field 2 (`string`): `question`
     * - field 3 (`enum`, optional): `model`
     */
    public fun encodeAskSideQuestionRequest(
        conversationId: String,
        question: String,
        modelEnumNumber: Int? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, conversationId)
        writeStringField(2, question)
        if (modelEnumNumber != null && modelEnumNumber > 0) {
            writeInt32Field(3, modelEnumNumber)
        }
    }.toByteArray()

    /**
     * Decodes `google.gca.aicode.v1alpha.AskSideQuestionResponse`:
     * - field 1 (`string`): `answer`
     */
    public fun decodeAskSideQuestionResponse(data: ByteArray): String {
        val r = Reader(data)
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                return r.readString().orEmpty()
            }
            r.skipField(wire)
        }
        return ""
    }

    /**
     * Encodes `ReadFileRequest` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
     * - field 1 (`string`): `uri`
     * - field 2 (`string`): `conversation_id`
     * - field 3 (`bool`): `user_initiated`
     * - field 4 (`int64`): `offset`
     */
    public fun encodeReadFileRequest(
        uri: String,
        conversationId: String = "",
        userInitiated: Boolean = true,
        offset: Long = 0L,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, uri)
        writeStringField(2, conversationId)
        writeBoolField(3, userInitiated)
        if (offset > 0L) {
            writeInt64Field(4, offset)
        }
    }.toByteArray()

    /**
     * Encodes `GetTurnDiffRequest` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
     * - field 1 (`string`): `conversation_id`
     * - field 2 (`uint32`): `step_index`
     * - field 3 (`bool`): `stats_only`
     * - field 4 (`repeated string`): `file_uris`
     */
    public fun encodeGetTurnDiffRequest(
        conversationId: String,
        stepIndex: Int? = null,
        statsOnly: Boolean = false,
        fileUris: List<String> = emptyList(),
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, conversationId)
        if (stepIndex != null && stepIndex > 0) {
            writeInt32Field(2, stepIndex)
        }
        if (statsOnly) {
            writeBoolField(3, true)
        }
        for (uri in fileUris) {
            if (uri.isNotEmpty()) {
                writeStringField(4, uri)
            }
        }
    }.toByteArray()

    public data class DecodedTurnFileDiff(
        public val uri: String,
        public val additions: Int = 0,
        public val deletions: Int = 0,
        public val originalContents: String = "",
        public val modifiedContents: String = "",
        public val isArtifactFile: Boolean = false,
    )

    public data class DecodedGetTurnDiffResponse(
        public val fileDiffs: List<DecodedTurnFileDiff> = emptyList(),
        public val totalAdditions: Int = 0,
        public val totalDeletions: Int = 0,
        public val turnStartIndex: Int = 0,
        public val turnEndIndexExclusive: Int = 0,
    )

    /**
     * Decodes `GetTurnDiffResponse` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
     * - field 1 (`map<string, FileDiffData>`): `file_diffs` (entry: #1 `key`, #2 `value`)
     *   - `FileDiffData`: #1 `additions`, #2 `deletions`, #3 `original_contents`, #4 `modified_contents`, #5 `is_artifact_file`
     * - field 2 (`int32`): `total_additions`
     * - field 3 (`int32`): `total_deletions`
     * - field 5 (`int32`): `turn_start_index`
     * - field 6 (`int32`): `turn_end_index_exclusive`
     */
    public fun decodeGetTurnDiffResponse(data: ByteArray): DecodedGetTurnDiffResponse {
        val r = Reader(data)
        val entries = mutableListOf<DecodedTurnFileDiff>()
        var totalAdditions = 0
        var totalDeletions = 0
        var turnStartIndex = 0
        var turnEndIndexExclusive = 0
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val entryBytes = r.readLengthDelimited() ?: continue
                    decodeTurnDiffMapEntry(entryBytes)?.let { entries.add(it) }
                }
                field == 2 && wire == 0 -> totalAdditions = r.readVarint()?.toInt() ?: 0
                field == 3 && wire == 0 -> totalDeletions = r.readVarint()?.toInt() ?: 0
                field == 5 && wire == 0 -> turnStartIndex = r.readVarint()?.toInt() ?: 0
                field == 6 && wire == 0 -> turnEndIndexExclusive = r.readVarint()?.toInt() ?: 0
                else -> r.skipField(wire)
            }
        }
        return DecodedGetTurnDiffResponse(
            fileDiffs = entries,
            totalAdditions = totalAdditions,
            totalDeletions = totalDeletions,
            turnStartIndex = turnStartIndex,
            turnEndIndexExclusive = turnEndIndexExclusive,
        )
    }

    private fun decodeTurnDiffMapEntry(data: ByteArray): DecodedTurnFileDiff? {
        val r = Reader(data)
        var key = ""
        var valueBytes: ByteArray? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> key = r.readString() ?: ""
                field == 2 && wire == 2 -> valueBytes = r.readLengthDelimited()
                else -> r.skipField(wire)
            }
        }
        if (key.isEmpty()) return null
        var additions = 0
        var deletions = 0
        var originalContents = ""
        var modifiedContents = ""
        var isArtifactFile = false
        if (valueBytes != null) {
            val vr = Reader(valueBytes)
            while (vr.hasRemaining) {
                val (vField, vWire) = vr.readTag() ?: break
                when {
                    vField == 1 && vWire == 0 -> additions = vr.readVarint()?.toInt() ?: 0
                    vField == 2 && vWire == 0 -> deletions = vr.readVarint()?.toInt() ?: 0
                    vField == 3 && vWire == 2 -> originalContents = vr.readString() ?: ""
                    vField == 4 && vWire == 2 -> modifiedContents = vr.readString() ?: ""
                    vField == 5 && vWire == 0 -> isArtifactFile = (vr.readVarint() ?: 0UL) != 0UL
                    else -> vr.skipField(vWire)
                }
            }
        }
        return DecodedTurnFileDiff(
            uri = key,
            additions = additions,
            deletions = deletions,
            originalContents = originalContents,
            modifiedContents = modifiedContents,
            isArtifactFile = isArtifactFile,
        )
    }

    /**
     * Encodes `GetTrajectoryFileDiffsRequest` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
     * - field 1 (`string`): `conversation_id`
     * - field 2 (`repeated string`): `file_uris`
     */
    public fun encodeGetTrajectoryFileDiffsRequest(
        conversationId: String,
        fileUris: List<String> = emptyList(),
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, conversationId)
        for (uri in fileUris) {
            if (uri.isNotEmpty()) {
                writeStringField(2, uri)
            }
        }
    }.toByteArray()

    public data class DecodedTrajectoryFileDiff(
        public val uri: String,
        public val originalContent: String = "",
        public val modifiedContent: String = "",
        public val isArtifactFile: Boolean = false,
        public val isKnowledgeFile: Boolean = false,
        public val isNoop: Boolean = false,
        public val firstTouchedStepIndex: Int? = null,
        public val lastTouchedStepIndex: Int? = null,
    )

    public data class DecodedGetTrajectoryFileDiffsResponse(
        public val diffs: List<DecodedTrajectoryFileDiff> = emptyList(),
        public val unavailableUris: List<String> = emptyList(),
    )

    /**
     * Decodes `GetTrajectoryFileDiffsResponse` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
     * - field 1 (`repeated TrajectoryFileDiff`): `diffs`
     * - field 2 (`repeated string`): `unavailable_uris`
     */
    public fun decodeGetTrajectoryFileDiffsResponse(data: ByteArray): DecodedGetTrajectoryFileDiffsResponse {
        val r = Reader(data)
        val diffs = mutableListOf<DecodedTrajectoryFileDiff>()
        val unavailable = mutableListOf<String>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val itemBytes = r.readLengthDelimited() ?: continue
                    decodeTrajectoryFileDiff(itemBytes)?.let { diffs.add(it) }
                }
                field == 2 && wire == 2 -> {
                    r.readString()?.takeIf { it.isNotEmpty() }?.let { unavailable.add(it) }
                }
                else -> r.skipField(wire)
            }
        }
        return DecodedGetTrajectoryFileDiffsResponse(
            diffs = diffs,
            unavailableUris = unavailable,
        )
    }

    /**
     * Decodes `exa.cortex_pb.TrajectoryFileDiff`:
     * - field 1 (`string`): `uri`
     * - field 2 (`string`): `original_content`
     * - field 3 (`string`): `modified_content`
     * - field 4 (`bool`): `is_artifact_file`
     * - field 5 (`bool`): `is_knowledge_file`
     * - field 8 (`uint32`): `first_touched_step_index`
     * - field 9 (`uint32`): `last_touched_step_index`
     * - field 10 (`bool`): `is_noop`
     */
    internal fun decodeTrajectoryFileDiff(data: ByteArray): DecodedTrajectoryFileDiff? {
        val r = Reader(data)
        var uri = ""
        var originalContent = ""
        var modifiedContent = ""
        var isArtifactFile = false
        var isKnowledgeFile = false
        var isNoop = false
        var firstTouchedStepIndex: Int? = null
        var lastTouchedStepIndex: Int? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> uri = r.readString() ?: ""
                field == 2 && wire == 2 -> originalContent = r.readString() ?: ""
                field == 3 && wire == 2 -> modifiedContent = r.readString() ?: ""
                field == 4 && wire == 0 -> isArtifactFile = (r.readVarint() ?: 0UL) != 0UL
                field == 5 && wire == 0 -> isKnowledgeFile = (r.readVarint() ?: 0UL) != 0UL
                field == 8 && wire == 0 -> firstTouchedStepIndex = r.readVarint()?.toInt()
                field == 9 && wire == 0 -> lastTouchedStepIndex = r.readVarint()?.toInt()
                field == 10 && wire == 0 -> isNoop = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }
        val cleanUri = uri.trim()
        if (cleanUri.isEmpty()) return null
        return DecodedTrajectoryFileDiff(
            uri = cleanUri,
            originalContent = originalContent,
            modifiedContent = modifiedContent,
            isArtifactFile = isArtifactFile,
            isKnowledgeFile = isKnowledgeFile,
            isNoop = isNoop,
            firstTouchedStepIndex = firstTouchedStepIndex,
            lastTouchedStepIndex = lastTouchedStepIndex,
        )
    }

    public data class DecodedReadFileResponse(
        public val content: ByteArray,
        public val truncated: Boolean,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is DecodedReadFileResponse) return false
            return content.contentEquals(other.content) && truncated == other.truncated
        }

        override fun hashCode(): Int = 31 * content.contentHashCode() + truncated.hashCode()
    }

    /**
     * Decodes `ReadFileResponse`:
     * - field 1 (`bytes`): `content`
     * - field 3 (`bool`): `truncated`
     */
    public fun decodeReadFileResponse(data: ByteArray): DecodedReadFileResponse {
        val r = Reader(data)
        val chunks = mutableListOf<ByteArray>()
        var totalSize = 0
        var truncated = false
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val bytes = r.readLengthDelimited()
                    if (bytes != null && bytes.isNotEmpty()) {
                        chunks.add(bytes)
                        totalSize += bytes.size
                    }
                }
                field == 3 && wire == 0 -> truncated = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }
        val merged = if (chunks.size == 1) {
            chunks[0]
        } else {
            ByteArray(totalSize).also { out ->
                var pos = 0
                for (c in chunks) {
                    c.copyInto(out, pos)
                    pos += c.size
                }
            }
        }
        return DecodedReadFileResponse(content = merged, truncated = truncated)
    }

    // MARK: - 4b. Direct Cloud Swarm (`GetSwarmOverview`, `ListSwarmMembers`, `ListSwarmMessages`)

    public data class DecodedSwarmOverview(
        public val swarmId: String,
        public val title: String,
        public val isActive: Boolean,
        public val headSeq: Long,
        public val coordinatorConversationId: String?,
        public val channels: List<String>,
        public val workingMembers: Long,
        public val waitingMembers: Long,
    )

    public data class DecodedSwarmMembersPage(
        public val members: List<SwarmMemberItem>,
        public val nextPageToken: String,
    )

    public data class DecodedSwarmMessagesPage(
        public val posts: List<SwarmBoardPost>,
        public val nextPageToken: String,
        public val headSeq: Long,
    )

    /**
     * Encodes `GetSwarmOverviewRequest` (`google.gca.aicode.v1*.JetskiRemoteAgentProxyService`):
     * - field 1 (`string`): `swarm_id`
     * - field 2 (`int32`): `pod_page_size`
     * - field 3 (`string`): `pod_page_token`
     * - field 4 (`bool`): `include_vms`
     */
    public fun encodeGetSwarmOverviewRequest(
        swarmId: String,
        podPageSize: Int = 20,
        podPageToken: String? = null,
        includeVms: Boolean = false,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, swarmId)
        if (podPageSize > 0) writeInt32Field(2, podPageSize)
        writeStringField(3, podPageToken)
        writeBoolField(4, includeVms)
    }.toByteArray()

    /**
     * Decodes `GetSwarmOverviewResponse`:
     * - field 1 (`string`): `swarm_id`
     * - field 4 (`string`): `title`
     * - field 5 (`enum SwarmState`): 1=ACTIVE, 2=CLOSED
     * - field 7 (`int64`): `head_seq`
     * - field 8 (`string`): `coordinator_conversation_id`
     * - field 14 (`repeated SwarmChannelSummary`): field 1 = `name`
     * - field 22 (`int64`): `working_members`
     * - field 23 (`int64`): `waiting_members`
     */
    public fun decodeGetSwarmOverviewResponse(data: ByteArray): DecodedSwarmOverview? {
        if (data.isEmpty()) return null
        val r = Reader(data)
        var swarmId = ""
        var title = ""
        var stateRaw = 0
        var headSeq = 0L
        var coordinatorConvId: String? = null
        val channels = mutableListOf<String>()
        var workingMembers = 0L
        var waitingMembers = 0L
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> swarmId = r.readString().orEmpty()
                field == 4 && wire == 2 -> title = r.readString().orEmpty()
                field == 5 && wire == 0 -> stateRaw = r.readVarint()?.toInt() ?: 0
                field == 7 && wire == 0 -> headSeq = r.readVarint()?.toLong() ?: 0L
                field == 8 && wire == 2 -> coordinatorConvId = r.readString()?.takeIf { it.isNotBlank() }
                field == 14 && wire == 2 -> {
                    r.readLengthDelimited()?.let { chBytes ->
                        val cr = Reader(chBytes)
                        while (cr.hasRemaining) {
                            val (cf, cw) = cr.readTag() ?: break
                            if (cf == 1 && cw == 2) {
                                cr.readString()?.trim()?.takeIf { it.isNotEmpty() }?.let { channels.add(it) }
                            } else {
                                cr.skipField(cw)
                            }
                        }
                    }
                }
                field == 22 && wire == 0 -> workingMembers = r.readVarint()?.toLong() ?: 0L
                field == 23 && wire == 0 -> waitingMembers = r.readVarint()?.toLong() ?: 0L
                else -> r.skipField(wire)
            }
        }
        if (swarmId.isEmpty() && title.isEmpty() && coordinatorConvId == null && channels.isEmpty()) {
            return null
        }
        return DecodedSwarmOverview(
            swarmId = swarmId,
            title = title,
            isActive = stateRaw != 2,
            headSeq = headSeq,
            coordinatorConversationId = coordinatorConvId,
            channels = channels.distinct(),
            workingMembers = workingMembers,
            waitingMembers = waitingMembers,
        )
    }

    /**
     * Encodes `ListSwarmMembersRequest`:
     * - field 1 (`string`): `swarm_id`
     * - field 2 (`int32`): `page_size`
     * - field 3 (`string`): `page_token`
     */
    public fun encodeListSwarmMembersRequest(
        swarmId: String,
        pageSize: Int = 50,
        pageToken: String? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, swarmId)
        if (pageSize > 0) writeInt32Field(2, pageSize)
        writeStringField(3, pageToken)
    }.toByteArray()

    /**
     * Decodes `ListSwarmMembersResponse`:
     * - field 1 (`repeated SwarmMemberSummary`):
     *   name=1, role=2 (1=COORDINATOR, 2=WORKER), model=3, conversation_id=4,
     *   phase=5 (1=STARTING, 2=RUNNING, 3=FAILED, 4=KILLED), wake_mode=8 (1=WORKING, 2=MENTIONS, 3=ANYTHING)
     * - field 2 (`string`): `next_page_token`
     */
    public fun decodeListSwarmMembersResponse(data: ByteArray): DecodedSwarmMembersPage {
        if (data.isEmpty()) return DecodedSwarmMembersPage(emptyList(), "")
        val r = Reader(data)
        val members = mutableListOf<SwarmMemberItem>()
        var nextPageToken = ""
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    r.readLengthDelimited()?.let { memberBytes ->
                        decodeSwarmMemberSummary(memberBytes)?.let { members.add(it) }
                    }
                }
                field == 2 && wire == 2 -> nextPageToken = r.readString().orEmpty()
                else -> r.skipField(wire)
            }
        }
        return DecodedSwarmMembersPage(members = members, nextPageToken = nextPageToken)
    }

    private fun decodeSwarmMemberSummary(data: ByteArray): SwarmMemberItem? {
        val r = Reader(data)
        var name = ""
        var roleRaw = 0
        var modelRaw = ""
        var conversationId: String? = null
        var phaseRaw = 0
        var wakeModeRaw = 0
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> name = r.readString().orEmpty().trim()
                field == 2 && wire == 0 -> roleRaw = r.readVarint()?.toInt() ?: 0
                field == 3 && wire == 2 -> modelRaw = r.readString().orEmpty().trim()
                field == 4 && wire == 2 -> conversationId = r.readString()?.trim()?.takeIf { it.isNotEmpty() }
                field == 5 && wire == 0 -> phaseRaw = r.readVarint()?.toInt() ?: 0
                field == 8 && wire == 0 -> wakeModeRaw = r.readVarint()?.toInt() ?: 0
                else -> r.skipField(wire)
            }
        }
        if (name.isEmpty()) return null
        val role = when (roleRaw) {
            1 -> "Coordinator"
            2 -> "Worker"
            else -> if (name.equals("coordinator", ignoreCase = true)) "Coordinator" else "Worker"
        }
        val wakeMode = when (wakeModeRaw) {
            1 -> "working"
            2 -> "mentions"
            3 -> "anything"
            else -> null
        }
        val status = when (phaseRaw) {
            4 -> CortexStepStatus.CANCELLED // KILLED
            3 -> CortexStepStatus.ERROR // FAILED
            1 -> CortexStepStatus.IN_PROGRESS // STARTING
            2 -> when (wakeModeRaw) {
                2, 3 -> CortexStepStatus.WAITING
                else -> CortexStepStatus.IN_PROGRESS
            }
            else -> CortexStepStatus.DONE
        }
        return SwarmMemberItem(
            name = name,
            role = role,
            status = status,
            currentTask = null,
            modelLabel = SwarmBoardFileCodec.humanModelLabel(modelRaw),
            conversationId = conversationId,
            wakeMode = wakeMode,
        )
    }

    /**
     * Encodes `ListSwarmMessagesRequest`:
     * - field 1 (`string`): `swarm_id`
     * - field 2 (`int32`): `page_size`
     * - field 3 (`string`): `page_token`
     * - field 4 (`enum SwarmChannelFilterMode`): 1=ALL, 2=DEFAULT_MAIN, 3=TOPIC
     * - field 5 (`string`): `channel_name`
     */
    public fun encodeListSwarmMessagesRequest(
        swarmId: String,
        pageSize: Int = 100,
        pageToken: String? = null,
        channelFilterMode: Int = 1,
        channelName: String? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, swarmId)
        if (pageSize > 0) writeInt32Field(2, pageSize)
        writeStringField(3, pageToken)
        if (channelFilterMode > 0) writeInt32Field(4, channelFilterMode)
        writeStringField(5, channelName)
    }.toByteArray()

    /**
     * Decodes `ListSwarmMessagesResponse`:
     * - field 1 (`repeated SwarmBoardMessage`):
     *   seq=1, author=2, channel=3, is_default_channel=4, text=5, create_time=6, kind=7, mentions=8, ref=9
     * - field 2 (`string`): `next_page_token`
     * - field 3 (`int64`): `head_seq`
     */
    public fun decodeListSwarmMessagesResponse(
        data: ByteArray,
    ): DecodedSwarmMessagesPage {
        if (data.isEmpty()) return DecodedSwarmMessagesPage(emptyList(), "", 0L)
        val r = Reader(data)
        val posts = mutableListOf<SwarmBoardPost>()
        var nextPageToken = ""
        var headSeq = 0L
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    r.readLengthDelimited()?.let { msgBytes ->
                        decodeSwarmBoardMessage(msgBytes)?.let { posts.add(it) }
                    }
                }
                field == 2 && wire == 2 -> nextPageToken = r.readString().orEmpty()
                field == 3 && wire == 0 -> headSeq = r.readVarint()?.toLong() ?: 0L
                else -> r.skipField(wire)
            }
        }
        return DecodedSwarmMessagesPage(
            posts = posts.sortedBy { it.seq },
            nextPageToken = nextPageToken,
            headSeq = headSeq,
        )
    }

    private fun decodeSwarmBoardMessage(data: ByteArray): SwarmBoardPost? {
        val r = Reader(data)
        var seq = 0L
        var author = ""
        var channel = ""
        var text = ""
        var createdAtMs = 0L
        var kindRaw = 0
        val mentions = mutableListOf<String>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 0 -> seq = r.readVarint()?.toLong() ?: 0L
                field == 2 && wire == 2 -> author = r.readString().orEmpty().trim()
                field == 3 && wire == 2 -> channel = r.readString().orEmpty().trim()
                field == 5 && wire == 2 -> text = r.readString().orEmpty()
                field == 6 && wire == 2 -> createdAtMs = r.readLengthDelimited()?.let { decodeTimestampEpochMs(it) } ?: 0L
                field == 7 && wire == 0 -> kindRaw = r.readVarint()?.toInt() ?: 0
                field == 8 && wire == 2 -> r.readString()?.trim()?.removePrefix("@")?.takeIf { it.isNotEmpty() }?.let { mentions.add(it) }
                else -> r.skipField(wire)
            }
        }
        if (text.isBlank()) return null
        val resolvedMentions = if (mentions.isNotEmpty()) mentions.distinct() else SwarmBoardFileCodec.extractMentions(text)
        val kind = when (kindRaw) {
            2 -> "brief"
            3 -> "control"
            else -> "post"
        }
        return SwarmBoardPost(
            id = if (seq > 0L) "seq-$seq" else "msg-${author.lowercase()}-${createdAtMs}",
            author = author.ifEmpty { "coordinator" },
            channel = channel.ifEmpty { "general" },
            body = text,
            seq = seq,
            mentions = resolvedMentions,
            kind = kind,
            createdAtEpochMs = createdAtMs,
        )
    }

    // MARK: - 5. Direct Cloud Streaming (`StreamAgentStateUpdates`) & OnePlatform `PbStreamParser`

    public fun encodeStreamAgentStateUpdatesRequest(
        conversationId: String,
        trajectoryVerbosity: Int = 2,
        resumeToken: String? = null,
        startIndex: Int? = null,
        endIndexExclusive: Int? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, conversationId)
        if (startIndex != null || endIndexExclusive != null) {
            val bounds = ProtoWriter().apply {
                if (startIndex != null && startIndex > 0) writeInt32Field(1, startIndex)
                if (endIndexExclusive != null && endIndexExclusive > 0) writeInt32Field(2, endIndexExclusive)
            }.toByteArray()
            writeMessageField(3, bounds)
        }
        if (trajectoryVerbosity > 0) writeInt32Field(4, trajectoryVerbosity)
        writeStringField(5, resumeToken)
    }.toByteArray()

    public data class DecodedStreamAgentStateResponse(
        public val update: ProtobufStepCodec.DecodedAgentStateUpdate?,
        public val resumeToken: String,
        public val replayingSnapshot: Boolean,
    )

    public fun decodeStreamAgentStateUpdatesResponse(
        data: ByteArray,
        cascadeId: String,
    ): DecodedStreamAgentStateResponse {
        val r = Reader(data)
        var update: ProtobufStepCodec.DecodedAgentStateUpdate? = null
        var resumeToken = ""
        var replayingSnapshot = false
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    update = ProtobufStepCodec.decodeAgentStateUpdate(sub, cascadeId)
                }
                field == 2 && wire == 2 -> resumeToken = r.readString().orEmpty()
                field == 5 && wire == 0 -> replayingSnapshot = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }
        return DecodedStreamAgentStateResponse(
            update = update,
            resumeToken = resumeToken,
            replayingSnapshot = replayingSnapshot,
        )
    }

    public data class DirectCloudModelOption(
        public val modelEnum: Int,
        public val modelProtoName: String,
        public val displayName: String,
        public val description: String,
        public val isDefault: Boolean,
        public val remainingFraction: Double? = null,
        public val resetTimeEpochMs: Long? = null,
        public val modelIdString: String? = null,
    )

    public data class DecodedDirectCloudModels(
        public val options: List<DirectCloudModelOption>,
        public val groupedModels: List<CascadeModelConfig>,
        public val validModelIds: Set<String>,
        public val defaultModelId: String?,
    )

    /**
     * Encodes `google.gca.aicode.v1alpha.ListAvailableModelsRequest` (`execution_identity = 1`).
     */
    public fun encodeListAvailableModelsRequest(executionIdentity: String? = null): ByteArray =
        ProtoWriter().apply {
            writeStringField(1, executionIdentity?.trim())
        }.toByteArray()

    /**
     * Decodes `google.gca.aicode.v1alpha.ListAvailableModelsResponse` (`repeated ModelOption models = 1`)
     * into both raw options and grouped [CascadeModelConfig] families ready for the model picker.
     */
    public fun decodeListAvailableModelsResponse(data: ByteArray): DecodedDirectCloudModels {
        val r = Reader(data)
        val options = mutableListOf<DirectCloudModelOption>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: continue
                decodeDirectCloudModelOption(sub)?.let { options.add(it) }
            } else {
                r.skipField(wire)
            }
        }
        return buildGroupedDirectCloudModels(options)
    }

    private fun decodeDirectCloudModelOption(data: ByteArray): DirectCloudModelOption? {
        val r = Reader(data)
        var modelEnum = 0
        var displayName = ""
        var description = ""
        var isDefault = false
        var remainingFraction: Double? = null
        var resetTimeEpochMs: Long? = null
        var modelIdString: String? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 0 -> modelEnum = r.readVarint()?.toInt() ?: 0
                field == 2 && wire == 2 -> displayName = r.readString()?.trim().orEmpty()
                field == 3 && wire == 2 -> description = r.readString()?.trim().orEmpty()
                field == 4 && wire == 0 -> isDefault = (r.readVarint() ?: 0UL) != 0UL
                field == 5 && wire == 2 -> {
                    val qBytes = r.readLengthDelimited() ?: continue
                    val qr = Reader(qBytes)
                    while (qr.hasRemaining) {
                        val (qf, qw) = qr.readTag() ?: break
                        when {
                            qf == 1 && qw == 5 -> remainingFraction = qr.readFloat()?.toDouble()
                            qf == 2 && qw == 2 -> {
                                val ts = qr.readLengthDelimited()
                                if (ts != null) resetTimeEpochMs = decodeTimestampEpochMs(ts)
                            }
                            else -> qr.skipField(qw)
                        }
                    }
                }
                field == 6 && wire == 2 -> modelIdString = r.readString()?.trim()?.takeIf { it.isNotEmpty() }
                else -> r.skipField(wire)
            }
        }
        if (modelEnum <= 0 || !ProtobufStepCodec.isValidDirectOnePlatformModelEnum(modelEnum)) return null
        val protoName = ProtobufStepCodec.modelEnumName(modelEnum) ?: return null
        val resolvedName = displayName.ifEmpty { modelIdString ?: protoName }
        return DirectCloudModelOption(
            modelEnum = modelEnum,
            modelProtoName = protoName,
            displayName = resolvedName,
            description = description,
            isDefault = isDefault,
            remainingFraction = remainingFraction,
            resetTimeEpochMs = resetTimeEpochMs,
            modelIdString = modelIdString,
        )
    }

    private fun buildGroupedDirectCloudModels(options: List<DirectCloudModelOption>): DecodedDirectCloudModels {
        if (options.isEmpty()) {
            return DecodedDirectCloudModels(
                options = emptyList(),
                groupedModels = emptyList(),
                validModelIds = emptySet(),
                defaultModelId = null,
            )
        }
        val validIds = linkedSetOf<String>()
        var explicitDefaultId: String? = null
        val rawEntries = mutableListOf<CascadeModelConfig.RawModelVariantEntry>()
        for (opt in options) {
            if (!validIds.add(opt.modelProtoName)) continue
            if (opt.isDefault && explicitDefaultId == null) {
                explicitDefaultId = opt.modelProtoName
            }
            val lower = opt.displayName.lowercase()
            val isOrchestrator = lower.contains("orchestrator")
            val supportsThinking = lower.contains("thinking") ||
                lower.contains("neon") ||
                lower.contains("carbon") ||
                lower.contains("argon") ||
                lower.contains("hydrogen") ||
                lower.contains("opus")
            val parsedEffort = CascadeModelConfig.stripEffortSuffix(opt.displayName)?.effort
                ?: when {
                    lower.contains("xhigh") || lower.contains("extra") -> ThinkingEffortLevel.EXTRA
                    lower.contains("low") -> ThinkingEffortLevel.LOW
                    lower.contains("medium") || lower.contains("med") -> ThinkingEffortLevel.MEDIUM
                    else -> ThinkingEffortLevel.HIGH
                }
            val cleanDesc = opt.description.takeIf { it.isNotEmpty() && !CascadeModelConfig.isGenericBadgeLabel(it) }
            val quotaSuffix = opt.remainingFraction?.let { frac ->
                val pct = (frac.coerceIn(0.0, 1.0) * 100.0).toInt()
                "$pct% left"
            }
            val baseSubtitle = cleanDesc ?: CascadeModelConfig.descriptiveSubtitle(opt.displayName)
            val fullSubtitle = quotaSuffix?.let { "$baseSubtitle · $it" } ?: baseSubtitle
            val cfg = CascadeModelConfig(
                modelId = opt.modelProtoName,
                displayName = opt.displayName,
                subtitle = fullSubtitle,
                supportsThinking = supportsThinking,
                isThinkingEnabled = supportsThinking,
                thinkingEffort = parsedEffort,
                isDefault = opt.isDefault,
                isOrchestrator = isOrchestrator,
                supportedEfforts = emptyList(),
                isModelAlias = false,
                isDisabled = false,
            )
            rawEntries.add(
                CascadeModelConfig.RawModelVariantEntry(
                    config = cfg,
                    rawDescription = cleanDesc,
                    quotaSuffix = quotaSuffix,
                    isRecommended = opt.isDefault,
                    explicitSupportedEfforts = null,
                ),
            )
        }
        val grouped = CascadeModelConfig.groupEffortVariants(rawEntries, defaultModelId = explicitDefaultId)
        val defaultId = explicitDefaultId ?: grouped.firstOrNull { !it.isDisabled }?.modelId
        return DecodedDirectCloudModels(
            options = options,
            groupedModels = grouped,
            validModelIds = validIds,
            defaultModelId = defaultId,
        )
    }

    public data class DecodedRpcStatus(
        public val code: Int,
        public val message: String,
    )

    public fun decodeGoogleRpcStatus(data: ByteArray): DecodedRpcStatus {
        val r = Reader(data)
        var code = 0
        var message = ""
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 0 -> code = r.readVarint()?.toInt() ?: 0
                field == 2 && wire == 2 -> message = r.readString().orEmpty()
                else -> r.skipField(wire)
            }
        }
        return DecodedRpcStatus(code = code, message = message)
    }

    /**
     * Incremental Google OnePlatform `application/x-protobuf` server-stream parser (`PbStreamParser`).
     * Wire format is a sequence of length-delimited `StreamBody` fields:
     * - tag 1 (`0x0A`): response message payload
     * - tag 2 (`0x12`): trailing `google.rpc.Status`
     * - tag 15 (`0x7A`): padding/keepalive frame (ignored)
     */
    public class PbStreamFrameParser {
        public sealed interface Frame {
            public data class Message(val payload: ByteArray) : Frame
            public data class Status(val status: DecodedRpcStatus) : Frame
        }

        private var state: Int = 0 // 0=INIT, 1=LENGTH, 2=MESSAGE, 3=INVALID
        private var currentTag: Int = 0
        private var currentLength: Int = 0
        private var lengthBytesRead: Int = 0
        private var messageBuffer: ByteArray = ByteArray(0)
        private var messageBytesRead: Int = 0

        public val isInvalid: Boolean get() = state == 3

        public fun feed(chunk: ByteArray, length: Int = chunk.size): List<Frame> {
            if (length <= 0 || state == 3) return emptyList()
            val out = mutableListOf<Frame>()
            var i = 0
            while (i < length) {
                val b = chunk[i].toInt() and 0xFF
                when (state) {
                    0 -> { // INIT: single-byte tag
                        if ((b and 0x80) != 0 || (b and 0x07) != 2) {
                            state = 3
                            return out
                        }
                        val fieldNum = b ushr 3
                        if (fieldNum != 1 && fieldNum != 2 && fieldNum != 15) {
                            state = 3
                            return out
                        }
                        currentTag = fieldNum
                        currentLength = 0
                        lengthBytesRead = 0
                        state = 1
                    }
                    1 -> { // LENGTH: varint
                        lengthBytesRead += 1
                        if (lengthBytesRead == 5 && (b and 0xF0) != 0) {
                            state = 3
                            return out
                        }
                        currentLength = currentLength or ((b and 0x7F) shl ((lengthBytesRead - 1) * 7))
                        if ((b and 0x80) == 0) {
                            if (currentLength < 0 || currentLength > 64 * 1024 * 1024) {
                                state = 3
                                return out
                            }
                            if (currentLength == 0) {
                                emitCurrent(out)
                                state = 0
                            } else {
                                messageBuffer = ByteArray(currentLength)
                                messageBytesRead = 0
                                state = 2
                            }
                        }
                    }
                    2 -> { // MESSAGE payload copy
                        val needed = currentLength - messageBytesRead
                        val avail = length - i
                        val toCopy = minOf(needed, avail)
                        chunk.copyInto(messageBuffer, destinationOffset = messageBytesRead, startIndex = i, endIndex = i + toCopy)
                        messageBytesRead += toCopy
                        i += toCopy - 1
                        if (messageBytesRead == currentLength) {
                            emitCurrent(out)
                            state = 0
                        }
                    }
                    else -> return out
                }
                i += 1
            }
            return out
        }

        private fun emitCurrent(out: MutableList<Frame>) {
            when (currentTag) {
                1 -> out.add(Frame.Message(messageBuffer))
                2 -> out.add(Frame.Status(decodeGoogleRpcStatus(messageBuffer)))
                15 -> { /* padding/keepalive */ }
            }
            messageBuffer = ByteArray(0)
            messageBytesRead = 0
            currentLength = 0
        }
    }

    // MARK: - Helpers

    internal fun shortModelBadge(protoModel: String): String {
        val upper = protoModel.uppercase()
        return when {
            upper.contains("FLASH") -> "Flash"
            upper.contains("SONNET") -> "Sonnet"
            upper.contains("OPUS") -> "Opus"
            upper.contains("PRO") || upper.contains("M37") || upper.contains("M36") -> "Pro"
            else -> "Cloud"
        }
    }

    internal fun humanCronSummary(cron: String): String {
        val rawTokens = cron.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val parts = if (rawTokens.firstOrNull()?.let { it.startsWith("CRON_TZ=") || it.startsWith("TZ=") } == true) {
            rawTokens.drop(1)
        } else {
            rawTokens
        }
        if (parts.size < 5) return cron.ifEmpty { "Scheduled" }
        val min = parts[0]
        val hour = parts[1]
        val dow = parts[4]
        if (hour == "*" && min.all { it.isDigit() }) {
            return if (min == "0") "Hourly" else "Hourly :${min.padStart(2, '0')}"
        }
        val timeStr = if (hour.all { it.isDigit() } && min.all { it.isDigit() }) {
            "${hour.padStart(2, '0')}:${min.padStart(2, '0')}"
        } else {
            return parts.take(5).joinToString(" ")
        }
        return when (dow) {
            "*" -> "Daily $timeStr"
            "1-5" -> "Weekdays $timeStr"
            "0,6", "6,0" -> "Weekends $timeStr"
            else -> "Scheduled $timeStr"
        }
    }

    internal fun extractCronTimeLabel(cron: String): String {
        val rawTokens = cron.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val parts = if (rawTokens.firstOrNull()?.let { it.startsWith("CRON_TZ=") || it.startsWith("TZ=") } == true) {
            rawTokens.drop(1)
        } else {
            rawTokens
        }
        if (parts.size < 5) return ""
        val min = parts[0].toIntOrNull() ?: return ""
        val hour = parts[1].toIntOrNull() ?: return ""
        if (hour !in 0..23 || min !in 0..59) return ""
        val amPm = if (hour < 12) "AM" else "PM"
        val hour12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        return "$hour12:${min.toString().padStart(2, '0')} $amPm"
    }

    // =========================================================================
    // Cloud Remote Plugins (`ListPlugins` & `ListInstalledPlugins`)
    // =========================================================================

    public data class DecodedCloudPluginConnection(
        public val connectionId: String,
        /** `0 = STATE_UNSPECIFIED`, `1 = CONNECTED`, `2 = EXPIRED` */
        public val state: Int,
        public val account: String,
        public val isDefault: Boolean,
    )

    public data class DecodedCloudPluginSkill(
        public val name: String,
        public val description: String,
        public val disableSlashCommand: Boolean,
    )

    public data class DecodedCloudPluginInfo(
        public val pluginId: String,
        public val displayName: String,
        public val version: String,
        public val description: String,
        public val logoUri: String,
        public val authRequired: Boolean,
        public val connections: List<DecodedCloudPluginConnection>,
        public val authorizeUri: String,
        public val connectUri: String,
        public val authorName: String,
        public val skills: List<DecodedCloudPluginSkill>,
        public val mcpServerCount: Int,
        public val remoteInstalled: Boolean?,
        public val hasHooks: Boolean,
        public val singleAccount: Boolean,
    )

    public data class DecodedCloudInstalledPlugin(
        public val name: String,
        public val displayName: String,
        public val description: String,
        public val disabled: Boolean,
        public val forceDisabled: Boolean,
        public val disabledReason: String,
        public val isBuiltIn: Boolean,
        public val authRequired: Boolean,
        public val authorizeUri: String,
        public val connectUri: String,
        public val isAuthenticated: Boolean,
        public val skillCount: Int,
        public val agentCount: Int,
        public val mcpServerCount: Int,
        public val ruleCount: Int,
        public val hasHooks: Boolean,
    )

    /**
     * Encodes `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/ListPlugins` request:
     * - field 1 (`string`): `return_to_app` (optional)
     */
    public fun encodeListPluginsRequest(returnToApp: String = ""): ByteArray = ProtoWriter().apply {
        val cleaned = returnToApp.trim()
        if (cleaned.isNotEmpty()) {
            writeStringField(1, cleaned)
        }
    }.toByteArray()

    /**
     * Decodes `ListPluginsResponse` (`repeated PluginInfo plugins = 1`).
     */
    public fun decodeListPluginsResponse(data: ByteArray): List<DecodedCloudPluginInfo> {
        val r = Reader(data)
        val out = mutableListOf<DecodedCloudPluginInfo>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: continue
                decodeCloudPluginInfo(sub)?.let { out.add(it) }
            } else {
                r.skipField(wire)
            }
        }
        return out
    }

    private fun decodeCloudPluginInfo(data: ByteArray): DecodedCloudPluginInfo? {
        val r = Reader(data)
        var pluginId = ""
        var displayName = ""
        var version = ""
        var description = ""
        var logoUri = ""
        var authRequired = false
        val connections = mutableListOf<DecodedCloudPluginConnection>()
        var authorizeUri = ""
        var connectUri = ""
        var authorName = ""
        val skills = mutableListOf<DecodedCloudPluginSkill>()
        var mcpServerCount = 0
        var remoteInstalled: Boolean? = null
        var hasHooks = false
        var singleAccount = false

        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> pluginId = r.readString()?.trim().orEmpty()
                field == 2 && wire == 2 -> displayName = r.readString()?.trim().orEmpty()
                field == 3 && wire == 2 -> version = r.readString()?.trim().orEmpty()
                field == 4 && wire == 2 -> description = r.readString()?.trim().orEmpty()
                field == 5 && wire == 2 -> logoUri = r.readString()?.trim().orEmpty()
                field == 6 && wire == 0 -> authRequired = (r.readVarint() ?: 0UL) != 0UL
                field == 7 && wire == 2 -> {
                    r.readLengthDelimited()?.let { connections.add(decodeCloudPluginConnection(it)) }
                }
                field == 8 && wire == 2 -> authorizeUri = r.readString()?.trim().orEmpty()
                field == 10 && wire == 2 -> connectUri = r.readString()?.trim().orEmpty()
                field == 13 && wire == 2 -> {
                    r.readLengthDelimited()?.let { authorName = decodeCloudPluginAuthorName(it) }
                }
                field == 16 && wire == 2 -> {
                    r.readLengthDelimited()?.let { decodeCloudPluginSkill(it)?.let { s -> skills.add(s) } }
                }
                field == 17 && wire == 2 -> {
                    r.readLengthDelimited()
                    mcpServerCount += 1
                }
                field == 21 && wire == 0 -> remoteInstalled = (r.readVarint() ?: 0UL) != 0UL
                field == 22 && wire == 0 -> hasHooks = (r.readVarint() ?: 0UL) != 0UL
                field == 23 && wire == 0 -> singleAccount = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }
        if (pluginId.isEmpty() && displayName.isEmpty()) return null
        return DecodedCloudPluginInfo(
            pluginId = pluginId.ifEmpty { displayName },
            displayName = displayName,
            version = version,
            description = description,
            logoUri = logoUri,
            authRequired = authRequired,
            connections = connections,
            authorizeUri = authorizeUri,
            connectUri = connectUri,
            authorName = authorName,
            skills = skills,
            mcpServerCount = mcpServerCount,
            remoteInstalled = remoteInstalled,
            hasHooks = hasHooks,
            singleAccount = singleAccount,
        )
    }

    private fun decodeCloudPluginConnection(data: ByteArray): DecodedCloudPluginConnection {
        val r = Reader(data)
        var connectionId = ""
        var state = 0
        var account = ""
        var isDefault = false
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> connectionId = r.readString()?.trim().orEmpty()
                field == 2 && wire == 0 -> state = r.readVarint()?.toInt() ?: 0
                field == 4 && wire == 2 -> account = r.readString()?.trim().orEmpty()
                field == 5 && wire == 0 -> isDefault = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }
        return DecodedCloudPluginConnection(
            connectionId = connectionId,
            state = state,
            account = account,
            isDefault = isDefault,
        )
    }

    private fun decodeCloudPluginAuthorName(data: ByteArray): String {
        val r = Reader(data)
        var name = ""
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                name = r.readString()?.trim().orEmpty()
            } else {
                r.skipField(wire)
            }
        }
        return name
    }

    private fun decodeCloudPluginSkill(data: ByteArray): DecodedCloudPluginSkill? {
        val r = Reader(data)
        var name = ""
        var description = ""
        var disableSlashCommand = false
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> name = r.readString()?.trim().orEmpty()
                field == 2 && wire == 2 -> description = r.readString()?.trim().orEmpty()
                field == 3 && wire == 0 -> disableSlashCommand = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }
        if (name.isEmpty()) return null
        return DecodedCloudPluginSkill(
            name = name,
            description = description,
            disableSlashCommand = disableSlashCommand,
        )
    }

    /**
     * Encodes `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/ListInstalledPlugins` request:
     * - field 1 (`string`): `plugin_id` (optional; omit to list all installed plugins)
     */
    public fun encodeListInstalledPluginsRequest(pluginId: String = ""): ByteArray = ProtoWriter().apply {
        val cleaned = pluginId.trim()
        if (cleaned.isNotEmpty()) {
            writeStringField(1, cleaned)
        }
    }.toByteArray()

    /**
     * Decodes `ListInstalledPluginsResponse` (`repeated Plugin plugins = 1`).
     */
    public fun decodeListInstalledPluginsResponse(data: ByteArray): List<DecodedCloudInstalledPlugin> {
        val r = Reader(data)
        val out = mutableListOf<DecodedCloudInstalledPlugin>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: continue
                decodeCloudInstalledPlugin(sub)?.let { out.add(it) }
            } else {
                r.skipField(wire)
            }
        }
        return out
    }

    private fun decodeCloudInstalledPlugin(data: ByteArray): DecodedCloudInstalledPlugin? {
        val r = Reader(data)
        var name = ""
        var displayName = ""
        var description = ""
        var disabled = false
        var forceDisabled = false
        var disabledReason = ""
        var isBuiltIn = false
        var authRequired = false
        var authorizeUri = ""
        var connectUri = ""
        var isAuthenticated = false
        var skillCount = 0
        var agentCount = 0
        var mcpServerCount = 0
        var ruleCount = 0
        var hasHooks = false

        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> name = r.readString()?.trim().orEmpty()
                field == 4 && wire == 2 -> { r.readLengthDelimited(); skillCount += 1 }
                field == 5 && wire == 2 -> { r.readLengthDelimited(); agentCount += 1 }
                field == 6 && wire == 2 -> { r.readLengthDelimited(); mcpServerCount += 1 }
                field == 7 && wire == 2 -> { r.readLengthDelimited(); ruleCount += 1 }
                field == 8 && wire == 2 -> {
                    val hooksJson = r.readString()?.trim().orEmpty()
                    if (hooksJson.isNotEmpty()) hasHooks = true
                }
                field == 9 && wire == 0 -> disabled = (r.readVarint() ?: 0UL) != 0UL
                field == 10 && wire == 2 -> description = r.readString()?.trim().orEmpty()
                field == 18 && wire == 2 -> displayName = r.readString()?.trim().orEmpty()
                field == 19 && wire == 0 -> isBuiltIn = (r.readVarint() ?: 0UL) != 0UL
                field == 20 && wire == 0 -> forceDisabled = (r.readVarint() ?: 0UL) != 0UL
                field == 21 && wire == 2 -> disabledReason = r.readString()?.trim().orEmpty()
                field == 22 && wire == 0 -> authRequired = (r.readVarint() ?: 0UL) != 0UL
                field == 23 && wire == 2 -> authorizeUri = r.readString()?.trim().orEmpty()
                field == 24 && wire == 0 -> isAuthenticated = (r.readVarint() ?: 0UL) != 0UL
                field == 31 && wire == 2 -> connectUri = r.readString()?.trim().orEmpty()
                else -> r.skipField(wire)
            }
        }
        if (name.isEmpty() && displayName.isEmpty()) return null
        return DecodedCloudInstalledPlugin(
            name = name.ifEmpty { displayName },
            displayName = displayName,
            description = description,
            disabled = disabled,
            forceDisabled = forceDisabled,
            disabledReason = disabledReason,
            isBuiltIn = isBuiltIn,
            authRequired = authRequired,
            authorizeUri = authorizeUri,
            connectUri = connectUri,
            isAuthenticated = isAuthenticated,
            skillCount = skillCount,
            agentCount = agentCount,
            mcpServerCount = mcpServerCount,
            ruleCount = ruleCount,
            hasHooks = hasHooks,
        )
    }

    private fun sanitizeCloudPluginHttpsUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || !trimmed.startsWith("https://", ignoreCase = true)) return null
        return trimmed
    }

    /**
     * Merges Cloud `ListPlugins` (`PluginInfo`) and `ListInstalledPlugins` (`Plugin`) into a unified
     * [CustomizationsCatalog] marked with `isCloudCatalog = true`.
     */
    public fun mergeCloudPluginCatalog(
        remotePlugins: List<DecodedCloudPluginInfo>,
        installedPlugins: List<DecodedCloudInstalledPlugin>,
    ): CustomizationsCatalog {
        val installedById = LinkedHashMap<String, Pair<Int, DecodedCloudInstalledPlugin>>()
        val installedByName = LinkedHashMap<String, Pair<Int, DecodedCloudInstalledPlugin>>()
        installedPlugins.forEachIndexed { idx, item ->
            val idKey = item.name.trim().lowercase()
            if (idKey.isNotEmpty() && idKey !in installedById) {
                installedById[idKey] = idx to item
            }
            val nameKey = item.displayName.trim().lowercase()
            if (nameKey.isNotEmpty() && nameKey !in installedByName) {
                installedByName[nameKey] = idx to item
            }
        }

        val consumedInstalled = HashSet<Int>()
        val plugins = mutableListOf<PluginCatalogItem>()
        val skills = mutableListOf<SkillSummary>()
        val seenSkillKeys = HashSet<String>()

        for (remote in remotePlugins) {
            val idKey = remote.pluginId.trim().lowercase()
            val nameKey = remote.displayName.trim().lowercase()
            val matchedPair = installedById[idKey] ?: nameKey.takeIf { it.isNotEmpty() }?.let { installedByName[it] }
            if (matchedPair != null) {
                consumedInstalled.add(matchedPair.first)
            }
            val installed = matchedPair?.second

            val isConnected = remote.connections.any { it.state == 1 } || (installed?.isAuthenticated == true)
            val isExpired = !isConnected && remote.connections.any { it.state == 2 }
            val connectedAccount = remote.connections.firstOrNull { it.state == 1 && it.isDefault && it.account.isNotEmpty() }?.account
                ?: remote.connections.firstOrNull { it.state == 1 && it.account.isNotEmpty() }?.account
                ?: remote.connections.firstOrNull { it.account.isNotEmpty() }?.account
            val authRequired = remote.authRequired || (installed?.authRequired == true)
            val authorizeUri = sanitizeCloudPluginHttpsUrl(remote.authorizeUri)
                ?: sanitizeCloudPluginHttpsUrl(remote.connectUri)
                ?: sanitizeCloudPluginHttpsUrl(installed?.authorizeUri)
                ?: sanitizeCloudPluginHttpsUrl(installed?.connectUri)

            val isInstalled = when {
                installed != null -> true
                remote.remoteInstalled != null -> remote.remoteInstalled || isConnected
                isConnected -> true
                else -> !authRequired
            }

            val isEnabled = when {
                installed != null && (installed.disabled || installed.forceDisabled) -> false
                authRequired -> isConnected
                else -> isInstalled
            }

            val resolvedName = remote.displayName.ifEmpty {
                installed?.displayName?.ifEmpty { remote.pluginId } ?: remote.pluginId
            }
            val resolvedDesc = remote.description.ifEmpty { installed?.description.orEmpty() }
            val provider = remote.authorName.ifEmpty { resolvedName }

            plugins.add(
                PluginCatalogItem(
                    id = remote.pluginId,
                    name = resolvedName,
                    summary = resolvedDesc,
                    isInstalled = isInstalled,
                    isEnabled = isEnabled,
                    provider = provider,
                    accountSignedIn = isConnected,
                    mcpStartupError = installed?.disabledReason?.takeIf { it.isNotEmpty() },
                    scope = "Cloud",
                    directoryName = remote.pluginId,
                    isBuiltIn = installed?.isBuiltIn == true,
                    skillCount = max(remote.skills.size, installed?.skillCount ?: 0),
                    ruleCount = installed?.ruleCount ?: 0,
                    agentCount = installed?.agentCount ?: 0,
                    mcpServerCount = max(remote.mcpServerCount, installed?.mcpServerCount ?: 0),
                    hasHooks = remote.hasHooks || (installed?.hasHooks == true),
                    authRequired = authRequired,
                    isAuthExpired = isExpired,
                    connectedAccount = connectedAccount,
                    authorizeUri = authorizeUri,
                ),
            )

            if (isInstalled) {
                for (skill in remote.skills) {
                    val sKey = skill.name.lowercase()
                    if (seenSkillKeys.add(sKey)) {
                        skills.add(
                            SkillSummary(
                                name = skill.name,
                                description = skill.description,
                                scope = "Plugin",
                                disableSlashCommand = skill.disableSlashCommand,
                            ),
                        )
                    }
                }
            }
        }

        installedPlugins.forEachIndexed { idx, installed ->
            if (idx in consumedInstalled) return@forEachIndexed
            val resolvedName = installed.displayName.ifEmpty { installed.name }
            val authorizeUri = sanitizeCloudPluginHttpsUrl(installed.authorizeUri)
                ?: sanitizeCloudPluginHttpsUrl(installed.connectUri)
            val isEnabled = !installed.disabled && !installed.forceDisabled &&
                (!installed.authRequired || installed.isAuthenticated)
            plugins.add(
                PluginCatalogItem(
                    id = installed.name,
                    name = resolvedName,
                    summary = installed.description,
                    isInstalled = true,
                    isEnabled = isEnabled,
                    provider = resolvedName,
                    accountSignedIn = installed.isAuthenticated,
                    mcpStartupError = installed.disabledReason.takeIf { it.isNotEmpty() },
                    scope = "Cloud",
                    directoryName = installed.name,
                    isBuiltIn = installed.isBuiltIn,
                    skillCount = installed.skillCount,
                    ruleCount = installed.ruleCount,
                    agentCount = installed.agentCount,
                    mcpServerCount = installed.mcpServerCount,
                    hasHooks = installed.hasHooks,
                    authRequired = installed.authRequired,
                    isAuthExpired = false,
                    connectedAccount = null,
                    authorizeUri = authorizeUri,
                ),
            )
        }

        return CustomizationsCatalog(
            skills = skills,
            plugins = plugins,
            supportsPluginToggle = false,
            isCloudCatalog = true,
        )
    }

    internal fun extractCronTimezone(cron: String): String {
        val first = cron.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        return when {
            first.startsWith("CRON_TZ=") -> first.removePrefix("CRON_TZ=").trim()
            first.startsWith("TZ=") -> first.removePrefix("TZ=").trim()
            else -> ""
        }
    }
}
